package io.github.antonovichkorp.chemmod.core

import io.github.antonovichkorp.chemmod.core.chemistry.CombustionAndReactiveFlowEngine
import io.github.antonovichkorp.chemmod.core.chemistry.InterfacialCapillarityAndSurfactantEngine
import io.github.antonovichkorp.chemmod.core.chemistry.PrecipitateAndGasColorModel
import io.github.antonovichkorp.chemmod.core.gas.BlastShockwaveModel
import io.github.antonovichkorp.chemmod.core.physics.ContactWearAndFatigueEngine
import io.github.antonovichkorp.chemmod.core.physics.DielectricsAndVacuumElectronicsEngine
import io.github.antonovichkorp.chemmod.core.physics.EddyCurrentAndElectricalBreakdownEngine
import io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine
import io.github.antonovichkorp.chemmod.core.physics.EngineTribologyHydraulicsAndGeomechanicsEngine
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine
import io.github.antonovichkorp.chemmod.core.physics.MetrologyAndReliabilityEngine
import io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine
import io.github.antonovichkorp.chemmod.core.physics.PhotonicsAndSemiconductorDeviceEngine
import io.github.antonovichkorp.chemmod.core.physics.PorousMembraneAndGranularEngine
import io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine
import io.github.antonovichkorp.chemmod.core.physics.SolidStateAllotropyAndCryoVacuumEngine
import io.github.antonovichkorp.chemmod.core.physics.SuperconductivityAndPlasmaEngine
import io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine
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

    @Test
    fun `v2_1 laws Zener, wafer yield, lightning fractal, Harley V-twin, Scheil silicon, EUV Bragg, laser shadow, NIF Q, and Cherenkov`() {
        val zener3v3 = PhotonicsAndSemiconductorDeviceEngine.evaluateZenerBreakdown(12.0, 3.3, 470.0)
        val avalanche12v = PhotonicsAndSemiconductorDeviceEngine.evaluateZenerBreakdown(24.0, 12.0, 470.0)
        assertEquals("ZENER_TUNNELING", zener3v3.mechanism)
        assertTrue(zener3v3.tempCoeffMvPerK < 0.0)
        assertEquals("AVALANCHE_MULTIPLICATION", avalanche12v.mechanism)
        assertTrue(avalanche12v.tempCoeffMvPerK > 0.0)

        val wafer = PhotonicsAndSemiconductorDeviceEngine.evaluateWaferYieldAndMemoryWall(460.0, 0.08)
        assertTrue(wafer.poissonDieYield < 1.0e-10, "Monolithic 460 cm2 wafer has ~0 Poisson yield without redundancy")
        assertTrue(wafer.redundantWaferScaleYield > 0.5)
        assertTrue(wafer.offChipEnergyPenaltyFactor >= 20.0)

        val lightning = EddyCurrentAndElectricalBreakdownEngine.evaluateLightningLeaderAndStroke(1.0e8, 2_000.0)
        assertTrue(lightning.fractalDimensionD in 1.5..1.85)
        assertTrue(lightning.expectedBranchCount >= 5)
        assertTrue(lightning.returnStrokePeakCurrentAmps >= 20_000.0)

        val (int1, int2, potato) = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateVTwinFiringCadence(45.0)
        assertEquals(315.0, int1)
        assertEquals(405.0, int2)
        assertTrue(potato)

        val refinedSi = SolidStateAllotropyAndCryoVacuumEngine.evaluateZoneRefiningSegregation(1.0e-4, 0.05, 0.2, zonePasses = 4)
        assertTrue(refinedSi < 1.0e-8, "4 zone-refining passes purify silicon past 8N")

        val euvMirror = WaveOpticsAndLaserEngine.evaluateBraggMultilayerMirror(6.9, kotlin.math.PI / 2.0, 40)
        assertTrue(euvMirror.braggWavelengthNm in 13.0..14.0)
        assertTrue(euvMirror.peakReflectivity in 0.60..0.73)
        assertTrue(euvMirror.vacuumRequiredForEuv)

        val shadow = WaveOpticsAndLaserEngine.evaluateExcitedStateLaserShadow(1.0e-24, 2.0e-23, 1.5e25, 0.4, 0.01)
        assertTrue(shadow.castsLaserShadow)
        assertTrue(shadow.probeTransmissionWithPumpOn < shadow.probeTransmissionWithPumpOff)

        val nif = NuclearPhysicsEngine.evaluateFusionGainAndBremsstrahlung(3.15e6, 2.05e6, 0.008, 0.4, 1.0e31, 10.0)
        assertTrue(nif.targetScientificQ > 1.5)
        assertFalse(nif.netElectricityPositive, "NIF wall-plug Q is still << 1 despite target Q > 1.5")

        val cherenkovWater = NuclearPhysicsEngine.evaluateCherenkovRadiation(0.95, 1.333)
        assertTrue(cherenkovWater.emitsCherenkovRadiation)
        assertTrue(cherenkovWater.cherenkovConeAngleDeg in 35.0..42.0)
        assertFalse(NuclearPhysicsEngine.evaluateCherenkovRadiation(0.50, 1.333).emitsCherenkovRadiation)
    }

    @Test
    fun `atomic emission flame test colors for metal salts without substance tables`() {
        val na = LuminescenceEngine.evaluateFlameTest(Molecule.fromSMILESlike("[Na+].[Cl-]"))!!
        val k = LuminescenceEngine.evaluateFlameTest(Molecule.fromSMILESlike("[K+].[Cl-]"))!!
        val cu = LuminescenceEngine.evaluateFlameTest(Molecule.fromSMILESlike("[Cu+2].[Cl-].[Cl-]"))!!
        val ba = LuminescenceEngine.evaluateFlameTest(Molecule.fromSMILESlike("[Ba+2].[Cl-].[Cl-]"))!!
        val li = LuminescenceEngine.evaluateFlameTest(Molecule.fromSMILESlike("[Li+].[Cl-]"))!!
        assertEquals("Golden Yellow", na.colorName)
        assertEquals("Lilac Violet", k.colorName)
        assertEquals("Blue-Green", cu.colorName)
        assertEquals("Apple Green", ba.colorName)
        assertEquals("Crimson Red", li.colorName)
        assertTrue(na.wavelengthNm in 585.0..595.0)
        assertEquals(null, LuminescenceEngine.evaluateFlameTest(Molecule.fromSMILESlike("O")))
    }

    @Test
    fun `Taylor-von Neumann-Sedov strong blast wave scaling and inverse yield estimation`() {
        // Trinity-scale blast (~8.4e13 J = 20 kt TNT) at t = 0.016 s in air (rho0 = 1.225 kg/m^3) -> R ~ 110 m
        val trinity = BlastShockwaveModel.evaluateSedovTaylorBlast(8.4e13, 1.225, 0.016, 1.4)
        assertTrue(trinity.shockRadiusMeters in 95.0..125.0, "Expected ~110 m, got ${trinity.shockRadiusMeters}")
        assertTrue(trinity.postShockDensityKgPerM3 > 7.0)
        val recoveredE = BlastShockwaveModel.estimateEnergyFromSedovRadius(trinity.shockRadiusMeters, 1.225, 0.016, 1.4)
        assertTrue(kotlin.math.abs(recoveredE - 8.4e13) / 8.4e13 < 1.0e-6)
    }

    @Test
    fun `v2_2 deep laws TIS roughness, immersion NA, anomalous dispersion, HHG attosecond, RTI alpha-heating, streak camera, and ionocraft`() {
        val euvSmooth = WaveOpticsAndLaserEngine.evaluateSurfaceRoughnessTisAndImmersion(13.5, 0.1, 0.0, 1.44, 1.2)
        val euvRough = WaveOpticsAndLaserEngine.evaluateSurfaceRoughnessTisAndImmersion(13.5, 1.5, 0.0, 1.44, 1.2)
        assertTrue(euvSmooth.specularRetentionFraction > 0.98)
        assertTrue(euvRough.totalIntegratedScatterFraction > 0.80, "1.5 nm roughness ruins 13.5 nm EUV mirror")
        assertTrue(euvSmooth.immersionNumericalAperture > 1.3)

        val anomalous = WaveOpticsAndLaserEngine.evaluateDispersionAndVelocities(1.0, -1.5)
        assertTrue(anomalous.anomalousDispersion)
        assertTrue(anomalous.apparentSuperluminalGroupPeak)
        assertEquals(299_792_458.0, anomalous.signalFrontSpeedLimitMPerS)

        val hhg = WaveOpticsAndLaserEngine.evaluateAttosecondHhg(1.0e-16, 21.56, 3.0e14, 0.8)
        assertTrue(hhg.hhgCutoffPhotonEnergyEv > 50.0)
        assertTrue(hhg.canSupportAttosecondPulse)

        val nifCore = NuclearPhysicsEngine.evaluateIcfImplosionAndAlphaHeating(
            heavyDensityKgPerM3 = 1_000.0,
            lightDensityKgPerM3 = 100.0,
            implosionAccelerationMPerS2 = 1.0e14,
            perturbationWavelengthMeters = 1.0e-5,
            absorbedIntensityWPerCm2 = 5.0e14,
            hotspotDensityGPerCm3 = 100.0,
            hotspotRadiusCm = 0.0035, // rho*R = 0.35 g/cm^2 >= 0.30!
            hotspotTempKeV = 5.5,
        )
        assertTrue(nifCore.rayleighTaylorGrowthRatePerSec > 1.0e9)
        assertTrue(nifCore.alphaSelfHeatingBootstrapIgnition)

        val streak = DielectricsAndVacuumElectronicsEngine.evaluateStreakDeflectionAndApparentSpeed(
            deflectionFieldVPerM = 5.0e5,
            plateLengthMeters = 0.05,
            electronSpeedMPerS = 5.0e7,
            sweepSpeedMPerS = 1.0e8,
            spatialPixelPitchMeters = 1.0e-5,
            emitterBetaOverC = 0.98,
            viewingAngleRad = 0.2,
        )
        assertTrue(streak.electronDeflectionMeters > 0.0)
        assertTrue(streak.appearsSuperluminal)

        val ionAir = DielectricsAndVacuumElectronicsEngine.evaluateIonocraftAndElectret(0.002, 0.03, 101_325.0)
        val ionVac = DielectricsAndVacuumElectronicsEngine.evaluateIonocraftAndElectret(0.002, 0.03, 1.0e-4)
        assertTrue(ionAir.ehdIonicWindThrustNewtons > 0.1)
        assertEquals(0.0, ionVac.ehdIonicWindThrustNewtons)
        assertEquals(0.0, ionVac.vacuumPropellantlessThrustNewtons)

        // Casimir effect: attractive vacuum fluctuation pressure (~ -130 kPa at 10 nm, ~ -0.013 Pa at 1 um)
        val p10nm = QuantumPhysicsEngine.casimirPressurePa(10.0e-9)
        val p100nm = QuantumPhysicsEngine.casimirPressurePa(100.0e-9)
        assertTrue(p10nm < -100_000.0 && p10nm > -150_000.0, "Casimir at 10 nm should be ~ -130 kPa, got $p10nm")
        assertTrue(kotlin.math.abs(p10nm / p100nm - 10_000.0) < 1.0, "Casimir scales strictly as 1/d^4")

        // Liquid O2 (90 K): colorless as gas, pale blue as liquid (cooperative dimer absorption) + strong Curie paramagnetism
        val o2 = Molecule.fromSMILESlike("O=O")
        assertEquals(null, PrecipitateAndGasColorModel.gasPlumeRgb(o2))
        assertEquals(0x60A5FA, PrecipitateAndGasColorModel.condensedLiquidRgb(o2))
        val chiLox = ElectromagnetismMaterialEngine.curieParamagneticSusceptibility(2, 2.15e28, 90.2)
        val chiGasO2 = ElectromagnetismMaterialEngine.curieParamagneticSusceptibility(2, 2.45e25, 298.15)
        assertTrue(chiLox > 0.002 && chiLox < 0.006, "Liquid O2 chi should be ~3.5e-3, got $chiLox")
        assertTrue(chiLox > chiGasO2 * 2_000.0)
    }

    @Test
    fun `custom CPU architecture physics (x86 vs RISC-V vs reversible ternary) and contact material transfer (writing, scratching, footprints)`() {
        val x86Like = PhotonicsAndSemiconductorDeviceEngine.evaluateProcessorArchitecture(
            temperatureKelvin = 330.0,
            variableLengthInstructionSpanBytes = 15,
            architecturalRegisterCount = 16,
            pipelineStages = 19,
        )
        val riscVLike = PhotonicsAndSemiconductorDeviceEngine.evaluateProcessorArchitecture(
            temperatureKelvin = 330.0,
            variableLengthInstructionSpanBytes = 1,
            architecturalRegisterCount = 31,
            pipelineStages = 10,
        )
        val customReversibleTernary = PhotonicsAndSemiconductorDeviceEngine.evaluateProcessorArchitecture(
            temperatureKelvin = 330.0,
            variableLengthInstructionSpanBytes = 1,
            architecturalRegisterCount = 64,
            pipelineStages = 8,
            reversibleLogic = true,
            radixBase = 3,
        )
        assertTrue(x86Like.decoderAreaOverheadFactor > riscVLike.decoderAreaOverheadFactor * 2.0)
        assertTrue(riscVLike.gopsPerWatt > x86Like.gopsPerWatt * 2.0)
        assertTrue(customReversibleTernary.gopsPerWatt > riscVLike.gopsPerWatt * 4.0)
        assertEquals(0.0, customReversibleTernary.landauerMinBitEnergyJoules)
        assertTrue(riscVLike.landauerMinBitEnergyJoules > 2.0e-21)

        val pencil = ContactWearAndFatigueEngine.evaluateContactMaterialTransfer(
            toolMohsHardness = 1.5, // graphite
            substrateMohsHardness = 3.0, // fibrous paper/slate
            toolDensityKgPerM3 = 2_260.0,
            normalForceNewtons = 2.0,
            strokeLengthMeters = 0.25,
        )
        val diamond = ContactWearAndFatigueEngine.evaluateContactMaterialTransfer(
            toolMohsHardness = 10.0,
            substrateMohsHardness = 5.5, // glass
            toolDensityKgPerM3 = 3_510.0,
            normalForceNewtons = 3.0,
            strokeLengthMeters = 0.1,
        )
        val marker = ContactWearAndFatigueEngine.evaluateContactMaterialTransfer(
            toolMohsHardness = 1.0,
            substrateMohsHardness = 5.5,
            toolDensityKgPerM3 = 1_000.0,
            normalForceNewtons = 0.5,
            strokeLengthMeters = 0.2,
            isLiquidInkWetting = true,
            wettingContactAngleDeg = 25.0,
        )
        assertEquals("ADHESIVE_WRITING_TRANSFER", pencil.transferMode)
        assertTrue(pencil.leavesVisibleMark)
        assertEquals("ABRASIVE_SCRATCH_ENGRAVING", diamond.transferMode)
        assertTrue(diamond.scratchesSubstrate)
        assertEquals("LIQUID_WETTING_MARK", marker.transferMode)
        assertTrue(marker.leavesVisibleMark)

        val step1 = ContactWearAndFatigueEngine.evaluateFootprintStepDecay(2.0, 1)
        val step12 = ContactWearAndFatigueEngine.evaluateFootprintStepDecay(2.0, 12)
        assertTrue(step1.footprintVisible)
        assertFalse(step12.footprintVisible)
        assertTrue(step1.depositedMassGrams > step12.depositedMassGrams * 20.0)
    }

    @Test
    fun `SLAC RF linac + LCLS magnetic undulator + SASE X-ray FEL microbunching`() {
        // SLAC LCLS-like: 1 km linac @ 14 MV/m -> ~14 GeV (gamma ~27,400), 3 cm / 1.25 T undulator, 100 m long
        val lcls = NuclearPhysicsEngine.evaluateRfLinacAndUndulatorFel(
            linacLengthMeters = 1_000.0,
            acceleratingGradientMvPerMeter = 14.0,
            synchronousPhaseRad = 0.0,
            undulatorPeriodMeters = 0.03,
            undulatorPeakFieldTesla = 1.25,
            undulatorTotalLengthMeters = 100.0,
            pierceFelParameterRho = 5.0e-4,
        )
        assertTrue(lcls.finalBeamEnergyGeV in 13.5..14.5)
        assertTrue(lcls.undulatorParameterK in 3.0..4.0)
        assertTrue(lcls.felWavelengthNm in 0.10..0.25, "Expected ~0.15 nm hard X-ray, got ${lcls.felWavelengthNm} nm")
        assertTrue(lcls.felPhotonEnergyKeV in 5.0..12.0)
        assertTrue(lcls.saseMicrobunchingSaturated)
        assertTrue(lcls.coherentBrillianceBoostFactor > 1.0e6)

        // Heart biomagnetic dipole (~5e-7 A*m^2): ~100 pT at 10 cm (detectable), ~1e-19 T at 1 km (impossible!)
        val heartClose = QuantumPhysicsEngine.evaluateNvDiamondMagnetometryAndDipole(5.0e-7, 0.10)
        val heart1Km = QuantumPhysicsEngine.evaluateNvDiamondMagnetometryAndDipole(5.0e-7, 1_000.0)
        assertTrue(heartClose.detectableAboveNoise)
        assertFalse(heart1Km.detectableAboveNoise)
        assertTrue(heartClose.nvZeemanSplittingHz > 1.0)

        // DC SQUID Josephson interference: at Phi = 0.5 Phi_0, critical current drops to 0!
        val halfFluxField = (0.5 * SuperconductivityAndPlasmaEngine.MAGNETIC_FLUX_QUANTUM_WB) / 1.0e-6
        val (quanta, icMin) = SuperconductivityAndPlasmaEngine.evaluateSquidJosephson(halfFluxField, 1.0e-6, 1.0e-5)
        assertTrue(kotlin.math.abs(quanta - 0.5) < 1.0e-6)
        assertTrue(icMin < 1.0e-12)

        // Planar vs FinFET vs GAA @ 12 nm gate + 8 cm^2 monolith vs 4-chiplet CoWoS
        val planar = PhotonicsAndSemiconductorDeviceEngine.evaluateTransistorGateElectrostaticsAndChiplets(12.0, 6.0, 1.0, 1, 8.0, 4, 0.25)
        val gaa = PhotonicsAndSemiconductorDeviceEngine.evaluateTransistorGateElectrostaticsAndChiplets(12.0, 6.0, 1.0, 4, 8.0, 4, 0.25)
        assertTrue(planar.shortChannelDiblSevere)
        assertFalse(gaa.shortChannelDiblSevere)
        assertTrue(gaa.subthresholdSwingMvPerDec < planar.subthresholdSwingMvPerDec)
        assertTrue(gaa.chipletYieldAdvantageFactor > 3.0)
    }

    @Test
    fun `v2_4 laws radiation pressure, Kibble balance, enclosed 6kV arc pressure, fiber-PFAS persistence, power-law, and single-crystal turbine cooling`() {
        val mirrorForce = WaveOpticsAndLaserEngine.radiationPressureForceNewtons(1.0, 1.0)
        val absorberForce = WaveOpticsAndLaserEngine.radiationPressureForceNewtons(1.0, 0.0)
        assertTrue(kotlin.math.abs(mirrorForce / absorberForce - 2.0) < 1.0e-6)
        assertTrue(absorberForce in 3.3e-9..3.4e-9)

        val massKg = MetrologyAndReliabilityEngine.kibbleBalanceMassKg(1.0, 0.980665, 0.1, 9.80665)
        assertTrue(kotlin.math.abs(massKg - 1.0) < 1.0e-6)

        val cabinetDp = EddyCurrentAndElectricalBreakdownEngine.evaluateEnclosedArcPressurePa(1_000_000.0, 0.2, 1.0)
        assertTrue(cabinetDp > 30_000.0, "1 MW 0.2 s arc in 1 m^3 cabinet produces >30 kPa blast pressure")

        val (asbestosHazard, pfasFlag) = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateFiberAndPfasPersistence(15.0, 0.5, Molecule.fromSMILESlike("FC(F)(F)C(F)(F)F").graph)
        assertTrue(asbestosHazard)
        assertTrue(pfasFlag)

        assertTrue(PorousMembraneAndGranularEngine.powerLawExceedanceProbability(100.0, 1.0, 1.5) in 0.09..0.11)

        val blade = io.github.antonovichkorp.chemmod.core.physics.SupersonicAerothermodynamicsEngine
            .evaluateTurbineBladeThermalSurvival(
                hotGasTempKelvin = 1_773.15, // 1500 C gas
                coolantAirTempKelvin = 873.15, // 600 C compressor bleed air
                alloyMeltingPointKelvin = 1_523.15, // 1250 C Ni-superalloy melt
                filmCoolingEffectiveness = 0.45,
                tbcTempDropKelvin = 140.0,
                isSingleCrystal = true,
            )
        assertTrue(blade.survivesAboveMeltingGas, "Film-cooled TBC single-crystal blade survives 1500 C gas!")
        assertTrue(blade.relativeCreepLifeMultiplier > 10.0)
    }
}
