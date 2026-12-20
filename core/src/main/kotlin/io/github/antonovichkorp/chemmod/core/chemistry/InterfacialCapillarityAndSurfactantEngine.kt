package io.github.antonovichkorp.chemmod.core.chemistry

import kotlin.math.acos
import kotlin.math.cos

data class WettingAndCapillarityResult(
    val contactAngleRad: Double,
    val contactAngleDeg: Double,
    val wettingRegime: String,
    val laplacePressurePa: Double,
    val jurinCapillaryHeightMeters: Double,
)

data class AdsorptionAndSurfactantResult(
    val langmuirCoverageTheta: Double,
    val betRelativeUptake: Double,
    val effectiveSurfaceTensionNPerM: Double,
    val micellesFormed: Boolean,
    val emulsionOrFoamStabilized: Boolean,
)

/**
 * First-principles Interfacial Thermodynamics, Wetting, Capillarity, Adsorption, and Surfactants engine.
 *
 * ZERO substance tables — implements Young's wetting equation, Young–Laplace pressure,
 * Jurin capillary rise/depression, Langmuir & BET adsorption isotherms, and surfactant CMC / micellization.
 */
object InterfacialCapillarityAndSurfactantEngine {

    const val G0 = 9.80665

    /**
     * Young's equation: cos(theta) = (gamma_SV - gamma_SL) / gamma_LV
     * Laplace pressure: dP = 2 * gamma_LV * cos(theta) / r
     * Jurin capillary height: h = 2 * gamma_LV * cos(theta) / (rho * g * r)
     * (Positive h = water rising in hydrophilic glass/soil; negative h = mercury depression).
     */
    @JvmStatic
    fun evaluateWettingAndCapillarity(
        gammaSvNPerM: Double,
        gammaSlNPerM: Double,
        gammaLvNPerM: Double,
        poreRadiusMeters: Double,
        liquidDensityKgPerM3: Double,
        gravityMPerS2: Double = G0,
    ): WettingAndCapillarityResult {
        val gLv = gammaLvNPerM.coerceAtLeast(1.0e-5)
        val cosTheta = ((gammaSvNPerM - gammaSlNPerM) / gLv).coerceIn(-1.0, 1.0)
        val thetaRad = acos(cosTheta)
        val thetaDeg = Math.toDegrees(thetaRad)

        val regime = when {
            thetaDeg < 10.0 -> "SUPERHYDROPHILIC_COMPLETE_WETTING"
            thetaDeg < 90.0 -> "HYDROPHILIC_WETTING"
            thetaDeg < 150.0 -> "HYDROPHOBIC_NON_WETTING"
            else -> "SUPERHYDROPHOBIC"
        }

        val r = poreRadiusMeters.coerceAtLeast(1.0e-9)
        val dP = (2.0 * gLv * cosTheta) / r
        val h = dP / (liquidDensityKgPerM3.coerceAtLeast(1.0) * gravityMPerS2.coerceAtLeast(0.01))

        return WettingAndCapillarityResult(
            contactAngleRad = thetaRad,
            contactAngleDeg = thetaDeg,
            wettingRegime = regime,
            laplacePressurePa = dP,
            jurinCapillaryHeightMeters = h,
        )
    }

    /**
     * Langmuir monolayer adsorption theta = K*P / (1 + K*P),
     * BET multilayer uptake v/v_m = c*x / ((1 - x)*(1 + (c - 1)*x)) for relative pressure x = P/P0,
     * and surfactant surface-tension lowering with Critical Micelle Concentration (CMC) plateau.
     */
    @JvmStatic
    fun evaluateAdsorptionAndSurfactant(
        gasPressurePa: Double,
        saturationPressurePa: Double,
        langmuirKPerPa: Double,
        betConstantC: Double,
        surfactantConcMolPerL: Double,
        cmcMolPerL: Double,
        pureSolventTensionNPerM: Double = 0.0728,
        minSurfactantTensionNPerM: Double = 0.030,
    ): AdsorptionAndSurfactantResult {
        val p = gasPressurePa.coerceAtLeast(0.0)
        val kp = langmuirKPerPa.coerceAtLeast(0.0) * p
        val theta = kp / (1.0 + kp)

        val x = (p / saturationPressurePa.coerceAtLeast(1.0)).coerceIn(0.0, 0.92)
        val cBet = betConstantC.coerceAtLeast(1.0)
        val betUptake = (cBet * x) / ((1.0 - x) * (1.0 + (cBet - 1.0) * x))

        val cmc = cmcMolPerL.coerceAtLeast(1.0e-9)
        val conc = surfactantConcMolPerL.coerceAtLeast(0.0)
        val micelles = conc >= cmc
        val frac = (conc / cmc).coerceIn(0.0, 1.0)
        val gammaEff = pureSolventTensionNPerM - (pureSolventTensionNPerM - minSurfactantTensionNPerM) * frac
        val stabilized = conc >= 0.5 * cmc

        return AdsorptionAndSurfactantResult(
            langmuirCoverageTheta = theta,
            betRelativeUptake = betUptake,
            effectiveSurfaceTensionNPerM = gammaEff,
            micellesFormed = micelles,
            emulsionOrFoamStabilized = stabilized,
        )
    }
}
