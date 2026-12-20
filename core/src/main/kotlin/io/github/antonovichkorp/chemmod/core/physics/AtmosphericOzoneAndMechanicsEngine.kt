package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class OzoneLayerState(
    /** Stratospheric ozone column in Dobson Units (healthy Earth baseline ~300 DU; ozone hole < 220 DU). */
    val ozoneColumnDobsonUnits: Double,
    val isOzoneHole: Boolean,
    /** Surface UV-B multiplier relative to healthy 300 DU atmosphere (increases sharply as O3 drops!). */
    val surfaceUvbMultiplier: Double,
    val radiativeForcingWPerM2: Double,
)

data class TurbineOutputResult(
    val hydraulicOrSteamPowerWatts: Double,
    val shaftTorqueNewtonMeters: Double,
    val angularVelocityRadPerS: Double,
)

data class BeamAndFractureResult(
    val bendingStressPa: Double,
    val griffithFractureStressPa: Double,
    val failsInBendingOrFracture: Boolean,
)

/**
 * First-principles Atmospheric Stratospheric Ozone / Greenhouse Balance & Classical Solid Mechanics engine.
 *
 * Implements:
 *  - Chapman O3 steady-state + catalytic Cl· / Br· / NOx depletion (CFCs -> Cl· + O3 -> ClO + O2)
 *    and Beer-Lambert UV-B amplification at the surface + CO2 logarithmic radiative forcing ΔF = 5.35 ln(C/C0);
 *  - Classical rotational mechanics (turbine shaft power P = tau * omega, torque from fluid/steam jet);
 *  - Euler-Bernoulli beam bending sigma = M * y / I & Griffith brittle fracture sigma_f = sqrt(2 E gamma / (pi a))
 *    (models icebreaking hulls, glass cracks, and structural beams).
 */
object AtmosphericOzoneAndMechanicsEngine {

    /**
     * Evaluates stratospheric ozone column (DU), ozone-hole state, surface UV-B multiplier,
     * and greenhouse radiative forcing (W/m^2) from trace Cl/NOx catalytic loading (ppbv) and CO2 (ppmv).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateAtmosphere(
        stratosphericChlorinePpbv: Double = 0.6, // Pre-industrial ~0.6 ppbv; peak CFC era ~3.5+ ppbv
        stratosphericNoxPpbv: Double = 5.0,
        co2Ppmv: Double = 280.0,
    ): OzoneLayerState {
        val clExcess = max(0.0, stratosphericChlorinePpbv - 0.6)
        val noxExcess = max(0.0, stratosphericNoxPpbv - 5.0)
        // Catalytic destruction reduces Chapman steady-state 300 DU column
        val du = (300.0 * exp(-0.14 * clExcess - 0.015 * noxExcess)).coerceIn(30.0, 450.0)
        // Beer-Lambert UV-B amplification (~1.2% UV-B rise per 1% O3 loss -> power law (300/DU)^1.25)
        val uvbMult = (300.0 / du).pow(1.25)
        // IPCC logarithmic CO2 radiative forcing ΔF = 5.35 * ln(CO2 / 280)
        val forcing = 5.35 * kotlin.math.ln(co2Ppmv.coerceAtLeast(10.0) / 280.0)
        return OzoneLayerState(du, du < 220.0, uvbMult, forcing)
    }

    /** Evaluates shaft torque and mechanical power of a hydro or steam turbine from mass flow & enthalpy/head drop. */
    @JvmStatic
    fun evaluateTurbine(
        massFlowKgPerS: Double,
        specificWorkJPerKg: Double,
        rpm: Double,
        efficiency: Double = 0.85,
    ): TurbineOutputResult {
        val powerW = max(0.0, massFlowKgPerS * specificWorkJPerKg * efficiency.coerceIn(0.05, 0.98))
        val omega = (2.0 * PI * rpm.coerceAtLeast(1.0)) / 60.0
        val torque = powerW / omega
        return TurbineOutputResult(powerW, torque, omega)
    }

    /**
     * Evaluates Euler-Bernoulli bending stress sigma = M * (h/2) / I for a rectangular beam/ice sheet
     * vs Griffith brittle fracture criterion sigma_f = sqrt(2 E gamma_s / (pi * a)).
     */
    @JvmStatic
    fun evaluateBeamAndFracture(
        bendingMomentNm: Double,
        widthMeters: Double,
        thicknessMeters: Double,
        youngsModulusPa: Double,
        surfaceEnergyJPerM2: Double,
        crackHalfLengthMeters: Double,
    ): BeamAndFractureResult {
        val i = (widthMeters * thicknessMeters.pow(3.0)) / 12.0
        val sigmaBend = (kotlin.math.abs(bendingMomentNm) * (thicknessMeters * 0.5)) / i.coerceAtLeast(1.0e-18)
        val sigmaGriffith = sqrt((2.0 * youngsModulusPa * surfaceEnergyJPerM2) / (PI * crackHalfLengthMeters.coerceAtLeast(1.0e-9)))
        return BeamAndFractureResult(sigmaBend, sigmaGriffith, sigmaBend >= sigmaGriffith)
    }
}
