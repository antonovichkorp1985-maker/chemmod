package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class RadarDetectionResult(
    val receivedPowerWatts: Double,
    val maxDetectionRangeMeters: Double,
    val radioHorizonMeters: Double,
    val effectiveRangeMeters: Double,
    val effectiveRcsM2: Double,
    val scatteringRegime: String,
    val dopplerShiftHz: Double,
    val isDetectableAboveClutter: Boolean,
)

data class PhasedArrayResult(
    val interElementPhaseShiftRad: Double,
    val beamwidthRad: Double,
    val beamwidthDeg: Double,
    val arrayGainLinear: Double,
    val arrayGainDb: Double,
    val gratingLobeFree: Boolean,
)

data class LpiChannelResult(
    val thermalNoiseWatts: Double,
    val shannonCapacityBps: Double,
    val nyquistMinSampleRateHz: Double,
    val receivedSnrLinear: Double,
    val receivedSnrDb: Double,
    val atmosphericAttenuationDb: Double,
    val lpiUndetectableByWidebandEsm: Boolean,
)

data class TdoaGeolocationResult(
    val timeDifferenceSeconds: Double,
    val rangeDifferenceMeters: Double,
    val estimatedPositionErrorMeters: Double,
)

/**
 * First-principles Radar, Phased-Array (PESA/AESA/MESA), Stealth/RCS, LPI Datalink,
 * RF Propagation, Information Theory (Shannon–Hartley / Nyquist), and Passive TDOA engine.
 *
 * ZERO hardcoded aircraft or hardware tables — every outcome follows from Maxwell's equations,
 * Friis/Radar range equations, atmospheric spectroscopy, and statistical signal theory.
 */
object RadarAndRfElectrodynamicsEngine {

    const val SPEED_OF_LIGHT_M_S = 299_792_458.0
    const val BOLTZMANN_J_K = 1.380649e-23
    const val EARTH_EFFECTIVE_RADIUS_M = 8_495_000.0 // 4/3 Earth radius accounting for standard RF refraction

    /**
     * Radio horizon distance (m) between two altitudes h1 and h2 (m) over a curved planet
     * with standard atmospheric refraction (4/3 Earth radius -> d_km ≈ 4.12*(sqrt(h1) + sqrt(h2))).
     */
    @JvmStatic
    fun radioHorizonMeters(
        altitude1Meters: Double,
        altitude2Meters: Double,
        effectivePlanetRadiusMeters: Double = EARTH_EFFECTIVE_RADIUS_M,
    ): Double {
        val h1 = altitude1Meters.coerceAtLeast(0.0)
        val h2 = altitude2Meters.coerceAtLeast(0.0)
        val r = effectivePlanetRadiusMeters.coerceAtLeast(1_000.0)
        return sqrt(2.0 * r * h1) + sqrt(2.0 * r * h2)
    }

    /**
     * Wavelength-dependent RCS scaling:
     * When characteristic target dimension L is comparable to radar wavelength lambda (Mie/resonance regime,
     * e.g. L-band/VHF vs stealth shaping designed for X-band), radar-absorbent shaping loses effectiveness.
     */
    @JvmStatic
    fun effectiveRcsM2(
        opticalRcsM2: Double,
        characteristicLengthMeters: Double,
        wavelengthMeters: Double,
    ): Pair<Double, String> {
        val base = opticalRcsM2.coerceAtLeast(1.0e-6)
        val ratio = (2.0 * PI * characteristicLengthMeters.coerceAtLeast(0.05)) / wavelengthMeters.coerceAtLeast(1.0e-4)
        return when {
            ratio < 1.0 -> {
                // Rayleigh regime: sigma ~ (2*pi*L/lambda)^4
                val rayleigh = base * ratio.pow(4.0)
                rayleigh.coerceAtLeast(1.0e-7) to "RAYLEIGH"
            }
            ratio <= 12.0 -> {
                // Resonance / Mie regime (L-band / VHF vs stealth aircraft): stealth shaping degrades strongly
                val resonanceBoost = 1.0 + 18.0 * exp(-((ratio - 3.5) * (ratio - 3.5)) / 10.0)
                (base * resonanceBoost) to "MIE_RESONANCE"
            }
            else -> base to "OPTICAL"
        }
    }

    /**
     * Monostatic Radar Range Equation + Radio Horizon + Doppler MTI/AMTI clutter filter.
     * P_r = (P_t * G^2 * lambda^2 * sigma) / ((4*pi)^3 * R^4 * L)
     */
    @JvmStatic
    fun evaluateRadarDetection(
        transmitPowerWatts: Double,
        antennaGainLinear: Double,
        frequencyHz: Double,
        opticalRcsM2: Double,
        targetCharacteristicLengthMeters: Double,
        rangeMeters: Double,
        minDetectableSignalWatts: Double,
        radarAltitudeMeters: Double,
        targetAltitudeMeters: Double,
        radialVelocityMetersPerSec: Double,
        systemLossLinear: Double = 2.0,
        clutterRejectionMinDopplerHz: Double = 40.0,
    ): RadarDetectionResult {
        val f = frequencyHz.coerceAtLeast(1.0e5)
        val lambda = SPEED_OF_LIGHT_M_S / f
        val r = rangeMeters.coerceAtLeast(1.0)
        val g = antennaGainLinear.coerceAtLeast(1.0)
        val loss = systemLossLinear.coerceAtLeast(1.0)
        val (effRcs, regime) = effectiveRcsM2(opticalRcsM2, targetCharacteristicLengthMeters, lambda)

        val fourPiCubed = (4.0 * PI).pow(3.0)
        val pRx = (transmitPowerWatts.coerceAtLeast(0.0) * g * g * lambda * lambda * effRcs) /
            (fourPiCubed * r.pow(4.0) * loss)

        val rMax = (
            (transmitPowerWatts.coerceAtLeast(0.0) * g * g * lambda * lambda * effRcs) /
                (fourPiCubed * minDetectableSignalWatts.coerceAtLeast(1.0e-22) * loss)
            ).pow(0.25)

        val horizon = radioHorizonMeters(radarAltitudeMeters, targetAltitudeMeters)
        val effectiveRange = minOf(rMax, horizon)

        // Two-way radar Doppler shift: f_d = 2 * v_r / lambda
        val dopplerHz = (2.0 * radialVelocityMetersPerSec) / lambda
        val detectable = pRx >= minDetectableSignalWatts &&
            r <= horizon &&
            abs(dopplerHz) >= clutterRejectionMinDopplerHz

        return RadarDetectionResult(
            receivedPowerWatts = pRx,
            maxDetectionRangeMeters = rMax,
            radioHorizonMeters = horizon,
            effectiveRangeMeters = effectiveRange,
            effectiveRcsM2 = effRcs,
            scatteringRegime = regime,
            dopplerShiftHz = dopplerHz,
            isDetectableAboveClutter = detectable,
        )
    }

    /**
     * Phased-array (PESA/AESA/MESA) electronic beam steering:
     * delta_phi = (2*pi*d / lambda) * sin(theta), beamwidth ≈ 0.886 * lambda / D.
     */
    @JvmStatic
    fun evaluatePhasedArray(
        frequencyHz: Double,
        elementSpacingMeters: Double,
        elementCountPerAxis: Int,
        steerAngleRad: Double,
        elementEfficiency: Double = 0.75,
    ): PhasedArrayResult {
        val lambda = SPEED_OF_LIGHT_M_S / frequencyHz.coerceAtLeast(1.0e5)
        val d = elementSpacingMeters.coerceAtLeast(1.0e-4)
        val n = elementCountPerAxis.coerceAtLeast(1)
        val apertureMeters = d * n
        val phaseShift = (2.0 * PI * d / lambda) * sin(steerAngleRad)
        val beamwidthRad = (0.886 * lambda / apertureMeters).coerceAtMost(PI)
        val totalElements = n.toDouble() * n.toDouble()
        val gainLinear = (PI * totalElements * elementEfficiency.coerceIn(0.05, 1.0)).coerceAtLeast(1.0)
        val gainDb = 10.0 * log10(gainLinear)
        // Grating-lobe-free condition: d <= lambda / (1 + |sin(theta)|)
        val gratingFree = d <= lambda / (1.0 + abs(sin(steerAngleRad)))

        return PhasedArrayResult(
            interElementPhaseShiftRad = phaseShift,
            beamwidthRad = beamwidthRad,
            beamwidthDeg = Math.toDegrees(beamwidthRad),
            arrayGainLinear = gainLinear,
            arrayGainDb = gainDb,
            gratingLobeFree = gratingFree,
        )
    }

    /**
     * Specific atmospheric RF attenuation (dB/km) including water-vapor resonance (~22.2 GHz),
     * molecular oxygen absorption band (~60 GHz), and rain scattering (Marshall–Palmer scaling).
     */
    @JvmStatic
    fun atmosphericAttenuationDbPerKm(
        frequencyGhz: Double,
        relativeHumidityFraction: Double = 0.5,
        rainRateMmPerHour: Double = 0.0,
    ): Double {
        val f = frequencyGhz.coerceAtLeast(0.01)
        val rh = relativeHumidityFraction.coerceIn(0.0, 1.0)
        val h2oPeak = 0.18 * rh * exp(-((f - 22.235) * (f - 22.235)) / 18.0)
        val o2Peak = 14.5 * exp(-((f - 60.0) * (f - 60.0)) / 24.0)
        val continuum = 0.0004 * f * f * (0.3 + 0.7 * rh)
        val rain = if (rainRateMmPerHour > 0.0 && f > 1.0) {
            0.0001 * f.pow(2.1) * rainRateMmPerHour.coerceAtLeast(0.0).pow(1.1)
        } else {
            0.0
        }
        return (h2oPeak + o2Peak + continuum + rain).coerceAtLeast(1.0e-5)
    }

    /**
     * Ionospheric plasma critical frequency f_p = 8.98 * sqrt(N_e) (Hz), where N_e is electron density (m^-3).
     * Signals with f < f_p reflect from the ionosphere (over-the-horizon HF communication/radar).
     */
    @JvmStatic
    fun ionosphericPlasmaFrequencyHz(electronDensityPerM3: Double): Double =
        8.97866 * sqrt(electronDensityPerM3.coerceAtLeast(0.0))

    /**
     * LPI (Low Probability of Intercept) / Shannon–Hartley / Nyquist / Friis link budget.
     * Models spread-spectrum frequency hopping (FHSS) and directional Ku-band attenuation (e.g. MADL/IFDL).
     */
    @JvmStatic
    fun evaluateLpiChannel(
        transmitPowerWatts: Double,
        txGainLinear: Double,
        rxGainLinear: Double,
        frequencyGhz: Double,
        distanceMeters: Double,
        signalBandwidthHz: Double,
        receiverTempKelvin: Double = 290.0,
        noiseFigureLinear: Double = 2.0,
        relativeHumidityFraction: Double = 0.5,
        rainRateMmPerHour: Double = 0.0,
        spreadSpectrumProcessingGain: Double = 100.0,
    ): LpiChannelResult {
        val fHz = frequencyGhz.coerceAtLeast(0.001) * 1.0e9
        val lambda = SPEED_OF_LIGHT_M_S / fHz
        val d = distanceMeters.coerceAtLeast(1.0)
        val bw = signalBandwidthHz.coerceAtLeast(1.0)

        val attenDb = atmosphericAttenuationDbPerKm(frequencyGhz, relativeHumidityFraction, rainRateMmPerHour) * (d / 1000.0)
        val attenLinear = 10.0.pow(attenDb / 10.0)
        val fspl = (4.0 * PI * d / lambda).pow(2.0)

        val pRx = (transmitPowerWatts.coerceAtLeast(0.0) * txGainLinear.coerceAtLeast(1.0) * rxGainLinear.coerceAtLeast(1.0)) /
            (fspl * attenLinear)
        val thermalNoise = BOLTZMANN_J_K * receiverTempKelvin.coerceAtLeast(1.0) * bw * noiseFigureLinear.coerceAtLeast(1.0)
        val snrLinear = pRx / thermalNoise.coerceAtLeast(1.0e-30)
        val snrDb = 10.0 * log10(snrLinear.coerceAtLeast(1.0e-30))

        // Shannon–Hartley capacity C = B * log2(1 + SNR)
        val capacityBps = bw * log2(1.0 + snrLinear)
        val nyquistHz = 2.0 * bw

        // Wideband non-cooperative ESM receiver lacks spreading code, seeing SNR / processingGain
        val esmSnr = snrLinear / spreadSpectrumProcessingGain.coerceAtLeast(1.0)
        val lpiHidden = esmSnr < 1.0 // buried below thermal noise floor (0 dB) for an unkeyed intercept receiver

        return LpiChannelResult(
            thermalNoiseWatts = thermalNoise,
            shannonCapacityBps = capacityBps,
            nyquistMinSampleRateHz = nyquistHz,
            receivedSnrLinear = snrLinear,
            receivedSnrDb = snrDb,
            atmosphericAttenuationDb = attenDb,
            lpiUndetectableByWidebandEsm = lpiHidden,
        )
    }

    /**
     * Passive ESM / TDOA (Time Difference of Arrival) geolocation between two synchronized receivers.
     */
    @JvmStatic
    fun evaluateTdoa(
        distanceToSensor1Meters: Double,
        distanceToSensor2Meters: Double,
        timingJitterSeconds: Double,
        geometricDilutionOfPrecision: Double = 2.0,
    ): TdoaGeolocationResult {
        val deltaR = distanceToSensor2Meters - distanceToSensor1Meters
        val deltaT = deltaR / SPEED_OF_LIGHT_M_S
        val posError = SPEED_OF_LIGHT_M_S * timingJitterSeconds.coerceAtLeast(1.0e-12) *
            geometricDilutionOfPrecision.coerceAtLeast(1.0)
        return TdoaGeolocationResult(
            timeDifferenceSeconds = deltaT,
            rangeDifferenceMeters = deltaR,
            estimatedPositionErrorMeters = posError,
        )
    }
}
