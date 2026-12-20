@file:JvmName("MetalOxidationKt")
@file:JvmMultifileClass

package io.github.antonovichkorp.chemmod.core.material

import io.github.antonovichkorp.chemmod.core.gas.GasCell
import io.github.antonovichkorp.chemmod.core.gas.GasField
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount
import kotlin.collections.Set

/**
 * Java-friendly static methods for metal oxidation.
 * Compiled to static methods on MetalOxidationKt class.
 * Only uses core module types - no Minecraft dependencies.
 * Uses String for material IDs since MaterialId is a @JvmInline value class that erases to String.
 */

fun materialId(value: String): String = value

fun rulesFor(catalog: MetalOxidationCatalog, materialId: String): List<MetalOxidationRule> =
    catalog.rulesFor(MaterialId.of(materialId))

fun evaluateAtCell(
    engine: MetalOxidationEngine,
    materialId: String,
    cell: GasCell,
    field: GasField,
    temperatureKelvin: Double,
): OxidationResult? =
    engine.evaluateAtCell(MaterialId.of(materialId), cell, field, temperatureKelvin)

fun evaluateEnvironment(
    engine: MetalOxidationEngine,
    materialId: String,
    environment: OxidationEnvironment,
): OxidationResult? =
    engine.evaluateEnvironment(MaterialId.of(materialId), environment)

fun applyOxidation(
    engine: MetalOxidationEngine,
    batch: MaterialBatch,
    result: OxidationResult,
    seconds: Double,
): Pair<List<MaterialBatch>, MaterialBatch?> =
    engine.applyOxidation(batch, result, seconds)

fun willPassivate(engine: MetalOxidationEngine, materialId: String, env: OxidationEnvironment): Boolean =
    engine.willPassivate(MaterialId.of(materialId), env)

fun getMaterialIdValue(batch: MaterialBatch): String = batch.materialId.value

fun getMassMicrograms(batch: MaterialBatch): Long = batch.massMicrograms

fun getRule(result: OxidationResult): MetalOxidationRule = result.rule

fun getEffectiveRatePerSecond(result: OxidationResult): Double = result.effectiveRatePerSecond

fun getProducts(rule: MetalOxidationRule): List<OxidationProduct> = rule.products

fun getMaterialIdValue(product: OxidationProduct): String = product.materialId.value

fun isPassivates(rule: MetalOxidationRule): Boolean = rule.passivates

fun fromCell(
    molesBySpecies: Map<String, Double>,
    temperatureKelvin: Double,
    aggressiveGasFormulas: Set<String>,
): OxidationEnvironment =
    OxidationEnvironment.fromCell(molesBySpecies, temperatureKelvin, aggressiveGasFormulas)