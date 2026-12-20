package io.github.antonovichkorp.chemmod.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;

/**
 * Soft-reflection bridge to PMWeather's live wind engine (zero hard dependency).
 *
 * When PMWeather is installed, calls {@code dev.protomanly.pmweather.weather.WindEngine.getWind(BlockPos, Level)}
 * so Fundamental Science gas clouds advect with the EXACT same wind direction & speed as PMWeather.
 */
public final class PmWeatherWindAdapter {
    private static volatile boolean resolved = false;
    private static Method getWindMethod = null;

    private PmWeatherWindAdapter() {}

    /** Returns live PMWeather wind vector at (pos, level), or null if PMWeather is not installed. */
    public static Vec3 queryWind(Level level, BlockPos pos) {
        if (level == null || pos == null || !ModList.get().isLoaded("pmweather")) return null;
        if (!resolved) {
            synchronized (PmWeatherWindAdapter.class) {
                if (!resolved) {
                    try {
                        Class<?> cls = Class.forName("dev.protomanly.pmweather.weather.WindEngine");
                        getWindMethod = cls.getMethod("getWind", BlockPos.class, Level.class);
                    } catch (Throwable ignored) {
                        getWindMethod = null;
                    }
                    resolved = true;
                }
            }
        }
        if (getWindMethod == null) return null;
        try {
            Object res = getWindMethod.invoke(null, pos, level);
            if (res instanceof Vec3 v && Double.isFinite(v.x) && Double.isFinite(v.z)) {
                return v;
            }
        } catch (Throwable ignored) {}
        return null;
    }
}
