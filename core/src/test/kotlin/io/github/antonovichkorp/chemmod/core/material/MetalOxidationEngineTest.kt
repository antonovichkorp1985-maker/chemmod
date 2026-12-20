package io.github.antonovichkorp.chemmod.core.material

import io.github.antonovichkorp.chemmod.core.gas.GasCell
import io.github.antonovichkorp.chemmod.core.gas.GasField
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount
import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetalOxidationEngineTest {

    private val catalog = MetalOxidationCatalog.bundled()
    private val aggressiveGases = setOf("Cl2", "HCl", "SO2", "NO2", "CO2", "HF", "NH3", "O3", "H2S")
    private val engine = MetalOxidationEngine(catalog, aggressiveGases)

    @Test
    fun `iron rusts in humid oxygen environment`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Humid air: ~1% H2O, 21% O2 at 298K
        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.01)      // 1% H2O
        field.addMoles(cell, o2, 0.21)       // 21% O2
        field.addMoles(cell, n2, 0.78)       // 78% N2

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 298.15)

        assertNotNull(result, "Iron should rust in humid oxygen")
        assertEquals("chemmod:iron_rust_humid_oxygen", result.rule.id)
        assertTrue(result.effectiveRatePerSecond > 0.0)
    }

    @Test
    fun `iron rusts faster with aggressive gases (Cl2)`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Humid air with chlorine: moisture + O2 + Cl2
        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val cl2 = Molecule.fromSMILESlike("Cl-Cl")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.005)     // 0.5% H2O
        field.addMoles(cell, o2, 0.20)       // 20% O2
        field.addMoles(cell, cl2, 0.001)     // 0.1% Cl2 (1000 ppm)
        field.addMoles(cell, n2, 0.794)      // balance N2

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 298.15)

        assertNotNull(result, "Iron should rust aggressively with Cl2")
        assertEquals("chemmod:iron_rust_aggressive", result.rule.id)
        assertTrue(result.effectiveRatePerSecond > 0.0)

        // Compare with non-aggressive environment - should be faster due to aggressive gas multiplier
        val fieldNoAggressive = GasField()
        val cell2 = GasCell(0, 0, 0)
        fieldNoAggressive.addMoles(cell2, h2o, 0.005)
        fieldNoAggressive.addMoles(cell2, o2, 0.20)
        fieldNoAggressive.addMoles(cell2, n2, 0.795)

        val resultNoAggressive = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell2, fieldNoAggressive, 298.15)
        assertNotNull(resultNoAggressive)
        assertEquals("chemmod:iron_rust_humid_oxygen", resultNoAggressive!!.rule.id)
        assertTrue(result.effectiveRatePerSecond > resultNoAggressive.effectiveRatePerSecond,
            "Aggressive gas should accelerate oxidation")
    }

    @Test
    fun `aluminum passivates in normal humid oxygen`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Humid air
        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.01)      // 1% H2O
        field.addMoles(cell, o2, 0.21)       // 21% O2
        field.addMoles(cell, n2, 0.78)       // 78% N2

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:aluminum"), cell, field, 298.15)

        assertNotNull(result, "Aluminum should passivate in humid oxygen")
        assertEquals("chemmod:aluminum_passivation", result.rule.id)
        assertTrue(result.rule.passivates, "Aluminum should passivate (form protective oxide layer)")
    }

    @Test
    fun `aluminum does not passivate with aggressive gases (Cl2)`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Humid air with chlorine - breaks passivation
        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val cl2 = Molecule.fromSMILESlike("Cl-Cl")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.005)     // 0.5% H2O
        field.addMoles(cell, o2, 0.20)       // 20% O2
        field.addMoles(cell, cl2, 0.001)     // 0.1% Cl2
        field.addMoles(cell, n2, 0.794)      // balance N2

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:aluminum"), cell, field, 298.15)

        assertNotNull(result, "Aluminum should corrode with Cl2 present")
        assertEquals("chemmod:aluminum_no_passivation_aggressive", result.rule.id)
        assertTrue(!result.rule.passivates, "Aluminum should NOT passivate when aggressive gases present")
    }

    @Test
    fun `copper patinates in humid oxygen with CO2 and SO2`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Humid air with CO2 and SO2
        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val co2 = Molecule.fromSMILESlike("O=C=O")
        val so2 = Molecule.fromSMILESlike("O=S=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.02)      // 2% H2O
        field.addMoles(cell, o2, 0.20)       // 20% O2
        field.addMoles(cell, co2, 0.0004)    // 400 ppm CO2
        field.addMoles(cell, so2, 0.00001)   // 10 ppm SO2
        field.addMoles(cell, n2, 0.77959)    // balance N2

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:copper"), cell, field, 293.15)

        assertNotNull(result, "Copper should patinate in humid oxygen with CO2/SO2")
        assertEquals("chemmod:copper_patination", result.rule.id)
        assertTrue(result.rule.passivates, "Copper patina should be protective")
    }

    @Test
    fun `oxidation requires minimum humidity`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Dry air: no H2O
        val o2 = Molecule.fromSMILESlike("O=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, o2, 0.21)
        field.addMoles(cell, n2, 0.79)

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 298.15)

        assertNull(result, "Iron should not rust in completely dry air")
    }

    @Test
    fun `oxidation requires minimum oxygen`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        // Nitrogen with humidity but no oxygen
        val h2o = Molecule.fromSMILESlike("O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.01)
        field.addMoles(cell, n2, 0.99)

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 298.15)

        assertNull(result, "Iron should not rust without oxygen")
    }

    @Test
    fun `temperature affects oxidation rate via Arrhenius`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.01)
        field.addMoles(cell, o2, 0.21)
        field.addMoles(cell, n2, 0.78)

        val resultCold = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 273.15) // 0°C
        val resultHot = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 373.15)  // 100°C

        assertNotNull(resultCold)
        assertNotNull(resultHot)
        assertTrue(resultHot.effectiveRatePerSecond > resultCold.effectiveRatePerSecond,
            "Higher temperature should increase oxidation rate")
    }

    @Test
    fun `applyOxidation reduces batch mass and creates products`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val cl2 = Molecule.fromSMILESlike("Cl-Cl")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.005)
        field.addMoles(cell, o2, 0.20)
        field.addMoles(cell, cl2, 0.001)
        field.addMoles(cell, n2, 0.794)

        val result = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 298.15)
        assertNotNull(result)

        // Create a 1 kg iron batch
        val batch = MaterialBatch(
            materialId = MaterialId.of("chemmod:iron"),
            massMicrograms = 1_000_000_000, // 1 kg = 1e9 µg
            primaryMassMicrograms = 1_000_000_000,
            impurityMassMicrograms = emptyMap(),
        )

        // Apply oxidation for 1 hour (3600 seconds)
        val (products, remaining) = engine.applyOxidation(batch, result!!, 3600.0)

        assertTrue(products.isNotEmpty(), "Should produce oxidation products")
        assertNotNull(remaining, "Should have remaining material")

        val totalProductMass = products.sumOf { it.massMicrograms }
        val remainingMass = remaining!!.massMicrograms
        // Allow 1 µg rounding difference due to floating point math
        val totalAfter = totalProductMass + remainingMass
        assertTrue(abs(batch.massMicrograms - totalAfter) <= 1,
            "Mass should be conserved (was $totalAfter, expected ${batch.massMicrograms})")

        // Check products include iron oxide
        val hasIronOxide = products.any { it.materialId.value == "chemmod:iron_oxide" }
        assertTrue(hasIronOxide, "Should produce iron oxide")
    }

    @Test
    fun `steel oxidizes similar to iron but slower`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.01)
        field.addMoles(cell, o2, 0.21)
        field.addMoles(cell, n2, 0.78)

        val ironResult = engine.evaluateAtCell(MaterialId.of("chemmod:iron"), cell, field, 298.15)
        val steelResult = engine.evaluateAtCell(MaterialId.of("chemmod:steel"), cell, field, 298.15)

        assertNotNull(ironResult)
        assertNotNull(steelResult)

        // Steel should oxidize slower (rateMultiplier 0.8 vs 1.0)
        assertTrue(steelResult.effectiveRatePerSecond < ironResult.effectiveRatePerSecond,
            "Steel should oxidize slower than pure iron")
    }

    @Test
    fun `copper high temp oxide forms above 200°C`() {
        val field = GasField()
        val cell = GasCell(0, 0, 0)

        val h2o = Molecule.fromSMILESlike("O")
        val o2 = Molecule.fromSMILESlike("O=O")
        val n2 = Molecule.fromSMILESlike("N#N")

        field.addMoles(cell, h2o, 0.001)   // Low humidity
        field.addMoles(cell, o2, 0.21)
        field.addMoles(cell, n2, 0.789)

        // Below 200°C - should patinate (needs humidity + CO2/SO2/Cl2)
        val resultLow = engine.evaluateAtCell(MaterialId.of("chemmod:copper"), cell, field, 373.15) // 100°C
        // Above 200°C - should form copper oxide
        val resultHigh = engine.evaluateAtCell(MaterialId.of("chemmod:copper"), cell, field, 673.15)  // 400°C

        // At 100°C with low humidity and no aggressive gases, no patination rule matches
        // At 400°C, high temp oxide rule should match
        assertNotNull(resultHigh, "Copper should form oxide at high temperature")
        assertEquals("chemmod:copper_high_temp_oxide", resultHigh!!.rule.id)
    }
}