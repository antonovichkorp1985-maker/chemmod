package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.max

/**
 * Result of evaluating an optical / laser / EUV photolithography exposure system from first principles.
 */
data class LithographyResolutionResult(
    val wavelengthNm: Double,
    val photonEnergyEv: Double,
    val numericalAperture: Double,
    val k1Factor: Double,
    val multiPatterningDivisor: Int,
    /** Minimum printable Critical Dimension CD = (k1 * lambda / NA) / multiPatterningDivisor (nm). */
    val minFeatureSizeNm: Double,
    /** Optical Depth of Focus DOF = 0.5 * lambda / NA^2 (nm). */
    val depthOfFocusNm: Double,
    /** Achievable [ConductorScale] permitted by this optical system (no magic skipping to 3 nm!). */
    val achievableScale: ConductorScale,
    /** True when EUV (<= 20 nm) requires reflective Mo/Si Bragg mirrors in vacuum (lenses absorb EUV). */
    val requiresVacuumReflectiveOptics: Boolean,
)

/**
 * First-principles Optical & Laser/EUV Photolithography engine (ZERO hardcoded tech-tier tables).
 *
 * Reaching micrometer and nanometer semiconductor scales requires real optical physics:
 *  - Rayleigh diffraction limit: CD_min = k1 * lambda / NA (minimum theoretical k1 ≈ 0.25);
 *  - Depth of focus: DOF = k2 * lambda / NA^2 (shrinks quadratically with NA, demanding wafer flatness);
 *  - Multi-patterning (SADP = 2x, SAQP = 4x) divides pitch at the cost of extra etch/deposition cycles;
 *  - EUV (lambda = 13.5 nm from Sn-plasma) is absorbed by glass/air and requires vacuum + reflective mirrors.
 */
object PhotolithographyEngine {
    private const val HC_EV_NM = 1239.841984

    /**
     * Computes minimum printable feature size (nm), depth of focus (nm), and achievable [ConductorScale]
     * strictly from source [wavelengthNm], lens/mirror [numericalAperture], process factor [k1Factor],
     * and [multiPatterningDivisor] (1 = single exposure, 2 = SADP, 4 = SAQP).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateExposure(
        wavelengthNm: Double,
        numericalAperture: Double,
        k1Factor: Double = 0.35,
        multiPatterningDivisor: Int = 1,
    ): LithographyResolutionResult {
        val lam = wavelengthNm.coerceAtLeast(1.0)
        val na = numericalAperture.coerceIn(0.05, 1.50) // Immersion ArFi reaches ~1.35 in water
        val k1 = k1Factor.coerceIn(0.25, 1.0)           // 0.25 is the physical Abbe diffraction wall
        val mp = multiPatterningDivisor.coerceIn(1, 4)

        val singleExposureCdNm = (k1 * lam) / na
        val effectiveCdNm = singleExposureCdNm / mp
        val dofNm = (0.5 * lam) / (na * na)
        val photonEv = HC_EV_NM / lam

        val scale = when {
            effectiveCdNm <= 4.0 -> ConductorScale.NODE_3NM
            effectiveCdNm <= 9.0 -> ConductorScale.NODE_7NM
            effectiveCdNm <= 20.0 -> ConductorScale.NODE_14NM
            effectiveCdNm <= 150.0 -> ConductorScale.NANOMETER_100
            effectiveCdNm <= 1_500.0 -> ConductorScale.MICROMETER_1
            effectiveCdNm <= 15_000.0 -> ConductorScale.MICROMETER_10
            else -> ConductorScale.MILLIMETER
        }

        return LithographyResolutionResult(
            wavelengthNm = lam,
            photonEnergyEv = photonEv,
            numericalAperture = na,
            k1Factor = k1,
            multiPatterningDivisor = mp,
            minFeatureSizeNm = effectiveCdNm,
            depthOfFocusNm = dofNm,
            achievableScale = scale,
            requiresVacuumReflectiveOptics = lam <= 50.0,
        )
    }

    /**
     * Checks whether a photoresist with activation threshold [thresholdEnergyEv] can be exposed
     * by a light source of [wavelengthNm] (photochemical quantum threshold h*nu >= E_act).
     */
    @JvmStatic
    fun canExposePhotoresist(wavelengthNm: Double, thresholdEnergyEv: Double): Boolean =
        (HC_EV_NM / wavelengthNm.coerceAtLeast(1.0)) >= thresholdEnergyEv

    /**
     * Checks whether a target trace scale is physically printable by the given lithography setup.
     * Manual hand-placement only reaches [ConductorScale.VOXEL_PIXEL] and [ConductorScale.MILLIMETER].
     */
    @JvmStatic
    fun canFabricateScale(exposure: LithographyResolutionResult, targetScale: ConductorScale): Boolean {
        val targetWidthNm = targetScale.featureWidthMeters * 1.0e9
        return exposure.minFeatureSizeNm <= targetWidthNm * 1.15
    }
}
