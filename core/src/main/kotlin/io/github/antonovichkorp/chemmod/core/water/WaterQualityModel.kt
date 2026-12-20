package io.github.antonovichkorp.chemmod.core.water

/** Classification of water derived from its physical/chemical composition (plan 8.1). */
enum class WaterQualityClass {
    FRESH,
    SALTY,
    DIRTY,
    CONTAMINATED,
}

/** Purification processes using ChemMod's own chemistry (plan 8.1). */
enum class WaterPurificationProcess {
    BOILING,
    ACTIVATED_CARBON_FILTER,
    DISTILLATION,
    CHLORINATION,
}

/**
 * Water as a normal core substance (`H2O`) carrying measured dissolved/suspended composition.
 * Drinking safety, purification outcomes, and chlor-alkali electrolysis eligibility are computed
 * directly from composition rather than fixed item tags.
 */
data class WaterComposition @JvmOverloads constructor(
    val molesWater: Double,
    /** Dissolved NaCl / sea salts in grams per litre. */
    val salinityGramsPerLitre: Double = 0.0,
    /** Suspended solids / organic turbidity (0.0 = crystal clear, >= 1.0 = muddy/dirty). */
    val turbidityUnits: Double = 0.0,
    /** Viable enteric pathogen load (CFU/mL). */
    val pathogenCfuPerMl: Double = 0.0,
    /** Radioactive/chemical toxic contamination (Bq/L or equivalent hazard units). */
    val contaminationUnitsPerLitre: Double = 0.0,
) {
    init {
        require(molesWater > 0.0 && molesWater.isFinite()) { "molesWater must be positive" }
        require(salinityGramsPerLitre >= 0.0 && salinityGramsPerLitre.isFinite())
        require(turbidityUnits >= 0.0 && turbidityUnits.isFinite())
        require(pathogenCfuPerMl >= 0.0 && pathogenCfuPerMl.isFinite())
        require(contaminationUnitsPerLitre >= 0.0 && contaminationUnitsPerLitre.isFinite())
    }

    /** Primary water quality classification derived from composition. */
    fun qualityClass(): WaterQualityClass = when {
        contaminationUnitsPerLitre >= 1.0 -> WaterQualityClass.CONTAMINATED
        turbidityUnits >= 1.0 || pathogenCfuPerMl >= 10.0 -> WaterQualityClass.DIRTY
        salinityGramsPerLitre >= 5.0 -> WaterQualityClass.SALTY
        else -> WaterQualityClass.FRESH
    }

    /** True if safe to drink without dehydration, enteric infection, or radiation/chemical poisoning. */
    fun isPotable(): Boolean = qualityClass() == WaterQualityClass.FRESH

    /** True if dissolved NaCl concentration is high enough for chlor-alkali electrolysis (2 NaCl + 2 H2O -> Cl2 + H2 + 2 NaOH). */
    fun isEligibleForBrineElectrolysis(): Boolean = salinityGramsPerLitre >= 20.0

    /** Applies a physical/chemical purification process and returns the resulting [WaterComposition]. */
    fun purify(process: WaterPurificationProcess): WaterComposition = when (process) {
        WaterPurificationProcess.BOILING -> copy(
            pathogenCfuPerMl = 0.0, // Thermal sterilization; salt and heavy contamination remain
        )
        WaterPurificationProcess.ACTIVATED_CARBON_FILTER -> copy(
            turbidityUnits = turbidityUnits * 0.05,
            pathogenCfuPerMl = pathogenCfuPerMl * 0.25,
            contaminationUnitsPerLitre = contaminationUnitsPerLitre * 0.10,
        )
        WaterPurificationProcess.DISTILLATION -> copy(
            salinityGramsPerLitre = 0.0,
            turbidityUnits = 0.0,
            pathogenCfuPerMl = 0.0,
            contaminationUnitsPerLitre = 0.0,
        )
        WaterPurificationProcess.CHLORINATION -> copy(
            pathogenCfuPerMl = 0.0,
        )
    }

    companion object {
        @JvmStatic
        fun fresh(moles: Double = 55.5): WaterComposition = WaterComposition(moles)

        @JvmStatic
        fun seawater(moles: Double = 55.5): WaterComposition =
            WaterComposition(moles, salinityGramsPerLitre = 35.0)

        @JvmStatic
        fun dirtyRiver(moles: Double = 55.5): WaterComposition =
            WaterComposition(moles, turbidityUnits = 8.0, pathogenCfuPerMl = 250.0)

        @JvmStatic
        fun contaminated(moles: Double = 55.5, bqPerLitre: Double = 500.0): WaterComposition =
            WaterComposition(moles, turbidityUnits = 2.0, contaminationUnitsPerLitre = bqPerLitre)
    }
}
