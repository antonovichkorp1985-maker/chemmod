package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class StructuralSupportResult(
    val deadLoadNewtons: Double,
    val compressiveStressPa: Double,
    val bendingStressPa: Double,
    val safetyFactor: Double,
    val isStable: Boolean,
    val maxUnsupportedSpanMeters: Double,
)

data class CarryLoadAssessment(
    val carriedMassKg: Double,
    val maxComfortableKg: Double,
    val maxAbsoluteKg: Double,
    val loadFraction: Double,
    val movementSpeedMultiplier: Double,
    val metabolicBurnKcalPerMin: Double,
    val isOverloaded: Boolean,
)

/**
 * First-principles Structural Load-Bearing & Human Carry-Weight Ergonomics engine (ZERO block tables).
 *
 * - Structural stability: ANY material/block can be load-bearing; stability is computed from its
 *   density rho, compressive/bending strength, supported load above, and horizontal cantilever/beam span.
 * - Human ergonomics: computes walking speed penalty and metabolic calorie burn from carried mass (kg),
 *   local gravity g (supports Moon/Mars via Aeronautics Plus!), and nutrition/stamina factor.
 */
object StructuralAndErgonomicsEngine {
    const val EARTH_GRAVITY = 9.80665

    /**
     * Evaluates whether a structural member of [densityKgPerM3], [compressiveStrengthPa], and
     * [tensileBendingStrengthPa] safely supports [loadAboveKg] across horizontal [spanMeters].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateStructuralSupport(
        densityKgPerM3: Double,
        compressiveStrengthPa: Double,
        tensileBendingStrengthPa: Double,
        spanMeters: Double = 0.0,
        loadAboveKg: Double = 0.0,
        gravityMps2: Double = EARTH_GRAVITY,
    ): StructuralSupportResult {
        val rho = densityKgPerM3.coerceAtLeast(10.0)
        val g = gravityMps2.coerceAtLeast(0.1)
        val selfWeightN = rho * 1.0 * g // 1 m^3 block
        val totalLoadN = selfWeightN + max(0.0, loadAboveKg) * g
        val compStress = totalLoadN / 1.0 // 1 m^2 cross-section

        // Uniformly loaded cantilever/beam bending stress: M = w*L^2/2, I = 1/12, y = 0.5 -> sigma = 3 * w * L^2
        val span = max(0.0, spanMeters)
        val bendStress = if (span > 0.0) 3.0 * totalLoadN * span * span else 0.0

        val sfComp = compressiveStrengthPa / max(1.0, compStress)
        val sfBend = if (bendStress > 0.0) tensileBendingStrengthPa / bendStress else Double.POSITIVE_INFINITY
        val sf = min(sfComp, sfBend)

        val maxSpan = kotlin.math.sqrt(tensileBendingStrengthPa / max(1.0, 3.0 * totalLoadN))
        return StructuralSupportResult(
            deadLoadNewtons = totalLoadN,
            compressiveStressPa = compStress,
            bendingStressPa = bendStress,
            safetyFactor = sf,
            isStable = sf >= 1.0,
            maxUnsupportedSpanMeters = maxSpan,
        )
    }

    /**
     * Evaluates human carry-weight ergonomics in any gravity [gravityMps2] with nutrition/fitness [strengthFactor].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateCarryLoad(
        carriedMassKg: Double,
        strengthFactor: Double = 1.0,
        gravityMps2: Double = EARTH_GRAVITY,
    ): CarryLoadAssessment {
        val gRatio = (gravityMps2 / EARTH_GRAVITY).coerceIn(0.05, 5.0)
        val effectiveWeightKgEq = max(0.0, carriedMassKg) * gRatio
        val comfortable = 30.0 * strengthFactor.coerceIn(0.5, 3.0)
        val absoluteMax = 80.0 * strengthFactor.coerceIn(0.5, 3.0)
        val frac = effectiveWeightKgEq / max(1.0, absoluteMax)

        val speedMult = when {
            effectiveWeightKgEq <= comfortable -> 1.0
            effectiveWeightKgEq >= absoluteMax -> 0.25
            else -> {
                val t = (effectiveWeightKgEq - comfortable) / (absoluteMax - comfortable)
                (1.0 - 0.75 * t.pow(1.2)).coerceIn(0.25, 1.0)
            }
        }
        // Pandolf metabolic walking equation approximation (kcal/min)
        val burn = 3.5 + 0.08 * effectiveWeightKgEq + 0.0012 * effectiveWeightKgEq * effectiveWeightKgEq
        return CarryLoadAssessment(
            carriedMassKg = carriedMassKg,
            maxComfortableKg = comfortable,
            maxAbsoluteKg = absoluteMax,
            loadFraction = frac,
            movementSpeedMultiplier = speedMult,
            metabolicBurnKcalPerMin = burn,
            isOverloaded = effectiveWeightKgEq > comfortable,
        )
    }
}
