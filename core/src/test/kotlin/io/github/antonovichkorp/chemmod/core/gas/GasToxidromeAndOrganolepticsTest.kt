package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GasToxidromeAndOrganolepticsTest {

    private val n2 = Molecule.fromSMILESlike("N#N")
    private val o2 = Molecule.fromSMILESlike("O=O")
    private val hcn = Molecule.fromSMILESlike("C#N")
    private val nh3 = Molecule.fromSMILESlike("N")
    private val pcl3 = Molecule.fromSMILESlike("ClP(Cl)Cl")
    private val phosgene = Molecule.fromSMILESlike("O=C(Cl)Cl")
    private val organophosphate = Molecule.fromSMILESlike("COP(=O)(OC)F")
    private val h2s = Molecule.fromSMILESlike("S")
    private val methanethiol = Molecule.fromSMILESlike("CS")
    private val cl2 = Molecule.fromSMILESlike("ClCl")
    private val toluene = Molecule.fromSMILESlike("CC1=CC=CC=C1")
    private val pentene = Molecule.fromSMILESlike("C=CCCC")
    // 5,10-diethyl-5,10-dihydrophenazine (C16H18N2, 3 rings, high MW tertiary aromatic amine in Kekule notation)
    private val heavyPolycyclicAmine = Molecule.fromSMILESlike("CCN1C2=CC=CC=C2N(CC)C3=CC=CC=C13")

    @Test
    fun `graph toxidromes derive tissue hypoxia, mucosal irritants, pulmonotoxins and AChE inhibitors from structure`() {
        val hcnFindings = GasToxicity.assessMolecules(mapOf(hcn to 0.0001, n2 to 0.7899, o2 to 0.21))
            .filterIsInstance<GasToxicity.ToxicityAssessment.ByMechanism>()
        assertTrue(hcnFindings.any { it.mechanism == GasToxicity.Mechanism.TISSUE_HYPOXIA })

        val nh3Findings = GasToxicity.assessMolecules(mapOf(nh3 to 0.0002, n2 to 0.7898, o2 to 0.21))
            .filterIsInstance<GasToxicity.ToxicityAssessment.ByMechanism>()
        assertTrue(nh3Findings.any { it.mechanism == GasToxicity.Mechanism.WATER_SOLUBLE_IRRITANT })

        val pcl3Findings = GasToxicity.assessMolecules(mapOf(pcl3 to 0.0002, n2 to 0.7898, o2 to 0.21), ambientWaterFraction = 0.02)
            .filterIsInstance<GasToxicity.ToxicityAssessment.ByMechanism>()
        assertTrue(pcl3Findings.any { it.mechanism == GasToxicity.Mechanism.WATER_SOLUBLE_IRRITANT })
        assertTrue(pcl3Findings.any { it.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE })

        val phosgeneFindings = GasToxicity.assessMolecules(mapOf(phosgene to 0.00001, n2 to 0.78999, o2 to 0.21))
            .filterIsInstance<GasToxicity.ToxicityAssessment.ByMechanism>()
        assertTrue(phosgeneFindings.any { it.mechanism == GasToxicity.Mechanism.DELAYED_PULMONARY_EDEMA })

        val opFindings = GasToxicity.assessMolecules(mapOf(organophosphate to 0.000001, n2 to 0.789999, o2 to 0.21))
            .filterIsInstance<GasToxicity.ToxicityAssessment.ByMechanism>()
        assertTrue(opFindings.any { it.mechanism == GasToxicity.Mechanism.CHOLINESTERASE_INHIBITOR })
    }

    @Test
    fun `latent pulmonary edema onset accelerates sharply under physical exertion`() {
        // Both victims inhale the exact same triggering dose of phosgene (20 ppm for 60s = 20 ppm*min)
        var resting = GasExposure.PulmonaryEdemaState().advance(60.0, 20.0, GasExposure.ExertionLevel.RESTING)
        var sprinting = GasExposure.PulmonaryEdemaState().advance(60.0, 20.0, GasExposure.ExertionLevel.RESTING)

        assertTrue(resting.isTriggered && sprinting.isTriggered)
        assertFalse(resting.hemoptysisActive, "edema must remain latent immediately after brief exposure")

        // Victim leaves contaminated room (0 ppm) and spends 60s either resting or sprinting
        resting = resting.advance(60.0, 0.0, GasExposure.ExertionLevel.RESTING)
        sprinting = sprinting.advance(60.0, 0.0, GasExposure.ExertionLevel.SPRINTING_OR_HEAVY_LOAD)

        assertFalse(resting.hemoptysisActive, "resting victim should still be in latent window after 120s total")
        assertTrue(sprinting.hemoptysisActive, "sprinting victim should rupture capillaries much earlier")
        assertTrue(
            sprinting.hemoptysisDamagePerSecond(GasExposure.ExertionLevel.SPRINTING_OR_HEAVY_LOAD) >
                sprinting.hemoptysisDamagePerSecond(GasExposure.ExertionLevel.RESTING),
            "exertion during hemoptysis must worsen damage",
        )
    }

    @Test
    fun `organoleptics derive smell from functional groups, vapor pressure and olfactory fatigue`() {
        assertNull(GasOrganoleptics.assess(n2, 293.15, 500_000.0))
        assertNull(GasOrganoleptics.assess(o2, 293.15, 210_000.0))

        val almond = GasOrganoleptics.assess(hcn, 293.15, 10.0)
        assertNotNull(almond)
        assertEquals(GasOrganoleptics.OdorDescriptor.BITTER_ALMOND, almond.descriptor)

        val bleach = GasOrganoleptics.assess(cl2, 293.15, 5.0)
        assertNotNull(bleach)
        assertEquals(GasOrganoleptics.OdorDescriptor.PUNGENT_HALOGEN, bleach.descriptor)
        assertTrue(bleach.causesCough && bleach.causesTearing)

        // Sulfurous smell at low ppm -> olfactory paralysis at dangerous ppm
        val lowH2S = GasOrganoleptics.assess(h2s, 293.15, 10.0)
        assertNotNull(lowH2S)
        assertEquals(GasOrganoleptics.OdorDescriptor.SULFUROUS_ROTTEN, lowH2S.descriptor)
        assertFalse(lowH2S.olfactoryFatigue)

        val highH2S = GasOrganoleptics.assess(h2s, 293.15, 150.0)
        assertNotNull(highH2S)
        assertEquals(GasOrganoleptics.OdorDescriptor.OLFACTORY_FATIGUE, highH2S.descriptor)
        assertTrue(highH2S.olfactoryFatigue)

        val highThiol = GasOrganoleptics.assess(methanethiol, 293.15, 120.0)
        assertNotNull(highThiol)
        assertTrue(highThiol.olfactoryFatigue)

        // Petrol mixture (aromatic + alkene) -> PETROL_SOLVENT
        val petrol = GasOrganoleptics.assessMixture(mapOf(toluene to 0.3, pentene to 0.2, n2 to 0.5), 293.15)
        assertNotNull(petrol)
        assertEquals(GasOrganoleptics.OdorDescriptor.PETROL_SOLVENT, petrol.descriptor)

        // Heavy polycyclic amine is odorless at room temperature, pungent when heated in a crucible
        val coldPolycycle = GasOrganoleptics.assess(heavyPolycyclicAmine, 293.15, 50.0)
        assertNotNull(coldPolycycle)
        assertEquals(GasOrganoleptics.OdorDescriptor.ODORLESS_LOW_VOLATILITY, coldPolycycle.descriptor)

        val hotPolycycle = GasOrganoleptics.assess(heavyPolycyclicAmine, 700.0, 50.0)
        assertNotNull(hotPolycycle)
        assertEquals(GasOrganoleptics.OdorDescriptor.AMMONIACAL_FISHY, hotPolycycle.descriptor)
    }
}
