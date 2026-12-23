package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.abs
import kotlin.math.exp

/** Bond cleavage & reaction pathway derived from bond polarity (ΔEN), BDE, and environment. */
enum class ReactionPathwayType {
    RADICAL_HOMOLYTIC,
    IONIC_HETEROLYTIC,
    CONCERTED_PERICYCLIC,
}

data class PathwayAssessment(
    val pathway: ReactionPathwayType,
    /** Weakest bond dissociation energy (kJ/mol) in the reactant. */
    val weakestBondKjPerMol: Double,
    /** Maximum electronegativity difference ΔEN across bonds. */
    val maxBondPolarityDeltaEn: Double,
    /** True if UV light or elevated temperature can initiate a radical chain. */
    val canInitiateRadicalChain: Boolean,
    val explanation: String,
)

enum class CatalystType {
    HETEROGENEOUS_D_METAL,
    HOMOGENEOUS_ACID,
    HOMOGENEOUS_BASE,
    HOMOGENEOUS_LEWIS_ACID,
    NONE,
}

data class CatalysisAssessment(
    val catalystType: CatalystType,
    /** Activation energy reduction ΔEa (kJ/mol). */
    val barrierReductionKjPerMol: Double,
    /** Effective catalyzed activation energy Ea_cat (kJ/mol). */
    val catalyzedActivationEnergyKjPerMol: Double,
    /** Arrhenius rate speedup factor k_cat / k_uncat = exp(ΔEa / RT) (applies equally to forward & reverse!). */
    val rateAccelerationFactor: Double,
    /** Thermodynamic invariance: catalyst NEVER alters ΔG° or K_eq. */
    val shiftsEquilibrium: Boolean,
    /** Active catalyst fraction (1.0 = clean; reduced by sulfur/arsenic/lead/CO poisons). */
    val activeSurfaceFraction: Double,
)

/**
 * First-principles Radical vs Ionic mechanism classifier and Homogeneous/Heterogeneous Catalysis engine.
 *
 * ZERO substance tables:
 *  - Homolytic (radical) cleavage occurs on weakly polar (`|ΔEN| < 0.4`), weak bonds (`BDE < 260 kJ/mol`,
 *    e.g. Cl–Cl, Br–Br, O–O peroxides) under UV or heat; carbon radical stability follows degree
 *    (`3° > 2° > 1° > methyl`).
 *  - Heterolytic (ionic) cleavage dominates when `|ΔEN| >= 0.4`, in polar solvents (`ε_r > 15`), or
 *    when charged/ionic species are present.
 *  - Catalysis reduces transition-state `Ea` (accelerating both `k_f` and `k_r` by `exp(ΔEa / RT)`)
 *    without changing `ΔG°` or `K_eq`, and models d-block surface poisoning by S/As/Pb/CO.
 */
object ReactionMechanismAndCatalysisEngine {
    private const val R_KJ_MOL_K = 0.00831446261815324
    private val CATALYST_POISON_Z = setOf(16, 33, 82) // S, As, Pb strong chemisorption on d-metals

    /** Classifies whether [molecule] prefers homolytic (radical) or heterolytic (ionic) cleavage. */
    @JvmStatic
    @JvmOverloads
    fun classifyBondCleavage(
        molecule: Molecule,
        hasUvLight: Boolean = false,
        temperatureKelvin: Double = 298.15,
        solventDielectricConstant: Double = 1.0,
    ): PathwayAssessment {
        val g = molecule.graph
        var minBde = Double.POSITIVE_INFINITY
        var maxDeltaEn = 0.0
        var weakestDeltaEn = 0.0

        for (bond in g.bonds) {
            val a = g.atom(bond.first).element
            val b = g.atom(bond.second).element
            val bde = ThermodynamicEquilibriumEngine.estimateBondEnergyKjPerMol(a, b, bond.order)
            val dEn = abs((a.electronegativity ?: 1.8) - (b.electronegativity ?: 1.8))
            if (dEn > maxDeltaEn) maxDeltaEn = dEn
            if (bde < minBde) {
                minBde = bde
                weakestDeltaEn = dEn
            }
        }
        if (!minBde.isFinite()) minBde = 350.0

        val hasFormalCharge = g.atoms.any { it.formalCharge != 0 }
        val radicalInitiable = weakestDeltaEn < 0.4 && minBde < 265.0 && (hasUvLight || temperatureKelvin >= 450.0)

        val pathway = when {
            radicalInitiable && !hasFormalCharge && solventDielectricConstant < 20.0 -> ReactionPathwayType.RADICAL_HOMOLYTIC
            hasFormalCharge || maxDeltaEn >= 0.4 || solventDielectricConstant >= 20.0 -> ReactionPathwayType.IONIC_HETEROLYTIC
            minBde < 265.0 && weakestDeltaEn < 0.4 -> ReactionPathwayType.RADICAL_HOMOLYTIC
            else -> ReactionPathwayType.CONCERTED_PERICYCLIC
        }

        val reason = when (pathway) {
            ReactionPathwayType.RADICAL_HOMOLYTIC ->
                "non-polar weak bond (BDE ≈ %.0f kJ/mol, ΔEN=%.2f) undergoes homolytic cleavage into radicals".format(minBde, weakestDeltaEn)
            ReactionPathwayType.IONIC_HETEROLYTIC ->
                "polar/ionic bond (max ΔEN=%.2f, ε_r=%.1f) undergoes heterolytic cleavage into ions".format(maxDeltaEn, solventDielectricConstant)
            ReactionPathwayType.CONCERTED_PERICYCLIC ->
                "strong non-polar bonds favor concerted rearrangement"
        }

        return PathwayAssessment(
            pathway = pathway,
            weakestBondKjPerMol = minBde,
            maxBondPolarityDeltaEn = maxDeltaEn,
            canInitiateRadicalChain = radicalInitiable,
            explanation = reason,
        )
    }

    /**
     * Estimates relative carbon radical stability index from hyperconjugation (number of carbon
     * neighbors on the radical center: 0 = methyl, 1 = primary, 2 = secondary, 3 = tertiary).
     */
    @JvmStatic
    fun carbonRadicalStabilityOrder(molecule: Molecule, carbonAtomId: Int): Int {
        val g = molecule.graph
        val atom = g.atom(carbonAtomId)
        require(atom.element.atomicNumber == 6) { "Atom $carbonAtomId is not carbon" }
        return g.neighbors(carbonAtomId).count { it.first.element.atomicNumber == 6 }
    }

    /**
     * Evaluates homogeneous or heterogeneous catalysis on a reaction with uncatalyzed barrier
     * [uncatalyzedEaKjPerMol] at [temperatureKelvin].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateCatalysis(
        catalyst: Molecule,
        uncatalyzedEaKjPerMol: Double,
        temperatureKelvin: Double = 298.15,
        presentPoisons: List<Molecule> = emptyList(),
    ): CatalysisAssessment {
        require(uncatalyzedEaKjPerMol > 0.0) { "Activation energy must be positive" }
        require(temperatureKelvin > 0.0) { "Temperature must be positive" }

        val atoms = catalyst.graph.atoms
        val hasDMetal = atoms.any { PeriodicLaw.blockOf(it.element.atomicNumber) == OrbitalBlock.D }
        val ab = AcidBaseEngine.classify(catalyst)
        val lewis = LewisAndSuperacidEngine.classify(catalyst)

        val type = when {
            hasDMetal && atoms.size <= 3 -> CatalystType.HETEROGENEOUS_D_METAL
            lewis.role == LewisRole.LEWIS_ACID && lewis.acceptorStrength >= 6.0 -> CatalystType.HOMOGENEOUS_LEWIS_ACID
            ab.character == AcidBaseCharacter.STRONG_ACID || ab.character == AcidBaseCharacter.WEAK_ACID -> CatalystType.HOMOGENEOUS_ACID
            ab.character == AcidBaseCharacter.STRONG_BASE || ab.character == AcidBaseCharacter.WEAK_BASE -> CatalystType.HOMOGENEOUS_BASE
            else -> CatalystType.NONE
        }

        // Catalyst poisoning (S, As, Pb, or CO strongly chemisorb onto d-metal active sites)
        var activeFraction = 1.0
        if (type == CatalystType.HETEROGENEOUS_D_METAL && presentPoisons.isNotEmpty()) {
            val poisonHits = presentPoisons.count { p ->
                p.graph.atoms.any { it.element.atomicNumber in CATALYST_POISON_Z } || p.formula() == "CO"
            }
            if (poisonHits > 0) {
                activeFraction = (1.0 / (1.0 + 4.0 * poisonHits)).coerceIn(0.05, 1.0)
            }
        }

        val rawReduction = when (type) {
            CatalystType.HETEROGENEOUS_D_METAL -> {
                val metal: Element = atoms.first { PeriodicLaw.blockOf(it.element.atomicNumber) == OrbitalBlock.D }.element
                // Platinum-group metals (Groups 8–10, periods 5–6: Ru, Rh, Pd, Os, Ir, Pt) give highest d-band catalysis
                val group = PeriodicLaw.group(metal) ?: 8
                val period = PeriodicLaw.period(metal)
                val baseDrop = if (group in 8..10 && period >= 5) 45.0 else 30.0
                baseDrop * activeFraction
            }
            CatalystType.HOMOGENEOUS_LEWIS_ACID -> (18.0 + lewis.acceptorStrength * 2.0)
            CatalystType.HOMOGENEOUS_ACID -> if (ab.character == AcidBaseCharacter.STRONG_ACID) 28.0 else 14.0
            CatalystType.HOMOGENEOUS_BASE -> if (ab.character == AcidBaseCharacter.STRONG_BASE) 24.0 else 12.0
            CatalystType.NONE -> 0.0
        }

        val effectiveReduction = rawReduction.coerceAtMost(uncatalyzedEaKjPerMol * 0.65)
        val eaCat = uncatalyzedEaKjPerMol - effectiveReduction
        val exponent = (effectiveReduction / (R_KJ_MOL_K * temperatureKelvin)).coerceIn(0.0, 200.0)
        val speedup = exp(exponent)

        return CatalysisAssessment(
            catalystType = type,
            barrierReductionKjPerMol = effectiveReduction,
            catalyzedActivationEnergyKjPerMol = eaCat,
            rateAccelerationFactor = speedup,
            shiftsEquilibrium = false, // Fundamental law of thermodynamics!
            activeSurfaceFraction = activeFraction,
        )
    }

    /**
     * Far-from-equilibrium autocatalytic chemical oscillator (Belousov–Zhabotinsky / Oregonator & Brusselator)
     * and reaction-diffusion spiral/trigger wave kinetics (ZERO substance tables).
     */
    data class ChemicalOscillatorResult(
        val sustainsLimitCycleOscillation: Boolean,
        val hopfBifurcationMargin: Double,
        val oscillationPeriodSeconds: Double,
        val triggerWaveSpeedMmPerSec: Double,
        val obeysSecondLawViaFreeEnergyDrain: Boolean,
    )

    /**
     * Evaluates Belousov–Zhabotinsky / Oregonator-style far-from-equilibrium chemical oscillations:
     * - Sustained limit-cycle oscillations require:
     *   1) Far-from-equilibrium free-energy reservoir (drivingDeltaGKjPerMol <= -15 kJ/mol, so 2nd Law is strictly obeyed!)
     *   2) Autocatalytic feedback + delayed inhibitor stoichiometric factor f in the Oregonator Hopf window (0.5 .. 1 + sqrt(2))
     * - Oscillation period shortens with temperature via Arrhenius kinetics (E_a ~ 65 kJ/mol).
     * - Luther / Fisher–KPP reaction–diffusion trigger wave speed: v = 2 * sqrt(D * k_auto).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateBelousovZhabotinskyOscillator(
        stoichiometricFeedbackFactorF: Double,
        autocatalyticRatePerSec: Double,
        drivingDeltaGKjPerMol: Double,
        temperatureKelvin: Double = 298.15,
        speciesDiffusivityM2PerSec: Double = 1.5e-9,
        activationEnergyKjPerMol: Double = 65.0,
    ): ChemicalOscillatorResult {
        val t = temperatureKelvin.coerceAtLeast(250.0)
        val fMin = 0.5
        val fMax = 1.0 + kotlin.math.sqrt(2.0) // Oregonator Hopf bifurcation upper bound ~2.414
        val margin = minOf(stoichiometricFeedbackFactorF - fMin, fMax - stoichiometricFeedbackFactorF)
        val farFromEq = drivingDeltaGKjPerMol <= -15.0
        val oscillates = farFromEq && margin > 0.0 && autocatalyticRatePerSec > 0.0

        val arrheniusScale = exp((activationEnergyKjPerMol / R_KJ_MOL_K) * (1.0 / 298.15 - 1.0 / t))
        val kEff = autocatalyticRatePerSec.coerceAtLeast(1.0e-6) * arrheniusScale
        val periodSec = if (oscillates) (2.0 * kotlin.math.PI) / kEff else Double.POSITIVE_INFINITY
        // Luther / Fisher–KPP trigger wave speed v = 2 * sqrt(D * k_eff) in mm/s
        val waveSpeedMmPerSec = if (oscillates) {
            2.0 * kotlin.math.sqrt(speciesDiffusivityM2PerSec.coerceAtLeast(1.0e-12) * kEff) * 1_000.0
        } else {
            0.0
        }

        return ChemicalOscillatorResult(
            sustainsLimitCycleOscillation = oscillates,
            hopfBifurcationMargin = margin,
            oscillationPeriodSeconds = periodSec,
            triggerWaveSpeedMmPerSec = waveSpeedMmPerSec,
            obeysSecondLawViaFreeEnergyDrain = farFromEq,
        )
    }
}
