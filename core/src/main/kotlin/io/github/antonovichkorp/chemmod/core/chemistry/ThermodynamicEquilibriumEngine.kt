package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.Element
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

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

    enum class ReversibilityClass {
        /** |ΔG°| <= 50 kJ/mol in a closed system: both forward & reverse rates are significant. */
        REVERSIBLE_EQUILIBRIUM,
        /** ΔG° < -50 kJ/mol (K_eq >> 10^8): thermodynamically driven to completion. */
        IRREVERSIBLE_THERMODYNAMIC,
        /** Open-system gas escape or insoluble precipitate removes product, pulling reaction to completion. */
        IRREVERSIBLE_PHASE_DRIVEN,
        /** ΔG° > +50 kJ/mol (K_eq << 10^-8): reverse dominates unless external work/energy is supplied. */
        NON_SPONTANEOUS_REVERSE_DOMINANT,
    }

    data class ReversibilityExplanation(
        val reversibility: ReversibilityClass,
        val deltaGKjPerMol: Double,
        val keq: Double,
        val reason: String,
    )

    data class EquilibriumConversionResult(
        val equilibriumConstantKeq: Double,
        val initialQuotientQ: Double,
        /** Net reaction extent ξ_eq (mol/L): positive = net forward, negative = net reverse. */
        val equilibriumExtentXi: Double,
        /** Fractional conversion of the limiting reactant α_eq in [0.0, 1.0]. */
        val equilibriumConversionFraction: Double,
        /** +1 if Q < K_eq (proceeds forward), -1 if Q > K_eq (proceeds reverse), 0 at equilibrium. */
        val netDirection: Int,
        val finalA: Double,
        val finalB: Double,
        val finalC: Double,
        val finalD: Double,
    )

    /**
     * Explains WHY a reaction is reversible or practically irreversible from ΔG°(T), K_eq,
     * and whether a product leaves the reaction phase (gas venting in open vessel or precipitate).
     */
    @JvmStatic
    @JvmOverloads
    fun classifyReversibility(
        assessment: ThermodynamicAssessment,
        productEscapesPhase: Boolean = false,
    ): ReversibilityExplanation {
        val dg = assessment.gibbsFreeEnergyKjPerMol
        val keq = assessment.equilibriumConstantKeq
        return when {
            productEscapesPhase && dg < 15.0 -> ReversibilityExplanation(
                reversibility = ReversibilityClass.IRREVERSIBLE_PHASE_DRIVEN,
                deltaGKjPerMol = dg,
                keq = keq,
                reason = "Product leaves the reaction phase (gas escape or insoluble precipitate), preventing the reverse reaction via Le Chatelier's principle",
            )
            dg < -50.0 -> ReversibilityExplanation(
                reversibility = ReversibilityClass.IRREVERSIBLE_THERMODYNAMIC,
                deltaGKjPerMol = dg,
                keq = keq,
                reason = "Strongly exergonic (ΔG° = %.1f kJ/mol, K_eq = %.2e): reverse barrier is too high, goes to completion".format(dg, keq),
            )
            dg > 50.0 -> ReversibilityExplanation(
                reversibility = ReversibilityClass.NON_SPONTANEOUS_REVERSE_DOMINANT,
                deltaGKjPerMol = dg,
                keq = keq,
                reason = "Strongly endergonic (ΔG° = +%.1f kJ/mol, K_eq = %.2e): reverse reaction dominates unless external work/energy is supplied".format(dg, keq),
            )
            else -> ReversibilityExplanation(
                reversibility = ReversibilityClass.REVERSIBLE_EQUILIBRIUM,
                deltaGKjPerMol = dg,
                keq = keq,
                reason = "Moderate ΔG° (%.1f kJ/mol, K_eq = %.3g) in a closed phase: both forward and reverse reactions occur at comparable rates until Q = K_eq".format(dg, keq),
            )
        }
    }

    /**
     * Analytically solves the reversible equilibrium extent ξ_eq and conversion coefficient α_eq
     * for `A + B <-> C + D` with equilibrium constant [keq] = ([C][D]) / ([A][B]).
     */
    @JvmStatic
    @JvmOverloads
    fun solveReversibleEquilibrium(
        keq: Double,
        initialA: Double,
        initialB: Double,
        initialC: Double = 0.0,
        initialD: Double = 0.0,
    ): EquilibriumConversionResult {
        require(keq > 0.0 && keq.isFinite()) { "K_eq must be finite and positive" }
        require(initialA >= 0.0 && initialB >= 0.0 && initialC >= 0.0 && initialD >= 0.0) { "Concentrations must be non-negative" }

        val q0 = if (initialA * initialB > 1.0e-18) (initialC * initialD) / (initialA * initialB) else Double.POSITIVE_INFINITY
        val dir = when {
            abs(q0 - keq) <= 1.0e-9 * maxOf(1.0, keq) -> 0
            q0 < keq -> +1
            else -> -1
        }

        // Solve (C0 + x)(D0 + x) = K * (A0 - x)(B0 - x)
        // => (1 - K) x^2 + (C0 + D0 + K(A0 + B0)) x + (C0*D0 - K*A0*B0) = 0
        val qa = 1.0 - keq
        val qb = initialC + initialD + keq * (initialA + initialB)
        val qc = initialC * initialD - keq * initialA * initialB

        val xiMin = -min(initialC, initialD)
        val xiMax = min(initialA, initialB)
        val xi = if (abs(qa) < 1.0e-12) {
            if (abs(qb) < 1.0e-12) 0.0 else (-qc / qb).coerceIn(xiMin, xiMax)
        } else {
            val disc = (qb * qb - 4.0 * qa * qc).coerceAtLeast(0.0)
            val root1 = (-qb + sqrt(disc)) / (2.0 * qa)
            val root2 = (-qb - sqrt(disc)) / (2.0 * qa)
            val inRange = listOf(root1, root2).filter { it >= xiMin - 1.0e-9 && it <= xiMax + 1.0e-9 }
            (inRange.firstOrNull() ?: root1).coerceIn(xiMin, xiMax)
        }

        val limiting = min(initialA, initialB)
        val alpha = if (limiting > 1.0e-12) (xi / limiting).coerceIn(0.0, 1.0) else 0.0
        return EquilibriumConversionResult(
            equilibriumConstantKeq = keq,
            initialQuotientQ = q0,
            equilibriumExtentXi = xi,
            equilibriumConversionFraction = alpha,
            netDirection = dir,
            finalA = (initialA - xi).coerceAtLeast(0.0),
            finalB = (initialB - xi).coerceAtLeast(0.0),
            finalC = (initialC + xi).coerceAtLeast(0.0),
            finalD = (initialD + xi).coerceAtLeast(0.0),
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
