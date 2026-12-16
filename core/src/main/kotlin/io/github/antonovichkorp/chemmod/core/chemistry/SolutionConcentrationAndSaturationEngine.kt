package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import io.github.antonovichkorp.chemmod.core.physics.AggregateState
import io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine
import kotlin.math.exp

enum class NucleationTrigger {
    /** Undisturbed clean vessel/air: supersaturated solutions & vapors stay METASTABLE! */
    NONE,
    /** Dropping a seed crystal breaks metastability immediately. */
    SEED_CRYSTAL,
    /** Mechanical shock / shaking / stirring triggers nucleation. */
    MECHANICAL_SHOCK,
    /** Dust / rough surface condensation nuclei trigger vapor condensation. */
    DUST_NUCLEATION_SITE,
}

enum class SolutionSaturationState {
    UNSATURATED,
    SATURATED,
    SUPERSATURATED,
}

data class SolutionConcentrationAssessment(
    /** Molar concentration C = n / V (mol/L). */
    val molarityMolPerL: Double,
    /** Estimated solubility limit S(T) in water at the given temperature (mol/L). */
    val solubilityLimitMolPerL: Double,
    /** Ratio C / S(T) (> 1.0 => supersaturated!). */
    val saturationRatio: Double,
    val state: SolutionSaturationState,
    /** True when supersaturated yet undisturbed (no external trigger & below spinodal limit). */
    val isMetastable: Boolean,
    /** True only when an external trigger (seed crystal / shock) or extreme supersaturation forces crystallization NOW. */
    val crystallizesNow: Boolean,
    /** Moles of solute that crystallize once triggered (0 if unsaturated or still metastable). */
    val excessMolesToCrystallize: Double,
)

enum class VaporSaturationState {
    UNSATURATED_VAPOR,
    SATURATED_VAPOR,
    SUPERSATURATED_VAPOR,
}

data class VaporSaturationAssessment(
    val partialPressurePa: Double,
    val equilibriumVaporPressurePa: Double,
    /** Relative saturation P_partial / P_vap(T) (> 1.0 => supersaturated vapor!). */
    val relativeSaturation: Double,
    val state: VaporSaturationState,
    /** True when supersaturated vapor has no condensation nuclei and stays metastable. */
    val isMetastable: Boolean,
    /** True only when dust/nucleation sites or extreme supersaturation (spinodal > 3.0) trigger condensation. */
    val condensesToLiquid: Boolean,
)

/**
 * First-principles Solution Concentration, Solubility S(T), Supersaturation & Vapor Saturation engine
 * (ZERO substance tables).
 *
 *  - Solid salts: solubility S(T) increases with temperature via van 't Hoff (`S(T) = S_0 * exp(k*(T-293))`),
 *    so cooling a hot saturated solution yields a SUPERSATURATED solution that crystallizes on disturbance.
 *  - Dissolved gases (Henry's law): solubility decreases with temperature (warm water holds less O2/CO2).
 *  - Vapors/gases: compares partial pressure P_partial against Clausius–Clapeyron P_vap(T) from
 *    [PhaseDiagramEngine] to detect unsaturated, saturated, and supersaturated (condensing) vapors.
 */
object SolutionConcentrationAndSaturationEngine {

    @JvmStatic
    @JvmOverloads
    fun evaluateSolution(
        solute: Molecule,
        soluteMoles: Double,
        solventVolumeLiters: Double,
        temperatureK: Double = 293.15,
        trigger: NucleationTrigger = NucleationTrigger.NONE,
    ): SolutionConcentrationAssessment {
        require(soluteMoles >= 0.0 && solventVolumeLiters > 0.0 && temperatureK > 0.0)
        val molarity = soluteMoles / solventVolumeLiters
        val phase = PhaseDiagramEngine.evaluatePhase(solute, 293.15, 101_325.0)

        // Derive base 20°C solubility S0 (mol/L) from Periodic Law / graph polarity (no substance table!)
        val atoms = solute.graph.atoms
        val hasAlkaliOrNitrate = atoms.any { PeriodicLaw.family(it.element) == ElementFamily.ALKALI_METAL } ||
            (atoms.any { it.element.symbol == "N" } && atoms.count { it.element.symbol == "O" } >= 3)
        val hasHeavyMetal = atoms.any { PeriodicLaw.isMetal(it.element) && PeriodicLaw.period(it.element) >= 5 }
        val isGasAtStp = phase.state == AggregateState.GAS

        val s293 = when {
            isGasAtStp -> if (phase.hydrogenBondDonors > 0) 15.0 else 0.035 // Henry's law: NH3/HCl very soluble vs O2/CO2/CH4
            hasAlkaliOrNitrate -> 5.5 // Group 1 & nitrate salts highly soluble
            hasHeavyMetal && atoms.any { it.element.symbol in setOf("S", "I", "Cl") } -> 0.002 // Insoluble heavy-metal halide/sulfide
            atoms.any { PeriodicLaw.isMetal(it.element) } -> 1.8 // Moderate transition/Group-2 salt
            phase.hydrogenBondDonors > 0 -> 8.0 // Polar H-bonding organics/acids
            else -> 0.05 // Non-polar organics
        }

        // Temperature dependence: solids dissolve more when heated; gases dissolve LESS when heated (Henry's law)
        val sAtT = if (isGasAtStp) {
            (s293 * exp(-0.022 * (temperatureK - 293.15))).coerceAtLeast(1.0e-5)
        } else {
            (s293 * exp(0.018 * (temperatureK - 293.15))).coerceAtLeast(1.0e-6)
        }

        val ratio = molarity / sAtT
        val state = when {
            ratio > 1.02 -> SolutionSaturationState.SUPERSATURATED
            ratio >= 0.96 -> SolutionSaturationState.SATURATED
            else -> SolutionSaturationState.UNSATURATED
        }
        // Supersaturated solution stays METASTABLE unless externally triggered or past spinodal limit (ratio >= 3.0)!
        val triggered = trigger != NucleationTrigger.NONE || ratio >= 3.0
        val crystallizesNow = state == SolutionSaturationState.SUPERSATURATED && triggered
        val isMetastable = state == SolutionSaturationState.SUPERSATURATED && !triggered
        val excess = if (crystallizesNow) (molarity - sAtT) * solventVolumeLiters else 0.0

        return SolutionConcentrationAssessment(
            molarityMolPerL = molarity,
            solubilityLimitMolPerL = sAtT,
            saturationRatio = ratio,
            state = state,
            isMetastable = isMetastable,
            crystallizesNow = crystallizesNow,
            excessMolesToCrystallize = excess,
        )
    }

    @JvmStatic
    @JvmOverloads
    fun evaluateVaporSaturation(
        molecule: Molecule,
        partialPressurePa: Double,
        temperatureK: Double = 293.15,
        totalPressurePa: Double = 101_325.0,
        trigger: NucleationTrigger = NucleationTrigger.NONE,
    ): VaporSaturationAssessment {
        require(partialPressurePa >= 0.0 && temperatureK > 0.0)
        val pVap = PhaseDiagramEngine.evaluatePhase(molecule, temperatureK, totalPressurePa).vaporPressurePa.coerceAtLeast(1.0e-6)
        val rel = partialPressurePa / pVap
        val state = when {
            rel > 1.02 -> VaporSaturationState.SUPERSATURATED_VAPOR
            rel >= 0.96 -> VaporSaturationState.SATURATED_VAPOR
            else -> VaporSaturationState.UNSATURATED_VAPOR
        }
        val triggered = trigger != NucleationTrigger.NONE || rel >= 3.5
        val condenses = state == VaporSaturationState.SUPERSATURATED_VAPOR && triggered
        val metastable = state == VaporSaturationState.SUPERSATURATED_VAPOR && !triggered
        return VaporSaturationAssessment(
            partialPressurePa = partialPressurePa,
            equilibriumVaporPressurePa = pVap,
            relativeSaturation = rel,
            state = state,
            isMetastable = metastable,
            condensesToLiquid = condenses,
        )
    }
}
