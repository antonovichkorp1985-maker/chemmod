package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasField;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GasSensorReaderTest {
    private static final GasCell CELL = new GasCell(0, 0, 0);

    @Test
    void pureMethaneGivesCombustibleFractionOneAndCorrectPressure() {
        var field = new GasField(4.0);
        field.addMoles(CELL, "CH4", 2.0);

        GasSensorReader.SensorReading reading = GasSensorReader.read(field, CELL);

        assertEquals(1.0, reading.combustibleMoleFraction(), 1e-12);
        assertEquals(0.0, reading.toxicMoleFraction(), 1e-12);
        // p = nRT/V = 2 * 8.314 * 293.15 / 64
        assertEquals(2.0 * 8.314 * 293.15 / 64.0, reading.pressurePascals(), 1e-6);
        assertEquals(Map.of("CH4", 2.0), reading.composition());
    }

    @Test
    void carbonMonoxideIsBothCombustibleAndToxic() {
        var field = new GasField(4.0);
        field.addMoles(CELL, "CO", 1.0);
        field.addMoles(CELL, "N2", 9.0);

        GasSensorReader.SensorReading reading = GasSensorReader.read(field, CELL);

        assertEquals(0.1, reading.combustibleMoleFraction(), 1e-12);
        assertEquals(0.1, reading.toxicMoleFraction(), 1e-12);
    }

    @Test
    void emptyCellHasZeroPressureAndZeroFractions() {
        var field = new GasField(4.0);

        GasSensorReader.SensorReading reading = GasSensorReader.read(field, CELL);

        assertEquals(0.0, reading.pressurePascals(), 1e-12);
        assertEquals(0.0, reading.combustibleMoleFraction(), 1e-12);
        assertEquals(0.0, reading.toxicMoleFraction(), 1e-12);
        assertTrue(reading.composition().isEmpty());
    }
}
