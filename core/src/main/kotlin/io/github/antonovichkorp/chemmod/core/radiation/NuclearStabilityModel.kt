package io.github.antonovichkorp.chemmod.core.radiation

import kotlin.math.abs
import kotlin.math.pow

/** Predicted dominant nuclear decay channel derived from the Valley of Stability & shell model. */
enum class PredictedNuclearStability {
    STABLE_VALLEY,
    BETA_MINUS_RICH,
    BETA_PLUS_OR_EC_RICH,
    ALPHA_HEAVY,
    ISLAND_OF_STABILITY_CANDIDATE,
    NEUTRON_DRIP_UNBOUND,
    PROTON_DRIP_UNBOUND,
    SPONTANEOUS_FISSION_LIMIT,
}

/** First-principles nuclear stability assessment for ANY (Z, A) — foundation for future nuclear physics. */
data class NuclearStabilityAssessment(
    val atomicNumberZ: Int,
    val massNumberA: Int,
    val neutronNumberN: Int,
    /** Optimal valley-of-beta-stability neutron number N_opt(Z). */
    val optimalNeutronsForZ: Double,
    /** Weizsäcker + shell-correction total binding energy (MeV). */
    val bindingEnergyMeV: Double,
    /** Binding energy per nucleon B/A (MeV/nucleon). */
    val bindingEnergyPerNucleonMeV: Double,
    /** Extra shell stabilization energy (MeV) from proximity to magic Z/N numbers (2,8,20,28,50,82,126,184). */
    val shellStabilizationMeV: Double,
    /** True when Z and/or N sit near the predicted superheavy Island of Stability (Z ~ 114..126, N ~ 184). */
    val inIslandOfStability: Boolean,
    val stabilityClass: PredictedNuclearStability,
)

/**
 * Semi-Empirical Mass Formula (Bethe-Weizsäcker) + Nuclear Shell Magic Numbers model.
 *
 * Gives ChemMod an unbounded nuclear foundation (Chart of Nuclides / Valley of Beta Stability /
 * Superheavy Island of Stability around Z = 114–126, N = 184) without needing a finite hardcoded
 * table of every possible isotope.
 */
object NuclearStabilityModel {
    // Standard Bethe-Weizsäcker liquid-drop coefficients (MeV)
    private const val A_V = 15.75   // volume
    private const val A_S = 17.80   // surface
    private const val A_C = 0.711   // Coulomb repulsion
    private const val A_A = 23.70   // asymmetry (N - Z)
    private const val A_P = 11.18   // pairing

    /** Proton & neutron nuclear shell magic numbers, including predicted superheavy closures (114/120/126, 184). */
    @JvmField val PROTON_MAGIC_NUMBERS: Set<Int> = setOf(2, 8, 20, 28, 50, 82, 114, 120, 126)
    @JvmField val NEUTRON_MAGIC_NUMBERS: Set<Int> = setOf(2, 8, 20, 28, 50, 82, 126, 184)

    /**
     * Optimal neutron count N_opt(Z) along the Valley of Beta Stability, derived by minimizing
     * mass at fixed A: Z_opt(A) = A / (2 + (a_C / 2 a_A) * A^(2/3)).
     */
    @JvmStatic
    fun optimalNeutronNumber(z: Int): Double {
        require(z >= 1) { "Z must be >= 1" }
        if (z == 1) return 0.0
        // Invert Z_opt(A) iteratively for exact valley line
        var a = 2.0 * z + 0.015 * z.toDouble().pow(5.0 / 3.0)
        repeat(8) {
            val zOpt = a / (2.0 + (A_C / (2.0 * A_A)) * a.pow(2.0 / 3.0))
            a *= (z / zOpt)
        }
        return (a - z).coerceAtLeast(0.0)
    }

    /** Gaussian shell-stabilization bonus (MeV) near magic proton and neutron numbers. */
    @JvmStatic
    fun shellStabilizationMeV(z: Int, n: Int): Double {
        val zDist = PROTON_MAGIC_NUMBERS.minOf { abs(z - it) }
        val nDist = NEUTRON_MAGIC_NUMBERS.minOf { abs(n - it) }
        val zBonus = 4.5 * kotlin.math.exp(-(zDist * zDist) / 18.0)
        val nBonus = 5.5 * kotlin.math.exp(-(nDist * nDist) / 24.0)
        return zBonus + nBonus
    }

    /** Evaluates binding energy, valley deviation, and Island of Stability status for any (Z, A). */
    @JvmStatic
    fun assess(z: Int, a: Int): NuclearStabilityAssessment {
        require(z >= 1 && a >= z) { "Require Z >= 1 and A >= Z (got Z=$z, A=$a)" }
        val n = a - z
        val aD = a.toDouble()
        val zD = z.toDouble()
        val aThird = aD.pow(1.0 / 3.0)
        val aTwoThirds = aThird * aThird

        val volume = A_V * aD
        val surface = -A_S * aTwoThirds
        val coulomb = -A_C * zD * (zD - 1.0) / aThird
        val asymmetry = -A_A * (n - z).toDouble().pow(2.0) / aD
        val pairing = when {
            z % 2 == 0 && n % 2 == 0 -> A_P / kotlin.math.sqrt(aD)
            z % 2 != 0 && n % 2 != 0 -> -A_P / kotlin.math.sqrt(aD)
            else -> 0.0
        }
        val shell = shellStabilizationMeV(z, n)
        val binding = (volume + surface + coulomb + asymmetry + pairing + shell).coerceAtLeast(0.0)
        val nOpt = optimalNeutronNumber(z)
        val fissility = (zD * zD) / aD // Bohr-Wheeler fissility parameter (~48+ => spontaneous fission)

        val island = z in 110..128 && n in 174..192 && shell >= 6.5

        val stability = when {
            n > nOpt * 1.65 + 4.0 -> PredictedNuclearStability.NEUTRON_DRIP_UNBOUND
            z > 2 && n < nOpt * 0.55 - 2.0 -> PredictedNuclearStability.PROTON_DRIP_UNBOUND
            island -> PredictedNuclearStability.ISLAND_OF_STABILITY_CANDIDATE
            fissility > 46.0 && !island -> PredictedNuclearStability.SPONTANEOUS_FISSION_LIMIT
            z > 83 -> PredictedNuclearStability.ALPHA_HEAVY
            n - nOpt > 2.5 -> PredictedNuclearStability.BETA_MINUS_RICH
            nOpt - n > 2.5 -> PredictedNuclearStability.BETA_PLUS_OR_EC_RICH
            else -> PredictedNuclearStability.STABLE_VALLEY
        }

        return NuclearStabilityAssessment(
            atomicNumberZ = z,
            massNumberA = a,
            neutronNumberN = n,
            optimalNeutronsForZ = nOpt,
            bindingEnergyMeV = binding,
            bindingEnergyPerNucleonMeV = binding / aD,
            shellStabilizationMeV = shell,
            inIslandOfStability = island,
            stabilityClass = stability,
        )
    }
}
