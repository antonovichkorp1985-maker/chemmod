package io.github.antonovichkorp.chemmod.core.bridge

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.reaction.BondAdditionPattern
import io.github.antonovichkorp.chemmod.core.reaction.BondOrderPattern
import io.github.antonovichkorp.chemmod.core.reaction.ReactionConditions
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRule
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRuleId
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRuleSet
import java.util.concurrent.ConcurrentHashMap

/** Script-registered substance entry (validated molecular graph + optional display labels). */
data class ScriptedSubstance(
    val id: String,
    val molecule: Molecule,
    val canonicalKey: String,
    val formula: String,
    val nameEn: String?,
    val nameRu: String?,
)

/** Auditable property override registered via KubeJS / server scripts. */
data class PropertyModification(
    val canonicalKey: String,
    val propertyName: String,
    val value: Double,
)

/**
 * 5.6 (E2) Runtime registry overlay for KubeJS / server-script chemistry hooks:
 * - `registerSubstance`: validates a molecular graph and registers its canonical identity
 * - `registerReaction`: validates and adds a data-driven [ReactionRule] to the active rule set
 * - `modifyProperty`: attaches an explicit, reload-safe numeric property override by canonical key
 *
 * Cleanly cleared on `/kubejs reload server_scripts` (or `/reload`) with zero leftover state.
 */
object ScriptedChemistryRegistry {
    private val substancesById = ConcurrentHashMap<String, ScriptedSubstance>()
    private val reactionsById = ConcurrentHashMap<ReactionRuleId, ReactionRule>()
    private val propertyOverrides = ConcurrentHashMap<Pair<String, String>, PropertyModification>()

    @JvmStatic
    @JvmOverloads
    fun registerSubstance(
        id: String,
        smiles: String,
        nameEn: String? = null,
        nameRu: String? = null,
    ): ScriptedSubstance {
        require(id.matches(Regex("[a-z][a-z0-9_.-]*:[a-z0-9_./-]+"))) {
            "Substance ID must be namespaced (e.g. 'kubejs:custom_amine'), got '$id'"
        }
        val molecule = Molecule.fromSMILESlike(smiles)
        val errors = molecule.validate()
        require(errors.isEmpty()) { "Invalid molecular graph for '$id' ('$smiles'): $errors" }
        val entry = ScriptedSubstance(
            id = id,
            molecule = molecule,
            canonicalKey = molecule.canonicalKey(),
            formula = molecule.formula(),
            nameEn = nameEn,
            nameRu = nameRu,
        )
        substancesById[id] = entry
        return entry
    }

    /** Register a custom bond-order reaction rule (e.g. hydrogenation / dehydrogenation). */
    @JvmStatic
    @JvmOverloads
    fun registerBondOrderReaction(
        id: String,
        firstElement: String,
        secondElement: String,
        fromOrder: Int,
        toOrder: Int,
        coReactantSmiles: List<String> = emptyList(),
        productSmiles: List<String> = emptyList(),
        minTemperatureKelvin: Double? = null,
        displayNameKey: String = "reaction.chemmod.unnamed",
        displayDescriptionKey: String = "reaction.chemmod.unnamed.description",
    ): ReactionRule {
        val ruleId = ReactionRuleId.of(id)
        val rule = ReactionRule(
            id = ruleId,
            matcher = BondOrderPattern(
                firstElement = firstElement,
                secondElement = secondElement,
                bondOrder = bondOrderFromInt(fromOrder),
            ),
            targetProductBondOrder = bondOrderFromInt(toOrder),
            coReactantStructures = coReactantSmiles,
            productStructures = productSmiles,
            conditions = ReactionConditions(minimumTemperatureKelvin = minTemperatureKelvin),
            displayNameKey = displayNameKey,
            displayDescriptionKey = displayDescriptionKey,
        )
        reactionsById[ruleId] = rule
        return rule
    }

    /** Register a custom bond-addition reaction rule (e.g. HX / H2O / NH3 addition across C=C). */
    @JvmStatic
    @JvmOverloads
    fun registerBondAdditionReaction(
        id: String,
        firstElement: String,
        secondElement: String,
        fromOrder: Int,
        toOrder: Int,
        attachElement: String,
        coReactantSmiles: String,
        minTemperatureKelvin: Double? = null,
        displayNameKey: String = "reaction.chemmod.unnamed",
        displayDescriptionKey: String = "reaction.chemmod.unnamed.description",
    ): ReactionRule {
        val ruleId = ReactionRuleId.of(id)
        val rule = ReactionRule(
            id = ruleId,
            matcher = BondAdditionPattern(
                firstElement = firstElement,
                secondElement = secondElement,
                bondOrder = bondOrderFromInt(fromOrder),
                productBondOrder = bondOrderFromInt(toOrder),
                attachElement = attachElement,
            ),
            coReactantStructures = listOf(coReactantSmiles),
            conditions = ReactionConditions(minimumTemperatureKelvin = minTemperatureKelvin),
            displayNameKey = displayNameKey,
            displayDescriptionKey = displayDescriptionKey,
        )
        reactionsById[ruleId] = rule
        return rule
    }

    /**
     * Register an explicit property override for a molecule (identified by SMILES-like string or
     * canonical key). Supports both physical properties (e.g. `boilingPointC`) and material
     * barrier parameters (e.g. `materialBarrier.acidResistance`, `materialBarrier.maxTempK`).
     */
    @JvmStatic
    fun modifyProperty(smilesOrCanonicalKey: String, propertyName: String, value: Double): PropertyModification {
        require(propertyName.isNotBlank()) { "Property name cannot be blank" }
        require(value.isFinite()) { "Property value must be finite" }
        val canonicalKey = resolveCanonicalKey(smilesOrCanonicalKey)
        val mod = PropertyModification(canonicalKey, propertyName, value)
        propertyOverrides[canonicalKey to propertyName] = mod
        return mod
    }

    @JvmStatic
    fun substance(id: String): ScriptedSubstance? = substancesById[id]

    @JvmStatic
    fun allSubstances(): Collection<ScriptedSubstance> = substancesById.values.toList()

    @JvmStatic
    fun customReactions(): Collection<ReactionRule> = reactionsById.values.toList()

    @JvmStatic
    fun propertyOverride(molecule: Molecule, propertyName: String): Double? =
        propertyOverrides[molecule.canonicalKey() to propertyName]?.value

    @JvmStatic
    fun propertyOverrideByKey(canonicalKey: String, propertyName: String): Double? =
        propertyOverrides[canonicalKey to propertyName]?.value

    /** Return the bundled [ReactionRuleSet] overlaid with all script-registered reactions. */
    @JvmStatic
    fun activeRuleSet(): ReactionRuleSet =
        ReactionRuleSet.bundled().withAdditionalRules(reactionsById.values)

    /** Reset all script-registered overlays (called on datapack / KubeJS reload). */
    @JvmStatic
    fun clear() {
        substancesById.clear()
        reactionsById.clear()
        propertyOverrides.clear()
    }

    private fun resolveCanonicalKey(input: String): String {
        substancesById[input]?.let { return it.canonicalKey }
        if (input.length == 64 && input.all { it in '0'..'9' || it in 'a'..'f' }) {
            return input
        }
        val mol = Molecule.fromSMILESlike(input)
        require(mol.validate().isEmpty()) { "Invalid molecular graph '$input'" }
        return mol.canonicalKey()
    }

    private fun bondOrderFromInt(order: Int): BondOrder = when (order) {
        1 -> BondOrder.SINGLE
        2 -> BondOrder.DOUBLE
        3 -> BondOrder.TRIPLE
        else -> throw IllegalArgumentException("Unsupported bond order: $order (expected 1, 2, or 3)")
    }
}
