package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

data class SensorMeasurementResult(
    val indicatedValue: Double,
    val combinedStandardUncertainty: Double,
    val expandedUncertainty95: Double,
    val isSaturated: Boolean,
)

data class WeibullReliabilityResult(
    val reliabilityAtTime: Double,
    val failureProbabilityAtTime: Double,
    val hazardRatePerHour: Double,
    val lifecyclePhase: String,
    val seriesSystemReliability: Double,
    val parallelRedundantReliability: Double,
)

/**
 * First-principles archival data retention & bit-rot physics (ZERO media tables):
 * - Arrhenius thermal erasure tau = tau_0 * exp(E_a / (k_B * T)) (Flash charge-trap leakage,
 *   5D fused-silica birefringent nanogratings, DNA hydrolytic depurination)
 * - Néel–Arrhenius superparamagnetic stability K_u * V / (k_B * T) >= 60 for magnetic grains (HDD/tape)
 *   plus stray magnetic field coercivity demagnetization (B_ext >= mu_0 * H_c)
 * - Optical birefringent retardance Gamma = delta_n * d (5D quartz storage)
 */
data class DataStorageRetentionResult(
    val effectiveBarrierEv: Double,
    val thermalStabilityRatioKbT: Double,
    val estimatedRetentionYears: Double,
    val superparamagneticCollapse: Boolean,
    val demagnetizedByStrayField: Boolean,
    val opticalRetardanceNm: Double,
)

/**
 * First-principles Metrology (GUM Uncertainty Budget, Sensor Bias/Drift/Hysteresis/Lag/Saturation)
 * and Systems Reliability (Weibull Bathtub Curve & Series/Parallel Redundancy) engine.
 *
 * ZERO hardcoded instrument tables.
 */
object MetrologyAndReliabilityEngine {

    /**
     * Models a realistic physical sensor reading vs true measurand:
     * 1st-order dynamic lag (tau), systematic bias, thermal drift, directional hysteresis,
     * range saturation, and GUM combined/expanded uncertainty u_c = sqrt(sum(u_i^2)).
     */
    @JvmStatic
    fun evaluateSensorReading(
        trueValue: Double,
        previousIndicatedValue: Double,
        dtSeconds: Double,
        sensorTimeConstantSeconds: Double,
        systematicBias: Double,
        thermalDriftPerK: Double,
        tempDeltaFromCalibrationK: Double,
        hysteresisHalfBand: Double,
        minRange: Double,
        maxRange: Double,
        typeARepeatabilityStd: Double,
        typeBCalibrationStd: Double,
        quantizationResolutionStep: Double,
    ): SensorMeasurementResult {
        val alpha = if (sensorTimeConstantSeconds > 1.0e-9) {
            1.0 - exp(-dtSeconds.coerceAtLeast(0.0) / sensorTimeConstantSeconds)
        } else {
            1.0
        }
        val laggedTrue = previousIndicatedValue + alpha * (trueValue - previousIndicatedValue)
        val hystSign = if (trueValue >= previousIndicatedValue) -1.0 else 1.0
        val raw = laggedTrue + systematicBias + thermalDriftPerK * tempDeltaFromCalibrationK +
            hystSign * hysteresisHalfBand.coerceAtLeast(0.0)

        val saturated = raw < minRange || raw > maxRange
        val indicated = raw.coerceIn(minRange, maxRange)

        // GUM rectangular distribution for resolution step: u_res = step / sqrt(12)
        val uRes = quantizationResolutionStep.coerceAtLeast(0.0) / sqrt(12.0)
        val uCombined = sqrt(
            typeARepeatabilityStd.pow(2.0) +
                typeBCalibrationStd.pow(2.0) +
                uRes.pow(2.0)
        )

        return SensorMeasurementResult(
            indicatedValue = indicated,
            combinedStandardUncertainty = uCombined,
            expandedUncertainty95 = 2.0 * uCombined,
            isSaturated = saturated,
        )
    }

    /**
     * Weibull reliability R(t) = exp(-(t / eta)^beta), hazard rate h(t), bathtub-curve phase
     * (beta < 1 infant mortality, beta == 1 random, beta > 1 wear-out), and N-component series vs parallel redundancy.
     */
    @JvmStatic
    fun evaluateWeibullReliability(
        operatingHours: Double,
        scaleLifeEtaHours: Double,
        shapeBeta: Double,
        componentCountN: Int = 2,
    ): WeibullReliabilityResult {
        val t = operatingHours.coerceAtLeast(0.0)
        val eta = scaleLifeEtaHours.coerceAtLeast(1.0e-3)
        val beta = shapeBeta.coerceAtLeast(0.1)
        val n = componentCountN.coerceAtLeast(1)

        val r = exp(-(t / eta).pow(beta))
        val f = 1.0 - r
        val h = if (t > 0.0) (beta / eta) * (t / eta).pow(beta - 1.0) else 0.0

        val phase = when {
            beta < 0.95 -> "INFANT_MORTALITY"
            beta <= 1.05 -> "RANDOM_CONSTANT_FAILURE"
            else -> "WEAR_OUT_AGING"
        }

        val rSeries = r.pow(n.toDouble())
        val rParallel = 1.0 - f.pow(n.toDouble())

        return WeibullReliabilityResult(
            reliabilityAtTime = r,
            failureProbabilityAtTime = f,
            hazardRatePerHour = h,
            lifecyclePhase = phase,
            seriesSystemReliability = rSeries,
            parallelRedundantReliability = rParallel,
        )
    }

    /**
     * Kibble (Watt) Balance fundamental mass realization: m * g * v = U * I -> m = (U * I) / (g * v).
     * Links macroscopic mass directly to Planck's constant h via Josephson voltage & Quantum Hall resistance.
     */
    @JvmStatic
    fun kibbleBalanceMassKg(
        inducedVoltageVolts: Double,
        weighingCurrentAmps: Double,
        coilVelocityMPerS: Double,
        localGravityMPerS2: Double = 9.80665,
    ): Double = (kotlin.math.abs(inducedVoltageVolts) * kotlin.math.abs(weighingCurrentAmps)) /
        (localGravityMPerS2.coerceAtLeast(0.01) * kotlin.math.abs(coilVelocityMPerS).coerceAtLeast(1.0e-9))

    /**
     * Unified archival data retention law (Arrhenius + Néel–Arrhenius superparamagnetic limit):
     * - Provide either [activationBarrierEv] (e.g. ~1.05 eV fresh NAND Flash, ~1.3 eV DNA hydrolysis,
     *   ~3.2 eV 5D fused-silica nanogratings) OR magnetic grain anisotropy [magneticAnisotropyJPerM3] * [grainVolumeM3].
     * - [wearPenaltyEv] captures NAND P/E oxide trap degradation or hydrolytic acidity lowering E_a.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateDataStorageRetention(
        temperatureKelvin: Double,
        activationBarrierEv: Double,
        attemptFrequencyHz: Double = 1.0e10,
        wearPenaltyEv: Double = 0.0,
        magneticAnisotropyJPerM3: Double = 0.0,
        grainVolumeM3: Double = 0.0,
        coercivityTesla: Double = Double.POSITIVE_INFINITY,
        externalMagneticFieldTesla: Double = 0.0,
        birefringenceDeltaN: Double = 0.0,
        nanogratingThicknessNm: Double = 0.0,
    ): DataStorageRetentionResult {
        val kBEv = 8.617333262e-5
        val eVToJ = 1.602176634e-19
        val t = temperatureKelvin.coerceAtLeast(4.0)

        val magneticBarrierEv = if (magneticAnisotropyJPerM3 > 0.0 && grainVolumeM3 > 0.0) {
            (magneticAnisotropyJPerM3 * grainVolumeM3) / eVToJ
        } else {
            0.0
        }
        val baseBarrierEv = if (magneticBarrierEv > 0.0) magneticBarrierEv else activationBarrierEv.coerceAtLeast(0.05)
        val effBarrierEv = (baseBarrierEv - wearPenaltyEv.coerceAtLeast(0.0)).coerceAtLeast(0.02)
        val ratioKbT = effBarrierEv / (kBEv * t)

        val secondsPerYear = 31_557_600.0
        val log10TauSec = (ratioKbT / kotlin.math.ln(10.0)) - kotlin.math.log10(attemptFrequencyHz.coerceAtLeast(1.0))
        val retentionYears = if (log10TauSec > 25.0) {
            1.0e18
        } else {
            10.0.pow(log10TauSec) / secondsPerYear
        }

        val superparamagnetic = magneticBarrierEv > 0.0 && ratioKbT < 45.0
        val demagnetized = externalMagneticFieldTesla >= coercivityTesla
        val retardanceNm = birefringenceDeltaN.coerceAtLeast(0.0) * nanogratingThicknessNm.coerceAtLeast(0.0)

        return DataStorageRetentionResult(
            effectiveBarrierEv = effBarrierEv,
            thermalStabilityRatioKbT = ratioKbT,
            estimatedRetentionYears = if (demagnetized) 0.0 else retentionYears,
            superparamagneticCollapse = superparamagnetic,
            demagnetizedByStrayField = demagnetized,
            opticalRetardanceNm = retardanceNm,
        )
    }

    /**
     * Information Theory & Fault-Tolerant Coding (Shannon–Hartley, Reed–Solomon QR/Satellite ECC, & TMR):
     * - Shannon–Hartley channel capacity: C = B * log2(1 + SNR) [bits/sec].
     * - Reed–Solomon (n, k) code over GF(2^m): recovers up to t = (n - k) / 2 corrupted symbols (QR codes, deep space).
     * - Triple Modular Redundancy (TMR): reduces single-bit cosmic-ray SEU failure rate p -> 3*p^2 - 2*p^3!
     */
    data class InformationCodingResult(
        val shannonCapacityBitsPerSec: Double,
        val maxCorrectableSymbols: Int,
        val messageRecoverable: Boolean,
        val tmrFailureProbability: Double,
        val tmrReliabilityGainFactor: Double,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateShannonAndErrorCorrection(
        bandwidthHz: Double,
        signalToNoiseLinear: Double,
        rsTotalSymbolsN: Int = 255,
        rsDataSymbolsK: Int = 223,
        corruptedSymbols: Int = 10,
        singleModuleSeuProbability: Double = 1.0e-4,
    ): InformationCodingResult {
        val b = bandwidthHz.coerceAtLeast(0.0)
        val snr = signalToNoiseLinear.coerceAtLeast(0.0)
        val capacity = b * (kotlin.math.ln(1.0 + snr) / kotlin.math.ln(2.0))

        val n = rsTotalSymbolsN.coerceAtLeast(3)
        val k = rsDataSymbolsK.coerceIn(1, n)
        val t = (n - k) / 2
        val recoverable = corruptedSymbols.coerceAtLeast(0) <= t

        val p = singleModuleSeuProbability.coerceIn(0.0, 1.0)
        val pTmr = (3.0 * p * p - 2.0 * p * p * p).coerceIn(0.0, 1.0)
        val gain = if (pTmr > 1.0e-18) p / pTmr else Double.POSITIVE_INFINITY
        return InformationCodingResult(
            shannonCapacityBitsPerSec = capacity,
            maxCorrectableSymbols = t,
            messageRecoverable = recoverable,
            tmrFailureProbability = pTmr,
            tmrReliabilityGainFactor = gain,
        )
    }
}
