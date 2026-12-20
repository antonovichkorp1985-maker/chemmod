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
}
