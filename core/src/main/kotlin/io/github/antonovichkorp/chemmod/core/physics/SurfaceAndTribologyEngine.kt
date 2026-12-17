package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max

data class TribologyResult(
    val staticFrictionNewtons: Double,
    val kineticFrictionNewtons: Double,
    val slipsUnderAppliedForce: Boolean,
    val frictionalHeatWatts: Double,
    val wearVolumeM3: Double,
)

data class CapillaryResult(
    val capillaryRiseMeters: Double,
    val laplacePressurePa: Double,
    val wetsSurface: Boolean,
)

/**
 * First-principles Surface Physics, Tribology (Friction/Lubrication/Wear), and Capillarity engine.
 *
 * Implements:
 *  - Coulomb static/kinetic friction (dry vs lubricated via petroleum lube oils) & frictional heating P = F_k * v;
 *  - Archard adhesive wear law: V_wear = K * F_N * d / H;
 *  - Jurin's capillary rise h = 2 * gamma * cos(theta) / (rho * g * r) & Young-Laplace pressure ΔP = 2*gamma/r
 *    (hydrophilic glass vs hydrophobic PTFE!);
 *  - Andrade liquid viscosity temperature dependence mu(T) = mu_0 * exp(B * (1/T - 1/T_0)).
 */
object SurfaceAndTribologyEngine {
    const val GRAVITY = 9.80665

    @JvmStatic
    @JvmOverloads
    fun evaluateFrictionAndWear(
        normalForceNewtons: Double,
        appliedTangentialForceNewtons: Double,
        slidingSpeedMps: Double,
        muStatic: Double,
        muKinetic: Double,
        lubricated: Boolean = false,
        hardnessPa: Double = 1.5e9,
        slidingDistanceMeters: Double = 1.0,
    ): TribologyResult {
        val fn = max(0.0, normalForceNewtons)
        val lubFactor = if (lubricated) 0.12 else 1.0
        val fStatic = fn * muStatic * lubFactor
        val fKinetic = fn * muKinetic * lubFactor
        val slips = kotlin.math.abs(appliedTangentialForceNewtons) > fStatic
        val heatW = if (slips) fKinetic * kotlin.math.abs(slidingSpeedMps) else 0.0
        val wearCoeffK = if (lubricated) 1.0e-7 else 1.0e-4
        val wearVol = if (slips) (wearCoeffK * fn * max(0.0, slidingDistanceMeters)) / hardnessPa.coerceAtLeast(1.0e5) else 0.0
        return TribologyResult(fStatic, fKinetic, slips, heatW, wearVol)
    }

    /** Jurin's law capillary rise & Young-Laplace pressure for a liquid in a tube of radius [tubeRadiusMeters]. */
    @JvmStatic
    @JvmOverloads
    fun evaluateCapillarity(
        surfaceTensionNPerM: Double,
        contactAngleRadians: Double,
        liquidDensityKgPerM3: Double,
        tubeRadiusMeters: Double,
        gravityMps2: Double = GRAVITY,
    ): CapillaryResult {
        val r = tubeRadiusMeters.coerceAtLeast(1.0e-7)
        val cosTheta = cos(contactAngleRadians)
        val h = (2.0 * surfaceTensionNPerM * cosTheta) /
            (liquidDensityKgPerM3.coerceAtLeast(1.0) * gravityMps2.coerceAtLeast(0.1) * r)
        val dp = (2.0 * surfaceTensionNPerM) / r
        return CapillaryResult(h, dp, cosTheta > 0.0)
    }

    /** Andrade liquid viscosity vs temperature (hotter oil/water flows with lower viscosity). */
    @JvmStatic
    fun liquidViscosityAtTempPaS(
        referenceViscosityPaS: Double,
        referenceTempK: Double,
        targetTempK: Double,
        activationParamKelvin: Double = 1800.0,
    ): Double {
        val exponent = (activationParamKelvin * (1.0 / targetTempK.coerceAtLeast(50.0) - 1.0 / referenceTempK.coerceAtLeast(50.0)))
            .coerceIn(-20.0, 20.0)
        return referenceViscosityPaS * exp(exponent)
    }
}
