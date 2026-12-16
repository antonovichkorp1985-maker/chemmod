package io.github.antonovichkorp.chemmod.integration;

import io.github.antonovichkorp.chemmod.core.physics.SolarIrradianceAssessment;
import io.github.antonovichkorp.chemmod.core.physics.SolarIrradianceEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Computes real-time downwelling solar irradiance (W/m^2) and cloud/weather UV transmission
 * at any world position, coupling Minecraft's celestial sun angle, cloud/rain/thunder weather,
 * and sky visibility to [SolarIrradianceEngine].
 *
 * Used by photochemistry (e.g. UV chlorination of methane), phosphor charging, and external
 * solar-power / sensor integrations.
 */
public final class SolarIrradianceAdapter {
    private SolarIrradianceAdapter() {}

    public static SolarIrradianceAssessment evaluate(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return SolarIrradianceEngine.evaluate(0.0, 0.0, 0.0, 0.0, true);
        }
        boolean canSeeSky = level.canSeeSky(pos);
        double timeOfDay = level.getTimeOfDay(1.0F);
        double rain = level.getRainLevel(1.0F);
        double thunder = level.getThunderLevel(1.0F);
        // Derive cloud cover from weather + gentle diurnal/synoptic cloud variation
        double synopticClouds = 0.18 + 0.18 * Math.sin(level.getDayTime() / 12000.0);
        double cloudCover = Math.max(synopticClouds, Math.max(rain * 0.85, thunder * 0.98));
        return SolarIrradianceEngine.evaluate(timeOfDay, cloudCover, rain, thunder, canSeeSky);
    }

    public static double solarIrradianceWattsPerM2(Level level, BlockPos pos) {
        return evaluate(level, pos).getIrradianceWattsPerM2();
    }

    public static double uvTransmissionFraction(Level level, BlockPos pos) {
        return evaluate(level, pos).getUvIntensity();
    }
}
