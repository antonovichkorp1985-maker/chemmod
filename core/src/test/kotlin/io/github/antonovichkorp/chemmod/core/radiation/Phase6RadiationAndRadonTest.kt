package io.github.antonovichkorp.chemmod.core.radiation

import io.github.antonovichkorp.chemmod.core.gas.GasCell
import io.github.antonovichkorp.chemmod.core.gas.GasField
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Phase6RadiationAndRadonTest {

    @Test
    fun `6_1 Th-232 chain has 11 radioactive rules and conserves A and Z everywhere`() {
        val data = IsotopeData.default()
        val network = data.network()
        val th232 = requireNotNull(data.find("Th", 232)).nuclide

        assertEquals(11, network.radioactiveRuleCountFrom(th232))
        val reached = network.branchFractionsFrom(th232)
        for (nuclide in reached.keys) {
            val scheme = network.scheme(nuclide)
            for (branch in scheme.branches) {
                assertEquals(
                    nuclide.atomicNumber + branch.mode.daughterAtomicNumberDelta,
                    branch.daughter.atomicNumber,
                    "Z not conserved for ${nuclide.displayName} -> ${branch.daughter.displayName}",
                )
                assertEquals(
                    nuclide.massNumber + branch.mode.daughterMassNumberDelta,
                    branch.daughter.massNumber,
                    "A not conserved for ${nuclide.displayName} -> ${branch.daughter.displayName}",
                )
            }
        }
    }

    @Test
    fun `6_1 half-life is read from data rather than hardcoded`() {
        val customJson = """
            {
              "schemaVersion": 1,
              "isotopes": [
                {"symbol":"Co","massNumber":60,"halfLifeSeconds":1000.0,"branches":[{"mode":"beta-","daughterSymbol":"Ni","daughterMassNumber":60,"fraction":1.0,"energyMeV":1.0}]},
                {"symbol":"Ni","massNumber":60}
              ]
            }
        """.trimIndent()
        val doubledJson = customJson.replace("1000.0", "2000.0")

        val net1 = IsotopeData.fromJson(ByteArrayInputStream(customJson.toByteArray())).network()
        val net2 = IsotopeData.fromJson(ByteArrayInputStream(doubledJson.toByteArray())).network()
        val co60 = Nuclide(27, 60, "Co")

        val act1 = net1.activityBecquerel(co60, 0.001)
        val act2 = net2.activityBecquerel(co60, 0.001)
        assertEquals(act1 / 2.0, act2, act1 * 1.0e-9)
    }

    @Test
    fun `6_2 secular equilibrium at 10 parent half-lives matches parent activity analytically`() {
        val data = IsotopeData.default()
        val network = data.network()
        val th232 = requireNotNull(data.find("Th", 232)).nuclide
        val parentHalfLife = requireNotNull(network.scheme(th232).halfLifeSeconds)

        val initialNuclei = 1.0e24
        val elapsed = 10.0 * parentHalfLife
        val activities = network.chainActivitiesAt(th232, initialNuclei, elapsed)
        val parentActivity = requireNotNull(activities[th232])
        assertTrue(parentActivity > 0.0)

        val expectedEquilibrium = network.secularEquilibriumActivityBecquerel(th232, parentActivity)
        assertEquals(expectedEquilibrium.keys, activities.keys)
        for ((nuclide, expectedBq) in expectedEquilibrium) {
            val actualBq = requireNotNull(activities[nuclide])
            val relError = abs(actualBq - expectedBq) / expectedBq
            assertTrue(
                relError < 1.0e-6,
                "Expected secular equilibrium for ${nuclide.displayName}: expected=$expectedBq, actual=$actualBq (relErr=$relError)",
            )
        }
    }

    @Test
    fun `6_3 dosimetry model applies thresholds and cuts inhalation dose with live respirator`() {
        val model = RadiationDoseModel.bundled()

        assertEquals(RadiationSicknessStage.NONE, model.stageForDose(0.0))
        assertEquals(RadiationSicknessStage.MILD, model.stageForDose(model.mildThresholdMicrosievert))
        assertEquals(RadiationSicknessStage.MODERATE, model.stageForDose(model.moderateThresholdMicrosievert))
        assertEquals(RadiationSicknessStage.SEVERE, model.stageForDose(model.severeThresholdMicrosievert))
        assertEquals(RadiationSicknessStage.CRITICAL, model.stageForDose(model.criticalThresholdMicrosievert))
        assertEquals(RadiationSicknessStage.LETHAL, model.stageForDose(model.lethalThresholdMicrosievert))

        val unprotected = model.doseIncrementMicrosievert(
            externalDoseRateMicrosievertPerHour = 10.0,
            inhalationDoseRateMicrosievertPerHour = 1000.0,
            elapsedSeconds = 3600.0,
            hasLiveRespiratorFilter = false,
        )
        val protectedDose = model.doseIncrementMicrosievert(
            externalDoseRateMicrosievertPerHour = 10.0,
            inhalationDoseRateMicrosievertPerHour = 1000.0,
            elapsedSeconds = 3600.0,
            hasLiveRespiratorFilter = true,
        )
        assertEquals(1010.0, unprotected, 1.0e-6)
        assertEquals(10.0 + 1000.0 * (1.0 - model.respiratorInhalationProtection), protectedDose, 1.0e-6)
        assertTrue(protectedDose < unprotected * 0.05)
    }

    @Test
    fun `6_4 alpha stops in paper, gamma follows exponential mu, beta yields bremsstrahlung in lead, neutrons moderate in water`() {
        val catalog = ShieldingMaterialCatalog.bundled()
        val paper = catalog.require("paper")
        val lead = catalog.require("lead")
        val polyethylene = catalog.require("polyethylene")
        val water = catalog.require("water")

        // Alpha stopped completely by 0.01 cm sheet of paper
        assertEquals(0.0, RadiationExposure.transmission(RadiationKind.ALPHA, listOf(ShieldingLayer(paper, 0.01))), 1.0e-12)

        // Gamma follows exact I = I0 * exp(-mu * x) with tabular mu
        val thicknessCm = 5.0
        val expectedGamma = exp(-lead.gammaLinearAttenuationPerCentimetre * thicknessCm)
        assertEquals(
            expectedGamma,
            RadiationExposure.transmission(RadiationKind.GAMMA, listOf(ShieldingLayer(lead, thicknessCm))),
            1.0e-12,
        )

        // Beta in heavy lead generates secondary bremsstrahlung gamma, whereas low-Z polyethylene does not
        val bremLead = RadiationExposure.bremsstrahlungGammaFraction(listOf(ShieldingLayer(lead, 1.0)))
        val bremPe = RadiationExposure.bremsstrahlungGammaFraction(listOf(ShieldingLayer(polyethylene, 1.0)))
        assertTrue(bremLead > 0.01, "Expected measurable bremsstrahlung in Pb, got $bremLead")
        assertEquals(0.0, bremPe, 1.0e-12)

        // Neutrons moderated by water experience stronger attenuation than unmoderated transmission
        val waterNeutronTrans = RadiationExposure.transmission(RadiationKind.NEUTRON, listOf(ShieldingLayer(water, 20.0)))
        val unmoderatedExp = exp(-water.neutronLinearAttenuationPerCentimetre * 20.0)
        assertTrue(
            waterNeutronTrans < unmoderatedExp,
            "Water moderation should enhance neutron capture ($waterNeutronTrans < $unmoderatedExp)",
        )
    }

    @Test
    fun `6_5 radon accumulates in unventilated mine cell and clears under ventilation`() {
        val unventilatedField = GasField()
        val ventilatedField = GasField()
        val mineCell = GasCell(0, -10, 0)

        var unventilatedConc = 0.0
        var ventilatedConc = 0.0
        repeat(60) {
            unventilatedConc = RadonEmanationModel.stepRadonCell(
                gasField = unventilatedField,
                cell = mineCell,
                emanationRateMolesPerSecond = 0.05,
                elapsedSeconds = 1.0,
                ventilationExtractionMolesPerSecond = 0.0,
            )
            ventilatedConc = RadonEmanationModel.stepRadonCell(
                gasField = ventilatedField,
                cell = mineCell,
                emanationRateMolesPerSecond = 0.05,
                elapsedSeconds = 1.0,
                ventilationExtractionMolesPerSecond = 0.25,
            )
        }

        assertTrue(unventilatedConc > 0.01, "Expected Rn-220 buildup in closed mine shaft, got $unventilatedConc")
        assertEquals(0.0, ventilatedConc, 1.0e-9, "Expected ventilation to prevent Rn-220 buildup")
    }

    @Test
    fun `6_7 contaminated surface carries dose until decontaminated`() {
        val dirty = SurfaceContamination("chemmod:thorium_232", removableActivityBecquerel = 5000.0, fixedActivityBecquerel = 1000.0)
        assertFalse(dirty.isClean)
        assertTrue(dirty.doseRateMicrosievertPerHour() > 0.0)

        val rinsed = dirty.decontaminate(DecontaminationMethod.WATER_RINSE)
        assertTrue(rinsed.totalActivityBecquerel < dirty.totalActivityBecquerel)
        assertFalse(rinsed.isClean)

        val cleaned = rinsed.decontaminate(DecontaminationMethod.DISASSEMBLY)
        assertTrue(cleaned.isClean)
        assertEquals(0.0, cleaned.doseRateMicrosievertPerHour(), 1.0e-12)
    }
}
