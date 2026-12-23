package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.max
import kotlin.math.pow

/** Glass network composition class (derived from silica + flux/borate network modifiers). */
enum class GlassType(
    val vftA: Double,
    val vftB: Double,
    val vftT0Kelvin: Double,
    val thermalExpansionCoeffPerK: Double,
    val tensileStrengthMPa: Double,
    val youngsModulusGPa: Double,
) {
    /** Na2O·CaO·6SiO2 — low working temp (~1050-1300 K), poor thermal shock resistance. */
    SODA_LIME(-2.5, 4200.0, 520.0, 9.0e-6, 45.0, 70.0),
    /** B2O3·SiO2 (Pyrex/Simax) — mid working temp (~1150-1500 K), high thermal shock resistance. */
    BOROSILICATE(-2.6, 5100.0, 560.0, 3.3e-6, 60.0, 64.0),
    /** Pure amorphous SiO2 — extreme working temp (>1950 K), ultra-low thermal expansion. */
    FUSED_QUARTZ(-3.2, 11500.0, 480.0, 0.55e-6, 70.0, 72.0),
}

data class GlassblowingAssessment(
    val glassType: GlassType,
    val temperatureKelvin: Double,
    val log10ViscosityPaS: Double,
    val isWorkable: Boolean,           // True in blowable viscosity window: 10^3 .. 10^7 Pa·s
    val wallThicknessMm: Double,
    val maxThermalShockDeltaK: Double, // ΔT_max = σ_f / (E * α)
    val requiresAnnealing: Boolean,
    val status: String,                // "too_cold_brittle", "workable_blowable", "too_hot_runny"
)

/**
 * First-principles Glassblowing & Silicate Melt Rheology engine.
 *
 * Uses the Vogel-Fulcher-Tammann (VFT) viscosity equation:
 *   log10(η / Pa·s) = A + B / (T - T0)
 *
 * Real glassblowing requires η between ~10^3 Pa·s (gather) and ~10^7 Pa·s (shaping).
 * Also computes wall thickness from blowpipe pressure/time and thermal shock resistance ΔT_max.
 */
object GlassblowingEngine {

    @JvmStatic
    @JvmOverloads
    fun evaluateGlassblowing(
        glassType: GlassType,
        temperatureKelvin: Double,
        blowPressureKPa: Double = 6.0,
        blowSeconds: Double = 3.0,
        annealed: Boolean = true,
    ): GlassblowingAssessment {
        val denom = max(15.0, temperatureKelvin - glassType.vftT0Kelvin)
        val logEta = (glassType.vftA + glassType.vftB / denom).coerceIn(-1.0, 18.0)

        val status = when {
            temperatureKelvin <= glassType.vftT0Kelvin + 40.0 || logEta > 7.5 -> "too_cold_brittle"
            logEta < 2.2 -> "too_hot_runny"
            else -> "workable_blowable"
        }
        val workable = status == "workable_blowable"

        // Wall thickness thins with blow pressure & time, resisted by melt viscosity
        val etaFactor = ((logEta - 2.0) / 5.0).coerceIn(0.2, 1.5)
        val wallMm = (3.8 * etaFactor / (1.0 + 0.08 * max(0.5, blowPressureKPa) * max(0.5, blowSeconds)))
            .coerceIn(0.6, 5.0)

        // Thermal shock parameter ΔT_max = σ / (E * α), penalized 55% if unannealed (residual stress)
        val stressFactor = if (annealed) 1.0 else 0.45
        val deltaTMax = (glassType.tensileStrengthMPa * 1.0e6 * stressFactor) /
            (glassType.youngsModulusGPa * 1.0e9 * glassType.thermalExpansionCoeffPerK)

        return GlassblowingAssessment(
            glassType = glassType,
            temperatureKelvin = temperatureKelvin,
            log10ViscosityPaS = logEta,
            isWorkable = workable,
            wallThicknessMm = wallMm,
            maxThermalShockDeltaK = deltaTMax,
            requiresAnnealing = !annealed,
            status = status,
        )
    }

    /**
     * Thermal Tempering (Prince Rupert's Drop / Toughened Glass) & Chemical Ion-Exchange Strengthening
     * (Gorilla Glass: larger K+ 138 pm replacing smaller Na+ 102 pm in molten KNO3 bath -> compressive surface layer):
     * - Surface compressive stress sigma_comp shields against impact/scratches.
     * - If a crack penetrates past the compression depth into the tensile core (e.g. snapping a Prince Rupert tail),
     *   stored elastic energy shatters the entire glass explosively at ~1500 m/s!
     */
    data class TemperedGlassResult(
        val surfaceCompressiveStressMPa: Double,
        val coreTensileStressMPa: Double,
        val effectiveImpactStrengthMPa: Double,
        val explosiveShatterIfCoreBreached: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateGlassStrengthening(
        baseTensileStrengthMPa: Double = 60.0,
        youngsModulusGPa: Double = 70.0,
        poissonRatio: Double = 0.22,
        quenchDeltaTKelvin: Double = 0.0,
        thermalExpansionPerK: Double = 8.5e-6,
        smallHostIonRadiusPm: Double = 102.0,
        largeExchangeIonRadiusPm: Double = 102.0,
        exchangeFraction: Double = 0.0,
    ): TemperedGlassResult {
        val eMPa = youngsModulusGPa.coerceAtLeast(1.0) * 1_000.0
        val thermalCompMPa = (eMPa * thermalExpansionPerK * quenchDeltaTKelvin.coerceAtLeast(0.0)) / (2.0 * (1.0 - poissonRatio))
        val volStrain = if (largeExchangeIonRadiusPm > smallHostIonRadiusPm && exchangeFraction > 0.0) {
            val rRatio3 = Math.pow(largeExchangeIonRadiusPm / smallHostIonRadiusPm.coerceAtLeast(10.0), 3.0) - 1.0
            (rRatio3 * exchangeFraction.coerceIn(0.0, 0.25)) / 3.0
        } else {
            0.0
        }
        val chemCompMPa = (eMPa * volStrain) / (1.0 - poissonRatio)
        val totalComp = (thermalCompMPa + chemCompMPa).coerceAtMost(1_100.0)
        val coreTension = totalComp * 0.45
        return TemperedGlassResult(
            surfaceCompressiveStressMPa = totalComp,
            coreTensileStressMPa = coreTension,
            effectiveImpactStrengthMPa = baseTensileStrengthMPa + totalComp,
            explosiveShatterIfCoreBreached = coreTension >= 50.0,
        )
    }

    /**
     * Constrained Thermal Buckling Stress (Continuous Welded Rail "sun kink"): sigma_th = E * alpha * delta_T [Pa],
     * plus Newton–Birkhoff Hypervelocity Kinetic Impactor Penetration Depth ("Rods from God"):
     * P = L * sqrt(rho_impactor / rho_target) [meters] and kinetic TNT equivalent [kg TNT].
     */
    @JvmStatic
    fun constrainedThermalStressPa(youngsModulusPa: Double, alphaPerK: Double, deltaTKelvin: Double): Double =
        youngsModulusPa * alphaPerK * deltaTKelvin

    @JvmStatic
    fun hypervelocityPenetrationMeters(
        rodLengthMeters: Double,
        impactorDensityKgPerM3: Double,
        targetDensityKgPerM3: Double,
    ): Double = rodLengthMeters.coerceAtLeast(0.0) *
        kotlin.math.sqrt(impactorDensityKgPerM3.coerceAtLeast(1.0) / targetDensityKgPerM3.coerceAtLeast(1.0))
}
