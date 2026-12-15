package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.pow

data class ThermalStepResult(
    val initialTempK: Double,
    val finalTempK: Double,
    /** Net conduction heat transfer rate (W; positive = losing heat to colder sink, negative = gaining heat). */
    val conductionWatts: Double,
    /** Net convection heat transfer rate (W). */
    val convectionWatts: Double,
    /** Net radiative heat transfer rate (W) via Stefan-Boltzmann T^4 law. */
    val radiationWatts: Double,
    /** Total heat lost to environment over dt (J). */
    val totalEnvironmentalLossJoules: Double,
)

/**
 * First-principles Heat Transfer engine covering ALL THREE physical mechanisms:
 *  1. Conduction (Fourier's law): q = k * A * (T_1 - T_2) / Δx
 *  2. Convection (Newton's law): q = h * A * (T_s - T_fluid)
 *  3. Thermal Radiation (Stefan–Boltzmann law): q = ε * σ * A * (T^4 - T_env^4)
 * Plus Wien's displacement law (`λ_max = b / T`) and blackbody incandescence RGB color.
 */
object HeatTransferEngine {
    /** Stefan–Boltzmann constant σ = 5.670374419 × 10^-8 W / (m^2 · K^4). */
    const val STEFAN_BOLTZMANN_SIGMA: Double = 5.670374419e-8

    /** Wien's displacement constant b = 2.897771955 × 10^6 nm · K. */
    const val WIEN_CONSTANT_NM_K: Double = 2_897_771.955

    /** Fourier's law of thermal conduction (Watts, positive from T1 -> T2). */
    @JvmStatic
    fun conductionWatts(
        thermalConductivityWPerMK: Double,
        areaM2: Double,
        temp1K: Double,
        temp2K: Double,
        thicknessM: Double,
    ): Double {
        require(thermalConductivityWPerMK >= 0.0 && areaM2 >= 0.0 && thicknessM > 0.0)
        return thermalConductivityWPerMK * areaM2 * (temp1K - temp2K) / thicknessM
    }

    /** Newton's law of convective cooling/heating (Watts, positive from surface -> fluid). */
    @JvmStatic
    fun convectionWatts(
        convectionCoeffWPerM2K: Double,
        areaM2: Double,
        surfaceTempK: Double,
        fluidTempK: Double,
    ): Double {
        require(convectionCoeffWPerM2K >= 0.0 && areaM2 >= 0.0)
        return convectionCoeffWPerM2K * areaM2 * (surfaceTempK - fluidTempK)
    }

    /** Stefan–Boltzmann radiative heat exchange (Watts, positive from surface -> surroundings). */
    @JvmStatic
    fun radiationWatts(
        emissivity: Double,
        areaM2: Double,
        surfaceTempK: Double,
        ambientTempK: Double,
    ): Double {
        require(emissivity in 0.0..1.0 && areaM2 >= 0.0 && surfaceTempK >= 0.0 && ambientTempK >= 0.0)
        return emissivity * STEFAN_BOLTZMANN_SIGMA * areaM2 * (surfaceTempK.pow(4) - ambientTempK.pow(4))
    }

    /** Wien's displacement law peak emission wavelength λ_max (nm). */
    @JvmStatic
    fun wienPeakWavelengthNm(temperatureK: Double): Double {
        require(temperatureK > 0.0)
        return WIEN_CONSTANT_NM_K / temperatureK
    }

    /**
     * Approximate visible blackbody incandescence RGB (0xRRGGBB), or null when below visible glow (< 780 K).
     */
    @JvmStatic
    fun blackbodyGlowRgb(temperatureK: Double): Int? = when {
        temperatureK < 780.0 -> null
        temperatureK < 1000.0 -> 0x991B1B // Dull cherry-red
        temperatureK < 1250.0 -> 0xEA580C // Bright red-orange
        temperatureK < 1550.0 -> 0xF59E0B // Orange-yellow
        temperatureK < 2200.0 -> 0xFEF08A // Yellow-white
        temperatureK < 4000.0 -> 0xFFFFFF // Incandescent white
        else -> 0xBAE6FD                  // Blue-white plasma
    }

    /**
     * Advances a vessel/vial's temperature over [dtSeconds] combining exothermic/endothermic
     * reaction heat [reactionHeatJoules] (positive = exothermic, negative = endothermic) with
     * conduction, convection, and Stefan-Boltzmann radiation.
     */
    @JvmStatic
    @JvmOverloads
    fun stepThermalState(
        currentTempK: Double,
        ambientTempK: Double = 293.15,
        heatCapacityJPerK: Double = 120.0,
        surfaceAreaM2: Double = 0.008,
        convectionCoeffWPerM2K: Double = 12.0,
        emissivity: Double = 0.88,
        conductionWattsIn: Double = 0.0,
        reactionHeatJoules: Double = 0.0,
        dtSeconds: Double = 1.0,
    ): ThermalStepResult {
        require(currentTempK > 0.0 && ambientTempK > 0.0 && heatCapacityJPerK > 0.0 && dtSeconds >= 0.0)
        val qConv = convectionWatts(convectionCoeffWPerM2K, surfaceAreaM2, currentTempK, ambientTempK)
        val qRad = radiationWatts(emissivity, surfaceAreaM2, currentTempK, ambientTempK)
        val qCondLoss = -conductionWattsIn
        val netLossWatts = qConv + qRad + qCondLoss
        val lossJoules = netLossWatts * dtSeconds
        val deltaT = (reactionHeatJoules - lossJoules) / heatCapacityJPerK
        // Clamp against numerical overshoot past ambient when no external heat source is present
        val rawFinal = (currentTempK + deltaT).coerceAtLeast(10.0)
        val finalT = if (reactionHeatJoules == 0.0 && conductionWattsIn == 0.0) {
            if (currentTempK > ambientTempK) rawFinal.coerceAtLeast(ambientTempK)
            else rawFinal.coerceAtMost(ambientTempK)
        } else {
            rawFinal
        }
        return ThermalStepResult(
            initialTempK = currentTempK,
            finalTempK = finalT,
            conductionWatts = qCondLoss,
            convectionWatts = qConv,
            radiationWatts = qRad,
            totalEnvironmentalLossJoules = lossJoules,
        )
    }
}
