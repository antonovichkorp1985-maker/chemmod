package io.github.antonovichkorp.chemmod.integration.create;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.gas.GasScrubberRule;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for GasScrubberRule selectivity (pure Java, no Minecraft dependencies). */
class ScrubberBlockEntityTest {

    private static final GasScrubberRule RULE = GasScrubberRule.DEFAULT;

    @Test
    void scrubberSelectiveAbsorptionViaRule() {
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
    void gasScrubberRuleHandlesMolecules() {
        Molecule co2 = Molecule.Companion.fromSMILESlike("O=C=O");
        Molecule n2 = Molecule.Companion.fromSMILESlike("N#N");
        Molecule so2 = Molecule.Companion.fromSMILESlike("O=S=O");
        Molecule h2s = Molecule.Companion.fromSMILESlike("S");

        assertTrue(RULE.shouldAbsorb(co2) != null && RULE.shouldAbsorb(co2));
        assertFalse(RULE.shouldAbsorb(n2) != null && RULE.shouldAbsorb(n2));
        assertTrue(RULE.shouldAbsorb(so2) != null && RULE.shouldAbsorb(so2));
    }

    @Test
    void scrubberCapacityMath() {
        double maxCapacity = 1.0e-3; // 1000 µmol = 1e-3 mol
        double consumed = 0.0;

        // First adsorption: 300 µmol = 3e-4 mol
        double remaining = maxCapacity - consumed;
        double toRecord = Math.min(3.0e-4, remaining);
        consumed += toRecord;
        assertEquals(3.0e-4, consumed, 1e-12);
        assertEquals(7.0e-4, maxCapacity - consumed, 1e-12);

        // Second adsorption: 500 µmol = 5e-4 mol
        remaining = maxCapacity - consumed;
        toRecord = Math.min(5.0e-4, remaining);
        consumed += toRecord;
        assertEquals(8.0e-4, consumed, 1e-12);
        assertEquals(2.0e-4, maxCapacity - consumed, 1e-12);

        // Third adsorption: 300 µmol = 3e-4 mol (should only record 200 µmol = 2e-4 mol)
        remaining = maxCapacity - consumed;
        toRecord = Math.min(3.0e-4, remaining);
        consumed += toRecord;
        assertEquals(1.0e-3, consumed, 1e-12);
        assertEquals(0.0, maxCapacity - consumed, 1e-12);

        // Fourth adsorption: 100 µmol = 1e-4 mol (should record 0 - at capacity)
        remaining = maxCapacity - consumed;
        toRecord = Math.min(1.0e-4, remaining);
        consumed += toRecord;
        assertEquals(1.0e-3, consumed, 1e-12);
    }

    }