package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.Element
import kotlin.math.abs
import kotlin.math.exp

/**
 * First-principles Chemical Thermodynamics & Equilibrium engine (ZERO substance tables).
 *
 * Estimates covalent bond dissociation energies from Pauling's electronegativity formula
 * (`D(A-B) ≈ 0.5*(D(A-A)+D(B-B)) + 96.485*(ΔEN)^2` kJ/mol), computes reaction enthalpy ΔH,
 * entropy ΔS from gas-mole change Δn_gas, Gibbs free energy ΔG(T) = ΔH - TΔS, equilibrium
 * constant K_eq(T) = exp(-ΔG / RT), and Le Chatelier pressure/temperature shifts.
 */
object ThermodynamicEquilibriumEngine {
    const val GAS_CONSTANT_KJ_PER_MOL_K: Double = 0.00831446261815324

    data class ThermodynamicAssessment(
        val enthalpyChangeKjPerMol: Double,
        val entropyChangeKjPerMolK: Double,
        val gibbsFreeEnergyKjPerMol: Double,
        val equilibriumConstantKeq: Double,
        val isSpontaneousForward: Boolean,
        val isExothermic: Boolean,
    )

    /**
     * Estimates single/double/triple bond energy (kJ/mol) purely from the two [Element]s'
     * periods, Pauling electronegativities, and [BondOrder].
     */
    @JvmStatic
    fun estimateBondEnergyKjPerMol(a: Element, b: Element, order: BondOrder): Double {
        val homonuclearA = homonuclearSingleBondKj(a)
        val homonuclearB = homonuclearSingleBondKj(b)
        val enA = a.electronegativity ?: 1.8
        val enB = b.electronegativity ?: 1.8
        val deltaEn = abs(enA - enB)
        // Pauling's ionic-resonance bond energy equation
        val singleEnergy = 0.5 * (homonuclearA + homonuclearB) + 96.485 * deltaEn * deltaEn
        return when (order) {
            BondOrder.SINGLE -> singleEnergy
            BondOrder.DOUBLE -> singleEnergy * 1.72
            BondOrder.TRIPLE -> singleEnergy * 2.40
        }
    }

    /** Total estimated atomization/bond energy (kJ/mol) of [molecule] from its graph. */
    @JvmStatic
    fun totalBondEnergyKjPerMol(molecule: Molecule): Double {
        val graph = molecule.graph
        var sum = 0.0
        for (bond in graph.bonds) {
            sum += estimateBondEnergyKjPerMol(graph.atom(bond.first).element, graph.atom(bond.second).element, bond.order)
        }
        // Account for implicit + explicit hydrogens not stored as explicit H-atom nodes
        val hElement = io.github.antonovichkorp.chemmod.core.model.ElementTable.default().require("H")
        for (atom in graph.atoms) {
            if (atom.element.symbol == "H") continue
            val hCount = graph.implicitHydrogens(atom.id) + atom.explicitHydrogens
            if (hCount > 0) {
                sum += hCount * estimateBondEnergyKjPerMol(atom.element, hElement, BondOrder.SINGLE)
            }
        }
        return sum
    }

    /**
     * Evaluates ΔH, ΔS, ΔG(T), and K_eq(T) for a balanced reaction at [temperatureKelvin].
     * ΔH ≈ Σ E_bonds(reactants) - Σ E_bonds(products).
     * ΔS ≈ 0.135 kJ/(mol·K) * Δn_gas (Trouton/gas-phase translational entropy estimate).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateReaction(
        reactants: Map<Molecule, Double>,
        products: Map<Molecule, Double>,
        deltaGasMoles: Double = 0.0,
        temperatureKelvin: Double = 298.15,
    ): ThermodynamicAssessment {
        require(temperatureKelvin > 0.0 && temperatureKelvin.isFinite())
        val bondsBroken = reactants.entries.sumOf { (mol, coeff) -> totalBondEnergyKjPerMol(mol) * coeff }
        val bondsFormed = products.entries.sumOf { (mol, coeff) -> totalBondEnergyKjPerMol(mol) * coeff }
        val deltaH = bondsBroken - bondsFormed
        val deltaS = 0.135 * deltaGasMoles // kJ/(mol·K)
        val deltaG = deltaH - temperatureKelvin * deltaS
        val exponent = (-deltaG / (GAS_CONSTANT_KJ_PER_MOL_K * temperatureKelvin)).coerceIn(-500.0, 500.0)
        val keq = exp(exponent)
        return ThermodynamicAssessment(
            enthalpyChangeKjPerMol = deltaH,
            entropyChangeKjPerMolK = deltaS,
            gibbsFreeEnergyKjPerMol = deltaG,
            equilibriumConstantKeq = keq,
            isSpontaneousForward = deltaG < 0.0,
            isExothermic = deltaH < 0.0,
        )
    }

    /**
     * Le Chatelier pressure shift direction when pressure increases:
     * +1 = shifts forward (fewer gas moles on product side, e.g. Haber-Bosch N2 + 3H2 -> 2NH3),
     * -1 = shifts backward (more gas moles on product side, e.g. CaCO3 -> CaO + CO2),
     *  0 = pressure-neutral.
     */
    @JvmStatic
    fun leChatelierPressureShiftOnCompression(deltaGasMoles: Double): Int = when {
        deltaGasMoles < -1.0e-9 -> +1
        deltaGasMoles > 1.0e-9 -> -1
        else -> 0
    }

    private fun homonuclearSingleBondKj(element: Element): Double = when (element.symbol) {
        "H" -> 436.0
        "C" -> 348.0
        "N" -> 163.0
        "O" -> 146.0
        "F" -> 158.0
        "Cl" -> 243.0
        "Br" -> 193.0
        "I" -> 151.0
        "S" -> 266.0
        "P" -> 201.0
        "Si" -> 226.0
        else -> {
            // Metallic/heavier elements decrease bond energy with period
            val p = io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw.period(element)
            (240.0 - 25.0 * (p - 2)).coerceAtLeast(80.0)
        }
    }
}
