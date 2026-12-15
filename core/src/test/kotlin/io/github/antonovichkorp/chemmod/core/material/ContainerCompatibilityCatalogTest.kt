package io.github.antonovichkorp.chemmod.core.material

import io.github.antonovichkorp.chemmod.core.Molecule
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContainerCompatibilityCatalogTest {
    private val catalog = ContainerCompatibilityCatalog.bundled()

    @Test
    fun `HF in glass destroys container in 30 seconds`() {
        val hf = Molecule.fromSMILESlike("F")
        val eval = catalog.evaluate(ContainerMaterial.GLASS, hf, 298.15)
        assertEquals(ContainerCompatibilityEffect.DESTROY, eval.effect)
        assertEquals(30, eval.timeSeconds)
        assertEquals(SubstanceHazardClass.FLUORINATED_ACID, eval.matchedHazardClass)
        assertFalse(eval.thermalFailure)
    }

    @Test
    fun `HF in PTFE and polyethylene is permanently compatible at room temperature`() {
        val hf = Molecule.fromSMILESlike("F")
        assertTrue(catalog.evaluate(ContainerMaterial.PTFE, hf, 298.15).isCompatible)
        assertTrue(catalog.evaluate(ContainerMaterial.POLYETHYLENE, hf, 298.15).isCompatible)
    }

    @Test
    fun `overheating polyethylene above thermal limit destroys container`() {
        val water = Molecule.fromSMILESlike("O")
        assertTrue(catalog.evaluate(ContainerMaterial.POLYETHYLENE, water, 330.0).isCompatible)
        val overheated = catalog.evaluate(ContainerMaterial.POLYETHYLENE, water, 390.0)
        assertEquals(ContainerCompatibilityEffect.DESTROY, overheated.effect)
        assertTrue(overheated.thermalFailure)
    }

    @Test
    fun `water in glass is compatible`() {
        val water = Molecule.fromSMILESlike("O")
        val eval = catalog.evaluate(ContainerMaterial.GLASS, water, 298.15)
        assertTrue(eval.isCompatible)
        assertEquals(ContainerCompatibilityEffect.COMPATIBLE, eval.effect)
    }

    @Test
    fun `novel fluoroacid without ID in table automatically etches glass by structure`() {
        // Fluorosulfonic acid (FSO3H) and trifluoroacetic acid (CF3COOH) are NOT listed by ID anywhere
        val fluorosulfonicAcid = Molecule.fromSMILESlike("O=S(=O)(O)F")
        val trifluoroaceticAcid = Molecule.fromSMILESlike("FC(F)(F)C(=O)O")

        val eval1 = catalog.evaluate(ContainerMaterial.GLASS, fluorosulfonicAcid, 298.15)
        val eval2 = catalog.evaluate(ContainerMaterial.GLASS, trifluoroaceticAcid, 298.15)
        assertEquals(ContainerCompatibilityEffect.DESTROY, eval1.effect)
        assertEquals(SubstanceHazardClass.FLUORINATED_ACID, eval1.matchedHazardClass)
        assertEquals(ContainerCompatibilityEffect.DESTROY, eval2.effect)
        assertEquals(SubstanceHazardClass.FLUORINATED_ACID, eval2.matchedHazardClass)
        assertTrue(catalog.evaluate(ContainerMaterial.PTFE, fluorosulfonicAcid, 298.15).isCompatible)
    }
}
