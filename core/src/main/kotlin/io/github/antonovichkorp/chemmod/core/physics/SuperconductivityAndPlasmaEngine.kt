package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class SuperconductorState(
    val temperatureKelvin: Double,
    val criticalTempK: Double,
    val appliedFieldTesla: Double,
    val criticalFieldTesla: Double,
    val isSuperconducting: Boolean,
    val meissnerExclusion: Boolean,
)

data class PlasmaConfinementResult(
    val magneticPressurePa: Double,
    val plasmaPressurePa: Double,
    val plasmaBeta: Double,
    val isMagneticallyConfined: Boolean,
)

data class IsotopeEnrichmentResult(
    val singleStageAlpha: Double,
    val stagesRequired: Int,
    val productEnrichmentFraction: Double,
)

/**
 * First-principles Cryogenics, Superconductivity, Magnetic Plasma Confinement, and Isotope Enrichment engine.
 *
 * Implements:
 *  - BCS/parabolic critical field B_c(T) = B_c0 * (1 - (T/T_c)^2) & Meissner flux exclusion;
 *  - Magnetic pressure P_B = B^2 / (2 mu_0) & plasma beta = P_plasma / P_B (tokamak/stellarator);
 *  - Graham gaseous diffusion (alpha = sqrt(M2/M1)) & gas centrifuge separation
 *    (alpha = exp((M2 - M1) * v_wall^2 / (2 R T))) for U-235 / D2O enrichment.
 */
object SuperconductivityAndPlasmaEngine {
    private const val MU_0 = 4.0 * PI * 1.0e-7
    private const val K_BOLTZMANN = 1.380649e-23
    private const val R_GAS = 8.314462618

    /** Evaluates superconducting state and Meissner effect at (T, B). */
    @JvmStatic
    fun evaluateSuperconductor(
        temperatureKelvin: Double,
        appliedFieldTesla: Double,
        criticalTempK: Double,
        criticalFieldZeroKTesla: Double,
    ): SuperconductorState {
        if (temperatureKelvin >= criticalTempK || criticalTempK <= 0.0) {
            return SuperconductorState(temperatureKelvin, criticalTempK, appliedFieldTesla, 0.0, false, false)
        }
        val bcT = criticalFieldZeroKTesla * (1.0 - (temperatureKelvin / criticalTempK).pow(2.0))
        val sc = appliedFieldTesla < bcT
        return SuperconductorState(temperatureKelvin, criticalTempK, appliedFieldTesla, bcT, sc, sc)
    }

    /** Evaluates magnetic plasma confinement (tokamak/stellarator) via plasma beta = n*k_B*T / (B^2 / 2*mu_0). */
    @JvmStatic
    fun evaluatePlasmaConfinement(
        magneticFieldTesla: Double,
        densityPerM3: Double,
        plasmaTempKeV: Double,
    ): PlasmaConfinementResult {
        val pMag = (magneticFieldTesla * magneticFieldTesla) / (2.0 * MU_0)
        // 1 keV ≈ 1.16045e7 K; ions + electrons -> factor 2
        val tempK = plasmaTempKeV * 1.16045e7
        val pPlasma = 2.0 * densityPerM3 * K_BOLTZMANN * tempK
        val beta = if (pMag > 0.0) pPlasma / pMag else Double.POSITIVE_INFINITY
        // Tokamak Troyon stability limit typically requires beta < 0.10 (10%)
        return PlasmaConfinementResult(pMag, pPlasma, beta, beta < 0.10)
    }

    /**
     * Evaluates isotope enrichment cascade (gaseous diffusion or Zippe gas centrifuge) from
     * feed fraction [feedFraction] to target [targetFraction].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateIsotopeEnrichment(
        lightMolarMassKgPerMol: Double,
        heavyMolarMassKgPerMol: Double,
        feedFraction: Double,
        targetFraction: Double,
        centrifugeWallSpeedMps: Double = 0.0, // 0 = gaseous diffusion; >0 = Zippe gas centrifuge (e.g. 500 m/s)
        temperatureKelvin: Double = 320.0,
    ): IsotopeEnrichmentResult {
        val alpha = if (centrifugeWallSpeedMps > 0.0) {
            val dm = (heavyMolarMassKgPerMol - lightMolarMassKgPerMol).coerceAtLeast(1.0e-5)
            exp((dm * centrifugeWallSpeedMps * centrifugeWallSpeedMps) / (2.0 * R_GAS * temperatureKelvin.coerceAtLeast(50.0)))
        } else {
            sqrt((heavyMolarMassKgPerMol / lightMolarMassKgPerMol.coerceAtLeast(1.0e-5)).coerceAtLeast(1.00001))
        }
        val f0 = feedFraction.coerceIn(1.0e-6, 0.999)
        val f1 = targetFraction.coerceIn(f0, 0.9999)
        val ratio = (f1 / (1.0 - f1)) / (f0 / (1.0 - f0))
        val stages = max(1, kotlin.math.ceil(ln(ratio) / ln(alpha.coerceAtLeast(1.00001))).toInt())
        return IsotopeEnrichmentResult(alpha, stages, f1)
    }

    /** Magnetic flux quantum Phi_0 = h / (2e) ≈ 2.067833848e-15 Wb. */
    const val MAGNETIC_FLUX_QUANTUM_WB = 2.067833848e-15

    /**
     * DC SQUID (Superconducting Quantum Interference Device) Josephson junction critical current:
     *   I_c(Phi) = 2 * I_0 * |cos(pi * Phi / Phi_0)|
     * Returns Pair(fluxInQuanta, modulatedCriticalCurrentAmps).
     */
    @JvmStatic
    fun evaluateSquidJosephson(
        appliedMagneticFieldTesla: Double,
        loopAreaM2: Double,
        singleJunctionCriticalCurrentAmps: Double,
    ): Pair<Double, Double> {
        val fluxWb = appliedMagneticFieldTesla * loopAreaM2.coerceAtLeast(0.0)
        val fluxQuanta = fluxWb / MAGNETIC_FLUX_QUANTUM_WB
        val ic = 2.0 * singleJunctionCriticalCurrentAmps.coerceAtLeast(0.0) *
            kotlin.math.abs(kotlin.math.cos(PI * fluxQuanta))
        return fluxQuanta to ic
    }
}
