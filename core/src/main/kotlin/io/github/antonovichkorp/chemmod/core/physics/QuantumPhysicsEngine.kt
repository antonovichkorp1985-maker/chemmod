package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class PhotoelectricResult(
    val photonEnergyEv: Double,
    val workFunctionEv: Double,
    val emitsElectrons: Boolean,
    val maxKineticEnergyEv: Double,
    val thresholdWavelengthNm: Double,
)

data class TunnelingResult(
    val barrierHeightEv: Double,
    val particleEnergyEv: Double,
    val barrierWidthNm: Double,
    val transmissionProbability: Double,
    val attenuationKappaPerNm: Double,
)

/**
 * First-principles Quantum Physics & Semiconductor Band/Junction engine (ZERO substance tables):
 *  - de Broglie matter wavelength lambda = h / p & Heisenberg uncertainty Δx·Δp >= hbar/2;
 *  - Photoelectric effect K_max = h*nu - Phi (work function derived from Periodic Law);
 *  - Planck blackbody spectral radiance & Compton scattering Δλ = (h / m_e c)(1 - cos θ);
 *  - Rydberg spectral transitions & Moseley K-alpha X-ray law E = 10.2 * (Z - 1)^2 eV;
 *  - WKB quantum tunneling through a rectangular potential barrier (α-decay & 3 nm gate leakage);
 *  - 1D quantum well confinement levels E_n = n^2 h^2 / (8 m L^2);
 *  - Fermi-Dirac statistics f(E, T) & Shockley p-n junction diode current I(V, T).
 */
object QuantumPhysicsEngine {
    const val PLANCK_H = 6.62607015e-34
    const val REDUCED_PLANCK_HBAR = PLANCK_H / (2.0 * PI)
    const val ELEMENTARY_CHARGE = 1.602176634e-19
    const val ELECTRON_MASS_KG = 9.1093837015e-31
    const val SPEED_OF_LIGHT = 299_792_458.0
    const val BOLTZMANN_K = 1.380649e-23
    const val COMPTON_WAVELENGTH_M = PLANCK_H / (ELECTRON_MASS_KG * SPEED_OF_LIGHT)
    private const val HC_EV_NM = 1239.841984

    /** de Broglie wavelength lambda = h / (m * v) in meters. */
    @JvmStatic
    fun deBroglieWavelengthMeters(massKg: Double, velocityMetersPerSecond: Double): Double {
        val p = (massKg * kotlin.math.abs(velocityMetersPerSecond)).coerceAtLeast(1.0e-50)
        return PLANCK_H / p
    }

    /** Heisenberg minimum momentum uncertainty Δp_min = hbar / (2 * Δx) in kg·m/s. */
    @JvmStatic
    fun heisenbergMinDeltaP(deltaXMeters: Double): Double =
        REDUCED_PLANCK_HBAR / (2.0 * deltaXMeters.coerceAtLeast(1.0e-35))

    /** Estimates metal work function Phi (eV) from Pauling electronegativity & family (Periodic Law). */
    @JvmStatic
    fun workFunctionEv(element: Element): Double {
        val en = element.electronegativity ?: 1.5
        val fam = PeriodicLaw.family(element)
        return when (fam) {
            ElementFamily.ALKALI_METAL -> (1.1 + 1.3 * en).coerceIn(1.9, 3.0) // Cs ~2.13, Na ~2.31, Li ~2.37 eV
            ElementFamily.ALKALINE_EARTH_METAL -> (1.9 + 1.5 * en).coerceIn(2.5, 4.0)
            else -> (1.5 + 1.6 * en).coerceIn(3.0, 5.8) // Cu ~4.5, Au/Pt ~5.1-5.6 eV
        }
    }

    /** Photoelectric effect: evaluates electron emission for incident light of [wavelengthNm] on [element]. */
    @JvmStatic
    fun evaluatePhotoelectric(element: Element, wavelengthNm: Double): PhotoelectricResult {
        val photonEv = HC_EV_NM / wavelengthNm.coerceAtLeast(1.0e-6)
        val phi = workFunctionEv(element)
        val kMax = (photonEv - phi).coerceAtLeast(0.0)
        return PhotoelectricResult(
            photonEnergyEv = photonEv,
            workFunctionEv = phi,
            emitsElectrons = photonEv >= phi,
            maxKineticEnergyEv = kMax,
            thresholdWavelengthNm = HC_EV_NM / phi,
        )
    }

    /** Compton wavelength shift Δλ = (h / m_e c) * (1 - cos θ) in picometers (pm). */
    @JvmStatic
    fun comptonShiftPicometers(scatteringAngleRadians: Double): Double =
        COMPTON_WAVELENGTH_M * (1.0 - cos(scatteringAngleRadians)) * 1.0e12

    /** Moseley's Law K-alpha characteristic X-ray photon energy (eV) for element Z >= 2. */
    @JvmStatic
    fun moseleyKAlphaEnergyEv(atomicNumberZ: Int): Double {
        if (atomicNumberZ < 2) return 0.0
        val zEff = atomicNumberZ - 1.0
        return 13.605693 * zEff * zEff * (1.0 - 0.25)
    }

    /** Hydrogen-like Rydberg spectral transition wavelength (nm) from nUpper -> nLower with effective charge zEff. */
    @JvmStatic
    fun rydbergTransitionWavelengthNm(zEff: Double, nUpper: Int, nLower: Int): Double {
        require(nUpper > nLower && nLower >= 1)
        val deltaEv = 13.605693 * zEff * zEff * (1.0 / (nLower * nLower) - 1.0 / (nUpper * nUpper))
        return HC_EV_NM / deltaEv.coerceAtLeast(1.0e-9)
    }

    /**
     * WKB quantum tunneling transmission probability T ≈ exp(-2 * kappa * L) through a barrier
     * of height [barrierHeightEv] and width [barrierWidthNm] for a particle of energy [particleEnergyEv].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateTunneling(
        barrierHeightEv: Double,
        particleEnergyEv: Double,
        barrierWidthNm: Double,
        particleMassKg: Double = ELECTRON_MASS_KG,
    ): TunnelingResult {
        val widthM = barrierWidthNm.coerceAtLeast(0.0) * 1.0e-9
        if (particleEnergyEv >= barrierHeightEv || widthM <= 0.0) {
            return TunnelingResult(barrierHeightEv, particleEnergyEv, barrierWidthNm, 1.0, 0.0)
        }
        val deltaEJoules = (barrierHeightEv - particleEnergyEv) * ELEMENTARY_CHARGE
        val kappaPerM = sqrt(2.0 * particleMassKg * deltaEJoules) / REDUCED_PLANCK_HBAR
        val exponent = (-2.0 * kappaPerM * widthM).coerceAtLeast(-700.0)
        val prob = exp(exponent).coerceIn(0.0, 1.0)
        return TunnelingResult(
            barrierHeightEv = barrierHeightEv,
            particleEnergyEv = particleEnergyEv,
            barrierWidthNm = barrierWidthNm,
            transmissionProbability = prob,
            attenuationKappaPerNm = kappaPerM * 1.0e-9,
        )
    }

    /** 1D infinite quantum well energy level E_n = n^2 * h^2 / (8 * m * L^2) in eV. */
    @JvmStatic
    @JvmOverloads
    fun quantumWellLevelEv(n: Int, widthNm: Double, particleMassKg: Double = ELECTRON_MASS_KG): Double {
        require(n >= 1)
        val l = (widthNm * 1.0e-9).coerceAtLeast(1.0e-12)
        val joules = (n.toDouble().pow(2.0) * PLANCK_H * PLANCK_H) / (8.0 * particleMassKg * l * l)
        return joules / ELEMENTARY_CHARGE
    }

    /** Fermi-Dirac occupation probability f(E) = 1 / (exp((E - E_F) / k_B T) + 1). */
    @JvmStatic
    fun fermiDiracOccupation(energyEv: Double, fermiLevelEv: Double, temperatureKelvin: Double): Double {
        val t = temperatureKelvin.coerceAtLeast(0.1)
        val kT = (BOLTZMANN_K * t) / ELEMENTARY_CHARGE
        val x = ((energyEv - fermiLevelEv) / kT).coerceIn(-500.0, 500.0)
        return 1.0 / (exp(x) + 1.0)
    }

    /** Shockley ideal p-n junction diode equation: I = I_s * (exp(q * V / (n * k_B * T)) - 1). */
    @JvmStatic
    @JvmOverloads
    fun shockleyDiodeCurrentAmps(
        voltageVolts: Double,
        temperatureKelvin: Double = 300.0,
        saturationCurrentAmps: Double = 1.0e-12,
        idealityFactorN: Double = 1.2,
    ): Double {
        val vT = (BOLTZMANN_K * temperatureKelvin.coerceAtLeast(50.0)) / ELEMENTARY_CHARGE
        val arg = (voltageVolts / (idealityFactorN * vT)).coerceIn(-80.0, 40.0)
        return saturationCurrentAmps * (exp(arg) - 1.0)
    }

    /** Planck blackbody spectral radiance B_lambda(T) in W / (sr · m^3) at wavelength [wavelengthNm]. */
    @JvmStatic
    fun planckRadianceWPerSrM3(wavelengthNm: Double, temperatureKelvin: Double): Double {
        val lam = (wavelengthNm * 1.0e-9).coerceAtLeast(1.0e-12)
        val t = temperatureKelvin.coerceAtLeast(1.0)
        val c1 = 2.0 * PLANCK_H * SPEED_OF_LIGHT * SPEED_OF_LIGHT
        val x = ((PLANCK_H * SPEED_OF_LIGHT) / (lam * BOLTZMANN_K * t)).coerceIn(1.0e-6, 700.0)
        return c1 / (lam.pow(5.0) * (exp(x) - 1.0))
    }

    /**
     * Casimir vacuum-fluctuation attractive pressure between two uncharged conducting plates
     * separated by gap [plateGapMeters] in vacuum:
     *   P_Casimir = -(pi^2 * hbar * c) / (240 * d^4)  [Pa, negative = attractive]
     * Drives nanoscale MEMS stiction (~13 Pa at 100 nm, ~130 kPa at 10 nm);
     * being an internal pairwise force, net center-of-mass thrust on a closed system remains strictly 0 N.
     */
    @JvmStatic
    fun casimirPressurePa(plateGapMeters: Double): Double {
        val d = plateGapMeters.coerceAtLeast(1.0e-11)
        return -(PI * PI * REDUCED_PLANCK_HBAR * SPEED_OF_LIGHT) / (240.0 * d.pow(4.0))
    }

    /** Casimir attractive force (Newtons, negative = attractive) for plates of area [plateAreaM2] at gap [plateGapMeters]. */
    @JvmStatic
    fun casimirForceNewtons(plateAreaM2: Double, plateGapMeters: Double): Double =
        casimirPressurePa(plateGapMeters) * plateAreaM2.coerceAtLeast(0.0)

    data class QuantumMagnetometryResult(
        val dipoleFieldAtDistanceTesla: Double,
        val nvZeemanSplittingHz: Double,
        val lowerResonanceGHz: Double,
        val upperResonanceGHz: Double,
        val snrAgainstNoiseFloor: Double,
        val detectableAboveNoise: Boolean,
    )

    /**
     * Magnetic Dipole 1/r^3 Falloff & Room-Temperature NV-Center Diamond Quantum Magnetometry (Zeeman ODMR):
     * - Axial dipole field: B(r) = (mu_0 * m) / (2 * pi * r^3)
     * - NV- center zero-field splitting D = 2.87 GHz; Zeeman splitting delta_f = 2 * gamma_e * B (gamma_e ≈ 28 GHz/T).
     * Explains why a human heart (~1e-10 T at 10 cm) is detectable up close with NV-diamond or SQUID sensors,
     * yet drops by 10^9 at 1 km (far below femto-Tesla quantum & geomagnetic noise floors).
     */
    @JvmStatic
    fun evaluateNvDiamondMagnetometryAndDipole(
        sourceMagneticMomentAm2: Double,
        distanceMeters: Double,
        sensorNoiseFloorTesla: Double = 1.0e-12, // ~1 pT room-temp NV-diamond sensitivity
    ): QuantumMagnetometryResult {
        val mu0 = 4.0 * PI * 1.0e-7
        val r = distanceMeters.coerceAtLeast(1.0e-4)
        val bTesla = (mu0 * kotlin.math.abs(sourceMagneticMomentAm2)) / (2.0 * PI * r.pow(3.0))
        val gammaEHzPerT = 28.02495e9
        val splittingHz = 2.0 * gammaEHzPerT * bTesla
        val dGHz = 2.87
        val halfGHz = 0.5 * splittingHz / 1.0e9
        val snr = bTesla / sensorNoiseFloorTesla.coerceAtLeast(1.0e-20)
        return QuantumMagnetometryResult(
            dipoleFieldAtDistanceTesla = bTesla,
            nvZeemanSplittingHz = splittingHz,
            lowerResonanceGHz = dGHz - halfGHz,
            upperResonanceGHz = dGHz + halfGHz,
            snrAgainstNoiseFloor = snr,
            detectableAboveNoise = snr >= 3.0,
        )
    }

    /**
     * Zelmanov–Bronstein Cube of Physical Theories (1/c, hbar, G) & L. D. Faddeev's Lie-Algebra
     * Deformation Framework: classifies any physical system (mass, length, velocity) into its exact
     * physical theory vertex and computes the universal Planck units (l_P, t_P, m_P, T_P).
     */
    data class ZelmanovFaddeevCubeResult(
        val cubeVertex: String,
        val faddeevAlgebraDeformation: String,
        val relativisticBeta: Double,
        val quantumActionRatioHbarOverS: Double,
        val gravitationalCompactnessRsOverL: Double,
        val planckLengthMeters: Double,
        val planckTimeSeconds: Double,
        val planckMassKg: Double,
        val planckTemperatureKelvin: Double,
    )

    @JvmStatic
    fun evaluateZelmanovFaddeevCube(
        characteristicMassKg: Double,
        characteristicLengthMeters: Double,
        characteristicSpeedMPerS: Double,
    ): ZelmanovFaddeevCubeResult {
        val gNewton = 6.67430e-11
        val c = SPEED_OF_LIGHT
        val hbar = REDUCED_PLANCK_HBAR

        val lPlanck = sqrt((hbar * gNewton) / (c * c * c))
        val tPlanck = lPlanck / c
        val mPlanck = sqrt((hbar * c) / gNewton)
        val tempPlanck = (mPlanck * c * c) / BOLTZMANN_K

        val m = characteristicMassKg.coerceAtLeast(1.0e-40)
        val l = characteristicLengthMeters.coerceAtLeast(1.0e-40)
        val v = characteristicSpeedMPerS.coerceIn(0.0, c * 0.999999999)

        val beta = v / c
        val actionS = (m * v.coerceAtLeast(1.0e-30) * l).coerceAtLeast(1.0e-80)
        val quantumRatio = hbar / actionS
        val rs = (2.0 * gNewton * m) / (c * c)
        val compactness = rs / l

        val needsC = beta >= 0.10 || compactness >= 0.01
        val needsHbar = quantumRatio >= 0.05
        val needsG = compactness >= 0.01 || (gNewton * m / l) >= 1.0e5

        val (vertex, deformation) = when {
            needsC && needsHbar && needsG -> "QUANTUM_GRAVITY_PLANCK" to "Full (1/c, hbar, G) deformation at Planck scale"
            needsC && needsHbar -> "QUANTUM_FIELD_THEORY" to "Poincare (1/c) + Heisenberg-Weyl (hbar) deformation"
            needsC && needsG -> "GENERAL_RELATIVITY" to "Poincare (1/c) + curved spacetime / de Sitter (G) deformation"
            needsHbar && needsG -> "NONRELATIVISTIC_QUANTUM_GRAVITY" to "Heisenberg-Weyl (hbar) + Newtonian G"
            needsC -> "SPECIAL_RELATIVITY" to "Galilean -> Poincare Lie algebra deformation (1/c^2)"
            needsHbar -> "QUANTUM_MECHANICS" to "Poisson bracket -> Heisenberg commutator [q,p]=i*hbar deformation"
            needsG -> "NEWTONIAN_GRAVITY" to "Galilean algebra + 1/r gravitational potential (G)"
            else -> "CLASSICAL_NEWTONIAN" to "Undeformed Galilean algebra (1/c -> 0, hbar -> 0, G -> 0)"
        }

        return ZelmanovFaddeevCubeResult(
            cubeVertex = vertex,
            faddeevAlgebraDeformation = deformation,
            relativisticBeta = beta,
            quantumActionRatioHbarOverS = quantumRatio,
            gravitationalCompactnessRsOverL = compactness,
            planckLengthMeters = lPlanck,
            planckTimeSeconds = tPlanck,
            planckMassKg = mPlanck,
            planckTemperatureKelvin = tempPlanck,
        )
    }

    /**
     * Quantum Many-Body Spectral Gap (Delta = E_1 - E_0) & Cubitt–Perez-Garcia–Wolf Undecidability:
     * - Gapped phase (Delta > 0): finite correlation length xi = hbar * v_F / Delta, exponential correlation decay
     *   (insulators, BCS superconductors, mass gap).
     * - Gapless phase (Delta -> 0): power-law correlations, finite-size gap scales as Delta(L) ~ hbar * v_F * pi / L.
     * - In the thermodynamic limit (L -> infinity), deciding whether an arbitrary 2D local quantum Hamiltonian
     *   is gapped or gapless is mathematically undecidable (reducible to the Halting Problem / Gödel).
     */
    data class SpectralGapResult(
        val spectralGapEv: Double,
        val finiteSizeGapEv: Double,
        val isGappedAtFiniteSize: Boolean,
        val correlationLengthMeters: Double,
        val correlationDecayLaw: String,
        val thermodynamicLimitUndecidableInGeneral: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateQuantumSpectralGap(
        groundStateEnergyEv: Double,
        firstExcitedEnergyEv: Double,
        sampleSizeMeters: Double,
        quasiparticleVelocityMPerS: Double = 1.0e6,
        isGeneralTwoDManyBodyLattice: Boolean = true,
    ): SpectralGapResult {
        val eVToJ = 1.602176634e-19
        val bulkGapEv = (firstExcitedEnergyEv - groundStateEnergyEv).coerceAtLeast(0.0)
        val l = sampleSizeMeters.coerceAtLeast(1.0e-12)
        val v = quasiparticleVelocityMPerS.coerceAtLeast(1.0)
        // Finite-size confinement gap Delta_L = (hbar * v * pi) / L
        val finiteGapEv = ((REDUCED_PLANCK_HBAR * v * PI) / l) / eVToJ
        val totalGapEv = kotlin.math.sqrt(bulkGapEv * bulkGapEv + finiteGapEv * finiteGapEv)
        val isGapped = bulkGapEv > 1.0e-6
        val xiMeters = if (isGapped) {
            (REDUCED_PLANCK_HBAR * v) / (bulkGapEv * eVToJ)
        } else {
            Double.POSITIVE_INFINITY
        }
        val decayLaw = if (isGapped) "EXPONENTIAL_EXP(-r/xi)" else "POWER_LAW_CRITICAL"

        return SpectralGapResult(
            spectralGapEv = bulkGapEv,
            finiteSizeGapEv = totalGapEv,
            isGappedAtFiniteSize = totalGapEv > 1.0e-6,
            correlationLengthMeters = xiMeters,
            correlationDecayLaw = decayLaw,
            thermodynamicLimitUndecidableInGeneral = isGeneralTwoDManyBodyLattice,
        )
    }

    /**
     * Fundamental Gravitational Field & Quadrupole Gravitational Wave (GW) Propagation Physics:
     * - Gravitational field strength g = G * M / r^2, gravitational potential Phi = -G * M / r
     * - Quadrupole GW strain at distance r for an asymmetric rotating mass (moment of inertia I_zz,
     *   asymmetry epsilon, angular frequency omega): h = (4 * G * I_zz * epsilon * omega^2) / (c^4 * r)
     * - Quadrupole GW radiated power: P_GW = (32 * G / (5 * c^5)) * (I_zz * epsilon)^2 * omega^6
     * - Tidal arm displacement in an interferometer of arm length L: delta_L = 0.5 * h * L
     *   (astrophysical sources like BH mergers live in Aeronautics Plus; the field/wave laws live here!).
     */
    data class GravitationalWaveFieldResult(
        val newtonianFieldMPerS2: Double,
        val gravitationalPotentialJPerKg: Double,
        val waveSpeedMPerS: Double,
        val dimensionlessStrainH: Double,
        val radiatedPowerWatts: Double,
        val interferometerArmShiftMeters: Double,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateGravitationalFieldAndWave(
        sourceMassKg: Double,
        distanceMeters: Double,
        quadrupoleMomentKgM2: Double,
        angularFrequencyRadPerSec: Double,
        interferometerArmLengthMeters: Double = 4_000.0,
    ): GravitationalWaveFieldResult {
        val gN = 6.67430e-11
        val c = SPEED_OF_LIGHT
        val m = sourceMassKg.coerceAtLeast(0.0)
        val r = distanceMeters.coerceAtLeast(1.0e-9)
        val qMom = quadrupoleMomentKgM2.coerceAtLeast(0.0)
        val w = angularFrequencyRadPerSec.coerceAtLeast(0.0)

        val fieldG = (gN * m) / (r * r)
        val phi = -(gN * m) / r
        val c4 = c * c * c * c
        val c5 = c4 * c
        val strainH = (4.0 * gN * qMom * w * w) / (c4 * r)
        val powerW = (32.0 * gN / (5.0 * c5)) * (qMom * qMom) * Math.pow(w, 6.0)
        val deltaL = 0.5 * strainH * interferometerArmLengthMeters.coerceAtLeast(0.0)

        return GravitationalWaveFieldResult(
            newtonianFieldMPerS2 = fieldG,
            gravitationalPotentialJPerKg = phi,
            waveSpeedMPerS = c,
            dimensionlessStrainH = strainH,
            radiatedPowerWatts = powerW,
            interferometerArmShiftMeters = deltaL,
        )
    }

    /**
     * Quantum Computing & Qubit Decoherence Physics (ZERO hardware tables):
     * - Bose-Einstein thermal photon occupation n_th = 1 / (exp(h*f / (k_B*T)) - 1): explains why
     *   a 5 GHz superconducting transmon qubit MUST operate at ~15 mK (h*f/k_B ≈ 240 mK), whereas
     *   at 4 K or 300 K thermal excitations destroy quantum superposition instantly!
     * - Fundamental decoherence bound T2 <= 2*T1 (1/T2 = 1/(2*T1) + 1/T_phi).
     * - Surface-code Quantum Error Correction threshold: fault-tolerant logical qubits require
     *   physical gate error p_gate < p_th (~1% = 0.01), scaling as ~2 * d^2 physical qubits per logical qubit.
     */
    data class QubitDecoherenceResult(
        val thermalOccupationNth: Double,
        val effectiveT2Seconds: Double,
        val coherenceLimitedGateError: Double,
        val belowSurfaceCodeThreshold: Boolean,
        val requiredCodeDistance: Int,
        val physicalQubitsPerLogical: Int,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateQubitAndErrorCorrection(
        qubitFrequencyGHz: Double = 5.0,
        temperatureKelvin: Double = 0.015, // 15 mK dilution fridge!
        t1RelaxationSeconds: Double = 100.0e-6, // 100 us
        tPhiDephasingSeconds: Double = 150.0e-6, // 150 us
        gateDurationNanoseconds: Double = 40.0,
        baseControlGateError: Double = 0.001,
    ): QubitDecoherenceResult {
        val fHz = qubitFrequencyGHz.coerceAtLeast(1.0e-3) * 1.0e9
        val tK = temperatureKelvin.coerceAtLeast(1.0e-4)
        val x = ((PLANCK_H * fHz) / (BOLTZMANN_K * tK)).coerceIn(1.0e-9, 500.0)
        val nTh = if (x > 100.0) 0.0 else 1.0 / (exp(x) - 1.0)

        val invT2 = (1.0 / (2.0 * t1RelaxationSeconds.coerceAtLeast(1.0e-12))) +
            (1.0 / tPhiDephasingSeconds.coerceAtLeast(1.0e-12))
        val t2 = 1.0 / invT2
        val tGateSec = gateDurationNanoseconds.coerceAtLeast(0.1) * 1.0e-9
        val thermalError = nTh / (1.0 + nTh)
        val pGate = (baseControlGateError.coerceIn(0.0, 0.5) + (tGateSec / t2) + thermalError).coerceIn(0.0, 0.5)

        val pTh = 0.01 // Surface code fault-tolerance threshold (~1%)
        val belowTh = pGate < pTh
        val codeDist = if (!belowTh) {
            Int.MAX_VALUE
        } else {
            // Logical error p_L ≈ 0.1 * (p_gate / p_th)^((d+1)/2) <= 1e-12
            val ratio = (pTh / pGate.coerceAtLeast(1.0e-9)).coerceAtLeast(1.01)
            val neededHalf = kotlin.math.ceil(kotlin.math.ln(1.0e11) / kotlin.math.ln(ratio)).toInt()
            val d = (2 * neededHalf - 1).coerceIn(3, 99)
            if (d % 2 == 0) d + 1 else d
        }
        val physPerLog = if (!belowTh) Int.MAX_VALUE else 2 * codeDist * codeDist
        return QubitDecoherenceResult(
            thermalOccupationNth = nTh,
            effectiveT2Seconds = t2,
            coherenceLimitedGateError = pGate,
            belowSurfaceCodeThreshold = belowTh,
            requiredCodeDistance = codeDist,
            physicalQubitsPerLogical = physPerLog,
        )
    }
}
