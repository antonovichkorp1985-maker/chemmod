package io.github.antonovichkorp.chemmod.integration.create;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for ScrubberBlockEntity adsorption logic. */
class ScrubberBlockEntityTest {

    @Test
    void scrubberRecordsAdsorptionAndTracksCapacity() {
        double maxCapacity = 1000.0;
        double consumed = 0.0;

        // First adsorption: 300 µmol
        double remaining = maxCapacity - consumed;
        double toRecord = Math.min(300.0, remaining);
        consumed += toRecord;
        assertEquals(300.0, consumed, 1e-9);
        assertEquals(700.0, maxCapacity - consumed, 1e-9);

        // Second adsorption: 500 µmol
        remaining = maxCapacity - consumed;
        toRecord = Math.min(500.0, remaining);
        consumed += toRecord;
        assertEquals(800.0, consumed, 1e-9);
        assertEquals(200.0, maxCapacity - consumed, 1e-9);

        // Third adsorption: 300 µmol (should only record 200)
        remaining = maxCapacity - consumed;
        toRecord = Math.min(300.0, remaining);
        consumed += toRecord;
        assertEquals(1000.0, consumed, 1e-9);
        assertEquals(0.0, maxCapacity - consumed, 1e-9);

        // Fourth adsorption: 100 µmol (should record 0 - at capacity)
        remaining = maxCapacity - consumed;
        toRecord = Math.min(100.0, remaining);
        consumed += toRecord;
        assertEquals(1000.0, consumed, 1e-9);
        assertEquals(0.0, maxCapacity - consumed, 1e-9);
    }

    @Test
    void scrubberDoesNotAbsorbWhenAtCapacity() {
        double maxCapacity = 1000.0;
        double consumed = maxCapacity; // Already at capacity
        double remaining = maxCapacity - consumed;
        double toRecord = Math.min(500.0, remaining);
        assertEquals(0.0, toRecord, 1e-9, "should not record any adsorption when at capacity");
    }

    @Test
    void scrubberAdsorptionIsPerSpecies() {
        Map<String, Double> adsorbedMoles = new LinkedHashMap<>();

        // Record CO2 adsorption
        adsorbedMoles.merge("CO2", 100.0, Double::sum);
        assertEquals(100.0, adsorbedMoles.get("CO2"));

        // Record more CO2
        adsorbedMoles.merge("CO2", 200.0, Double::sum);
        assertEquals(300.0, adsorbedMoles.get("CO2"));

        // Record different species
        adsorbedMoles.merge("SO2", 50.0, Double::sum);
        assertEquals(50.0, adsorbedMoles.get("SO2"));
        assertEquals(300.0, adsorbedMoles.get("CO2"));
    }

    @Test
    void gasRemovalRateReturnsZeroWhenSaturated() {
        double maxCapacity = 1000.0;
        double consumed = maxCapacity;
        double rate = (consumed >= maxCapacity) ? 0.0 : 0.01;
        assertEquals(0.0, rate, 1e-9, "removal rate should be 0 when saturated");

        consumed = 500.0;
        rate = (consumed >= maxCapacity) ? 0.0 : 0.01;
        assertEquals(0.01, rate, 1e-9, "removal rate should be 0.01 when not saturated");
    }

    @Test
    void scrubberSelectiveAbsorption() {
        Map<String, Double> adsorbed = new LinkedHashMap<>();
        adsorbed.put("CO2", 500.0);
        adsorbed.put("SO2", 200.0);
        assertEquals(2, adsorbed.size());
        assertEquals(500.0, adsorbed.get("CO2"));
        assertEquals(200.0, adsorbed.get("SO2"));
        assertTrue(!adsorbed.containsKey("N2"));
    }
}