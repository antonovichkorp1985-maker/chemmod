package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

data class IceCycleAndAcousticResult(
    val thermalEfficiency: Double,
    val compressionEndTempKelvin: Double,
    val suffersAutoignitionKnock: Boolean,
    val primaryFiringFrequencyHz: Double,
    val headerPhaseShiftRad: Double,
    val hasUnequalHeaderRumble: Boolean,
)

data class DieselRunawayResult(
    val ignitionKeyCutoffStopsEngine: Boolean,
    val runawayActive: Boolean,
    val angularAccelerationRadPerSec2: Double,
    val timeToOverspeedFailureSeconds: Double?,
    val extinguishedByAirStarvation: Boolean,
)

data class TribologyAndLubricationResult(
    val dynamicViscosityPaS: Double,
    val sommerfeldNumber: Double,
    val lubricationRegime: String,
    val frictionCoefficient: Double,
    val thermalClearanceMeters: Double,
    val seizureRisk: Boolean,
)

data class HydraulicAndCavitationResult(
    val outputForceNewtons: Double,
    val hydraulicPressurePa: Double,
    val vaporLockBoiling: Boolean,
    val fadedFrictionCoeff: Double,
    val joukowskyWaterHammerPa: Double,
    val cavitationNumber: Double,
    val cavitating: Boolean,
)

data class GyroImpactAndSoilResult(
    val flywheelEnergyJoules: Double,
    val gyroscopicPrecessionTorqueNm: Double,
    val centrifugalHoopStressPa: Double,
    val impactPeakForceNewtons: Double,
    val mohrCoulombSoilShearStrengthPa: Double,
    val pilePenetratesSoil: Boolean,
    val griffithCriticalStressPa: Double,
)

/**
 * First-principles Internal Combustion Thermodynamics (Otto/Diesel/Knock/Exhaust Acoustics),
 * Tribology & Lubrication (Arrhenius–Andrade viscosity, Stribeck curve, Non-Newtonian rheology,
 * differential thermal clearance), Hydraulics (Pascal, Vapor Lock, Brake Fade, Joukowsky Water Hammer,
 * Cavitation), Gyroscopic Rigid-Body Dynamics, Impact Mechanics, Mohr–Coulomb Geomechanics,
 * and Griffith Fracture / Fatigue engine.
 *
 * ZERO hardcoded vehicle or part tables.
 */
object EngineTribologyHydraulicsAndGeomechanicsEngine {

    /**
     * Evaluates ideal Otto/Diesel thermodynamic efficiency, compression end temperature,
     * autoignition knock vs fuel octane resistance, firing frequency, and unequal-length exhaust header
     * pulse phase interference (e.g. boxer engine ~7 Hz rumble when delta_phi approaches pi/2..pi).
     */
    @JvmStatic
    fun evaluateInternalCombustion(
        compressionRatio: Double,
        intakeTempKelvin: Double,
        fuelAutoignitionTempKelvin: Double,
        rpm: Double,
        cylinderCount: Int,
        fourStroke: Boolean = true,
        isDiesel: Boolean = false,
        dieselCutoffRatio: Double = 2.0,
        exhaustHeaderLengthDiffMeters: Double = 0.0,
        exhaustSpeedOfSoundMPerS: Double = 550.0,
        gamma: Double = 1.35,
    ): IceCycleAndAcousticResult {
        val rc = compressionRatio.coerceAtLeast(2.0)
        val eff = if (!isDiesel) {
            1.0 - rc.pow(1.0 - gamma)
        } else {
            val rho = dieselCutoffRatio.coerceAtLeast(1.05)
            1.0 - rc.pow(1.0 - gamma) * ((rho.pow(gamma) - 1.0) / (gamma * (rho - 1.0)))
        }

        val tComp = intakeTempKelvin.coerceAtLeast(150.0) * rc.pow(gamma - 1.0)
        val knocks = !isDiesel && tComp >= fuelAutoignitionTempKelvin

        val strokesFactor = if (fourStroke) 2.0 else 1.0
        val firingHz = (rpm.coerceAtLeast(0.0) / 60.0) * (cylinderCount.coerceAtLeast(1) / strokesFactor)
        val deltaPhi = (2.0 * PI * firingHz * kotlin.math.abs(exhaustHeaderLengthDiffMeters)) /
            exhaustSpeedOfSoundMPerS.coerceAtLeast(50.0)
        val rumble = kotlin.math.abs(exhaustHeaderLengthDiffMeters) > 0.15 && deltaPhi > 0.15

        return IceCycleAndAcousticResult(
            thermalEfficiency = eff.coerceIn(0.0, 0.85),
            compressionEndTempKelvin = tComp,
            suffersAutoignitionKnock = knocks,
            primaryFiringFrequencyHz = firingHz,
            headerPhaseShiftRad = deltaPhi,
            hasUnequalHeaderRumble = rumble,
        )
    }

    /**
     * Compression-ignition (Diesel) Runaway physics:
     * With no throttle plate and no spark plug, shutting off injectors (key OFF) does NOT stop combustion
     * if external fuel vapor or turbo oil mist enters the intake above autoignition compression temperature.
     * Positive feedback (RPM -> oil pressure & intake airflow -> more ingested oil) accelerates crankshaft
     * until mechanical overspeed failure unless intake oxygen is choked below ~12% or air is blocked.
     */
    @JvmStatic
    fun evaluateDieselRunaway(
        currentRpm: Double,
        redlineDestructionRpm: Double,
        crankshaftInertiaKgM2: Double,
        uncontrolledIntakeFuelMassFlowKgPerSec: Double,
        fuelLowerHeatingValueJPerKg: Double,
        intakeOxygenMoleFraction: Double,
        intakeBlocked: Boolean,
        mechanicalLoadTorqueNm: Double = 40.0,
        thermalEfficiency: Double = 0.38,
    ): DieselRunawayResult {
        val airStarved = intakeBlocked || intakeOxygenMoleFraction < 0.12
        val omega = (currentRpm.coerceAtLeast(100.0) * 2.0 * PI) / 60.0
        val omegaRedline = (redlineDestructionRpm.coerceAtLeast(currentRpm + 100.0) * 2.0 * PI) / 60.0

        val runawayPowerWatts = if (airStarved) {
            0.0
        } else {
            uncontrolledIntakeFuelMassFlowKgPerSec.coerceAtLeast(0.0) *
                fuelLowerHeatingValueJPerKg.coerceAtLeast(0.0) *
                thermalEfficiency.coerceIn(0.05, 0.6)
        }
        val combustionTorque = runawayPowerWatts / omega
        val netTorque = combustionTorque - mechanicalLoadTorqueNm.coerceAtLeast(0.0)
        val alpha = netTorque / crankshaftInertiaKgM2.coerceAtLeast(0.05)

        val runaway = !airStarved && alpha > 0.0
        val timeToFailure = if (runaway) {
            ((omegaRedline - omega).coerceAtLeast(0.0)) / alpha
        } else {
            null
        }
        val keyStops = uncontrolledIntakeFuelMassFlowKgPerSec <= 1.0e-6 || airStarved

        return DieselRunawayResult(
            ignitionKeyCutoffStopsEngine = keyStops,
            runawayActive = runaway,
            angularAccelerationRadPerSec2 = alpha,
            timeToOverspeedFailureSeconds = timeToFailure,
            extinguishedByAirStarvation = airStarved,
        )
    }

    /**
     * Arrhenius–Andrade lubricant viscosity eta(T) = eta_0 * exp(E_visc / (R * T)),
     * Stribeck curve friction regime (BOUNDARY -> MIXED -> HYDRODYNAMIC) vs Sommerfeld number,
     * and differential thermal expansion clearance between inner piston/shaft and outer cylinder/bore.
     */
    @JvmStatic
    fun evaluateLubricationAndClearance(
        temperatureKelvin: Double,
        refViscosityAt373K_PaS: Double,
        viscousActivationEnergyJPerMol: Double,
        slidingSpeedRadPerSec: Double,
        bearingPressurePa: Double,
        coldClearanceMeters: Double,
        partDiameterMeters: Double,
        innerExpansionCoeffPerK: Double,
        outerExpansionCoeffPerK: Double,
        referenceTempKelvin: Double = 293.15,
    ): TribologyAndLubricationResult {
        val t = temperatureKelvin.coerceAtLeast(150.0)
        val rGas = 8.314462618
        val eta = refViscosityAt373K_PaS.coerceAtLeast(1.0e-5) *
            exp((viscousActivationEnergyJPerMol / rGas) * (1.0 / t - 1.0 / 373.15))

        val sommerfeld = (eta * kotlin.math.abs(slidingSpeedRadPerSec)) / bearingPressurePa.coerceAtLeast(1.0)
        val (regime, mu) = when {
            sommerfeld < 1.0e-7 -> "BOUNDARY" to 0.12
            sommerfeld < 5.0e-6 -> "MIXED" to (0.015 + 0.105 * exp(-sommerfeld / 1.0e-6))
            else -> "HYDRODYNAMIC" to (0.004 + 0.002 * sqrt(sommerfeld / 5.0e-6)).coerceAtMost(0.05)
        }

        val dT = t - referenceTempKelvin
        val clearance = coldClearanceMeters - partDiameterMeters * (innerExpansionCoeffPerK - outerExpansionCoeffPerK) * dT
        val seizure = clearance <= 0.0

        return TribologyAndLubricationResult(
            dynamicViscosityPaS = eta,
            sommerfeldNumber = sommerfeld,
            lubricationRegime = regime,
            frictionCoefficient = mu,
            thermalClearanceMeters = clearance,
            seizureRisk = seizure,
        )
    }

    /**
     * Non-Newtonian Ostwald–de Waele power-law + Bingham plastic apparent shear stress:
     * tau = tau_y + K * gamma_dot^n (n < 1 shear-thinning oil/blood, n > 1 shear-thickening).
     */
    @JvmStatic
    fun nonNewtonianShearStressPa(
        yieldStressPa: Double,
        consistencyIndexK: Double,
        shearRatePerSec: Double,
        flowBehaviorIndexN: Double,
    ): Double = yieldStressPa.coerceAtLeast(0.0) +
        consistencyIndexK.coerceAtLeast(0.0) * shearRatePerSec.coerceAtLeast(0.0).pow(flowBehaviorIndexN.coerceAtLeast(0.05))

    /**
     * Hydraulic brake & fluid transient physics:
     * - Pascal's law force multiplication F_out = F_in * (A_out / A_in)
     * - Brake fluid vapor lock when T_fluid >= T_boil
     * - Thermal brake fade mu(T)
     * - Joukowsky water hammer deltaP = rho * c * delta_v
     * - Cavitation number sigma = (P - P_vapor) / (0.5 * rho * v^2)
     */
    @JvmStatic
    fun evaluateHydraulicsAndCavitation(
        inputForceNewtons: Double,
        masterPistonAreaM2: Double,
        caliperPistonAreaM2: Double,
        fluidTempKelvin: Double,
        fluidBoilingPointKelvin: Double,
        baseFrictionCoeff: Double,
        fadeOnsetTempKelvin: Double,
        fluidDensityKgPerM3: Double,
        fluidWaveSpeedMPerS: Double,
        velocityChangeMPerS: Double,
        localStaticPressurePa: Double,
        fluidVaporPressurePa: Double,
    ): HydraulicAndCavitationResult {
        val pHyd = inputForceNewtons.coerceAtLeast(0.0) / masterPistonAreaM2.coerceAtLeast(1.0e-7)
        val vaporLock = fluidTempKelvin >= fluidBoilingPointKelvin
        // Compressible vapor bubbles collapse hydraulic stiffness (vapor lock -> near-zero transmitted force)
        val fOut = if (vaporLock) pHyd * caliperPistonAreaM2 * 0.05 else pHyd * caliperPistonAreaM2

        val overheat = (fluidTempKelvin - fadeOnsetTempKelvin).coerceAtLeast(0.0)
        val muFaded = baseFrictionCoeff * exp(-overheat / 250.0)

        val waterHammer = fluidDensityKgPerM3.coerceAtLeast(1.0) *
            fluidWaveSpeedMPerS.coerceAtLeast(10.0) * kotlin.math.abs(velocityChangeMPerS)

        val qDyn = 0.5 * fluidDensityKgPerM3.coerceAtLeast(1.0) * velocityChangeMPerS * velocityChangeMPerS
        val cavNum = if (qDyn > 1.0e-6) (localStaticPressurePa - fluidVaporPressurePa) / qDyn else 100.0
        val cavitating = cavNum < 1.0

        return HydraulicAndCavitationResult(
            outputForceNewtons = fOut,
            hydraulicPressurePa = pHyd,
            vaporLockBoiling = vaporLock,
            fadedFrictionCoeff = muFaded,
            joukowskyWaterHammerPa = waterHammer,
            cavitationNumber = cavNum,
            cavitating = cavitating,
        )
    }

    /**
     * Rotating rigid-body gyroscopic precession (WW1 rotary engine / flywheel / gyrocompass),
     * centrifugal rotor burst stress (sigma = rho * omega^2 * r^2), impact mechanics (pile driver),
     * Mohr–Coulomb soil shear strength (tau = c + sigma_n * tan(phi)), and Griffith fracture mechanics.
     */
    @JvmStatic
    fun evaluateGyroImpactAndGeomechanics(
        momentOfInertiaKgM2: Double,
        spinAngularVelocityRadPerSec: Double,
        precessionRateRadPerSec: Double,
        rotorDensityKgPerM3: Double,
        rotorRadiusMeters: Double,
        hammerMassKg: Double,
        impactVelocityMPerS: Double,
        restitutionCoeffE: Double,
        impactDurationSeconds: Double,
        pileTipAreaM2: Double,
        soilCohesionPa: Double,
        soilNormalStressPa: Double,
        soilFrictionAngleRad: Double,
        fractureToughnessPaSqrtM: Double = 30.0e6,
        crackHalfLengthMeters: Double = 0.001,
    ): GyroImpactAndSoilResult {
        val i = momentOfInertiaKgM2.coerceAtLeast(0.0)
        val w = spinAngularVelocityRadPerSec
        val energy = 0.5 * i * w * w
        val gyroTorque = kotlin.math.abs(i * w * precessionRateRadPerSec)
        val hoopStress = rotorDensityKgPerM3.coerceAtLeast(0.0) * w * w * rotorRadiusMeters.coerceAtLeast(0.0).pow(2.0)

        // Impact impulse delta_p = m * v * (1 + e), peak triangular force = 2 * delta_p / dt
        val e = restitutionCoeffE.coerceIn(0.0, 1.0)
        val peakForce = (2.0 * hammerMassKg.coerceAtLeast(0.0) * kotlin.math.abs(impactVelocityMPerS) * (1.0 + e)) /
            impactDurationSeconds.coerceAtLeast(1.0e-5)

        val mohrCoulomb = soilCohesionPa.coerceAtLeast(0.0) +
            soilNormalStressPa.coerceAtLeast(0.0) * tan(soilFrictionAngleRad.coerceIn(0.0, 1.4))
        val tipStress = peakForce / pileTipAreaM2.coerceAtLeast(1.0e-5)
        val penetrates = tipStress > mohrCoulomb

        // Griffith / Irwin critical fracture stress: sigma_c = K_IC / sqrt(pi * a)
        val griffithStress = fractureToughnessPaSqrtM.coerceAtLeast(1.0) /
            sqrt(PI * crackHalfLengthMeters.coerceAtLeast(1.0e-7))

        return GyroImpactAndSoilResult(
            flywheelEnergyJoules = energy,
            gyroscopicPrecessionTorqueNm = gyroTorque,
            centrifugalHoopStressPa = hoopStress,
            impactPeakForceNewtons = peakForce,
            mohrCoulombSoilShearStrengthPa = mohrCoulomb,
            pilePenetratesSoil = penetrates,
            griffithCriticalStressPa = griffithStress,
        )
    }

    /**
     * Euler column buckling critical load: P_cr = pi^2 * E * I / (K * L)^2,
     * where rectangular/corrugated section second moment of area I = b * h^3 / 12 (scales as h^3!).
     * Explains why folding/corrugating thin cardboard/sheet metal raises buckling load by orders of magnitude.
     */
    @JvmStatic
    fun eulerBucklingCriticalLoadNewtons(
        youngsModulusPa: Double,
        sectionWidthMeters: Double,
        sectionThicknessMeters: Double,
        columnLengthMeters: Double,
        effectiveLengthFactorK: Double = 1.0, // 1.0 pinned-pinned, 0.5 fixed-fixed, 2.0 cantilever
    ): Double {
        val iArea = (sectionWidthMeters.coerceAtLeast(1.0e-5) * sectionThicknessMeters.coerceAtLeast(1.0e-5).pow(3.0)) / 12.0
        val kL = (effectiveLengthFactorK.coerceAtLeast(0.5) * columnLengthMeters.coerceAtLeast(1.0e-3))
        return (PI * PI * youngsModulusPa.coerceAtLeast(1.0) * iArea) / (kL * kL)
    }

    /**
     * V-Twin shared-crankpin firing cadence kinematics (e.g. 45-deg Harley V-Twin):
     * A 4-stroke cycle is 720 deg; with two cylinders on one crankpin at bank angle alpha,
     * firing intervals are (360 - alpha) deg and (360 + alpha) deg (e.g. 315° / 405° -> "potato-potato" rhythm).
     */
    @JvmStatic
    fun evaluateVTwinFiringCadence(bankAngleDegrees: Double): Triple<Double, Double, Boolean> {
        val alpha = bankAngleDegrees.coerceIn(0.0, 180.0)
        val interval1 = 360.0 - alpha
        val interval2 = 360.0 + alpha
        val unevenPotatoCadence = kotlin.math.abs(interval2 - interval1) >= 40.0
        return Triple(interval1, interval2, unevenPotatoCadence)
    }
}
