package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow

data class SolarIrradianceAssessment(
    /** Solar elevation angle above horizon in degrees (<= 0 at night). */
    val solarElevationDegrees: Double,
    /** Atmospheric & cloud transmission factor τ in [0.0, 1.0]. */
    val atmosphericTransmission: Double,
    /** Total downwelling solar irradiance on a horizontal surface (W/m^2, clear noon ~1000 W/m^2). */
    val irradianceWattsPerM2: Double,
    /** Effective UV intensity in [0.0, 1.0] driving photochemistry (e.g. CH4 + Cl2) & phosphor charging. */
    val uvIntensity: Double,
)

/**
 * First-principles Solar Irradiance & Cloud/Weather Optical Transmission engine.
 *
 * Computes real downwelling solar flux (W/m^2) and UV transmission from:
 *  - Solar elevation angle (time of day) & atmospheric Air Mass attenuation
 *  - Cloud cover fraction [0.0 = clear sky, 1.0 = thick overcast] & precipitation/thunderstorms
 *  - Sky visibility (indoors/underground = 0 solar flux)
 * So solar panels, photochemistry, and phosphors naturally produce different output on sunny vs cloudy days.
 */
object SolarIrradianceEngine {
    /** Top-of-atmosphere solar constant (W/m^2). */
    const val SOLAR_CONSTANT_W_M2: Double = 1361.0

    /**
     * @param timeOfDayFraction Minecraft celestial angle fraction in [0, 1) where 0.0 = noon, 0.25 = sunset, 0.5 = midnight, 0.75 = sunrise
     * @param cloudCoverFraction [0.0 = clear, 0.5 = partly cloudy, 0.85 = overcast, 1.0 = thick storm cloud]
     * @param rainLevel [0.0..1.0]
     * @param thunderLevel [0.0..1.0]
     * @param canSeeSky true if open to the sky
     */
    @JvmStatic
    @JvmOverloads
    fun evaluate(
        timeOfDayFraction: Double,
        cloudCoverFraction: Double = 0.0,
        rainLevel: Double = 0.0,
        thunderLevel: Double = 0.0,
        canSeeSky: Boolean = true,
    ): SolarIrradianceAssessment {
        if (!canSeeSky) {
            return SolarIrradianceAssessment(0.0, 0.0, 0.0, 0.0)
        }
        val sunCos = cos(timeOfDayFraction * 2.0 * PI)
        val elevationSin = max(0.0, sunCos)
        val elevationDeg = Math.toDegrees(kotlin.math.asin(elevationSin.coerceIn(0.0, 1.0)))
        if (elevationSin <= 0.01) {
            return SolarIrradianceAssessment(0.0, 0.0, 0.0, 0.0)
        }

        // Clear-sky Beer-Lambert attenuation through atmospheric Air Mass (AM ≈ 1 / sin(α))
        val airMass = (1.0 / elevationSin).coerceAtMost(10.0)
        val clearSkyTrans = 0.75.pow(airMass.pow(0.678))

        // Cloud & storm optical attenuation (Kasten-Czeplak cloud formula: 1 - 0.75 * N^3.4)
        val clouds = max(cloudCoverFraction, max(rainLevel * 0.85, thunderLevel * 0.98)).coerceIn(0.0, 1.0)
        val cloudTrans = (1.0 - 0.78 * clouds.pow(2.2) - 0.14 * thunderLevel.coerceIn(0.0, 1.0)).coerceIn(0.05, 1.0)

        val totalTrans = (clearSkyTrans * cloudTrans).coerceIn(0.0, 1.0)
        val irradiance = SOLAR_CONSTANT_W_M2 * elevationSin * totalTrans
        // UV attenuates slightly faster than visible light under clouds/low sun
        val uv = (elevationSin * totalTrans * (1.0 - 0.15 * clouds) / 0.75).coerceIn(0.0, 1.0)

        return SolarIrradianceAssessment(
            solarElevationDegrees = elevationDeg,
            atmosphericTransmission = totalTrans,
            irradianceWattsPerM2 = irradiance,
            uvIntensity = uv,
        )
    }
}
