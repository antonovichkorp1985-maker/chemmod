package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.FormulaCalculator
import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.properties.PropertyEngine
import io.github.antonovichkorp.chemmod.core.properties.PropertyRuleSet
import kotlin.math.cbrt
import kotlin.math.min

/**
 * Cell-level flammable gas explosion engine (plan 4.3, C2).
 *
 * Evaluates a gas cell's composition against validated LEL/UEL flammability limits, executes
 * atom-balanced complete combustion (e.g. 2 H2 + O2 -> 2 H2O), computes energy release and
 * blast shockwave via [BlastShockwaveModel], and caps world block-destruction radius by a
 * configurable safety budget so large clouds scale realistically without hanging the server.
 */
object GasExplosionEngine {
    private val PROPERTY_ENGINE = PropertyEngine(PropertyRuleSet.bundled())
    private val H2O_MOLECULE = Molecule.fromSMILESlike("O")
    private val CO2_MOLECULE = Molecule.fromSMILESlike("O=C=O")
    private val SO2_MOLECULE = Molecule.fromSMILESlike("O=S=O")
    private val O2_MOLECULE = Molecule.fromSMILESlike("O=O")
    /** Reference lower heating value of H-H combustion to H2O(g) (241.8 kJ/mol H2). */
    private const val H2_COMBUSTION_J_PER_MOL = 241_800.0
    /** Maximum Minecraft explosion power budget per cell ignition (prevents unbounded terrain lag). */
    const val MAX_EXPLOSION_POWER_BUDGET = 8.0f
    /** Minimum combustion energy (J) required to produce a physical blast wave rather than a quiet flash. */
    const val MIN_BLAST_ENERGY_JOULES = 50_000.0

    data class CellExplosionPlan(
        val fuelMolecule: Molecule,
        val fuelVolumePercent: Double,
        val lowerLimitPercent: Double,
        val upperLimitPercent: Double,
        val fuelMolesBurned: Double,
        val oxygenMolesConsumed: Double,
        val productsProduced: Map<Molecule, Double>,
        val energyReleasedJoules: Double,
        val blastSource: BlastShockwaveModel.ExplosiveSource,
        /** Minecraft explosion power scaled by combusted volume/energy, capped by budget. */
        val explosionPower: Float,
        /** Maximum block destruction radius allowed by budget (metres). */
        val destructionBudgetBlocks: Int,
    )

    /**
     * Plan an explosion in one ignited gas cell.
     *
     * @param cellMolecules graph-identified contents currently stored in the sparse cell
     * @param cellVolumeCubicMeters volume of the cell (e.g. 64 m^3 for a 4x4x4 cell)
     * @param temperatureKelvin ambient/cell temperature (K)
     * @param ambientPressurePascals ambient pressure (Pa)
     * @param includeAmbientAir if true, ambient dry air (20.95% O2, 78.08% N2) fills the cell
     *        in addition to the sparse inventory (normal world cell). If false, only
     *        [cellMolecules] are present (sealed test chamber).
     * @return a balanced [CellExplosionPlan] if a fuel is inside [LEL, UEL] with sufficient O2,
     *         or null if outside flammability limits or no flammable fuel is present.
     */
    @JvmOverloads
    fun evaluateCell(
        cellMolecules: List<GasMolecularAmount>,
        cellVolumeCubicMeters: Double = 64.0,
        temperatureKelvin: Double = 293.15,
        ambientPressurePascals: Double = GasAtmosphere.STANDARD_PRESSURE_PASCALS,
        includeAmbientAir: Boolean = true,
    ): CellExplosionPlan? {
        if (cellMolecules.isEmpty()) return null
        val ambientTotalMoles = if (includeAmbientAir) {
            ambientPressurePascals * cellVolumeCubicMeters /
                (GasPhase.UNIVERSAL_GAS_CONSTANT * temperatureKelvin)
        } else {
            0.0
        }
        val explicitMoles = cellMolecules.sumOf { it.moles }
        val totalMoles = ambientTotalMoles + explicitMoles
        if (totalMoles <= 0.0) return null

        val explicitO2 = cellMolecules
            .filter { it.molecule.canonicalKey() == O2_MOLECULE.canonicalKey() }
            .sumOf { it.moles }
        val availableO2 = explicitO2 + (if (includeAmbientAir) ambientTotalMoles * 0.2095 else 0.0)
        if (availableO2 <= 0.0) return null

        for (entry in cellMolecules.sortedByDescending { it.moles }) {
            if (entry.moles <= 0.0) continue
            val formulaCounts = FormulaCalculator.counts(entry.molecule.graph)
            val limits = GasPhase.validatedAirFlammabilityLimits(formulaCounts) ?: continue
            val fuelVolPct = 100.0 * entry.moles / totalMoles
            if (fuelVolPct < limits.lowerVolumePercent || fuelVolPct > limits.upperVolumePercent) {
                continue
            }

            val c = formulaCounts["C"] ?: 0
            val h = formulaCounts["H"] ?: 0
            val s = formulaCounts["S"] ?: 0
            val o = formulaCounts["O"] ?: 0
            val o2DemandPerMol = c + h / 4.0 + s / 2.0 - o / 2.0
            if (o2DemandPerMol <= 0.0) continue

            val burnedFuel = min(entry.moles, availableO2 / o2DemandPerMol)
            if (burnedFuel <= 0.0) continue
            val consumedO2 = burnedFuel * o2DemandPerMol

            val products = linkedMapOf<Molecule, Double>()
            if (h > 0) products[H2O_MOLECULE] = burnedFuel * (h / 2.0)
            if (c > 0) products[CO2_MOLECULE] = burnedFuel * c.toDouble()
            if (s > 0) products[SO2_MOLECULE] = burnedFuel * s.toDouble()

            val heatJPerMol = combustionHeatJoulesPerMole(entry.molecule, formulaCounts)
            val energyJoules = burnedFuel * heatJPerMol
            if (energyJoules < MIN_BLAST_ENERGY_JOULES) continue

            val source = BlastShockwaveModel.fromFuelAir(
                fuelMoles = burnedFuel,
                heatOfCombustionJPerMol = heatJPerMol,
                ambientPressure = ambientPressurePascals,
                ambientTemp = temperatureKelvin,
            )

            // Cube-root Hopkinson-Cranz volume/energy scaling: ~1 MJ -> power ~2.0, 50 MJ -> ~7.4, capped at budget
            val rawPower = (2.0 * cbrt(energyJoules / 1_000_000.0)).toFloat()
            val cappedPower = rawPower.coerceIn(1.0f, MAX_EXPLOSION_POWER_BUDGET)
            val budgetBlocks = (cappedPower * 2.0f).toInt().coerceIn(2, 16)

            return CellExplosionPlan(
                fuelMolecule = entry.molecule,
                fuelVolumePercent = fuelVolPct,
                lowerLimitPercent = limits.lowerVolumePercent,
                upperLimitPercent = limits.upperVolumePercent,
                fuelMolesBurned = burnedFuel,
                oxygenMolesConsumed = consumedO2,
                productsProduced = products,
                energyReleasedJoules = energyJoules,
                blastSource = source,
                explosionPower = cappedPower,
                destructionBudgetBlocks = budgetBlocks,
            )
        }
        return null
    }

    private fun combustionHeatJoulesPerMole(molecule: Molecule, formula: Map<String, Int>): Double {
        if (formula.size == 1 && formula["H"] == 2) return H2_COMBUSTION_J_PER_MOL
        val predictedKj = PROPERTY_ENGINE.predict(molecule.graph).combustionEnthalpyKilojoulesPerMole
        if (predictedKj != null && predictedKj < 0.0) {
            return -predictedKj * 1000.0
        }
        // Fallback from bond stoichiometry (~418 kJ per mole of O2 consumed — Thornton's rule)
        val c = formula["C"] ?: 0
        val h = formula["H"] ?: 0
        val s = formula["S"] ?: 0
        val o = formula["O"] ?: 0
        val o2Demand = (c + h / 4.0 + s / 2.0 - o / 2.0).coerceAtLeast(0.5)
        return o2Demand * 418_000.0
    }
}
