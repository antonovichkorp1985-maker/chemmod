package io.github.antonovichkorp.chemmod.core.phase8

import io.github.antonovichkorp.chemmod.core.food.FoodComposition
import io.github.antonovichkorp.chemmod.core.food.NutritionTracker
import io.github.antonovichkorp.chemmod.core.food.NutritionalDeficiency
import io.github.antonovichkorp.chemmod.core.physiology.ChemicalBurnMechanism
import io.github.antonovichkorp.chemmod.core.physiology.ClimateAndInjuryModel
import io.github.antonovichkorp.chemmod.core.physiology.PpeProtectionProfile
import io.github.antonovichkorp.chemmod.core.physiology.WoundInfectionState
import io.github.antonovichkorp.chemmod.core.water.WaterComposition
import io.github.antonovichkorp.chemmod.core.water.WaterPurificationProcess
import io.github.antonovichkorp.chemmod.core.water.WaterQualityClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Phase8WorldLayersTest {

    @Test
    fun `8_1 dirty water becomes fresh after distillation and seawater is eligible for electrolysis`() {
        val dirty = WaterComposition.dirtyRiver()
        assertEquals(WaterQualityClass.DIRTY, dirty.qualityClass())
        assertFalse(dirty.isPotable())

        val distilled = dirty.purify(WaterPurificationProcess.DISTILLATION)
        assertEquals(WaterQualityClass.FRESH, distilled.qualityClass())
        assertTrue(distilled.isPotable())

        val boiled = dirty.purify(WaterPurificationProcess.BOILING)
        assertEquals(0.0, boiled.pathogenCfuPerMl)

        val seawater = WaterComposition.seawater()
        assertEquals(WaterQualityClass.SALTY, seawater.qualityClass())
        assertTrue(seawater.isEligibleForBrineElectrolysis())
        assertFalse(distilled.isEligibleForBrineElectrolysis())
    }

    @Test
    fun `8_2 body temperature rises in heat without suit and holds steady in heat suit`() {
        var unprotectedTemp = ClimateAndInjuryModel.NORMAL_BODY_TEMP_KELVIN
        var suitedTemp = ClimateAndInjuryModel.NORMAL_BODY_TEMP_KELVIN
        repeat(120) {
            unprotectedTemp = ClimateAndInjuryModel.stepBodyTemperatureKelvin(
                unprotectedTemp, 335.0, 1.0, PpeProtectionProfile.NONE,
            )
            suitedTemp = ClimateAndInjuryModel.stepBodyTemperatureKelvin(
                suitedTemp, 335.0, 1.0, PpeProtectionProfile.HEAT_SUIT,
            )
        }
        assertTrue(
            unprotectedTemp > ClimateAndInjuryModel.HYPERTHERMIA_THRESHOLD_KELVIN,
            "Unprotected player should overheat in 335 K, got $unprotectedTemp",
        )
        assertTrue(
            suitedTemp < ClimateAndInjuryModel.HYPERTHERMIA_THRESHOLD_KELVIN,
            "Heat suit should prevent hyperthermia, got $suitedTemp",
        )
    }

    @Test
    fun `8_2 uninsulated hot pipe above 60C burns while insulated pipe does not and anaerobic puncture causes tetanus without H2O2`() {
        val bareBurn = ClimateAndInjuryModel.contactBurnDamage(373.15, isInsulatedPipe = false)
        val insulatedBurn = ClimateAndInjuryModel.contactBurnDamage(373.15, isInsulatedPipe = true)
        assertTrue(bareBurn > 0.0)
        assertEquals(0.0, insulatedBurn)

        val alkaliBurn = ClimateAndInjuryModel.chemicalBurnDamage(ChemicalBurnMechanism.COLLIQUATIVE_SAPONIFICATION, 1.0)
        val acidBurn = ClimateAndInjuryModel.chemicalBurnDamage(ChemicalBurnMechanism.COAGULATION_NECROSIS, 1.0)
        assertTrue(alkaliBurn > acidBurn)

        val tetanus = ClimateAndInjuryModel.evaluatePunctureWound(
            isDeepAnaerobicPuncture = true,
            contaminatedWithSoilOrRust = true,
            elapsedHours = 30.0,
            irrigatedWithPeroxide = false,
        )
        val cleaned = ClimateAndInjuryModel.evaluatePunctureWound(
            isDeepAnaerobicPuncture = true,
            contaminatedWithSoilOrRust = true,
            elapsedHours = 30.0,
            irrigatedWithPeroxide = true,
        )
        assertEquals(WoundInfectionState.TETANUS_ACTIVE, tetanus)
        assertEquals(WoundInfectionState.CLEAN, cleaned)
        assertTrue(ClimateAndInjuryModel.isAutoclaveSterilized(394.15, 15.0))
    }

    @Test
    fun `8_3 lack of vitamin C accumulates scurvy and salting plus cold slow food spoilage`() {
        val tracker = NutritionTracker(initialVitaminCMilligrams = 50.0)
        tracker.advanceDays(10.0)
        assertTrue(NutritionalDeficiency.SCURVY in tracker.activeDeficiencies())

        val freshMeat = FoodComposition(proteinGrams = 25.0, fatGrams = 10.0, carbsGrams = 0.0, waterGrams = 65.0)
        val saltedMeat = freshMeat.withSalting(0.85)

        val unsaltedAfter24h = freshMeat.advanceSpoilage(24.0, 293.15)
        val saltedAfter24h = saltedMeat.advanceSpoilage(24.0, 293.15)
        assertTrue(
            saltedAfter24h.freshness > unsaltedAfter24h.freshness,
            "Salted food must spoil slower (${saltedAfter24h.freshness} > ${unsaltedAfter24h.freshness})",
        )

        val coldAfter24h = freshMeat.advanceSpoilage(24.0, 275.15)
        val hotAfter24h = freshMeat.advanceSpoilage(24.0, 310.15)
        assertTrue(coldAfter24h.freshness > unsaltedAfter24h.freshness)
        assertTrue(hotAfter24h.freshness < unsaltedAfter24h.freshness)
    }
}
