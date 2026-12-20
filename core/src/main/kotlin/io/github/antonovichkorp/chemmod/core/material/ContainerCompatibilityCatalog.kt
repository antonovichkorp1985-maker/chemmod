package io.github.antonovichkorp.chemmod.core.material

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Data-driven container compatibility matrix: Material × Structural Hazard Class × Temperature (plan 6.6).
 *
 * Strictly obeys the no-tabulation rule: substances are NEVER looked up by substance ID or
 * canonical key. Instead, [classifyHazards] derives structural bond/motif classes directly from
 * the [Molecule] graph, so any newly synthesized fluoroacid automatically etches silicate glass.
 */
class ContainerCompatibilityCatalog private constructor(
    val rules: List<ContainerCompatibilityRule>,
    val thermalLimits: List<ContainerThermalLimit>,
) {
    private val thermalByMaterial: Map<ContainerMaterial, ContainerThermalLimit> =
        thermalLimits.associateBy { it.containerMaterial }

    private val rulesByMaterial: Map<ContainerMaterial, List<ContainerCompatibilityRule>> =
        rules.groupBy { it.containerMaterial }

    /**
     * Evaluates whether [molecule] at [temperatureKelvin] is compatible with [containerMaterial].
     * Checks both thermal softening/failure limits and structural chemical attack rules.
     */
    @JvmOverloads
    fun evaluate(
        containerMaterial: ContainerMaterial,
        molecule: Molecule,
        temperatureKelvin: Double = 298.15,
    ): ContainerCompatibilityEvaluation {
        require(temperatureKelvin.isFinite() && temperatureKelvin > 0.0) {
            "Temperature must be finite and positive"
        }

        // 1. Check thermal failure limit for the container material itself
        val thermal = thermalByMaterial[containerMaterial]
        if (thermal != null && temperatureKelvin > thermal.maxSafeTemperatureKelvin) {
            return ContainerCompatibilityEvaluation(
                containerMaterial = containerMaterial,
                effect = thermal.effect,
                timeSeconds = thermal.failureTimeSeconds,
                matchedRuleId = "chemmod:thermal_limit_${containerMaterial.name.lowercase()}",
                matchedHazardClass = null,
                thermalFailure = true,
            )
        }

        // 2. Classify molecular graph structurally (zero substance-ID lookup)
        val hazards = classifyHazards(molecule)
        val materialRules = rulesByMaterial[containerMaterial].orEmpty()
        val matching = materialRules.filter { rule ->
            rule.hazardClass in hazards &&
                temperatureKelvin >= rule.minTemperatureKelvin &&
                temperatureKelvin <= rule.maxTemperatureKelvin
        }

        val worst = matching.minWithOrNull(
            compareByDescending<ContainerCompatibilityRule> { severityRank(it.effect) }
                .thenBy { it.timeSeconds },
        ) ?: return ContainerCompatibilityEvaluation(
            containerMaterial = containerMaterial,
            effect = ContainerCompatibilityEffect.COMPATIBLE,
            timeSeconds = null,
            matchedRuleId = null,
            matchedHazardClass = null,
            thermalFailure = false,
        )

        return ContainerCompatibilityEvaluation(
            containerMaterial = containerMaterial,
            effect = worst.effect,
            timeSeconds = worst.timeSeconds,
            matchedRuleId = worst.id,
            matchedHazardClass = worst.hazardClass,
            thermalFailure = false,
        )
    }

    companion object {
        const val CURRENT_SCHEMA = 2
        private val ALKALI_METALS = setOf("Li", "Na", "K", "Rb", "Cs", "Ca", "Ba")
        private val HEAVY_HALOGENS = setOf("Cl", "Br", "I")
        private val OXOACID_CENTERS = setOf("S", "N", "P", "Cl", "Br", "I")

        /**
         * Derives structural hazard classes directly from [molecule]'s atom/bond graph.
         * Any molecule containing F together with an acidic proton (H-F, or O-H in a fluorinated
         * acid such as FSO3H / CF3COOH) is classified as [SubstanceHazardClass.FLUORINATED_ACID].
         */
        @JvmStatic
        fun classifyHazards(molecule: Molecule): Set<SubstanceHazardClass> {
            val graph = molecule.graph
            val atoms = graph.atoms
            val bonds = graph.bonds
            val symbols = atoms.map { it.element.symbol }
            val symbolSet = symbols.toSet()
            val hazards = linkedSetOf<SubstanceHazardClass>()

            // Adjacency list by atom id
            val neighbors = HashMap<Int, MutableList<Pair<Int, BondOrder>>>()
            val atomById = HashMap<Int, String>()
            for (atom in atoms) {
                atomById[atom.id] = atom.element.symbol
                neighbors[atom.id] = mutableListOf()
            }
            for (bond in bonds) {
                neighbors[bond.first]?.add(bond.second to bond.order)
                neighbors[bond.second]?.add(bond.first to bond.order)
            }

            fun hydrogensOn(atom: io.github.antonovichkorp.chemmod.core.model.Atom): Int =
                graph.implicitHydrogens(atom.id) +
                    atom.explicitHydrogens +
                    neighbors[atom.id].orEmpty().count { (nid, _) -> atomById[nid] == "H" }

            val hasF = "F" in symbolSet
            val hasHFBond = atoms.any { atom ->
                atom.element.symbol == "F" && hydrogensOn(atom) > 0
            }
            val hasOHGroup = atoms.any { atom ->
                atom.element.symbol == "O" && hydrogensOn(atom) > 0
            }
            val hasCarbonylOrOxoCenter = atoms.any { atom ->
                val sym = atom.element.symbol
                (sym == "C" || sym in OXOACID_CENTERS) &&
                    neighbors[atom.id].orEmpty().any { (nid, order) ->
                        atomById[nid] == "O" && order == BondOrder.DOUBLE
                    }
            }

            // 1. Fluorinated acid: H-F directly, or any F-bearing oxoacid / carboxylic acid / fluoro-hydroxy acid
            if (hasHFBond || (hasF && hasOHGroup && hasCarbonylOrOxoCenter)) {
                hazards += SubstanceHazardClass.FLUORINATED_ACID
            }

            // 2. Strong mineral acid: H-Cl / H-Br / H-I, or inorganic oxoacid (H2SO4, HNO3, HClO4, etc.)
            val hasHeavyHydrohalic = atoms.any { atom ->
                atom.element.symbol in HEAVY_HALOGENS && hydrogensOn(atom) > 0
            }
            val hasInorganicOxoacid = "C" !in symbolSet && hasOHGroup && atoms.any { atom ->
                atom.element.symbol in OXOACID_CENTERS &&
                    neighbors[atom.id].orEmpty().any { (nid, order) ->
                        atomById[nid] == "O" && order == BondOrder.DOUBLE
                    }
            }
            if (hasHeavyHydrohalic || hasInorganicOxoacid) {
                hazards += SubstanceHazardClass.STRONG_MINERAL_ACID
            }

            // 3. Strong alkali: alkali/alkaline-earth metal + O-H
            if (hasOHGroup && symbolSet.any { it in ALKALI_METALS }) {
                hazards += SubstanceHazardClass.STRONG_ALKALI
            }

            // 4. Neutral aqueous (H2O)
            val totalH = atoms.sumOf { if (it.element.symbol == "H") 1 else it.explicitHydrogens }
            val nonHSymbols = symbolSet - "H"
            if (nonHSymbols == setOf("O") && totalH == 2 && symbols.count { it == "O" } == 1) {
                hazards += SubstanceHazardClass.NEUTRAL_AQUEOUS
            }

            // 5. Organic solvent (carbon-bearing, non-acidic)
            if ("C" in symbolSet &&
                SubstanceHazardClass.FLUORINATED_ACID !in hazards &&
                SubstanceHazardClass.STRONG_MINERAL_ACID !in hazards
            ) {
                hazards += SubstanceHazardClass.ORGANIC_SOLVENT
            }

            return hazards
        }

        private fun severityRank(effect: ContainerCompatibilityEffect): Int = when (effect) {
            ContainerCompatibilityEffect.COMPATIBLE -> 0
            ContainerCompatibilityEffect.CORRODE -> 1
            ContainerCompatibilityEffect.DESTROY -> 2
        }

        fun fromJson(input: InputStream): ContainerCompatibilityCatalog {
            val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val document = JSON.decodeFromString(ContainerCatalogDocument.serializer(), text)
            require(document.schemaVersion == CURRENT_SCHEMA) {
                "Unsupported container compatibility catalog schema: ${document.schemaVersion}"
            }
            return ContainerCompatibilityCatalog(
                rules = document.rules.map { it.toDomain() },
                thermalLimits = document.thermalLimits.map { it.toDomain() },
            )
        }

        @Volatile
        private var cached: ContainerCompatibilityCatalog? = null

        @JvmStatic
        fun bundled(): ContainerCompatibilityCatalog = cached ?: synchronized(this) {
            cached ?: run {
                val stream = ContainerCompatibilityCatalog::class.java.getResourceAsStream(
                    "/chemmod/materials/container_compatibility.json"
                ) ?: return@run ContainerCompatibilityCatalog(emptyList(), emptyList())
                stream.use(::fromJson).also { cached = it }
            }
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
    val thermalLimits: List<ContainerThermalLimitDocument> = emptyList(),
    val rules: List<ContainerRuleDocument> = emptyList(),
)

@Serializable
private data class ContainerThermalLimitDocument(
    val containerMaterial: String,
    val maxSafeTemperatureKelvin: Double,
    val effect: String,
    val failureTimeSeconds: Int,
) {
    fun toDomain() = ContainerThermalLimit(
        containerMaterial = enumValue<ContainerMaterial>(containerMaterial, "container material"),
        maxSafeTemperatureKelvin = maxSafeTemperatureKelvin,
        effect = enumValue<ContainerCompatibilityEffect>(effect, "compatibility effect"),
        failureTimeSeconds = failureTimeSeconds,
    )
}

@Serializable
private data class ContainerRuleDocument(
    val id: String,
    val containerMaterial: String,
    val hazardClass: String,
    val minTemperatureKelvin: Double = 0.0,
    val maxTemperatureKelvin: Double = Double.POSITIVE_INFINITY,
    val effect: String,
    val timeSeconds: Int,
) {
    fun toDomain() = ContainerCompatibilityRule(
        id = id,
        containerMaterial = enumValue<ContainerMaterial>(containerMaterial, "container material"),
        hazardClass = enumValue<SubstanceHazardClass>(hazardClass, "substance hazard class"),
        minTemperatureKelvin = minTemperatureKelvin,
        maxTemperatureKelvin = maxTemperatureKelvin,
        effect = enumValue<ContainerCompatibilityEffect>(effect, "compatibility effect"),
        timeSeconds = timeSeconds,
    )
}

private inline fun <reified T : Enum<T>> enumValue(value: String, label: String): T =
    enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }
        ?: throw IllegalArgumentException("Unknown $label '$value'")
