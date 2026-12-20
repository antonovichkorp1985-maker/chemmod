package io.github.antonovichkorp.chemmod.core.food

import kotlin.math.exp

/** Nutritional deficiency states derived from tracked micronutrient pools (plan 8.3). */
enum class NutritionalDeficiency {
    NONE,
    SCURVY,
    IRON_ANEMIA,
}

/**
 * Food represented as real chemical composition (macros, micros, preservation, freshness) (plan 8.3).
 * Stored in item data components (`FoodCompositionContents`) rather than flat saturation numbers.
 */
data class FoodComposition @JvmOverloads constructor(
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val waterGrams: Double,
    val vitaminCMilligrams: Double = 0.0,
    val ironMilligrams: Double = 0.0,
    val calciumMilligrams: Double = 0.0,
    /** Preservation modifiers applied via ChemMod chemistry (salt/sugar/vinegar/smoking). */
    val saltFraction: Double = 0.0,
    val sugarFraction: Double = 0.0,
    val vinegarAcidity: Double = 0.0,
    val smoked: Boolean = false,
    /** Remaining freshness in [0.0..1.0]; 0.0 = completely spoiled. */
    val freshness: Double = 1.0,
) {
    init {
        require(proteinGrams >= 0.0 && fatGrams >= 0.0 && carbsGrams >= 0.0 && waterGrams >= 0.0)
        require(vitaminCMilligrams >= 0.0 && ironMilligrams >= 0.0 && calciumMilligrams >= 0.0)
        require(saltFraction in 0.0..1.0 && sugarFraction in 0.0..1.0 && vinegarAcidity in 0.0..1.0)
        require(freshness in 0.0..1.0)
    }

    val isSpoiled: Boolean get() = freshness <= 0.0

    /** Preservation factor in (0.05..1.0]; lower means slower spoilage. */
    fun preservationRateMultiplier(): Double {
        var factor = 1.0
        factor *= (1.0 - 0.70 * saltFraction)
        factor *= (1.0 - 0.60 * sugarFraction)
        factor *= (1.0 - 0.65 * vinegarAcidity)
        if (smoked) factor *= 0.55
        return factor.coerceIn(0.05, 1.0)
    }

    /**
     * Advances spoilage over [elapsedHours] at storage [temperatureKelvin].
     * Follows Q10 / Arrhenius-like kinetics: warmer accelerates spoilage, colder slows it down,
     * and salting/sugaring/pickling/smoking sharply reduce decay rate.
     */
    fun advanceSpoilage(elapsedHours: Double, temperatureKelvin: Double = 293.15): FoodComposition {
        require(elapsedHours >= 0.0 && elapsedHours.isFinite())
        require(temperatureKelvin > 0.0 && temperatureKelvin.isFinite())
        if (freshness <= 0.0 || elapsedHours == 0.0) return this

        // Reference rate at 293.15 K (20 °C): fresh unpreserved wet food spoils in ~48 hours
        val baseRatePerHour = 1.0 / 48.0
        val tempFactor = if (temperatureKelvin <= 273.15) {
            0.05 // Frozen
        } else {
            // Q10 ≈ 2.2 per 10 K around 293.15 K
            exp(0.0788 * (temperatureKelvin - 293.15)).coerceIn(0.1, 10.0)
        }
        val waterActivity = (waterGrams / (waterGrams + proteinGrams + fatGrams + carbsGrams + 1.0)).coerceIn(0.1, 1.0)
        val loss = baseRatePerHour * tempFactor * waterActivity * preservationRateMultiplier() * elapsedHours
        return copy(freshness = (freshness - loss).coerceIn(0.0, 1.0))
    }

    /** Applies salt curing (ChemMod NaCl) to extend shelf life. */
    fun withSalting(addedSaltFraction: Double = 0.8): FoodComposition =
        copy(saltFraction = (saltFraction + addedSaltFraction).coerceIn(0.0, 1.0))
}

/**
 * Tracks a player's micronutrient reserves (Vitamin C, Iron) across days to evaluate real
 * deficiency diseases such as scurvy (plan 8.3).
 */
class NutritionTracker @JvmOverloads constructor(
    initialVitaminCMilligrams: Double = 300.0,
    initialIronMilligrams: Double = 100.0,
) {
    var vitaminCPoolMg: Double = initialVitaminCMilligrams.coerceAtLeast(0.0)
        private set
    var ironPoolMg: Double = initialIronMilligrams.coerceAtLeast(0.0)
        private set
    var scurvySeverity: Double = 0.0
        private set

    fun consume(food: FoodComposition) {
        if (food.isSpoiled) return
        vitaminCPoolMg = (vitaminCPoolMg + food.vitaminCMilligrams * food.freshness).coerceAtMost(1500.0)
        ironPoolMg = (ironPoolMg + food.ironMilligrams * food.freshness).coerceAtMost(500.0)
        if (vitaminCPoolMg >= 60.0) {
            scurvySeverity = (scurvySeverity - 0.25).coerceAtLeast(0.0)
        }
    }

    /** Advances metabolism by [days]; prolonged lack of Vitamin C accumulates scurvy. */
    fun advanceDays(days: Double) {
        require(days >= 0.0 && days.isFinite())
        val dailyVitCUse = 45.0 // mg/day
        val dailyIronUse = 5.0  // mg/day
        vitaminCPoolMg = (vitaminCPoolMg - dailyVitCUse * days).coerceAtLeast(0.0)
        ironPoolMg = (ironPoolMg - dailyIronUse * days).coerceAtLeast(0.0)
        if (vitaminCPoolMg < 20.0) {
            scurvySeverity = (scurvySeverity + 0.1 * days).coerceAtMost(1.0)
        }
    }

    fun activeDeficiencies(): Set<NutritionalDeficiency> = buildSet {
        if (scurvySeverity >= 0.3) add(NutritionalDeficiency.SCURVY)
        if (ironPoolMg < 10.0) add(NutritionalDeficiency.IRON_ANEMIA)
    }
}
