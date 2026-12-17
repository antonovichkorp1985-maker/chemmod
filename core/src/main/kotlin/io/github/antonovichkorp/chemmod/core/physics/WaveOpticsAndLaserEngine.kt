package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.sin

data class RefractionResult(
    val refractedAngleRad: Double?,
    val totalInternalReflection: Boolean,
    val criticalAngleRad: Double?,
    val brewsterAngleRad: Double,
)

data class LaserCavityResult(
    val wavelengthNm: Double,
    val thresholdGainPerMeter: Double,
    val achievesLasing: Boolean,
    val outputPowerWatts: Double,
    val beamDivergenceMrad: Double,
)

/**
 * First-principles Wave Optics & Laser Physics engine (ZERO substance tables).
 *
 * Implements Snell's law, total internal reflection (fiber optics), Brewster's polarization angle,
 * diffraction grating equation d*sin(theta) = m*lambda, and Fabry-Pérot laser oscillation threshold
 * (population inversion gain > mirror + cavity losses) — feeding directly into [PhotolithographyEngine].
 */
object WaveOpticsAndLaserEngine {

    /** Snell's law n1 * sin(theta1) = n2 * sin(theta2), critical angle, and Brewster angle. */
    @JvmStatic
    fun evaluateRefraction(n1: Double, n2: Double, incidentAngleRad: Double): RefractionResult {
        val sinTheta2 = (n1 / n2.coerceAtLeast(1.0e-6)) * sin(incidentAngleRad)
        val crit = if (n1 > n2) asin((n2 / n1).coerceIn(-1.0, 1.0)) else null
        val brewster = atan(n2 / n1.coerceAtLeast(1.0e-6))
        return if (kotlin.math.abs(sinTheta2) > 1.0) {
            RefractionResult(null, true, crit, brewster)
        } else {
            RefractionResult(asin(sinTheta2), false, crit, brewster)
        }
    }

    /** Diffraction grating angle theta (rad) for order m: d * sin(theta) = m * lambda. Null if order impossible. */
    @JvmStatic
    fun diffractionGratingAngleRad(gratingSpacingNm: Double, wavelengthNm: Double, orderM: Int): Double? {
        val sinTheta = (orderM * wavelengthNm) / gratingSpacingNm.coerceAtLeast(1.0)
        return if (kotlin.math.abs(sinTheta) > 1.0) null else asin(sinTheta)
    }

    /**
     * Evaluates Fabry-Pérot laser cavity threshold:
     * g_th = alpha_int + (1 / (2 L)) * ln(1 / (R1 * R2)).
     * Lasing starts when small-signal population-inversion gain g_0 > g_th.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateLaserCavity(
        wavelengthNm: Double,
        cavityLengthMeters: Double,
        smallSignalGainPerMeter: Double,
        mirrorReflectivity1: Double = 0.995,
        mirrorReflectivity2: Double = 0.92,
        internalLossPerMeter: Double = 0.05,
        pumpPowerWatts: Double = 100.0,
        beamWaistMm: Double = 1.0,
    ): LaserCavityResult {
        val l = cavityLengthMeters.coerceAtLeast(0.001)
        val rProd = (mirrorReflectivity1 * mirrorReflectivity2).coerceIn(0.01, 0.9999)
        val gTh = internalLossPerMeter + (1.0 / (2.0 * l)) * ln(1.0 / rProd)
        val lasing = smallSignalGainPerMeter > gTh
        val slopeEff = ((1.0 - mirrorReflectivity2) / (1.0 - rProd + 2.0 * internalLossPerMeter * l)).coerceIn(0.05, 0.75)
        val pOut = if (lasing) pumpPowerWatts * slopeEff * (1.0 - gTh / smallSignalGainPerMeter) else 0.0
        // Gaussian diffraction-limited divergence theta = lambda / (pi * w0)
        val divMrad = ((wavelengthNm * 1.0e-9) / (PI * (beamWaistMm * 1.0e-3).coerceAtLeast(1.0e-6))) * 1000.0
        return LaserCavityResult(wavelengthNm, gTh, lasing, pOut, divMrad)
    }
}
