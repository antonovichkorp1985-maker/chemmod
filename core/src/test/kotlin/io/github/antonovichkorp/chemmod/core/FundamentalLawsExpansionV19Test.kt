package io.github.antonovichkorp.chemmod.core

import io.github.antonovichkorp.chemmod.core.chemistry.OrganicElectronicsAndRingStrainEngine
import io.github.antonovichkorp.chemmod.core.chemistry.SolidStateBatteryAndElectroplatingEngine
import io.github.antonovichkorp.chemmod.core.chemistry.UltrapureWaterAndChainIgnitionEngine
import io.github.antonovichkorp.chemmod.core.model.Atom
import io.github.antonovichkorp.chemmod.core.model.Bond
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph
import io.github.antonovichkorp.chemmod.core.model.ElementTable
import io.github.antonovichkorp.chemmod.core.physics.EddyCurrentAndElectricalBreakdownEngine
import io.github.antonovichkorp.chemmod.core.physics.EngineTribologyHydraulicsAndGeomechanicsEngine
import io.github.antonovichkorp.chemmod.core.physics.ParticleDetectorAndCosmicBackgroundEngine
import io.github.antonovichkorp.chemmod.core.physics.PhotonicsAndSemiconductorDeviceEngine
import io.github.antonovichkorp.chemmod.core.physics.RadarAndRfElectrodynamicsEngine
import io.github.antonovichkorp.chemmod.core.physics.SolidStateAllotropyAndCryoVacuumEngine
import io.github.antonovichkorp.chemmod.core.physics.SupersonicAerothermodynamicsEngine
import io.github.antonovichkorp.chemmod.core.physics.ThermoelectricsAndPhononEngine
import io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FundamentalLawsExpansionV19Test {

    @Test
    fun `radar horizon AWACS vs ground, L-band Mie resonance on stealth, AESA, LPI and TDOA`() {
        val groundHorizon = RadarAndRfElectrodynamicsEngine.radioHorizonMeters(20.0, 50.0)
        val awacsHorizon = RadarAndRfElectrodynamicsEngine.radioHorizonMeters(10_000.0, 50.0)
        assertTrue(groundHorizon < 60_000.0, "Ground radar low-alt horizon should be < 60 km, was $groundHorizon")
        assertTrue(awacsHorizon > 400_000.0, "AWACS @ 10 km horizon should exceed 400 km, was $awacsHorizon")

        val xBand = RadarAndRfElectrodynamicsEngine.evaluateRadarDetection(
            transmitPowerWatts = 20_000.0,
            antennaGainLinear = 3_000.0,
            frequencyHz = 10.0e9,
            opticalRcsM2 = 0.001,
            targetCharacteristicLengthMeters = 0.25,
            rangeMeters = 100_000.0,
            minDetectableSignalWatts = 1.0e-14,
            radarAltitudeMeters = 10_000.0,
            targetAltitudeMeters = 10_000.0,
            radialVelocityMetersPerSec = 300.0,
        )
        val lBand = RadarAndRfElectrodynamicsEngine.evaluateRadarDetection(
            transmitPowerWatts = 20_000.0,
            antennaGainLinear = 3_000.0,
            frequencyHz = 1.2e9,
            opticalRcsM2 = 0.001,
            targetCharacteristicLengthMeters = 0.25,
            rangeMeters = 100_000.0,
            minDetectableSignalWatts = 1.0e-14,
            radarAltitudeMeters = 10_000.0,
            targetAltitudeMeters = 10_000.0,
            radialVelocityMetersPerSec = 300.0,
        )
        assertEquals("OPTICAL", xBand.scatteringRegime)
        assertEquals("MIE_RESONANCE", lBand.scatteringRegime)
        assertTrue(lBand.effectiveRcsM2 > xBand.effectiveRcsM2 * 5.0)
        assertTrue(xBand.dopplerShiftHz > 10_000.0)

        val aesa = RadarAndRfElectrodynamicsEngine.evaluatePhasedArray(10.0e9, 0.015, 40, PI / 6.0)
        assertTrue(aesa.gratingLobeFree)
        assertTrue(aesa.beamwidthDeg < 3.0)
        assertTrue(aesa.arrayGainDb > 30.0)

        val kuAtten = RadarAndRfElectrodynamicsEngine.atmosphericAttenuationDbPerKm(15.0, 0.6, 5.0)
        val o2Atten = RadarAndRfElectrodynamicsEngine.atmosphericAttenuationDbPerKm(60.0, 0.5, 0.0)
        assertTrue(o2Atten > kuAtten * 10.0)

        val lpi = RadarAndRfElectrodynamicsEngine.evaluateLpiChannel(
            transmitPowerWatts = 5.0,
            txGainLinear = 100.0,
            rxGainLinear = 100.0,
            frequencyGhz = 15.0,
            distanceMeters = 80_000.0,
            signalBandwidthHz = 100.0e6,
            spreadSpectrumProcessingGain = 10_000.0,
        )
        assertTrue(lpi.shannonCapacityBps > 0.0)
        assertTrue(lpi.nyquistMinSampleRateHz == 200.0e6)

        val tdoa = RadarAndRfElectrodynamicsEngine.evaluateTdoa(10_000.0, 10_300.0, 1.0e-8)
        assertTrue(tdoa.timeDifferenceSeconds > 9.0e-7 && tdoa.timeDifferenceSeconds < 1.1e-6)
        assertTrue(RadarAndRfElectrodynamicsEngine.ionosphericPlasmaFrequencyHz(1.0e12) > 8.0e6)
    }

    @Test
    fun `SR-71 Mach 3_3 aerothermal heating softens aluminum while titanium holds`() {
        val strat = SupersonicAerothermodynamicsEngine.standardAtmosphere(26_000.0)
        assertTrue(strat.pressurePa < 3_000.0, "26 km stratosphere pressure should be < 3 kPa")
        assertTrue(strat.temperatureKelvin in 215.0..235.0)

        val alAirframe = SupersonicAerothermodynamicsEngine.evaluateAerothermalFlight(
            speedMetersPerSec = 980.0,
            altitudeMeters = 26_000.0,
            structureLengthMeters = 32.0,
            thermalExpansionCoeffPerK = 23.0e-6,
            materialMeltingPointKelvin = 933.0,
        )
        val tiAirframe = SupersonicAerothermodynamicsEngine.evaluateAerothermalFlight(
            speedMetersPerSec = 980.0,
            altitudeMeters = 26_000.0,
            structureLengthMeters = 32.0,
            thermalExpansionCoeffPerK = 8.6e-6,
            materialMeltingPointKelvin = 1941.0,
        )
        assertTrue(alAirframe.machNumber > 3.1)
        assertTrue(alAirframe.stagnationTemperatureKelvin > 580.0, "Mach 3.2+ skin should exceed 300 C")
        assertTrue(alAirframe.suffersThermalSoftening, "Aluminum softens at Mach 3.2+")
        assertFalse(tiAirframe.suffersThermalSoftening, "Titanium stays well below 0.45 Tm")
        assertTrue(tiAirframe.thermalExpansionDeltaMeters > 0.05)

        val prop = SupersonicAerothermodynamicsEngine.evaluatePropulsion(
            exitMach = 3.0,
            flightMach = 3.2,
            massFlowKgPerSec = 100.0,
            exhaustVelocityMPerS = 3_000.0,
            exitPressurePa = 101_325.0,
            ambientPressurePa = 101_325.0,
            exitAreaM2 = 1.0,
            initialMassKg = 100_000.0,
            dryMassKg = 10_000.0,
        )
        assertTrue(prop.exitAreaToThroatRatio > 4.0)
        assertTrue(prop.ramjetCompressionRatio > 40.0)
        assertTrue(prop.tsiolkovskyDeltaVMPerS > 6_800.0)
    }

    @Test
    fun `thermoelectric Bi2Te3 ZT, RTG efficiency, and Peltier cooler balance`() {
        val bi2Te3 = ThermoelectricsAndPhononEngine.evaluateMaterial(
            seebeckCoeffVPerK = -220.0e-6,
            electricalConductivitySPerM = 1.1e5,
            latticeThermalConductivityWPerMK = 1.0,
            hotTempKelvin = 500.0,
            coldTempKelvin = 300.0,
        )
        assertEquals("N_TYPE", bi2Te3.carrierType)
        assertTrue(bi2Te3.figureOfMeritZT > 0.8 && bi2Te3.figureOfMeritZT < 1.8)
        assertTrue(bi2Te3.maxGeneratorEfficiency > 0.05 && bi2Te3.maxGeneratorEfficiency < bi2Te3.carnotEfficiency)

        val peltier = ThermoelectricsAndPhononEngine.evaluatePeltierCooler(
            seebeckCoeffVPerK = 0.05,
            electricalResistanceOhm = 1.5,
            thermalConductanceWPerK = 0.2,
            currentAmps = 2.0,
            coldTempKelvin = 270.0,
            hotTempKelvin = 300.0,
        )
        assertTrue(peltier.netCoolingPowerWatts > 0.0)
        assertTrue(peltier.cop > 0.5)
    }

    @Test
    fun `photonic MZI Pockels modulation, EO bottleneck, CMOS overclock, and space radiation hardening`() {
        val mzi = PhotonicsAndSemiconductorDeviceEngine.evaluatePhotonicModulator(
            wavelengthMeters = 1550.0e-9,
            refractiveIndex = 2.2,
            pockelsCoeffMetersPerVolt = 30.0e-12,
            electricFieldVoltsPerMeter = 1.0e6,
            armLengthMeters = 0.01,
            rawOpticalSpeedup = 300.0,
            eoConversionFraction = 0.2,
        )
        assertTrue(mzi.groupVelocityMPerS < 1.5e8)
        assertTrue(mzi.pockelsPhaseShiftRad > 0.5)
        assertTrue(mzi.effectiveSpeedupWithEoBottleneck < 6.0, "20% E/O bottleneck caps 300x optical speedup below 5x")

        val stock = PhotonicsAndSemiconductorDeviceEngine.evaluateCmosOverclock(
            supplyVoltageVolts = 1.0,
            thresholdVoltageVolts = 0.35,
            clockFrequencyHz = 3.0e9,
            switchedCapacitanceFarads = 20.0e-9,
            activityFactor = 0.5,
            baseLeakageAmpsAt300K = 2.0,
            ambientTempKelvin = 300.0,
            thermalResistanceKPerWatt = 0.5,
        )
        val overvolted = PhotonicsAndSemiconductorDeviceEngine.evaluateCmosOverclock(
            supplyVoltageVolts = 1.45,
            thresholdVoltageVolts = 0.35,
            clockFrequencyHz = 5.5e9,
            switchedCapacitanceFarads = 20.0e-9,
            activityFactor = 0.5,
            baseLeakageAmpsAt300K = 2.0,
            ambientTempKelvin = 300.0,
            thermalResistanceKPerWatt = 0.5,
        )
        assertTrue(overvolted.totalPowerWatts > stock.totalPowerWatts * 2.5)
        assertTrue(overvolted.blackElectromigrationMttfHours < stock.blackElectromigrationMttfHours)

        val phone3nm = PhotonicsAndSemiconductorDeviceEngine.evaluateRadiationHardening(
            featureSizeNm = 3.0,
            supplyVoltageVolts = 0.7,
            particleLetMeVCm2PerMg = 40.0,
            radHardSOI = false,
        )
        val rad750 = PhotonicsAndSemiconductorDeviceEngine.evaluateRadiationHardening(
            featureSizeNm = 250.0,
            supplyVoltageVolts = 3.3,
            particleLetMeVCm2PerMg = 40.0,
            radHardSOI = true,
        )
        assertTrue(phone3nm.singleEventUpsetOccurs)
        assertTrue(phone3nm.singleEventLatchupRisk)
        assertFalse(rad750.singleEventLatchupRisk)
        assertTrue(rad750.criticalChargeFemtoCoulombs > phone3nm.criticalChargeFemtoCoulombs * 100.0)
    }

    @Test
    fun `eddy current Arago braking, Paschen 6kV arc, and busbar short-circuit force`() {
        val eddy = EddyCurrentAndElectricalBreakdownEngine.evaluateEddyCurrents(
            conductivitySPerM = 5.96e7,
            relativePermeability = 1.0,
            magneticFluxDensityTesla = 0.5,
            angularVelocityRadPerSec = 100.0,
            diskThicknessMeters = 0.005,
            activeRadiusMeters = 0.08,
        )
        assertTrue(eddy.skinDepthMeters in 0.01..0.02, "Copper skin depth at ~16 Hz is ~16.3 mm")
        assertTrue(eddy.brakingTorqueNewtonMeters > 0.0)
        assertTrue(eddy.inductionHeatingPowerWatts > 0.0)

        val arc6kV = EddyCurrentAndElectricalBreakdownEngine.evaluateArcAndShortCircuit(
            appliedVoltageVolts = 6_000.0,
            faultCurrentAmps = 2_000.0,
            gapMeters = 0.001,
            faultDurationSeconds = 0.2,
        )
        assertTrue(arc6kV.breakdownOccurs)
        assertTrue(arc6kV.arcPowerWatts > 10_000.0)
        assertTrue(arc6kV.busbarElectrodynamicForceNPerM > 1.0)
    }

    @Test
    fun `tin pest allotropy, graphene monolayer, cryogenics BEC, and Knudsen vacuum`() {
        val pureTin = SolidStateAllotropyAndCryoVacuumEngine.evaluateAllotropicTransition(
            temperatureKelvin = 240.0,
            equilibriumTransitionTempKelvin = 286.35,
            volumeExpansionFraction = 0.26,
            exposureTimeSeconds = 86_400.0,
            stabilizerSoluteFraction = 0.0,
        )
        val biAlloyTin = SolidStateAllotropyAndCryoVacuumEngine.evaluateAllotropicTransition(
            temperatureKelvin = 240.0,
            equilibriumTransitionTempKelvin = 286.35,
            volumeExpansionFraction = 0.26,
            exposureTimeSeconds = 86_400.0,
            stabilizerSoluteFraction = 0.005,
        )
        assertTrue(pureTin.crumblesToPowder)
        assertTrue(biAlloyTin.alloyStabilized)
        assertFalse(biAlloyTin.crumblesToPowder)

        val graphene = SolidStateAllotropyAndCryoVacuumEngine.evaluateTwoDMaterial(
            layerCount = 1,
            interlayerAdhesionJPerM2 = 0.35,
            appliedPeelEnergyJPerM2 = 0.5,
            inPlaneBondEnergyKjPerMol = 500.0,
        )
        assertTrue(graphene.exfoliationPossible)
        assertTrue(graphene.zeroBandgapSemimetal)
        assertTrue(graphene.inPlaneThermalConductivityWPerMK > 3_000.0)

        val cryo = SolidStateAllotropyAndCryoVacuumEngine.evaluateCryogenics(
            coldTempKelvin = 2.0,
            hotTempKelvin = 300.0,
            vdwA_PaM6PerMol2 = 0.00346,
            vdwB_M3PerMol = 2.38e-5,
            molarCp_JPerMolK = 20.8,
            bosonMassKg = 6.646e-27,
            numberDensityPerM3 = 2.18e28,
        )
        assertTrue(cryo.carnotCop < 0.01)
        assertTrue(cryo.isSuperfluidOrBec)
        assertTrue(cryo.dopplerLaserCoolingLimitKelvin < 0.001)

        val uhv = SolidStateAllotropyAndCryoVacuumEngine.evaluateVacuumChamber(
            pressurePa = 1.0e-7,
            temperatureKelvin = 300.0,
            molecularDiameterMeters = 3.7e-10,
            chamberCharacteristicLengthMeters = 0.5,
            chamberWallAreaM2 = 2.0,
            specificOutgassingPaM3PerSecM2 = 1.0e-8,
            pumpingSpeedM3PerSec = 0.5,
            outerGuardPressurePa = 1.0, // "vacuum inside vacuum" guard stage
        )
        assertEquals("FREE_MOLECULAR", uhv.flowRegime)
        assertTrue(uhv.knudsenNumber > 100.0)
    }

    @Test
    fun `ICE knock and Subaru rumble, Stribeck oil, hydraulic vapor lock, gyro precession, Mohr-Coulomb, and Euler buckling`() {
        val subaru = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateInternalCombustion(
            compressionRatio = 10.0,
            intakeTempKelvin = 300.0,
            fuelAutoignitionTempKelvin = 720.0,
            rpm = 900.0,
            cylinderCount = 4,
            exhaustHeaderLengthDiffMeters = 0.55,
        )
        assertFalse(subaru.suffersAutoignitionKnock)
        assertTrue(subaru.hasUnequalHeaderRumble)

        val coldOil = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateLubricationAndClearance(
            temperatureKelvin = 263.15,
            refViscosityAt373K_PaS = 0.012,
            viscousActivationEnergyJPerMol = 35_000.0,
            slidingSpeedRadPerSec = 50.0,
            bearingPressurePa = 2.0e6,
            coldClearanceMeters = 40.0e-6,
            partDiameterMeters = 0.08,
            innerExpansionCoeffPerK = 23.0e-6,
            outerExpansionCoeffPerK = 12.0e-6,
        )
        val warmOil = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateLubricationAndClearance(
            temperatureKelvin = 363.15,
            refViscosityAt373K_PaS = 0.012,
            viscousActivationEnergyJPerMol = 35_000.0,
            slidingSpeedRadPerSec = 50.0,
            bearingPressurePa = 2.0e6,
            coldClearanceMeters = 40.0e-6,
            partDiameterMeters = 0.08,
            innerExpansionCoeffPerK = 23.0e-6,
            outerExpansionCoeffPerK = 12.0e-6,
        )
        assertTrue(coldOil.dynamicViscosityPaS > warmOil.dynamicViscosityPaS * 10.0)

        val vaporLocked = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateHydraulicsAndCavitation(
            inputForceNewtons = 200.0,
            masterPistonAreaM2 = 0.0002,
            caliperPistonAreaM2 = 0.002,
            fluidTempKelvin = 520.0,
            fluidBoilingPointKelvin = 503.0,
            baseFrictionCoeff = 0.45,
            fadeOnsetTempKelvin = 450.0,
            fluidDensityKgPerM3 = 1_000.0,
            fluidWaveSpeedMPerS = 1_400.0,
            velocityChangeMPerS = 15.0,
            localStaticPressurePa = 101_325.0,
            fluidVaporPressurePa = 3_000.0,
        )
        assertTrue(vaporLocked.vaporLockBoiling)
        assertTrue(vaporLocked.outputForceNewtons < 200.0)
        assertTrue(vaporLocked.joukowskyWaterHammerPa > 1.0e7)
        assertTrue(vaporLocked.cavitating)

        val gyroPile = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateGyroImpactAndGeomechanics(
            momentOfInertiaKgM2 = 3.5,
            spinAngularVelocityRadPerSec = 130.0,
            precessionRateRadPerSec = 0.8,
            rotorDensityKgPerM3 = 7_850.0,
            rotorRadiusMeters = 0.45,
            hammerMassKg = 500.0,
            impactVelocityMPerS = 6.0,
            restitutionCoeffE = 0.3,
            impactDurationSeconds = 0.01,
            pileTipAreaM2 = 0.05,
            soilCohesionPa = 20_000.0,
            soilNormalStressPa = 50_000.0,
            soilFrictionAngleRad = 0.5,
        )
        assertTrue(gyroPile.gyroscopicPrecessionTorqueNm > 300.0)
        assertTrue(gyroPile.pilePenetratesSoil)

        val flatCardboard = EngineTribologyHydraulicsAndGeomechanicsEngine.eulerBucklingCriticalLoadNewtons(
            youngsModulusPa = 2.0e9,
            sectionWidthMeters = 0.3,
            sectionThicknessMeters = 0.001,
            columnLengthMeters = 0.5,
        )
        val corrugated = EngineTribologyHydraulicsAndGeomechanicsEngine.eulerBucklingCriticalLoadNewtons(
            youngsModulusPa = 2.0e9,
            sectionWidthMeters = 0.3,
            sectionThicknessMeters = 0.010,
            columnLengthMeters = 0.5,
        )
        assertTrue(corrugated > flatCardboard * 900.0, "10x thicker corrugated section boosts buckling load by 1000x")
    }

    @Test
    fun `organic electronics HOMO-LUMO, Dewar N-N ring strain, polymer scission, UPW 18_2 MOhm, and Semenov peninsula`() {
        val table = ElementTable.default()
        val c = table.require("C")
        val n = table.require("N")
        // Build Dewar-like 6-ring with transannular N1-N4 bridge (two fused 4-rings)
        val dewarBridge = MoleculeGraph(
            atoms = listOf(
                Atom(1, n), Atom(2, c), Atom(3, c), Atom(4, n), Atom(5, c), Atom(6, c),
            ),
            bonds = listOf(
                Bond(1, 2, BondOrder.SINGLE),
                Bond(2, 3, BondOrder.DOUBLE),
                Bond(3, 4, BondOrder.SINGLE),
                Bond(4, 5, BondOrder.SINGLE),
                Bond(5, 6, BondOrder.DOUBLE),
                Bond(6, 1, BondOrder.SINGLE),
                Bond(1, 4, BondOrder.SINGLE), // Dewar transannular N-N bridge
            ),
        )
        val strain = OrganicElectronicsAndRingStrainEngine.evaluateRingStrain(dewarBridge)
        assertEquals(4, strain.smallestRingSize)
        assertTrue(strain.thermallyUnstableValenceIsomer)

        val ct = OrganicElectronicsAndRingStrainEngine.evaluateChargeTransferAndMarcus(
            donorHomoEv = -4.6,
            acceptorLumoEv = -4.8,
        )
        assertTrue(ct.formsChargeTransferComplex)
        assertTrue(ct.marcusRateRelative > 0.0)

        val (finalMn, microplastic) = OrganicElectronicsAndRingStrainEngine.evaluatePolymerChainScission(
            initialMolecularWeightKgPerMol = 100.0,
            recyclingMeltCycles = 6,
            uvDoseMjPerM2 = 5.0,
        )
        assertTrue(finalMn < 20.0)
        assertTrue(microplastic)

        val upw = UltrapureWaterAndChainIgnitionEngine.evaluateUltrapureWater(
            ionicStrengthMolPerL = 0.0,
            metalIonConcentrationMolPerL = 1.0e-12,
        )
        assertTrue(upw.resistivityMOhmCm in 17.5..18.8, "UPW should be ~18.2 MOhm*cm, was ${upw.resistivityMOhmCm}")
        assertTrue(upw.aggressivelyLeachesMetals)
        assertTrue(upw.equilibriumPhWithAirCo2 in 5.4..5.8)

        val p4Glow = UltrapureWaterAndChainIgnitionEngine.evaluateChainIgnitionPeninsula(
            oxygenPartialPressurePa = 21_000.0,
            temperatureKelvin = 300.0,
        )
        val p4QuenchedHighO2 = UltrapureWaterAndChainIgnitionEngine.evaluateChainIgnitionPeninsula(
            oxygenPartialPressurePa = 120_000.0,
            temperatureKelvin = 300.0,
        )
        assertEquals("BRANCHED_CHAIN_PENINSULA", p4Glow.regime)
        assertTrue(p4Glow.chemiluminescenceIntensity > 0.5)
        assertEquals("ABOVE_SECOND_LIMIT_VOLUME_QUENCHED", p4QuenchedHighO2.regime)
        assertTrue(p4QuenchedHighO2.chemiluminescenceIntensity < 0.05)
    }

    @Test
    fun `diesel runaway ignores key cutoff until air is starved, solid-state battery dendrites and stack pressure, and dual-phase TPC 5-sigma discovery`() {
        val runaway = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateDieselRunaway(
            currentRpm = 3_000.0,
            redlineDestructionRpm = 7_500.0,
            crankshaftInertiaKgM2 = 0.35,
            uncontrolledIntakeFuelMassFlowKgPerSec = 0.008,
            fuelLowerHeatingValueJPerKg = 42.0e6,
            intakeOxygenMoleFraction = 0.21,
            intakeBlocked = false,
        )
        val choked = EngineTribologyHydraulicsAndGeomechanicsEngine.evaluateDieselRunaway(
            currentRpm = 3_000.0,
            redlineDestructionRpm = 7_500.0,
            crankshaftInertiaKgM2 = 0.35,
            uncontrolledIntakeFuelMassFlowKgPerSec = 0.008,
            fuelLowerHeatingValueJPerKg = 42.0e6,
            intakeOxygenMoleFraction = 0.21,
            intakeBlocked = true,
        )
        assertFalse(runaway.ignitionKeyCutoffStopsEngine)
        assertTrue(runaway.runawayActive)
        assertTrue(runaway.timeToOverspeedFailureSeconds!! > 0.0 && runaway.timeToOverspeedFailureSeconds!! < 2.0)
        assertTrue(choked.extinguishedByAirStarvation)
        assertFalse(choked.runawayActive)

        val unpressedCell = SolidStateBatteryAndElectroplatingEngine.evaluateSolidStateCell(
            temperatureKelvin = 298.15,
            activationEnergyEv = 0.32,
            preExponentialConductivitySKPerCm = 80_000.0,
            chargingCurrentDensityMaPerCm2 = 12.0,
            electrolyteThicknessMicrons = 50.0,
            electrolyteShearModulusGPa = 60.0,
            anodeShearModulusGPa = 4.2,
            stackPressureMPa = 0.2,
            electrodeVolumeBreathingFraction = 0.15,
            cycleCount = 200,
        )
        val pressedSlowCell = SolidStateBatteryAndElectroplatingEngine.evaluateSolidStateCell(
            temperatureKelvin = 298.15,
            activationEnergyEv = 0.32,
            preExponentialConductivitySKPerCm = 80_000.0,
            chargingCurrentDensityMaPerCm2 = 1.0,
            electrolyteThicknessMicrons = 50.0,
            electrolyteShearModulusGPa = 60.0,
            anodeShearModulusGPa = 4.2,
            stackPressureMPa = 5.0,
            electrodeVolumeBreathingFraction = 0.15,
            cycleCount = 200,
        )
        assertTrue(unpressedCell.dendritesNucleate)
        assertTrue(unpressedCell.contactLossDueToBreathing)
        assertFalse(pressedSlowCell.dendritesNucleate)
        assertFalse(pressedSlowCell.contactLossDueToBreathing)
        assertTrue(unpressedCell.interfacialResistanceOhmCm2 > pressedSlowCell.interfacialResistanceOhmCm2)

        val nr = ParticleDetectorAndCosmicBackgroundEngine.simulateDualPhaseTpcEvent(20.0, true, 0.8)
        val er = ParticleDetectorAndCosmicBackgroundEngine.simulateDualPhaseTpcEvent(20.0, false, 0.8)
        assertEquals("NUCLEAR_RECOIL_CANDIDATE", nr.reconstructedRecoilType)
        assertEquals("ELECTRONIC_RECOIL_BACKGROUND", er.reconstructedRecoilType)
        assertTrue(er.s2OverS1Ratio > nr.s2OverS1Ratio * 5.0)

        val anomaly = ParticleDetectorAndCosmicBackgroundEngine.evaluateDiscoverySignificance(
            signalEvents = 10.0,
            knownBackgroundEvents = 15.0,
            overburdenMetersWaterEquivalent = 4_300.0,
            targetMassTonnes = 7.0,
            exposureYears = 1.0,
        )
        val discovery = ParticleDetectorAndCosmicBackgroundEngine.evaluateDiscoverySignificance(
            signalEvents = 40.0,
            knownBackgroundEvents = 15.0,
            overburdenMetersWaterEquivalent = 4_300.0,
            targetMassTonnes = 7.0,
            exposureYears = 1.0,
        )
        assertTrue(anomaly.muonFluxReductionFactor < 1.0e-5)
        assertTrue(anomaly.significanceSigma < 3.0)
        assertEquals("DISCOVERY_5_SIGMA", discovery.classification)
    }

    @Test
    fun `2-level vs 3-level ruby vs 4-level laser population inversion, gain saturation, and lunar beam spread`() {
        val twoLevel = WaveOpticsAndLaserEngine.evaluateLaserGainAndInversion(
            levelScheme = 2,
            activeIonDensityPerM3 = 1.6e25,
            pumpRatePerSec = 5_000.0,
            metastableLifetimeSeconds = 0.003,
            stimulatedCrossSectionM2 = 2.5e-24,
            intracavityIntensityWPerM2 = 1.0e8,
            wavelengthNm = 694.3,
            cavityLengthMeters = 0.10,
        )
        val rubyWeakPump = WaveOpticsAndLaserEngine.evaluateLaserGainAndInversion(
            levelScheme = 3,
            activeIonDensityPerM3 = 1.6e25,
            pumpRatePerSec = 200.0, // W_p * tau = 0.6 < 1 -> no inversion
            metastableLifetimeSeconds = 0.003,
            stimulatedCrossSectionM2 = 2.5e-24,
            intracavityIntensityWPerM2 = 1.0e8,
            wavelengthNm = 694.3,
            cavityLengthMeters = 0.10,
        )
        val rubyFlashPump = WaveOpticsAndLaserEngine.evaluateLaserGainAndInversion(
            levelScheme = 3,
            activeIonDensityPerM3 = 1.6e25,
            pumpRatePerSec = 1_000.0, // W_p * tau = 3.0 > 1 -> inversion!
            metastableLifetimeSeconds = 0.003,
            stimulatedCrossSectionM2 = 2.5e-24,
            intracavityIntensityWPerM2 = 1.0e8,
            wavelengthNm = 694.3,
            cavityLengthMeters = 0.10,
        )
        val fourLevelWeakPump = WaveOpticsAndLaserEngine.evaluateLaserGainAndInversion(
            levelScheme = 4,
            activeIonDensityPerM3 = 1.6e25,
            pumpRatePerSec = 200.0,
            metastableLifetimeSeconds = 0.003,
            stimulatedCrossSectionM2 = 2.5e-24,
            intracavityIntensityWPerM2 = 1.0e8,
            wavelengthNm = 1064.0,
            cavityLengthMeters = 0.10,
        )
        assertFalse(twoLevel.inversionAchieved, "2-level optical pumping can never invert")
        assertFalse(rubyWeakPump.inversionAchieved, "3-level ruby needs >50% pumped (W_p*tau > 1)")
        assertTrue(rubyFlashPump.inversionAchieved)
        assertTrue(rubyFlashPump.saturatedGainPerMeter < rubyFlashPump.smallSignalGainPerMeter)
        assertTrue(fourLevelWeakPump.inversionAchieved, "4-level laser inverts even at weak pump")

        // Earth-to-Moon (384,400 km) 1-meter telescope beam waist -> ~85 m diffraction-limited radius
        val lunarSpot = WaveOpticsAndLaserEngine.evaluateGaussianBeamPropagation(
            wavelengthNm = 694.3,
            initialBeamWaistMeters = 0.05,
            distanceMeters = 384_400_000.0,
            beamPowerWatts = 1.0e6,
        )
        assertTrue(lunarSpot.beamRadiusAtDistanceMeters > 1_500.0, "5 cm ruby beam spreads to >1.5 km radius on Moon")
    }

    @Test
    fun `hypersonic blunt-body Sutton-Graves heating, plasma radio blackout, Vieille solid burn law, and elastomer Tg embrittlement`() {
        val sharpNose = SupersonicAerothermodynamicsEngine.evaluateHypersonicHeatingAndBlackout(
            speedMetersPerSec = 6_800.0,
            ambientDensityKgPerM3 = 2.0e-4,
            noseRadiusMeters = 0.05,
        )
        val bluntNose = SupersonicAerothermodynamicsEngine.evaluateHypersonicHeatingAndBlackout(
            speedMetersPerSec = 6_800.0,
            ambientDensityKgPerM3 = 2.0e-4,
            noseRadiusMeters = 0.80,
        )
        assertTrue(bluntNose.convectiveHeatFluxWPerM2 < sharpNose.convectiveHeatFluxWPerM2 * 0.3)
        assertTrue(bluntNose.radiativeEquilibriumTempKelvin > 1_300.0)
        assertTrue(bluntNose.effectivePorousConductivityWPerMK < 0.15)
        assertTrue(bluntNose.radioBlackoutOccurs)

        val stableSolid = SupersonicAerothermodynamicsEngine.evaluateSolidPropellantBurnLaw(
            chamberPressurePa = 6.0e6,
            burnRateCoeffA = 0.005,
            pressureExponentN = 0.35,
        )
        val runawaySolid = SupersonicAerothermodynamicsEngine.evaluateSolidPropellantBurnLaw(
            chamberPressurePa = 6.0e6,
            burnRateCoeffA = 0.005,
            pressureExponentN = 1.1,
        )
        assertFalse(stableSolid.canBeThrottledOff)
        assertFalse(stableSolid.pressureRunawayUnstable)
        assertTrue(runawaySolid.pressureRunawayUnstable)

        val coldSeal = SupersonicAerothermodynamicsEngine.evaluateElastomerGlassTransition(
            temperatureKelvin = 270.0,
            glassTransitionTempKelvin = 272.0,
        )
        val warmSeal = SupersonicAerothermodynamicsEngine.evaluateElastomerGlassTransition(
            temperatureKelvin = 300.0,
            glassTransitionTempKelvin = 272.0,
        )
        assertTrue(coldSeal.isGlassyBrittle)
        assertFalse(coldSeal.sealComplianceRetained)
        assertTrue(warmSeal.sealComplianceRetained)
        assertTrue(coldSeal.effectiveYoungsModulusPa > warmSeal.effectiveYoungsModulusPa * 50.0)
    }
}
