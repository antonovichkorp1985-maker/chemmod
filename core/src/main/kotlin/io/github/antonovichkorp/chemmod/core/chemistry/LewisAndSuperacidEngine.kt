package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw

/** Lewis electronic role derived from valence electrons, vacant orbitals, and lone pairs. */
enum class LewisRole {
    LEWIS_ACID,
    LEWIS_BASE,
    AMPHOTERIC_LEWIS,
    NEUTRAL,
}

/** Pearson HSAB (Hard and Soft Acids and Bases) classification from period, charge, and polarizability. */
enum class HsAbHardness {
    HARD,
    BORDERLINE,
    SOFT,
}

/** Superacid / Superbase classification using Hammett acidity function H0 and conjugate-acid pKa. */
enum class SuperStrengthClass {
    SUPERACID,
    NORMAL,
    SUPERBASE,
}

data class LewisProfile(
    val role: LewisRole,
    val hardness: HsAbHardness,
    /** Estimated Lewis acceptor strength (0..10 scale; > 7 = strong Lewis superacid like SbF5/AsF5/AlCl3). */
    val acceptorStrength: Double,
    /** Estimated Lewis donor strength (0..10 scale). */
    val donorStrength: Double,
    /** Estimated Hammett acidity H0 for strong/super acids (null if not an acid). */
    val hammettH0: Double?,
    val superStrength: SuperStrengthClass,
    val explanation: String,
)

data class SuperacidMixtureAssessment(
    val isSuperacid: Boolean,
    val estimatedHammettH0: Double,
    val mechanism: String,
)

/**
 * First-principles Lewis Acid/Base, HSAB (Hard-Soft), and Superacid/Superbase engine.
 *
 * ZERO substance tables: derives Lewis acidity/basicity strictly from:
 *  - Incomplete octet / vacant p- or d-orbitals (Group 13 BX3/AlX3, Group 15 pentahalides SbF5/AsF5/PF5,
 *    transition metal halides FeCl3/TiCl4/ZnCl2, cations M^n+)
 *  - Available lone pairs (`valenceElectrons - bondOrderSum - attachedH >= 2`, e.g. N, O, P, S, anions)
 *  - Polarized multiple bonds (`C=O`, `S=O`, `CO2`, `SO3`)
 *  - Hammett acidity H0 (< -12 = superacid) including conjugate Brønsted + Lewis superacids
 *    (e.g. `HF + SbF5` fluoroantimonic acid, `HSO3F + SbF5` magic acid) where Lewis sequestration
 *    of the conjugate base anion drastically lowers H0.
 */
object LewisAndSuperacidEngine {

    private val HALOGENS = setOf("F", "Cl", "Br", "I")

    @JvmStatic
    fun classify(molecule: Molecule): LewisProfile {
        val g = molecule.graph
        val atoms = g.atoms

        var maxAcceptor = 0.0
        var maxDonor = 0.0
        var acceptorReason = ""
        var donorReason = ""
        var hardness = HsAbHardness.BORDERLINE

        for (atom in atoms) {
            val el = atom.element
            val z = el.atomicNumber
            val group = PeriodicLaw.groupOf(z)
            val block = PeriodicLaw.blockOf(z)
            val period = PeriodicLaw.periodOf(z)
            val bondSum = g.bondOrderSum(atom.id)
            val attachedH = g.implicitHydrogens(atom.id) + atom.explicitHydrogens
            val totalBonds = bondSum + attachedH
            val neighbors = g.neighbors(atom.id)
            val halogenNeighbors = neighbors.count { it.first.element.symbol in HALOGENS }
            val fluorineNeighbors = neighbors.count { it.first.element.symbol == "F" }

            // 1. Lewis Acid detection (electron-pair acceptors)
            // a) Positively charged center (H+, M^n+, carbocation)
            if (atom.formalCharge > 0) {
                val strength = (5.0 + atom.formalCharge * 2.0).coerceAtMost(10.0)
                if (strength > maxAcceptor) {
                    maxAcceptor = strength
                    acceptorReason = "cationic electron-deficient center (${el.symbol}^+${atom.formalCharge})"
                    hardness = estimateHardness(z, period, atom.formalCharge, el.polarizibilityCubicAngstroms)
                }
            }
            // b) Incomplete octet in Group 13 (B, Al, Ga, In): 3 bonds -> 6 valence electrons, empty p-orbital
            if (group == 13 && totalBonds == 3) {
                val strength = (6.0 + halogenNeighbors * 0.9 + fluorineNeighbors * 0.3).coerceAtMost(9.5)
                if (strength > maxAcceptor) {
                    maxAcceptor = strength
                    acceptorReason = "incomplete octet with vacant p-orbital on ${el.symbol}"
                    hardness = if (period <= 3) HsAbHardness.HARD else HsAbHardness.BORDERLINE
                }
            }
            // c) Hypervalent p-block halides with empty d/sigma* acceptor orbitals (SbF5, AsF5, PF5, SnCl4, SiF4)
            if ((group == 14 || group == 15) && period >= 3 && halogenNeighbors >= 4) {
                val strength = (5.5 + halogenNeighbors * 0.6 + fluorineNeighbors * 0.45).coerceAtMost(10.0)
                if (strength > maxAcceptor) {
                    maxAcceptor = strength
                    acceptorReason = "high-valent ${el.symbol} halide (fluoride/anion acceptor)"
                    hardness = if (fluorineNeighbors >= 4) HsAbHardness.HARD else HsAbHardness.BORDERLINE
                }
            }
            // d) Transition-metal halides/centers with empty d-orbitals (FeCl3, TiCl4, ZnCl2, CuCl2)
            if (block == OrbitalBlock.D && halogenNeighbors >= 2) {
                val strength = (5.0 + halogenNeighbors * 0.9).coerceAtMost(9.0)
                if (strength > maxAcceptor) {
                    maxAcceptor = strength
                    acceptorReason = "transition metal ${el.symbol} with vacant d-orbitals"
                    hardness = estimateHardness(z, period, halogenNeighbors, el.polarizibilityCubicAngstroms)
                }
            }
            // e) Electrophilic double-bonded oxides (SO3, CO2)
            val doubleO = neighbors.count { it.first.element.symbol == "O" && it.second == BondOrder.DOUBLE }
            if ((el.symbol == "S" && doubleO >= 2) || (el.symbol == "C" && doubleO == 2)) {
                val strength = if (el.symbol == "S") 7.0 else 4.5
                if (strength > maxAcceptor) {
                    maxAcceptor = strength
                    acceptorReason = "polarized multiple-bond electrophile (${el.symbol}=O)"
                    hardness = HsAbHardness.HARD
                }
            }

            // 2. Lewis Base detection (electron-pair donors)
            val nonBondingElectrons = el.valenceElectrons - atom.formalCharge - totalBonds
            if (atom.formalCharge < 0) {
                val strength = (7.0 + (-atom.formalCharge) * 1.5).coerceAtMost(10.0)
                if (strength > maxDonor) {
                    maxDonor = strength
                    donorReason = "anionic lone-pair donor (${el.symbol}^${atom.formalCharge})"
                    hardness = estimateHardness(z, period, atom.formalCharge, el.polarizibilityCubicAngstroms)
                }
            } else if (el.symbol in setOf("N", "P", "O", "S") && nonBondingElectrons >= 2 && doubleO == 0) {
                val baseVal = when (el.symbol) {
                    "N" -> 6.8
                    "P" -> 6.5
                    "O" -> 5.0
                    "S" -> 5.5
                    else -> 4.0
                }
                if (baseVal > maxDonor) {
                    maxDonor = baseVal
                    donorReason = "lone-pair donor on ${el.symbol}"
                    hardness = if (el.symbol == "N" || el.symbol == "O") HsAbHardness.HARD else HsAbHardness.SOFT
                }
            }
        }

        // 3. Superacid & Superbase detection (Hammett H0 / conjugate pKa)
        val ab = AcidBaseEngine.classify(molecule)
        var hammettH0: Double? = null
        var superClass = SuperStrengthClass.NORMAL

        // Check Brønsted superacids: strong oxoacid with >= 2 terminal =O AND strongly electron-withdrawing F/CF3
        // or perchloric-type >= 3 terminal =O (HClO4, HSO3F, CF3SO3H)
        val hasF = atoms.any { it.element.symbol == "F" }
        val maxTerminalDoubleO = atoms.maxOfOrNull { a ->
            if (a.element.symbol == "O") 0
            else g.neighbors(a.id).count { it.first.element.symbol == "O" && it.second == BondOrder.DOUBLE }
        } ?: 0

        if (ab.character == AcidBaseCharacter.STRONG_ACID) {
            hammettH0 = when {
                maxTerminalDoubleO >= 3 -> -13.0 // HClO4-class
                maxTerminalDoubleO >= 2 && hasF -> -15.1 // HSO3F / CF3SO3H-class
                else -> -8.0 // ordinary strong acid (HCl/HNO3/H2SO4 dilute)
            }
            if (hammettH0 < -12.0) {
                superClass = SuperStrengthClass.SUPERACID
            }
        } else if (maxAcceptor >= 8.5) {
            // Pure Lewis superacids (SbF5, AsF5, BF3/AlCl3)
            hammettH0 = -16.0 - (maxAcceptor - 8.5) * 4.0
            superClass = SuperStrengthClass.SUPERACID
        }

        // Check Superbases: alkali hydrides (NaH, KH), alkali amides (NaNH2), organolithiums (R-Li)
        val hasAlkali = atoms.any { PeriodicLaw.family(it.element) == ElementFamily.ALKALI_METAL }
        val hasHydrideOrCarbanionOrAmide = hasAlkali && (
            atoms.any { it.element.symbol == "C" } ||
                atoms.any { it.element.symbol == "N" } ||
                (atoms.size == 1 && (g.implicitHydrogens(atoms[0].id) + atoms[0].explicitHydrogens) >= 1) ||
                (atoms.size == 2 && atoms.any { it.element.symbol == "H" })
            )
        if (hasHydrideOrCarbanionOrAmide) {
            superClass = SuperStrengthClass.SUPERBASE
            maxDonor = maxOf(maxDonor, 9.5)
            donorReason = "alkali hydride / amide / organometallic superbase"
        }

        val role = when {
            maxAcceptor >= 4.5 && maxDonor >= 4.5 -> LewisRole.AMPHOTERIC_LEWIS
            maxAcceptor >= 4.5 -> LewisRole.LEWIS_ACID
            maxDonor >= 4.5 -> LewisRole.LEWIS_BASE
            else -> LewisRole.NEUTRAL
        }

        val explanation = when (role) {
            LewisRole.LEWIS_ACID -> acceptorReason
            LewisRole.LEWIS_BASE -> donorReason
            LewisRole.AMPHOTERIC_LEWIS -> "$acceptorReason; $donorReason"
            LewisRole.NEUTRAL -> "closed-shell neutral without strong donor/acceptor site"
        }

        return LewisProfile(
            role = role,
            hardness = hardness,
            acceptorStrength = maxAcceptor,
            donorStrength = maxDonor,
            hammettH0 = hammettH0,
            superStrength = superClass,
            explanation = explanation,
        )
    }

    /**
     * Evaluates whether a Brønsted acid + Lewis acid mixture forms a conjugate superacid
     * (e.g. `HF + SbF5` fluoroantimonic acid H0 ~ -28; `HSO3F + SbF5` magic acid H0 ~ -23).
     */
    @JvmStatic
    fun evaluateBronstedLewisSuperacid(bronstedAcid: Molecule, lewisAcid: Molecule): SuperacidMixtureAssessment {
        val ab = AcidBaseEngine.classify(bronstedAcid)
        val lewis = classify(lewisAcid)
        val isProtonDonor = ab.character == AcidBaseCharacter.STRONG_ACID || ab.character == AcidBaseCharacter.WEAK_ACID
        val isStrongLewisAcceptor = lewis.role == LewisRole.LEWIS_ACID && lewis.acceptorStrength >= 7.0

        if (!isProtonDonor || !isStrongLewisAcceptor) {
            return SuperacidMixtureAssessment(
                isSuperacid = false,
                estimatedHammettH0 = lewis.hammettH0 ?: -2.0,
                mechanism = "no conjugate Brønsted-Lewis superacid synergy",
            )
        }

        // Anion sequestration by strong Lewis acid removes conjugate base (e.g. F- + SbF5 -> SbF6-)
        val baseH0 = when {
            bronstedAcid.graph.atoms.any { it.element.symbol == "F" } -> -11.0
            ab.character == AcidBaseCharacter.STRONG_ACID -> -10.0
            else -> -5.0
        }
        val lewisBoost = -1.8 * lewis.acceptorStrength
        val h0 = (baseH0 + lewisBoost).coerceAtLeast(-31.0)
        return SuperacidMixtureAssessment(
            isSuperacid = h0 < -12.0,
            estimatedHammettH0 = h0,
            mechanism = "Lewis acid (${lewisAcid.formula()}) sequesters conjugate base of ${bronstedAcid.formula()}, generating naked solvated H+ (H0 ≈ %.1f)".format(h0),
        )
    }

    /** HSAB compatibility score: hard-hard and soft-soft Lewis acid-base pairs form more stable adducts. */
    @JvmStatic
    fun hsabAdductCompatibility(acid: LewisProfile, base: LewisProfile): Double {
        if (acid.role != LewisRole.LEWIS_ACID && acid.role != LewisRole.AMPHOTERIC_LEWIS) return 0.0
        if (base.role != LewisRole.LEWIS_BASE && base.role != LewisRole.AMPHOTERIC_LEWIS) return 0.0
        val matchMultiplier = when {
            acid.hardness == base.hardness -> 1.25
            acid.hardness == HsAbHardness.BORDERLINE || base.hardness == HsAbHardness.BORDERLINE -> 1.0
            else -> 0.55 // Hard-soft mismatch
        }
        return ((acid.acceptorStrength + base.donorStrength) * 0.5 * matchMultiplier).coerceAtMost(10.0)
    }

    private fun estimateHardness(z: Int, period: Int, charge: Int, polarizability: Double?): HsAbHardness {
        if (charge >= 3 || (period <= 2 && z != 6)) return HsAbHardness.HARD
        if (polarizability != null && polarizability > 4.0) return HsAbHardness.SOFT
        if (period >= 5) return HsAbHardness.SOFT
        return HsAbHardness.BORDERLINE
    }
}
