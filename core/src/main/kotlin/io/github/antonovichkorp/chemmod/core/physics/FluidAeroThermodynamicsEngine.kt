package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

enum class FlowRegime { LAMINAR, TRANSITIONAL, TURBULENT }
enum class MachRegime { SUBSONIC, TRANSONIC, SUPERSONIC, HYPERSONIC }

data class VanDerWaalsResult(
    val aPaM6PerMol2: Double,
    val bM3PerMol: Double,
    val realPressurePa: Double,
    val idealPressurePa: Double,
    val compressibilityFactorZ: Double,
    val inversionTemperatureK: Double,
    val coolsOnThrottling: Boolean,
)

data class PipeFlowResult(
    val reynoldsNumber: Double,
    val regime: FlowRegime,
    val frictionFactor: Double,
    val pressureDropPa: Double,
    val volumetricFlowM3PerS: Double,
)

data class BernoulliResult(
    val outletPressurePa: Double,
    val dynamicPressurePa: Double,
    val cavitates: Boolean,
)

data class AerodynamicsResult(
    val speedOfSoundMps: Double,
    val machNumber: Double,
    val regime: MachRegime,
    val dragForceNewtons: Double,
    val liftForceNewtons: Double,
    val stagnationTemperatureK: Double,
    val dynamicPressurePa: Double,
)

data class AtmosphereSample(
    val altitudeMeters: Double,
    val temperatureKelvin: Double,
    val pressurePa: Double,
    val densityKgPerM3: Double,
)

/**
 * First-principles Thermodynamics (real gas), Hydrodynamics, and Aerodynamics engine (ZERO substance tables).
 */
object FluidAeroThermodynamicsEngine {
    const val R_GAS = 8.314462618
    const val GRAVITY = 9.80665

    // ==================== 1. REAL-GAS THERMODYNAMICS ====================

    /**
     * Evaluates the van der Waals real-gas equation of state `(P + a/Vm^2)(Vm - b) = RT`
     * with `a` and `b` derived from the molecule's graph-computed critical point `(T_c, P_c)`.
     */
    @JvmStatic
    fun evaluateVanDerWaals(
        molecule: Molecule,
        moles: Double,
        temperatureKelvin: Double,
        volumeM3: Double,
    ): VanDerWaalsResult {
        val phase = PhaseDiagramEngine.evaluatePhase(molecule, temperatureKelvin, 101_325.0)
        val tc = phase.criticalTemperatureK.coerceAtLeast(5.0)
        // Estimate critical pressure from critical temperature & molecular size (P_c ~ 4.5 MPa for small gases, scales down for large molecules)
        val pc = (4.8e6 / max(1.0, molecule.graph.atoms.size.toDouble().pow(0.45))).coerceIn(1.0e6, 2.2e7)
        // Exact van der Waals critical relations: a = 27 R^2 Tc^2 / (64 Pc), b = R Tc / (8 Pc)
        val a = (27.0 * R_GAS * R_GAS * tc * tc) / (64.0 * pc)
        val b = (R_GAS * tc) / (8.0 * pc)
        val vm = (volumeM3 / moles.coerceAtLeast(1.0e-12)).coerceAtLeast(b * 1.05)

        val pIdeal = (R_GAS * temperatureKelvin) / vm
        val pReal = ((R_GAS * temperatureKelvin) / (vm - b) - a / (vm * vm)).coerceAtLeast(0.0)
        val z = if (pIdeal > 0.0) pReal / pIdeal else 1.0
        val tInv = (2.0 * a) / (R_GAS * b)
        return VanDerWaalsResult(
            aPaM6PerMol2 = a,
            bM3PerMol = b,
            realPressurePa = pReal,
            idealPressurePa = pIdeal,
            compressibilityFactorZ = z,
            inversionTemperatureK = tInv,
            coolsOnThrottling = temperatureKelvin < tInv,
        )
    }

    /** Maximum Carnot heat-engine efficiency eta = 1 - T_cold / T_hot. */
    @JvmStatic
    fun carnotEfficiency(tHotKelvin: Double, tColdKelvin: Double): Double {
        if (tHotKelvin <= tColdKelvin || tHotKelvin <= 0.0) return 0.0
        return (1.0 - tColdKelvin / tHotKelvin).coerceIn(0.0, 1.0)
    }

    /** Endoreversible Curzon–Ahlborn efficiency at maximum power output: eta_CA = 1 - sqrt(T_cold / T_hot). */
    @JvmStatic
    fun curzonAhlbornEfficiency(tHotKelvin: Double, tColdKelvin: Double): Double {
        if (tHotKelvin <= tColdKelvin || tHotKelvin <= 0.0 || tColdKelvin <= 0.0) return 0.0
        return (1.0 - sqrt(tColdKelvin / tHotKelvin)).coerceIn(0.0, 1.0)
    }

    /** Reverse Carnot refrigerator COP = T_cold / (T_hot - T_cold) and heat-pump COP = T_hot / (T_hot - T_cold). */
    @JvmStatic
    fun reverseCarnotRefrigeratorCop(tHotKelvin: Double, tColdKelvin: Double): Double {
        if (tHotKelvin <= tColdKelvin || tColdKelvin <= 0.0) return 0.0
        return tColdKelvin / (tHotKelvin - tColdKelvin)
    }

    /** Ideal Brayton gas-turbine cycle efficiency: eta = 1 - r_p^(-(gamma - 1) / gamma). */
    @JvmStatic
    @JvmOverloads
    fun braytonCycleEfficiency(pressureRatio: Double, gamma: Double = 1.4): Double {
        val rp = pressureRatio.coerceAtLeast(1.0)
        val g = gamma.coerceIn(1.05, 1.67)
        return (1.0 - rp.pow(-(g - 1.0) / g)).coerceIn(0.0, 1.0)
    }

    /** Entropy change ΔS = n*Cv*ln(T2/T1) + n*R*ln(V2/V1) in J/K. */
    @JvmStatic
    fun idealGasEntropyChangeJPerK(
        moles: Double,
        cvJPerMolK: Double,
        t1K: Double,
        t2K: Double,
        v1M3: Double,
        v2M3: Double,
    ): Double = moles * (cvJPerMolK * ln(t2K / t1K) + R_GAS * ln(v2M3 / v1M3))

    /** Gibbs free energy ΔG = ΔH - T * ΔS (consistent units, e.g. J/mol). */
    @JvmStatic
    fun gibbsFreeEnergy(deltaH: Double, temperatureKelvin: Double, deltaS: Double): Double =
        deltaH - temperatureKelvin * deltaS

    /**
     * Statistical Mechanics — Boltzmann Entropy S = k_B * ln(Omega), Fluctuation Theorem,
     * and Poincaré Recurrence Theorem:
     * Any finite isolated Hamiltonian system eventually returns arbitrarily close to its initial state
     * with log10(tau_Poincare / seconds) ≈ (delta_S / (k_B * ln 10)) + log10(microscopicStepSeconds).
     * For N = 5 particles in half a box, recurrence takes milliseconds; for N = 10^23 molecules,
     * log10(tau_P) ~ 3e22 (infinitely longer than the age of the universe), explaining why the 2nd Law
     * holds statistically for macroscopic matter without contradicting Hamiltonian reversibility.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluatePoincareRecurrenceLog10Years(
        particleCountN: Double,
        targetSubvolumeFraction: Double = 0.5,
        microscopicStepSeconds: Double = 1.0e-10,
    ): Pair<Double, Double> {
        val n = particleCountN.coerceAtLeast(1.0)
        val f = targetSubvolumeFraction.coerceIn(1.0e-12, 1.0 - 1.0e-12)
        // Entropy reduction delta_S / k_B = -N * ln(f) > 0
        val deltaSOverKb = -n * ln(f)
        val log10RecurrenceSec = (deltaSOverKb / ln(10.0)) + kotlin.math.log10(microscopicStepSeconds.coerceAtLeast(1.0e-44))
        val log10Years = log10RecurrenceSec - kotlin.math.log10(31_557_600.0)
        return Pair(deltaSOverKb, log10Years)
    }

    // ==================== 2. HYDRODYNAMICS ====================

    /** Evaluates Reynolds number, flow regime, and Darcy-Weisbach / Hagen-Poiseuille pipe pressure drop. */
    @JvmStatic
    fun evaluatePipeFlow(
        densityKgPerM3: Double,
        velocityMps: Double,
        pipeDiameterM: Double,
        pipeLengthM: Double,
        dynamicViscosityPaS: Double,
    ): PipeFlowResult {
        val d = pipeDiameterM.coerceAtLeast(1.0e-6)
        val mu = dynamicViscosityPaS.coerceAtLeast(1.0e-7)
        val v = kotlin.math.abs(velocityMps)
        val re = (densityKgPerM3 * v * d) / mu
        val regime = when {
            re < 2300.0 -> FlowRegime.LAMINAR
            re < 4000.0 -> FlowRegime.TRANSITIONAL
            else -> FlowRegime.TURBULENT
        }
        val f = when {
            re < 1.0e-6 -> 0.0
            re < 2300.0 -> 64.0 / re
            else -> 0.3164 / re.pow(0.25) // Blasius smooth-pipe turbulent correlation
        }
        val dp = f * (pipeLengthM / d) * 0.5 * densityKgPerM3 * v * v
        val q = PI * (d * 0.5).pow(2.0) * v
        return PipeFlowResult(re, regime, f, dp, q)
    }

    /** Bernoulli equation with cavitation detection (when outlet pressure drops below vapor pressure). */
    @JvmStatic
    @JvmOverloads
    fun evaluateBernoulli(
        p1Pa: Double,
        v1Mps: Double,
        h1M: Double,
        v2Mps: Double,
        h2M: Double,
        densityKgPerM3: Double,
        vaporPressurePa: Double = 2338.0, // Water at 20 °C default
    ): BernoulliResult {
        val qDyn2 = 0.5 * densityKgPerM3 * v2Mps * v2Mps
        val p2 = p1Pa + 0.5 * densityKgPerM3 * (v1Mps * v1Mps - v2Mps * v2Mps) + densityKgPerM3 * GRAVITY * (h1M - h2M)
        return BernoulliResult(p2, qDyn2, p2 < vaporPressurePa)
    }

    /** Torricelli efflux velocity v = sqrt(2 * g * h) in m/s. */
    @JvmStatic
    fun torricelliVelocityMps(headMeters: Double): Double = sqrt(2.0 * GRAVITY * headMeters.coerceAtLeast(0.0))

    /** Archimedes buoyant force F_B = rho_fluid * V_displaced * g in Newtons. */
    @JvmStatic
    fun buoyantForceNewtons(fluidDensityKgPerM3: Double, displacedVolumeM3: Double): Double =
        fluidDensityKgPerM3 * displacedVolumeM3 * GRAVITY

    /** Stokes laminar terminal settling velocity v_t = 2 r^2 (rho_p - rho_f) g / (9 mu) in m/s. */
    @JvmStatic
    fun stokesSettlingVelocityMps(
        particleRadiusM: Double,
        particleDensityKgPerM3: Double,
        fluidDensityKgPerM3: Double,
        dynamicViscosityPaS: Double,
    ): Double = (2.0 * particleRadiusM * particleRadiusM * (particleDensityKgPerM3 - fluidDensityKgPerM3) * GRAVITY) /
        (9.0 * dynamicViscosityPaS.coerceAtLeast(1.0e-7))

    // ==================== 3. AERODYNAMICS ====================

    /** Speed of sound c_s = sqrt(gamma * R * T / M_kg_per_mol) in m/s. */
    @JvmStatic
    @JvmOverloads
    fun speedOfSoundMps(
        temperatureKelvin: Double,
        molarMassKgPerMol: Double = 0.0289647, // Dry air
        gamma: Double = 1.4,
    ): Double = sqrt(gamma * R_GAS * temperatureKelvin.coerceAtLeast(1.0) / molarMassKgPerMol.coerceAtLeast(0.001))

    /** Evaluates Mach regime, aerodynamic drag/lift (with transonic wave drag), and stagnation heating T_0. */
    @JvmStatic
    @JvmOverloads
    fun evaluateAerodynamics(
        velocityMps: Double,
        airDensityKgPerM3: Double = 1.225,
        ambientTempK: Double = 288.15,
        referenceAreaM2: Double = 1.0,
        baseCd: Double = 0.30,
        baseCl: Double = 0.50,
        gamma: Double = 1.4,
        molarMassKgPerMol: Double = 0.0289647,
    ): AerodynamicsResult {
        val cs = speedOfSoundMps(ambientTempK, molarMassKgPerMol, gamma)
        val mach = kotlin.math.abs(velocityMps) / cs
        val regime = when {
            mach < 0.8 -> MachRegime.SUBSONIC
            mach < 1.2 -> MachRegime.TRANSONIC
            mach < 5.0 -> MachRegime.SUPERSONIC
            else -> MachRegime.HYPERSONIC
        }
        // Transonic wave drag peak near Mach 1.0
        val waveDragBump = 0.45 * exp(-((mach - 1.05) / 0.22).pow(2.0))
        val cdEff = baseCd + waveDragBump
        // Prandtl-Glauert lift compressibility factor below Mach 0.8
        val clEff = if (mach < 0.8) baseCl / sqrt(1.0 - mach * mach) else baseCl * (1.0 / max(1.0, mach))
        val qDyn = 0.5 * airDensityKgPerM3 * velocityMps * velocityMps
        val fd = qDyn * cdEff * referenceAreaM2
        val fl = qDyn * clEff * referenceAreaM2
        // Isentropic stagnation temperature T_0 = T * (1 + (gamma - 1)/2 * Ma^2)
        val t0 = ambientTempK * (1.0 + 0.5 * (gamma - 1.0) * mach * mach)
        return AerodynamicsResult(cs, mach, regime, fd, fl, t0, qDyn)
    }

    /** ISA barometric atmosphere model (troposphere 0–11 km + lower stratosphere 11–20 km). */
    @JvmStatic
    fun isaAtmosphereAtAltitude(altitudeMeters: Double): AtmosphereSample {
        val h = altitudeMeters.coerceAtLeast(0.0)
        val t0 = 288.15
        val p0 = 101_325.0
        val lapse = 0.0065
        val mAir = 0.0289647
        return if (h <= 11_000.0) {
            val t = t0 - lapse * h
            val p = p0 * (t / t0).pow((GRAVITY * mAir) / (R_GAS * lapse))
            val rho = (p * mAir) / (R_GAS * t)
            AtmosphereSample(h, t, p, rho)
        } else {
            val t11 = t0 - lapse * 11_000.0
            val p11 = p0 * (t11 / t0).pow((GRAVITY * mAir) / (R_GAS * lapse))
            val p = p11 * exp((-GRAVITY * mAir * (h - 11_000.0)) / (R_GAS * t11))
            val rho = (p * mAir) / (R_GAS * t11)
            AtmosphereSample(h, t11, p, rho)
        }
    }

    /**
     * Torricelli–Poiseuille viscous crucible drain & slag density stratification (e.g. thermite rail weld):
     * - Low-viscosity molten metal (Fe: eta ~ 0.005 Pa*s, rho ~ 7000 kg/m^3) drains rapidly like water
     *   through the bottom tap hole: t_drain = (2 * A_tank / (C_d_eff * A_orifice)) * sqrt(H / (2*g)).
     * - High-viscosity ceramic slag (Al2O3: eta ~ 5..50 Pa*s, rho ~ 3950 kg/m^3) floats on top by buoyancy
     *   and flows orders of magnitude slower due to low orifice Reynolds number!
     */
    data class CrucibleDrainResult(
        val initialEffluxSpeedMPerS: Double,
        val effectiveDischargeCoeff: Double,
        val drainTimeSeconds: Double,
        val orificeReynoldsNumber: Double,
        val slagFloatsAboveMetal: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateCrucibleDrainAndSlag(
        liquidHeightMeters: Double,
        tankAreaM2: Double,
        orificeAreaM2: Double,
        densityKgPerM3: Double,
        dynamicViscosityPaS: Double,
        secondPhaseDensityKgPerM3: Double = 3_950.0,
        gravityMPerS2: Double = GRAVITY,
    ): CrucibleDrainResult {
        val h = liquidHeightMeters.coerceAtLeast(1.0e-4)
        val aTank = tankAreaM2.coerceAtLeast(1.0e-6)
        val aOrif = orificeAreaM2.coerceAtLeast(1.0e-7)
        val rho = densityKgPerM3.coerceAtLeast(1.0)
        val mu = dynamicViscosityPaS.coerceAtLeast(1.0e-5)
        val dOrif = 2.0 * sqrt(aOrif / PI)

        val vIdeal = sqrt(2.0 * gravityMPerS2.coerceAtLeast(0.01) * h)
        val reIdeal = (rho * vIdeal * dOrif) / mu
        // Viscous discharge coefficient drops from ~0.62 (turbulent/inviscid) toward ~0.04*sqrt(Re) in viscous slag regime
        val cdEff = (0.62 * (reIdeal / (reIdeal + 80.0))).coerceIn(0.002, 0.65)
        val vEff = cdEff * vIdeal
        val tDrain = (2.0 * aTank / (cdEff * aOrif)) * sqrt(h / (2.0 * gravityMPerS2.coerceAtLeast(0.01)))

        return CrucibleDrainResult(
            initialEffluxSpeedMPerS = vEff,
            effectiveDischargeCoeff = cdEff,
            drainTimeSeconds = tDrain,
            orificeReynoldsNumber = reIdeal * cdEff,
            slagFloatsAboveMetal = secondPhaseDensityKgPerM3 < rho,
        )
    }
}
