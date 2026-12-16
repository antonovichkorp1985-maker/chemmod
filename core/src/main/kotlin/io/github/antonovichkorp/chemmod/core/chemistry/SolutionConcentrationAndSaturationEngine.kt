package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import io.github.antonovichkorp.chemmod.core.physics.AggregateState
import io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine
import kotlin.math.exp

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
    /** Moles of solute that will crystallize/precipitate out on nucleation or cooling (0 if unsaturated). */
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
    /** Relative saturation P_partial / P_vap(T) (> 1.0 => supersaturated vapor -> condenses!). */
    val relativeSaturation: Double,
    val state: VaporSaturationState,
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
        val excess = if (ratio > 1.0) (molarity - sAtT) * solventVolumeLiters else 0.0

        return SolutionConcentrationAssessment(
            molarityMolPerL = molarity,
            solubilityLimitMolPerL = sAtT,
            saturationRatio = ratio,
            state = state,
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
    ): VaporSaturationAssessment {
        require(partialPressurePa >= 0.0 && temperatureK > 0.0)
        val pVap = PhaseDiagramEngine.evaluatePhase(molecule, temperatureK, totalPressurePa).vaporPressurePa.coerceAtLeast(1.0e-6)
        val rel = partialPressurePa / pVap
        val state = when {
            rel > 1.02 -> VaporSaturationState.SUPERSATURATED_VAPOR
            rel >= 0.96 -> VaporSaturationState.SATURATED_VAPOR
            else -> VaporSaturationState.UNSATURATED_VAPOR
        }
        return VaporSaturationAssessment(
            partialPressurePa = partialPressurePa,
            equilibriumVaporPressurePa = pVap,
            relativeSaturation = rel,
            state = state,
            condensesToLiquid = rel > 1.02,
        )
    }
}
