package io.github.antonovichkorp.chemmod.core.gas

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GasExposureTest {

    @Test
    fun `chronic dose accumulates over time and triggers at 8h TLV`() {
        // Cl2 at 10 ppm (above TLV of 5 ppm) for 8 hours = 10 * 480 = 4800 ppm-min
        // TLV * 480 = 5 * 480 = 2400 ppm-min -> exceedsChronic = true
        // Total moles ~1.0, so 10 ppm = 0.00001 fraction
        val moles = mapOf("Cl2" to 0.00001, "H2O" to 0.02, "N2" to 0.77999, "O2" to 0.2)
        var chronic = mutableMapOf<String, Double>()

        // Simulate 1 hour steps
        for (i in 1..8) {
            val (results, newChronic) = GasExposure.evaluate(moles, 3600.0, chronic)
            chronic = newChronic.toMutableMap()
            val acid = results.find { it.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE }
            assertTrue(acid != null)
            if (i < 5) {
                assertTrue(!acid!!.exceedsChronic, "hour $i should not exceed chronic yet")
            } else {
                assertTrue(acid!!.exceedsChronic, "hour $i should exceed chronic")
            }
        }
    }

    @Test
    fun `acute IDLH triggers immediately at 10x TLV`() {
        // Cl2 at 51 ppm (IDLH = 50 ppm) -> immediate acute (strict >)
        val moles = mapOf("Cl2" to 0.000051, "H2O" to 0.02, "N2" to 0.779949, "O2" to 0.2)
        val (results, _) = GasExposure.evaluate(moles, 1.0)
        val acid = results.find { it.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE }
        assertTrue(acid != null && acid.exceedsAcute, "51 ppm Cl2 should exceed IDLH")
        assertEquals(3, acid!!.severity, "IDLH should be severity 3")
    }

    @Test
    fun `CO binding triggers wither at acute`() {
        // CO at 300 ppm (IDLH = 250 ppm) -> exceeds IDLH
        // 300 ppm = 0.0003 fraction
        val moles = mapOf("CO" to 0.0003, "N2" to 0.7797, "O2" to 0.22)
        val (results, _) = GasExposure.evaluate(moles, 1.0)
        val co = results.find { it.mechanism == GasToxicity.Mechanism.CARBON_MONOXIDE_BINDING }
        assertTrue(co != null && co.exceedsAcute, "300 ppm CO should exceed IDLH")
        val effect = GasExposure.effectType(co!!)
        assertTrue(effect == GasExposure.EffectType.WITHER)
    }

    @Test
    fun `oxidiser triggers poison at acute`() {
        // Cl2 at 1 ppm (IDLH = 1 ppm for oxidiser) -> exceeds IDLH needs > 1
        val moles = mapOf("Cl2" to 0.000002, "N2" to 0.799998, "O2" to 0.2)
        val (results, _) = GasExposure.evaluate(moles, 1.0)
        val oxid = results.find { it.mechanism == GasToxicity.Mechanism.OXIDISER }
        assertTrue(oxid != null && oxid.exceedsAcute, "2 ppm Cl2 should exceed oxidiser IDLH")
        val effect = GasExposure.effectType(oxid!!)
        assertTrue(effect == GasExposure.EffectType.POISON)
    }

    @Test
    fun `no mechanism no exposure`() {
        val moles = mapOf("CH4" to 0.01, "N2" to 0.78, "O2" to 0.21)
        val (results, _) = GasExposure.evaluate(moles, 3600.0)
        assertEquals(0, results.size)
    }

    @Test
    fun `damage per second scales with severity`() {
        // Severity 1 (chronic warning): above TLV but not chronic-exceeding, not acute
        val chronic = GasExposure.ExposureResult(
            GasToxicity.Mechanism.ACID_WITH_MOISTURE, "HCl", 10.0, 5.0, 50.0,
            100.0, 10.0, false, false
        )
        // Severity 2 (acute): chronic exceeded OR peak > TLV but < IDLH
        val acute = GasExposure.ExposureResult(
            GasToxicity.Mechanism.ACID_WITH_MOISTURE, "HCl", 10.0, 5.0, 50.0,
            3000.0, 10.0, true, false
        )
        // Severity 3 (IDLH): peak > IDLH
        val idlh = GasExposure.ExposureResult(
            GasToxicity.Mechanism.ACID_WITH_MOISTURE, "HCl", 100.0, 5.0, 50.0,
            100.0, 100.0, true, true
        )
        assertEquals(0.05, GasExposure.damagePerSecond(chronic), 1e-9)
        assertEquals(0.2, GasExposure.damagePerSecond(acute), 1e-9)
        assertEquals(1.0, GasExposure.damagePerSecond(idlh), 1e-9)
    }

    @Test
    fun `Cl2 causes exposure via acid and oxidiser mechanisms, N2 at same concentration causes none`() {
        // Cl2 at 51 ppm with moisture -> ACID_WITH_MOISTURE (TLV 5 ppm, IDLH 50 ppm) and OXIDISER (TLV 0.1 ppm, IDLH 1 ppm)
        // Total moles ~1.0, so 51 ppm = 0.000051 fraction
        val cl2Moles = mapOf("Cl2" to 0.000051, "H2O" to 0.02, "N2" to 0.779949, "O2" to 0.2)
        val (cl2Results, _) = GasExposure.evaluate(cl2Moles, 1.0)

        val acid = cl2Results.find { it.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE }
        val oxid = cl2Results.find { it.mechanism == GasToxicity.Mechanism.OXIDISER }

        assertTrue(acid != null, "Cl2 with moisture should trigger ACID_WITH_MOISTURE")
        assertTrue(oxid != null, "Cl2 should trigger OXIDISER")
        assertTrue(acid!!.severity >= 3, "51 ppm Cl2 with moisture should exceed IDLH for acid (50 ppm)")
        assertTrue(oxid!!.severity >= 3, "51 ppm Cl2 should exceed IDLH for oxidiser (1 ppm)")

        // N2 at same 51 ppm concentration -> no mechanisms apply
        val n2Moles = mapOf("N2" to 0.000051 + 0.779949, "O2" to 0.2, "H2O" to 0.02)
        val (n2Results, _) = GasExposure.evaluate(n2Moles, 1.0)
        assertEquals(0, n2Results.size, "N2 at same concentration should have no exposure mechanisms")
    }
}