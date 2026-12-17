package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Structural biological class of a pathogen (determines sterilization resistance & replication). */
enum class PathogenClass(
    val hasLipidEnvelope: Boolean,
    val baseThermalInactivationK: Double,
    val uvSensitivityM2PerJ: Double,
) {
    ENVELOPED_VIRUS(true, 329.0, 0.08),
    NON_ENVELOPED_VIRUS(false, 343.0, 0.045),
    VEGETATIVE_BACTERIA(true, 338.0, 0.06),
    BACTERIAL_SPORE(false, 394.0, 0.012),
    FUNGUS(true, 335.0, 0.03),
    PRION(false, 407.0, 0.0005),
}

data class InfectionState(
    val pathogenClass: PathogenClass,
    /** Normalized pathogen load (0.0 = cleared, 0.05..0.3 = incubation, > 0.3 = symptomatic, 1.0 = critical). */
    val pathogenLoad: Double,
    /** Adaptive immune antibody / T-cell level (0.0 = naive, 1.0 = strong immunity). */
    val immunityLevel: Double,
    val mutationDrift: Double = 0.0,
) {
    val isIncubating: Boolean get() = pathogenLoad in 0.001..0.30
    val isSymptomatic: Boolean get() = pathogenLoad > 0.30
    val isCleared: Boolean get() = pathogenLoad < 0.001
}

data class SterilizationResult(
    val logReduction: Double,
    val survivingFraction: Double,
    val isSterilized: Boolean,
    val mechanism: String,
)

/**
 * First-principles Microbiology, Virology, Immunity, and Sterilization engine (ZERO disease tables).
 *
 * Models:
 *  - Within-host pathogen replication vs adaptive immune response (incubation -> symptoms -> recovery/memory);
 *  - Thermal sterilization (pasteurization / boiling / 121 °C autoclave) via pathogen thermal threshold;
 *  - UV-C germicidal irradiation (254 nm pyrimidine dimerization);
 *  - Chemical disinfection derived directly from the disinfectant [Molecule] graph (alcohols disrupt
 *    lipid envelopes; peroxides/halogens oxidize proteins/nucleic acids; Ag/Cu oligodynamic action).
 */
object BiologyAndVirologyEngine {

    /** Steps a host's infection & adaptive immune response forward by [dtHours]. */
    @JvmStatic
    fun stepInfection(
        state: InfectionState,
        dtHours: Double,
        replicationRatePerHour: Double = 0.22,
        immuneRampPerHour: Double = 0.06,
    ): InfectionState {
        if (dtHours <= 0.0 || state.isCleared) return state
        val v = state.pathogenLoad.coerceIn(0.0, 1.0)
        val imm = state.immunityLevel.coerceIn(0.0, 2.0)

        // Logistic replication minus immune clearance (prions evade adaptive immunity)
        val immuneEffectiveness = if (state.pathogenClass == PathogenClass.PRION) 0.02 else 0.55
        val dv = (replicationRatePerHour * v * (1.0 - v) - immuneEffectiveness * imm * v) * dtHours
        val dImm = if (state.pathogenClass == PathogenClass.PRION) 0.0 else (immuneRampPerHour * v - 0.002 * imm) * dtHours

        val nextV = (v + dv).coerceIn(0.0, 1.0)
        val nextImm = (imm + dImm).coerceIn(0.0, 1.5)
        return state.copy(pathogenLoad = if (nextV < 0.0005) 0.0 else nextV, immunityLevel = nextImm)
    }

    /** Evaluates thermal + UV-C physical sterilization of [pathogenClass]. */
    @JvmStatic
    @JvmOverloads
    fun evaluatePhysicalSterilization(
        pathogenClass: PathogenClass,
        temperatureKelvin: Double,
        exposureSeconds: Double,
        uvcDoseJPerM2: Double = 0.0,
    ): SterilizationResult {
        val tRatio = (temperatureKelvin - pathogenClass.baseThermalInactivationK) / 10.0
        val thermalLogKill = if (temperatureKelvin >= pathogenClass.baseThermalInactivationK - 10.0) {
            max(0.0, exp(tRatio * 1.15) * (exposureSeconds / 60.0))
        } else 0.0

        val uvLogKill = (pathogenClass.uvSensitivityM2PerJ * max(0.0, uvcDoseJPerM2)) / 2.302585
        val totalLog = (thermalLogKill + uvLogKill).coerceIn(0.0, 12.0)
        val surviving = exp(-totalLog * 2.302585).coerceIn(0.0, 1.0)
        val mech = when {
            thermalLogKill > uvLogKill && thermalLogKill > 0.5 -> "thermal_denaturation"
            uvLogKill > 0.5 -> "uvc_nucleic_acid_dimerization"
            else -> "insufficient_dose"
        }
        return SterilizationResult(totalLog, surviving, totalLog >= 6.0, mech)
    }

    /**
     * Evaluates chemical disinfection of [pathogenClass] by any [agent] molecule strictly from its graph.
     */
    @JvmStatic
    fun evaluateChemicalDisinfection(
        pathogenClass: PathogenClass,
        agent: Molecule,
        contactMinutes: Double = 5.0,
    ): SterilizationResult {
        val g = agent.graph
        val atoms = g.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()

        // Detect chemical disinfectant classes from graph structure (zero substance table!)
        val hasPeroxideBond = g.bonds.any { b ->
            b.order == BondOrder.SINGLE &&
                g.atom(b.first).element.symbol == "O" && g.atom(b.second).element.symbol == "O"
        }
        val isHalogenOxidizer = symbols.any { it == "Cl" || it == "I" || it == "Br" } &&
            (atoms.size <= 3 || symbols.contains("O"))
        val isAlcohol = symbols.contains("C") && atoms.any { a ->
            a.element.symbol == "O" &&
                (g.implicitHydrogens(a.id) + a.explicitHydrogens) >= 1 &&
                g.neighbors(a.id).any { it.first.element.symbol == "C" }
        }
        val hasOligodynamicMetal = symbols.any { it == "Ag" || it == "Cu" || it == "Hg" }

        val ratePerMin = when {
            hasPeroxideBond || isHalogenOxidizer -> when (pathogenClass) {
                PathogenClass.PRION -> 0.08
                PathogenClass.BACTERIAL_SPORE -> 0.9
                else -> 2.5
            }
            isAlcohol -> when {
                pathogenClass.hasLipidEnvelope -> 2.2
                pathogenClass == PathogenClass.NON_ENVELOPED_VIRUS -> 0.5
                else -> 0.02 // Spores & prions resist alcohol!
            }
            hasOligodynamicMetal -> if (pathogenClass == PathogenClass.VEGETATIVE_BACTERIA) 0.8 else 0.1
            else -> 0.0
        }

        val logKill = (ratePerMin * max(0.0, contactMinutes)).coerceIn(0.0, 12.0)
        val surviving = exp(-logKill * 2.302585).coerceIn(0.0, 1.0)
        val mech = when {
            hasPeroxideBond || isHalogenOxidizer -> "oxidative_denaturation"
            isAlcohol -> "lipid_envelope_solubilization"
            hasOligodynamicMetal -> "oligodynamic_enzyme_inhibition"
            else -> "none"
        }
        return SterilizationResult(logKill, surviving, logKill >= 4.0, mech)
    }
}
