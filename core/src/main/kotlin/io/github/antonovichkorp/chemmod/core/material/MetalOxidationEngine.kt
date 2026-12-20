package io.github.antonovichkorp.chemmod.core.material

import io.github.antonovichkorp.chemmod.core.gas.GasCell
import io.github.antonovichkorp.chemmod.core.gas.GasField
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount

/**
 * Engine for evaluating and applying metal oxidation from cell environment.
 * 
 * Oxidation is driven by the gas field: humidity + O2 + aggressive gases + temperature.
 * Fe rusts, Al passivates, Cu patinas. Unprotected machines degrade.
 * 
 * All rules are data-driven from MetalOxidationCatalog (JSON).
 */
class MetalOxidationEngine(
    private val catalog: MetalOxidationCatalog,
    private val aggressiveGasFormulas: Set<String>,
) {

    /** Base oxidation rate constant (fraction of surface oxidized per second at reference conditions). */
    companion object {
        const val BASE_OXIDATION_RATE_PER_SECOND = 1e-6
        const val REFERENCE_TEMPERATURE_KELVIN = 298.15
        /** Arrhenius activation energy for iron oxidation (J/mol). */
        const val FE_ACTIVATION_ENERGY_J_PER_MOL = 75000.0
        /** Arrhenius activation energy for aluminum passivation (J/mol). */
        const val AL_ACTIVATION_ENERGY_J_PER_MOL = 45000.0
        /** Arrhenius activation energy for copper patination (J/mol). */
        const val CU_ACTIVATION_ENERGY_J_PER_MOL = 60000.0
        /** Universal gas constant. */
        const val R = 8.314462618
    }

    /**
     * Evaluates oxidation for a material at a specific gas cell.
     * Returns the applicable rule and the effective oxidation rate, or null if no oxidation occurs.
     */
    fun evaluateAtCell(
        materialId: MaterialId,
        cell: GasCell,
        field: GasField,
        temperatureKelvin: Double = 293.15,
    ): OxidationResult? {
        val contents = field.molecularContents(cell)
        val molesBySpecies = contents.associateBy({ it.molecule.formula() }, { it.moles })
        val environment = OxidationEnvironment.fromCell(
            molesBySpecies,
            temperatureKelvin,
            aggressiveGasFormulas,
        )

        return evaluateEnvironment(materialId, environment)
    }

    /** Evaluates oxidation directly from an [OxidationEnvironment] (e.g. ambient air + cell gas). */
    fun evaluateEnvironment(
        materialId: MaterialId,
        environment: OxidationEnvironment,
    ): OxidationResult? {
        val rule = catalog.evaluate(materialId, environment) ?: return null
        val baseRate = calculateBaseRate(materialId, environment, rule)
        val effectiveRate = baseRate * rule.rateMultiplier
        return OxidationResult(rule, baseRate, effectiveRate)
    }

    /**
     * Calculates the base oxidation rate using Arrhenius equation and environmental factors.
     */
    private fun calculateBaseRate(
        materialId: MaterialId,
        env: OxidationEnvironment,
        rule: MetalOxidationRule,
    ): Double {
        // Arrhenius activation energy comes from the data-driven rule (no hardcoded material table)
        val activationEnergy = rule.activationEnergyJPerMol

        // Arrhenius temperature factor
        val tempFactor = Math.exp(-activationEnergy / R * (1.0 / env.temperatureKelvin - 1.0 / REFERENCE_TEMPERATURE_KELVIN))

        // Humidity factor (oxidation requires moisture)
        val humidityFactor = (env.humidityPpm / 10000.0).coerceAtMost(1.0) // Saturates at 1% H2O

        // Oxygen factor
        val oxygenFactor = (env.oxygenPpm / 210000.0).coerceAtMost(1.0) // Saturates at 21% O2

        // Aggressive gas acceleration (Cl2, HCl, SO2, etc. accelerate oxidation)
        val aggressiveFactor = if (env.aggressiveGases.isNotEmpty()) 5.0 else 1.0

        return BASE_OXIDATION_RATE_PER_SECOND * tempFactor * humidityFactor * oxygenFactor * aggressiveFactor
    }

    /**
     * Applies oxidation to a MaterialBatch, returning the oxidation products and remaining batch.
     * 
     * @param batch The material batch to oxidize
     * @param result The oxidation evaluation result
     * @param seconds Time elapsed in seconds
     * @return Pair of (oxidized products as MaterialBatch list, remaining batch or null if fully consumed)
     */
    fun applyOxidation(
        batch: MaterialBatch,
        result: OxidationResult,
        seconds: Double,
    ): Pair<List<MaterialBatch>, MaterialBatch?> {
        val rule = result.rule
        val oxidizedFraction = (result.effectiveRatePerSecond * seconds).coerceAtMost(1.0)
        if (oxidizedFraction <= 0.0) return Pair(emptyList(), batch)

        val oxidizedMass = (batch.massMicrograms * oxidizedFraction).toLong()
        val remainingMass = batch.massMicrograms - oxidizedMass

        // Create product batches
        val products = rule.products.map { product ->
            val productMass = (oxidizedMass * product.massFraction).toLong()
            MaterialBatch(
                materialId = product.materialId,
                massMicrograms = productMass,
                primaryMassMicrograms = productMass,
                impurityMassMicrograms = emptyMap(),
            )
        }

        // Remaining batch (if any) - ensure mass conservation
        val remaining = if (remainingMass > 0) {
            // Calculate remaining primary and impurities proportionally
            val remainingPrimary = (batch.primaryMassMicrograms * (1.0 - oxidizedFraction)).toLong()
            val remainingImpurities = batch.impurityMassMicrograms.mapValues { (_, v) ->
                (v * (1.0 - oxidizedFraction)).toLong()
            }
            // Adjust primary to account for rounding errors
            val impuritySum = remainingImpurities.values.sum()
            val adjustedPrimary = remainingMass - impuritySum
            MaterialBatch(
                materialId = batch.materialId,
                massMicrograms = remainingMass,
                primaryMassMicrograms = adjustedPrimary.coerceAtLeast(0),
                impurityMassMicrograms = remainingImpurities,
            )
        } else null

        return Pair(products, remaining)
    }

    /**
     * Checks if a material in a given environment will passivate (form protective oxide layer).
     * Passivation stops further oxidation of the bulk material.
     */
    fun willPassivate(materialId: MaterialId, env: OxidationEnvironment): Boolean {
        return catalog.rulesFor(materialId).any { it.passivates && it.matches(env) }
    }
}