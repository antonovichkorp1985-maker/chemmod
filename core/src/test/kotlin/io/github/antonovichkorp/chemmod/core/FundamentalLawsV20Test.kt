package io.github.antonovichkorp.chemmod.core

import io.github.antonovichkorp.chemmod.core.chemistry.CombustionAndReactiveFlowEngine
import io.github.antonovichkorp.chemmod.core.chemistry.InterfacialCapillarityAndSurfactantEngine
import io.github.antonovichkorp.chemmod.core.physics.ContactWearAndFatigueEngine
import io.github.antonovichkorp.chemmod.core.physics.DielectricsAndVacuumElectronicsEngine
import io.github.antonovichkorp.chemmod.core.physics.MetrologyAndReliabilityEngine
import io.github.antonovichkorp.chemmod.core.physics.PorousMembraneAndGranularEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FundamentalLawsV20Test {

    @Test
    fun `interfacial wetting Young-Laplace capillary rise vs mercury depression, Langmuir-BET, and surfactant CMC`() {
        val waterInGlass = InterfacialCapillarityAndSurfactantEngine.evaluateWettingAndCapillarity(
            gammaSvNPerM = 0.075,
            gammaSlNPerM = 0.005,
            gammaLvNPerM = 0.0728,
            poreRadiusMeters = 0.0005,
            liquidDensityKgPerM3 = 1_000.0,
        )
        val mercuryInGlass = InterfacialCapillarityAndSurfactantEngine.evaluateWettingAndCapillarity(
            gammaSvNPerM = 0.075,
            gammaSlNPerM = 0.450,
            gammaLvNPerM = 0.486,
            poreRadiusMeters = 0.0005,
            liquidDensityKgPerM3 = 13_534.0,
        )
        assertTrue(waterInGlass.jurinCapillaryHeightMeters > 0.02, "Water rises in 0.5 mm glass tube")
        assertTrue(mercuryInGlass.jurinCapillaryHeightMeters < 0.0, "Mercury depresses in glass tube")
        assertEquals("HYDROPHOBIC_NON_WETTING", mercuryInGlass.wettingRegime)

        val soap = InterfacialCapillarityAndSurfactantEngine.evaluateAdsorptionAndSurfactant(
            gasPressurePa = 50_000.0,
            saturationPressurePa = 100_000.0,
            langmuirKPerPa = 1.0e-4,
            betConstantC = 10.0,
            surfactantConcMolPerL = 0.01,
            cmcMolPerL = 0.008,
        )
        assertTrue(soap.langmuirCoverageTheta > 0.8)
        assertTrue(soap.betRelativeUptake > 1.0)
        assertTrue(soap.micellesFormed)
        assertTrue(soap.emulsionOrFoamStabilized)
        assertTrue(soap.effectiveSurfaceTensionNPerM < 0.035)
    }

    @Test
    fun `porous Darcy-Ergun, seawater reverse osmosis, Stokes settling, fluidization, and Janssen silo`() {
        val seawaterRo = PorousMembraneAndGranularEngine.evaluatePorousAndMembrane(
            permeabilityM2 = 1.0e-11,
            fluidViscosityPaS = 0.001,
            fluidDensityKgPerM3 = 1_025.0,
            bedLengthMeters = 0.5,
            appliedPressureDropPa = 5.5e6, // 55 bar > ~29 bar seawater osmotic pressure
            particleDiameterMeters = 0.001,
            bedVoidFraction = 0.40,
            vanTHoffFactorI = 2.0,
            soluteMolarityMolPerL = 0.6,
            temperatureKelvin = 298.15,
        )
        assertTrue(seawaterRo.osmoticPressurePa in 2.5e6..3.3e6)
        assertTrue(seawaterRo.reverseOsmosisActive)
        assertTrue(seawaterRo.reverseOsmosisFluxMPerS > 0.0)
        assertTrue(seawaterRo.ergunPressureDropPa > 0.0)

        val bed = PorousMembraneAndGranularEngine.evaluateSettlingAndGranular(
            particleDiameterMeters = 0.0005,
            particleDensityKgPerM3 = 2_650.0,
            fluidDensityKgPerM3 = 1.2,
            fluidViscosityPaS = 1.8e-5,
            superficialGasVelocityMPerS = 0.5,
            hopperOutletDiameterMeters = 0.002, // < 5.5 * 0.5 mm -> arches/clogs!
        )
        assertTrue(bed.stokesSettlingVelocityMPerS > 0.0)
        assertTrue(bed.bedIsFluidized)
        assertTrue(bed.hopperArchingClogRisk)
        assertTrue(bed.janssenSiloBottomPressurePa > 0.0)
    }

    @Test
    fun `combustion adiabatic flame, Damkohler blowout, rich soot, and thermal Zeldovich NOx`() {
        val stoichFlame = CombustionAndReactiveFlowEngine.evaluateCombustion(
            actualFuelToOxidizerMassRatio = 0.058,
            stoichiometricFuelToOxidizerMassRatio = 0.058,
            fuelLowerHeatingValueJPerKg = 50.0e6,
            reactantTempKelvin = 300.0,
            meanProductCpJPerKgK = 1_200.0,
            flowResidenceTimeSeconds = 0.02,
            chemicalReactionTimeSeconds = 0.001,
            kolmogorovTurbulenceTimeSeconds = 0.002,
        )
        val blowout = CombustionAndReactiveFlowEngine.evaluateCombustion(
            actualFuelToOxidizerMassRatio = 0.058,
            stoichiometricFuelToOxidizerMassRatio = 0.058,
            fuelLowerHeatingValueJPerKg = 50.0e6,
            reactantTempKelvin = 300.0,
            meanProductCpJPerKgK = 1_200.0,
            flowResidenceTimeSeconds = 0.0002, // Da = 0.2 < 0.5 -> blowout!
            chemicalReactionTimeSeconds = 0.001,
            kolmogorovTurbulenceTimeSeconds = 0.002,
        )
        val richSoot = CombustionAndReactiveFlowEngine.evaluateCombustion(
            actualFuelToOxidizerMassRatio = 0.09,
            stoichiometricFuelToOxidizerMassRatio = 0.058,
            fuelLowerHeatingValueJPerKg = 50.0e6,
            reactantTempKelvin = 300.0,
            meanProductCpJPerKgK = 1_200.0,
            flowResidenceTimeSeconds = 0.02,
            chemicalReactionTimeSeconds = 0.001,
            kolmogorovTurbulenceTimeSeconds = 0.002,
        )
        assertTrue(stoichFlame.adiabaticFlameTempKelvin > 2_000.0)
        assertTrue(stoichFlame.thermalZeldovichNoxRelativeRate > 1.0)
        assertFalse(stoichFlame.sootFormationActive)
        assertEquals("BLOWOUT_EXTINCTION", blowout.flameRegime)
        assertTrue(richSoot.sootFormationActive)
    }

    @Test
    fun `Hertz contact, Archard wear, Basquin-Miner fatigue, and Paris crack growth`() {
        val bearing = ContactWearAndFatigueEngine.evaluateHertzContactAndWear(
            normalForceNewtons = 1_000.0,
            radius1Meters = 0.01,
            radius2Meters = 0.05,
            youngsModulus1Pa = 210.0e9,
            poisson1 = 0.3,
            youngsModulus2Pa = 210.0e9,
            poisson2 = 0.3,
            slidingDistanceMeters = 10_000.0,
            softerSurfaceHardnessPa = 5.0e9,
        )
        assertTrue(bearing.maxContactPressurePa > 1.0e9)
        assertTrue(bearing.archardWearVolumeM3 > 0.0)

        val fatigue = ContactWearAndFatigueEngine.evaluateFatigueAndParisCrack(
            stressAmplitudePa = 300.0e6,
            enduranceLimitPa = 180.0e6,
            referenceStressAt1e6CyclesPa = 250.0e6,
            appliedCycles = 300_000.0,
            priorMinerDamage = 0.5,
        )
        assertTrue(fatigue.fatigueFailurePredicted)
        assertTrue(fatigue.parisCrackGrowthPerCycleMeters > 0.0)
    }

    @Test
    fun `dielectric breakdown and Richardson-Dushman vs Child-Langmuir vacuum diode`() {
        val cap = DielectricsAndVacuumElectronicsEngine.evaluateDielectricAndEsd(
            voltageVolts = 10_000.0,
            plateAreaM2 = 0.01,
            thicknessMeters = 0.0002,
            relativePermittivityEpsR = 4.5,
            dielectricStrengthVPerM = 20.0e6,
        )
        assertTrue(cap.dielectricBreaksDown)
        assertTrue(cap.storedEnergyJoules > 0.0)

        val spaceChargeLimited = DielectricsAndVacuumElectronicsEngine.evaluateVacuumDiode(
            cathodeTempKelvin = 2_400.0, // hot tungsten cathode
            cathodeWorkFunctionEv = 2.6, // thoriated tungsten
            anodeVoltageVolts = 50.0,
            cathodeAnodeGapMeters = 0.005,
        )
        val tempLimited = DielectricsAndVacuumElectronicsEngine.evaluateVacuumDiode(
            cathodeTempKelvin = 1_800.0,
            cathodeWorkFunctionEv = 4.5, // pure tungsten
            anodeVoltageVolts = 1_000.0,
            cathodeAnodeGapMeters = 0.005,
        )
        assertEquals("SPACE_CHARGE_LIMITED_CHILD_LANGMUIR", spaceChargeLimited.operatingRegime)
        assertEquals("TEMPERATURE_LIMITED_SATURATION", tempLimited.operatingRegime)
    }

    @Test
    fun `GUM sensor uncertainty lag-saturation and Weibull reliability series vs parallel`() {
        val reading = MetrologyAndReliabilityEngine.evaluateSensorReading(
            trueValue = 100.0,
            previousIndicatedValue = 0.0,
            dtSeconds = 1.0,
            sensorTimeConstantSeconds = 1.0,
            systematicBias = 0.5,
            thermalDriftPerK = 0.02,
            tempDeltaFromCalibrationK = 10.0,
            hysteresisHalfBand = 0.1,
            minRange = 0.0,
            maxRange = 200.0,
            typeARepeatabilityStd = 0.3,
            typeBCalibrationStd = 0.4,
            quantizationResolutionStep = 0.1,
        )
        assertFalse(reading.isSaturated)
        assertTrue(reading.indicatedValue in 60.0..66.0)
        assertTrue(reading.expandedUncertainty95 > 0.9)

        val wearout = MetrologyAndReliabilityEngine.evaluateWeibullReliability(
            operatingHours = 5_000.0,
            scaleLifeEtaHours = 10_000.0,
            shapeBeta = 2.5,
            componentCountN = 2,
        )
        assertEquals("WEAR_OUT_AGING", wearout.lifecyclePhase)
        assertTrue(wearout.parallelRedundantReliability > wearout.reliabilityAtTime)
        assertTrue(wearout.seriesSystemReliability < wearout.reliabilityAtTime)
    }
}
