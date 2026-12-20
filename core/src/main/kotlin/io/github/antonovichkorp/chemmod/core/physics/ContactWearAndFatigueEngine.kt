package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

data class HertzContactAndWearResult(
    val effectiveModulusPa: Double,
    val contactRadiusMeters: Double,
    val maxContactPressurePa: Double,
    val maxSubsurfaceShearPa: Double,
    val archardWearVolumeM3: Double,
)

data class FatigueAndCrackGrowthResult(
    val cyclesToFailureNf: Double,
    val minerCumulativeDamage: Double,
    val fatigueFailurePredicted: Boolean,
    val parisCrackGrowthPerCycleMeters: Double,
)

data class ContactMaterialTransferResult(
    val transferMode: String,
    val transferredMassGrams: Double,
    val leavesVisibleMark: Boolean,
    val scratchesSubstrate: Boolean,
)

data class FootprintTransferStepResult(
    val depositedMassGrams: Double,
    val remainingCarriedMassGrams: Double,
    val footprintVisible: Boolean,
)

/**
 * First-principles Contact Mechanics (Hertz), Adhesive/Abrasive Wear (Archard),
 * Cyclic Fatigue (Wöhler/Basquin S–N & Palmgren–Miner), and Fatigue Crack Propagation (Paris' Law).
 *
 * ZERO part/material tables.
 */
object ContactWearAndFatigueEngine {

    /**
     * Hertzian elastic sphere-on-sphere / ball-bearing contact + Archard wear volume V = K * F_N * s / H.
     */
    @JvmStatic
    fun evaluateHertzContactAndWear(
        normalForceNewtons: Double,
        radius1Meters: Double,
        radius2Meters: Double,
        youngsModulus1Pa: Double,
        poisson1: Double,
        youngsModulus2Pa: Double,
        poisson2: Double,
        slidingDistanceMeters: Double,
        softerSurfaceHardnessPa: Double,
        archardWearCoeffK: Double = 1.0e-5,
    ): HertzContactAndWearResult {
        val f = normalForceNewtons.coerceAtLeast(0.0)
        val invEStar = (1.0 - poisson1 * poisson1) / youngsModulus1Pa.coerceAtLeast(1.0) +
            (1.0 - poisson2 * poisson2) / youngsModulus2Pa.coerceAtLeast(1.0)
        val eStar = 1.0 / invEStar

        val invRStar = (1.0 / radius1Meters.coerceAtLeast(1.0e-5)) + (1.0 / radius2Meters.coerceAtLeast(1.0e-5))
        val rStar = 1.0 / invRStar

        val a = cbrt((3.0 * f * rStar) / (4.0 * eStar))
        val p0 = if (a > 1.0e-12) (3.0 * f) / (2.0 * PI * a * a) else 0.0
        val tauMax = 0.31 * p0

        val wearVol = (archardWearCoeffK.coerceAtLeast(0.0) * f * slidingDistanceMeters.coerceAtLeast(0.0)) /
            softerSurfaceHardnessPa.coerceAtLeast(1.0)

        return HertzContactAndWearResult(
            effectiveModulusPa = eStar,
            contactRadiusMeters = a,
            maxContactPressurePa = p0,
            maxSubsurfaceShearPa = tauMax,
            archardWearVolumeM3 = wearVol,
        )
    }

    /**
     * Basquin / Wöhler S–N curve: N_f = N_ref * (sigma_ref / sigma_amp)^m,
     * Palmgren–Miner linear damage accumulation D = sum(n_i / N_i),
     * and Paris' law fatigue crack growth: da/dN = C * (Delta_K)^m_paris.
     */
    @JvmStatic
    fun evaluateFatigueAndParisCrack(
        stressAmplitudePa: Double,
        enduranceLimitPa: Double,
        referenceStressAt1e6CyclesPa: Double,
        appliedCycles: Double,
        priorMinerDamage: Double = 0.0,
        basquinExponentM: Double = 8.0,
        crackHalfLengthMeters: Double = 0.0005,
        parisConstantC: Double = 1.0e-11,
        parisExponentM: Double = 3.0,
    ): FatigueAndCrackGrowthResult {
        val sigma = stressAmplitudePa.coerceAtLeast(0.0)
        val nf = if (sigma <= enduranceLimitPa) {
            Double.POSITIVE_INFINITY
        } else {
            1.0e6 * (referenceStressAt1e6CyclesPa.coerceAtLeast(1.0) / sigma).pow(basquinExponentM.coerceAtLeast(2.0))
        }

        val addedDamage = if (nf.isInfinite()) 0.0 else appliedCycles.coerceAtLeast(0.0) / nf.coerceAtLeast(1.0)
        val totalDamage = priorMinerDamage.coerceAtLeast(0.0) + addedDamage

        // Stress intensity factor range Delta_K (MPa*sqrt(m) for standard Paris C units)
        val deltaKMpaSqrtM = (2.0 * sigma / 1.0e6) * sqrt(PI * crackHalfLengthMeters.coerceAtLeast(1.0e-7))
        val daDn = parisConstantC.coerceAtLeast(0.0) * deltaKMpaSqrtM.pow(parisExponentM)

        return FatigueAndCrackGrowthResult(
            cyclesToFailureNf = nf,
            minerCumulativeDamage = totalDamage,
            fatigueFailurePredicted = totalDamage >= 1.0,
            parisCrackGrowthPerCycleMeters = daDn,
        )
    }

    /**
     * Unified Contact Material Transfer law (explains graphite pencil on paper, chalk on slate,
     * ink/marker wetting, and diamond/steel scratching glass — ZERO hardcoded tool items):
     * - If liquid ink/pigment wets the surface (contactAngle < 90°): leaves a continuous wetted mark.
     * - If solid tool hardness H_tool < substrate hardness H_sub (e.g. graphite/chalk on paper/board):
     *   Archard micro-wear transfers a visible layer of the tool onto the substrate (writing!).
     * - If H_tool > H_sub * 1.15 (e.g. diamond/quartz on glass/metal): tool scores/scratches the substrate.
     */
    @JvmStatic
    fun evaluateContactMaterialTransfer(
        toolMohsHardness: Double,
        substrateMohsHardness: Double,
        toolDensityKgPerM3: Double,
        normalForceNewtons: Double,
        strokeLengthMeters: Double,
        substrateRoughnessFactor: Double = 1.0,
        isLiquidInkWetting: Boolean = false,
        wettingContactAngleDeg: Double = 30.0,
    ): ContactMaterialTransferResult {
        if (isLiquidInkWetting && wettingContactAngleDeg < 90.0) {
            val inkGrams = (0.002 * strokeLengthMeters.coerceAtLeast(0.0) * (1.0 - wettingContactAngleDeg / 120.0))
                .coerceAtLeast(0.0)
            return ContactMaterialTransferResult(
                transferMode = "LIQUID_WETTING_MARK",
                transferredMassGrams = inkGrams,
                leavesVisibleMark = inkGrams >= 1.0e-5,
                scratchesSubstrate = false,
            )
        }

        val hToolPa = (toolMohsHardness.coerceAtLeast(0.5).pow(3.0) * 1.0e7)
        val rough = substrateRoughnessFactor.coerceIn(0.05, 5.0)
        return when {
            toolMohsHardness < substrateMohsHardness -> {
                // Soft solid transfers onto rougher/harder surface (pencil graphite, chalk, talc)
                val wearVolM3 = (5.0e-3 * rough * normalForceNewtons.coerceAtLeast(0.0) * strokeLengthMeters.coerceAtLeast(0.0)) / hToolPa
                val massGrams = wearVolM3 * toolDensityKgPerM3.coerceAtLeast(500.0) * 1_000.0
                ContactMaterialTransferResult(
                    transferMode = "ADHESIVE_WRITING_TRANSFER",
                    transferredMassGrams = massGrams,
                    leavesVisibleMark = massGrams >= 1.0e-5,
                    scratchesSubstrate = false,
                )
            }
            toolMohsHardness > substrateMohsHardness * 1.15 -> {
                ContactMaterialTransferResult(
                    transferMode = "ABRASIVE_SCRATCH_ENGRAVING",
                    transferredMassGrams = 0.0,
                    leavesVisibleMark = normalForceNewtons >= 0.5 && strokeLengthMeters > 0.0,
                    scratchesSubstrate = true,
                )
            }
            else -> ContactMaterialTransferResult(
                transferMode = "NO_SIGNIFICANT_TRANSFER",
                transferredMassGrams = 0.0,
                leavesVisibleMark = false,
                scratchesSubstrate = false,
            )
        }
    }

    /**
     * Multi-step contact pickup & deposition decay (footprints tracking sand, mud, snow, chalk dust,
     * or chemical/radioactive powder indoors):
     * Each step deposits fraction f_dep of carried mass onto the floor:
     *   deposited(k) = m_0 * f_dep * (1 - f_dep)^(k - 1), remaining(k) = m_0 * (1 - f_dep)^k.
     */
    @JvmStatic
    fun evaluateFootprintStepDecay(
        initialCarriedMassGrams: Double,
        stepNumberK: Int,
        depositFractionPerStep: Double = 0.28,
        visibilityThresholdGrams: Double = 0.05,
    ): FootprintTransferStepResult {
        val k = stepNumberK.coerceAtLeast(1)
        val f = depositFractionPerStep.coerceIn(0.01, 0.99)
        val m0 = initialCarriedMassGrams.coerceAtLeast(0.0)
        val remainingBefore = m0 * (1.0 - f).pow((k - 1).toDouble())
        val deposited = remainingBefore * f
        val remainingAfter = remainingBefore - deposited
        return FootprintTransferStepResult(
            depositedMassGrams = deposited,
            remainingCarriedMassGrams = remainingAfter,
            footprintVisible = deposited >= visibilityThresholdGrams,
        )
    }
}
