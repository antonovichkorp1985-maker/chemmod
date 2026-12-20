package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

data class DielectricAndEsdResult(
    val electricFieldVPerM: Double,
    val displacementFieldCPerM2: Double,
    val capacitanceFarads: Double,
    val storedEnergyJoules: Double,
    val dielectricBreaksDown: Boolean,
)

data class VacuumTubeEmissionResult(
    val richardsonEmissionCurrentDensityAPerM2: Double,
    val childLangmuirSpaceChargeLimitAPerM2: Double,
    val actualCurrentDensityAPerM2: Double,
    val operatingRegime: String,
)

data class StreakCameraAndRelativisticOpticsResult(
    val electronDeflectionMeters: Double,
    val temporalResolutionSeconds: Double,
    val apparentTransverseSpeedOverC: Double,
    val appearsSuperluminal: Boolean,
)

data class IonocraftAndElectretResult(
    val ehdIonicWindThrustNewtons: Double,
    val vacuumPropellantlessThrustNewtons: Double,
    val electretSurfaceFieldVPerM: Double,
)

/**
 * First-principles Electrostatics in Matter (Dielectric Polarization, Breakdown, Triboelectric ESD)
 * and Vacuum Electronics (Richardson–Dushman Thermionic Emission & Child–Langmuir 3/2-Power Law).
 *
 * ZERO device/material tables — underpins capacitors, ESD damage, vacuum tubes (diodes/triodes),
 * cathode-ray tubes (CRTs), and X-ray tubes.
 */
object DielectricsAndVacuumElectronicsEngine {

    const val EPSILON_0 = 8.8541878128e-12
    const val ELEMENTARY_CHARGE_C = 1.602176634e-19
    const val ELECTRON_MASS_KG = 9.1093837015e-31
    const val BOLTZMANN_EV_K = 8.617333262e-5
    /** Universal Richardson constant A_0 ≈ 1.2017e6 A / (m^2 * K^2). */
    const val RICHARDSON_A0 = 1.20173e6

    /**
     * Parallel-plate dielectric polarization D = eps_0 * eps_r * E, capacitance C = eps_0 * eps_r * A / d,
     * stored electrostatic / ESD energy U = 0.5 * C * V^2, and dielectric breakdown check.
     */
    @JvmStatic
    fun evaluateDielectricAndEsd(
        voltageVolts: Double,
        plateAreaM2: Double,
        thicknessMeters: Double,
        relativePermittivityEpsR: Double,
        dielectricStrengthVPerM: Double,
    ): DielectricAndEsdResult {
        val d = thicknessMeters.coerceAtLeast(1.0e-9)
        val v = kotlin.math.abs(voltageVolts)
        val epsR = relativePermittivityEpsR.coerceAtLeast(1.0)
        val eField = v / d
        val dField = EPSILON_0 * epsR * eField
        val cap = (EPSILON_0 * epsR * plateAreaM2.coerceAtLeast(0.0)) / d
        val energy = 0.5 * cap * v * v
        return DielectricAndEsdResult(
            electricFieldVPerM = eField,
            displacementFieldCPerM2 = dField,
            capacitanceFarads = cap,
            storedEnergyJoules = energy,
            dielectricBreaksDown = eField >= dielectricStrengthVPerM.coerceAtLeast(1.0),
        )
    }

    /**
     * Electric current in vacuum (vacuum diode / CRT / X-ray tube):
     * - Richardson–Dushman thermionic emission: J_R = A * T^2 * exp(-Phi / (k_B * T))
     * - Child–Langmuir space-charge limit: J_CL = (4 * eps_0 / 9) * sqrt(2*e/m_e) * V^(3/2) / d^2
     * Actual vacuum diode current density is min(J_R, J_CL).
     */
    @JvmStatic
    fun evaluateVacuumDiode(
        cathodeTempKelvin: Double,
        cathodeWorkFunctionEv: Double,
        anodeVoltageVolts: Double,
        cathodeAnodeGapMeters: Double,
        richardsonCorrectionLambda: Double = 0.5,
    ): VacuumTubeEmissionResult {
        val t = cathodeTempKelvin.coerceAtLeast(200.0)
        val aEff = RICHARDSON_A0 * richardsonCorrectionLambda.coerceIn(0.05, 1.0)
        val jRich = aEff * t * t * exp((-cathodeWorkFunctionEv.coerceAtLeast(0.1) / (BOLTZMANN_EV_K * t)).coerceAtLeast(-80.0))

        val v = anodeVoltageVolts.coerceAtLeast(0.0)
        val d = cathodeAnodeGapMeters.coerceAtLeast(1.0e-5)
        val jChild = (4.0 * EPSILON_0 / 9.0) * sqrt(2.0 * ELEMENTARY_CHARGE_C / ELECTRON_MASS_KG) *
            (v.pow(1.5) / (d * d))

        val actual = minOf(jRich, jChild)
        val regime = when {
            v <= 0.0 -> "CUTOFF_REVERSE_BIAS"
            jChild < jRich -> "SPACE_CHARGE_LIMITED_CHILD_LANGMUIR"
            else -> "TEMPERATURE_LIMITED_SATURATION"
        }

        return VacuumTubeEmissionResult(
            richardsonEmissionCurrentDensityAPerM2 = jRich,
            childLangmuirSpaceChargeLimitAPerM2 = jChild,
            actualCurrentDensityAPerM2 = actual,
            operatingRegime = regime,
        )
    }

    /**
     * Streak-camera / CRT transverse electrostatic beam deflection:
     *   y = (e * E * L^2) / (2 * m_e * v_0^2)
     * Converts femtosecond/picosecond time into spatial screen position, plus relativistic
     * apparent superluminal transverse velocity: beta_app = beta * sin(theta) / (1 - beta * cos(theta)).
     */
    @JvmStatic
    fun evaluateStreakDeflectionAndApparentSpeed(
        deflectionFieldVPerM: Double,
        plateLengthMeters: Double,
        electronSpeedMPerS: Double,
        sweepSpeedMPerS: Double,
        spatialPixelPitchMeters: Double,
        emitterBetaOverC: Double,
        viewingAngleRad: Double,
    ): StreakCameraAndRelativisticOpticsResult {
        val v0 = electronSpeedMPerS.coerceAtLeast(1.0e4)
        val l = plateLengthMeters.coerceAtLeast(0.0)
        val y = (ELEMENTARY_CHARGE_C * kotlin.math.abs(deflectionFieldVPerM) * l * l) / (2.0 * ELECTRON_MASS_KG * v0 * v0)
        val dtRes = spatialPixelPitchMeters.coerceAtLeast(1.0e-9) / sweepSpeedMPerS.coerceAtLeast(1.0)

        val beta = emitterBetaOverC.coerceIn(0.0, 0.999999)
        val betaApp = (beta * kotlin.math.sin(viewingAngleRad)) /
            (1.0 - beta * kotlin.math.cos(viewingAngleRad)).coerceAtLeast(1.0e-9)

        return StreakCameraAndRelativisticOpticsResult(
            electronDeflectionMeters = y,
            temporalResolutionSeconds = dtRes,
            apparentTransverseSpeedOverC = betaApp,
            appearsSuperluminal = betaApp > 1.0,
        )
    }

    /**
     * Electrohydrodynamic (EHD) ionic wind thrust (Biefeld–Brown ionocraft in air: F = I * d / mu_ion)
     * vs momentum conservation in hard vacuum (propellantless thrust = 0.0 N),
     * plus quasi-permanent electret polarization surface field E = sigma / eps_0.
     */
    @JvmStatic
    fun evaluateIonocraftAndElectret(
        coronaCurrentAmps: Double,
        electrodeGapMeters: Double,
        ambientPressurePa: Double,
        ionMobilityM2PerVsAt1Atm: Double = 2.0e-4,
        electretSurfaceChargeCPerM2: Double = 1.0e-4,
    ): IonocraftAndElectretResult {
        val pFrac = (ambientPressurePa.coerceAtLeast(0.0) / 101_325.0).coerceIn(0.0, 10.0)
        // In air, EHD thrust scales with I * d / mu; in hard vacuum (p -> 0), no ions exist -> thrust -> 0
        val ehdThrust = if (pFrac < 1.0e-4) {
            0.0
        } else {
            (coronaCurrentAmps.coerceAtLeast(0.0) * electrodeGapMeters.coerceAtLeast(0.0) /
                ionMobilityM2PerVsAt1Atm.coerceAtLeast(1.0e-6)) * minOf(1.0, pFrac)
        }
        val electretField = kotlin.math.abs(electretSurfaceChargeCPerM2) / EPSILON_0
        return IonocraftAndElectretResult(
            ehdIonicWindThrustNewtons = ehdThrust,
            vacuumPropellantlessThrustNewtons = 0.0,
            electretSurfaceFieldVPerM = electretField,
        )
    }
}
