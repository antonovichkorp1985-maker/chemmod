package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class AcousticBoundaryResult(
    val impedance1Rayl: Double,
    val impedance2Rayl: Double,
    val intensityReflectionCoeff: Double,
    val intensityTransmissionCoeff: Double,
)

data class SonarEchoResult(
    val roundTripTimeSeconds: Double,
    val detectedRangeMeters: Double,
    val echoIntensityDb: Double,
    val isDetectable: Boolean,
)

/**
 * First-principles Acoustics, Mechanical Waves, and Ultrasound engine (ZERO substance tables).
 *
 * Implements:
 *  - Wave speed in solids (c = sqrt(E / rho)), liquids (c = sqrt(K / rho)), and gases;
 *  - Acoustic impedance Z = rho * c & boundary reflection/transmission R = ((Z2 - Z1)/(Z2 + Z1))^2
 *    (explains why ultrasonic NDT needs coupling gel and why submarine SONAR reflects off steel hulls);
 *  - Relativistic/classical acoustic Doppler shift f' = f * (c + v_obs) / (c - v_src);
 *  - Sound intensity level in decibels (dB) with geometric 1/r^2 spreading + Stokes absorption;
 *  - Standing-wave pipe/string resonance f_n = n * c / (2 * L) & SONAR / ultrasonic ranging.
 */
object AcousticsAndWaveEngine {
    const val REFERENCE_INTENSITY_W_PER_M2 = 1.0e-12

    /** Longitudinal sound speed in a solid or liquid: c = sqrt(modulusPa / densityKgPerM3) in m/s. */
    @JvmStatic
    fun longitudinalWaveSpeedMps(elasticOrBulkModulusPa: Double, densityKgPerM3: Double): Double =
        sqrt(elasticOrBulkModulusPa.coerceAtLeast(1.0) / densityKgPerM3.coerceAtLeast(1.0e-6))

    /** Acoustic impedance Z = rho * c in Pa·s/m (Rayls). */
    @JvmStatic
    fun acousticImpedanceRayl(densityKgPerM3: Double, soundSpeedMps: Double): Double =
        densityKgPerM3.coerceAtLeast(0.0) * soundSpeedMps.coerceAtLeast(0.0)

    /** Normal-incidence reflection & transmission coefficients across an acoustic boundary (Z1 -> Z2). */
    @JvmStatic
    fun evaluateBoundary(z1Rayl: Double, z2Rayl: Double): AcousticBoundaryResult {
        val sum = (z1Rayl + z2Rayl).coerceAtLeast(1.0e-12)
        val r = ((z2Rayl - z1Rayl) / sum).pow(2.0).coerceIn(0.0, 1.0)
        return AcousticBoundaryResult(z1Rayl, z2Rayl, r, 1.0 - r)
    }

    /** Acoustic Doppler shift: positive vObserver moves toward source; positive vSource moves toward observer. */
    @JvmStatic
    fun dopplerObservedFrequencyHz(
        sourceFreqHz: Double,
        soundSpeedMps: Double,
        observerTowardSourceMps: Double,
        sourceTowardObserverMps: Double,
    ): Double {
        val c = soundSpeedMps.coerceAtLeast(1.0)
        val denom = (c - sourceTowardObserverMps).coerceAtLeast(1.0e-3)
        return sourceFreqHz * max(0.0, c + observerTowardSourceMps) / denom
    }

    /** Sound intensity level in decibels L = 10 * log10(I / I_0). */
    @JvmStatic
    fun intensityToDecibels(intensityWPerM2: Double): Double =
        10.0 * log10(intensityWPerM2.coerceAtLeast(1.0e-16) / REFERENCE_INTENSITY_W_PER_M2)

    /** Standing-wave harmonic frequency f_n = n * c / (2 * L) for open pipe / vibrating string. */
    @JvmStatic
    fun standingWaveFrequencyHz(harmonicN: Int, soundSpeedMps: Double, lengthMeters: Double): Double =
        (harmonicN.coerceAtLeast(1) * soundSpeedMps) / (2.0 * lengthMeters.coerceAtLeast(1.0e-6))

    /** Active SONAR / ultrasonic flaw-detector echo calculation in water (~1480 m/s) or solid metal. */
    @JvmStatic
    @JvmOverloads
    fun evaluateSonarEcho(
        targetDistanceMeters: Double,
        soundSpeedMps: Double = 1480.0,
        sourceLevelDb: Double = 210.0,
        attenuationDbPerKm: Double = 0.5,
        targetReflectionCoeff: Double = 0.85,
        detectionThresholdDb: Double = 60.0,
    ): SonarEchoResult {
        val d = targetDistanceMeters.coerceAtLeast(0.1)
        val tRound = (2.0 * d) / soundSpeedMps.coerceAtLeast(1.0)
        // Two-way spherical spreading loss 40*log10(R) + absorption + reflection
        val spreadingLoss = 40.0 * log10(max(1.0, d))
        val absorptionLoss = 2.0 * (d / 1000.0) * attenuationDbPerKm
        val reflLoss = -10.0 * log10(targetReflectionCoeff.coerceIn(1.0e-4, 1.0))
        val echoDb = sourceLevelDb - spreadingLoss - absorptionLoss - reflLoss
        return SonarEchoResult(tRound, d, echoDb, echoDb >= detectionThresholdDb)
    }
}
