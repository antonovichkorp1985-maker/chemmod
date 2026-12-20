package io.github.antonovichkorp.chemmod.core.phase7

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.designer.MoleculeDesignStatus
import io.github.antonovichkorp.chemmod.core.designer.MoleculeDesigner
import io.github.antonovichkorp.chemmod.core.discovery.DiscoveryRegistry
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.naming.SystematicNameGenerator
import io.github.antonovichkorp.chemmod.core.telemetry.LocalTelemetryTransport
import io.github.antonovichkorp.chemmod.core.telemetry.TelemetryChannel
import io.github.antonovichkorp.chemmod.core.telemetry.TelemetryReading
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Phase7TelemetryDesignerNamingTest {

    @Test
    fun `7_2 TelemetryChannel delivers publications and preserves API across transport swaps`() {
        val channel = TelemetryChannel(LocalTelemetryTransport("chemmod:local_wire"))
        val received = mutableListOf<TelemetryReading>()
        channel.subscribe("reactor/temp") { reading -> received += reading }

        channel.publish("reactor/temp", "temperature", 450.0, "K")
        assertEquals(1, received.size)
        assertEquals(450.0, received[0].value, 1.0e-9)

        // Swap transport shell (e.g. to Create: Radiologistics adapter) — API & subscribers unchanged
        channel.switchTransport(LocalTelemetryTransport("radiologistics:vhf_radio"))
        assertEquals("radiologistics:vhf_radio", channel.transportId())

        channel.publish("reactor/temp", "temperature", 475.5, "K")
        assertEquals(2, received.size)
        assertEquals(475.5, received[1].value, 1.0e-9)
    }

    @Test
    fun `7_4 MoleculeDesigner rejects CH5 with rule reason and predicts properties for valid theoretical molecule`() {
        // Invalid CH5 (carbon valence 5 > 4)
        val invalidDesigner = MoleculeDesigner(setOf("C", "H"))
        val c = invalidDesigner.addAtom("C", 0.0, 0.0)
        repeat(5) { idx ->
            val h = invalidDesigner.addAtom("H", idx.toDouble(), 1.0)
            invalidDesigner.addBond(c, h, BondOrder.SINGLE)
        }
        val badEval = invalidDesigner.evaluate()
        assertFalse(badEval.isValid)
        assertEquals(MoleculeDesignStatus.INVALID, badEval.status)
        assertTrue(badEval.validationErrors.isNotEmpty(), "Expected validation rule message for CH5")

        // Valid unknown molecule (1-chloropropane: CCCCl)
        val validDesigner = MoleculeDesigner(setOf("C", "H", "Cl"))
        val c1 = validDesigner.addAtom("C", 0.0, 0.0, explicitHydrogens = 3)
        val c2 = validDesigner.addAtom("C", 1.0, 0.0, explicitHydrogens = 2)
        val c3 = validDesigner.addAtom("C", 2.0, 0.0, explicitHydrogens = 2)
        val cl = validDesigner.addAtom("Cl", 3.0, 0.0)
        validDesigner.addBond(c1, c2, BondOrder.SINGLE)
        validDesigner.addBond(c2, c3, BondOrder.SINGLE)
        validDesigner.addBond(c3, cl, BondOrder.SINGLE)

        val goodEval = validDesigner.evaluate(DiscoveryRegistry())
        assertTrue(goodEval.isValid)
        assertEquals(MoleculeDesignStatus.THEORETICAL, goodEval.status)
        assertEquals("C3H7Cl", goodEval.formula)
        assertNotNull(goodEval.molarMassGramsPerMole)
        assertTrue(goodEval.molarMassGramsPerMole!! > 70.0)
        assertEquals("1-chloropropane", goodEval.systematicName)
    }

    @Test
    fun `7_5 DiscoveryRegistry never overwrites first discoverer`() {
        val registry = DiscoveryRegistry()
        val ethanol = Molecule.fromSMILESlike("CCO")
        val firstTime = Instant.parse("2026-12-01T10:00:00Z")
        val secondTime = Instant.parse("2026-12-15T12:00:00Z")

        val first = registry.recordSynthesis(ethanol, "ChemistryCat", firstTime)
        val second = registry.recordSynthesis(ethanol, "OtherPlayer", secondTime)

        assertEquals("ChemistryCat", first.discoverer)
        assertEquals("ChemistryCat", second.discoverer)
        assertEquals(firstTime, second.discoveredAt)
    }

    @Test
    fun `7_5 SystematicNameGenerator produces accurate IUPAC-lite names for 12 reference molecules`() {
        val references = listOf(
            "C" to "methane",
            "CC" to "ethane",
            "CCC" to "propane",
            "CCCC" to "butane",
            "CC(C)C" to "2-methylpropane",
            "C=C" to "ethene",
            "C#C" to "ethyne",
            "CO" to "methanol",
            "CCO" to "ethanol",
            "CCCl" to "chloroethane",
            "COC" to "methoxymethane",
            "CCOCC" to "ethoxyethane",
        )
        for ((smiles, expectedName) in references) {
            val mol = Molecule.fromSMILESlike(smiles)
            assertEquals(expectedName, SystematicNameGenerator.generate(mol), "Failed IUPAC name for $smiles")
        }
    }
}
