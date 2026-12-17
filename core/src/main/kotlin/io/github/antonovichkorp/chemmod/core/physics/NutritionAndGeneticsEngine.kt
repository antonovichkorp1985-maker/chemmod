package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

data class FoodNutritionProfile(
    val carbsGrams: Double,
    val proteinGrams: Double,
    val fatGrams: Double,
    val vitaminCScore: Double,      // 0..1 (prevents scurvy)
    val vitaminDAndCalcium: Double, // 0..1 (bone strength / prevents rickets)
    val ironScore: Double,          // 0..1 (hemoglobin / prevents anemia)
    val spoilageFraction: Double,   // 0 = fresh, 1 = rotten
) {
    /** Atwater metabolic energy in kcal (4 kcal/g carbs & protein, 9 kcal/g fat). */
    val energyKcal: Double get() = 4.0 * carbsGrams + 4.0 * proteinGrams + 9.0 * fatGrams
}

data class NutritionHealthAssessment(
    val energyKcal: Double,
    val nutritionalBalanceScore: Double, // 0..1
    val immuneBoostMultiplier: Double,   // 0.6 (malnourished) .. 1.35 (well-fed)
    val foodPoisoningRisk: Double,       // 0..1
    val deficiencyWarnings: List<String>,
)

data class GenomeIntegrityResult(
    val accumulatedRadiationSv: Double,
    val uvExposureIndex: Double,
    val mutationProbability: Double,
    val cloneViabilityFraction: Double,
)

/**
 * First-principles Nutrition, Food Usefulness, Deficiency Health, and Basic Genome/Cloning engine.
 *
 * Kept intentionally clean and focused:
 *  - Evaluates food usefulness from macronutrients (Atwater 4/4/9 kcal/g), key micronutrients
 *    (Vitamin C, D/Ca, Fe -> scurvy/rickets/anemia prevention), immune strength modifier for
 *    [BiologyAndVirologyEngine], and spoilage food-poisoning risk;
 *  - Models DNA mutation rate & cloning viability under ionizing radiation (Sieverts) and UV-B
 *    (supports the researcher's clone/backup journal progression without overcomplicating biology).
 */
object NutritionAndGeneticsEngine {

    @JvmStatic
    fun evaluateFoodAndDiet(
        food: FoodNutritionProfile,
        dietVitaminCLevel: Double = 0.8,
        dietVitaminDLevel: Double = 0.8,
        dietIronLevel: Double = 0.8,
    ): NutritionHealthAssessment {
        val totalMacros = max(1.0, food.carbsGrams + food.proteinGrams + food.fatGrams)
        val pFrac = food.proteinGrams / totalMacros
        val fFrac = food.fatGrams / totalMacros
        val cFrac = food.carbsGrams / totalMacros
        // Balanced diet peaks around ~50% carbs, ~25% protein, ~25% fat
        val macroBalance = (1.0 - (kotlin.math.abs(cFrac - 0.50) + kotlin.math.abs(pFrac - 0.25) + kotlin.math.abs(fFrac - 0.25)) * 0.7)
            .coerceIn(0.2, 1.0)
        val microAvg = ((food.vitaminCScore + food.vitaminDAndCalcium + food.ironScore) / 3.0).coerceIn(0.0, 1.0)
        val balance = (0.55 * macroBalance + 0.45 * microAvg).coerceIn(0.0, 1.0)

        val warnings = mutableListOf<String>()
        if (dietVitaminCLevel < 0.25) warnings += "scurvy_risk"
        if (dietVitaminDLevel < 0.25) warnings += "rickets_risk"
        if (dietIronLevel < 0.25) warnings += "anemia_risk"

        val immuneMult = (0.65 + 0.70 * ((dietVitaminCLevel + dietIronLevel + balance) / 3.0))
            .coerceIn(0.60, 1.35)
        val poisonRisk = (food.spoilageFraction * food.spoilageFraction).coerceIn(0.0, 1.0)

        return NutritionHealthAssessment(
            energyKcal = food.energyKcal,
            nutritionalBalanceScore = balance,
            immuneBoostMultiplier = immuneMult,
            foodPoisoningRisk = poisonRisk,
            deficiencyWarnings = warnings,
        )
    }

    /** Evaluates DNA mutation risk & cloning fidelity under ionizing radiation (Sv) and UV-B index. */
    @JvmStatic
    @JvmOverloads
    fun evaluateGenomeIntegrity(
        accumulatedRadiationSv: Double,
        uvExposureIndex: Double = 1.0,
        dnaRepairEfficiency: Double = 0.85,
    ): GenomeIntegrityResult {
        val damage = max(0.0, accumulatedRadiationSv) * 0.45 + max(0.0, uvExposureIndex - 1.0) * 0.04
        val netDamage = damage * (1.0 - dnaRepairEfficiency.coerceIn(0.0, 0.99))
        val mutProb = (1.0 - exp(-netDamage)).coerceIn(0.0, 1.0)
        val viability = exp(-netDamage * 1.4).coerceIn(0.0, 1.0)
        return GenomeIntegrityResult(accumulatedRadiationSv, uvExposureIndex, mutProb, viability)
    }
}
