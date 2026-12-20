package io.github.antonovichkorp.chemmod.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;

/**
 * Soft-reflection bridge to TerraFirmaCraft's seasonal climate system (zero hard dependency).
 *
 * When TFC is installed, reads the live seasonal temperature at (Level, BlockPos) via
 * {@code net.dries007.tfc.util.climate.Climate.getTemperature(Level, BlockPos)} so Fundamental
 * Science vials, phase transitions (freezing/boiling), and gas physics follow TFC seasons.
 * Falls back cleanly to vanilla biome + altitude temperature when TFC is not installed.
 */
public final class TfcClimateAdapter {
    private static volatile boolean resolved = false;
    private static Method tfcGetTemperature = null;

    private TfcClimateAdapter() {}

    /** Local ambient temperature in Kelvin, synchronized with TerraFirmaCraft seasons when loaded. */
    public static double ambientTemperatureKelvin(Level level, BlockPos pos) {
        if (level == null || pos == null) return 293.15;
        Double tfcCelsius = queryTfcTemperatureCelsius(level, pos);
        if (tfcCelsius != null && Double.isFinite(tfcCelsius)) {
            return Math.max(150.0, tfcCelsius + 273.15);
        }
        // Vanilla fallback: biome base temperature (0.8 ~ 20°C, 0.0 ~ 0°C, 2.0 ~ 40°C) minus lapse rate 6.5 K/km
        float biomeTemp = level.getBiome(pos).value().getBaseTemperature();
        double seaLevelC = biomeTemp * 22.0 + 2.0;
        double altMeters = Math.max(0.0, pos.getY() - level.getSeaLevel());
        double tempC = seaLevelC - altMeters * 0.0065;
        return Math.max(180.0, tempC + 273.15);
    }

    /** Local barometric pressure in Pascals from barometric altitude formula P = P0 * exp(-h / 8500). */
    public static double ambientPressurePa(Level level, BlockPos pos) {
        if (level == null || pos == null) return 101_325.0;
        double altMeters = Math.max(-500.0, pos.getY() - level.getSeaLevel());
        return 101_325.0 * Math.exp(-altMeters / 8500.0);
    }

    private static Double queryTfcTemperatureCelsius(Level level, BlockPos pos) {
        if (!ModList.get().isLoaded("tfc")) return null;
        if (!resolved) {
            synchronized (TfcClimateAdapter.class) {
                if (!resolved) {
                    try {
                        Class<?> climateClass = Class.forName("net.dries007.tfc.util.climate.Climate");
                        tfcGetTemperature = climateClass.getMethod("getTemperature", Level.class, BlockPos.class);
                    } catch (Throwable ignored) {
                        tfcGetTemperature = null;
                    }
                    resolved = true;
                }
            }
        }
        if (tfcGetTemperature == null) return null;
        try {
            Object value = tfcGetTemperature.invoke(null, level, pos);
            if (value instanceof Number n) {
                return n.doubleValue();
            }
        } catch (Throwable ignored) {}
        return null;
    }
}
