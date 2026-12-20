package io.github.antonovichkorp.chemmod.core.material

import io.github.antonovichkorp.chemmod.core.Molecule

/**
 * A finite material-catalog reference to a molecular graph. The graph's
 * canonical key, not this content ID, is the molecular identity; unnamed
 * molecules do not need a [ChemicalSpecies] entry.
 */
data class ChemicalSpecies private constructor(
    val id: SpeciesId,
    val structure: String,
    val canonicalKey: String,
    val formula: String,
    val schemaVersion: Int,
) {
    companion object {
        const val CURRENT_SCHEMA = 1

        fun fromStructure(id: SpeciesId, structure: String): ChemicalSpecies {
            val molecule = Molecule.fromSMILESlike(structure)
            val issues = molecule.validate()
            require(issues.isEmpty()) {
                "Invalid structure for $id: ${issues.joinToString { it.message }}"
            }
            return ChemicalSpecies(
                id = id,
                structure = structure,
                canonicalKey = molecule.canonicalKey(),
                formula = molecule.formula(),
                schemaVersion = CURRENT_SCHEMA,
            )
        }
    }
}

/** A naturally occurring crystalline substance, not a molecule or inventory stack. */
data class MineralDefinition(
    val id: MineralId,
    val chemicalFormula: String,
    val elementStoichiometry: Map<String, Int>,
    val hardnessMohs: Double? = null,
    /**
     * Streak or body colour as opaque ARGB, or null where the mineral is too variable to name one.
     *
     * Colour is a measured property of the mineral, exactly as hardness is - it is not derived and
     * it does not drive behaviour, so holding it here is not the tabulation the design forbids.
     * Fluorite and a few others come in every colour depending on trace activators; those are left
     * null rather than pinned to one arbitrary hue.
     */
    val colourArgb: Int? = null,
    val schemaVersion: Int = CURRENT_SCHEMA,
) {
    init {
        require(chemicalFormula.isNotBlank()) { "Mineral $id needs a chemical formula" }
        require(elementStoichiometry.isNotEmpty()) { "Mineral $id needs an elemental composition" }
        require(elementStoichiometry.keys.all { it.matches(ELEMENT_SYMBOL) }) {
            "Mineral element keys must be chemical symbols"
        }
        require(elementStoichiometry.values.all { it > 0 }) { "Mineral stoichiometry must be positive" }
        require(hardnessMohs == null || hardnessMohs in 0.0..10.0) { "Mohs hardness must be 0..10" }
        require(schemaVersion > 0) { "Schema version must be positive" }
    }

    companion object {
        const val CURRENT_SCHEMA = 1
        private val ELEMENT_SYMBOL = Regex("[A-Z][a-z]?")
    }
}

/** ChemMod-owned world-generation policy for a mixture of minerals. */
data class DepositDefinition(
    val id: DepositId,
    val mineralWeights: Map<MineralId, Int>,
    val dimensionTags: Set<String>,
    val minY: Int,
    val maxY: Int,
    val attemptsPerChunk: Int,
    val schemaVersion: Int = CURRENT_SCHEMA,
) {
    init {
        require(mineralWeights.isNotEmpty()) { "Deposit $id needs at least one mineral" }
        require(mineralWeights.values.all { it > 0 }) { "Mineral weights must be positive" }
        require(dimensionTags.isNotEmpty()) { "Deposit $id needs at least one dimension tag" }
        require(minY <= maxY) { "Deposit minimum Y must not exceed maximum Y" }
        require(attemptsPerChunk > 0) { "Deposit attempts per chunk must be positive" }
        require(schemaVersion > 0) { "Schema version must be positive" }
    }

    companion object { const val CURRENT_SCHEMA = 1 }
}

sealed interface MaterialSource {
    data class Species(val speciesId: SpeciesId) : MaterialSource
    data class Mineral(val mineralId: MineralId) : MaterialSource
    data class Composite(val components: Map<MaterialId, Int>) : MaterialSource {
        init {
            require(components.isNotEmpty()) { "Composite material needs components" }
            require(components.values.all { it > 0 }) { "Composite component weights must be positive" }
        }
    }
}

enum class MaterialForm {
    ORE,
    CRUSHED_ORE,
    PURIFIED_CRUSHED_ORE,
    DUST,
    INGOT,
    NUGGET,
    BLOCK,
    PLATE,
    ROD,
    WIRE,
    GEAR,
    LIQUID,
    GAS,
    SOLUTION,
    CATALYST_COUPON,
    PASTE,
}

enum class ContainerMaterial {
    GLASS,
    STEEL,
    CERAMIC,
    PLASTIC,
    POLYETHYLENE,
    PTFE,
}

/**
 * Structural chemical hazard classes derived procedurally from [io.github.antonovichkorp.chemmod.core.Molecule]
 * graph motifs — never from a per-substance ID lookup table (plan 6.6).
 */
enum class SubstanceHazardClass {
    FLUORINATED_ACID,
    STRONG_MINERAL_ACID,
    STRONG_ALKALI,
    ORGANIC_SOLVENT,
    NEUTRAL_AQUEOUS,
}

enum class ContainerCompatibilityEffect {
    COMPATIBLE,
    CORRODE,
    DESTROY,
}

data class ContainerThermalLimit(
    val containerMaterial: ContainerMaterial,
    val maxSafeTemperatureKelvin: Double,
    val effect: ContainerCompatibilityEffect,
    val failureTimeSeconds: Int,
) {
    init {
        require(maxSafeTemperatureKelvin.isFinite() && maxSafeTemperatureKelvin > 0.0) {
            "maxSafeTemperatureKelvin must be finite and positive"
        }
        require(failureTimeSeconds > 0) { "failureTimeSeconds must be positive" }
    }
}

data class ContainerCompatibilityRule(
    val id: String,
    val containerMaterial: ContainerMaterial,
    val hazardClass: SubstanceHazardClass,
    val minTemperatureKelvin: Double = 0.0,
    val maxTemperatureKelvin: Double = Double.POSITIVE_INFINITY,
    val effect: ContainerCompatibilityEffect,
    val timeSeconds: Int,
) {
    init {
        require(timeSeconds > 0) { "timeSeconds must be positive" }
        require(minTemperatureKelvin >= 0.0 && minTemperatureKelvin <= maxTemperatureKelvin) {
            "Invalid temperature window [$minTemperatureKelvin, $maxTemperatureKelvin]"
        }
    }
}

data class ContainerCompatibilityEvaluation(
    val containerMaterial: ContainerMaterial,
    val effect: ContainerCompatibilityEffect,
    val timeSeconds: Int?,
    val matchedRuleId: String?,
    val matchedHazardClass: SubstanceHazardClass?,
    val thermalFailure: Boolean,
) {
    val isCompatible: Boolean get() = effect == ContainerCompatibilityEffect.COMPATIBLE
}

/** A processable bulk material and the physical forms ChemMod owns for it. */
data class MaterialDefinition(
    val id: MaterialId,
    val source: MaterialSource,
    val supportedForms: Set<MaterialForm>,
    val schemaVersion: Int = CURRENT_SCHEMA,
) {
    init {
        require(supportedForms.isNotEmpty()) { "Material $id needs at least one form" }
        require(schemaVersion > 0) { "Schema version must be positive" }
    }

    companion object { const val CURRENT_SCHEMA = 1 }
}

/**
 * Server-authoritative physical material state carried by an item, tank, or
 * machine slot. Percentages are derived for presentation; stored component
 * masses are the source of truth and must account for every microgram.
 */
data class MaterialBatch(
    val materialId: MaterialId,
    val massMicrograms: Long,
    val primaryMassMicrograms: Long,
    val impurityMassMicrograms: Map<MaterialId, Long> = emptyMap(),
    val schemaVersion: Int = CURRENT_SCHEMA,
) {
    init {
        require(massMicrograms > 0) { "Batch mass must be positive" }
        require(primaryMassMicrograms >= 0) { "Primary material mass cannot be negative" }
        require(impurityMassMicrograms.values.all { it > 0 }) { "Impurity masses must be positive" }
        require(impurityMassMicrograms.keys.none { it == materialId }) { "A material cannot be its own impurity" }
        require(Math.addExact(primaryMassMicrograms, impurityMassMicrograms.values.fold(0L, Math::addExact)) == massMicrograms) {
            "Every microgram in a batch must be assigned to a component"
        }
        require(schemaVersion > 0) { "Schema version must be positive" }
    }

    /** Rounded only for display. Exact calculations use [primaryMassMicrograms]. */
    val purityPpm: Int
        get() = ((primaryMassMicrograms * PARTS_PER_MILLION + massMicrograms / 2) / massMicrograms).toInt()

    val impuritiesPpm: Map<MaterialId, Int>
        get() = impurityMassMicrograms.mapValues { (_, mass) ->
            ((mass * PARTS_PER_MILLION + massMicrograms / 2) / massMicrograms).toInt()
        }

    companion object {
        const val CURRENT_SCHEMA = 2
        const val PARTS_PER_MILLION = 1_000_000L
    }
}
