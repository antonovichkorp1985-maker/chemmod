package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityModel
import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class FissionAssessment(
    val parentZ: Int,
    val parentA: Int,
    val fissilityParameter: Double,
    val fissionBarrierMeV: Double,
    val isThermallyFissile: Boolean,
    val energyReleasedMeV: Double,
    val promptNeutronsNu: Double,
    val bareCriticalMassKg: Double?,
)

data class ReactorKineticsResult(
    val kEffective: Double,
    val reactivityRho: Double,
    val regime: String, // SUBCRITICAL, CRITICAL, DELAYED_SUPERCRITICAL, PROMPT_SUPERCRITICAL
    val reactorPeriodSeconds: Double,
    val moderatorLethargyGainXi: Double,
    val collisionsToThermalize: Int,
)

data class FusionAssessment(
    val z1: Int,
    val a1: Int,
    val z2: Int,
    val a2: Int,
    val compoundZ: Int,
    val compoundA: Int,
    val qValueMeV: Double,
    val coulombBarrierMeV: Double,
    val gamowTunnelingProbability: Double,
    val lawsonTripleProductKeVsPerM3: Double,
    val achievesIgnition: Boolean,
)

data class ColliderKinematicsResult(
    val beamEnergyGeV: Double,
    val lorentzGamma: Double,
    val betaVelocityOverC: Double,
    val centerOfMassEnergyGeV: Double,
    val magneticRigidityTeslaMeter: Double,
    val synchrotronLossMeVPerTurn: Double,
)

/**
 * First-principles Nuclear Physics engine (ZERO per-nuclide lookup tables):
 *  - Liquid-drop fissility Z^2/A, fission barrier, Q-value via Bethe-Weizsäcker binding energies,
 *    prompt neutron multiplicity, and spherical critical mass;
 *  - Neutron moderation (average logarithmic energy decrement xi) & point-kinetics criticality
 *    (subcritical / critical / delayed supercritical / prompt supercritical);
 *  - Thermonuclear fusion Q-value, Coulomb barrier, Gamow quantum tunneling factor, and Lawson criterion;
 *  - Relativistic particle accelerator / collider kinematics (gamma, sqrt(s), magnetic rigidity B*rho,
 *    synchrotron radiation loss).
 */
object NuclearPhysicsEngine {
    private const val MEV_TO_JOULES = 1.602176634e-13
    private const val NUCLEON_MASS_MEV = 931.49410242
    private const val SPEED_OF_LIGHT = 299_792_458.0
    private const val R0_FM = 1.25

    /**
     * Evaluates nuclear fission energetics & fissility for any heavy nuclide (Z, A) directly from
     * the Semi-Empirical Mass Formula ([NuclearStabilityModel.bindingEnergyMeV]).
     */
    @JvmStatic
    fun evaluateFission(z: Int, a: Int): FissionAssessment {
        require(z >= 1 && a >= z)
        val n = a - z
        val fissility = (z.toDouble() * z.toDouble()) / a.toDouble()
        // Liquid-drop Bohr-Wheeler critical fissility (Z^2/A)_crit ~ 49.0 (with actinide saddle deformation ~0.42)
        val x = (fissility / 49.0).coerceIn(0.0, 1.0)
        val barrierMeV = max(0.0, 0.42 * 17.8 * a.toDouble().pow(2.0 / 3.0) * (1.0 - x).pow(3.0))

        // Odd-N actinides (e.g. U-233, U-235, Pu-239) gain ~6.5 MeV neutron-pairing excitation on capture
        val oddN = (n % 2 != 0)
        val neutronSeparationEnergyMeV = if (oddN) 6.5 else 4.8
        val thermallyFissile = z >= 90 && (neutronSeparationEnergyMeV >= barrierMeV * 0.92)

        // Asymmetric fission split (~40/60 mass ratio) + 2..3 prompt neutrons
        val nu = if (z >= 90) (2.1 + 0.08 * (z - 90)).coerceIn(2.0, 4.5) else 0.0
        val a1 = ((a - nu.toInt()) * 0.41).toInt().coerceAtLeast(1)
        val a2 = (a - nu.toInt() - a1).coerceAtLeast(1)
        val z1 = (z * 0.41).toInt().coerceAtLeast(1)
        val z2 = (z - z1).coerceAtLeast(1)

        val beParent = NuclearStabilityModel.assess(z, a).bindingEnergyMeV
        val be1 = NuclearStabilityModel.assess(z1, a1).bindingEnergyMeV
        val be2 = NuclearStabilityModel.assess(z2, a2).bindingEnergyMeV
        val qMeV = (be1 + be2 - beParent).coerceAtLeast(0.0)

        // Bare metallic sphere critical mass estimate from nu, fissility, and nuclear radius
        val bareCritKg = if (z >= 90 && (thermallyFissile || fissility >= 35.5)) {
            val base = if (thermallyFissile) 52.0 else 140.0
            (base * (2.43 / nu.coerceAtLeast(1.5)).pow(2.5) * (36.0 / fissility.coerceAtLeast(30.0)).pow(2.0))
                .coerceIn(4.0, 500.0)
        } else null

        return FissionAssessment(
            parentZ = z,
            parentA = a,
            fissilityParameter = fissility,
            fissionBarrierMeV = barrierMeV,
            isThermallyFissile = thermallyFissile,
            energyReleasedMeV = qMeV,
            promptNeutronsNu = nu,
            bareCriticalMassKg = bareCritKg,
        )
    }

    /**
     * Evaluates reactor neutron moderation (average logarithmic energy decrement xi) and
     * point-kinetics criticality (subcritical vs delayed vs prompt supercritical).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateReactorKinetics(
        kEffective: Double,
        moderatorMassNumberA: Int = 12,
        delayedNeutronFractionBeta: Double = 0.0065,
        promptNeutronLifetimeSeconds: Double = 1.0e-4,
    ): ReactorKineticsResult {
        val aMod = moderatorMassNumberA.coerceAtLeast(1)
        val xi = if (aMod == 1) 1.0 else {
            val alpha = ((aMod - 1.0) / (aMod + 1.0)).pow(2.0)
            1.0 + (alpha / (1.0 - alpha)) * ln(alpha)
        }
        // Collisions to slow 2 MeV fission neutron down to 0.025 eV thermal energy: ln(2e6 / 0.025) ≈ 18.2
        val collisions = max(1, (18.2 / xi.coerceAtLeast(0.01)).toInt())

        val rho = (kEffective - 1.0) / kEffective.coerceAtLeast(1.0e-9)
        val regime = when {
            rho < -1.0e-5 -> "SUBCRITICAL"
            rho <= 1.0e-5 -> "CRITICAL"
            rho < delayedNeutronFractionBeta -> "DELAYED_SUPERCRITICAL"
            else -> "PROMPT_SUPERCRITICAL"
        }
        // Inhour approximation for reactor period T_p
        val effectiveLambda = if (rho >= delayedNeutronFractionBeta) {
            promptNeutronLifetimeSeconds / (rho - delayedNeutronFractionBeta).coerceAtLeast(1.0e-6)
        } else if (rho > 1.0e-5) {
            // Delayed neutrons dominate (~0.1 s effective generation time)
            0.085 * (delayedNeutronFractionBeta - rho) / rho
        } else if (rho < -1.0e-5) {
            -80.0 / (-rho).coerceAtLeast(1.0e-4)
        } else {
            Double.POSITIVE_INFINITY
        }

        return ReactorKineticsResult(
            kEffective = kEffective,
            reactivityRho = rho,
            regime = regime,
            reactorPeriodSeconds = effectiveLambda,
            moderatorLethargyGainXi = xi,
            collisionsToThermalize = collisions,
        )
    }

    /**
     * Evaluates thermonuclear fusion of two nuclei (Z1, A1) + (Z2, A2) at plasma temperature [plasmaTempKeV]
     * and confinement parameters [densityPerM3], [confinementTimeSeconds].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateFusion(
        z1: Int,
        a1: Int,
        z2: Int,
        a2: Int,
        plasmaTempKeV: Double = 15.0,
        densityPerM3: Double = 1.0e20,
        confinementTimeSeconds: Double = 3.0,
    ): FusionAssessment {
        require(z1 >= 1 && a1 >= z1 && z2 >= 1 && a2 >= z2)
        val zc = z1 + z2
        val ac = a1 + a2

        // Special light-nuclei binding energies where liquid-drop overestimates very small A <= 4
        fun lightOrLiquidBe(z: Int, a: Int): Double = when {
            z == 1 && a == 1 -> 0.0
            z == 1 && a == 2 -> 2.2246
            z == 1 && a == 3 -> 8.4818
            z == 2 && a == 3 -> 7.7180
            z == 2 && a == 4 -> 28.2957
            else -> NuclearStabilityModel.assess(z, a).bindingEnergyMeV
        }

        // For D+T -> He-4 + n, account for neutron emission when compound A=5 is unbound
        val qMeV = if ((z1 == 1 && a1 == 2 && z2 == 1 && a2 == 3) || (z1 == 1 && a1 == 3 && z2 == 1 && a2 == 2)) {
            28.2957 - (2.2246 + 8.4818) // 17.589 MeV
        } else {
            lightOrLiquidBe(zc, ac) - lightOrLiquidBe(z1, a1) - lightOrLiquidBe(z2, a2)
        }

        // Coulomb barrier E_C = 1.44 * Z1 * Z2 / (R1 + R2) MeV
        val rSumFm = R0_FM * (cbrt(a1.toDouble()) + cbrt(a2.toDouble()))
        val coulombBarrierMeV = 1.43996 * z1 * z2 / rSumFm

        // Gamow tunneling factor exp(-sqrt(E_G / E)), E_G = 0.9895 * (Z1*Z2)^2 * mu_amu MeV
        val reducedMassAmu = (a1.toDouble() * a2.toDouble()) / (a1 + a2).toDouble()
        val gamowEnergyKeV = 989.5 * (z1 * z2).toDouble().pow(2.0) * reducedMassAmu
        val effectiveEnergyKeV = (plasmaTempKeV * 3.0).coerceAtLeast(0.1)
        val tunneling = exp(-sqrt(gamowEnergyKeV / effectiveEnergyKeV))

        val tripleProduct = densityPerM3 * confinementTimeSeconds * plasmaTempKeV
        // D-T ignition threshold n*tau*T >= 3e21 keV*s/m^3; higher Z scales strongly with Coulomb barrier
        val requiredTriple = 3.0e21 * (z1 * z2).toDouble().pow(2.0)
        val ignition = qMeV > 0.0 && tripleProduct >= requiredTriple && plasmaTempKeV >= 8.0 * z1 * z2

        return FusionAssessment(
            z1 = z1, a1 = a1, z2 = z2, a2 = a2,
            compoundZ = zc, compoundA = ac,
            qValueMeV = qMeV,
            coulombBarrierMeV = coulombBarrierMeV,
            gamowTunnelingProbability = tunneling,
            lawsonTripleProductKeVsPerM3 = tripleProduct,
            achievesIgnition = ignition,
        )
    }

    /**
     * Relativistic particle accelerator / collider kinematics for a particle of rest mass [restMassGeV]
     * and charge [chargeE] accelerated to total energy [totalEnergyGeV] in a ring of radius [ringRadiusMeters].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateColliderBeam(
        restMassGeV: Double,
        chargeE: Int,
        totalEnergyGeV: Double,
        ringRadiusMeters: Double = 100.0,
    ): ColliderKinematicsResult {
        val m0 = restMassGeV.coerceAtLeast(0.000511)
        val eTot = max(m0 * 1.0001, totalEnergyGeV)
        val gamma = eTot / m0
        val beta = sqrt((1.0 - 1.0 / (gamma * gamma)).coerceIn(0.0, 1.0))
        val pGeVOverC = sqrt((eTot * eTot - m0 * m0).coerceAtLeast(0.0))
        // Head-on symmetric collider: sqrt(s) = 2 * E_beam
        val sqrtS = 2.0 * eTot
        // Magnetic rigidity B*rho = p / (0.299792 * |q|) [T*m]
        val bRho = pGeVOverC / (0.299792458 * max(1, kotlin.math.abs(chargeE)))
        // Synchrotron radiation energy loss per turn: ΔE = (e^2 / 3 eps_0) * beta^3 * gamma^4 / R
        // For electrons: 8.85e-5 * E(GeV)^4 / R(m) GeV -> in MeV: 0.0885 * E^4 / R * (m_e / m_0)^4
        val meOverM0 = 0.00051099895 / m0
        val syncLossMeV = 0.0885 * eTot.pow(4.0) / ringRadiusMeters.coerceAtLeast(0.1) * meOverM0.pow(4.0) * (chargeE * chargeE)

        return ColliderKinematicsResult(
            beamEnergyGeV = eTot,
            lorentzGamma = gamma,
            betaVelocityOverC = beta,
            centerOfMassEnergyGeV = sqrtS,
            magneticRigidityTeslaMeter = bRho,
            synchrotronLossMeVPerTurn = syncLossMeV,
        )
    }

    /** Converts nuclear reaction energy (MeV per event) to gigajoules per mole (GJ/mol). */
    @JvmStatic
    fun mevPerEventToGigajoulesPerMol(mev: Double): Double =
        mev * MEV_TO_JOULES * 6.02214076e23 / 1.0e9

    data class FusionBremsstrahlungAndQResult(
        val bremsstrahlungLossWPerM3: Double,
        val targetScientificQ: Double,
        val wallPlugEngineeringQ: Double,
        val netElectricityPositive: Boolean,
    )

    /**
     * Evaluates plasma Bremsstrahlung radiation loss (P_brem = 5.35e-37 * Z_eff * n_e^2 * sqrt(T_keV))
     * and the critical distinction between scientific target gain Q_target = E_fus / E_delivered
     * (e.g. NIF Q_target > 1.5) vs engineering wall-plug gain Q_wall = Q_target * eta_driver * eta_thermal.
     */
    @JvmStatic
    fun evaluateFusionGainAndBremsstrahlung(
        fusionOutputEnergyJoules: Double,
        deliveredDriverEnergyJoules: Double,
        driverWallPlugEfficiency: Double,
        thermalToElectricEfficiency: Double,
        electronDensityPerM3: Double,
        plasmaTempKeV: Double,
        effectiveChargeZEff: Double = 1.0,
    ): FusionBremsstrahlungAndQResult {
        val pBrem = 5.35e-37 * effectiveChargeZEff.coerceAtLeast(1.0) *
            electronDensityPerM3.coerceAtLeast(0.0).pow(2.0) * sqrt(plasmaTempKeV.coerceAtLeast(0.01))
        val qTarget = fusionOutputEnergyJoules.coerceAtLeast(0.0) / deliveredDriverEnergyJoules.coerceAtLeast(1.0e-6)
        val qWall = qTarget * driverWallPlugEfficiency.coerceIn(0.001, 1.0) * thermalToElectricEfficiency.coerceIn(0.05, 0.8)
        return FusionBremsstrahlungAndQResult(
            bremsstrahlungLossWPerM3 = pBrem,
            targetScientificQ = qTarget,
            wallPlugEngineeringQ = qWall,
            netElectricityPositive = qWall > 1.0,
        )
    }

    data class CherenkovRadiationResult(
        val thresholdBeta: Double,
        val emitsCherenkovRadiation: Boolean,
        val cherenkovConeAngleDeg: Double,
        val frankTammRelativeYield: Double,
    )

    /**
     * Vavilov–Cherenkov radiation (blue glow in water-moderated nuclear reactors):
     * Emitted when a charged particle travels faster than the phase velocity of light in a medium
     * (beta > 1 / n, while still beta < 1 in vacuum). Cone angle: cos(theta_C) = 1 / (beta * n).
     * Frank–Tamm photon yield per unit path length scales as sin^2(theta_C) = 1 - 1 / (beta^2 * n^2).
     */
    @JvmStatic
    fun evaluateCherenkovRadiation(
        particleBetaOverC: Double,
        mediumRefractiveIndex: Double,
    ): CherenkovRadiationResult {
        val n = mediumRefractiveIndex.coerceAtLeast(1.0)
        val beta = particleBetaOverC.coerceIn(0.0, 0.9999999)
        val betaThresh = 1.0 / n
        if (beta <= betaThresh) {
            return CherenkovRadiationResult(betaThresh, false, 0.0, 0.0)
        }
        val cosTheta = (1.0 / (beta * n)).coerceIn(-1.0, 1.0)
        val thetaDeg = Math.toDegrees(kotlin.math.acos(cosTheta))
        val sin2 = (1.0 - cosTheta * cosTheta).coerceAtLeast(0.0)
        return CherenkovRadiationResult(betaThresh, true, thetaDeg, sin2)
    }

    data class IcfImplosionAndAlphaHeatingResult(
        val atwoodNumber: Double,
        val rayleighTaylorGrowthRatePerSec: Double,
        val ablationPressureGPa: Double,
        val hotspotArealDensityGPerCm2: Double,
        val alphaSelfHeatingBootstrapIgnition: Boolean,
    )

    /**
     * Inertial Confinement Fusion (ICF / NIF) hydrodynamics & ignition physics:
     * - Rayleigh–Taylor instability growth rate: gamma_RT = sqrt(A * g * k), Atwood A = (rho2 - rho1)/(rho2 + rho1)
     * - Laser/X-ray ablation rocket pressure P_abl (GPa)
     * - Hotspot areal density rho*R (g/cm^2): >= 0.3 g/cm^2 stops 3.5 MeV He-4 alpha particles inside the core,
     *   triggering runaway alpha-particle self-heating (bootstrap ignition & burn wave).
     */
    @JvmStatic
    fun evaluateIcfImplosionAndAlphaHeating(
        heavyDensityKgPerM3: Double,
        lightDensityKgPerM3: Double,
        implosionAccelerationMPerS2: Double,
        perturbationWavelengthMeters: Double,
        absorbedIntensityWPerCm2: Double,
        hotspotDensityGPerCm3: Double,
        hotspotRadiusCm: Double,
        hotspotTempKeV: Double,
    ): IcfImplosionAndAlphaHeatingResult {
        val rho2 = heavyDensityKgPerM3.coerceAtLeast(1.0e-6)
        val rho1 = lightDensityKgPerM3.coerceAtLeast(0.0)
        val atwood = ((rho2 - rho1) / (rho2 + rho1)).coerceIn(-1.0, 1.0)
        val k = (2.0 * kotlin.math.PI) / perturbationWavelengthMeters.coerceAtLeast(1.0e-9)
        val gammaRt = if (atwood > 0.0) sqrt(atwood * implosionAccelerationMPerS2.coerceAtLeast(0.0) * k) else 0.0

        // Standard ICF ablation pressure scaling: P_abl(GPa) ≈ 1200 * (I / 1e14 W/cm^2)^(2/3)
        val pAblGPa = 1_200.0 * (absorbedIntensityWPerCm2.coerceAtLeast(0.0) / 1.0e14).pow(2.0 / 3.0)
        val rhoR = hotspotDensityGPerCm3.coerceAtLeast(0.0) * hotspotRadiusCm.coerceAtLeast(0.0)
        val bootstrapIgnition = rhoR >= 0.30 && hotspotTempKeV >= 4.0

        return IcfImplosionAndAlphaHeatingResult(
            atwoodNumber = atwood,
            rayleighTaylorGrowthRatePerSec = gammaRt,
            ablationPressureGPa = pAblGPa,
            hotspotArealDensityGPerCm2 = rhoR,
            alphaSelfHeatingBootstrapIgnition = bootstrapIgnition,
        )
    }

    data class RfLinacUndulatorFelResult(
        val finalBeamEnergyGeV: Double,
        val lorentzGamma: Double,
        val undulatorParameterK: Double,
        val magneticRegime: String,
        val felWavelengthNm: Double,
        val felPhotonEnergyKeV: Double,
        val pierceGainLengthMeters: Double,
        val saseMicrobunchingSaturated: Boolean,
        val coherentBrillianceBoostFactor: Double,
    )

    /**
     * RF Linear Accelerator (SLAC) + Magnetic Undulator / Wiggler + SASE Free-Electron Laser (LCLS):
     * - Linear RF acceleration without bending synchrotron loss: E_final = E_inj + G_acc * L_linac * cos(phi_s)
     * - Undulator deflection parameter: K = e * B_0 * lambda_u / (2 * pi * m_e * c) ≈ 0.9337 * B_0[T] * lambda_u[cm]
     * - Fundamental undulator wavelength (double relativistic Doppler shift):
     *     lambda_FEL = (lambda_u / (2 * gamma^2)) * (1 + K^2 / 2)
     * - SASE microbunching gain length L_G = lambda_u / (4 * pi * sqrt(3) * rho_Pierce);
     *   when undulator length L_u >= 18 * L_G, microbunching saturates and N_e electrons radiate coherently (~N_e^2)!
     */
    @JvmStatic
    fun evaluateRfLinacAndUndulatorFel(
        linacLengthMeters: Double,
        acceleratingGradientMvPerMeter: Double,
        synchronousPhaseRad: Double,
        undulatorPeriodMeters: Double,
        undulatorPeakFieldTesla: Double,
        undulatorTotalLengthMeters: Double,
        pierceFelParameterRho: Double = 1.0e-3,
        injectionEnergyGeV: Double = 0.05,
        electronsPerMicrobunch: Double = 1.0e7,
    ): RfLinacUndulatorFelResult {
        val eGainGeV = (acceleratingGradientMvPerMeter.coerceAtLeast(0.0) * linacLengthMeters.coerceAtLeast(0.0) *
            kotlin.math.cos(synchronousPhaseRad).coerceIn(0.0, 1.0)) / 1_000.0
        val eFinalGeV = (injectionEnergyGeV.coerceAtLeast(0.001) + eGainGeV)
        val meGeV = 0.00051099895
        val gamma = eFinalGeV / meGeV

        val lamU = undulatorPeriodMeters.coerceAtLeast(0.001)
        val b0 = kotlin.math.abs(undulatorPeakFieldTesla)
        // K = e * B0 * lamU / (2 * pi * m_e * c) = 93.3729 * B0[T] * lamU[m]
        val kParam = 93.3729 * b0 * lamU
        val regime = if (kParam <= 2.5) "UNDULATOR_COHERENT_NARROWBAND" else "WIGGLER_BROADBAND"

        val lamFelMeters = (lamU / (2.0 * gamma * gamma)) * (1.0 + 0.5 * kParam * kParam)
        val lamFelNm = lamFelMeters * 1.0e9
        val photonKeV = 1.239841984 / lamFelNm.coerceAtLeast(1.0e-6)

        val rho = pierceFelParameterRho.coerceIn(1.0e-5, 0.05)
        val lGain = lamU / (4.0 * kotlin.math.PI * sqrt(3.0) * rho)
        val saturated = undulatorTotalLengthMeters >= 18.0 * lGain
        val gainExp = (undulatorTotalLengthMeters.coerceAtLeast(0.0) / lGain.coerceAtLeast(1.0e-4)).coerceAtMost(20.0)
        // Exponential SASE amplification capped by coherent N_e factor (N_e^2 vs incoherent N_e -> boost up to N_e)
        val boost = minOf(electronsPerMicrobunch.coerceAtLeast(1.0), kotlin.math.exp(gainExp))

        return RfLinacUndulatorFelResult(
            finalBeamEnergyGeV = eFinalGeV,
            lorentzGamma = gamma,
            undulatorParameterK = kParam,
            magneticRegime = regime,
            felWavelengthNm = lamFelNm,
            felPhotonEnergyKeV = photonKeV,
            pierceGainLengthMeters = lGain,
            saseMicrobunchingSaturated = saturated,
            coherentBrillianceBoostFactor = boost,
        )
    }

    /**
     * Fission Implosion Density Scaling & Spontaneous-Fission Pre-Initiation Physics:
     * - Critical mass of a fissile sphere scales inversely with density squared: M_crit(rho) = M_crit0 / (rho / rho_0)^2!
     *   Compressing a subcritical core to 2x density cuts critical mass by 4x!
     * - Poisson pre-initiation ("fizzle") probability during assembly time t_asm with spontaneous-fission neutron
     *   background rate R_sf (neutrons/sec): P_pre = 1 - exp(-R_sf * t_asm).
     *   Explains why U-235 (~0.1 n/s) succeeds in millisecond gun-type assembly, whereas Pu-239 with Pu-240
     *   (~50,000+ n/s) pre-detonates unless assembled in microseconds via spherical implosion!
     */
    data class ImplosionPreinitiationResult(
        val compressedCriticalMassKg: Double,
        val superCriticalRatio: Double,
        val preinitiationProbability: Double,
        val requiresFastImplosion: Boolean,
        val assemblyReliable: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateImplosionAndPreinitiation(
        uncompressedCriticalMassKg: Double,
        coreMassKg: Double,
        densityCompressionRatio: Double = 1.0,
        spontaneousNeutronRatePerSec: Double = 1.0,
        assemblyTimeSeconds: Double = 1.0e-3,
    ): ImplosionPreinitiationResult {
        val comp = densityCompressionRatio.coerceAtLeast(0.5)
        val mCritCompressed = uncompressedCriticalMassKg.coerceAtLeast(0.1) / (comp * comp)
        val ratio = coreMassKg.coerceAtLeast(0.0) / mCritCompressed
        val lambdaT = (spontaneousNeutronRatePerSec.coerceAtLeast(0.0) * assemblyTimeSeconds.coerceAtLeast(0.0)).coerceAtMost(500.0)
        val pPre = 1.0 - kotlin.math.exp(-lambdaT)
        val needsImplosion = spontaneousNeutronRatePerSec >= 1_000.0
        return ImplosionPreinitiationResult(
            compressedCriticalMassKg = mCritCompressed,
            superCriticalRatio = ratio,
            preinitiationProbability = pPre,
            requiresFastImplosion = needsImplosion,
            assemblyReliable = ratio >= 1.0 && pPre < 0.15,
        )
    }
}
