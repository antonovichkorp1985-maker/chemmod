package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.gas.GasToxicity.Mechanism
import io.github.antonovichkorp.chemmod.core.gas.GasToxicity.ToxicityAssessment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR-0004 §4 and decision 7: how a gas looks and why it is hazardous, both derived from the
 * substance rather than written per substance.
 */
class GasAppearanceAndToxicityTest {
    private fun mechanisms(findings: List<ToxicityAssessment>): Set<Mechanism> =
        findings.filterIsInstance<ToxicityAssessment.ByMechanism>().map { it.mechanism }.toSet()

    private val cl2 = Molecule.fromSMILESlike("ClCl")
    private val n2 = Molecule.fromSMILESlike("N#N")
    private val o2 = Molecule.fromSMILESlike("O=O")
    private val h2 = Molecule.fromSMILESlike("[H][H]")
    private val hcl = Molecule.fromSMILESlike("Cl")
    private val h2o = Molecule.fromSMILESlike("O")
    private val co = Molecule.fromSMILESlike("C#O")
    private val co2 = Molecule.fromSMILESlike("O=C=O")
    private val ch4 = Molecule.fromSMILESlike("C")

    // ---------------------------------------------------------------- appearance

    @Test
    fun `a pure coloured gas keeps exactly its recorded tint`() {
        assertEquals(0xFF_5E_8C_2A.toInt(), GasAppearance.tintArgb(cl2))
    }

    @Test
    fun `diluting a coloured gas makes it faint without changing its hue`() {
        val tint = GasAppearance.tintArgb(mapOf(cl2 to 1.0, n2 to 3.0))!!
        assertEquals(0x3F, (tint ushr 24) and 0xFF, "a quarter-strength cloud was not a quarter opaque")
        assertEquals(0x5E_8C_2A, tint and 0xFF_FF_FF, "dilution changed the hue instead of the opacity")
    }

    @Test
    fun `a colourless gas reports no tint rather than a placeholder hue`() {
        assertNull(GasAppearance.tintArgb(mapOf(n2 to 1.0, o2 to 1.0)))
        assertNull(GasAppearance.tintArgb(mapOf(h2 to 1.0)))
        assertNull(GasAppearance.tintArgb(emptyMap()))
    }

    // ------------------------------------------------------------------ toxicity (uses String-based formula identity)

    @Test
    fun `an acid gas is only acidic where there is moisture`() {
        assertTrue(
            Mechanism.ACID_WITH_MOISTURE in mechanisms(
                GasToxicity.assess(mapOf("HCl" to 0.01, "H2O" to 0.02, "N2" to 0.9, "O2" to 0.07)),
            ),
            "hydrogen chloride in damp air was not reported as making acid",
        )
        assertTrue(
            Mechanism.ACID_WITH_MOISTURE !in mechanisms(
                GasToxicity.assess(mapOf("HCl" to 0.01, "N2" to 0.92, "O2" to 0.07)),
            ),
            "dry hydrogen chloride was reported as making acid with no water present",
        )
    }

    @Test
    fun `carbon monoxide is reported by its binding, not by a dose number`() {
        val findings = GasToxicity.assess(mapOf("CO" to 0.001, "N2" to 0.78, "O2" to 0.209))
        assertEquals(setOf(Mechanism.CARBON_MONOXIDE_BINDING), mechanisms(findings))
        assertTrue(
            findings.filterIsInstance<ToxicityAssessment.ByMechanism>().all { it.detail.isNotBlank() },
            "a mechanism was reported without saying why it is hazardous",
        )
    }

    @Test
    fun `a gas that is not respirable harms by displacing oxygen`() {
        assertTrue(
            Mechanism.OXYGEN_DISPLACEMENT in mechanisms(
                GasToxicity.assess(mapOf("CO2" to 0.5, "N2" to 0.4, "O2" to 0.1)),
            ),
            "an oxygen-starved mixture was not reported as asphyxiating",
        )
        assertEquals(
            listOf(ToxicityAssessment.NoModel),
            GasToxicity.assess(mapOf("N2" to 0.79, "O2" to 0.21)),
            "clean air was called hazardous",
        )
    }

    @Test
    fun `chlorine is reported as an oxidiser and, when wet, as an acid`() {
        val wet = mechanisms(GasToxicity.assess(mapOf("Cl2" to 0.05, "H2O" to 0.05, "N2" to 0.85, "O2" to 0.05)))
        assertTrue(Mechanism.OXIDISER in wet, "chlorine was not reported as an oxidiser")
        assertTrue(Mechanism.ACID_WITH_MOISTURE in wet, "wet chlorine was not reported as making acid")
    }

    @Test
    fun `a gas with no mechanism reports no model instead of an invented dose`() {
        val findings = GasToxicity.assess(mapOf("CH4" to 0.01, "N2" to 0.78, "O2" to 0.21))
        assertEquals(
            listOf(ToxicityAssessment.NoModel),
            findings,
            "a trace of methane in air was given a toxicity mechanism it does not have",
        )
        assertEquals(listOf(ToxicityAssessment.NoModel), GasToxicity.assess(emptyMap()))
    }

    @Test
    fun `exposure limits are attached per mechanism, not per substance`() {
        // Cl2 at 100 ppm (0.01% = 100 ppm) wet -> ACID and OXIDISER
        val findings = GasToxicity.assess(mapOf("Cl2" to 0.001, "H2O" to 0.02, "N2" to 0.779, "O2" to 0.2))
        val acid = findings.filterIsInstance<ToxicityAssessment.ByMechanism>()
            .find { it.mechanism == Mechanism.ACID_WITH_MOISTURE }
        val oxid = findings.filterIsInstance<ToxicityAssessment.ByMechanism>()
            .find { it.mechanism == Mechanism.OXIDISER }
        assertTrue(acid != null && acid.tlvPpm == 5.0, "ACID TLV should be 5 ppm")
        assertTrue(acid != null && acid.idlhPpm == 50.0, "ACID IDLH should be 50 ppm")
        assertTrue(oxid != null && oxid.tlvPpm == 0.1, "OXIDISER TLV should be 0.1 ppm")
        assertTrue(oxid != null && oxid.idlhPpm == 1.0, "OXIDISER IDLH should be 1 ppm")

        // CO at 100 ppm -> CO_BINDING
        val coFindings = GasToxicity.assess(mapOf("CO" to 0.0001, "N2" to 0.78, "O2" to 0.2199))
        val co = coFindings.filterIsInstance<ToxicityAssessment.ByMechanism>()
            .find { it.mechanism == Mechanism.CARBON_MONOXIDE_BINDING }
        assertTrue(co != null && co.tlvPpm == 25.0, "CO TLV should be 25 ppm")
        assertTrue(co != null && co.idlhPpm == 250.0, "CO IDLH should be 250 ppm")
    }
}