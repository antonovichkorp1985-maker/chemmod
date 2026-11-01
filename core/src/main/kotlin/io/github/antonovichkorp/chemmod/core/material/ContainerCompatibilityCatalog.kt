package io.github.antonovichkorp.chemmod.core.material

import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Validated immutable content for container-material × substance compatibility.
 * Defines which substances degrade or destroy which container materials over time.
 * Data-driven, never hardcoded - new rules come from catalog JSON only.
 */
class ContainerCompatibilityCatalog private constructor(
    val rules: List<ContainerCompatibilityRule>,
) {
    /** All rules indexed by container material, then by substance canonical key. */
    private val byMaterialAndSubstance: Map<ContainerMaterial, Map<String, ContainerCompatibilityRule>> =
        rules.groupBy { it.containerMaterial }.mapValues { (_, rules) ->
            rules.associateBy { it.substanceCanonicalKey }
        }

    /** Returns the compatibility rule for [containerMaterial] + [substanceCanonicalKey], or null if none applies. */
    fun ruleFor(containerMaterial: ContainerMaterial, substanceCanonicalKey: String): ContainerCompatibilityRule? =
        byMaterialAndSubstance[containerMaterial]?.get(substanceCanonicalKey)

    companion object {
        const val CURRENT_SCHEMA = 1

        fun fromJson(input: InputStream): ContainerCompatibilityCatalog {
            val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val document = JSON.decodeFromString(ContainerCatalogDocument.serializer(), text)
            require(document.schemaVersion == CURRENT_SCHEMA) {
                "Unsupported container compatibility catalog schema: ${document.schemaVersion}"
            }
            return ContainerCompatibilityCatalog(
                rules = document.rules.map { it.toDomain() },
            )
        }

        @JvmStatic
        fun bundled(): ContainerCompatibilityCatalog {
            val stream = ContainerCompatibilityCatalog::class.java.getResourceAsStream(
                "/chemmod/materials/container_compatibility.json"
            )
            if (stream == null) return ContainerCompatibilityCatalog(emptyList())
            return stream.use(::fromJson)
        }

        private val JSON = Json {
            ignoreUnknownKeys = false
            isLenient = false
        }
    }
}

@Serializable
private data class ContainerCatalogDocument(
    val schemaVersion: Int,
    val rules: List<ContainerRuleDocument> = emptyList(),
)

@Serializable
private data class ContainerRuleDocument(
    val id: String,
    val containerMaterial: String,
    val substanceCanonicalKey: String,
    val effect: String,
    val timeSeconds: Int,
) {
    fun toDomain() = ContainerCompatibilityRule(
        id = id,
        containerMaterial = enumValue<ContainerMaterial>(containerMaterial, "container material"),
        substanceCanonicalKey = substanceCanonicalKey,
        effect = enumValue<ContainerCompatibilityEffect>(effect, "compatibility effect"),
        timeSeconds = timeSeconds,
    )
}

private inline fun <reified T : Enum<T>> enumValue(value: String, label: String): T =
    enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }
        ?: throw IllegalArgumentException("Unknown $label '$value'")
