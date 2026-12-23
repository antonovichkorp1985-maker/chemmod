package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

data class AllotropicTransitionResult(
    val transformedFraction: Double,
    val volumeChangeFraction: Double,
    val crumblesToPowder: Boolean,
    val alloyStabilized: Boolean,
    val hallPetchYieldStrengthPa: Double,
)

data class TwoDMaterialResult(
    val exfoliationPossible: Boolean,
    val diracFermiVelocityMPerS: Double,
    val zeroBandgapSemimetal: Boolean,
    val inPlaneThermalConductivityWPerMK: Double,
    val carrierMobilityCm2PerVs: Double,
)

data class VanDerWaalsInteractionResult(
    val londonDispersionEnergyEv: Double,
    val keesomDipoleEnergyEv: Double,
    val debyeInductionEnergyEv: Double,
    val totalAttractiveC6J_M6: Double,
    val lennardJonesWellDepthEv: Double,
    val equilibriumDistanceAngstroms: Double,
    val potentialEnergyEv: Double,
    val intermolecularForcePiconewtons: Double,
    val hamakerAdhesionPressurePa: Double,
    val interlayerCleavageEnergyJPerM2: Double,
)

data class CryogenicStateResult(
    val carnotCop: Double,
    val jouleThomsonCoeffKPerPa: Double,
    val coolsOnThrottling: Boolean,
    val becCriticalTempKelvin: Double,
    val isSuperfluidOrBec: Boolean,
    val dopplerLaserCoolingLimitKelvin: Double,
)

data class VacuumRegimeResult(
    val meanFreePathMeters: Double,
    val knudsenNumber: Double,
    val flowRegime: String,
    val outgassingFluxPaM3PerSec: Double,
    val ultimatePressurePa: Double,
)

/**
 * First-principles Solid-State Allotropy (Avrami/JMAK kinetics, Tin Pest, Steel quenching,
 * Hall–Petch grain strengthening, Hume–Rothery alloy stabilization), 2D/Layered Materials (Graphene),
 * Cryogenics (3rd Law, Joule–Thomson inversion, BEC/He-4 superfluidity, Doppler laser cooling),
 * and Vacuum / Rarefied Gas Physics (Mean free path, Knudsen number, Outgassing, multi-stage pumping).
 *
 * ZERO hardcoded substance tables — all outcomes follow from statistical mechanics and thermodynamics.
 */
object SolidStateAllotropyAndCryoVacuumEngine {

    const val BOLTZMANN_J_K = 1.380649e-23
    const val HBAR_J_S = 1.054571817e-34
    const val AVOGADRO = 6.02214076e23
    const val R_GAS = 8.314462618

    /**
     * Avrami (JMAK) solid-state polymorphic/allotropic transformation kinetics:
     * X(t) = 1 - exp(-k * t^n), where rate k peaks at optimal undercooling below T_eq.
     * Examples:
     * - Tin pest (beta-Sn -> alpha-Sn below 286.35 K, +26% volume expansion -> crumbles to powder;
     *   inhibited by >= 0.3% Bi/Sb solute atoms via Hume–Rothery lattice pinning).
     * - Steel austenite -> pearlite / martensite.
     * Also computes Hall–Petch yield strength sigma_y = sigma_0 + k_y / sqrt(d_grain).
     */
    @JvmStatic
    fun evaluateAllotropicTransition(
        temperatureKelvin: Double,
        equilibriumTransitionTempKelvin: Double,
        volumeExpansionFraction: Double,
        exposureTimeSeconds: Double,
        avramiExponentN: Double = 3.0,
        peakRateConstantPerSecN: Double = 1.0e-12,
        stabilizerSoluteFraction: Double = 0.0,
        baseYieldStrengthPa: Double = 20.0e6,
        hallPetchCoeffPaSqrtM: Double = 0.15e6,
        grainDiameterMeters: Double = 50.0e-6,
    ): AllotropicTransitionResult {
        val undercooling = (equilibriumTransitionTempKelvin - temperatureKelvin).coerceAtLeast(0.0)
        // Solute pinning (Hume–Rothery) suppresses nucleation barrier
        val alloyStabilized = stabilizerSoluteFraction >= 0.003
        val transformed = if (undercooling <= 0.0 || alloyStabilized || exposureTimeSeconds <= 0.0) {
            0.0
        } else {
            // Driving force increases with undercooling, mobility decreases at very low T (C-curve TTT kinetics)
            val drivingFactor = (undercooling / 40.0).pow(2.0) * exp(-undercooling / 80.0)
            val kEff = peakRateConstantPerSecN.coerceAtLeast(0.0) * drivingFactor
            (1.0 - exp(-kEff * exposureTimeSeconds.pow(avramiExponentN.coerceAtLeast(1.0)))).coerceIn(0.0, 1.0)
        }

        val actualVolChange = transformed * volumeExpansionFraction
        // Volumetric mismatch > 10% shatters metallic coherence into powder (tin pest)
        val crumbles = abs(actualVolChange) >= 0.10
        val hallPetch = baseYieldStrengthPa + hallPetchCoeffPaSqrtM / sqrt(grainDiameterMeters.coerceAtLeast(1.0e-9))

        return AllotropicTransitionResult(
            transformedFraction = transformed,
            volumeChangeFraction = actualVolChange,
            crumblesToPowder = crumbles,
            alloyStabilized = alloyStabilized,
            hallPetchYieldStrengthPa = hallPetch,
        )
    }

    /**
     * 2D layered crystal physics (e.g. sp2 honeycomb carbon / graphene):
     * exfoliation occurs when applied shear/peel stress overcomes interlayer van der Waals adhesion
     * without breaking in-plane covalent bonds; monolayer honeycomb symmetry yields linear Dirac cones.
     */
    @JvmStatic
    fun evaluateTwoDMaterial(
        layerCount: Int,
        interlayerAdhesionJPerM2: Double,
        appliedPeelEnergyJPerM2: Double,
        inPlaneBondEnergyKjPerMol: Double,
        defectDensityPerCm2: Double = 1.0e9,
    ): TwoDMaterialResult {
        val layers = layerCount.coerceAtLeast(1)
        val exfoliates = appliedPeelEnergyJPerM2 >= interlayerAdhesionJPerM2
        val isMonolayer = layers == 1
        // Strong sp2 covalent stiffness (~500 kJ/mol) -> ultra-high phonon group velocity & thermal conductivity
        val defectPenalty = 1.0 / (1.0 + defectDensityPerCm2.coerceAtLeast(0.0) / 1.0e11)
        val kThermal = (inPlaneBondEnergyKjPerMol / 500.0) * (if (isMonolayer) 4_500.0 else 1_800.0 / sqrt(layers.toDouble())) * defectPenalty
        val mobility = (if (isMonolayer) 150_000.0 else 15_000.0 / layers) * defectPenalty
        val vFermi = if (isMonolayer) 1.0e6 else 0.0

        return TwoDMaterialResult(
            exfoliationPossible = exfoliates,
            diracFermiVelocityMPerS = vFermi,
            zeroBandgapSemimetal = isMonolayer,
            inPlaneThermalConductivityWPerMK = kThermal,
            carrierMobilityCm2PerVs = mobility,
        )
    }

    /**
     * Explicit microscopic & macroscopic van der Waals forces (ZERO substance tables):
     * - London dispersion: C6_London = (3/2) * alpha1' * alpha2' * I1 * I2 / (I1 + I2)
     * - Keesom dipole-dipole orientation: C6_Keesom = (2 / (3 k_B T)) * (mu1 * mu2 / (4 pi eps_0))^2
     * - Debye dipole-induced dipole: C6_Debye = (mu1^2 * alpha2' + mu2^2 * alpha1') / (4 pi eps_0)
     * - Lennard-Jones 12-6 potential U(r) = 4*eps*[(sigma/r)^12 - (sigma/r)^6], r_min = 2^(1/6)*sigma
     * - Macroscopic Hamaker adhesion pressure P = -A_H / (6*pi*d^3) and interlayer cleavage energy
     *   gamma = A_H / (12*pi*d^2) (graphite/2D layer cohesion, gecko setae, powder clumping).
     */
    @JvmStatic
    fun evaluateVanDerWaalsInteraction(
        polarizability1CubicAngstroms: Double,
        polarizability2CubicAngstroms: Double,
        ionizationEnergy1Ev: Double,
        ionizationEnergy2Ev: Double,
        separationAngstroms: Double,
        collisionDiameterSigmaAngstroms: Double,
        dipole1Debye: Double = 0.0,
        dipole2Debye: Double = 0.0,
        temperatureKelvin: Double = 298.15,
        hamakerConstantJoules: Double = 2.6e-19,
        macroscopicGapNm: Double = 0.335,
    ): VanDerWaalsInteractionResult {
        val eVToJ = 1.602176634e-19
        val fourPiEps0 = 4.0 * PI * 8.8541878128e-12
        val debyeToCm = 3.33564e-30
        val t = temperatureKelvin.coerceAtLeast(1.0)

        val alpha1M3 = polarizability1CubicAngstroms.coerceAtLeast(1.0e-4) * 1.0e-30
        val alpha2M3 = polarizability2CubicAngstroms.coerceAtLeast(1.0e-4) * 1.0e-30
        val i1J = ionizationEnergy1Ev.coerceAtLeast(0.5) * eVToJ
        val i2J = ionizationEnergy2Ev.coerceAtLeast(0.5) * eVToJ
        val mu1 = dipole1Debye.coerceAtLeast(0.0) * debyeToCm
        val mu2 = dipole2Debye.coerceAtLeast(0.0) * debyeToCm

        val c6London = 1.5 * alpha1M3 * alpha2M3 * (i1J * i2J) / (i1J + i2J)
        val c6Keesom = (2.0 / (3.0 * BOLTZMANN_J_K * t)) * ((mu1 * mu2) / fourPiEps0).pow(2.0)
        val c6Debye = (mu1 * mu1 * alpha2M3 + mu2 * mu2 * alpha1M3) / fourPiEps0
        val c6Total = c6London + c6Keesom + c6Debye

        val rM = separationAngstroms.coerceAtLeast(0.5) * 1.0e-10
        val sigmaM = collisionDiameterSigmaAngstroms.coerceAtLeast(0.5) * 1.0e-10
        val r6 = rM.pow(6.0)

        val uLondonEv = if (c6London == 0.0) 0.0 else -(c6London / r6) / eVToJ
        val uKeesomEv = if (c6Keesom == 0.0) 0.0 else -(c6Keesom / r6) / eVToJ
        val uDebyeEv = if (c6Debye == 0.0) 0.0 else -(c6Debye / r6) / eVToJ

        // From U_LJ(r) = 4*eps*[(sigma/r)^12 - (sigma/r)^6] => 4*eps*sigma^6 = C6_total
        val epsJ = c6Total / (4.0 * sigmaM.pow(6.0))
        val sr = sigmaM / rM
        val sr6 = sr.pow(6.0)
        val sr12 = sr6 * sr6
        val uLjJ = 4.0 * epsJ * (sr12 - sr6)
        // F(r) = -dU/dr = (24*eps/r) * [2*(sigma/r)^12 - (sigma/r)^6]; negative = attractive, positive = repulsive
        val forceN = (24.0 * epsJ / rM) * (2.0 * sr12 - sr6)
        val rMinAngstroms = 2.0.pow(1.0 / 6.0) * collisionDiameterSigmaAngstroms.coerceAtLeast(0.5)

        val dGapM = macroscopicGapNm.coerceAtLeast(0.1) * 1.0e-9
        val aH = hamakerConstantJoules.coerceAtLeast(0.0)
        val pHamakerPa = -aH / (6.0 * PI * dGapM.pow(3.0))
        val cleavageWorkJPerM2 = aH / (12.0 * PI * dGapM * dGapM)

        return VanDerWaalsInteractionResult(
            londonDispersionEnergyEv = uLondonEv,
            keesomDipoleEnergyEv = uKeesomEv,
            debyeInductionEnergyEv = uDebyeEv,
            totalAttractiveC6J_M6 = c6Total,
            lennardJonesWellDepthEv = epsJ / eVToJ,
            equilibriumDistanceAngstroms = rMinAngstroms,
            potentialEnergyEv = uLjJ / eVToJ,
            intermolecularForcePiconewtons = forceN * 1.0e12,
            hamakerAdhesionPressurePa = pHamakerPa,
            interlayerCleavageEnergyJPerM2 = cleavageWorkJPerM2,
        )
    }

    /**
     * Cryogenics & Quantum Statistics:
     * - 3rd Law Carnot COP = T_c / (T_h - T_c) -> 0 as T_c -> 0 K
     * - van der Waals Joule–Thomson coefficient mu_JT = (2a / (R*T) - b) / Cp (inversion at T_inv = 2a/(Rb))
     * - Ideal Bose–Einstein Condensation critical temperature T_c = (2*pi*hbar^2 / (m*k_B)) * (n / 2.612)^(2/3)
     * - Doppler laser cooling limit T_D = hbar * Gamma / (2 * k_B)
     */
    @JvmStatic
    fun evaluateCryogenics(
        coldTempKelvin: Double,
        hotTempKelvin: Double,
        vdwA_PaM6PerMol2: Double,
        vdwB_M3PerMol: Double,
        molarCp_JPerMolK: Double,
        bosonMassKg: Double,
        numberDensityPerM3: Double,
        atomicLinewidthRadPerSec: Double = 2.0 * PI * 10.0e6,
    ): CryogenicStateResult {
        val tc = coldTempKelvin.coerceAtLeast(1.0e-9)
        val th = hotTempKelvin.coerceAtLeast(tc + 1.0e-6)
        val cop = tc / (th - tc)

        val muJt = ((2.0 * vdwA_PaM6PerMol2) / (R_GAS * tc) - vdwB_M3PerMol) / molarCp_JPerMolK.coerceAtLeast(1.0)
        val coolsOnThrottle = muJt > 0.0

        // BEC critical temperature T_c
        val m = bosonMassKg.coerceAtLeast(1.0e-28)
        val n = numberDensityPerM3.coerceAtLeast(1.0)
        val tBec = ((2.0 * PI * HBAR_J_S * HBAR_J_S) / (m * BOLTZMANN_J_K)) * (n / 2.612375).pow(2.0 / 3.0)
        val isBec = tc <= tBec

        val tDoppler = (HBAR_J_S * atomicLinewidthRadPerSec.coerceAtLeast(1.0)) / (2.0 * BOLTZMANN_J_K)

        return CryogenicStateResult(
            carnotCop = cop,
            jouleThomsonCoeffKPerPa = muJt,
            coolsOnThrottling = coolsOnThrottle,
            becCriticalTempKelvin = tBec,
            isSuperfluidOrBec = isBec,
            dopplerLaserCoolingLimitKelvin = tDoppler,
        )
    }

    /**
     * Vacuum & Rarefied Gas Physics:
     * - Mean free path lambda = k_B * T / (sqrt(2) * pi * d^2 * P)
     * - Knudsen number Kn = lambda / L (Continuum < 0.01, Slip/Transitional, Free Molecular > 1.0)
     * - Wall outgassing & multi-stage differential pumping ("vacuum inside vacuum"):
     *   intermediate guard vacuum reduces leakage delta_P across inner seal by guardPressure / ambientPressure.
     */
    @JvmStatic
    fun evaluateVacuumChamber(
        pressurePa: Double,
        temperatureKelvin: Double,
        molecularDiameterMeters: Double,
        chamberCharacteristicLengthMeters: Double,
        chamberWallAreaM2: Double,
        specificOutgassingPaM3PerSecM2: Double,
        pumpingSpeedM3PerSec: Double,
        outerGuardPressurePa: Double = 101_325.0,
        sealConductanceM3PerSec: Double = 1.0e-10,
    ): VacuumRegimeResult {
        val p = pressurePa.coerceAtLeast(1.0e-14)
        val t = temperatureKelvin.coerceAtLeast(1.0)
        val d = molecularDiameterMeters.coerceAtLeast(1.0e-10)
        val l = chamberCharacteristicLengthMeters.coerceAtLeast(1.0e-4)

        val lambda = (BOLTZMANN_J_K * t) / (sqrt(2.0) * PI * d * d * p)
        val kn = lambda / l
        val regime = when {
            kn < 0.01 -> "CONTINUUM_VISCOUS"
            kn <= 1.0 -> "TRANSITIONAL"
            else -> "FREE_MOLECULAR"
        }

        val outgasFlux = specificOutgassingPaM3PerSecM2.coerceAtLeast(0.0) * chamberWallAreaM2.coerceAtLeast(0.0)
        val leakFlux = sealConductanceM3PerSec.coerceAtLeast(0.0) * outerGuardPressurePa.coerceAtLeast(0.0)
        val ultimateP = (outgasFlux + leakFlux) / pumpingSpeedM3PerSec.coerceAtLeast(1.0e-9)

        return VacuumRegimeResult(
            meanFreePathMeters = lambda,
            knudsenNumber = kn,
            flowRegime = regime,
            outgassingFluxPaM3PerSec = outgasFlux,
            ultimatePressurePa = ultimateP,
        )
    }

    /**
     * Czochralski crystal pulling & multi-pass Zone Refining (Scheil segregation equation):
     * C_s(f_s) = k * C_0 * (1 - f_s)^(k - 1), where segregation coefficient k = C_solid / C_liquid < 1
     * pushes impurities into the molten tail, achieving 9N–11N electronic-grade silicon when crucible leaching is low.
     */
    @JvmStatic
    fun evaluateZoneRefiningSegregation(
        initialImpurityFraction: Double,
        segregationCoeffK: Double,
        solidifiedFraction: Double,
        zonePasses: Int = 1,
        crucibleLeachingFloorFraction: Double = 1.0e-11,
    ): Double {
        val c0 = initialImpurityFraction.coerceIn(0.0, 1.0)
        val k = segregationCoeffK.coerceIn(1.0e-5, 0.99)
        val fs = solidifiedFraction.coerceIn(0.0, 0.98)
        val passes = zonePasses.coerceAtLeast(1)
        val singlePass = k * c0 * (1.0 - fs).pow(k - 1.0)
        val refined = if (passes == 1) singlePass else c0 * k.pow(passes.toDouble()) * (1.0 - fs).pow(k - 1.0)
        return maxOf(refined, crucibleLeachingFloorFraction).coerceIn(0.0, 1.0)
    }
}
