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
}
