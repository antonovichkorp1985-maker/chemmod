package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.pow

data class PorousAndMembraneResult(
    val darcySuperficialVelocityMPerS: Double,
    val ergunPressureDropPa: Double,
    val osmoticPressurePa: Double,
    val reverseOsmosisFluxMPerS: Double,
    val reverseOsmosisActive: Boolean,
)

data class SettlingAndGranularResult(
    val stokesSettlingVelocityMPerS: Double,
    val minimumFluidizationVelocityMPerS: Double,
    val bedIsFluidized: Boolean,
    val angleOfReposeDeg: Double,
    val janssenSiloBottomPressurePa: Double,
    val hopperArchingClogRisk: Boolean,
)

/**
 * First-principles Porous Media (Darcy / Ergun), Osmosis & Membrane Separation (van 't Hoff / RO),
 * Particle Settling (Stokes), Fluidized Beds, and Granular Silo / Arching Mechanics engine.
 *
 * ZERO substance tables.
 */
object PorousMembraneAndGranularEngine {

    const val R_GAS = 8.314462618
    const val G0 = 9.80665

    /**
     * Darcy filtration, Ergun packed-bed pressure drop (viscous + inertial),
     * van 't Hoff osmotic pressure Pi = i * M * R * T, and Reverse Osmosis permeate flux.
     */
    @JvmStatic
    fun evaluatePorousAndMembrane(
        permeabilityM2: Double,
        fluidViscosityPaS: Double,
        fluidDensityKgPerM3: Double,
        bedLengthMeters: Double,
        appliedPressureDropPa: Double,
        particleDiameterMeters: Double,
        bedVoidFraction: Double,
        vanTHoffFactorI: Double,
        soluteMolarityMolPerL: Double,
        temperatureKelvin: Double,
        membranePermeabilityMPerSPa: Double = 1.0e-11,
    ): PorousAndMembraneResult {
        val mu = fluidViscosityPaS.coerceAtLeast(1.0e-6)
        val l = bedLengthMeters.coerceAtLeast(1.0e-4)
        val dP = appliedPressureDropPa.coerceAtLeast(0.0)

        val vDarcy = (permeabilityM2.coerceAtLeast(1.0e-18) / mu) * (dP / l)

        // Ergun equation for packed catalyst/sand bed at superficial velocity vDarcy
        val eps = bedVoidFraction.coerceIn(0.15, 0.90)
        val dp = particleDiameterMeters.coerceAtLeast(1.0e-6)
        val viscousTerm = 150.0 * mu * vDarcy * (1.0 - eps).pow(2.0) / (eps.pow(3.0) * dp * dp)
        val inertialTerm = 1.75 * fluidDensityKgPerM3.coerceAtLeast(0.1) * vDarcy * vDarcy * (1.0 - eps) / (eps.pow(3.0) * dp)
        val ergunDp = (viscousTerm + inertialTerm) * l

        // van 't Hoff osmotic pressure: concentration in mol/m^3 = 1000 * mol/L
        val cMolPerM3 = soluteMolarityMolPerL.coerceAtLeast(0.0) * 1_000.0
        val piOsm = vanTHoffFactorI.coerceAtLeast(1.0) * cMolPerM3 * R_GAS * temperatureKelvin.coerceAtLeast(200.0)
        val netRoDp = (dP - piOsm).coerceAtLeast(0.0)
        val roFlux = membranePermeabilityMPerSPa * netRoDp

        return PorousAndMembraneResult(
            darcySuperficialVelocityMPerS = vDarcy,
            ergunPressureDropPa = ergunDp,
            osmoticPressurePa = piOsm,
            reverseOsmosisFluxMPerS = roFlux,
            reverseOsmosisActive = dP > piOsm,
        )
    }

    /**
     * Stokes settling velocity, minimum fluidization velocity (Ergun-buoyancy balance),
     * granular angle of repose, Janssen silo wall-friction pressure saturation,
     * and hopper arching / bridging clog criterion (outlet diameter < 5 * particle diameter).
     */
    @JvmStatic
    fun evaluateSettlingAndGranular(
        particleDiameterMeters: Double,
        particleDensityKgPerM3: Double,
        fluidDensityKgPerM3: Double,
        fluidViscosityPaS: Double,
        superficialGasVelocityMPerS: Double,
        bedVoidFraction: Double = 0.42,
        interparticleFrictionCoeff: Double = 0.65,
        siloRadiusMeters: Double = 1.5,
        siloFillHeightMeters: Double = 10.0,
        hopperOutletDiameterMeters: Double = 0.2,
    ): SettlingAndGranularResult {
        val dp = particleDiameterMeters.coerceAtLeast(1.0e-7)
        val r = 0.5 * dp
        val deltaRho = (particleDensityKgPerM3 - fluidDensityKgPerM3).coerceAtLeast(0.0)
        val mu = fluidViscosityPaS.coerceAtLeast(1.0e-6)

        val vStokes = (2.0 * r * r * deltaRho * G0) / (9.0 * mu)

        // Minimum fluidization velocity (laminar Ergun limit): u_mf = dp^2 * deltaRho * g * eps^3 / (150 * mu * (1 - eps))
        val eps = bedVoidFraction.coerceIn(0.2, 0.85)
        val uMf = (dp * dp * deltaRho * G0 * eps.pow(3.0)) / (150.0 * mu * (1.0 - eps))
        val fluidized = superficialGasVelocityMPerS >= uMf

        val reposeDeg = Math.toDegrees(atan(interparticleFrictionCoeff.coerceAtLeast(0.05)))

        // Janssen silo effect: vertical stress saturates exponentially due to wall friction!
        val bulkDensity = particleDensityKgPerM3 * (1.0 - eps)
        val kJanssen = 0.45
        val muWall = (interparticleFrictionCoeff * 0.7).coerceAtLeast(0.05)
        val z0 = siloRadiusMeters.coerceAtLeast(0.05) / (2.0 * kJanssen * muWall)
        val janssenP = bulkDensity * G0 * z0 * (1.0 - exp(-siloFillHeightMeters.coerceAtLeast(0.0) / z0))

        // Classical Beverloo / Jenike arching criterion: outlet < 5..6 particle diameters bridges/clogs
        val clogs = hopperOutletDiameterMeters < 5.5 * dp

        return SettlingAndGranularResult(
            stokesSettlingVelocityMPerS = vStokes,
            minimumFluidizationVelocityMPerS = uMf,
            bedIsFluidized = fluidized,
            angleOfReposeDeg = reposeDeg,
            janssenSiloBottomPressurePa = janssenP,
            hopperArchingClogRisk = clogs,
        )
    }

    /**
     * Self-Organized Criticality & Power-Law Avalanche Distribution: P(s) = (s / s_min)^(-tau).
     * Governs granular sandpile avalanches, Gutenberg–Richter earthquakes, and cascade failures.
     */
    @JvmStatic
    fun powerLawExceedanceProbability(eventSize: Double, minSize: Double = 1.0, exponentTau: Double = 1.5): Double {
        val sMin = minSize.coerceAtLeast(1.0e-9)
        if (eventSize <= sMin) return 1.0
        return (eventSize / sMin).pow(-(exponentTau.coerceAtLeast(1.01) - 1.0)).coerceIn(0.0, 1.0)
    }
}
