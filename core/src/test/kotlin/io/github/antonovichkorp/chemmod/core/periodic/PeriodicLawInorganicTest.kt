package io.github.antonovichkorp.chemmod.core.periodic

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.ElementTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeriodicLawInorganicTest {
    private val table = ElementTable.default()

    @Test
    fun `PeriodicLaw derives families, periods, and groups across the Periodic Table`() {
        assertEquals(ElementFamily.ALKALI_METAL, PeriodicLaw.family(table.require("Na")))
        assertEquals(3, PeriodicLaw.period(table.require("Na")))
        assertEquals(1, PeriodicLaw.group(table.require("Na")))

        assertEquals(ElementFamily.ALKALINE_EARTH_METAL, PeriodicLaw.family(table.require("Ca")))
        assertEquals(ElementFamily.HALOGEN, PeriodicLaw.family(table.require("Cl")))
        assertEquals(17, PeriodicLaw.group(table.require("Cl")))
        assertEquals(ElementFamily.NOBLE_GAS, PeriodicLaw.family(table.require("Rn")))
        assertEquals(18, PeriodicLaw.group(table.require("Rn")))
        assertEquals(ElementFamily.TRANSITION_METAL, PeriodicLaw.family(table.require("Fe")))
    }

    @Test
    fun `alkali metals react with water with violence scaling down Group 1`() {
        val li = PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[Li]"), 1.0)
        val na = PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[Na]"), 1.0)
        val k = PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[K]"), 1.0)
        val cs = PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[Cs]"), 1.0)
        val cu = PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[Cu]"), 1.0)

        assertNotNull(li)
        assertNotNull(na)
        assertNotNull(k)
        assertNotNull(cs)
        assertNull(cu, "Copper must not react with cold water")

        assertEquals(0.0f, li.explosionPower)
        assertFalse(li.autoIgnitesGas)
        assertTrue(na.explosionPower > 0.0f && na.autoIgnitesGas)
        assertTrue(k.explosionPower > na.explosionPower)
        assertTrue(cs.explosionPower > k.explosionPower)
        assertEquals(0.5, na.releasedGases.values.sum(), 1.0e-9)
    }

    @Test
    fun `electrochemical activity series drives metal-acid and metal-salt displacement without substance tables`() {
        val cl = table.require("Cl")
        val fe = table.require("Fe")
        val zn = table.require("Zn")
        val cu = table.require("Cu")
        val au = table.require("Au")

        assertNotNull(PeriodicInorganicEngine.reactMetalWithHydrohalicAcid(fe, cl))
        assertNotNull(PeriodicInorganicEngine.reactMetalWithHydrohalicAcid(zn, cl))
        assertNull(PeriodicInorganicEngine.reactMetalWithHydrohalicAcid(cu, cl), "Cu is below H in activity series")
        assertNull(PeriodicInorganicEngine.reactMetalWithHydrohalicAcid(au, cl), "Au is below H in activity series")

        assertNotNull(PeriodicInorganicEngine.reactMetalDisplacement(fe, cu, cl), "Fe must displace Cu from CuCl2")
        assertNull(PeriodicInorganicEngine.reactMetalDisplacement(cu, fe, cl), "Cu cannot displace Fe from FeCl2")
    }

    @Test
    fun `halogen displacement follows Group 17 electronegativity trend`() {
        val na = table.require("Na")
        val cl = table.require("Cl")
        val br = table.require("Br")
        val i = table.require("I")

        assertNotNull(PeriodicInorganicEngine.reactHalogenDisplacement(cl, br, na))
        assertNotNull(PeriodicInorganicEngine.reactHalogenDisplacement(br, i, na))
        assertNull(PeriodicInorganicEngine.reactHalogenDisplacement(br, cl, na))
    }
}
