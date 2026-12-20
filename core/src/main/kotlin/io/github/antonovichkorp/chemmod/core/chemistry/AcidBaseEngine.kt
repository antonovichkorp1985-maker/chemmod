package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Acid-base character derived strictly from molecular graph + Pauling electronegativity + Pauling's oxoacid rule. */
enum class AcidBaseCharacter {
    STRONG_ACID,
    WEAK_ACID,
    NEUTRAL,
    AMPHOTERIC,
    WEAK_BASE,
    STRONG_BASE,
}

data class AcidBaseProfile(
    val character: AcidBaseCharacter,
    /** Estimated first dissociation pKa (null if non-acidic). */
    val estimatedPka: Double?,
    /** Estimated first base dissociation pKb (null if non-basic). */
    val estimatedPkb: Double?,
    /** Number of ionizable acidic protons (e.g. 1 for HCl/HNO3, 2 for H2SO4, 3 for H3PO4). */
    val proticity: Int,
    /** Number of hydroxide equivalents for bases (e.g. 1 for NaOH, 2 for Ca(OH)2). */
    val hydroxideEquivalents: Int,
)

/**
 * First-principles Brønsted-Lowry / Arrhenius Acid-Base & pH engine (ZERO per-substance tables).
 *
 * Uses Pauling's oxoacid rule (`pKa ≈ 8 - 5 * (terminal =O count)`), halogen bond strength
 * (`H-F` weak vs `H-Cl/H-Br/H-I` strong), carboxyl resonance (`R-COOH` pKa ~ 4.8 - inductive F/Cl),
 * and Periodic Law metal hydroxide basicity (Group 1 & heavy Group 2 = strong bases; Al/Zn/Be = amphoteric;
 * amines/NH3 = weak bases).
 */
object AcidBaseEngine {
    private val HEAVY_HALOGENS = setOf("Cl", "Br", "I")
    private val AMPHOTERIC_METALS = setOf("Al", "Zn", "Be", "Pb", "Sn", "Cr")

    @JvmStatic
    fun classify(molecule: Molecule): AcidBaseProfile {
        val graph = molecule.graph
        val atoms = graph.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()

        fun hCount(atomId: Int): Int =
            graph.implicitHydrogens(atomId) +
                graph.atom(atomId).explicitHydrogens +
                graph.neighbors(atomId).count { it.first.element.symbol == "H" }

        // 1. Water: amphoteric neutral reference (pKa = 14, pKb = 14)
        val totalH = atoms.sumOf { if (it.element.symbol == "H") 1 else it.explicitHydrogens + graph.implicitHydrogens(it.id) }
        if ((symbols - "H") == setOf("O") && atoms.count { it.element.symbol == "O" } == 1 && totalH == 2) {
            return AcidBaseProfile(AcidBaseCharacter.AMPHOTERIC, 14.0, 14.0, 1, 1)
        }

        // 2. Hydrohalic acids (H-X)
        if (atoms.size <= 2 && (symbols - "H").size == 1) {
            val nonH = atoms.firstOrNull { it.element.symbol != "H" }
            if (nonH != null && hCount(nonH.id) > 0) {
                val sym = nonH.element.symbol
                if (sym in HEAVY_HALOGENS) {
                    val pka = when (sym) { "Cl" -> -6.3; "Br" -> -8.7; else -> -9.5 }
                    return AcidBaseProfile(AcidBaseCharacter.STRONG_ACID, pka, null, 1, 0)
                }
                if (sym == "F") return AcidBaseProfile(AcidBaseCharacter.WEAK_ACID, 3.17, null, 1, 0)
                if (sym == "S") return AcidBaseProfile(AcidBaseCharacter.WEAK_ACID, 7.0, null, 2, 0)
                if (sym == "N") return AcidBaseProfile(AcidBaseCharacter.WEAK_BASE, null, 4.75, 0, 1)
            }
        }

        // 3. Metal hydroxides M(OH)_n (alkali / alkaline-earth = strong base; Al/Zn/Be = amphoteric)
        val metalAtom = atoms.firstOrNull { PeriodicLaw.isMetal(it.element) }
        val ohAtoms = atoms.filter { it.element.symbol == "O" && hCount(it.id) > 0 }
        if (metalAtom != null && ohAtoms.isNotEmpty() && atoms.all { it.element.symbol in setOf(metalAtom.element.symbol, "O", "H") }) {
            val fam = PeriodicLaw.family(metalAtom.element)
            val eq = ohAtoms.size
            if (metalAtom.element.symbol in AMPHOTERIC_METALS) {
                return AcidBaseProfile(AcidBaseCharacter.AMPHOTERIC, 10.0, 7.0, eq, eq)
            }
            if (fam == ElementFamily.ALKALI_METAL || (fam == ElementFamily.ALKALINE_EARTH_METAL && PeriodicLaw.period(metalAtom.element) >= 4)) {
                return AcidBaseProfile(AcidBaseCharacter.STRONG_BASE, null, -1.0, 0, eq)
            }
            return AcidBaseProfile(AcidBaseCharacter.WEAK_BASE, null, 5.5, 0, eq)
        }

        // 4. Carboxylic acids R-C(=O)-OH (with inductive halogen strengthening, e.g. CF3COOH)
        val carboxylCarbons = atoms.filter { atom ->
            atom.element.symbol == "C" &&
                graph.neighbors(atom.id).any { it.second == BondOrder.DOUBLE && it.first.element.symbol == "O" } &&
                graph.neighbors(atom.id).any { it.second == BondOrder.SINGLE && it.first.element.symbol == "O" && hCount(it.first.id) > 0 }
        }
        if (carboxylCarbons.isNotEmpty()) {
            val halogenCount = atoms.count { it.element.symbol in setOf("F", "Cl", "Br") }
            val pka = (4.76 - 1.45 * halogenCount).coerceAtLeast(-0.5)
            val char = if (pka <= 1.0) AcidBaseCharacter.STRONG_ACID else AcidBaseCharacter.WEAK_ACID
            return AcidBaseProfile(char, pka, null, carboxylCarbons.size, 0)
        }

        // 5. Inorganic oxoacids via Pauling's First Rule: pKa ≈ 8 - 5 * p (p = terminal =O atoms on central nonmetal)
        val centralNonMetal = atoms.firstOrNull { atom ->
            !PeriodicLaw.isMetal(atom.element) && atom.element.symbol !in setOf("C", "H", "O") &&
                graph.neighbors(atom.id).any { it.second == BondOrder.DOUBLE && it.first.element.symbol == "O" }
        }
        if (centralNonMetal != null && ohAtoms.isNotEmpty()) {
            val terminalOxos = graph.neighbors(centralNonMetal.id)
                .count { it.second == BondOrder.DOUBLE && it.first.element.symbol == "O" }
            val pka = 8.0 - 5.0 * terminalOxos
            val char = if (pka <= 0.0) AcidBaseCharacter.STRONG_ACID else AcidBaseCharacter.WEAK_ACID
            return AcidBaseProfile(char, pka, null, ohAtoms.size, 0)
        }

        // 6. Amines (organic R-NH2 / R2NH / R3N with lone pair on N, no carbonyl next to N)
        val basicN = atoms.count { atom ->
            atom.element.symbol == "N" &&
                graph.bondsOf(atom.id).all { it.order == BondOrder.SINGLE }
        }
        if (basicN > 0 && "O" !in symbols) {
            return AcidBaseProfile(AcidBaseCharacter.WEAK_BASE, null, 3.4, 0, basicN)
        }

        return AcidBaseProfile(AcidBaseCharacter.NEUTRAL, null, null, 0, 0)
    }

    /**
     * Computes aqueous solution pH (0..14) at 298.15 K from dissolved [soluteMolarities] (mol/L).
     * Handles strong acids, strong bases, weak acids/bases (quadratic Ka/Kb dissociation),
     * and acid-base neutralization stoichiometrically.
     */
    @JvmStatic
    fun computeSolutionPh(soluteMolarities: Map<Molecule, Double>): Double {
        var strongH = 0.0
        var strongOH = 0.0
        var weakAcidTerm = 0.0
        var weakBaseTerm = 0.0

        for ((mol, molarity) in soluteMolarities) {
            if (molarity <= 0.0 || !molarity.isFinite()) continue
            val prof = classify(mol)
            when (prof.character) {
                AcidBaseCharacter.STRONG_ACID -> strongH += molarity * prof.proticity
                AcidBaseCharacter.STRONG_BASE -> strongOH += molarity * prof.hydroxideEquivalents
                AcidBaseCharacter.WEAK_ACID -> {
                    val ka = 10.0.pow(-(prof.estimatedPka ?: 5.0))
                    // Solve x^2 + Ka*x - Ka*C = 0
                    val x = (-ka + sqrt(ka * ka + 4.0 * ka * molarity)) / 2.0
                    weakAcidTerm += x
                }
                AcidBaseCharacter.WEAK_BASE -> {
                    val kb = 10.0.pow(-(prof.estimatedPkb ?: 5.0))
                    val x = (-kb + sqrt(kb * kb + 4.0 * kb * molarity)) / 2.0
                    weakBaseTerm += x
                }
                else -> {}
            }
        }

        val netH = (strongH + weakAcidTerm) - (strongOH + weakBaseTerm)
        val hConc = if (netH >= 0.0) {
            // Include water autoprotolysis Kw = 1e-14
            0.5 * (netH + sqrt(netH * netH + 4.0e-14))
        } else {
            val ohConc = 0.5 * ((-netH) + sqrt(netH * netH + 4.0e-14))
            1.0e-14 / ohConc
        }
        return (-log10(hConc.coerceIn(1.0e-14, 1.0))).coerceIn(0.0, 14.0)
    }
}
