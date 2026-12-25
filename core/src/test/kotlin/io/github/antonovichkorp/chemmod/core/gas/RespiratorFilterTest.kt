package io.github.antonovichkorp.chemmod.core.gas

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertNotNull

import io.github.antonovichkorp.chemmod.core.gas.GasTransport.RespiratorFilter

/**
 * Tests for the RespiratorFilter finite-sorbent-capacity model.
 * CM-2: inhalation exposure with consumable sorbent.
 */
class RespiratorFilterTest {
    private val filter100 = RespiratorFilter(capacityMicromoles = 100.0)

    @Test
    fun filterStartsWithFullCapacity() {
        assertEquals(100.0, filter100.remainingCapacity())
    }

    @Test
    fun adsorbWithinCapacitySucceeds() {
        val f2 = filter100.adsorb("CO", 30.0)
        assertNotNull(f2)
        assertEquals(70.0, f2!!.remainingCapacity())
    }

    @Test
    fun adsorbExceedingCapacityFails() {
        val result = filter100.adsorb("CO", 200.0)
        assertNull(result, "adsorbing more than capacity must return null")
    }

    @Test
    fun chainedAdsorptionsAccumulate() {
        val f1 = filter100.adsorb("CO", 40.0)!!
        val f2 = f1!!.adsorb("CO", 30.0)
        assertNotNull(f2)
        assertEquals(30.0, f2!!.remainingCapacity())
        // 40 + 30 = 70 consumed, remaining 30; one more mole exceeds capacity
        val f3c = f2!!.adsorb("CO", 31.0)
        assertNull(f3c, "adding more than remaining capacity must fail")
        // exactly fill: 70 + 30 = 100
        val f3b = f2!!.adsorb("CO", 30.0)
        assertNotNull(f3b)
        assertEquals(0.0, f3b!!.remainingCapacity())
    }

    @Test
    fun zeroCapacityFilterRejectsAll() {
        val zero = RespiratorFilter(capacityMicromoles = 0.0)
        assertNull(zero.adsorb("CO", 1.0))
        assertEquals(0.0, zero.remainingCapacity())
    }

    @Test
    fun selectiveAdsorptionCompatibleGasesConsumeCapacity() {
        val f = filter100.adsorb("CO", 50.0)!!
        assertNotNull(f)
        assertEquals(50.0, f.remainingCapacity())

        // Inert gas (N2) must NOT consume sorbent capacity
        val f2 = f.adsorb("N2", 999.0)!!
        assertNotNull(f2)
        // capacity must remain unchanged - N2 is inert
        assertEquals(50.0, f2!!.remainingCapacity())

        // Selective: Cl2 should consume capacity
        val f3 = f2.adsorb("Cl2", 20.0)!!
        assertNotNull(f3)
        assertEquals(30.0, f3!!.remainingCapacity())
    }

    @Test
    fun selectiveAdsorptionIncompatibleGasNeverConsumesCapacity() {
        val f = filter100.adsorb("CO", 10.0)!!
        assertNotNull(f)

        // Ar is inert - should not consume capacity
        val f2 = f.adsorb("Ar", 999.0)!!
        assertNotNull(f2)
        assertEquals(90.0, f2!!.remainingCapacity(), "inert gas must not consume sorbent capacity")

        // Same for N2
        val f3 = f2.adsorb("N2", 500.0)!!
        assertNotNull(f3)
        assertEquals(90.0, f3!!.remainingCapacity(), "inert gas N2 must not consume capacity")
    }

    @Test
    fun fullDepletionAdsorbingToExactCapacitySucceeds() {
        val f = filter100.adsorb("CO", 100.0)!!
        assertNotNull(f)
        assertEquals(0.0, f!!.remainingCapacity())
        // One more mole must fail
        val over = f.adsorb("CO", 1.0)
        assertNull(over, "exact capacity must be exhausted, any more must fail")
    }

    @Test
    fun fullDepletionPartialThenFull() {
        val f1 = filter100.adsorb("CO", 60.0)!!
        assertNotNull(f1)
        val f2 = f1!!.adsorb("CO", 40.0)!!
        assertNotNull(f2)
        assertEquals(0.0, f2!!.remainingCapacity())
        // extra must fail
        val over = f2.adsorb("CO", 1.0)
        assertNull(over)
    }

    @Test
    fun fullDepletionAfterPartialFill() {
        val f1 = filter100.adsorb("CO", 50.0)!!
        assertNotNull(f1)
        // Partial fill
        val f2 = f1!!.adsorb("CO", 30.0)!!
        assertNotNull(f2)
        assertEquals(20.0, f2!!.remainingCapacity())
        // Exact fill - should use remaining 20
        val f3 = f2!!.adsorb("CO", 20.0)!!
        assertNotNull(f3)
        assertEquals(0.0, f3!!.remainingCapacity())
        // One more must fail
        val over = f3.adsorb("CO", 1.0)
        assertNull(over)
    }

    @Test
    fun statePersistenceCapacityAndAdsorbedGases() {
        val f1 = filter100.adsorb("CO", 40.0)!!
        assertNotNull(f1)
        // Simulate saving state: capacity=100, consumed=40, adsorbed=["CO"]
        val f2 = RespiratorFilter(
            capacityMicromoles = 100.0,
            consumedMicromoles = 40.0,
            adsorbedGasSymbols = setOf("CO")
        )
        assertNotNull(f2)

        // Continue adsorbing CO - should reflect the saved state
        val f3 = f2!!.adsorb("CO", 30.0)!!
        assertNotNull(f3)
        assertEquals(30.0, f3!!.remainingCapacity(), "saved state capacity must be respected")

        // Trying to exceed saved capacity must fail
        val over = f3.adsorb("CO", 31.0)
        assertNull(over, "exceeding saved capacity must fail")
    }

    @Test
    fun statePersistenceInertGasDoesNotAffectSavedCapacity() {
        val f1 = filter100.adsorb("CO", 40.0)!!
        assertNotNull(f1)
        val f2 = RespiratorFilter(
            capacityMicromoles = 100.0,
            consumedMicromoles = 40.0,
            adsorbedGasSymbols = setOf("CO")
        )
        assertNotNull(f2)

        // Inert gas Ar should not change anything
        val f3 = f2!!.adsorb("Ar", 999.0)!!
        assertNotNull(f3)
        assertEquals(60.0, f3!!.remainingCapacity(), "inert gas must not affect saved capacity")
    }

    @Test
    fun inertGasNeverConsumesCapacity() {
        val f = filter100.adsorb("CO", 30.0)!!
        assertNotNull(f)

        // Multiple inert gases
        val f2 = f.adsorb("Ar", 999.0)!!
        assertNotNull(f2)
        assertEquals(70.0, f2!!.remainingCapacity(), "Ar must not consume capacity")

        val f3 = f2.adsorb("N2", 500.0)!!
        assertNotNull(f3)
        assertEquals(70.0, f3!!.remainingCapacity(), "N2 must not consume capacity")

        val f4 = f3.adsorb("He", 999.0)!!
        assertNotNull(f4)
        assertEquals(70.0, f4!!.remainingCapacity(), "He must not consume capacity")
    }
}