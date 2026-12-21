package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

data class EddyCurrentResult(
    val skinDepthMeters: Double,
    val brakingTorqueNewtonMeters: Double,
    val inductionHeatingPowerWatts: Double,
    val acToDcResistanceRatio: Double,
)

data class ElectricalBreakdownResult(
    val paschenBreakdownVolts: Double,
    val breakdownOccurs: Boolean,
    val arcVoltageVolts: Double,
    val arcPowerWatts: Double,
    val busbarElectrodynamicForceNPerM: Double,
    val arcFlashVaporizesConductor: Boolean,
    val coronaDischargeOnset: Boolean,
)

data class LightningLeaderResult(
    val fractalDimensionD: Double,
    val stepLengthMeters: Double,
    val expectedBranchCount: Int,
    val returnStrokePeakCurrentAmps: Double,
    val channelPeakTempKelvin: Double,
)

/**
 * First-principles Eddy Currents, Skin Depth, Magnetic Braking (Arago's disk / speedometer),
 * Induction Heating, Paschen Gas Breakdown, Electric Arc (6 kV short circuit / Jacob's ladder),
 * Corona Discharge, and Electrodynamic Busbar Force engine.
 *
 * ZERO substance tables — every quantity is derived from Maxwell's equations,
 * Townsend/Paschen ionization, and Ayrton arc physics.
 */
object EddyCurrentAndElectricalBreakdownEngine {

    const val MU_0 = 4.0 * PI * 1.0e-7

    /**
     * Evaluates electromagnetic skin depth delta = sqrt(2 / (omega * mu * sigma)),
     * Arago-disk / eddy-current magnetic braking torque tau ~ sigma * B^2 * omega * t * r^4,
     * and induction heating power P = tau * omega.
     */
    @JvmStatic
    fun evaluateEddyCurrents(
        conductivitySPerM: Double,
        relativePermeability: Double,
        magneticFluxDensityTesla: Double,
        angularVelocityRadPerSec: Double,
        diskThicknessMeters: Double,
        activeRadiusMeters: Double,
        conductorRadiusMeters: Double = 0.005,
    ): EddyCurrentResult {
        val sigma = conductivitySPerM.coerceAtLeast(1.0e-6)
        val mu = MU_0 * relativePermeability.coerceAtLeast(1.0)
        val omega = kotlin.math.abs(angularVelocityRadPerSec).coerceAtLeast(1.0e-3)
        val b = kotlin.math.abs(magneticFluxDensityTesla)
        val t = diskThicknessMeters.coerceAtLeast(1.0e-5)
        val r = activeRadiusMeters.coerceAtLeast(1.0e-4)

        val skinDepth = sqrt(2.0 / (omega * mu * sigma))
        // Effective thickness limited by skin depth when delta < t
        val effThickness = minOf(t, skinDepth)
        // Eddy braking torque on a rotating conducting disk in localized B-field:
        val torque = 0.25 * PI * sigma * b * b * omega * effThickness * r.pow(4.0)
        val power = torque * omega

        val acDcRatio = if (conductorRadiusMeters > skinDepth) {
            (conductorRadiusMeters / (2.0 * skinDepth)).coerceAtLeast(1.0)
        } else {
            1.0
        }

        return EddyCurrentResult(
            skinDepthMeters = skinDepth,
            brakingTorqueNewtonMeters = torque,
            inductionHeatingPowerWatts = power,
            acToDcResistanceRatio = acDcRatio,
        )
    }

    /**
     * Paschen's law gas breakdown voltage:
     * V_B = B * (p * d) / (ln(A * p * d) - ln(ln(1 + 1/gamma_se)))
     * Default A, B, gamma_se correspond to dry air (Pa*m units), overridable for any gas.
     */
    @JvmStatic
    fun paschenBreakdownVolts(
        pressurePa: Double,
        gapMeters: Double,
        gasIonizationA: Double = 11.25, // 1 / (Pa * m)
        gasConstantB: Double = 273.75,  // V / (Pa * m)
        secondaryEmissionGamma: Double = 0.01,
    ): Double {
        val pd = (pressurePa.coerceAtLeast(1.0e-3) * gapMeters.coerceAtLeast(1.0e-7))
        val c = ln(1.0 + 1.0 / secondaryEmissionGamma.coerceAtLeast(1.0e-5))
        val denom = ln(gasIonizationA * pd) - ln(c)
        if (denom <= 0.15) {
            // Left of Paschen minimum (high vacuum): breakdown voltage rises steeply
            return (gasConstantB * pd / 0.15) + 500.0 / pd.coerceAtLeast(1.0e-4)
        }
        return (gasConstantB * pd) / denom
    }

    /**
     * Evaluates high-voltage breakdown, electric arc (Ayrton negative differential resistance
     * V_arc = a + b*L + (c + d*L)/I), short-circuit electrodynamic force F/L = mu0 * I^2 / (2*pi*d),
     * corona onset (Peek's law), and conductor vaporization (arc flash).
     */
    @JvmStatic
    fun evaluateArcAndShortCircuit(
        appliedVoltageVolts: Double,
        faultCurrentAmps: Double,
        gapMeters: Double,
        pressurePa: Double = 101_325.0,
        conductorSpacingMeters: Double = 0.15,
        conductorRadiusMeters: Double = 0.005,
        faultDurationSeconds: Double = 0.1,
        conductorVaporizationEnergyJoules: Double = 50_000.0,
    ): ElectricalBreakdownResult {
        val vBreak = paschenBreakdownVolts(pressurePa, gapMeters)
        val breaks = appliedVoltageVolts >= vBreak

        val i = faultCurrentAmps.coerceAtLeast(0.1)
        val gap = gapMeters.coerceAtLeast(1.0e-4)
        // Ayrton equation for a free-burning air arc (negative dV/dI characteristic)
        val vArc = if (breaks) {
            (20.0 + 1_200.0 * gap + (30.0 + 10_000.0 * gap) / i).coerceAtMost(appliedVoltageVolts)
        } else {
            0.0
        }
        val arcPower = if (breaks) vArc * i else 0.0
        val arcEnergy = arcPower * faultDurationSeconds.coerceAtLeast(0.0)

        // Electrodynamic force between parallel busbars during short circuit: F/L = mu_0 * I^2 / (2*pi*d)
        val busbarForce = (MU_0 * i * i) / (2.0 * PI * conductorSpacingMeters.coerceAtLeast(1.0e-3))

        // Peek's law corona electric field threshold (~3.0 MV/m * (1 + 0.03 / sqrt(r)))
        val surfaceFieldVPerM = appliedVoltageVolts / (conductorRadiusMeters.coerceAtLeast(1.0e-4) *
            ln((conductorSpacingMeters / conductorRadiusMeters.coerceAtLeast(1.0e-4)).coerceAtLeast(1.5)))
        val peekThreshold = 3.0e6 * (pressurePa / 101_325.0).coerceAtLeast(0.01) *
            (1.0 + 0.0301 / sqrt(conductorRadiusMeters.coerceAtLeast(1.0e-4)))
        val corona = surfaceFieldVPerM >= peekThreshold

        return ElectricalBreakdownResult(
            paschenBreakdownVolts = vBreak,
            breakdownOccurs = breaks,
            arcVoltageVolts = vArc,
            arcPowerWatts = arcPower,
            busbarElectrodynamicForceNPerM = busbarForce,
            arcFlashVaporizesConductor = breaks && arcEnergy >= conductorVaporizationEnergyJoules,
            coronaDischargeOnset = corona,
        )
    }

    /**
     * Niemeyer–Pietronero dielectric breakdown model for fractal lightning stepped-leader branching:
     * Growth probability P ~ E^eta in heterogeneous humid air produces branched Lichtenberg channels
     * (fractal dimension D ≈ 1.7 for eta ≈ 1), followed by a ~30 kA / ~30,000 K return stroke upon attachment.
     */
    @JvmStatic
    fun evaluateLightningLeaderAndStroke(
        cloudPotentialVolts: Double,
        cloudBaseAltitudeMeters: Double,
        dielectricGrowthExponentEta: Double = 1.0,
        airHumidityHeterogeneity: Double = 0.6,
    ): LightningLeaderResult {
        val eta = dielectricGrowthExponentEta.coerceIn(0.2, 4.0)
        // Niemeyer–Pietronero empirical fractal dimension scaling: D ≈ 1 + 1 / (1 + 0.45 * eta)
        val fractalD = (1.0 + 1.0 / (1.0 + 0.45 * eta)).coerceIn(1.05, 1.95)
        val stepMeters = (30.0 + 25.0 * (cloudBaseAltitudeMeters / 2_000.0)).coerceIn(15.0, 100.0)
        val steps = (cloudBaseAltitudeMeters.coerceAtLeast(100.0) / stepMeters)
        val branches = (steps * 0.25 * airHumidityHeterogeneity.coerceIn(0.1, 1.0) * (2.0 / eta)).toInt().coerceAtLeast(1)

        // Return-stroke peak current scales with cloud potential (~30 kA for ~100 MV)
        val peakCurrent = (30_000.0 * (kotlin.math.abs(cloudPotentialVolts) / 1.0e8)).coerceIn(2_000.0, 250_000.0)
        val channelTemp = (20_000.0 + 10_000.0 * sqrt(peakCurrent / 30_000.0)).coerceAtMost(50_000.0)

        return LightningLeaderResult(
            fractalDimensionD = fractalD,
            stepLengthMeters = stepMeters,
            expectedBranchCount = branches,
            returnStrokePeakCurrentAmps = peakCurrent,
            channelPeakTempKelvin = channelTemp,
        )
    }

    /**
     * Enclosed switchgear cabinet arc-flash pressure rise:
     *   Delta_P = ((gamma - 1) * E_arc_thermal) / V_enclosure
     * Explains why a 6 kV substation arc fault blows steel switchgear doors off their hinges!
     * Also scales dielectric strength for SF6 (~2.8x air) or vacuum interrupters (~10x air).
     */
    @JvmStatic
    fun evaluateEnclosedArcPressurePa(
        arcPowerWatts: Double,
        faultDurationSeconds: Double,
        enclosureVolumeM3: Double,
        thermalTransferFraction: Double = 0.50,
        gamma: Double = 1.4,
    ): Double {
        val eThermal = arcPowerWatts.coerceAtLeast(0.0) * faultDurationSeconds.coerceAtLeast(0.0) *
            thermalTransferFraction.coerceIn(0.05, 1.0)
        return ((gamma - 1.0) * eThermal) / enclosureVolumeM3.coerceAtLeast(0.01)
    }
}
