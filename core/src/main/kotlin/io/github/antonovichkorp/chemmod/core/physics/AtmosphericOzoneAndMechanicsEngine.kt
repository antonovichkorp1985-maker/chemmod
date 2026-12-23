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

    /**
     * Seismology & Plate Tectonics (ZERO tables):
     * - Seismic moment M_0 = mu * A * D, moment magnitude M_w = (2/3) * log10(M_0) - 6.07
     * - Released seismic energy E = 10^(4.8 + 1.5 * M_w) [J] (+1 magnitude = 31.6x energy!)
     * - Elastic wave speeds: P-wave v_P = sqrt((K + 4G/3) / rho), S-wave v_S = sqrt(G / rho) (0 in liquid core!)
     * - P-to-S arrival warning delay dt = distance * (1/v_S - 1/v_P).
     */
    data class SeismicEventResult(
        val seismicMomentNm: Double,
        val momentMagnitudeMw: Double,
        val seismicEnergyJoules: Double,
        val pWaveSpeedMPerS: Double,
        val sWaveSpeedMPerS: Double,
        val sWaveBlockedByLiquid: Boolean,
        val psArrivalWarningSeconds: Double,
    )

    @JvmStatic
    fun evaluateEarthquakeAndSeismicWaves(
        rockShearModulusPa: Double,
        rockBulkModulusPa: Double,
        rockDensityKgPerM3: Double,
        faultAreaM2: Double,
        faultSlipMeters: Double,
        epicenterDistanceMeters: Double,
    ): SeismicEventResult {
        val g = rockShearModulusPa.coerceAtLeast(0.0)
        val k = rockBulkModulusPa.coerceAtLeast(1.0e6)
        val rho = rockDensityKgPerM3.coerceAtLeast(100.0)
        val m0 = (g.coerceAtLeast(1.0e6) * faultAreaM2.coerceAtLeast(1.0) * faultSlipMeters.coerceAtLeast(1.0e-4))
        val mw = (2.0 / 3.0) * kotlin.math.log10(m0) - 6.07
        val energyJ = 10.0.pow(4.8 + 1.5 * mw)
        val vP = sqrt((k + (4.0 / 3.0) * g) / rho)
        val vS = sqrt(g / rho)
        val blocked = g <= 1.0 // Liquid outer core / magma cannot support shear S-waves!
        val warningSec = if (!blocked && vS > 1.0) {
            epicenterDistanceMeters.coerceAtLeast(0.0) * (1.0 / vS - 1.0 / vP)
        } else {
            Double.POSITIVE_INFINITY
        }
        return SeismicEventResult(m0, mw, energyJ, vP, vS, blocked, warningSec)
    }

    /**
     * Volcanology & Magma Rheology (ZERO volcano tables):
     * - Polymerized Si-O-Si network makes magma viscosity grow exponentially with silica (SiO2) fraction:
     *   basalt (~50% SiO2, eta ~ 10^2 Pa*s) degasses calmly -> effusive lava flow;
     *   rhyolite/andesite (~70% SiO2, eta ~ 10^7..10^9 Pa*s) traps H2O/CO2/SO2 bubbles -> explosive Plinian eruption!
     */
    data class VolcanicEruptionResult(
        val log10MagmaViscosityPaS: Double,
        val eruptionStyle: String,
        val explosiveFragmentation: Boolean,
        val stratosphericSo2WinterRisk: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateVolcanicMagmaEruption(
        silicaMassFractionSiO2: Double,
        dissolvedGasMassFraction: Double,
        magmaTempKelvin: Double = 1_250.0,
    ): VolcanicEruptionResult {
        val sio2 = silicaMassFractionSiO2.coerceIn(0.40, 0.80)
        val gas = dissolvedGasMassFraction.coerceIn(0.0, 0.12)
        val t = magmaTempKelvin.coerceIn(900.0, 1_600.0)
        // Silica polymerization + Arrhenius temperature dependence of silicate melt viscosity
        val log10Eta = (2.0 + 25.0 * (sio2 - 0.48) - 4.0 * gas * 10.0 + 3.0 * (1_350.0 - t) / 400.0).coerceIn(1.0, 11.0)
        val explosive = log10Eta >= 5.0 && gas >= 0.025
        val style = when {
            log10Eta >= 6.5 && gas >= 0.04 -> "EXPLOSIVE_PLINIAN_PYROCLASTIC"
            explosive -> "EXPLOSIVE_VULCANIAN_STROMBOLIAN"
            else -> "EFFUSIVE_BASALTIC_LAVA_FLOW"
        }
        return VolcanicEruptionResult(
            log10MagmaViscosityPaS = log10Eta,
            eruptionStyle = style,
            explosiveFragmentation = explosive,
            stratosphericSo2WinterRisk = style == "EXPLOSIVE_PLINIAN_PYROCLASTIC",
        )
    }

    /**
     * Real Silicate Magma / Lava Chemistry & Igneous Crystallization (replacing generic "vanilla lava"):
     * Derives liquidus/solidus temperatures, melt density, viscosity, volatile outgassing ratios
     * (H2O, CO2, SO2, H2S), and solidified rock type (OBSIDIAN / BASALT / ANDESITE / RHYOLITE / GRANITE)
     * strictly from SiO2 polymerization, FeO+MgO mafic fraction, dissolved H2O, and cooling rate.
     */
    data class MagmaChemistryResult(
        val liquidusTempK: Double,
        val solidusTempK: Double,
        val meltDensityKgPerM3: Double,
        val log10ViscosityPaS: Double,
        val isMolten: Boolean,
        val solidifiedRockType: String,
        val so2OutgassingFraction: Double,
        val co2OutgassingFraction: Double,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateSilicateMagmaChemistry(
        silicaMassFractionSiO2: Double,
        maficFeoMgoFraction: Double = 0.18,
        dissolvedWaterFraction: Double = 0.02,
        temperatureKelvin: Double = 1_350.0,
        coolingRateKPerSec: Double = 0.5,
    ): MagmaChemistryResult {
        val sio2 = silicaMassFractionSiO2.coerceIn(0.40, 0.78)
        val mafic = maficFeoMgoFraction.coerceIn(0.01, 0.35)
        val h2o = dissolvedWaterFraction.coerceIn(0.0, 0.10)
        // Mafic basalt melts hotter (~1470 K) than felsic rhyolite (~1120 K); dissolved H2O depresses solidus
        val liquidus = (1_520.0 - 1_150.0 * (sio2 - 0.45) + 250.0 * mafic - 1_800.0 * h2o).coerceIn(920.0, 1_650.0)
        val solidus = (liquidus - 160.0).coerceAtLeast(820.0)
        val density = (2_920.0 - 1_650.0 * (sio2 - 0.45) + 400.0 * mafic - 1_200.0 * h2o).coerceIn(2_150.0, 3_050.0)
        val eruption = evaluateVolcanicMagmaEruption(sio2, h2o + 0.01, temperatureKelvin)
        val molten = temperatureKelvin > solidus
        val rockType = when {
            coolingRateKPerSec >= 10.0 -> "OBSIDIAN" // Water-quenched amorphous volcanic glass
            coolingRateKPerSec <= 0.01 && sio2 >= 0.63 -> "GRANITE" // Slow plutonic crystallization
            sio2 < 0.53 -> "BASALT"
            sio2 < 0.63 -> "ANDESITE"
            else -> "RHYOLITE"
        }
        val so2Frac = (0.08 + 0.15 * mafic).coerceIn(0.05, 0.25)
        val co2Frac = (0.12 + 0.20 * (sio2 - 0.45)).coerceIn(0.10, 0.35)
        return MagmaChemistryResult(
            liquidusTempK = liquidus,
            solidusTempK = solidus,
            meltDensityKgPerM3 = density,
            log10ViscosityPaS = eruption.log10MagmaViscosityPaS,
            isMolten = molten,
            solidifiedRockType = rockType,
            so2OutgassingFraction = so2Frac,
            co2OutgassingFraction = co2Frac,
        )
    }
}
