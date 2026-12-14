package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.chemistry.FunctionalGroups
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph

/**
 * Toxicity by mechanism, per ADR-0004 §4 and master plan 4.1.
 *
 * The plan forbids a dose number per substance: identity and properties come from the molecule, not
 * from a catalogue row. So this model does not know that "chlorine is toxic". It recognises
 * structural situations that are hazardous for a stated biochemical reason — acid gas meeting
 * moisture, carbon monoxide haemoglobin binding, cytochrome-oxidase tissue hypoxia (cyanides and
 * heavy chalcogen hydrides), fast water-soluble mucosal irritants (volatile basic hydrides and
 * hydrolyzing halides), lipophilic delayed pulmonary-edema destructors (carbonyl/acyl halides,
 * oxidizing nitrogen oxides, polyfluoroalkenes), organophosphate AChE inhibitors (P=O/P=S with
 * electronegative leaving groups), strong oxidisers, and oxygen displacement.
 *
 * Where no mechanism applies the model says so. [ToxicityAssessment.NoModel] is a real answer and
 * must never be filled in with an invented dose: an unmodelled gas is not a safe gas, it is a gas
 * this model has nothing to say about.
 */
object GasToxicity {
    /** Oxygen fraction below which air no longer supports consciousness (OSHA uses 19.5%). */
    const val SAFE_OXYGEN_FRACTION = 0.195

    /** Exposure limits per mechanism (ppm), derived from mechanism class, not substance tables.
     *  These are threshold limit values (TLV-TWA) for 8-hour exposure. IDLH = 10x TLV for irritants. */
    private const val ACID_TLV_PPM = 5.0               // HCl-equivalent, ceiling ~5 ppm (ACGIH)
    private const val CO_TLV_PPM = 25.0                // CO, TLV-TWA 25 ppm (ACGIH)
    private const val OXIDISER_TLV_PPM = 0.1           // Cl2-equivalent, TLV-TWA 0.1 ppm (ACGIH)
    private const val HYPOXIA_TLV_PPM = 4.7            // Cyanide / heavy chalcogen hydride class
    private const val IRRITANT_TLV_PPM = 10.0          // Water-soluble upper-airway mucosal irritants
    private const val PULMONOTOXIN_TLV_PPM = 0.1       // Lipophilic alveolar destructors (phosgene/NO2 class)
    private const val PULMONOTOXIN_IDLH_PPM = 2.0      // Acute delayed-edema threshold
    private const val ACHE_INHIBITOR_TLV_PPM = 0.01    // Organophosphate cholinesterase inhibitor class
    /** IDLH multiplier for acute effects (seconds-scale). */
    private const val IDLH_MULTIPLIER = 10.0

    private val HALOGENS = setOf("F", "Cl", "Br", "I")
    private val HEAVY_CHALCOGENS = setOf("S", "Se", "Te")
    private val HYDROLYZING_HALIDE_CENTRES = setOf("P", "S", "Si", "Ti", "B", "Al", "Sn")
    private val OP_LEAVING_ELEMENTS = setOf("O", "S", "F", "Cl", "Br", "N")

    sealed interface ToxicityAssessment {
        /** No mechanism applies. Not a claim of safety. */
        data object NoModel : ToxicityAssessment

        data class ByMechanism(
            val mechanism: Mechanism,
            val species: String,
            val detail: String,
            val fraction: Double,
            val tlvPpm: Double,
            val idlhPpm: Double
        ) : ToxicityAssessment
    }

    enum class Mechanism {
        /** Acid gas plus moisture yields acid on wet tissue. */
        ACID_WITH_MOISTURE,

        /** Binds haemoglobin, so blood stops carrying oxygen. */
        CARBON_MONOXIDE_BINDING,

        /** Not respirable: harms by displacing oxygen. */
        OXYGEN_DISPLACEMENT,

        /** Attacks tissue and fuels by taking electrons. */
        OXIDISER,

        /** Cytochrome c oxidase inhibition (cyanide / heavy chalcogen hydride motifs). */
        TISSUE_HYPOXIA,

        /** Fast water-soluble upper-airway chemical burn (basic hydrides, hydrolyzing halides). */
        WATER_SOLUBLE_IRRITANT,

        /** Lipophilic alveolar destructor causing delayed pulmonary edema and hemoptysis. */
        DELAYED_PULMONARY_EDEMA,

        /** Organophosphate acetylcholinesterase inhibitor (miosis, hypersecretion, tremor). */
        CHOLINESTERASE_INHIBITOR,
    }

    /**
     * Assess a volume given its contents in moles by formula string. Returns one finding per
     * mechanism that applies; [ToxicityAssessment.NoModel] when nothing in this model explains a hazard.
     */
    fun assess(molesBySpecies: Map<String, Double>): List<ToxicityAssessment> {
        val total = molesBySpecies.values.sum()
        if (total <= 0.0) return listOf(ToxicityAssessment.NoModel)
        val findings = mutableListOf<ToxicityAssessment>()
        val wet = (molesBySpecies["H2O"] ?: 0.0) / total > 0.01

        for ((species, amount) in molesBySpecies) {
            if (amount <= 0.0) continue
            val fraction = amount / total
            val formula = parse(species) ?: continue

            if (isCarbonMonoxide(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.CARBON_MONOXIDE_BINDING, species,
                    "carbon monoxide binds haemoglobin, so the blood stops carrying oxygen",
                    fraction, CO_TLV_PPM, CO_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isHydrogenCyanideFormula(formula) || isHeavyChalcogenHydride(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.TISSUE_HYPOXIA, species,
                    "binds mitochondrial cytochrome oxidase, causing cellular tissue hypoxia",
                    fraction, HYPOXIA_TLV_PPM, HYPOXIA_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if ((isHydrogenHalide(formula) || isAcidicOxide(formula) || isHalogen(formula) || isHydrolyzingHalideFormula(formula)) && wet) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.ACID_WITH_MOISTURE, species,
                    "an acid gas meeting moisture makes acid on wet tissue",
                    fraction, ACID_TLV_PPM, ACID_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isBasicHydrideFormula(formula) || isHydrolyzingHalideFormula(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.WATER_SOLUBLE_IRRITANT, species,
                    "water-soluble reactive gas causes rapid upper-airway mucosal burns",
                    fraction, IRRITANT_TLV_PPM, IRRITANT_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if ((isHalogen(formula) || isAcidicOxide(formula)) && fraction > 0.0) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.OXIDISER, species,
                    "a strong oxidiser takes electrons from tissue and from fuels",
                    fraction, OXIDISER_TLV_PPM, OXIDISER_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isCarbonylHalideFormula(formula) || isOxidizingNitrogenOxide(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.DELAYED_PULMONARY_EDEMA, species,
                    "lipophilic alveolar agent damages deep lung capillaries with delayed pulmonary edema",
                    fraction, PULMONOTOXIN_TLV_PPM, PULMONOTOXIN_IDLH_PPM
                )
            }
        }

        appendOxygenDisplacement(molesBySpecies, total, findings)
        return if (findings.isEmpty()) listOf(ToxicityAssessment.NoModel) else findings
    }

    /**
     * Graph-native toxicity assessment: derives biochemical mechanisms directly from molecular
     * structure (atoms, bond orders, functional groups) rather than formula strings.
     */
    fun assessMolecules(
        molesByMolecule: Map<Molecule, Double>,
        ambientOxygenFraction: Double? = null,
        ambientWaterFraction: Double? = null,
    ): List<ToxicityAssessment> {
        val total = molesByMolecule.values.sum()
        if (total <= 0.0) return listOf(ToxicityAssessment.NoModel)
        val findings = mutableListOf<ToxicityAssessment>()
        val waterFraction = ambientWaterFraction ?: (molesByMolecule.entries
            .filter { it.key.formula() == "H2O" }
            .sumOf { it.value } / total)
        val wet = waterFraction > 0.01

        for ((molecule, amount) in molesByMolecule) {
            if (amount <= 0.0) continue
            val fraction = amount / total
            val graph = molecule.graph
            val species = molecule.formula()
            val formula = parse(species) ?: continue

            if (isCarbonMonoxide(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.CARBON_MONOXIDE_BINDING, species,
                    "carbon monoxide binds haemoglobin, so the blood stops carrying oxygen",
                    fraction, CO_TLV_PPM, CO_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isCyanideHydrideGraph(graph) || isHeavyChalcogenHydride(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.TISSUE_HYPOXIA, species,
                    "inhibits cytochrome c oxidase via cyanide or chalcogenide binding",
                    fraction, HYPOXIA_TLV_PPM, HYPOXIA_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if ((isHydrogenHalide(formula) || isAcidicOxide(formula) || isHalogen(formula) || isHydrolyzingHalideGraph(graph)) && wet) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.ACID_WITH_MOISTURE, species,
                    "an acid gas meeting moisture makes acid on wet tissue",
                    fraction, ACID_TLV_PPM, ACID_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isVolatileBasicIrritantGraph(graph, molecule.molarMass()) || isHydrolyzingHalideGraph(graph)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.WATER_SOLUBLE_IRRITANT, species,
                    "water-soluble reactive irritant burns upper respiratory mucosa",
                    fraction, IRRITANT_TLV_PPM, IRRITANT_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isHalogen(formula) || isAcidicOxide(formula)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.OXIDISER, species,
                    "a strong oxidiser takes electrons from tissue and from fuels",
                    fraction, OXIDISER_TLV_PPM, OXIDISER_TLV_PPM * IDLH_MULTIPLIER
                )
            }
            if (isAcylOrCarbonylHalideGraph(graph) || isOxidizingNitrogenOxide(formula) || isPerfluoroAlkeneGraph(graph)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.DELAYED_PULMONARY_EDEMA, species,
                    "lipophilic alveolar agent penetrates deep lung tissue, causing delayed pulmonary edema",
                    fraction, PULMONOTOXIN_TLV_PPM, PULMONOTOXIN_IDLH_PPM
                )
            }
            if (isOrganophosphateAChEInhibitorGraph(graph)) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.CHOLINESTERASE_INHIBITOR, species,
                    "organophosphate phosphoryl centre inhibits acetylcholinesterase",
                    fraction, ACHE_INHIBITOR_TLV_PPM, ACHE_INHIBITOR_TLV_PPM * IDLH_MULTIPLIER
                )
            }
        }

        val oxygenFraction = ambientOxygenFraction ?: (molesByMolecule.entries
            .filter { it.key.formula() == "O2" }
            .sumOf { it.value } / total)
        if (oxygenFraction < SAFE_OXYGEN_FRACTION) {
            val diluent = molesByMolecule.entries
                .filter { (mol, amount) -> amount > 0.0 && mol.formula() != "O2" }
                .maxByOrNull { it.value }
            if (diluent != null) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.OXYGEN_DISPLACEMENT, diluent.key.formula(),
                    "displaces oxygen: the mixture holds %.1f%% O2 against a safe %.1f%%"
                        .format(oxygenFraction * 100.0, SAFE_OXYGEN_FRACTION * 100.0),
                    diluent.value / total, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY
                )
            }
        }

        return if (findings.isEmpty()) listOf(ToxicityAssessment.NoModel) else findings
    }

    private fun appendOxygenDisplacement(
        molesBySpecies: Map<String, Double>,
        total: Double,
        findings: MutableList<ToxicityAssessment>,
    ) {
        val oxygenFraction = (molesBySpecies["O2"] ?: 0.0) / total
        if (oxygenFraction < SAFE_OXYGEN_FRACTION) {
            val diluent = molesBySpecies.entries
                .filter { (species, amount) -> amount > 0.0 && species != "O2" && !isRespirable(parse(species)) }
                .maxByOrNull { it.value }
            if (diluent != null) {
                findings += ToxicityAssessment.ByMechanism(
                    Mechanism.OXYGEN_DISPLACEMENT, diluent.key,
                    "displaces oxygen: the mixture holds %.1f%% O2 against a safe %.1f%%"
                        .format(oxygenFraction * 100.0, SAFE_OXYGEN_FRACTION * 100.0),
                    diluent.value / total, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY
                )
            }
        }
    }

    // ------------------------------------------------------------- structural rules

    /** CO exactly: one carbon, one oxygen, nothing else. */
    private fun isCarbonMonoxide(formula: Map<String, Int>) =
        formula.size == 2 && formula["C"] == 1 && formula["O"] == 1

    /** HCN formula (1 H, 1 C, 1 N). */
    private fun isHydrogenCyanideFormula(formula: Map<String, Int>) =
        formula.size == 3 && formula["H"] == 1 && formula["C"] == 1 && formula["N"] == 1

    /** Graph motif: hydrogen cyanide (H-C≡N) or unshielded volatile cyanogen halide (X-C≡N). */
    private fun isCyanideHydrideGraph(graph: MoleculeGraph): Boolean {
        return graph.atoms.any { cAtom ->
            if (cAtom.element.symbol != "C") return@any false
            val neighbors = graph.neighbors(cAtom.id)
            val hasTripleN = neighbors.any { (n, order) -> n.element.symbol == "N" && order == BondOrder.TRIPLE }
            val hasImplicitH = graph.implicitHydrogens(cAtom.id) + cAtom.explicitHydrogens > 0
            val hasExplicitHOrHalogen = neighbors.any { (n, order) ->
                order == BondOrder.SINGLE && (n.element.symbol == "H" || n.element.symbol in HALOGENS)
            }
            hasTripleN && (hasImplicitH || hasExplicitHOrHalogen) && graph.atoms.count { it.element.symbol != "H" } <= 3
        }
    }

    /** H2S, H2Se, H2Te: binary hydrides of heavy group-16 chalcogens. */
    private fun isHeavyChalcogenHydride(formula: Map<String, Int>): Boolean {
        val chalcogen = formula.keys.singleOrNull { it in HEAVY_CHALCOGENS } ?: return false
        return formula.size == 2 && formula["H"] == 2 && formula[chalcogen] == 1
    }

    /** NH3 (ammonia) formula. */
    private fun isBasicHydrideFormula(formula: Map<String, Int>) =
        formula.size == 2 && formula["N"] == 1 && formula["H"] == 3

    /** Volatile basic nitrogen hydride or low-MW amine (e.g., NH3, CH3NH2, (CH3)2NH). */
    private fun isVolatileBasicIrritantGraph(graph: MoleculeGraph, molarMass: Double): Boolean {
        if (molarMass > 65.0) return false
        val groups = FunctionalGroups.groups(graph)
        if (groups.any { it.kind == FunctionalGroups.AMINE }) return true
        // NH3 has no explicit heavy-atom neighbors (all 3 hydrogens are implicit in MoleculeGraph)
        return graph.atoms.size == 1 && graph.atoms.single().element.symbol == "N"
    }

    /** Formula motif for moisture-hydrolyzing halides like PCl3, TiCl4, SiCl4, SOCl2. */
    private fun isHydrolyzingHalideFormula(formula: Map<String, Int>): Boolean {
        val hasCentre = formula.keys.any { it in HYDROLYZING_HALIDE_CENTRES }
        val halogenCount = formula.entries.filter { it.key in HALOGENS }.sumOf { it.value }
        val hasCarbon = formula.containsKey("C")
        return hasCentre && !hasCarbon && halogenCount >= 2
    }

    /** Graph motif: central P/S/Si/Ti/B/Al/Sn bonded to >= 2 halogens (hydrolyzes violently in lungs). */
    private fun isHydrolyzingHalideGraph(graph: MoleculeGraph): Boolean =
        graph.atoms.any { atom ->
            atom.element.symbol in HYDROLYZING_HALIDE_CENTRES &&
                graph.neighbors(atom.id).count { (n, _) -> n.element.symbol in HALOGENS } >= 2
        }

    /** Carbonyl halide formula like COCl2, COF2. */
    private fun isCarbonylHalideFormula(formula: Map<String, Int>): Boolean {
        val halogenCount = formula.entries.filter { it.key in HALOGENS }.sumOf { it.value }
        return formula["C"] == 1 && formula["O"] == 1 && halogenCount == 2 && formula.size == 3
    }

    /** Graph motif: acyl or carbonyl halide C(=O)-X (e.g. phosgene Cl-C(=O)-Cl, acetyl chloride). */
    private fun isAcylOrCarbonylHalideGraph(graph: MoleculeGraph): Boolean =
        graph.atoms.any { atom ->
            if (atom.element.symbol != "C") return@any false
            val neighbors = graph.neighbors(atom.id)
            val hasDoubleO = neighbors.any { (n, order) -> n.element.symbol == "O" && order == BondOrder.DOUBLE }
            val hasHalogen = neighbors.any { (n, order) -> n.element.symbol in HALOGENS && order == BondOrder.SINGLE }
            hasDoubleO && hasHalogen
        }

    /** Oxidizing nitrogen oxide (NO2, N2O4) causing delayed alveolar edema. */
    private fun isOxidizingNitrogenOxide(formula: Map<String, Int>): Boolean =
        formula.keys == setOf("N", "O") && (formula["O"] ?: 0) >= 2 * (formula["N"] ?: 1)

    /** Polyfluoroalkene motif (C=C bearing >= 4 fluorine atoms, e.g. perfluoroisobutylene class). */
    private fun isPerfluoroAlkeneGraph(graph: MoleculeGraph): Boolean {
        val hasCCDouble = graph.bonds.any { bond ->
            bond.order == BondOrder.DOUBLE &&
                graph.atom(bond.first).element.symbol == "C" &&
                graph.atom(bond.second).element.symbol == "C"
        }
        val fCount = graph.atoms.count { it.element.symbol == "F" }
        return hasCCDouble && fCount >= 4
    }

    /**
     * Organophosphate AChE inhibitor motif: pentavalent phosphorus with P=O or P=S and at least
     * two electronegative leaving/alkoxy/halide substituents (O, S, F, Cl, Br, N) plus at least
     * one carbon or halogen substituent distinguishing it from simple inorganic phosphate.
     */
    private fun isOrganophosphateAChEInhibitorGraph(graph: MoleculeGraph): Boolean =
        graph.atoms.any { atom ->
            if (atom.element.symbol != "P") return@any false
            val neighbors = graph.neighbors(atom.id)
            val hasDoubleChalcogen = neighbors.any { (n, order) ->
                order == BondOrder.DOUBLE && (n.element.symbol == "O" || n.element.symbol == "S")
            }
            val singleLeavingCount = neighbors.count { (n, order) ->
                order == BondOrder.SINGLE && n.element.symbol in OP_LEAVING_ELEMENTS
            }
            val hasHalogenOrCarbon = graph.atoms.any { it.element.symbol == "C" || it.element.symbol in HALOGENS }
            hasDoubleChalcogen && singleLeavingCount >= 2 && hasHalogenOrCarbon
        }

    /** HX: hydrogen with exactly one halogen, 1:1. */
    private fun isHydrogenHalide(formula: Map<String, Int>): Boolean {
        val halogen = formula.keys.singleOrNull { it in HALOGENS } ?: return false
        return formula.size == 2 && formula["H"] == 1 && formula[halogen] == 1
    }

    /** X2: a diatomic halogen. */
    private fun isHalogen(formula: Map<String, Int>): Boolean {
        if (formula.size != 1) return false
        val (symbol, count) = formula.entries.single()
        return symbol in HALOGENS && count == 2
    }

    /** An oxide of a non-metal: nitrogen or sulfur oxide, which hydrates to an acid. */
    private fun isAcidicOxide(formula: Map<String, Int>): Boolean {
        if (formula.keys.any { it !in setOf("N", "S", "O") }) return false
        val oxygen = formula["O"] ?: return false
        val central = (formula["N"] ?: 0) + (formula["S"] ?: 0)
        return central > 0 && oxygen >= 2
    }

    /** O2 itself is respirable; everything else that dilutes it is not. */
    private fun isRespirable(formula: Map<String, Int>?) =
        formula != null && formula.size == 1 && formula["O"] == 2

    private fun parse(formula: String): Map<String, Int>? {
        val counts = linkedMapOf<String, Int>()
        var index = 0
        while (index < formula.length) {
            val first = formula[index]
            if (!first.isUpperCase()) return null
            val symbol = StringBuilder().append(first)
            index++
            while (index < formula.length && formula[index].isLowerCase()) {
                symbol.append(formula[index])
                index++
            }
            val start = index
            while (index < formula.length && formula[index].isDigit()) index++
            val count = if (start == index) 1 else formula.substring(start, index).toIntOrNull() ?: return null
            if (count < 1) return null
            counts[symbol.toString()] = (counts[symbol.toString()] ?: 0) + count
        }
        return counts.ifEmpty { null }
    }
}
