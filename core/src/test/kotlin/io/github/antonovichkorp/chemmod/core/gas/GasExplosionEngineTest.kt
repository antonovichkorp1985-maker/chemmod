package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Acceptance tests for 4.3 (C2: H2 explosion with validated LEL/UEL, exact 2 H2 + O2 -> 2 H2O
 * atom balance, volume-scaled blast budget) and 4.4 legacy species resolution.
 */
class GasExplosionEngineTest {
    private val h2 = Molecule.fromSMILESlike("[H][H]")
    private val o2 = Molecule.fromSMILESlike("O=O")
    private val n2 = Molecule.fromSMILESlike("N#N")
    private val h2o = Molecule.fromSMILESlike("O")

    @Test
    fun `hydrogen below LEL (4 percent) does not explode`() {
        // 64 m^3 cell holds ~2660 mol ambient air; 50 mol H2 is ~1.84% (< 4% LEL)
        val plan = GasExplosionEngine.evaluateCell(
            cellMolecules = listOf(GasMolecularAmount(h2, 50.0)),
            cellVolumeCubicMeters = 64.0,
            includeAmbientAir = true,
        )
        assertNull(plan, "H2 below 4% LEL must not explode")
    }

    @Test
    fun `hydrogen above UEL (75 percent) does not explode`() {
        // Sealed chamber with 80% H2 + 20% O2 -> above 75% UEL
        val plan = GasExplosionEngine.evaluateCell(
            cellMolecules = listOf(GasMolecularAmount(h2, 80.0), GasMolecularAmount(o2, 20.0)),
            cellVolumeCubicMeters = 64.0,
            includeAmbientAir = false,
        )
        assertNull(plan, "H2 above 75% UEL must not explode")
    }

    @Test
    fun `hydrogen inside LEL-UEL explodes with exact 2 H2 + O2 to 2 H2O atom balance`() {
        // Sealed chamber: 20 mol H2 + 10 mol O2 + 70 mol N2 = 20% H2 (well inside 4%..75%)
        val plan = GasExplosionEngine.evaluateCell(
            cellMolecules = listOf(
                GasMolecularAmount(h2, 20.0),
                GasMolecularAmount(o2, 10.0),
                GasMolecularAmount(n2, 70.0),
            ),
            cellVolumeCubicMeters = 64.0,
            includeAmbientAir = false,
        )
        assertNotNull(plan, "20% H2 with stoichiometric O2 must explode")
        assertEquals(4.0, plan.lowerLimitPercent, 1e-6)
        assertEquals(75.0, plan.upperLimitPercent, 1e-6)

        // Exact stoichiometric atom balance: 2 H2 + O2 -> 2 H2O
        assertEquals(20.0, plan.fuelMolesBurned, 1e-9)
        assertEquals(10.0, plan.oxygenMolesConsumed, 1e-9)
        val steamProduced = plan.productsProduced.entries
            .firstOrNull { it.key.canonicalKey() == h2o.canonicalKey() }?.value ?: 0.0
        assertEquals(20.0, steamProduced, 1e-9, "20 mol H2 + 10 mol O2 must yield exactly 20 mol H2O")

        // Atom conservation check: H atoms before = 2 * 20 = 40, after = 2 * 20 = 40;
        // O atoms before = 2 * 10 = 20, after = 1 * 20 = 20.
        assertEquals(plan.fuelMolesBurned * 2.0, steamProduced * 2.0, 1e-9)
        assertEquals(plan.oxygenMolesConsumed * 2.0, steamProduced * 1.0, 1e-9)

        assertTrue(plan.energyReleasedJoules > 4_800_000.0)
        assertTrue(plan.explosionPower in 1.0f..GasExplosionEngine.MAX_EXPLOSION_POWER_BUDGET)
    }

    @Test
    fun `blast power scales with combusted volume and respects maximum destruction budget`() {
        val smallPlan = GasExplosionEngine.evaluateCell(
            cellMolecules = listOf(GasMolecularAmount(h2, 150.0)),
            cellVolumeCubicMeters = 64.0,
            includeAmbientAir = true,
        )!!
        val hugePlan = GasExplosionEngine.evaluateCell(
            cellMolecules = listOf(GasMolecularAmount(h2, 2500.0)),
            cellVolumeCubicMeters = 64.0,
            includeAmbientAir = true,
        )!!
        assertTrue(hugePlan.energyReleasedJoules > smallPlan.energyReleasedJoules)
        assertTrue(hugePlan.explosionPower >= smallPlan.explosionPower)
        assertTrue(hugePlan.explosionPower <= GasExplosionEngine.MAX_EXPLOSION_POWER_BUDGET)
        assertTrue(hugePlan.destructionBudgetBlocks <= 16)
    }

    @Test
    fun `ClosedVessel resolves legacy v1 formula labels into canonical molecules`() {
        val resolvedH2 = ClosedVessel.resolveLegacySpecies("H2")
        val resolvedCO2 = ClosedVessel.resolveLegacySpecies("CO2")
        val resolvedN2 = ClosedVessel.resolveLegacySpecies("N2")
        val resolvedCl2 = ClosedVessel.resolveLegacySpecies("Cl2")
        assertNotNull(resolvedH2)
        assertEquals(h2.canonicalKey(), resolvedH2.canonicalKey())
        assertNotNull(resolvedCO2)
        assertEquals("CO2", resolvedCO2.formula())
        assertNotNull(resolvedN2)
        assertEquals(n2.canonicalKey(), resolvedN2.canonicalKey())
        assertNotNull(resolvedCl2)
        assertEquals("Cl2", resolvedCl2.formula())
        // Unknown nonsense string returns null (NO_MODEL)
        assertNull(ClosedVessel.resolveLegacySpecies("???invalid"))
    }
}
