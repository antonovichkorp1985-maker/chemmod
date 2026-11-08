package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.gas.GasScrubberRule;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for RespiratorFilterContents and filter logic (pure Java, no Minecraft dependencies). */
class RespiratorFilterContentsTest {

    private static final GasScrubberRule RULE = GasScrubberRule.DEFAULT;

    @Test
    void filterContentsFresh() {
        RespiratorFilterContents contents = RespiratorFilterContents.fresh(1.0e-3); // 1000 µmol
        assertEquals(1.0e-3, contents.capacityMoles(), 1e-12);
        assertEquals(0.0, contents.consumedMoles(), 1e-12);
        assertEquals(1.0e-3, contents.remainingMoles(), 1e-12);
        assertEquals(1000.0, contents.remainingMicromoles(), 1e-6);
        assertFalse(contents.isSaturated());
    }

    @Test
    void filterContentsConsumption() {
        RespiratorFilterContents contents = RespiratorFilterContents.fresh(1.0e-3);
        RespiratorFilterContents after = contents.withConsumed(3.0e-4); // 300 µmol
        assertEquals(3.0e-4, after.consumedMoles(), 1e-12);
        assertEquals(7.0e-4, after.remainingMoles(), 1e-12);
        assertEquals(700.0, after.remainingMicromoles(), 1e-6);
        assertFalse(after.isSaturated());

        // Fill to capacity
        RespiratorFilterContents full = after.withConsumed(7.0e-4);
        assertEquals(1.0e-3, full.consumedMoles(), 1e-12);
        assertEquals(0.0, full.remainingMoles(), 1e-12);
        assertTrue(full.isSaturated());

        // Try to consume more - should not be allowed at usage level
        // (withConsumed allows it but callers check isSaturated())
    }

    @Test
    void filterSelectivityViaGasScrubberRule() {
        // Target gases (should absorb)
        assertTrue(RULE.shouldAbsorb("CO2") != null && RULE.shouldAbsorb("CO2"), "CO2 should be absorbable");
        assertTrue(RULE.shouldAbsorb("SO2") != null && RULE.shouldAbsorb("SO2"), "SO2 should be absorbable");
        assertTrue(RULE.shouldAbsorb("H2S") != null && RULE.shouldAbsorb("H2S"), "H2S should be absorbable");
        assertTrue(RULE.shouldAbsorb("HCl") != null && RULE.shouldAbsorb("HCl"), "HCl should be absorbable");
        assertTrue(RULE.shouldAbsorb("NO2") != null && RULE.shouldAbsorb("NO2"), "NO2 should be absorbable");
        assertTrue(RULE.shouldAbsorb("NH3") != null && RULE.shouldAbsorb("NH3"), "NH3 should be absorbable");
        assertTrue(RULE.shouldAbsorb("Cl2") != null && RULE.shouldAbsorb("Cl2"), "Cl2 should be absorbable");
        assertTrue(RULE.shouldAbsorb("HF") != null && RULE.shouldAbsorb("HF"), "HF should be absorbable");
        assertTrue(RULE.shouldAbsorb("O3") != null && RULE.shouldAbsorb("O3"), "O3 should be absorbable");
        assertTrue(RULE.shouldAbsorb("PH3") != null && RULE.shouldAbsorb("PH3"), "PH3 should be absorbable");
        assertTrue(RULE.shouldAbsorb("HCN") != null && RULE.shouldAbsorb("HCN"), "HCN should be absorbable");
        assertTrue(RULE.shouldAbsorb("CO") != null && RULE.shouldAbsorb("CO"), "CO should be absorbable");

        // Non-target gases (should NOT absorb)
        assertFalse(RULE.shouldAbsorb("N2") != null && RULE.shouldAbsorb("N2"), "N2 should not be absorbable");
        assertFalse(RULE.shouldAbsorb("O2") != null && RULE.shouldAbsorb("O2"), "O2 should not be absorbable");
        assertFalse(RULE.shouldAbsorb("Ar") != null && RULE.shouldAbsorb("Ar"), "Ar should not be absorbable");
        assertFalse(RULE.shouldAbsorb("He") != null && RULE.shouldAbsorb("He"), "He should not be absorbable");
        assertFalse(RULE.shouldAbsorb("CH4") != null && RULE.shouldAbsorb("CH4"), "CH4 should not be absorbable");
        assertFalse(RULE.shouldAbsorb("H2") != null && RULE.shouldAbsorb("H2"), "H2 should not be absorbable");
    }

    @Test
    void filterWithMolecules() {
        // GasScrubberRule works with chemical formulas, not SMILES
        assertTrue(RULE.shouldAbsorb("CO2") != null && RULE.shouldAbsorb("CO2")); // CO2
        assertFalse(RULE.shouldAbsorb("N2") != null && RULE.shouldAbsorb("N2")); // N2
        assertTrue(RULE.shouldAbsorb("SO2") != null && RULE.shouldAbsorb("SO2")); // SO2
    }
}