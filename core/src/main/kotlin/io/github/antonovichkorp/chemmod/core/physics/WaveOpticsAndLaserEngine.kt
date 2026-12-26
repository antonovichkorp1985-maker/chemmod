package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.sin

data class RefractionResult(
    val refractedAngleRad: Double?,
    val totalInternalReflection: Boolean,
    val criticalAngleRad: Double?,
    val brewsterAngleRad: Double,
)

data class LaserCavityResult(
    val wavelengthNm: Double,
    val thresholdGainPerMeter: Double,
    val achievesLasing: Boolean,
    val outputPowerWatts: Double,
    val beamDivergenceMrad: Double,
)

data class LaserInversionAndGainResult(
    val populationInversionDensityPerM3: Double,
    val inversionAchieved: Boolean,
    val smallSignalGainPerMeter: Double,
    val saturatedGainPerMeter: Double,
    val freeSpectralRangeHz: Double,
    val stimulatedEmissionDominatesSpontaneous: Boolean,
)

data class GaussianBeamPropagationResult(
    val rayleighRangeMeters: Double,
    val beamRadiusAtDistanceMeters: Double,
    val spotAreaM2: Double,
    val peakIntensityWPerM2: Double,
)

data class BraggMirrorResult(
    val braggWavelengthNm: Double,
    val peakReflectivity: Double,
    val vacuumRequiredForEuv: Boolean,
)

data class ExcitedStateShadowResult(
    val probeTransmissionWithPumpOff: Double,
    val probeTransmissionWithPumpOn: Double,
    val shadowContrastFraction: Double,
    val castsLaserShadow: Boolean,
)

data class SurfaceScatterAndImmersionResult(
    val totalIntegratedScatterFraction: Double,
    val specularRetentionFraction: Double,
    val immersionNumericalAperture: Double,
    val rayleighMinFeatureNm: Double,
)

data class WaveDispersionResult(
    val phaseVelocityMPerS: Double,
    val groupVelocityMPerS: Double,
    val anomalousDispersion: Boolean,
    val apparentSuperluminalGroupPeak: Boolean,
    val signalFrontSpeedLimitMPerS: Double,
)

data class AttosecondHhgResult(
    val minRequiredBandwidthEv: Double,
    val ponderomotiveEnergyEv: Double,
    val hhgCutoffPhotonEnergyEv: Double,
    val hhgShortestWavelengthNm: Double,
    val canSupportAttosecondPulse: Boolean,
)

/**
 * First-principles Wave Optics & Laser Physics engine (ZERO substance tables).
 *
 * Implements Snell's law, total internal reflection (fiber optics), Brewster's polarization angle,
 * diffraction grating equation d*sin(theta) = m*lambda, and Fabry-Pérot laser oscillation threshold
 * (population inversion gain > mirror + cavity losses) — feeding directly into [PhotolithographyEngine].
 */
object WaveOpticsAndLaserEngine {

    /** Snell's law n1 * sin(theta1) = n2 * sin(theta2), critical angle, and Brewster angle. */
    @JvmStatic
    fun evaluateRefraction(n1: Double, n2: Double, incidentAngleRad: Double): RefractionResult {
        val sinTheta2 = (n1 / n2.coerceAtLeast(1.0e-6)) * sin(incidentAngleRad)
        val crit = if (n1 > n2) asin((n2 / n1).coerceIn(-1.0, 1.0)) else null
        val brewster = atan(n2 / n1.coerceAtLeast(1.0e-6))
        return if (kotlin.math.abs(sinTheta2) > 1.0) {
            RefractionResult(null, true, crit, brewster)
        } else {
            RefractionResult(asin(sinTheta2), false, crit, brewster)
        }
    }

    /** Diffraction grating angle theta (rad) for order m: d * sin(theta) = m * lambda. Null if order impossible. */
    @JvmStatic
    fun diffractionGratingAngleRad(gratingSpacingNm: Double, wavelengthNm: Double, orderM: Int): Double? {
        val sinTheta = (orderM * wavelengthNm) / gratingSpacingNm.coerceAtLeast(1.0)
        return if (kotlin.math.abs(sinTheta) > 1.0) null else asin(sinTheta)
    }

    /**
     * Evaluates Fabry-Pérot laser cavity threshold:
     * g_th = alpha_int + (1 / (2 L)) * ln(1 / (R1 * R2)).
     * Lasing starts when small-signal population-inversion gain g_0 > g_th.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateLaserCavity(
        wavelengthNm: Double,
        cavityLengthMeters: Double,
        smallSignalGainPerMeter: Double,
        mirrorReflectivity1: Double = 0.995,
        mirrorReflectivity2: Double = 0.92,
        internalLossPerMeter: Double = 0.05,
        pumpPowerWatts: Double = 100.0,
        beamWaistMm: Double = 1.0,
    ): LaserCavityResult {
        val l = cavityLengthMeters.coerceAtLeast(0.001)
        val rProd = (mirrorReflectivity1 * mirrorReflectivity2).coerceIn(0.01, 0.9999)
        val gTh = internalLossPerMeter + (1.0 / (2.0 * l)) * ln(1.0 / rProd)
        val lasing = smallSignalGainPerMeter > gTh
        val slopeEff = ((1.0 - mirrorReflectivity2) / (1.0 - rProd + 2.0 * internalLossPerMeter * l)).coerceIn(0.05, 0.75)
        val pOut = if (lasing) pumpPowerWatts * slopeEff * (1.0 - gTh / smallSignalGainPerMeter) else 0.0
        // Gaussian diffraction-limited divergence theta = lambda / (pi * w0)
        val divMrad = ((wavelengthNm * 1.0e-9) / (PI * (beamWaistMm * 1.0e-3).coerceAtLeast(1.0e-6))) * 1000.0
        return LaserCavityResult(wavelengthNm, gTh, lasing, pOut, divMrad)
    }

    data class SpecularReflectionResult(
        val reflectedX: Double,
        val reflectedY: Double,
        val reflectedZ: Double,
        val incidenceAngleDeg: Double,
        val fresnelReflectance: Double,
        val reflectedIntensity: Double,
        val absorbedIntensity: Double,
    )

    /**
     * Exact 3D Law of Reflection (r = d - 2(d·n)n) with Schlick-Fresnel angular reflectance
     * R(θ) = R0 + (1 - R0)(1 - cos θ)^5 for any reflective surface (polished metal, glass, water).
     */
    @JvmStatic
    fun evaluateSpecularReflection(
        dx: Double,
        dy: Double,
        dz: Double,
        nx: Double,
        ny: Double,
        nz: Double,
        baseReflectanceR0: Double,
        incomingIntensity: Double = 1.0,
    ): SpecularReflectionResult {
        val dLen = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1.0e-9)
        val nLen = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1.0e-9)
        val ux = dx / dLen; val uy = dy / dLen; val uz = dz / dLen
        val unx = nx / nLen; val uny = ny / nLen; val unz = nz / nLen

        val dot = ux * unx + uy * uny + uz * unz
        val rx = ux - 2.0 * dot * unx
        val ry = uy - 2.0 * dot * uny
        val rz = uz - 2.0 * dot * unz

        val cosTheta = kotlin.math.abs(dot).coerceIn(0.0, 1.0)
        val angleDeg = kotlin.math.acos(cosTheta) * (180.0 / PI)
        val r0 = baseReflectanceR0.coerceIn(0.0, 0.999)
        val oneMinusCos = 1.0 - cosTheta
        val fresnelR = (r0 + (1.0 - r0) * oneMinusCos * oneMinusCos * oneMinusCos * oneMinusCos * oneMinusCos).coerceIn(0.0, 0.999)

        val reflI = incomingIntensity.coerceAtLeast(0.0) * fresnelR
        val absI = incomingIntensity.coerceAtLeast(0.0) - reflI
        return SpecularReflectionResult(rx, ry, rz, angleDeg, fresnelR, reflI, absI)
    }

    /**
     * Quantum rate-equation model for 2-level, 3-level (e.g. Ruby Cr3+:Al2O3), and 4-level lasers:
     * - 2-level: stimulated emission B21 balances absorption B12 -> inversion (N2 - N1 > 0) is IMPOSSIBLE.
     * - 3-level: requires pumping > 50% of active ions into the metastable state (W_p * tau > 1).
     * - 4-level: lower laser level empties rapidly -> inversion occurs at arbitrarily small pump rate.
     * Also computes gain saturation g(I) = g0 / (1 + I / I_sat) and Fabry-Pérot FSR = c / (2 * n * L).
     */
    @JvmStatic
    fun evaluateLaserGainAndInversion(
        levelScheme: Int,
        activeIonDensityPerM3: Double,
        pumpRatePerSec: Double,
        metastableLifetimeSeconds: Double,
        stimulatedCrossSectionM2: Double,
        intracavityIntensityWPerM2: Double,
        wavelengthNm: Double,
        cavityLengthMeters: Double,
        refractiveIndex: Double = 1.76,
    ): LaserInversionAndGainResult {
        val nTot = activeIonDensityPerM3.coerceAtLeast(0.0)
        val wp = pumpRatePerSec.coerceAtLeast(0.0)
        val tau = metastableLifetimeSeconds.coerceAtLeast(1.0e-12)
        val wpTau = wp * tau

        val deltaN = when (levelScheme) {
            2 -> -nTot / (1.0 + 2.0 * wpTau) // always <= 0: optical pumping alone cannot invert a 2-level system
            3 -> nTot * ((wpTau - 1.0) / (wpTau + 1.0)) // positive only when W_p * tau > 1 (>50% pumped!)
            else -> nTot * (wpTau / (1.0 + wpTau)) // 4-level: lower laser level empty -> always >= 0
        }

        val sigma = stimulatedCrossSectionM2.coerceAtLeast(0.0)
        val g0 = sigma * deltaN

        // Saturation intensity I_sat = h * nu / (sigma * tau)
        val hPlanck = 6.62607015e-34
        val cLight = 299_792_458.0
        val photonEnergyJ = (hPlanck * cLight) / (wavelengthNm.coerceAtLeast(1.0) * 1.0e-9)
        val iSat = photonEnergyJ / (sigma.coerceAtLeast(1.0e-30) * tau)
        val gSat = g0 / (1.0 + intracavityIntensityWPerM2.coerceAtLeast(0.0) / iSat.coerceAtLeast(1.0e-9))

        val fsrHz = cLight / (2.0 * refractiveIndex.coerceAtLeast(1.0) * cavityLengthMeters.coerceAtLeast(1.0e-4))
        val stimulatedDominates = intracavityIntensityWPerM2 >= iSat * 0.1 && deltaN > 0.0

        return LaserInversionAndGainResult(
            populationInversionDensityPerM3 = deltaN,
            inversionAchieved = deltaN > 0.0,
            smallSignalGainPerMeter = g0,
            saturatedGainPerMeter = gSat,
            freeSpectralRangeHz = fsrHz,
            stimulatedEmissionDominatesSpontaneous = stimulatedDominates,
        )
    }

    /**
     * Gaussian laser beam propagation over long distances (e.g. Earth-to-Moon lunar laser ranging):
     * Rayleigh range z_R = pi * w0^2 / lambda, beam radius w(z) = w0 * sqrt(1 + (z / z_R)^2).
     */
    @JvmStatic
    fun evaluateGaussianBeamPropagation(
        wavelengthNm: Double,
        initialBeamWaistMeters: Double,
        distanceMeters: Double,
        beamPowerWatts: Double,
    ): GaussianBeamPropagationResult {
        val lam = wavelengthNm.coerceAtLeast(1.0) * 1.0e-9
        val w0 = initialBeamWaistMeters.coerceAtLeast(1.0e-6)
        val zR = (PI * w0 * w0) / lam
        val z = distanceMeters.coerceAtLeast(0.0)
        val wz = w0 * kotlin.math.sqrt(1.0 + (z / zR) * (z / zR))
        val area = PI * wz * wz
        val peakI = (2.0 * beamPowerWatts.coerceAtLeast(0.0)) / area.coerceAtLeast(1.0e-18)
        return GaussianBeamPropagationResult(
            rayleighRangeMeters = zR,
            beamRadiusAtDistanceMeters = wz,
            spotAreaM2 = area,
            peakIntensityWPerM2 = peakI,
        )
    }

    /**
     * Bragg multilayer mirror (e.g. 40 Mo/Si bilayers for 13.5 nm EUV lithography):
     * Bragg condition: m * lambda = 2 * d * sin(theta).
     * Peak reflectivity grows with bilayer count N and index contrast Delta_n, capped by EUV absorption (~70%).
     */
    @JvmStatic
    fun evaluateBraggMultilayerMirror(
        bilayerPeriodNm: Double,
        grazingAngleRad: Double,
        bilayerPairsN: Int,
        indexContrastDeltaN: Double = 0.08,
        orderM: Int = 1,
    ): BraggMirrorResult {
        val lambdaNm = (2.0 * bilayerPeriodNm.coerceAtLeast(0.5) * sin(grazingAngleRad)) / orderM.coerceAtLeast(1)
        val n = bilayerPairsN.coerceAtLeast(1)
        val x = n * indexContrastDeltaN.coerceAtLeast(1.0e-4) * 0.65
        val rawRefl = kotlin.math.tanh(x) * kotlin.math.tanh(x)
        // EUV (< 120 nm) suffers intrinsic photoabsorption in all solids & gases (~0.72 ceiling for Mo/Si at 13.5 nm)
        val ceiling = if (lambdaNm < 120.0) 0.72 else 0.999
        return BraggMirrorResult(
            braggWavelengthNm = lambdaNm,
            peakReflectivity = (rawRefl * ceiling).coerceIn(0.0, ceiling),
            vacuumRequiredForEuv = lambdaNm < 190.0,
        )
    }

    /**
     * Reverse Saturable Absorption / Excited-State Absorption ("laser shadow" in doped ruby):
     * When a pump beam populates an excited state whose absorption cross-section sigma_ESA exceeds
     * the ground-state cross-section sigma_GSA at the probe wavelength, the pump beam blocks the probe
     * and casts a physical shadow inside the crystal.
     */
    @JvmStatic
    fun evaluateExcitedStateLaserShadow(
        groundStateCrossSectionM2: Double,
        excitedStateCrossSectionM2: Double,
        activeIonDensityPerM3: Double,
        excitedPopulationFraction: Double,
        crystalThicknessMeters: Double,
    ): ExcitedStateShadowResult {
        val nTot = activeIonDensityPerM3.coerceAtLeast(0.0)
        val fExc = excitedPopulationFraction.coerceIn(0.0, 1.0)
        val l = crystalThicknessMeters.coerceAtLeast(0.0)
        val tOff = kotlin.math.exp(-nTot * groundStateCrossSectionM2.coerceAtLeast(0.0) * l)
        val alphaOn = nTot * ((1.0 - fExc) * groundStateCrossSectionM2 + fExc * excitedStateCrossSectionM2)
        val tOn = kotlin.math.exp(-alphaOn.coerceAtLeast(0.0) * l)
        val contrast = if (tOff > 1.0e-9) ((tOff - tOn) / tOff).coerceIn(-1.0, 1.0) else 0.0
        return ExcitedStateShadowResult(
            probeTransmissionWithPumpOff = tOff,
            probeTransmissionWithPumpOn = tOn,
            shadowContrastFraction = contrast,
            castsLaserShadow = excitedStateCrossSectionM2 > groundStateCrossSectionM2 && contrast >= 0.15,
        )
    }

    /**
     * Total Integrated Scatter (TIS) from surface micro-roughness sigma_rms:
     *   TIS = 1 - exp(-(4*pi * sigma_rms * cos(theta) / lambda)^2)
     * Explains why 13.5 nm EUV mirrors demand atomic-scale smoothness (< 0.1 nm RMS),
     * plus immersion lithography numerical aperture NA = n_medium * sin(theta_max) (e.g. water n=1.44 @ 193 nm).
     */
    @JvmStatic
    fun evaluateSurfaceRoughnessTisAndImmersion(
        wavelengthNm: Double,
        rmsRoughnessNm: Double,
        incidenceAngleRad: Double = 0.0,
        mediumRefractiveIndex: Double = 1.0,
        lensHalfAngleRad: Double = 1.2,
        processFactorK1: Double = 0.30,
    ): SurfaceScatterAndImmersionResult {
        val lam = wavelengthNm.coerceAtLeast(0.1)
        val arg = (4.0 * PI * rmsRoughnessNm.coerceAtLeast(0.0) * kotlin.math.cos(incidenceAngleRad)) / lam
        val specular = kotlin.math.exp(-arg * arg)
        val tis = (1.0 - specular).coerceIn(0.0, 1.0)
        val na = mediumRefractiveIndex.coerceAtLeast(1.0) * sin(lensHalfAngleRad.coerceIn(0.05, PI / 2.0))
        val cdNm = (processFactorK1.coerceAtLeast(0.25) * lam) / na.coerceAtLeast(0.05)
        return SurfaceScatterAndImmersionResult(tis, specular, na, cdNm)
    }

    /**
     * Phase velocity v_p = c / n vs Group velocity v_g = c / (n + omega * dn/domega).
     * In anomalous dispersion (dn/domega < 0), v_g can exceed c or become negative,
     * yet the information/signal front velocity strictly remains <= c (Einstein causality).
     */
    @JvmStatic
    fun evaluateDispersionAndVelocities(
        refractiveIndexN: Double,
        omegaDnDOmega: Double,
    ): WaveDispersionResult {
        val c = 299_792_458.0
        val n = refractiveIndexN.coerceAtLeast(0.1)
        val vp = c / n
        val nGroup = n + omegaDnDOmega
        val vg = if (kotlin.math.abs(nGroup) < 1.0e-6) c * 1.0e6 else c / nGroup
        val anomalous = omegaDnDOmega < 0.0
        val superluminalPeak = kotlin.math.abs(vg) > c || vg < 0.0
        return WaveDispersionResult(vp, vg, anomalous, superluminalPeak, c)
    }

    /**
     * Heisenberg time-energy uncertainty limit (Delta_E * Delta_t >= hbar / 2) and
     * High-Harmonic Generation (HHG) three-step cutoff: E_max = I_p + 3.17 * U_p,
     * where ponderomotive energy U_p (eV) ≈ 9.33e-14 * I(W/cm^2) * lambda(um)^2.
     */
    @JvmStatic
    fun evaluateAttosecondHhg(
        targetPulseDurationSeconds: Double,
        ionizationPotentialEv: Double,
        laserIntensityWPerCm2: Double,
        drivingWavelengthMicrons: Double = 0.8,
    ): AttosecondHhgResult {
        val hbarEvS = 6.582119569e-16
        val minBwEv = hbarEvS / (2.0 * targetPulseDurationSeconds.coerceAtLeast(1.0e-20))
        val upEv = 9.33e-14 * laserIntensityWPerCm2.coerceAtLeast(0.0) *
            drivingWavelengthMicrons.coerceAtLeast(0.05) * drivingWavelengthMicrons.coerceAtLeast(0.05)
        val eCutoff = ionizationPotentialEv.coerceAtLeast(1.0) + 3.17 * upEv
        val minLamNm = 1239.84 / eCutoff.coerceAtLeast(0.1)
        return AttosecondHhgResult(
            minRequiredBandwidthEv = minBwEv,
            ponderomotiveEnergyEv = upEv,
            hhgCutoffPhotonEnergyEv = eCutoff,
            hhgShortestWavelengthNm = minLamNm,
            canSupportAttosecondPulse = eCutoff >= minBwEv,
        )
    }

    /**
     * Radiation pressure force (Lebedev / Maxwell): F = (P / c) * (1 + R),
     * where R in [0, 1] is surface reflectivity (R = 0 black absorber -> P/c; R = 1 mirror -> 2P/c).
     * Drives solar sails and NIST femto-Newton optical force metrology.
     */
    @JvmStatic
    fun radiationPressureForceNewtons(beamPowerWatts: Double, surfaceReflectivityR: Double): Double =
        (beamPowerWatts.coerceAtLeast(0.0) / 299_792_458.0) * (1.0 + surfaceReflectivityR.coerceIn(0.0, 1.0))

    /**
     * Atmospheric Kolmogorov Turbulence (Fried parameter r_0), Adaptive Optics Deformable Mirror
     * Strehl Ratio (Maréchal approximation S = exp(-sigma_phi^2)), and Laser Guide Star correction:
     * - Without adaptive optics, angular resolution of a large aperture D >> r_0 is limited by seeing lambda / r_0!
     * - With N_actuators compensating wavefront phase variance sigma_phi^2 ~ (D / r_0)^(5/3) / N_act^(5/6),
     *   Strehl ratio S -> 1 restores the diffraction limit 1.22 * lambda / D.
     */
    @JvmStatic
    fun evaluateAdaptiveOpticsStrehl(
        apertureDiameterMeters: Double,
        friedParameterR0Meters: Double,
        deformableMirrorActuators: Int,
        wavelengthNm: Double = 550.0,
    ): Pair<Double, Double> {
        val d = apertureDiameterMeters.coerceAtLeast(0.01)
        val r0 = friedParameterR0Meters.coerceAtLeast(0.01)
        val lamM = wavelengthNm.coerceAtLeast(100.0) * 1.0e-9
        val nAct = deformableMirrorActuators.coerceAtLeast(0)
        // Residual wavefront phase variance sigma_phi^2 (rad^2): uncorrected ~ 1.03 * (D/r0)^(5/3),
        // corrected by deformable mirror ~ 0.34 * (D / (r0 * sqrt(N_act)))^(5/3)
        val dOverR0 = d / r0
        val sigmaPhiSq = if (nAct == 0) {
            1.03 * Math.pow(dOverR0, 5.0 / 3.0)
        } else {
            0.34 * Math.pow(dOverR0 / kotlin.math.sqrt(nAct.toDouble()), 5.0 / 3.0)
        }
        val strehl = kotlin.math.exp(-sigmaPhiSq.coerceAtMost(50.0))
        val effectiveResolutionArcsec = if (strehl >= 0.3) {
            (1.22 * lamM / d) * 206_264.806
        } else {
            (lamM / r0) * 206_264.806
        }
        return Pair(strehl, effectiveResolutionArcsec)
    }

    /**
     * Laser Michelson–Fabry-Pérot Interferometer (LIGO-class precision metrology):
     * - Phase shift for arm length change delta_L: delta_phi = (4 * pi / lambda) * delta_L * (2 * finesse / pi)
     * - Photon shot-noise displacement limit: delta_L_shot = (lambda / (4 * pi * (2 * finesse / pi))) / sqrt(N_photons)
     *   (higher circulating laser power P and higher cavity finesse F push sensitivity below 10^-18 m!).
     */
    @JvmStatic
    fun evaluateLaserInterferometerShotNoiseMeters(
        wavelengthNm: Double,
        circulatingPowerWatts: Double,
        cavityFinesse: Double,
        integrationTimeSeconds: Double = 0.01,
    ): Double {
        val lamM = wavelengthNm.coerceAtLeast(100.0) * 1.0e-9
        val hPlanck = 6.62607015e-34
        val cLight = 299_792_458.0
        val ePhoton = (hPlanck * cLight) / lamM
        val nPhotons = ((circulatingPowerWatts.coerceAtLeast(1.0e-9) * integrationTimeSeconds.coerceAtLeast(1.0e-6)) / ePhoton)
            .coerceAtLeast(1.0)
        val opticalGain = (2.0 * cavityFinesse.coerceAtLeast(1.0)) / kotlin.math.PI
        return (lamM / (4.0 * kotlin.math.PI * opticalGain)) / kotlin.math.sqrt(nPhotons)
    }

    /**
     * Thin-Film Transparent Conductive RF Shield (e.g. F-22 golden Au/ITO stealth canopy & touchscreens):
     * - Sheet resistance R_s = rho / d [Ohm/sq]; free-space wave impedance Z_0 ≈ 376.73 Ohm.
     * - RF shielding effectiveness: SE_dB = 20 * log10(1 + Z_0 / (2 * R_s)).
     * - Visible optical transmittance T_vis = exp(-d / delta_opt): at d ~ 10..20 nm, visible light passes (~70-85%)
     *   while X-band radar waves (R_s << Z_0) reflect >90% like a Faraday cage!
     */
    data class ThinFilmRfShieldResult(
        val sheetResistanceOhmPerSq: Double,
        val visibleTransmittanceFraction: Double,
        val rfShieldingEffectivenessDb: Double,
        val rfPowerBlockedFraction: Double,
        val opticallyTransparentAndRfStealth: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateThinFilmTransparentRfShield(
        filmThicknessNm: Double,
        bulkResistivityOhmM: Double = 2.44e-8, // Au ~ 2.44e-8 Ohm*m (ITO ~ 2e-6 Ohm*m at ~150 nm)
        opticalAbsorptionDepthNm: Double = 45.0, // Au ~ 15-45 nm effective optical penetration; ITO ~ 1500 nm
    ): ThinFilmRfShieldResult {
        val dM = filmThicknessNm.coerceAtLeast(0.5) * 1.0e-9
        // Thin-film Fuchs-Sondheimer surface scattering roughly doubles resistivity below ~20 nm
        val rhoEff = bulkResistivityOhmM.coerceAtLeast(1.0e-10) * (1.0 + 10.0 / filmThicknessNm.coerceAtLeast(0.5))
        val rSheet = rhoEff / dM
        val z0 = 376.730313
        val seDb = 20.0 * kotlin.math.log10(1.0 + z0 / (2.0 * rSheet))
        val rfTransmitted = 1.0 / Math.pow(10.0, seDb / 10.0)
        val rfBlocked = (1.0 - rfTransmitted).coerceIn(0.0, 1.0)
        val tVis = kotlin.math.exp(-filmThicknessNm.coerceAtLeast(0.0) / opticalAbsorptionDepthNm.coerceAtLeast(1.0))
        return ThinFilmRfShieldResult(
            sheetResistanceOhmPerSq = rSheet,
            visibleTransmittanceFraction = tVis,
            rfShieldingEffectivenessDb = seDb,
            rfPowerBlockedFraction = rfBlocked,
            opticallyTransparentAndRfStealth = tVis >= 0.55 && rfBlocked >= 0.90,
        )
    }

    /**
     * Solar Furnace & Thermodynamic Étendue Concentration Limit (e.g. Odeillo / Parkent 3500 °C parabolic mirror):
     * - 3D maximum geometric concentration limited by Sun angular half-angle (theta_s ≈ 0.00465 rad):
     *   C_max = n^2 / sin^2(theta_s) ≈ 46,200 (in air, n = 1).
     * - Equilibrium focal temperature via Stefan-Boltzmann: T_focus = (eta * C * I_sun / (eps * sigma))^(1/4),
     *   strictly bounded by T_sun ≈ 5778 K (2nd Law of Thermodynamics — no passive lens/mirror can exceed T_sun!).
     */
    data class SolarFurnaceResult(
        val effectiveConcentrationRatio: Double,
        val maxEtendueConcentrationRatio: Double,
        val focusedHeatFluxWPerM2: Double,
        val equilibriumFocusTempK: Double,
        val canMeltSteelAndRock: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateSolarFurnaceConcentration(
        collectorAreaM2: Double,
        focalSpotAreaM2: Double,
        solarIrradianceWPerM2: Double = 1_000.0,
        mirrorOpticalEfficiency: Double = 0.72,
        targetEmissivity: Double = 0.85,
        mediumRefractiveIndex: Double = 1.0,
    ): SolarFurnaceResult {
        val sinThetaSun = 0.004654 // Sun angular radius ~0.2667 deg
        val n = mediumRefractiveIndex.coerceAtLeast(1.0)
        val cMax = (n * n) / (sinThetaSun * sinThetaSun) // ~46,160 in air
        val cGeom = (collectorAreaM2.coerceAtLeast(1.0e-4) / focalSpotAreaM2.coerceAtLeast(1.0e-6)).coerceAtMost(cMax)
        val flux = mirrorOpticalEfficiency.coerceIn(0.01, 1.0) * cGeom * solarIrradianceWPerM2.coerceAtLeast(0.0)
        val sigmaSb = 5.670374419e-8
        val tEq = Math.pow(flux / (targetEmissivity.coerceIn(0.05, 1.0) * sigmaSb), 0.25).coerceAtMost(5_778.0)
        return SolarFurnaceResult(
            effectiveConcentrationRatio = cGeom,
            maxEtendueConcentrationRatio = cMax,
            focusedHeatFluxWPerM2 = flux,
            equilibriumFocusTempK = tEq,
            canMeltSteelAndRock = tEq >= 1_850.0,
        )
    }
}
