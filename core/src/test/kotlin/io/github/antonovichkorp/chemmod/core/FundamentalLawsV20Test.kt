package io.github.antonovichkorp.chemmod.core

import io.github.antonovichkorp.chemmod.core.chemistry.CombustionAndReactiveFlowEngine
import io.github.antonovichkorp.chemmod.core.chemistry.InterfacialCapillarityAndSurfactantEngine
import io.github.antonovichkorp.chemmod.core.chemistry.PrecipitateAndGasColorModel
import io.github.antonovichkorp.chemmod.core.chemistry.SolidStateBatteryAndElectroplatingEngine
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

    @Test
    fun `van der Waals London-Keesom-Debye Lennard-Jones and Hamaker adhesion plus battery ion intercalation`() {
        // Nonpolar argon dimer (alpha = 1.64 A^3, I = 15.76 eV, sigma = 3.40 A): pure London dispersion, zero Keesom/Debye
        val arEquil = SolidStateAllotropyAndCryoVacuumEngine.evaluateVanDerWaalsInteraction(
            polarizability1CubicAngstroms = 1.64,
            polarizability2CubicAngstroms = 1.64,
            ionizationEnergy1Ev = 15.76,
            ionizationEnergy2Ev = 15.76,
            separationAngstroms = 3.40 * Math.pow(2.0, 1.0 / 6.0),
            collisionDiameterSigmaAngstroms = 3.40,
            hamakerConstantJoules = 2.6e-19,
            macroscopicGapNm = 0.335,
        )
        assertEquals(0.0, arEquil.keesomDipoleEnergyEv)
        assertEquals(0.0, arEquil.debyeInductionEnergyEv)
        assertTrue(arEquil.londonDispersionEnergyEv < 0.0)
        assertTrue(kotlin.math.abs(arEquil.intermolecularForcePiconewtons) < 1.0e-6, "Force is zero at r_min")
        assertTrue(arEquil.hamakerAdhesionPressurePa < -1.0e8, "Graphite interlayer vdW pressure is hundreds of MPa")
        assertTrue(arEquil.interlayerCleavageEnergyJPerM2 in 0.04..0.10)

        // Polar water dimer (mu = 1.85 D) has strong Keesom + Debye in addition to London
        val waterVdw = SolidStateAllotropyAndCryoVacuumEngine.evaluateVanDerWaalsInteraction(
            polarizability1CubicAngstroms = 1.45,
            polarizability2CubicAngstroms = 1.45,
            ionizationEnergy1Ev = 12.62,
            ionizationEnergy2Ev = 12.62,
            separationAngstroms = 3.0,
            collisionDiameterSigmaAngstroms = 2.65,
            dipole1Debye = 1.85,
            dipole2Debye = 1.85,
        )
        assertTrue(waterVdw.keesomDipoleEnergyEv < waterVdw.londonDispersionEnergyEv)
        assertTrue(waterVdw.debyeInductionEnergyEv < 0.0)

        // Graphite Li+ intercalation (LiC6): d0 = 0.335 nm -> ~0.370 nm (+10.4%), Stage I, flat plateau, safe at 0.5C
        val liGraphiteSlow = SolidStateBatteryAndElectroplatingEngine.evaluateIntercalation(
            occupancyFractionX = 0.85,
            standardPotentialVolts = 0.12,
            interactionParameterJPerMol = -12_000.0,
            hostInterlayerSpacingNm = 0.335,
            guestIonDiameterNm = 0.152,
            particleRadiusMicrons = 10.0,
            solidDiffusivityCm2PerSec = 1.0e-9,
            cRatePerHour = 0.5,
            seiPassivated = true,
        )
        assertEquals("STAGE_I_FULL", liGraphiteSlow.stagingPhase)
        assertEquals(0.12, liGraphiteSlow.equilibriumPotentialVolts, 1.0e-6)
        assertTrue(liGraphiteSlow.cAxisExpansionFraction in 0.07..0.12, "Expected ~9% expansion, got ${liGraphiteSlow.cAxisExpansionFraction}")
        assertFalse(liGraphiteSlow.metalPlatingRisk)
        assertFalse(liGraphiteSlow.solventCoIntercalationExfoliation)

        // Fast-charging (10C) large particle -> surface saturates -> metallic Li plating risk!
        val liGraphiteFast = SolidStateBatteryAndElectroplatingEngine.evaluateIntercalation(
            occupancyFractionX = 0.60,
            standardPotentialVolts = 0.12,
            particleRadiusMicrons = 20.0,
            solidDiffusivityCm2PerSec = 1.0e-10,
            cRatePerHour = 10.0,
            seiPassivated = true,
        )
        assertTrue(liGraphiteFast.metalPlatingRisk)

        // Unpassivated graphite (no SEI) -> solvent co-intercalation exfoliates the van der Waals layers!
        val liGraphiteNoSei = SolidStateBatteryAndElectroplatingEngine.evaluateIntercalation(
            occupancyFractionX = 0.50,
            standardPotentialVolts = 0.12,
            seiPassivated = false,
            solvatedIonDiameterNm = 0.70,
        )
        assertTrue(liGraphiteNoSei.solventCoIntercalationExfoliation)
        assertTrue(liGraphiteNoSei.cAxisExpansionFraction > 0.50)
    }

    @Test
    fun `first-principles atmospheric metal oxidation oxide vs peroxide vs superoxide mixtures and Pilling-Bedworth passivation`() {
        val liAir = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Li]"), 298.15, 21_200.0, 0.5)!!
        assertTrue(liAir.normalOxideFraction > 0.80)
        assertTrue(liAir.nitrideMinorFraction > 0.0)
        assertFalse(liAir.passivatingOxideFilm)
        assertFalse(liAir.pyrophoricInAir)

        val naRoom = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Na]"), 298.15, 21_200.0, 0.5)!!
        val naHot = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Na]"), 600.0, 21_200.0, 0.5)!!
        assertTrue(naRoom.normalOxideFraction > naRoom.peroxideFraction, "Room-T Na favors Na2O + minor Na2O2")
        assertTrue(naHot.peroxideFraction > naHot.normalOxideFraction, "Burning Na favors Na2O2 + Na2O mixture")
        assertEquals(2, naHot.productMixture.size)

        val kAir = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[K]"), 298.15, 21_200.0, 0.5)!!
        val csAir = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Cs]"), 298.15, 21_200.0, 0.5)!!
        assertTrue(kAir.superoxideFraction > 0.5)
        assertTrue(kAir.peroxideFraction > 0.1)
        assertFalse(kAir.pyrophoricInAir)
        assertTrue(csAir.pyrophoricInAir)

        val alAir = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Al]"), 298.15, 21_200.0, 0.5)!!
        assertTrue(alAir.passivatingOxideFilm, "Al forms dense self-passivating Al2O3 (1 <= R_PB <= 2)")

        assertEquals(null, io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Au]"), 298.15, 21_200.0, 0.5))
        assertEquals(null, io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
            .reactMetalWithAir(Molecule.fromSMILESlike("[Na]"), 298.15, 0.0, 0.0))

        // Vessel impact shatter (Griffith/Hertz): borosilicate glass breaks on stone at 5.5 m/s, survives on soft grass/water;
        // quartz is tougher than borosilicate; PTFE and steel never shatter on drop!
        val glassStoneHard = io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine
            .evaluateImpactShatter(io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial.BOROSILICATE_GLASS, 5.5, 1.0, 1.5)
        val glassGrassSoft = io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine
            .evaluateImpactShatter(io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial.BOROSILICATE_GLASS, 5.5, 0.2, 1.5)
        val quartzStone = io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine
            .evaluateImpactShatter(io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial.QUARTZ, 5.5, 1.0, 1.5)
        val steelStone = io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine
            .evaluateImpactShatter(io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial.STAINLESS_STEEL, 30.0, 1.0, 1.5)
        assertTrue(glassStoneHard.shatters)
        assertFalse(glassGrassSoft.shatters)
        assertFalse(quartzStone.shatters)
        assertFalse(steelStone.shatters)
    }

    @Test
    fun `conductive polymer doping polyacetylene Peierls transition and Goodenough battery stability window`() {
        // trans-Polyacetylene (-CH-)_n: M_monomer = 13.02 g/mol, rho = 0.50 g/cm^3, E_g = 1.5 eV
        val undopedPa = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateConductivePolymerDoping(1_000, 13.02, 0.50, 0.0)
        val dopedPa = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateConductivePolymerDoping(1_000, 13.02, 0.50, 0.10)
        val airExposedPa = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateConductivePolymerDoping(1_000, 13.02, 0.50, 0.10, exposedToAirO2 = true)
        assertFalse(undopedPa.isMetallicRegime)
        assertTrue(dopedPa.isMetallicRegime)
        assertTrue(dopedPa.conductivitySPerCm > undopedPa.conductivitySPerCm * 1.0e7, "Doping jumps conductivity by >7 orders of magnitude!")
        assertTrue(dopedPa.gravimetricRedoxCapacityMahPerG in 190.0..220.0)
        assertTrue(airExposedPa.airOxidativeDegradationRisk)
        assertTrue(airExposedPa.conductivitySPerCm < dopedPa.conductivitySPerCm * 0.05)

        // Goodenough electrolyte window: Graphite (0.1 V) + LiCoO2 (3.9 V) in organic carbonate (0.8..4.3 V, SEI=true)
        val liIonCell = SolidStateBatteryAndElectroplatingEngine.evaluateCellWindowAndEnergyDensity(
            anodePotentialVoltsVsRef = 0.10,
            cathodePotentialVoltsVsRef = 3.90,
            electrolyteLumoReductionVoltsVsRef = 0.80,
            electrolyteHomoOxidationVoltsVsRef = 4.30,
            electrolyteFormsPassivatingSei = true,
            anodeMolarMassGPerMol = 72.06, // C6
            anodeUsableElectrons = 1.0, // -> 372 mAh/g
            anodeDensityGPerCm3 = 2.26,
            cathodeMolarMassGPerMol = 97.87, // LiCoO2
            cathodeUsableElectrons = 0.50, // -> 137 mAh/g
            cathodeDensityGPerCm3 = 5.05,
            cathodeDelithiationFraction = 0.50,
            cathodeOxygenBandOverlapThreshold = 0.55,
        )
        assertTrue(liIonCell.openCircuitVoltageVolts in 3.79..3.81)
        assertTrue(liIonCell.requiresAnodeSeiPassivation)
        assertFalse(liIonCell.electrolyteGasDecomposition)
        assertTrue(liIonCell.anodeGravimetricCapacityMahPerG in 368.0..376.0)
        assertTrue(liIonCell.cathodeGravimetricCapacityMahPerG in 134.0..140.0)
        assertTrue(liIonCell.cellSpecificEnergyWhPerKg in 200.0..300.0)
        assertFalse(liIonCell.cathodeOxygenReleaseRisk)

        // Same 3.8 V electrodes in aqueous water (1.23 V window, no SEI) -> decomposes water into H2/O2 gas!
        val aqueousFail = SolidStateBatteryAndElectroplatingEngine.evaluateCellWindowAndEnergyDensity(
            anodePotentialVoltsVsRef = 0.10,
            cathodePotentialVoltsVsRef = 3.90,
            electrolyteLumoReductionVoltsVsRef = 2.60,
            electrolyteHomoOxidationVoltsVsRef = 3.83,
            electrolyteFormsPassivatingSei = false,
            anodeMolarMassGPerMol = 72.06,
            anodeUsableElectrons = 1.0,
            anodeDensityGPerCm3 = 2.26,
            cathodeMolarMassGPerMol = 97.87,
            cathodeUsableElectrons = 0.50,
            cathodeDensityGPerCm3 = 5.05,
            cathodeDelithiationFraction = 0.80,
            cathodeOxygenBandOverlapThreshold = 0.55,
        )
        assertTrue(aqueousFail.electrolyteGasDecomposition)
        assertTrue(aqueousFail.cathodeOxygenReleaseRisk)
    }

    @Test
    fun `archival data retention Arrhenius and Neel-Arrhenius plus EUV thermal overlay and LPP power`() {
        // Fresh NAND flash (~1.05 eV) at 25 C vs hot 85 C (retention drops dramatically with heat!)
        val flashCool = MetrologyAndReliabilityEngine.evaluateDataStorageRetention(298.15, 1.05, 1.0e10)
        val flashHot = MetrologyAndReliabilityEngine.evaluateDataStorageRetention(358.15, 1.05, 1.0e10)
        assertTrue(flashCool.estimatedRetentionYears > 1.0)
        assertTrue(flashHot.estimatedRetentionYears < flashCool.estimatedRetentionYears * 0.002)

        // 5D fused silica quartz nanograting (~3.2 eV) lasts billions of years at 300 K
        val quartz5d = MetrologyAndReliabilityEngine.evaluateDataStorageRetention(
            temperatureKelvin = 300.0,
            activationBarrierEv = 3.2,
            birefringenceDeltaN = 0.005,
            nanogratingThicknessNm = 20_000.0,
        )
        assertTrue(quartz5d.estimatedRetentionYears > 1.0e9)
        assertTrue(quartz5d.opticalRetardanceNm in 99.0..101.0)

        // Superparamagnetic limit on HDD grain: shrinking grain volume drops K_u*V/(k_B*T) below 45 -> collapse!
        val hddStable = MetrologyAndReliabilityEngine.evaluateDataStorageRetention(
            temperatureKelvin = 300.0,
            activationBarrierEv = 0.0,
            magneticAnisotropyJPerM3 = 5.0e5,
            grainVolumeM3 = 6.0e-25, // K_u*V / kT ~ 72 >= 60
        )
        val hddSuperparamagnetic = MetrologyAndReliabilityEngine.evaluateDataStorageRetention(
            temperatureKelvin = 300.0,
            activationBarrierEv = 0.0,
            magneticAnisotropyJPerM3 = 5.0e5,
            grainVolumeM3 = 2.0e-25, // K_u*V / kT ~ 24 < 45 -> collapses!
        )
        assertFalse(hddStable.superparamagneticCollapse)
        assertTrue(hddSuperparamagnetic.superparamagneticCollapse)

        // EUV thermal overlay: 0.01 K drift on 300 mm Si (2.6e-6 /K) -> 7.8 nm error; 10 mirrors @ 70% pass ~2.8% power
        val (siShiftNm, waferPowerW) = PhotonicsAndSemiconductorDeviceEngine.evaluateLithographyThermalOverlayAndLpp(
            waferDiameterMeters = 0.30,
            substrateCtePerKelvin = 2.6e-6,
            temperatureDriftKelvin = 0.01,
            overlayBudgetNm = 2.0,
        )
        assertTrue(siShiftNm in 7.7..7.9, "Expected 7.8 nm thermal shift, got $siShiftNm")
        assertTrue(waferPowerW in 25.0..32.0, "1000 W source * 0.7^10 ~ 28.2 W at wafer, got $waferPowerW")
    }

    @Test
    fun `carbon chains and fluorocarbons CF4 PTFE and PFOA C8 fluorosurfactant physics from graph`() {
        val cf4 = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateCarbonChainAndFluorocarbon(Molecule.fromSMILESlike("FC(F)(F)F").graph, 298.15)
        val ptfeChain = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateCarbonChainAndFluorocarbon(Molecule.fromSMILESlike("FC(F)(F)C(F)(F)C(F)(F)C(F)(F)F").graph, 298.15)
        val ptfeOverheated = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateCarbonChainAndFluorocarbon(Molecule.fromSMILESlike("FC(F)(F)C(F)(F)C(F)(F)C(F)(F)F").graph, 680.0)
        val pfoaC8 = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateCarbonChainAndFluorocarbon(Molecule.fromSMILESlike("FC(F)(F)C(F)(F)C(F)(F)C(F)(F)C(F)(F)C(F)(F)C(F)(F)C(=O)O").graph, 298.15)
        val octane = io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
            .evaluateCarbonChainAndFluorocarbon(Molecule.fromSMILESlike("CCCCCCCC").graph, 298.15)

        assertTrue(cf4.meanCfBondEnergyKjPerMol > 530.0, "CF4 has strongest geminal C-F bond (~544 kJ/mol)")
        assertTrue(cf4.atmosphericLifetimeYears >= 40_000.0, "CF4 has ~50,000 yr atmospheric lifetime")
        assertTrue(ptfeChain.isOmniphobicNonStick)
        assertTrue(ptfeChain.kineticFrictionCoeff < 0.06)
        assertFalse(ptfeChain.pyrolysisToxicFumeRelease)
        assertTrue(ptfeOverheated.pyrolysisToxicFumeRelease, "Overheating PTFE >350 C releases toxic pyrolysis fumes")
        assertEquals(8, pfoaC8.carbonCount)
        assertTrue(pfoaC8.isFluorosurfactant)
        assertTrue(pfoaC8.bioaccumulationHalfLifeDays > 1_000.0, "C8 PFOA bioaccumulates for years")
        assertFalse(octane.isOmniphobicNonStick)
        assertEquals(0.0, octane.fluorinationFraction)

        // Poincaré Recurrence Theorem & Boltzmann Fluctuation Law:
        // Small N=10 system recurs rapidly; macroscopic N=1e23 has log10(tau_P / yr) ~ 3e22 >> age of universe (10^10 yr)!
        val (_, log10YrSmall) = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine
            .evaluatePoincareRecurrenceLog10Years(10.0, 0.5, 1.0e-10)
        val (_, log10YrMacro) = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine
            .evaluatePoincareRecurrenceLog10Years(1.0e23, 0.5, 1.0e-10)
        assertTrue(log10YrSmall < 0.0, "10 particles recur in less than a year")
        assertTrue(log10YrMacro > 1.0e22, "Macroscopic gas recurrence exceeds age of universe by 10^22 orders of magnitude")

        // Belousov-Zhabotinsky chemical oscillator (Oregonator Hopf window f in 0.5..2.414, far from equilibrium)
        val bzCool = io.github.antonovichkorp.chemmod.core.chemistry.ReactionMechanismAndCatalysisEngine
            .evaluateBelousovZhabotinskyOscillator(1.2, 0.25, -120.0, 298.15)
        val bzWarm = io.github.antonovichkorp.chemmod.core.chemistry.ReactionMechanismAndCatalysisEngine
            .evaluateBelousovZhabotinskyOscillator(1.2, 0.25, -120.0, 318.15)
        val bzDeadEq = io.github.antonovichkorp.chemmod.core.chemistry.ReactionMechanismAndCatalysisEngine
            .evaluateBelousovZhabotinskyOscillator(1.2, 0.25, -1.0, 298.15)
        assertTrue(bzCool.sustainsLimitCycleOscillation)
        assertTrue(bzWarm.oscillationPeriodSeconds < bzCool.oscillationPeriodSeconds * 0.3)
        assertTrue(bzCool.triggerWaveSpeedMmPerSec > 0.01)
        assertFalse(bzDeadEq.sustainsLimitCycleOscillation, "Equilibrium mixture cannot oscillate (2nd Law)")

        // Zelmanov-Bronstein Cube (1/c, hbar, G) & L. D. Faddeev deformation classification + Planck units
        val classicalBall = QuantumPhysicsEngine.evaluateZelmanovFaddeevCube(0.15, 0.07, 10.0)
        val atomElectron = QuantumPhysicsEngine.evaluateZelmanovFaddeevCube(9.11e-31, 5.3e-11, 2.2e6)
        val lhcProton = QuantumPhysicsEngine.evaluateZelmanovFaddeevCube(1.67e-27, 1.0e-15, 2.99e8)
        val planckGrain = QuantumPhysicsEngine.evaluateZelmanovFaddeevCube(2.18e-8, 1.62e-35, 2.9e8)
        assertEquals("CLASSICAL_NEWTONIAN", classicalBall.cubeVertex)
        assertEquals("QUANTUM_MECHANICS", atomElectron.cubeVertex)
        assertEquals("QUANTUM_FIELD_THEORY", lhcProton.cubeVertex)
        assertEquals("QUANTUM_GRAVITY_PLANCK", planckGrain.cubeVertex)
        assertTrue(planckGrain.planckLengthMeters in 1.6e-35..1.65e-35)
        assertTrue(planckGrain.planckMassKg in 2.15e-8..2.20e-8)

        // Chua's 4th fundamental circuit element — Memristor (dPhi = M(q) dq, ionic-vacancy drift):
        // Forward charge lowers M(q) toward R_ON; zero current freezes non-volatile resistance; reverse charge restores R_OFF!
        val memInit = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine
            .evaluateMemristorStep(0.10, 0.0, 1.0)
        val memFwd = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine
            .evaluateMemristorStep(memInit.updatedDopedFractionWOverD, 1.0e-3, 0.05)
        val memIdle = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine
            .evaluateMemristorStep(memFwd.updatedDopedFractionWOverD, 0.0, 100.0)
        val memRev = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine
            .evaluateMemristorStep(memIdle.updatedDopedFractionWOverD, -1.0e-3, 0.05)
        assertTrue(memFwd.memristanceOhms < memInit.memristanceOhms * 0.6, "Forward charge drifts vacancies & drops resistance")
        assertEquals(memFwd.memristanceOhms, memIdle.memristanceOhms, 1.0e-9, "Zero current retains non-volatile resistance")
        assertEquals(memInit.memristanceOhms, memRev.memristanceOhms, 1.0e-6, "Equal reverse charge restores initial memristance")

        // Full Maxwell EM field laws: Poynting vector, EM energy density, displacement current, Larmor power, Hall effect
        val eVec = io.github.antonovichkorp.chemmod.core.physics.Vec3d(376.7303, 0.0, 0.0)
        val bVec = io.github.antonovichkorp.chemmod.core.physics.Vec3d(0.0, 376.7303 / 299_792_458.0, 0.0)
        val sVec = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.poyntingVectorWPerM2(eVec, bVec)
        assertTrue(sVec.z in 370.0..385.0, "Plane wave E=376.7 V/m -> S = E^2 / Z0 ≈ 376.7 W/m^2, got ${sVec.z}")
        val uEm = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.emFieldEnergyDensityJPerM3(eVec, bVec)
        assertTrue(uEm > 1.0e-6)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.maxwellDisplacementCurrentDensityAPerM2(1.0e12) > 8.0)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.larmorRadiatedPowerWatts(1.602e-19, 1.0e15) > 0.0)
        val vHall = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine
            .hallVoltageVolts(0.01, 0.5, 1.0e22, -1.602176634e-19, 1.0e-3)
        assertTrue(vHall < -0.003 && vHall > -0.0035, "n-type semiconductor Hall voltage ~ -3.12 mV, got $vHall")

        // Complex AC RLC impedance Z = R + j(wL - 1/(wC)): at resonance f0 = 1/(2*pi*sqrt(LC)), X = 0, Z = R, cos(phi) = 1!
        val l = 1.0e-3 // 1 mH
        val c = 1.0e-6 // 1 uF -> f0 ≈ 5032.92 Hz
        val f0 = 1.0 / (2.0 * kotlin.math.PI * kotlin.math.sqrt(l * c))
        val atResonance = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine
            .evaluateAcRlcImpedance(10.0, f0, 5.0, l, c)
        val offResonance = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine
            .evaluateAcRlcImpedance(10.0, f0 * 2.0, 5.0, l, c)
        assertTrue(kotlin.math.abs(atResonance.reactanceOhms) < 1.0e-6)
        assertEquals(1.0, atResonance.powerFactorCosPhi, 1.0e-6)
        assertTrue(atResonance.rmsCurrentAmps > offResonance.rmsCurrentAmps * 3.0)

        // Quantum many-body spectral gap (Delta = E1 - E0) & correlation length xi = hbar * v / Delta
        val gappedInsulator = QuantumPhysicsEngine.evaluateQuantumSpectralGap(0.0, 1.12, 1.0e-3)
        val gaplessCritical = QuantumPhysicsEngine.evaluateQuantumSpectralGap(0.0, 0.0, 1.0e-6)
        assertTrue(gappedInsulator.spectralGapEv > 1.0)
        assertTrue(gappedInsulator.correlationLengthMeters.isFinite() && gappedInsulator.correlationLengthMeters < 1.0e-8)
        assertEquals("EXPONENTIAL_EXP(-r/xi)", gappedInsulator.correlationDecayLaw)
        assertEquals("POWER_LAW_CRITICAL", gaplessCritical.correlationDecayLaw)
        assertTrue(gaplessCritical.finiteSizeGapEv > 0.0)
        assertTrue(gaplessCritical.thermodynamicLimitUndecidableInGeneral)

        // Standard Model: all 6 quarks, QCD color confinement, proton uud (+1), neutron udd (0),
        // asymptotic freedom alpha_s(M_Z) ~ 0.118, and top-antitop collider threshold (~345 GeV)
        val sm = io.github.antonovichkorp.chemmod.core.physics.StandardModelPhysicsEngine
        assertEquals(6, sm.allSixQuarks().size)
        assertEquals(17, sm.allFundamentalFields().size)
        val proton = sm.evaluateHadronCombination(listOf(sm.UP, sm.UP, sm.DOWN))
        val neutron = sm.evaluateHadronCombination(listOf(sm.UP, sm.DOWN, sm.DOWN))
        val freeQuark = sm.evaluateHadronCombination(listOf(sm.UP))
        assertTrue(proton.isColorSingletAllowed && proton.hadronClass == "BARYON")
        assertEquals(1.0, proton.totalElectricChargeE, 1.0e-6)
        assertEquals(0.0, neutron.totalElectricChargeE, 1.0e-6)
        assertTrue(proton.estimatedQcdBindingMassMeV in 920.0..960.0, "QCD binding supplies ~99% of proton mass (~938 MeV)")
        assertTrue(freeQuark.freeQuarkForbiddenByConfinement)
        assertTrue(sm.qcdRunningStrongCoupling(91.2) in 0.10..0.15, "Asymptotic freedom at M_Z: alpha_s ~ 0.12")
        assertTrue(sm.qcdRunningStrongCoupling(1.0) > sm.qcdRunningStrongCoupling(91.2) * 2.5)
        val ttBarLhc = sm.evaluateColliderInteraction(500.0, 0.0, 0.0, 0.0, listOf(sm.TOP), listOf(sm.TOP))
        val ttBarLowE = sm.evaluateColliderInteraction(200.0, 0.0, 0.0, 0.0, listOf(sm.TOP), listOf(sm.TOP))
        assertTrue(ttBarLhc.reactionAllowed)
        assertFalse(ttBarLowE.reactionAllowed)

        // Adaptive optics (Fried r0=0.15 m on 8 m telescope): uncorrected Strehl ~0; 4000 actuators -> diffraction-limited!
        val (strehlNoAo, resNoAo) = WaveOpticsAndLaserEngine.evaluateAdaptiveOpticsStrehl(8.0, 0.15, 0, 550.0)
        val (strehlAo, resAo) = WaveOpticsAndLaserEngine.evaluateAdaptiveOpticsStrehl(8.0, 0.15, 4_000, 550.0)
        assertTrue(strehlNoAo < 0.01)
        assertTrue(strehlAo > 0.65)
        assertTrue(resAo < resNoAo * 0.1)

        // LIGO-class Fabry-Perot laser interferometer shot-noise limit (< 10^-18 m at 100 kW, finesse 450)
        val shotNoiseM = WaveOpticsAndLaserEngine.evaluateLaserInterferometerShotNoiseMeters(1_064.0, 100_000.0, 450.0, 0.01)
        assertTrue(shotNoiseM < 1.0e-18, "High-power Fabry-Perot interferometer reaches sub-attometer shot noise, got $shotNoiseM")

        // Cyanoacrylate (superglue: C=C(C#N)C(=O)OCC) moisture-initiated anionic polymerization & cotton exothermic smoke!
        val ethylCyanoacrylate = Molecule.fromSMILESlike("C=C(C#N)C(=O)OCC")
        val inTube = io.github.antonovichkorp.chemmod.core.chemistry.PolymerScienceEngine
            .evaluateAnionicMoisturePolymerization(ethylCyanoacrylate, 0.0, acidicStabilizerPresent = true)
        val onSkin = io.github.antonovichkorp.chemmod.core.chemistry.PolymerScienceEngine
            .evaluateAnionicMoisturePolymerization(ethylCyanoacrylate, 0.50, acidicStabilizerPresent = false)
        val onCotton = io.github.antonovichkorp.chemmod.core.chemistry.PolymerScienceEngine
            .evaluateAnionicMoisturePolymerization(ethylCyanoacrylate, 0.50, highSurfaceAreaHydroxylSubstrate = true)
        assertTrue(inTube.supportsAnionicMoistureCure && !inTube.curesInstantly)
        assertTrue(onSkin.curesInstantly && !onSkin.celluloseThermalIgnitionRisk)
        assertTrue(onCotton.curesInstantly && onCotton.celluloseThermalIgnitionRisk)

        // Gravitational field & quadrupole gravitational wave propagation (c = speed of light; lab rod ~ 10^-30 W)
        val labBarbellGw = QuantumPhysicsEngine.evaluateGravitationalFieldAndWave(
            sourceMassKg = 1_000.0,
            distanceMeters = 10.0,
            quadrupoleMomentKgM2 = 500.0,
            angularFrequencyRadPerSec = 100.0,
            interferometerArmLengthMeters = 4_000.0,
        )
        assertEquals(QuantumPhysicsEngine.SPEED_OF_LIGHT, labBarbellGw.waveSpeedMPerS)
        assertTrue(labBarbellGw.dimensionlessStrainH > 0.0 && labBarbellGw.dimensionlessStrainH < 1.0e-35)
        assertTrue(labBarbellGw.radiatedPowerWatts > 0.0 && labBarbellGw.radiatedPowerWatts < 1.0e-30)
        assertTrue(labBarbellGw.interferometerArmShiftMeters > 0.0)

        // Halogen + cold vs hot water disproportionation, steam + C / Fe, and Kucherov alkyne hydration!
        val cl2 = Molecule.fromSMILESlike("ClCl")
        val clCold = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine.reactWithWater(cl2, 1.0, 298.15)!!
        val clHot = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine.reactWithWater(cl2, 1.0, 353.15)!!
        assertEquals("halogen_cold_water_disproportionation", clCold.reactionClass)
        assertEquals("halogen_hot_water_disproportionation", clHot.reactionClass)
        val syngas = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[C]"), 1.0, 1_100.0)!!
        assertEquals("steam_carbon_water_gas", syngas.reactionClass)
        val feSteam = io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine.reactWithWater(Molecule.fromSMILESlike("[Fe]"), 1.0, 750.0)!!
        assertEquals("metal_steam_oxidation", feSteam.reactionClass)
        val kucherovAcetylene = io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine
            .evaluateKucherovAlkyneHydration(Molecule.fromSMILESlike("C#C"))
        val kucherovPropyne = io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine
            .evaluateKucherovAlkyneHydration(Molecule.fromSMILESlike("CC#C"))
        assertTrue(kucherovAcetylene.reacts && kucherovAcetylene.productClass == "ALDEHYDE_ELTEKOV")
        assertTrue(kucherovPropyne.reacts && kucherovPropyne.productClass == "KETONE_MARKOVNIKOV")

        // Wurtz C-C coupling, Electrophilic Aromatic Substitution (S_E Ar), Grignard (anhydrous vs wet quench),
        // Diels-Alder [4+2] cycloaddition, and Aldol condensation!
        val ome = io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine
        val wurtz = ome.detectMechanisms(listOf(Molecule.fromSMILESlike("CCl"), Molecule.fromSMILESlike("[Na]")))
        assertTrue(wurtz.any { it.type == io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine.OrganicMechanismType.WURTZ_COUPLING })

        val nitration = ome.detectMechanisms(listOf(Molecule.fromSMILESlike("C1=CC=CC=C1"), Molecule.fromSMILESlike("O=[N+]([O-])O")))
        assertTrue(nitration.any { it.type == io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine.OrganicMechanismType.ELECTROPHILIC_AROMATIC_SUBSTITUTION })

        val grignardDry = ome.detectMechanisms(listOf(Molecule.fromSMILESlike("C[Mg]Br"), Molecule.fromSMILESlike("CC=O")))
        val grignardWet = ome.detectMechanisms(listOf(Molecule.fromSMILESlike("C[Mg]Br"), Molecule.fromSMILESlike("CC=O"), Molecule.fromSMILESlike("O")))
        assertTrue(grignardDry.any { it.type == io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine.OrganicMechanismType.GRIGNARD_CARBONYL_ADDITION })
        assertFalse(grignardWet.any { it.type == io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine.OrganicMechanismType.GRIGNARD_CARBONYL_ADDITION })

        val dielsAlder = ome.detectMechanisms(listOf(Molecule.fromSMILESlike("C=CC=C"), Molecule.fromSMILESlike("C=C")))
        assertTrue(dielsAlder.any { it.type == io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine.OrganicMechanismType.DIELS_ALDER_CYCLOADDITION })

        val aldol = ome.detectMechanisms(listOf(Molecule.fromSMILESlike("CC=O"), Molecule.fromSMILESlike("CC=O")))
        assertTrue(aldol.any { it.type == io.github.antonovichkorp.chemmod.core.chemistry.OrganicMechanismEngine.OrganicMechanismType.ALDOL_CONDENSATION })

        // Realistic physical carry-weight & bulk-volume ergonomics (bare pockets vs Expedition Backpack)
        val bareLight = io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine.evaluateCarryLoad(12.0, 8.0)
        val bareOverloaded = io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine.evaluateCarryLoad(75.0, 40.0)
        val withBackpack = io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine.evaluateCarryLoad(75.0, 40.0, 22.0, 38.0, 50.0)
        assertTrue(bareLight.canSprint && bareLight.speedMultiplier == 1.0)
        assertFalse(bareOverloaded.canSprint)
        assertTrue(bareOverloaded.speedMultiplier < 0.4 && bareOverloaded.volumeExceeded)
        assertTrue(withBackpack.speedMultiplier > bareOverloaded.speedMultiplier && !withBackpack.volumeExceeded)

        // Physiological stamina: drains fast under heavy sprint, recovers slower in hypoxic/CO2 mine air!
        val afterSprint = io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine
            .stepStamina(100.0, 5.0, true, true, false, false, 30.0)
        val recoverFresh = io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine
            .stepStamina(afterSprint, 2.0, false, false, false, false, 10.0, 0.2095, 0.0004)
        val recoverMineCo2 = io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine
            .stepStamina(afterSprint, 2.0, false, false, false, false, 10.0, 0.14, 0.04)
        assertTrue(afterSprint < 50.0)
        assertTrue(recoverFresh > recoverMineCo2 + 10.0)

        // Thermite crucible drain (molten Fe flows like water vs viscous floating Al2O3 slag),
        // Gorilla Glass K+/Na+ ion-exchange tempering, rail thermal stress, tungsten rod penetration, & 0g SANS ICP
        val feDrain = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine
            .evaluateCrucibleDrainAndSlag(0.25, 0.04, 0.0005, 7_000.0, 0.005, 3_950.0)
        val slagDrain = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine
            .evaluateCrucibleDrainAndSlag(0.25, 0.04, 0.0005, 3_950.0, 25.0, 7_000.0)
        assertTrue(feDrain.slagFloatsAboveMetal)
        assertTrue(slagDrain.drainTimeSeconds > feDrain.drainTimeSeconds * 10.0)

        val gorilla = io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine
            .evaluateGlassStrengthening(60.0, 70.0, 0.22, 0.0, 8.5e-6, 102.0, 138.0, 0.02)
        assertTrue(gorilla.surfaceCompressiveStressMPa > 500.0)
        assertTrue(gorilla.explosiveShatterIfCoreBreached)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine
            .constrainedThermalStressPa(200.0e9, 1.2e-5, 40.0) > 90.0e6)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine
            .hypervelocityPenetrationMeters(6.0, 19_300.0, 2_400.0) > 16.0)

        val zeroG = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateGravityFluidShiftAndIcp(0.0)
        val highG = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateGravityFluidShiftAndIcp(6.5)
        assertTrue(zeroG.sansVisionRisk && !zeroG.highGBlackoutRisk)
        assertTrue(highG.highGBlackoutRisk && !highG.sansVisionRisk)

        // Seismology (P/S waves, liquid outer core blocks S-waves, Moment Magnitude Mw) & Volcanology (basalt vs Plinian rhyolite)
        val solidQuake = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine
            .evaluateEarthquakeAndSeismicWaves(3.0e10, 5.0e10, 2_700.0, 1.0e8, 1.0, 100_000.0)
        val liquidCore = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine
            .evaluateEarthquakeAndSeismicWaves(0.0, 1.0e11, 10_000.0, 1.0e8, 1.0, 100_000.0)
        assertTrue(solidQuake.pWaveSpeedMPerS > solidQuake.sWaveSpeedMPerS)
        assertTrue(solidQuake.momentMagnitudeMw in 5.5..7.5)
        assertTrue(solidQuake.psArrivalWarningSeconds in 8.0..20.0)
        assertTrue(liquidCore.sWaveBlockedByLiquid)

        val basalt = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine
            .evaluateVolcanicMagmaEruption(0.50, 0.01, 1_450.0)
        val rhyolite = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine
            .evaluateVolcanicMagmaEruption(0.73, 0.05, 1_100.0)
        assertFalse(basalt.explosiveFragmentation)
        assertTrue(rhyolite.explosiveFragmentation && rhyolite.stratosphericSo2WinterRisk)

        // 4th state of matter (PLASMA via Saha ionization) + Tokamak Lawson ignition + Silicate Magma chemistry
        val h2 = Molecule.fromSMILESlike("[H][H]")
        val coldGas = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(h2, 300.0, 101_325.0)
        val hotPlasma = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(h2, 20_000.0, 101_325.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.AggregateState.GAS, coldGas.state)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.AggregateState.PLASMA, hotPlasma.state)
        assertTrue(hotPlasma.ionizationFraction > 0.5)

        // Tokamak ITER-class D-T plasma (15 keV ≈ 1.74e8 K, n = 1e20 m^-3, B = 5.3 T, tau_E = 3.5 s)
        val tokamak = SuperconductivityAndPlasmaEngine.evaluatePlasmaPhysics(1.74e8, 1.0e20, 5.3, 2.5, 13.6, 3.5)
        assertTrue(tokamak.isPlasma && tokamak.ionizationFraction > 0.999)
        assertTrue(tokamak.reachesDtBreakeven && tokamak.reachesDtIgnition)
        assertTrue(tokamak.ionLarmorRadiusMeters < 0.01, "5.3 T tokamak must tightly confine D-T ions")
        assertTrue(tokamak.spitzerResistivityOhmM < 1.0e-8, "15 keV plasma conducts better than copper")

        // Real silicate magma composition & igneous cooling (replacing vanilla generic lava)
        val basaltMelt = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine
            .evaluateSilicateMagmaChemistry(0.49, 0.22, 0.005, 1_450.0, 0.5)
        val quenchedGlass = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine
            .evaluateSilicateMagmaChemistry(0.70, 0.04, 0.01, 1_050.0, 50.0)
        assertTrue(basaltMelt.isMolten && basaltMelt.solidifiedRockType == "BASALT")
        assertEquals("OBSIDIAN", quenchedGlass.solidifiedRockType)
        assertTrue(basaltMelt.meltDensityKgPerM3 > quenchedGlass.meltDensityKgPerM3)

        // Yang-Mills mass gap (SU(3) 8 gluons vs Abelian U(1) photon), Cornell string breaking, QGP, & Higgs EW breaking
        val qed = io.github.antonovichkorp.chemmod.core.physics.StandardModelPhysicsEngine.evaluateYangMillsAndQgp(1, 1.0, 0.0)
        val qcdConfined = io.github.antonovichkorp.chemmod.core.physics.StandardModelPhysicsEngine.evaluateYangMillsAndQgp(3, 1.5, 0.0)
        val qgp = io.github.antonovichkorp.chemmod.core.physics.StandardModelPhysicsEngine.evaluateYangMillsAndQgp(3, 1.5, 200.0)
        assertEquals(1, qed.gaugeBosonCount)
        assertEquals(0.0, qed.massGapGlueballGeV)
        assertEquals(8, qcdConfined.gaugeBosonCount)
        assertTrue(qcdConfined.isNonAbelianSelfInteracting && qcdConfined.massGapGlueballGeV in 1.4..1.9)
        assertTrue(qcdConfined.stringBreaksIntoJet && qcdConfined.wilsonLoopLaw == "AREA_LAW_CONFINED")
        assertTrue(qgp.isQuarkGluonPlasma && qgp.effectiveStringTensionGeVPerFm == 0.0)

        val ew = io.github.antonovichkorp.chemmod.core.physics.StandardModelPhysicsEngine.evaluateElectroweakHiggsBreaking()
        assertTrue(ew.wBosonMassGeV in 79.0..82.0 && ew.zBosonMassGeV in 90.0..92.5)
        assertEquals(0.0, ew.photonMassGeV)

        // Oxygen balance (OB%), Chapman-Jouguet detonation vs deflagration, & kieselguhr dynamite hot-spot desensitization
        val nitroglycerin = Molecule.fromSMILESlike("O=[N+]([O-])OCC(O[N+](=O)[O-])CO[N+](=O)[O-]")
        val tnt = Molecule.fromSMILESlike("CC1=C(C=C(C=C1[N+](=O)[O-])[N+](=O)[O-])[N+](=O)[O-]")
        val obNg = BlastShockwaveModel.oxygenBalancePercent(nitroglycerin)
        val obTnt = BlastShockwaveModel.oxygenBalancePercent(tnt)
        assertTrue(obNg in 2.5..4.5, "Nitroglycerin OB% should be +3.5%, got $obNg")
        assertTrue(obTnt in -76.0..-72.0, "TNT OB% should be -74%, got $obTnt")

        // Pure liquid NG dropped (5 MPa impact): adiabatic microbubble hot spot > 650 K -> accidental detonation!
        val ngDropped = BlastShockwaveModel.evaluateEnergeticDetonationAndHotSpots(
            nitroglycerin, 1_600.0, 6.2e6, 2.8, 0.0, 5.0, 0.0
        )
        // Dynamite (75% NG + 25% kieselguhr): same drop is SAFE (subsonic deflagration if lit), yet blasting cap (3 GPa) -> CJ detonation!
        val dynamiteDropped = BlastShockwaveModel.evaluateEnergeticDetonationAndHotSpots(
            nitroglycerin, 1_450.0, 6.2e6, 2.8, 0.0, 5.0, 0.25
        )
        val dynamiteWithCap = BlastShockwaveModel.evaluateEnergeticDetonationAndHotSpots(
            nitroglycerin, 1_450.0, 6.2e6, 2.8, 3.0, 0.0, 0.25
        )
        assertTrue(ngDropped.accidentalImpactDetonation && ngDropped.regime == "SUPERSONIC_CJ_DETONATION")
        assertFalse(dynamiteDropped.accidentalImpactDetonation)
        assertEquals("SUBSONIC_DEFLAGRATION", dynamiteDropped.regime)
        assertEquals("SUPERSONIC_CJ_DETONATION", dynamiteWithCap.regime)
        assertTrue(dynamiteWithCap.chapmanJouguetVelocityMPerS > 5_000.0)

        // Edge/Screw dislocations, Taylor work hardening, gamma/gamma' superalloy, single-crystal creep, & TBC film cooling
        val annealed = SolidStateAllotropyAndCryoVacuumEngine.evaluateDislocationPlasticity(
            75.0e9, 0.31, 2.5e-10, 1.0e10, 50.0e6, 1.0e-5, 300.0, 1_650.0, 0.0
        )
        val workHardened = SolidStateAllotropyAndCryoVacuumEngine.evaluateDislocationPlasticity(
            75.0e9, 0.31, 2.5e-10, 1.0e15, 50.0e6, 50.0e-9, 900.0, 1_650.0, 0.6
        )
        assertTrue(annealed.edgeDislocationEnergyJPerM > annealed.screwDislocationEnergyJPerM)
        assertTrue(workHardened.totalFlowStressPa > annealed.totalFlowStressPa * 100.0)
        assertTrue(workHardened.thermalAnnealingRecovery)

        val uncooledPoly = SolidStateAllotropyAndCryoVacuumEngine.evaluateTurbineBladeCreepAndCooling(
            2_000.0, 850.0, 0.0, 0.0, 1.5, 1.0e6, 1_620.0, 50.0e-6, false
        )
        val cooledSingleCrystal = SolidStateAllotropyAndCryoVacuumEngine.evaluateTurbineBladeCreepAndCooling(
            2_000.0, 850.0, 0.45, 0.0003, 1.5, 1.0e6, 1_620.0, Double.POSITIVE_INFINITY, true
        )
        assertTrue(uncooledPoly.bladeMelts && uncooledPoly.cobleCreepRatePerSec > 0.0)
        assertFalse(cooledSingleCrystal.bladeMelts)
        assertEquals(0.0, cooledSingleCrystal.cobleCreepRatePerSec)

        // Curzon-Ahlborn, Reverse Carnot COP, & Brayton jet turbine cycle
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.curzonAhlbornEfficiency(1_200.0, 300.0) in 0.49..0.51)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.reverseCarnotRefrigeratorCop(300.0, 250.0) in 4.9..5.1)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.braytonCycleEfficiency(30.0, 1.4) > 0.60)

        // Procedural Voronoi Tectonic Plates & Planetary Interior (Crust -> Mantle -> Liquid Outer Core -> Solid Inner Core)
        val pA = io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine.sampleTectonics(42L, 0.0, 0.0)
        val pB = io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine.sampleTectonics(42L, 0.0, 0.0)
        assertEquals(pA.plateId, pB.plateId)
        assertTrue(pA.plateVelocityCmPerYear in 1.5..10.5)

        val outerCore = io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine.samplePlanetaryInterior(3_500.0)
        val innerCore = io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine.samplePlanetaryInterior(6_000.0)
        assertEquals("LIQUID_OUTER_CORE", outerCore.layerName)
        assertTrue(outerCore.isLiquid && outerCore.sWaveBlocked && outerCore.geodynamoActive)
        assertEquals("SOLID_INNER_CORE", innerCore.layerName)
        assertFalse(innerCore.isLiquid)
        assertTrue(innerCore.pressureGPa > 330.0 && innerCore.ironMeltingTempAtPressureK > innerCore.temperatureK)

        // Quantum Computing Qubit Decoherence (15 mK dilution fridge vs 300 K room temp) & Surface Code threshold
        val coldQubit = QuantumPhysicsEngine.evaluateQubitAndErrorCorrection(5.0, 0.015, 100.0e-6, 150.0e-6, 40.0, 0.001)
        val warmQubit = QuantumPhysicsEngine.evaluateQubitAndErrorCorrection(5.0, 300.0, 100.0e-6, 150.0e-6, 40.0, 0.001)
        assertTrue(coldQubit.belowSurfaceCodeThreshold && coldQubit.thermalOccupationNth < 1.0e-5)
        assertTrue(coldQubit.effectiveT2Seconds <= 2.0 * 100.0e-6 + 1.0e-12)
        assertFalse(warmQubit.belowSurfaceCodeThreshold)

        // De Laval Rocket Nozzle (v_e, I_sp) & Regenerative Cooling Coking (CH4 clean vs C12H26 kerosene cokes!)
        val methane = Molecule.fromSMILESlike("C")
        val kerosene = Molecule.fromSMILESlike("CCCCCCCCCCCC")
        val raptorCh4 = io.github.antonovichkorp.chemmod.core.physics.SupersonicAerothermodynamicsEngine.evaluateRocketNozzleAndCoking(
            methane, 3_600.0, 30.0e6, 101_325.0, 0.021, 1.22, 700.0
        )
        val rp1Kerosene = io.github.antonovichkorp.chemmod.core.physics.SupersonicAerothermodynamicsEngine.evaluateRocketNozzleAndCoking(
            kerosene, 3_600.0, 30.0e6, 101_325.0, 0.023, 1.22, 700.0
        )
        assertTrue(raptorCh4.specificImpulseSeconds in 300.0..380.0)
        assertFalse(raptorCh4.coolingChannelsCoke)
        assertTrue(raptorCh4.reusableWithoutCoking)
        assertTrue(rp1Kerosene.coolingChannelsCoke && !rp1Kerosene.reusableWithoutCoking)

        // Fission Implosion M_crit ~ 1/rho^2 & Pu-240 spontaneous fission pre-initiation vs U-235 gun-type
        val puGun = NuclearPhysicsEngine.evaluateImplosionAndPreinitiation(10.0, 6.0, 1.0, 50_000.0, 1.0e-3)
        val puImplosion = NuclearPhysicsEngine.evaluateImplosionAndPreinitiation(10.0, 6.0, 2.2, 50_000.0, 1.0e-6)
        assertTrue(puGun.requiresFastImplosion && !puGun.assemblyReliable && puGun.preinitiationProbability > 0.99)
        assertTrue(puImplosion.compressedCriticalMassKg < 2.5 && puImplosion.assemblyReliable)

        // Soft Robotics (30 g carbon-bow elastic jumper -> ~30 m jump + everting vine robot)
        val softBot = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine
            .evaluateSoftRoboticsAndElasticJump(2_000.0, 0.11, 0.030, 0.78, 9.80665, 15_000.0)
        assertTrue(softBot.predictedJumpHeightMeters > 25.0 && softBot.vineExtendsWithoutWallFriction)

        // Shannon-Hartley channel capacity, Reed-Solomon QR/satellite ECC, & TMR cosmic-ray resilience
        val coding = io.github.antonovichkorp.chemmod.core.physics.MetrologyAndReliabilityEngine
            .evaluateShannonAndErrorCorrection(1.0e6, 31.0, 255, 223, 16, 1.0e-4)
        assertTrue(coding.shannonCapacityBitsPerSec in 4.9e6..5.1e6)
        assertEquals(16, coding.maxCorrectableSymbols)
        assertTrue(coding.messageRecoverable && coding.tmrReliabilityGainFactor > 1_000.0)

        // Nonlinear ZnO Metal-Oxide Varistor (MOV): high-Z at normal voltage, clamps lightning surge, ruptures if over-energy
        val movNormal = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.evaluateVaristorSurgeProtection(230.0, 470.0, 35.0, 2.0, 20.0e-6, 120.0)
        val movSurge = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.evaluateVaristorSurgeProtection(4_000.0, 470.0, 35.0, 2.0, 20.0e-6, 120.0)
        val movOverload = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.evaluateVaristorSurgeProtection(4_000.0, 470.0, 35.0, 2.0, 5.0e-3, 120.0)
        assertFalse(movNormal.clampingActive)
        assertTrue(movNormal.effectiveResistanceOhms > 1.0e8)
        assertTrue(movSurge.clampingActive && movSurge.downstreamCircuitProtected && movSurge.clampedVoltageVolts < 750.0)
        assertTrue(movOverload.movThermallyRuptured && !movOverload.downstreamCircuitProtected)

        // Thin-film Au/ITO transparent RF stealth canopy (F-22) & Solar Furnace Étendue concentration limit (Odeillo)
        val canopy = WaveOpticsAndLaserEngine.evaluateThinFilmTransparentRfShield(15.0, 2.44e-8, 45.0)
        assertTrue(canopy.opticallyTransparentAndRfStealth)
        assertTrue(canopy.rfPowerBlockedFraction > 0.95 && canopy.visibleTransmittanceFraction > 0.65)

        val odeillo = WaveOpticsAndLaserEngine.evaluateSolarFurnaceConcentration(2_000.0, 0.16, 1_000.0, 0.72, 0.85)
        val impossibleLens = WaveOpticsAndLaserEngine.evaluateSolarFurnaceConcentration(1.0e9, 1.0e-4, 1_000.0, 1.0, 1.0)
        assertTrue(odeillo.canMeltSteelAndRock && odeillo.equilibriumFocusTempK in 3_200.0..4_200.0)
        assertTrue(impossibleLens.equilibriumFocusTempK <= 5_778.0, "2nd Law: no passive lens/mirror may exceed T_sun!")
    }
}
