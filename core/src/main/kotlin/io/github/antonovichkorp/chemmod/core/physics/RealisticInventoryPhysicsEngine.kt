package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.max

enum class EncumbranceTier {
    UNENCUMBERED,
    MODERATE_LOAD,
    HEAVY_LOAD,
    OVERLOADED,
    IMMOBILIZED,
}

/**
 * First-principles human carry-weight & bulk-volume biomechanics assessment (ZERO item tables).
 * Derives movement speed multiplier, jump penalty, exhaustion rate, and liftability strictly from
 * total carried mass (kg), bulk volume (liters), and container ergonomics (bare hands vs sack vs backpack).
 */
data class InventoryLoadAssessment(
    val totalMassKg: Double,
    val totalVolumeLiters: Double,
    val maxComfortableMassKg: Double,
    val maxLiftableMassKg: Double,
    val maxVolumeLiters: Double,
    val tier: EncumbranceTier,
    val speedMultiplier: Double,
    val canSprint: Boolean,
    val exhaustionMultiplier: Double,
    val volumeExceeded: Boolean,
)

object RealisticInventoryPhysicsEngine {

    /**
     * Evaluates human carry load from total mass (kg) and bulk volume (liters).
     * - Bare hands / pockets: ~25 kg comfortable, ~60 kg max lift, ~24 L bulk volume.
     * - Field sack / rucksack adds volume & weight-distribution leverage; expedition frame backpack
     *   transfers load to hips (+20 kg comfortable, +35 kg max lift, +45 L volume).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateCarryLoad(
        totalMassKg: Double,
        totalVolumeLiters: Double,
        bonusComfortableMassKg: Double = 0.0,
        bonusMaxMassKg: Double = 0.0,
        bonusVolumeLiters: Double = 0.0,
    ): InventoryLoadAssessment {
        val m = max(0.0, totalMassKg)
        val v = max(0.0, totalVolumeLiters)
        val comfortable = 25.0 + max(0.0, bonusComfortableMassKg)
        val maxLift = 65.0 + max(0.0, bonusMaxMassKg)
        val maxVol = 28.0 + max(0.0, bonusVolumeLiters)
        val volExceeded = v > maxVol

        val ratio = m / comfortable
        val tier = when {
            m > maxLift * 1.25 -> EncumbranceTier.IMMOBILIZED
            m > maxLift -> EncumbranceTier.OVERLOADED
            m > comfortable * 1.45 -> EncumbranceTier.HEAVY_LOAD
            m > comfortable -> EncumbranceTier.MODERATE_LOAD
            else -> EncumbranceTier.UNENCUMBERED
        }

        val speedMult = when (tier) {
            EncumbranceTier.UNENCUMBERED -> if (volExceeded) 0.90 else 1.0
            EncumbranceTier.MODERATE_LOAD -> (1.0 - 0.18 * (ratio - 1.0)).coerceIn(0.75, 0.95)
            EncumbranceTier.HEAVY_LOAD -> 0.62
            EncumbranceTier.OVERLOADED -> 0.32
            EncumbranceTier.IMMOBILIZED -> 0.08
        }

        val canSprint = tier == EncumbranceTier.UNENCUMBERED && !volExceeded
        val exhaustionMult = 1.0 + (m / comfortable).coerceAtLeast(0.0) * 0.65

        return InventoryLoadAssessment(
            totalMassKg = m,
            totalVolumeLiters = v,
            maxComfortableMassKg = comfortable,
            maxLiftableMassKg = maxLift,
            maxVolumeLiters = maxVol,
            tier = tier,
            speedMultiplier = speedMult,
            canSprint = canSprint,
            exhaustionMultiplier = exhaustionMult,
            volumeExceeded = volExceeded,
        )
    }

    /**
     * Physiological aerobic/anaerobic stamina step (0..100%) coupled to carried mass, exertion,
     * and local atmospheric O2 / CO2 (hypoxia & hypercapnia in deep unventilated mines!).
     */
    @JvmStatic
    @JvmOverloads
    fun stepStamina(
        currentStaminaPercent: Double,
        dtSeconds: Double,
        isSprinting: Boolean,
        isMoving: Boolean,
        isInWater: Boolean,
        isSwinging: Boolean,
        carriedMassKg: Double,
        ambientO2Fraction: Double = 0.2095,
        ambientCo2Fraction: Double = 0.0004,
    ): Double {
        val dt = dtSeconds.coerceAtLeast(0.0)
        val m = max(0.0, carriedMassKg)
        var drainPerSec = 0.0
        if (isSprinting) drainPerSec += 7.5 + 0.14 * m
        if (isInWater && isMoving) drainPerSec += 4.5 + 0.08 * m
        if (isSwinging) drainPerSec += 3.5
        if (isMoving && m > 20.0) drainPerSec += 0.07 * (m - 20.0)

        // Aerobic recovery scales with O2 partial pressure and drops sharply under CO2 hypercapnia
        val o2Factor = (ambientO2Fraction / 0.2095).coerceIn(0.05, 1.2)
        val co2Penalty = (1.0 - (ambientCo2Fraction / 0.05)).coerceIn(0.10, 1.0)
        val baseRecovery = when {
            isSprinting || (isInWater && isMoving) -> 0.0
            isMoving -> 3.5
            else -> 9.0
        }
        val netRate = (baseRecovery * o2Factor * co2Penalty) - drainPerSec
        return (currentStaminaPercent + netRate * dt).coerceIn(0.0, 100.0)
    }
}
