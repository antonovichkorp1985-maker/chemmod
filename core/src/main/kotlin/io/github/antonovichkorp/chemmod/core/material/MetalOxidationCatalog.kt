package io.github.antonovichkorp.chemmod.core.material

import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Data-driven catalog for metal oxidation from cell environment.
 * Defines which metals oxidize under which environmental conditions.
 * No hardcoded substance tables - all rules come from JSON.
 */
class MetalOxidationCatalog private constructor(
    val rules: List<MetalOxidationRule>,
) {
    /** Rules indexed by material ID for fast lookup. */
    private val byMaterial: Map<MaterialId, List<MetalOxidationRule>> =
        rules.groupBy { it.materialId }

    /** Returns all oxidation rules for a given material, or empty list if none. */
    fun rulesFor(materialId: MaterialId): List<MetalOxidationRule> =
        byMaterial[materialId] ?: emptyList()

    /**
     * Evaluates which oxidation rule applies for [materialId] in the given [environment].
     * Returns the first matching rule (rules should be ordered by specificity in JSON).
     */
    fun evaluate(materialId: MaterialId, environment: OxidationEnvironment): MetalOxidationRule? =
        rulesFor(materialId).firstOrNull { it.matches(environment) }

    companion object {
        const val CURRENT_SCHEMA = 1

        fun fromJson(input: InputStream): MetalOxidationCatalog {
            val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val document = JSON.decodeFromString(MetalOxidationCatalogDocument.serializer(), text)
            require(document.schemaVersion == CURRENT_SCHEMA) {
                "Unsupported metal oxidation catalog schema: ${document.schemaVersion}"
            }
            return MetalOxidationCatalog(
                rules = document.rules.map { it.toDomain() },
            )
        }

        @JvmStatic
        fun bundled(): MetalOxidationCatalog {
            val stream = MetalOxidationCatalog::class.java.getResourceAsStream(
                "/chemmod/materials/metal_oxidation.json"
            )
            if (stream == null) return MetalOxidationCatalog(emptyList())
            return stream.use(::fromJson)
        }

        private val JSON = Json {
            ignoreUnknownKeys = false
            isLenient = false
        }
    }
}

@Serializable
private data class MetalOxidationCatalogDocument(
    val schemaVersion: Int,
    val rules: List<MetalOxidationRuleDocument> = emptyList(),
)

@Serializable
private data class MetalOxidationRuleDocument(
    val id: String,
    val materialId: String,
    val requiredEnvironment: OxidationRequirementsDocument,
    val products: List<OxidationProductDocument>,
    val rateMultiplier: Double = 1.0,
    val passivates: Boolean = false,
    val activationEnergyJPerMol: Double = 65000.0,
) {
    fun toDomain() = MetalOxidationRule(
        id = id,
        materialId = MaterialId.of(materialId),
        requiredEnvironment = requiredEnvironment.toDomain(),
        products = products.map { it.toDomain() },
        rateMultiplier = rateMultiplier,
        passivates = passivates,
        activationEnergyJPerMol = activationEnergyJPerMol,
    )
}

@Serializable
private data class OxidationRequirementsDocument(
    val minHumidityPpm: Double = 0.0,
    val minOxygenPpm: Double = 0.0,
    val requiredAggressiveGases: List<String> = emptyList(),
    val minTemperatureKelvin: Double = 0.0,
    val maxTemperatureKelvin: Double = Double.MAX_VALUE,
) {
    fun toDomain() = OxidationRequirements(
        minHumidityPpm = minHumidityPpm,
        minOxygenPpm = minOxygenPpm,
        requiredAggressiveGases = requiredAggressiveGases.toSet(),
        minTemperatureKelvin = minTemperatureKelvin,
        maxTemperatureKelvin = maxTemperatureKelvin,
    )
}

@Serializable
private data class OxidationProductDocument(
    val materialId: String,
    val massFraction: Double,
    val formsOxideLayer: Boolean = false,
) {
    fun toDomain() = OxidationProduct(
        materialId = MaterialId.of(materialId),
        massFraction = massFraction,
        formsOxideLayer = formsOxideLayer,
    )
}

/**
 * Environmental conditions for metal oxidation evaluation.
 * All values are derived from the gas field cell composition.
 */
data class OxidationEnvironment(
    /** Water vapor concentration in ppm (parts per million). */
    val humidityPpm: Double,
    /** Oxygen concentration in ppm. */
    val oxygenPpm: Double,
    /** Set of aggressive gas species present (by formula). */
    val aggressiveGases: Set<String>,
    /** Cell temperature in Kelvin. */
    val temperatureKelvin: Double,
) {
    /** Creates an environment from gas field cell contents. */
    companion object {
        fun fromCell(
            molesBySpecies: Map<String, Double>,
            temperatureKelvin: Double,
            aggressiveGasFormulas: Set<String>,
        ): OxidationEnvironment {
            val totalMoles = molesBySpecies.values.sum()
            if (totalMoles <= 0.0) {
                return OxidationEnvironment(0.0, 0.0, emptySet(), temperatureKelvin)
            }
            val humidityPpm = (molesBySpecies["H2O"] ?: 0.0) / totalMoles * 1_000_000.0
            val oxygenPpm = (molesBySpecies["O2"] ?: 0.0) / totalMoles * 1_000_000.0
            val presentAggressive = molesBySpecies.keys.filter { it in aggressiveGasFormulas }.toSet()
            return OxidationEnvironment(humidityPpm, oxygenPpm, presentAggressive, temperatureKelvin)
        }
    }
}

/**
 * Requirements for an oxidation rule to apply.
 */
data class OxidationRequirements(
    val minHumidityPpm: Double = 0.0,
    val minOxygenPpm: Double = 0.0,
    val requiredAggressiveGases: Set<String> = emptySet(),
    val minTemperatureKelvin: Double = 0.0,
    val maxTemperatureKelvin: Double = Double.MAX_VALUE,
)

/**
 * A single oxidation rule for a specific material under specific conditions.
 */
data class MetalOxidationRule(
    val id: String,
    val materialId: MaterialId,
    val requiredEnvironment: OxidationRequirements,
    val products: List<OxidationProduct>,
    val rateMultiplier: Double = 1.0,
    val passivates: Boolean = false,
    val activationEnergyJPerMol: Double = 65000.0,
) {
    init {
        require(rateMultiplier > 0.0) { "rateMultiplier must be positive" }
        require(activationEnergyJPerMol > 0.0) { "activationEnergyJPerMol must be positive" }
        val totalFraction = products.sumOf { it.massFraction }
        require(totalFraction > 0.0 && totalFraction <= 1.0 + 1e-9) {
            "Product mass fractions must sum to (0, 1], got $totalFraction"
        }
    }

    /** Checks if this rule's environmental requirements are met. */
    fun matches(env: OxidationEnvironment): Boolean {
        if (env.humidityPpm < requiredEnvironment.minHumidityPpm) return false
        if (env.oxygenPpm < requiredEnvironment.minOxygenPpm) return false
        if (env.temperatureKelvin < requiredEnvironment.minTemperatureKelvin) return false
        if (env.temperatureKelvin > requiredEnvironment.maxTemperatureKelvin) return false
        if (requiredEnvironment.requiredAggressiveGases.isNotEmpty()) {
            if (requiredEnvironment.requiredAggressiveGases.none { it in env.aggressiveGases }) {
                return false
            }
        }
        return true
    }
}

/**
 * Product of an oxidation reaction.
 */
data class OxidationProduct(
    val materialId: MaterialId,
    val massFraction: Double,
    val formsOxideLayer: Boolean = false,
)

/**
 * Result of an oxidation evaluation.
 */
data class OxidationResult(
    val rule: MetalOxidationRule,
    val baseRatePerSecond: Double,
    val effectiveRatePerSecond: Double,
)