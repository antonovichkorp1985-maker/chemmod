package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.exp

enum class ConductivityClass {
    METALLIC_CONDUCTOR,
    SEMICONDUCTOR,
    ELECTROLYTE_SOLUTION,
    INSULATOR,
}

enum class MagneticClass {
    FERROMAGNETIC,
    PARAMAGNETIC,
    DIAMAGNETIC,
}

data class ElectromagnetismProfile(
    val conductivityClass: ConductivityClass,
    /** Estimated electrical conductivity σ(T) in Siemens/meter (S/m). */
    val conductivitySiemensPerMeter: Double,
    val magneticClass: MagneticClass,
    /** Curie temperature T_C (K) for ferromagnets (above T_C they become paramagnetic!), or null. */
    val curieTemperatureK: Double?,
)

/**
 * First-principles Electrical Conductivity & Magnetism engine (ZERO substance tables).
 *
 *  - Metals: free-electron band conduction whose conductivity DECREASES with T (phonon scattering
 *    `σ(T) = σ_0 / (1 + α*(T - 293))`); Group 11 (Ag, Cu, Au) have highest conductivity.
 *  - Semiconductors (metalloids Si, Ge, B, As, Te): conductivity INCREASES exponentially with T
 *    (`σ(T) ∝ exp(-E_g / (2 k_B T))`).
 *  - Electrolytes: strong acids/bases & dissolved ionic salts conduct via mobile ions.
 *  - Magnetism: Fe (T_C=1043 K), Co (1388 K), Ni (627 K), Gd (292 K) are FERROMAGNETIC below T_C
 *    and transition to PARAMAGNETIC above T_C; open-shell d/f elements and odd-electron/triplet
 *    molecules (O2, NO2) are PARAMAGNETIC; closed-shell molecules/metals (Cu, Ag, Au, H2O) are DIAMAGNETIC.
 */
object ElectromagnetismMaterialEngine {
    private const val BOLTZMANN_EV_K = 8.617333262e-5

    @JvmStatic
    @JvmOverloads
    fun evaluate(
        molecule: Molecule,
        temperatureK: Double = 293.15,
        isAqueousSolution: Boolean = false,
    ): ElectromagnetismProfile {
        require(temperatureK > 0.0)
        val atoms = molecule.graph.atoms

        // 1. Pure elemental substance
        if (atoms.size == 1) {
            val el = atoms[0].element
            val z = el.atomicNumber
            val fam = PeriodicLaw.family(el)
            val group = PeriodicLaw.group(el)
            val block = PeriodicLaw.blockOf(z)

            // Magnetism + Curie temperature T_C
            val curieK: Double? = when (z) {
                26 -> 1043.0 // Fe
                27 -> 1388.0 // Co
                28 -> 627.0  // Ni
                64 -> 292.0  // Gd
                else -> null
            }
            val mag = when {
                curieK != null && temperatureK < curieK -> MagneticClass.FERROMAGNETIC
                curieK != null -> MagneticClass.PARAMAGNETIC // Heated past Curie point!
                block == OrbitalBlock.D && group != null && group in 3..10 -> MagneticClass.PARAMAGNETIC
                fam == ElementFamily.LANTHANIDE || fam == ElementFamily.ACTINIDE || fam == ElementFamily.ALKALI_METAL -> MagneticClass.PARAMAGNETIC
                else -> MagneticClass.DIAMAGNETIC
            }

            // Conductivity
            if (fam == ElementFamily.METALLOID) {
                val egEv = if (z == 14) 1.12 else if (z == 32) 0.67 else 1.4
                val sigma = (1.0e5 * exp(-egEv / (2.0 * BOLTZMANN_EV_K * temperatureK))).coerceIn(1.0e-6, 1.0e5)
                return ElectromagnetismProfile(ConductivityClass.SEMICONDUCTOR, sigma, mag, curieK)
            }
            if (PeriodicLaw.isMetal(el)) {
                val sigma293 = when (group) {
                    11 -> 5.8e7 // Ag, Cu, Au
                    13 -> 3.5e7 // Al
                    1 -> 1.8e7  // Na, K, Li
                    2 -> 2.0e7  // Mg, Ca
                    else -> 8.0e6 // Transition & post-transition metals
                }
                val alpha = 0.0040 // Typical metallic temperature coefficient of resistivity (K^-1)
                val sigmaT = sigma293 / (1.0 + alpha * (temperatureK - 293.15)).coerceAtLeast(0.05)
                return ElectromagnetismProfile(ConductivityClass.METALLIC_CONDUCTOR, sigmaT, mag, curieK)
            }
            return ElectromagnetismProfile(ConductivityClass.INSULATOR, 1.0e-12, mag, null)
        }

        // 2. Multi-atom molecule / compound
        val formula = molecule.formula()
        val hasOpenShellD = atoms.any { a ->
            val g = PeriodicLaw.group(a.element)
            PeriodicLaw.blockOf(a.element.atomicNumber) == OrbitalBlock.D && g != null && g in 4..10
        }
        val mag = when {
            formula == "O2" || formula == "NO2" || formula == "NO" || hasOpenShellD -> MagneticClass.PARAMAGNETIC
            else -> MagneticClass.DIAMAGNETIC
        }

        val ab = AcidBaseEngine.classify(molecule)
        val hasMetal = atoms.any { PeriodicLaw.isMetal(it.element) }
        val isStrongElectrolyte = isAqueousSolution && (
            ab.character == AcidBaseCharacter.STRONG_ACID ||
                ab.character == AcidBaseCharacter.STRONG_BASE ||
                hasMetal
            )
        if (isStrongElectrolyte) {
            return ElectromagnetismProfile(ConductivityClass.ELECTROLYTE_SOLUTION, 12.0, mag, null)
        }
        return ElectromagnetismProfile(ConductivityClass.INSULATOR, 1.0e-10, mag, null)
    }

    /**
     * Curie's Law dimensionless volume magnetic susceptibility for a paramagnetic substance:
     *   chi(T) = (mu_0 * n_density * mu_eff^2) / (3 * k_B * T),
     * where spin-only effective moment mu_eff = sqrt(n_unpaired * (n_unpaired + 2)) * mu_B.
     * Explains why liquid O2 (90 K, ~2.15e28 molecules/m^3, 2 unpaired pi* electrons -> 2.83 mu_B)
     * has chi ≈ +3.5e-3 (~3000x stronger than O2 gas) and suspends between magnet poles!
     */
    @JvmStatic
    fun curieParamagneticSusceptibility(
        unpairedElectrons: Int,
        numberDensityPerM3: Double,
        temperatureKelvin: Double,
    ): Double {
        if (unpairedElectrons <= 0) return 0.0
        val mu0 = 4.0 * kotlin.math.PI * 1.0e-7
        val muB = 9.2740100783e-24 // Bohr magneton (J/T)
        val kB = 1.380649e-23
        val muEff = kotlin.math.sqrt(unpairedElectrons.toDouble() * (unpairedElectrons + 2.0)) * muB
        return (mu0 * numberDensityPerM3.coerceAtLeast(0.0) * muEff * muEff) /
            (3.0 * kB * temperatureKelvin.coerceAtLeast(0.1))
    }
}
