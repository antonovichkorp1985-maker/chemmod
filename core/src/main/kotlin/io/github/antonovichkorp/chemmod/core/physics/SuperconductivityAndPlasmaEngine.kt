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

/**
 * Full 4th-state-of-matter (Plasma) & Tokamak ignition assessment:
 * Saha ionization, Debye shielding, plasma frequency, Spitzer resistivity, Larmor gyroradius,
 * and Lawson triple product n * T * tau_E for D-T fusion.
 */
data class PlasmaPhysicsResult(
    val ionizationFraction: Double,
    val isPlasma: Boolean,
    val debyeLengthMeters: Double,
    val plasmaFrequencyHz: Double,
    val spitzerResistivityOhmM: Double,
    val ionLarmorRadiusMeters: Double,
    val lawsonTripleProductKeVSecPerM3: Double,
    val reachesDtBreakeven: Boolean,
    val reachesDtIgnition: Boolean,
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
    private const val EPSILON_0 = 8.8541878128e-12
    private const val K_BOLTZMANN = 1.380649e-23
    private const val E_CHARGE = 1.602176634e-19
    private const val M_ELECTRON = 9.1093837015e-31
    private const val H_PLANCK = 6.62607015e-34
    private const val AMU_KG = 1.66053906660e-27
    private const val R_GAS = 8.314462618

    /**
     * Saha thermal ionization fraction alpha in [0, 1]:
     *   alpha^2 / (1 - alpha) = (1 / n) * (2*pi*m_e*k_B*T / h^2)^(3/2) * exp(-I_1 / (k_B*T))
     */
    @JvmStatic
    fun sahaIonizationFraction(
        temperatureKelvin: Double,
        totalNumberDensityPerM3: Double,
        ionizationEnergyEv: Double = 13.6,
    ): Double {
        if (temperatureKelvin <= 100.0 || totalNumberDensityPerM3 <= 0.0) return 0.0
        val kT = K_BOLTZMANN * temperatureKelvin
        val iJ = ionizationEnergyEv.coerceAtLeast(1.0) * E_CHARGE
        val exponent = -(iJ / kT)
        if (exponent < -100.0) return 0.0
        val prefactor = (2.0 * PI * M_ELECTRON * kT / (H_PLANCK * H_PLANCK)).pow(1.5)
        val s = (prefactor / totalNumberDensityPerM3) * exp(exponent)
        if (!s.isFinite() || s > 1.0e12) return 1.0
        // Solve alpha^2 + s*alpha - s = 0
        val alpha = (-s + sqrt(s * s + 4.0 * s)) / 2.0
        return alpha.coerceIn(0.0, 1.0)
    }

    /**
     * Evaluates full 4th-state plasma properties & Tokamak Lawson triple product (ZERO tables).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluatePlasmaPhysics(
        temperatureKelvin: Double,
        totalNumberDensityPerM3: Double,
        magneticFieldTesla: Double = 5.0,
        ionMassAmu: Double = 2.5,
        ionizationEnergyEv: Double = 13.6,
        energyConfinementTimeSec: Double = 1.0,
    ): PlasmaPhysicsResult {
        val tK = temperatureKelvin.coerceAtLeast(1.0)
        val nTot = totalNumberDensityPerM3.coerceAtLeast(1.0)
        val alpha = sahaIonizationFraction(tK, nTot, ionizationEnergyEv)
        val isPlasma = alpha >= 0.01
        val ne = (alpha * nTot).coerceAtLeast(1.0)
        val debye = sqrt((EPSILON_0 * K_BOLTZMANN * tK) / (ne * E_CHARGE * E_CHARGE))
        val omegaPe = sqrt((ne * E_CHARGE * E_CHARGE) / (EPSILON_0 * M_ELECTRON))
        val fPe = omegaPe / (2.0 * PI)
        val tEv = (K_BOLTZMANN * tK) / E_CHARGE
        val coulombLog = 15.0
        val spitzer = (5.2e-5 * coulombLog) / tEv.coerceAtLeast(0.01).pow(1.5)
        val mi = ionMassAmu.coerceAtLeast(1.0) * AMU_KG
        val vThermal = sqrt(2.0 * K_BOLTZMANN * tK / mi)
        val larmor = if (magneticFieldTesla > 1.0e-9) (mi * vThermal) / (E_CHARGE * magneticFieldTesla) else Double.POSITIVE_INFINITY
        val tKeV = tEv / 1000.0
        val triple = ne * tKeV * energyConfinementTimeSec.coerceAtLeast(0.0)
        return PlasmaPhysicsResult(
            ionizationFraction = alpha,
            isPlasma = isPlasma,
            debyeLengthMeters = debye,
            plasmaFrequencyHz = fPe,
            spitzerResistivityOhmM = spitzer,
            ionLarmorRadiusMeters = larmor,
            lawsonTripleProductKeVSecPerM3 = triple,
            reachesDtBreakeven = isPlasma && tKeV >= 4.0 && triple >= 1.0e21,
            reachesDtIgnition = isPlasma && tKeV >= 10.0 && triple >= 3.0e21,
        )
    }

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
