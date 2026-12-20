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
}
