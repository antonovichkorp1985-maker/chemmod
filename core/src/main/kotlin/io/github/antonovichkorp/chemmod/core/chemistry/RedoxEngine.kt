package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.ln

/**
 * First-principles Oxidation-State & Electrochemistry (Nernst / Faraday) engine (ZERO substance tables).
 *
 * Computes per-atom oxidation states directly from Pauling electronegativity differences across
 * every bond in any [MoleculeGraph], evaluates galvanic/electrolytic cell EMF via the Nernst
 * equation, and determines spontaneous redox direction (ΔG = -nFE < 0).
 */
object RedoxEngine {
    const val GAS_CONSTANT_R: Double = 8.31446261815324
    const val FARADAY_CONSTANT_F: Double = 96_485.33212

    /**
     * Assigns exact oxidation states to every heavy atom in [molecule] by partitioning every bond's
     * shared electrons to the more electronegative atom (Pauling EN) plus formal charge.
     */
    @JvmStatic
    fun oxidationStatesByAtomId(molecule: Molecule): Map<Int, Int> {
        val graph = molecule.graph
        val hEn = 2.20
        val result = linkedMapOf<Int, Int>()

        for (atom in graph.atoms) {
            val enSelf = atom.element.electronegativity ?: 1.5
            var ox = atom.formalCharge

            // Explicit bonded neighbors
            for ((neighbor, order) in graph.neighbors(atom.id)) {
                val enOther = neighbor.element.electronegativity ?: 1.5
                if (enOther > enSelf) {
                    ox += order.value // More electronegative neighbor takes bonding electrons -> self more positive
                } else if (enOther < enSelf) {
                    ox -= order.value // Self takes bonding electrons -> self more negative
                }
            }

            // Implicit + explicit hydrogens attached to this atom
            val attachedH = graph.implicitHydrogens(atom.id) + atom.explicitHydrogens
            if (attachedH > 0 && atom.element.symbol != "H") {
                if (hEn > enSelf) {
                    ox += attachedH // Hydride (e.g. NaH, CaH2): H is -1, metal is +1/+2
                } else if (hEn < enSelf) {
                    ox -= attachedH // Covalent hydride (CH4, NH3, H2O, HCl): H is +1
                }
            }
            result[atom.id] = ox
        }
        return result
    }

    /** Standard cell potential E°_cell = E°_cathode - E°_anode (V) for two metals from PeriodicLaw. */
    @JvmStatic
    fun standardGalvanicCellPotentialVolts(anodeMetal: Element, cathodeMetal: Element): Double? {
        val eAnode = PeriodicLaw.estimatedReductionPotentialVolts(anodeMetal) ?: return null
        val eCathode = PeriodicLaw.estimatedReductionPotentialVolts(cathodeMetal) ?: return null
        return eCathode - eAnode
    }

    /**
     * Nernst equation: E = E° - (R * T / (n * F)) * ln(Q).
     * Positive E => spontaneous galvanic reaction (ΔG = -nFE < 0).
     */
    @JvmStatic
    @JvmOverloads
    fun nernstPotentialVolts(
        standardPotentialVolts: Double,
        electronsTransferredN: Int,
        reactionQuotientQ: Double,
        temperatureKelvin: Double = 298.15,
    ): Double {
        require(electronsTransferredN > 0) { "n must be positive" }
        require(reactionQuotientQ > 0.0 && reactionQuotientQ.isFinite()) { "Q must be finite and positive" }
        require(temperatureKelvin > 0.0 && temperatureKelvin.isFinite()) { "T must be finite and positive" }
        return standardPotentialVolts -
            (GAS_CONSTANT_R * temperatureKelvin / (electronsTransferredN * FARADAY_CONSTANT_F)) * ln(reactionQuotientQ)
    }

    /** Gibbs free energy change ΔG = -n * F * E (J/mol). */
    @JvmStatic
    fun gibbsFreeEnergyJoulesPerMole(electronsTransferredN: Int, cellPotentialVolts: Double): Double =
        -electronsTransferredN * FARADAY_CONSTANT_F * cellPotentialVolts

    /** True if an applied external voltage overcomes the cell's back-EMF to drive electrolysis. */
    @JvmStatic
    fun canDriveElectrolysis(appliedVoltageVolts: Double, requiredDecompositionVolts: Double): Boolean =
        appliedVoltageVolts > requiredDecompositionVolts && appliedVoltageVolts > 0.0
}
