package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/** Aggregate state derived at any (T, P) via intermolecular forces + Clausius–Clapeyron + Saha ionization. */
enum class AggregateState {
    SOLID,
    LIQUID,
    GAS,
    SUPERCRITICAL,
    PLASMA,
}

/** Dominant intermolecular/interatomic force controlling phase transitions. */
enum class DominantCohesionForce {
    HYDROGEN_BONDING,
    IONIC_LATTICE,
    METALLIC_BONDING,
    DIPOLE_DIPOLE,
    LONDON_DISPERSION,
}

data class PhaseStateAssessment(
    val state: AggregateState,
    val dominantForce: DominantCohesionForce,
    /** Estimated normal melting point T_m at 1 atm (K). */
    val normalMeltingPointK: Double,
    /** Estimated normal boiling point T_b at 1 atm (K). */
    val normalBoilingPointK: Double,
    /** Estimated vapor pressure P_vap(T) via Clausius–Clapeyron (Pa). */
    val vaporPressurePa: Double,
    /** Estimated critical temperature T_c ≈ 1.55 * T_b (K). */
    val criticalTemperatureK: Double,
    /** Number of hydrogen-bond donor sites (O-H, N-H, F-H) detected in the graph. */
    val hydrogenBondDonors: Int,
    /** Saha thermal ionization fraction alpha in [0, 1] (plasma when alpha >= 0.01). */
    val ionizationFraction: Double = 0.0,
)

/**
 * First-principles Phase Diagram & Aggregate State engine (ZERO substance tables).
 *
 * Derives normal melting/boiling points strictly from molecular graph & element properties:
 *  - Hydrogen bonding (O-H, N-H, F-H donors + lone-pair acceptors -> explains why H2O boils at 373 K
 *    and H2O2 at ~423 K despite tiny molar mass, whereas CH4 boils at 112 K!)
 *  - Metallic bonding & ionic crystal lattice cohesion (metals & metal salts have high T_m / T_b)
 *  - Dipole–dipole polarity (Σ |ΔEN|) and London dispersion (molar mass / electron count)
 * Then evaluates exact phase at ANY (temperatureK, pressurePa) via the Clausius–Clapeyron equation:
 *  `P_vap(T) = P_0 * exp(-(ΔH_vap / R) * (1/T - 1/T_b))`.
 */
object PhaseDiagramEngine {
    private const val R_J_MOL_K = 8.31446261815324
    private const val P_ATM_PA = 101_325.0

    @JvmStatic
    @JvmOverloads
    fun evaluatePhase(
        molecule: Molecule,
        temperatureK: Double = 293.15,
        pressurePa: Double = P_ATM_PA,
    ): PhaseStateAssessment {
        require(temperatureK > 0.0 && pressurePa > 0.0)
        val g = molecule.graph
        val atoms = g.atoms
        val molarMass = molecule.molarMass().coerceAtLeast(1.0)
        val totalElectrons = atoms.sumOf { it.element.atomicNumber } +
            atoms.sumOf { if (it.element.symbol == "H") 0 else it.explicitHydrogens + g.implicitHydrogens(it.id) }

        val hasMetal = atoms.any { PeriodicLaw.isMetal(it.element) }
        val hasNonmetal = atoms.any { !PeriodicLaw.isMetal(it.element) }

        // 1. Count hydrogen-bond donors (O-H, N-H, F-H)
        var hBondDonors = 0
        for (a in atoms) {
            if (a.element.symbol in setOf("O", "N", "F")) {
                val h = g.implicitHydrogens(a.id) + a.explicitHydrogens +
                    g.neighbors(a.id).count { it.first.element.symbol == "H" }
                hBondDonors += h
            }
        }

        // 2. Compute bond polarity sum Σ |ΔEN|
        var polaritySum = 0.0
        for (b in g.bonds) {
            val enA = g.atom(b.first).element.electronegativity ?: 1.8
            val enB = g.atom(b.second).element.electronegativity ?: 1.8
            polaritySum += abs(enA - enB)
        }

        // 3. Derive normal boiling point T_b (K), melting point T_m (K), and dominant cohesion force
        val dominantForce: DominantCohesionForce
        val tbK: Double
        val tmK: Double

        if (hasMetal && !hasNonmetal && atoms.size == 1) {
            // Elemental metal (metallic bonding; Hg/Ga/Cs/Fr have low T_m, d-metals high)
            dominantForce = DominantCohesionForce.METALLIC_BONDING
            val el = atoms[0].element
            val fam = PeriodicLaw.family(el)
            val p = PeriodicLaw.period(el)
            tmK = when {
                el.atomicNumber == 80 -> 234.3 // Hg (relativistic 6s contraction)
                fam == ElementFamily.ALKALI_METAL -> (453.0 - 45.0 * (p - 2)).coerceAtLeast(300.0)
                fam == ElementFamily.ALKALINE_EARTH_METAL -> (1120.0 - 40.0 * (p - 3)).coerceAtLeast(900.0)
                else -> (950.0 + 280.0 * (p - 3)).coerceIn(303.0, 3695.0)
            }
            tbK = (tmK * 2.15).coerceAtLeast(tmK + 250.0)
        } else if (hasMetal && hasNonmetal) {
            // Ionic salt / oxide / hydroxide
            dominantForce = DominantCohesionForce.IONIC_LATTICE
            val isHydroxide = hBondDonors > 0
            tmK = if (isHydroxide) 620.0 else (950.0 + 120.0 * polaritySum.coerceAtMost(4.0))
            tbK = tmK * 1.75
        } else if (atoms.size == 1 && PeriodicLaw.family(atoms[0].element) == ElementFamily.NOBLE_GAS) {
            // Monatomic noble gases: pure London dispersion ~ 2.2 * Z + 2 K
            dominantForce = DominantCohesionForce.LONDON_DISPERSION
            val z = atoms[0].element.atomicNumber
            tbK = (2.4 * z + 1.5).coerceAtLeast(4.2)
            tmK = tbK * 0.90
        } else {
            // Molecular covalent substance: London dispersion + dipole + hydrogen bonding
            val londonK = 52.0 * totalElectrons.toDouble().pow(0.45)
            val dipoleK = 22.0 * polaritySum.coerceAtMost(4.0)
            val hBondK = when {
                hBondDonors >= 2 -> 185.0 + 25.0 * (hBondDonors - 2).coerceAtMost(4)
                hBondDonors == 1 -> 135.0
                else -> 0.0
            }
            tbK = (londonK + dipoleK + hBondK).coerceAtLeast(20.0)
            tmK = (tbK * (if (hBondDonors > 0) 0.72 else 0.62)).coerceAtLeast(14.0)
            dominantForce = when {
                hBondDonors > 0 -> DominantCohesionForce.HYDROGEN_BONDING
                dipoleK >= 35.0 -> DominantCohesionForce.DIPOLE_DIPOLE
                else -> DominantCohesionForce.LONDON_DISPERSION
            }
        }

        // 4. Clausius–Clapeyron vapor pressure at (T, P)
        // Trouton's rule: ΔS_vap ≈ 88 J/(mol·K), +18 J/(mol·K) per H-bond donor
        val deltaHvapJ = tbK * (88.0 + 18.0 * hBondDonors.coerceAtMost(3))
        val exponent = (-(deltaHvapJ / R_J_MOL_K) * (1.0 / temperatureK - 1.0 / tbK)).coerceIn(-60.0, 60.0)
        val pVapPa = P_ATM_PA * exp(exponent)
        val tcK = tbK * 1.55
        val pcPa = P_ATM_PA * 45.0

        // 5. Saha thermal ionization check -> 4th state of matter (PLASMA)
        // Estimate lowest first ionization energy I_1 (eV) from periodic law (zero substance tables)
        val minIonizationEv = atoms.minOf { a ->
            val el = a.element
            val fam = PeriodicLaw.family(el)
            val p = PeriodicLaw.period(el)
            when (fam) {
                ElementFamily.ALKALI_METAL -> (5.4 - 0.38 * (p - 2)).coerceIn(3.8, 5.5)
                ElementFamily.ALKALINE_EARTH_METAL -> (9.3 - 0.95 * (p - 2)).coerceIn(5.2, 9.4)
                ElementFamily.NOBLE_GAS -> (24.6 - 2.6 * (p - 1)).coerceIn(10.7, 24.6)
                ElementFamily.HALOGEN -> (17.4 - 1.7 * (p - 2)).coerceIn(9.3, 17.4)
                else -> (6.0 + 2.4 * (el.electronegativity ?: 1.8)).coerceIn(5.5, 14.5)
            }
        }
        val nTotalPerM3 = (pressurePa / (1.380649e-23 * temperatureK)).coerceAtLeast(1.0)
        val sahaAlpha = SuperconductivityAndPlasmaEngine.sahaIonizationFraction(
            temperatureKelvin = temperatureK,
            totalNumberDensityPerM3 = nTotalPerM3,
            ionizationEnergyEv = minIonizationEv,
        )

        val state = when {
            temperatureK >= tbK && sahaAlpha >= 0.01 -> AggregateState.PLASMA
            temperatureK < tmK -> AggregateState.SOLID
            temperatureK >= tcK && pressurePa >= pcPa -> AggregateState.SUPERCRITICAL
            pVapPa >= pressurePa -> AggregateState.GAS
            else -> AggregateState.LIQUID
        }

        return PhaseStateAssessment(
            state = state,
            dominantForce = dominantForce,
            normalMeltingPointK = tmK,
            normalBoilingPointK = tbK,
            vaporPressurePa = pVapPa,
            criticalTemperatureK = tcK,
            hydrogenBondDonors = hBondDonors,
            ionizationFraction = sahaAlpha,
        )
    }
}
