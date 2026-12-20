package io.github.antonovichkorp.chemmod.telemetry;

import io.github.antonovichkorp.chemmod.api.ChemFieldApi;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.telemetry.TelemetryChannel;
import io.github.antonovichkorp.chemmod.core.telemetry.TelemetryReading;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;

/**
 * Direct field sensors (plan 7.3, §8.5).
 * Reads ChemMod's physical fields directly (replacing SENSOR_SIGNAL) and publishes typed readings
 * onto {@link TelemetryChannel}.
 */
public final class FieldSensorService {
    private FieldSensorService() {}

    /** Samples molar concentration (mol/m³) of [targetSpecies] at [pos] and publishes to [channel]. */
    public static TelemetryReading sampleGasConcentration(
        Level level,
        BlockPos pos,
        Molecule targetSpecies,
        TelemetryChannel channel,
        String topic
    ) {
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        double moles = gas.molesAt(pos, targetSpecies);
        double cellVol = WorldGasField.CELL_SIZE_METRES * WorldGasField.CELL_SIZE_METRES * WorldGasField.CELL_SIZE_METRES;
        double concentration = moles / cellVol;
        TelemetryReading reading = new TelemetryReading(
            topic,
            "gas_concentration:" + targetSpecies.formula(),
            concentration,
            "mol/m^3"
        );
        channel.publish(reading);
        return reading;
    }

    /** Samples temperature (K) directly from {@link ChemFieldApi#thermalField} and publishes to [channel]. */
    public static TelemetryReading sampleTemperature(
        Level level,
        BlockPos pos,
        TelemetryChannel channel,
        String topic
    ) {
        ChemFieldApi.ThermalPointSnapshot snap = ChemFieldApi.thermalField(level, pos);
        TelemetryReading reading = new TelemetryReading(topic, "temperature", snap.temperatureKelvin(), "K");
        channel.publish(reading);
        return reading;
    }

    /** Samples shielded radiation dose rate (µSv/h) from {@link ChemFieldApi#radField} and publishes to [channel]. */
    public static TelemetryReading sampleRadiation(
        Level level,
        BlockPos pos,
        TelemetryChannel channel,
        String topic
    ) {
        ChemFieldApi.RadiationSectionSnapshot snap = ChemFieldApi.radField(level, SectionPos.of(pos));
        TelemetryReading reading = new TelemetryReading(
            topic,
            "radiation_dose_rate",
            snap.ambientDoseRateMicrosievertPerHour(),
            "uSv/h"
        );
        channel.publish(reading);
        return reading;
    }
}
