package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

data class StandardAtmosphereState(
    val altitudeMeters: Double,
    val temperatureKelvin: Double,
    val pressurePa: Double,
    val densityKgPerM3: Double,
    val speedOfSoundMPerS: Double,
)

data class AerothermalResult(
    val machNumber: Double,
    val stagnationTemperatureKelvin: Double,
    val stagnationPressurePa: Double,
    val normalShockPressureRatio: Double,
    val normalShockTempRatio: Double,
    val waveDragCoefficientBoost: Double,
    val thermalExpansionDeltaMeters: Double,
    val homologousTemperature: Double,
    val creepRatePerSecond: Double,
    val suffersThermalSoftening: Boolean,
)

data class PropulsionResult(
    val exitAreaToThroatRatio: Double,
    val thrustNewtons: Double,
    val tsiolkovskyDeltaVMPerS: Double,
    val ramjetCompressionRatio: Double,
)

data class HypersonicThermalProtectionResult(
    val convectiveHeatFluxWPerM2: Double,
    val radiativeEquilibriumTempKelvin: Double,
    val effectivePorousConductivityWPerMK: Double,
    val shockPlasmaElectronDensityPerM3: Double,
    val plasmaCutoffFrequencyHz: Double,
    val radioBlackoutOccurs: Boolean,
)

data class SolidPropellantBurnResult(
    val burnRateMetersPerSec: Double,
    val pressureRunawayUnstable: Boolean,
    val canBeThrottledOff: Boolean,
)

data class ElastomerGlassTransitionResult(
    val isGlassyBrittle: Boolean,
    val effectiveYoungsModulusPa: Double,
    val sealComplianceRetained: Boolean,
)

/**
 * First-principles Supersonic Aerothermodynamics, Standard Atmosphere (ISA up to 50 km),
 * Compressible Flow (Rankine–Hugoniot shocks, de Laval nozzle, Ramjet, Tsiolkovsky rocket eq),
 * Differential Thermal Expansion, and High-Temperature Metal Creep engine.
 *
 * ZERO hardcoded aircraft tables — explains why Mach 3.3 @ 26 km heats airframes > 300 °C,
 * softens aluminum (T/Tm > 0.5) while titanium holds, and expands panels in flight.
 */
object SupersonicAerothermodynamicsEngine {

    const val R_AIR_J_KG_K = 287.058
    const val G0_M_S2 = 9.80665
    const val GAMMA_AIR = 1.4

    /**
     * International Standard Atmosphere (ISA) from sea level (0 m) to stratopause (50 km).
     */
    @JvmStatic
    fun standardAtmosphere(altitudeMeters: Double): StandardAtmosphereState {
        val h = altitudeMeters.coerceIn(0.0, 50_000.0)
        val t0 = 288.15
        val p0 = 101_325.0

        val (t, p) = when {
            h <= 11_000.0 -> {
                // Troposphere: lapse rate -6.5 K/km
                val lapse = -0.0065
                val temp = t0 + lapse * h
                val pres = p0 * (temp / t0).pow(-G0_M_S2 / (R_AIR_J_KG_K * lapse))
                temp to pres
            }
            h <= 20_000.0 -> {
                // Lower stratosphere (isothermal 216.65 K)
                val t11 = 216.65
                val p11 = 22_632.06
                val pres = p11 * exp(-G0_M_S2 * (h - 11_000.0) / (R_AIR_J_KG_K * t11))
                t11 to pres
            }
            h <= 32_000.0 -> {
                // Mid stratosphere: +1.0 K/km
                val t20 = 216.65
                val p20 = 5_474.89
                val lapse = 0.001
                val temp = t20 + lapse * (h - 20_000.0)
                val pres = p20 * (temp / t20).pow(-G0_M_S2 / (R_AIR_J_KG_K * lapse))
                temp to pres
            }
            else -> {
                // Upper stratosphere: +2.8 K/km
                val t32 = 228.65
                val p32 = 868.02
                val lapse = 0.0028
                val temp = t32 + lapse * (h - 32_000.0)
                val pres = p32 * (temp / t32).pow(-G0_M_S2 / (R_AIR_J_KG_K * lapse))
                temp to pres
            }
        }
        val rho = p / (R_AIR_J_KG_K * t)
        val a = sqrt(GAMMA_AIR * R_AIR_J_KG_K * t)
        return StandardAtmosphereState(h, t, p, rho, a)
    }

    /**
     * Evaluates stagnation aerodynamic heating, Rankine–Hugoniot normal shock jump,
     * Prandtl–Glauert / supersonic wave drag, linear thermal expansion deltaL = alpha*L*deltaT,
     * and Norton power-law creep at homologous temperature T/Tm.
     */
    @JvmStatic
    fun evaluateAerothermalFlight(
        speedMetersPerSec: Double,
        altitudeMeters: Double,
        structureLengthMeters: Double,
        thermalExpansionCoeffPerK: Double,
        materialMeltingPointKelvin: Double,
        appliedStressPa: Double = 120.0e6,
        recoveryFactor: Double = 0.89, // turbulent boundary layer recovery factor
        gamma: Double = GAMMA_AIR,
    ): AerothermalResult {
        val atm = standardAtmosphere(altitudeMeters)
        val mach = speedMetersPerSec.coerceAtLeast(0.0) / atm.speedOfSoundMPerS
        val m2 = mach * mach

        // Adiabatic wall / stagnation temperature: T_aw = T_inf * (1 + r * (gamma - 1)/2 * M^2)
        val stagTemp = atm.temperatureKelvin * (1.0 + recoveryFactor.coerceIn(0.5, 1.0) * 0.5 * (gamma - 1.0) * m2)
        val stagPres = atm.pressurePa * (1.0 + 0.5 * (gamma - 1.0) * m2).pow(gamma / (gamma - 1.0))

        // Rankine–Hugoniot normal shock ratios for M > 1
        val shockP = if (mach > 1.0) {
            1.0 + (2.0 * gamma / (gamma + 1.0)) * (m2 - 1.0)
        } else {
            1.0
        }
        val shockRho = if (mach > 1.0) {
            ((gamma + 1.0) * m2) / ((gamma - 1.0) * m2 + 2.0)
        } else {
            1.0
        }
        val shockT = shockP / shockRho

        // Transonic/supersonic wave drag factor (Prandtl–Glauert / Ackeret)
        val waveDragBoost = when {
            mach < 0.8 -> 1.0 / sqrt((1.0 - m2).coerceAtLeast(0.05))
            mach <= 1.2 -> 3.2 - 3.0 * kotlin.math.abs(mach - 1.0)
            else -> 1.0 + 1.4 / sqrt((m2 - 1.0).coerceAtLeast(0.1))
        }

        val deltaT = stagTemp - 293.15
        val deltaL = thermalExpansionCoeffPerK * structureLengthMeters.coerceAtLeast(0.0) * deltaT

        val tm = materialMeltingPointKelvin.coerceAtLeast(100.0)
        val homologousT = stagTemp / tm
        // Norton creep: eps_dot = A * (sigma / 100MPa)^4 * exp(-Q / (R*T)), with Q ≈ 18 * R * Tm
        val creepRate = 1.0e2 * (appliedStressPa.coerceAtLeast(0.0) / 1.0e8).pow(4.0) *
            exp(-18.0 * tm / stagTemp.coerceAtLeast(1.0))
        val softens = homologousT >= 0.45

        return AerothermalResult(
            machNumber = mach,
            stagnationTemperatureKelvin = stagTemp,
            stagnationPressurePa = stagPres,
            normalShockPressureRatio = shockP,
            normalShockTempRatio = shockT,
            waveDragCoefficientBoost = waveDragBoost,
            thermalExpansionDeltaMeters = deltaL,
            homologousTemperature = homologousT,
            creepRatePerSecond = creepRate,
            suffersThermalSoftening = softens,
        )
    }

    /**
     * de Laval supersonic nozzle area ratio A/A*, jet/rocket thrust, ramjet ram compression ratio,
     * and Tsiolkovsky rocket equation delta_v = Isp * g0 * ln(m0 / mf).
     */
    @JvmStatic
    fun evaluatePropulsion(
        exitMach: Double,
        flightMach: Double,
        massFlowKgPerSec: Double,
        exhaustVelocityMPerS: Double,
        exitPressurePa: Double,
        ambientPressurePa: Double,
        exitAreaM2: Double,
        initialMassKg: Double,
        dryMassKg: Double,
        gamma: Double = GAMMA_AIR,
    ): PropulsionResult {
        val m = exitMach.coerceAtLeast(0.05)
        val expTerm = (gamma + 1.0) / (2.0 * (gamma - 1.0))
        val areaRatio = (1.0 / m) * (
            (2.0 / (gamma + 1.0)) * (1.0 + 0.5 * (gamma - 1.0) * m * m)
            ).pow(expTerm)

        val thrust = massFlowKgPerSec.coerceAtLeast(0.0) * exhaustVelocityMPerS.coerceAtLeast(0.0) +
            (exitPressurePa - ambientPressurePa) * exitAreaM2.coerceAtLeast(0.0)

        val m0 = initialMassKg.coerceAtLeast(1.0)
        val mf = dryMassKg.coerceIn(0.1, m0)
        val deltaV = exhaustVelocityMPerS.coerceAtLeast(0.0) * ln(m0 / mf)

        val ramCompression = (1.0 + 0.5 * (gamma - 1.0) * flightMach.coerceAtLeast(0.0).pow(2.0))
            .pow(gamma / (gamma - 1.0))

        return PropulsionResult(
            exitAreaToThroatRatio = areaRatio,
            thrustNewtons = thrust,
            tsiolkovskyDeltaVMPerS = deltaV,
            ramjetCompressionRatio = ramCompression,
        )
    }

    /**
     * Hypersonic stagnation heating (Sutton–Graves law: q = k_SG * sqrt(rho / R_n) * v^3),
     * radiative equilibrium temperature of high-porosity ceramic TPS (q = eps * sigma * T_w^4),
     * porous thermal conductivity suppression, and shock-layer plasma ionization radio blackout
     * (f_comm < f_plasma = 8.98 * sqrt(N_e)).
     *
     * Explains why blunt-body geometry (large R_n) reduces peak heating and why high-porosity silica/C-C
     * tiles radiate away megawatts while keeping the inner structure cool.
     */
    @JvmStatic
    fun evaluateHypersonicHeatingAndBlackout(
        speedMetersPerSec: Double,
        ambientDensityKgPerM3: Double,
        noseRadiusMeters: Double,
        surfaceEmissivity: Double = 0.85,
        solidThermalConductivityWPerMK: Double = 1.4,
        porosityFraction: Double = 0.90,
        commFrequencyHz: Double = 2.2e9,
        suttonGravesCoeff: Double = 1.7415e-4, // N2/O2 atmosphere constant
    ): HypersonicThermalProtectionResult {
        val v = speedMetersPerSec.coerceAtLeast(0.0)
        val rho = ambientDensityKgPerM3.coerceAtLeast(1.0e-12)
        val rn = noseRadiusMeters.coerceAtLeast(0.005)
        val sigmaSb = 5.670374419e-8

        val qConv = suttonGravesCoeff * sqrt(rho / rn) * v.pow(3.0)
        val eps = surfaceEmissivity.coerceIn(0.05, 1.0)
        val tRadEq = (qConv / (eps * sigmaSb)).coerceAtLeast(1.0).pow(0.25)

        // Maxwell–Eucken porous insulation conductivity (90% porosity silica drops k by >20x)
        val phi = porosityFraction.coerceIn(0.0, 0.98)
        val kEff = solidThermalConductivityWPerMK.coerceAtLeast(1.0e-4) * ((1.0 - phi) / (1.0 + 0.5 * phi))

        // Shock-layer thermal ionization (Saha-like onset above ~3000 m/s -> NO+ + e-, peaking ~1e17-1e18 m^-3 at Mach 20)
        val ne = if (v > 3_000.0) {
            1.0e19 * (rho / 1.0e-3).coerceAtLeast(1.0e-6) * exp(-14_000.0 / (v - 1_200.0))
        } else {
            0.0
        }
        val fPlasma = RadarAndRfElectrodynamicsEngine.ionosphericPlasmaFrequencyHz(ne)
        val blackout = fPlasma > commFrequencyHz.coerceAtLeast(1.0e5)

        return HypersonicThermalProtectionResult(
            convectiveHeatFluxWPerM2 = qConv,
            radiativeEquilibriumTempKelvin = tRadEq,
            effectivePorousConductivityWPerMK = kEff,
            shockPlasmaElectronDensityPerM3 = ne,
            plasmaCutoffFrequencyHz = fPlasma,
            radioBlackoutOccurs = blackout,
        )
    }

    /**
     * Vieille / Saint-Robert solid-propellant burning-rate law: r_b = a * P^n.
     * - If pressure exponent n >= 1.0, chamber pressure runs away explosively.
     * - Because fuel and oxidizer are premixed in the solid grain, it cannot be throttled off once ignited
     *   (unlike liquid-fed combustion where valves stop propellant flow).
     */
    @JvmStatic
    fun evaluateSolidPropellantBurnLaw(
        chamberPressurePa: Double,
        burnRateCoeffA: Double,
        pressureExponentN: Double,
        deflagrationCutoffPressurePa: Double = 200_000.0,
    ): SolidPropellantBurnResult {
        val pMpa = (chamberPressurePa.coerceAtLeast(0.0) / 1.0e6)
        val rate = if (chamberPressurePa >= deflagrationCutoffPressurePa) {
            burnRateCoeffA.coerceAtLeast(0.0) * pMpa.pow(pressureExponentN)
        } else {
            0.0
        }
        return SolidPropellantBurnResult(
            burnRateMetersPerSec = rate,
            pressureRunawayUnstable = pressureExponentN >= 1.0,
            canBeThrottledOff = false,
        )
    }

    /**
     * Elastomer glass-transition (T_g) embrittlement law (WLF / sigmoidal modulus jump):
     * Below T_g, polymer chains freeze out of rubbery elasticity; Young's modulus jumps ~500-1000x
     * and dynamic O-ring seals lose compliance and fail to close gaps under load.
     */
    @JvmStatic
    fun evaluateElastomerGlassTransition(
        temperatureKelvin: Double,
        glassTransitionTempKelvin: Double,
        rubberyModulusPa: Double = 5.0e6,
        glassyModulusPa: Double = 2.5e9,
    ): ElastomerGlassTransitionResult {
        val deltaT = temperatureKelvin - glassTransitionTempKelvin
        // Smooth transition over ~10 K around T_g
        val glassyWeight = 1.0 / (1.0 + exp(deltaT / 3.0))
        val modulus = rubberyModulusPa * (1.0 - glassyWeight) + glassyModulusPa * glassyWeight
        val brittle = temperatureKelvin <= glassTransitionTempKelvin + 3.0
        return ElastomerGlassTransitionResult(
            isGlassyBrittle = brittle,
            effectiveYoungsModulusPa = modulus,
            sealComplianceRetained = !brittle,
        )
    }

    data class TurbineBladeSurvivalResult(
        val effectiveMetalTempKelvin: Double,
        val survivesAboveMeltingGas: Boolean,
        val relativeCreepLifeMultiplier: Double,
    )

    /**
     * Jet-Engine High-Pressure Turbine Blade Thermal Survival (why blades survive 1,500 °C gas when alloy melts at 1,250 °C):
     * - Film cooling effectiveness eta_film drops boundary-layer gas temp toward compressor bleed air T_cool.
     * - Thermal Barrier Coating (TBC, e.g. YSZ ceramic) adds conductive thermal resistance drop.
     * - Single-crystal superalloy eliminates grain-boundary (Coble) creep at T/Tm > 0.7 -> ~15x creep life!
     */
    @JvmStatic
    fun evaluateTurbineBladeThermalSurvival(
        hotGasTempKelvin: Double,
        coolantAirTempKelvin: Double,
        alloyMeltingPointKelvin: Double,
        filmCoolingEffectiveness: Double = 0.45,
        tbcTempDropKelvin: Double = 140.0,
        isSingleCrystal: Boolean = true,
    ): TurbineBladeSurvivalResult {
        val eta = filmCoolingEffectiveness.coerceIn(0.0, 0.85)
        val tFilm = hotGasTempKelvin - eta * (hotGasTempKelvin - coolantAirTempKelvin).coerceAtLeast(0.0)
        val tMetal = (tFilm - tbcTempDropKelvin.coerceAtLeast(0.0)).coerceAtLeast(coolantAirTempKelvin)
        val survives = tMetal < alloyMeltingPointKelvin * 0.92
        val creepLifeMult = if (isSingleCrystal) 15.0 else 1.0
        return TurbineBladeSurvivalResult(tMetal, survives, creepLifeMult)
    }

    /**
     * De Laval Rocket Nozzle (isentropic exhaust velocity v_e & specific impulse I_sp),
     * Regenerative Cooling, and Molecular-Graph Fuel Coking (ZERO fuel tables):
     * - Exhaust velocity: v_e = sqrt((2*gamma / (gamma - 1)) * (R * T_c / M_exhaust) * (1 - (P_e / P_c)^((gamma-1)/gamma)))
     * - Specific impulse: I_sp = v_e / g_0
     * - Fuel coking threshold in regenerative cooling channels derived directly from fuel carbon chain length n_C:
     *   CH4 (n_C = 1) resists thermal cracking up to ~950 K (ideal for reusable Full-Flow Staged Combustion!),
     *   whereas long-chain kerosene (n_C ~ 12) cracks and deposits carbon soot above ~560 K, fouling cooling channels!
     */
    data class RocketNozzleAndCokingResult(
        val exhaustVelocityMPerS: Double,
        val specificImpulseSeconds: Double,
        val coolantCokingThresholdK: Double,
        val coolingChannelsCoke: Boolean,
        val wallTempK: Double,
        val reusableWithoutCoking: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateRocketNozzleAndCoking(
        fuelMolecule: io.github.antonovichkorp.chemmod.core.Molecule,
        chamberTempK: Double = 3_600.0,
        chamberPressurePa: Double = 30.0e6, // 300 bar (Raptor-class FFSC)
        exitPressurePa: Double = 101_325.0,
        exhaustMolarMassKgPerMol: Double = 0.021, // CH4/LOX ~ 21 g/mol; H2/LOX ~ 12 g/mol; RP-1/LOX ~ 23 g/mol
        exhaustGamma: Double = 1.22,
        coolantChannelTempK: Double = 700.0,
        wallHeatFluxWPerM2: Double = 80.0e6,
        wallThicknessMeters: Double = 0.001,
        wallConductivityWPerMK: Double = 320.0, // Cu-Cr-Zr copper-alloy liner
    ): RocketNozzleAndCokingResult {
        val g = exhaustGamma.coerceIn(1.05, 1.67)
        val pc = chamberPressurePa.coerceAtLeast(10_000.0)
        val pe = exitPressurePa.coerceIn(1.0, pc)
        val mExh = exhaustMolarMassKgPerMol.coerceAtLeast(0.002)
        val rGas = 8.314462618
        val pressureRatioTerm = 1.0 - (pe / pc).pow((g - 1.0) / g)
        val ve = sqrt(((2.0 * g) / (g - 1.0)) * (rGas * chamberTempK.coerceAtLeast(300.0) / mExh) * pressureRatioTerm.coerceAtLeast(0.0))
        val isp = ve / 9.80665

        // Coking threshold from carbon chain length n_C in the fuel graph:
        // H2 (n_C = 0) never cokes (Infinity); CH4 (n_C = 1) ~ 950 K; C12H26 kerosene ~ 560 K!
        val nC = fuelMolecule.graph.atoms.count { it.element.symbol == "C" }
        val cokingK = when {
            nC == 0 -> Double.POSITIVE_INFINITY
            nC == 1 -> 950.0
            else -> (950.0 - 155.0 * kotlin.math.ln(nC.toDouble())).coerceIn(480.0, 920.0)
        }
        val wallTemp = coolantChannelTempK + (wallHeatFluxWPerM2.coerceAtLeast(0.0) * wallThicknessMeters.coerceAtLeast(0.0)) /
            wallConductivityWPerMK.coerceAtLeast(1.0)
        val cokes = coolantChannelTempK >= cokingK
        return RocketNozzleAndCokingResult(
            exhaustVelocityMPerS = ve,
            specificImpulseSeconds = isp,
            coolantCokingThresholdK = cokingK,
            coolingChannelsCoke = cokes,
            wallTempK = wallTemp,
            reusableWithoutCoking = !cokes && wallTemp < 1_250.0,
        )
    }
}
