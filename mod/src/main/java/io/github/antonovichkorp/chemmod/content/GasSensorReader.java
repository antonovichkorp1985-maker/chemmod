package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasField;
import net.minecraft.core.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure reading logic for the gas sensor: extracts composition, pressure and
 * combustible / toxic mole fractions from a {@link GasField} cell.
 * Kept separate from the block entity so it can be unit-tested without a level.
 */
public final class GasSensorReader {
    private static final double CELL_VOLUME_M3 = 4.0 * 4.0 * 4.0;
    private static final double AMBIENT_TEMPERATURE_KELVIN = 293.15;
    private static final double GAS_CONSTANT_J_PER_MOL_K = 8.314;

    private GasSensorReader() {}

    public static SensorReading read(GasField field, GasCell cell) {
        Map<String, Double> composition = new LinkedHashMap<>();
        double totalMoles = 0.0;
        double combustible = 0.0;
        double toxic = 0.0;

        for (String species : field.speciesIn(cell)) {
            double moles = field.molesOf(cell, species);
            composition.put(species, moles);
            totalMoles += moles;
            if (isCombustible(species)) combustible += moles;
            if (isToxic(species)) toxic += moles;
        }

        double pressure = totalMoles * GAS_CONSTANT_J_PER_MOL_K *
            AMBIENT_TEMPERATURE_KELVIN / CELL_VOLUME_M3;
        double combustibleFraction = totalMoles > 0.0 ? combustible / totalMoles : 0.0;
        double toxicFraction = totalMoles > 0.0 ? toxic / totalMoles : 0.0;

        return new SensorReading(pressure, combustibleFraction, toxicFraction, composition);
    }

    private static boolean isCombustible(String species) {
        return switch (species) {
            case "CH4", "H2", "CO" -> true;
            default -> false;
        };
    }

    private static boolean isToxic(String species) {
        return switch (species) {
            case "CO", "Cl2", "NH3", "SO2", "H2S" -> true;
            default -> false;
        };
    }

    public record SensorReading(
        double pressurePascals,
        double combustibleMoleFraction,
        double toxicMoleFraction,
        Map<String, Double> composition
    ) {}
}