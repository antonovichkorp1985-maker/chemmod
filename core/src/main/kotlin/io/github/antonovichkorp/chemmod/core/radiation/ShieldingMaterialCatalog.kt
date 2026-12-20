package io.github.antonovichkorp.chemmod.core.radiation

import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Data-driven catalog of radiation shielding materials (plan 6.4).
 * Supplies alpha range, beta/gamma/neutron attenuation coefficients (cm^-1),
 * effective Z for secondary bremsstrahlung, and fast-neutron moderation factors.
 */
class ShieldingMaterialCatalog private constructor(
    private val materialsById: Map<String, ShieldingMaterial>,
) {
    fun all(): List<ShieldingMaterial> = materialsById.values.toList()

    fun find(id: String): ShieldingMaterial? = materialsById[id]

    fun require(id: String): ShieldingMaterial =
        requireNotNull(materialsById[id]) { "Unknown shielding material: $id" }

    companion object {
        const val CURRENT_SCHEMA = 1
        private val JSON = Json { ignoreUnknownKeys = false; isLenient = false }

        @Volatile
        private var cached: ShieldingMaterialCatalog? = null

        fun fromJson(input: InputStream): ShieldingMaterialCatalog {
            val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val doc = JSON.decodeFromString(ShieldingCatalogDocument.serializer(), text)
            require(doc.schemaVersion == CURRENT_SCHEMA) {
                "Unsupported shielding catalog schema: ${doc.schemaVersion}"
            }
            val map = linkedMapOf<String, ShieldingMaterial>()
            for (m in doc.materials) {
                val mat = ShieldingMaterial(
                    id = m.id,
                    alphaStoppingThicknessCentimetres = m.alphaStoppingThicknessCentimetres,
                    betaLinearAttenuationPerCentimetre = m.betaLinearAttenuationPerCentimetre,
                    gammaLinearAttenuationPerCentimetre = m.gammaLinearAttenuationPerCentimetre,
                    neutronLinearAttenuationPerCentimetre = m.neutronLinearAttenuationPerCentimetre,
                    effectiveAtomicNumber = m.effectiveAtomicNumber,
                    neutronModerationPerCentimetre = m.neutronModerationPerCentimetre,
                )
                require(map.put(mat.id, mat) == null) { "Duplicate shielding material: ${mat.id}" }
            }
            require(map.isNotEmpty()) { "Shielding catalog cannot be empty" }
            return ShieldingMaterialCatalog(map)
        }

        @JvmStatic
        fun bundled(): ShieldingMaterialCatalog = cached ?: synchronized(this) {
            cached ?: run {
                val stream = ShieldingMaterialCatalog::class.java
                    .getResourceAsStream("/chemmod/radiation/shielding_materials.json")
                    ?: error("Bundled shielding_materials.json is missing")
                stream.use(::fromJson).also { cached = it }
            }
        }
    }
}

@Serializable
private data class ShieldingCatalogDocument(
    val schemaVersion: Int,
    val materials: List<ShieldingMaterialDocument>,
)

@Serializable
private data class ShieldingMaterialDocument(
    val id: String,
    val alphaStoppingThicknessCentimetres: Double,
    val betaLinearAttenuationPerCentimetre: Double,
    val gammaLinearAttenuationPerCentimetre: Double,
    val neutronLinearAttenuationPerCentimetre: Double,
    val effectiveAtomicNumber: Double = 0.0,
    val neutronModerationPerCentimetre: Double = 0.0,
)
