package io.github.antonovichkorp.chemmod.core.bridge

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.reaction.ReactionEngine
import io.github.antonovichkorp.chemmod.core.reaction.ReactionEnvironment
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRuleId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Acceptance tests for Phase 5.4 (Mekanism E1 purity gate & mixture rejection),
 * 5.5 (GregTech E3 1:1 molar identity for NH3 both directions), and
 * 5.6 (KubeJS E2 registerSubstance, registerReaction, modifyProperty + reload clear).
 */
class ModBridgesAndKubeJsTest {

    private val nh3 = Molecule.fromSMILESlike("N")
    private val h2o = Molecule.fromSMILESlike("O")
    private val ethanol = Molecule.fromSMILESlike("CCO")
    private val ethene = Molecule.fromSMILESlike("C=C")
    private val hbr = Molecule.fromSMILESlike("Br")

    @AfterTest
    fun cleanupScriptedRegistry() {
        ScriptedChemistryRegistry.clear()
    }

    // --- 5.4 Mekanism (E1) ---

    @Test
    fun `mekanism bridge accepts 99_9 percent purity and rejects 95 percent and mixtures`() {
        val accepted = MekanismBridgeModel.toMekanism(nh3, moles = 2.5, purity = 0.999)
        assertIs<MekanismConversionResult.Accepted>(accepted)
        assertEquals(2.5, accepted.moles, 1e-12)
        assertEquals(2500.0, accepted.millibuckets, 1e-9)

        // Round-trip back from Mekanism preserves moles and canonical identity
        val back = MekanismBridgeModel.fromMekanism(nh3, accepted.millibuckets)
        assertIs<MekanismConversionResult.Accepted>(back)
        assertEquals(2.5, back.moles, 1e-12)
        assertEquals(nh3.canonicalKey(), back.canonicalKey)

        // 95% purity is rejected with purity_too_low toast key
        val rejectedPurity = MekanismBridgeModel.toMekanism(nh3, moles = 2.5, purity = 0.95)
        assertIs<MekanismConversionResult.Rejected>(rejectedPurity)
        assertEquals(BridgeRejectionReason.PURITY_TOO_LOW, rejectedPurity.reason)
        assertEquals("message.chemmod.bridge.mekanism.purity_too_low", rejectedPurity.toastKey)

        // Multi-component mixture is rejected with mixture_rejected toast key
        val rejectedMix = MekanismBridgeModel.mixtureToMekanism(mapOf(h2o to 1.0, ethanol to 1.0))
        assertIs<MekanismConversionResult.Rejected>(rejectedMix)
        assertEquals(BridgeRejectionReason.MIXTURE_NOT_SUPPORTED, rejectedMix.reason)
        assertEquals("message.chemmod.bridge.mekanism.mixture_rejected", rejectedMix.toastKey)
    }

    // --- 5.5 GregTech (E3) ---

    @Test
    fun `gregtech bridge preserves exact 1 to 1 molar identity for NH3 in both directions`() {
        // 1 mol NH3 from GT -> ChemMod
        val intoChemMod = GregTechBridgeModel.fromGregTechMoles(nh3, 1.0)
        assertEquals(1.0, intoChemMod.moles, 1e-12)
        assertEquals(1000.0, intoChemMod.gtMillibuckets, 1e-12)
        assertEquals(nh3.canonicalKey(), intoChemMod.canonicalKey)

        // 1 mol NH3 from ChemMod -> GT
        val backToGt = GregTechBridgeModel.toGregTech(intoChemMod.molecule, intoChemMod.moles)
        assertEquals(1.0, backToGt.moles, 1e-12)
        assertEquals(1000.0, backToGt.gtMillibuckets, 1e-12)
        assertEquals(nh3.canonicalKey(), backToGt.canonicalKey)

        // Millibucket path: 1000 mB GT NH3 -> 1.0 mol ChemMod NH3
        val fromMb = GregTechBridgeModel.fromGregTechMillibuckets(nh3, 1000.0)
        assertEquals(1.0, fromMb.moles, 1e-12)
    }

    // --- 5.6 KubeJS (E2) ---

    @Test
    fun `kubejs hooks register substance, register balanced reaction, modify property, and clear cleanly`() {
        val bromoethane = ScriptedChemistryRegistry.registerSubstance(
            id = "kubejs:bromoethane",
            smiles = "CCBr",
            nameEn = "Bromoethane",
            nameRu = "Бромэтан",
        )
        assertEquals("C2H5Br", bromoethane.formula)
        assertNotNull(ScriptedChemistryRegistry.substance("kubejs:bromoethane"))

        // Invalid valence (CH5) must be rejected
        assertFailsWith<IllegalArgumentException> {
            ScriptedChemistryRegistry.registerSubstance("kubejs:bad_methane", "C(H)(H)(H)(H)H")
        }

        // Register custom reaction: C=C + HBr -> CCBr
        ScriptedChemistryRegistry.registerBondAdditionReaction(
            id = "kubejs:alkene_hydrobromination",
            firstElement = "C",
            secondElement = "C",
            fromOrder = 2,
            toOrder = 1,
            attachElement = "Br",
            coReactantSmiles = "Br",
            minTemperatureKelvin = 293.15,
        )

        val engine = ReactionEngine(ScriptedChemistryRegistry.activeRuleSet())
        val env = ReactionEnvironment(
            temperatureKelvin = 300.0,
            pressureKilopascals = 101.325,
            availableCanonicalKeys = setOf(ethene.canonicalKey(), hbr.canonicalKey()),
        )
        val outcomes = engine.apply(ethene, ReactionRuleId.of("kubejs:alkene_hydrobromination"), env)
        assertEquals(1, outcomes.size)
        assertTrue(outcomes.single().isConserved())
        assertEquals(bromoethane.canonicalKey, outcomes.single().products.single().molecule.canonicalKey())

        // Modify property by registered substance ID and verify lookup by Molecule
        ScriptedChemistryRegistry.modifyProperty("kubejs:bromoethane", "boilingPointC", 38.4)
        assertEquals(38.4, ScriptedChemistryRegistry.propertyOverride(bromoethane.molecule, "boilingPointC"))

        // Reload clear leaves zero stale state
        ScriptedChemistryRegistry.clear()
        assertNull(ScriptedChemistryRegistry.substance("kubejs:bromoethane"))
        assertNull(ScriptedChemistryRegistry.propertyOverride(bromoethane.molecule, "boilingPointC"))
        assertTrue(ScriptedChemistryRegistry.customReactions().isEmpty())
    }
}
