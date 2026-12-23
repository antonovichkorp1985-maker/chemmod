package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.Atom
import io.github.antonovichkorp.chemmod.core.model.Bond
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.ElementTable
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph

/**
 * First-principles organic mechanism classification and graph-level reaction evaluator.
 *
 * Detects reactive functional motifs directly from the molecular graph (bond orders,
 * implicit/explicit hydrogens, electronegativity) without any per-substance lookup table:
 *  - Fischer Esterification (`R-COOH + R'-OH <-> R-COOR' + H2O`, acid-catalyzed)
 *  - Alcohol Dehydration (`E2`: `R-CH2-CH(OH)-R' -> R-CH=CH-R' + H2O`, hot acid)
 *  - Haloalkane Nucleophilic Substitution (`S_N2`: `R-X + OH- -> R-OH + X-`, X = Cl/Br/I)
 *  - Alkene Addition Polymerization (`n R2C=CR'2 -> -(R2C-CR'2)-_n`, e.g. PE, PP, PVC, PTFE)
 *  - Ester Saponification (`R-COOR' + OH- -> R-COO- + R'-OH`)
 */
object OrganicMechanismEngine {

    enum class OrganicMechanismType {
        FISCHER_ESTERIFICATION,
        ALCOHOL_DEHYDRATION_E2,
        HALOALKANE_SN2_HYDROLYSIS,
        ALKENE_ADDITION_POLYMERIZATION,
        ESTER_SAPONIFICATION,
        WURTZ_COUPLING,
        ELECTROPHILIC_AROMATIC_SUBSTITUTION,
        GRIGNARD_CARBONYL_ADDITION,
        DIELS_ALDER_CYCLOADDITION,
        ALDOL_CONDENSATION,
    }

    data class DetectedMechanism(
        val type: OrganicMechanismType,
        val activationBarrierKjPerMol: Double,
        val requiresAcidCatalyst: Boolean,
        val requiresBase: Boolean,
        val minTemperatureK: Double,
        val repeatUnitFormula: String? = null,
    )

    private val HALOGEN_Z = setOf(17, 35, 53) // Cl, Br, I (F has too strong C-F for simple S_N2)

    private fun hCount(graph: MoleculeGraph, atomId: Int): Int =
        graph.implicitHydrogens(atomId) +
            graph.atom(atomId).explicitHydrogens +
            graph.neighbors(atomId).count { it.first.element.atomicNumber == 1 }

    private fun isCarbonylCarbon(graph: MoleculeGraph, carbonId: Int): Boolean =
        graph.neighbors(carbonId).any { (n, order) ->
            n.element.atomicNumber == 8 && order == BondOrder.DOUBLE
        }

    /** Detect all applicable single-molecule or pair-molecule organic mechanisms from graph topology. */
    @JvmStatic
    @JvmOverloads
    fun detectMechanisms(
        reactants: List<Molecule>,
        table: ElementTable = ElementTable.default(),
    ): List<DetectedMechanism> {
        val out = mutableListOf<DetectedMechanism>()
        val hasCarboxylicAcid = reactants.any { hasCarboxylGroup(it) }
        val hasAlcohol = reactants.any { hasAlcoholGroup(it) }
        val hasEster = reactants.any { hasEsterGroup(it) }
        val hasHydroxide = reactants.any { isHydroxideDonor(it) }
        val hasHaloalkane = reactants.any { hasLeavingHalogen(it) }
        val alkenes = reactants.filter { hasCarbonCarbonDoubleBond(it) }

        if (hasCarboxylicAcid && hasAlcohol) {
            out += DetectedMechanism(
                type = OrganicMechanismType.FISCHER_ESTERIFICATION,
                activationBarrierKjPerMol = 62.0,
                requiresAcidCatalyst = true,
                requiresBase = false,
                minTemperatureK = 330.0,
            )
        }

        if (reactants.any { canUndergoBetaElimination(it) }) {
            out += DetectedMechanism(
                type = OrganicMechanismType.ALCOHOL_DEHYDRATION_E2,
                activationBarrierKjPerMol = 115.0,
                requiresAcidCatalyst = true,
                requiresBase = false,
                minTemperatureK = 413.0,
            )
        }

        if (hasHaloalkane && hasHydroxide) {
            out += DetectedMechanism(
                type = OrganicMechanismType.HALOALKANE_SN2_HYDROLYSIS,
                activationBarrierKjPerMol = 85.0,
                requiresAcidCatalyst = false,
                requiresBase = true,
                minTemperatureK = 310.0,
            )
        }

        if (hasEster && hasHydroxide) {
            out += DetectedMechanism(
                type = OrganicMechanismType.ESTER_SAPONIFICATION,
                activationBarrierKjPerMol = 58.0,
                requiresAcidCatalyst = false,
                requiresBase = true,
                minTemperatureK = 330.0,
            )
        }

        for (alkene in alkenes) {
            // Electron-withdrawing F stabilizes radical chain propagation
            val fluorines = alkene.graph.atoms.count { it.element.atomicNumber == 9 }
            val barrier = (95.0 - fluorines * 6.0).coerceAtLeast(60.0)
            out += DetectedMechanism(
                type = OrganicMechanismType.ALKENE_ADDITION_POLYMERIZATION,
                activationBarrierKjPerMol = barrier,
                requiresAcidCatalyst = false,
                requiresBase = false,
                minTemperatureK = 350.0,
                repeatUnitFormula = formatPolymerRepeatUnit(alkene, table),
            )
        }

        // Wurtz C-C coupling: 2 R-X + 2 Na/K/Li -> R-R + 2 MX
        val hasAlkaliMetal = reactants.any { mol ->
            mol.graph.atoms.size == 1 &&
                io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw.family(mol.graph.atoms[0].element) ==
                io.github.antonovichkorp.chemmod.core.periodic.ElementFamily.ALKALI_METAL
        }
        if (hasHaloalkane && hasAlkaliMetal) {
            out += DetectedMechanism(
                type = OrganicMechanismType.WURTZ_COUPLING,
                activationBarrierKjPerMol = 55.0,
                requiresAcidCatalyst = false,
                requiresBase = false,
                minTemperatureK = 300.0,
            )
        }

        // Electrophilic Aromatic Substitution (S_E Ar: nitration, halogenation, Friedel-Crafts alkylation)
        val hasAromaticRing = reactants.any { hasSixMemberedAromaticRing(it) }
        val hasElectrophile = reactants.any { isAromaticElectrophile(it) } || hasHaloalkane
        if (hasAromaticRing && hasElectrophile) {
            out += DetectedMechanism(
                type = OrganicMechanismType.ELECTROPHILIC_AROMATIC_SUBSTITUTION,
                activationBarrierKjPerMol = 72.0,
                requiresAcidCatalyst = true,
                requiresBase = false,
                minTemperatureK = 310.0,
            )
        }

        // Grignard C-C bond formation: R-MgX + R'2C=O -> R'2R-C-OH (requires anhydrous conditions!)
        val hasGrignard = reactants.any { hasCarbonMagnesiumBond(it) }
        val hasCarbonyl = reactants.any { hasAldehydeOrKetoneCarbonyl(it) }
        val hasProticQuencher = reactants.any { it.formula() == "H2O" || hasAlcoholGroup(it) }
        if (hasGrignard && hasCarbonyl && !hasProticQuencher) {
            out += DetectedMechanism(
                type = OrganicMechanismType.GRIGNARD_CARBONYL_ADDITION,
                activationBarrierKjPerMol = 38.0,
                requiresAcidCatalyst = false,
                requiresBase = false,
                minTemperatureK = 273.15,
            )
        }

        // Diels-Alder [4+2] thermal cycloaddition: conjugated diene (C=C-C=C) + dienophile (C=C or C#C)
        val hasConjugatedDiene = reactants.any { hasConjugatedDieneMotif(it) }
        val hasDienophile = reactants.any { hasCarbonCarbonDoubleBond(it) || hasCarbonCarbonTripleBond(it) }
        if (hasConjugatedDiene && hasDienophile && reactants.size >= 2) {
            out += DetectedMechanism(
                type = OrganicMechanismType.DIELS_ALDER_CYCLOADDITION,
                activationBarrierKjPerMol = 78.0,
                requiresAcidCatalyst = false,
                requiresBase = false,
                minTemperatureK = 320.0,
            )
        }

        // Aldol condensation: carbonyl with alpha-hydrogen + carbonyl (base/acid catalyzed C-C coupling)
        val carbonylWithAlphaH = reactants.any { hasAlphaHydrogenCarbonyl(it) }
        val carbonylCount = reactants.count { hasAldehydeOrKetoneCarbonyl(it) }
        if (carbonylWithAlphaH && (carbonylCount >= 2 || hasHydroxide)) {
            out += DetectedMechanism(
                type = OrganicMechanismType.ALDOL_CONDENSATION,
                activationBarrierKjPerMol = 64.0,
                requiresAcidCatalyst = false,
                requiresBase = true,
                minTemperatureK = 298.15,
            )
        }

        return out
    }

    /** True if the molecule contains a `-C(=O)-OH` carboxylic acid motif. */
    @JvmStatic
    fun hasCarboxylGroup(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (c in g.atoms) {
            if (c.element.atomicNumber != 6) continue
            if (!isCarbonylCarbon(g, c.id)) continue
            val hasHydroxylO = g.neighbors(c.id).any { (o, order) ->
                o.element.atomicNumber == 8 && order == BondOrder.SINGLE && hCount(g, o.id) >= 1
            }
            if (hasHydroxylO) return true
        }
        return false
    }

    /** True if the molecule contains an alcoholic `C-OH` (where C is not a carbonyl carbon). */
    @JvmStatic
    fun hasAlcoholGroup(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (o in g.atoms) {
            if (o.element.atomicNumber != 8) continue
            if (hCount(g, o.id) < 1) continue
            val heavyNeighbors = g.neighbors(o.id).filter { it.first.element.atomicNumber != 1 }
            if (heavyNeighbors.size != 1) continue
            val (c, order) = heavyNeighbors[0]
            if (c.element.atomicNumber == 6 && order == BondOrder.SINGLE && !isCarbonylCarbon(g, c.id)) {
                return true
            }
        }
        return false
    }

    /** True if the molecule contains an ester `-C(=O)-O-C` motif. */
    @JvmStatic
    fun hasEsterGroup(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (c in g.atoms) {
            if (c.element.atomicNumber != 6) continue
            if (!isCarbonylCarbon(g, c.id)) continue
            val hasAlkoxyO = g.neighbors(c.id).any { (o, order) ->
                o.element.atomicNumber == 8 && order == BondOrder.SINGLE &&
                    g.neighbors(o.id).any { (other, oOrder) ->
                        other.id != c.id && other.element.atomicNumber == 6 && oOrder == BondOrder.SINGLE
                    }
            }
            if (hasAlkoxyO) return true
        }
        return false
    }

    /** True if the alcohol has a beta-carbon bearing at least one hydrogen (`H-C-C-OH`), enabling E2 dehydration. */
    @JvmStatic
    fun canUndergoBetaElimination(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (o in g.atoms) {
            if (o.element.atomicNumber != 8 || hCount(g, o.id) < 1) continue
            val heavyNeighbors = g.neighbors(o.id).filter { it.first.element.atomicNumber != 1 }
            if (heavyNeighbors.size != 1) continue
            val (alphaC, oOrder) = heavyNeighbors[0]
            if (alphaC.element.atomicNumber != 6 || oOrder != BondOrder.SINGLE) continue
            if (isCarbonylCarbon(g, alphaC.id)) continue
            for ((betaC, aOrder) in g.neighbors(alphaC.id)) {
                if (aOrder != BondOrder.SINGLE || betaC.element.atomicNumber != 6) continue
                if (hCount(g, betaC.id) >= 1) return true
            }
        }
        return false
    }

    /** True if the molecule has a carbon bonded to a good leaving halogen (Cl, Br, I). */
    @JvmStatic
    fun hasLeavingHalogen(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (b in g.bonds) {
            if (b.order != BondOrder.SINGLE) continue
            val a = g.atom(b.first).element.atomicNumber
            val c = g.atom(b.second).element.atomicNumber
            if ((a == 6 && c in HALOGEN_Z) || (c == 6 && a in HALOGEN_Z)) return true
        }
        return false
    }

    /** True if the molecule contains at least one non-aromatic `C=C` double bond capable of addition polymerization. */
    @JvmStatic
    fun hasCarbonCarbonDoubleBond(molecule: Molecule): Boolean {
        val g = molecule.graph
        return g.bonds.any { b ->
            b.order == BondOrder.DOUBLE &&
                g.atom(b.first).element.atomicNumber == 6 &&
                g.atom(b.second).element.atomicNumber == 6
        }
    }

    /**
     * Synthesizes the ester + H2O product graph from a carboxylic acid and an alcohol
     * by graph surgery (removing `-OH` from the acid and the `-H` on the alcohol `-OH`,
     * joining carbonyl C to alkoxy O, and returning `[ester, H2O]`).
     */
    @JvmStatic
    fun applyFischerEsterification(acid: Molecule, alcohol: Molecule): Pair<Molecule, Molecule>? {
        val gAcid = acid.graph
        val gAlc = alcohol.graph

        var carbonylC: Atom? = null
        var acidOhO: Atom? = null
        var acidOhExplicitH: Atom? = null
        for (c in gAcid.atoms) {
            if (c.element.atomicNumber != 6 || !isCarbonylCarbon(gAcid, c.id)) continue
            for ((o, order) in gAcid.neighbors(c.id)) {
                if (o.element.atomicNumber == 8 && order == BondOrder.SINGLE && hCount(gAcid, o.id) >= 1) {
                    carbonylC = c
                    acidOhO = o
                    acidOhExplicitH = gAcid.neighbors(o.id).firstOrNull { it.first.element.atomicNumber == 1 }?.first
                    break
                }
            }
            if (carbonylC != null) break
        }
        if (carbonylC == null || acidOhO == null) return null

        var alcO: Atom? = null
        var alcExplicitH: Atom? = null
        for (o in gAlc.atoms) {
            if (o.element.atomicNumber != 8 || hCount(gAlc, o.id) < 1) continue
            val heavy = gAlc.neighbors(o.id).filter { it.first.element.atomicNumber != 1 }
            if (heavy.size != 1) continue
            val (c, order) = heavy[0]
            if (c.element.atomicNumber == 6 && order == BondOrder.SINGLE && !isCarbonylCarbon(gAlc, c.id)) {
                alcO = o
                alcExplicitH = gAlc.neighbors(o.id).firstOrNull { it.first.element.atomicNumber == 1 }?.first
                break
            }
        }
        if (alcO == null) return null

        val newAtoms = mutableListOf<Atom>()
        val newBonds = mutableListOf<Bond>()
        val acidIdMap = mutableMapOf<Int, Int>()
        var nextId = 0
        for (a in gAcid.atoms) {
            if (a.id == acidOhO.id || a.id == acidOhExplicitH?.id) continue
            acidIdMap[a.id] = nextId
            newAtoms += a.copy(id = nextId)
            nextId++
        }
        for (b in gAcid.bonds) {
            val aNew = acidIdMap[b.first] ?: continue
            val bNew = acidIdMap[b.second] ?: continue
            newBonds += Bond(aNew, bNew, b.order)
        }

        val alcIdMap = mutableMapOf<Int, Int>()
        for (a in gAlc.atoms) {
            if (a.id == alcExplicitH?.id) continue
            alcIdMap[a.id] = nextId
            val adjusted = if (a.id == alcO.id && alcExplicitH == null && a.explicitHydrogens > 0) {
                a.copy(id = nextId, explicitHydrogens = a.explicitHydrogens - 1)
            } else {
                a.copy(id = nextId)
            }
            newAtoms += adjusted
            nextId++
        }
        for (b in gAlc.bonds) {
            val aNew = alcIdMap[b.first] ?: continue
            val bNew = alcIdMap[b.second] ?: continue
            newBonds += Bond(aNew, bNew, b.order)
        }

        newBonds += Bond(acidIdMap.getValue(carbonylC.id), alcIdMap.getValue(alcO.id), BondOrder.SINGLE)

        val ester = Molecule.fromGraph(MoleculeGraph(newAtoms, newBonds))
        val water = Molecule.fromSMILESlike("O")
        return ester to water
    }

    /**
     * Evaluates kinetic (1,2-addition, low T) vs thermodynamic (1,4-addition, high T) regioselectivity
     * for electrophilic addition to a conjugated diene (`C=C-C=C`), derived directly from graph topology & T.
     */
    @JvmStatic
    fun evaluateConjugatedDieneAddition(diene: Molecule, temperatureK: Double): DieneAdditionSelectivity? {
        if (!hasConjugatedDiene(diene)) return null
        // Kinetic 1,2-product dominates at low T (< 273 K); thermodynamic 1,4-product dominates at elevated T (> 313 K)
        val frac14 = (1.0 / (1.0 + kotlin.math.exp(-(temperatureK - 293.15) / 18.0))).coerceIn(0.05, 0.95)
        val frac12 = 1.0 - frac14
        val control = if (frac14 >= 0.5) "THERMODYNAMIC_1_4" else "KINETIC_1_2"
        return DieneAdditionSelectivity(
            fraction12Adduct = frac12,
            fraction14Adduct = frac14,
            dominantControl = control,
        )
    }

    /** True if the molecule contains a conjugated `C=C-C=C` diene motif. */
    @JvmStatic
    fun hasConjugatedDiene(molecule: Molecule): Boolean {
        val g = molecule.graph
        val doubleC = g.bonds.filter {
            it.order == BondOrder.DOUBLE &&
                g.atom(it.first).element.atomicNumber == 6 &&
                g.atom(it.second).element.atomicNumber == 6
        }
        if (doubleC.size < 2) return false
        for (i in doubleC.indices) {
            for (j in i + 1 until doubleC.size) {
                val aSet = setOf(doubleC[i].first, doubleC[i].second)
                val bSet = setOf(doubleC[j].first, doubleC[j].second)
                if (aSet.intersect(bSet).isNotEmpty()) continue
                val linkedBySingle = g.bonds.any { b ->
                    b.order == BondOrder.SINGLE &&
                        ((b.first in aSet && b.second in bSet) || (b.second in aSet && b.first in bSet))
                }
                if (linkedBySingle) return true
            }
        }
        return false
    }

    data class DieneAdditionSelectivity(
        val fraction12Adduct: Double,
        val fraction14Adduct: Double,
        val dominantControl: String,
    )

    private fun isHydroxideDonor(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (o in g.atoms) {
            if (o.element.atomicNumber != 8 || hCount(g, o.id) < 1) continue
            val heavy = g.neighbors(o.id).filter { it.first.element.atomicNumber != 1 }
            if (heavy.isEmpty() && o.formalCharge == -1) return true
            if (heavy.any { it.first.element.atomicNumber !in setOf(1, 6, 7, 8) }) return true
        }
        return false
    }

    private fun formatPolymerRepeatUnit(monomer: Molecule, table: ElementTable): String {
        val g = monomer.graph
        val byZ = table.all().associateBy { it.atomicNumber }
        val counts = mutableMapOf<Int, Int>()
        var totalH = 0
        for (a in g.atoms) {
            if (a.element.atomicNumber == 1) {
                totalH++
            } else {
                counts[a.element.atomicNumber] = (counts[a.element.atomicNumber] ?: 0) + 1
                totalH += a.explicitHydrogens + g.implicitHydrogens(a.id)
            }
        }
        if (totalH > 0) counts[1] = totalH
        val ordered = buildList {
            if (counts.containsKey(6)) add(6)
            if (counts.containsKey(1)) add(1)
            counts.keys.filter { it != 6 && it != 1 }.sorted().forEach { add(it) }
        }
        val body = ordered.joinToString("") { z ->
            val sym = byZ[z]?.symbol ?: "E$z"
            val n = counts.getValue(z)
            if (n == 1) sym else "$sym$n"
        }
        return "(-$body-)n"
    }

    /**
     * Kucherov Reaction (Alkyne Hydration + Eltekov Keto–Enol Tautomerization) strictly from [MoleculeGraph]:
     * - Any alkyne (`C#C` triple bond) + H2O with acid + Hg2+ (or Ru/Au) catalyst at T >= 320 K:
     *   * Acetylene (`C#C`, 2 carbons) -> unstable vinyl alcohol -> Acetaldehyde (`CC=O`)!
     *   * Any substituted alkyne (`R-C#CH`, >=3 carbons) -> Markovnikov enol -> Ketone (`R-C(=O)CH3`)!
     */
    data class KucherovHydrationResult(
        val reacts: Boolean,
        val productClass: String,
        val productMolecule: Molecule?,
        val equation: String,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateKucherovAlkyneHydration(
        alkyne: Molecule,
        hasAcidCatalyst: Boolean = true,
        hasMercuryOrMetalCatalyst: Boolean = true,
        temperatureKelvin: Double = 353.15,
    ): KucherovHydrationResult {
        val g = alkyne.graph
        val hasTripleCC = g.bonds.any { b ->
            b.order == BondOrder.TRIPLE &&
                g.atom(b.first).element.atomicNumber == 6 &&
                g.atom(b.second).element.atomicNumber == 6
        }
        if (!hasTripleCC || !hasAcidCatalyst || !hasMercuryOrMetalCatalyst || temperatureKelvin < 315.0) {
            return KucherovHydrationResult(false, "NO_REACTION", null, "No Kucherov hydration under these conditions")
        }
        val cCount = g.atoms.count { it.element.atomicNumber == 6 }
        return if (cCount == 2) {
            // Acetylene (HC#CH) -> acetaldehyde (CH3CHO) via Eltekov keto-enol tautomerization
            val prod = Molecule.fromSMILESlike("CC=O")
            KucherovHydrationResult(true, "ALDEHYDE_ELTEKOV", prod, "C2H2 + H2O --(Hg2+/H+)--> CH3CHO")
        } else {
            // Substituted terminal/internal alkyne -> Markovnikov ketone (C_n H_2n O)
            val alkylChain = "C".repeat((cCount - 2).coerceAtLeast(1))
            val prod = runCatching { Molecule.fromSMILESlike("${alkylChain}C(=O)C") }.getOrNull()
            KucherovHydrationResult(
                true,
                "KETONE_MARKOVNIKOV",
                prod,
                "${alkyne.formula()} + H2O --(Hg2+/H+)--> ${prod?.formula() ?: "ketone"}",
            )
        }
    }

    /** True if the molecule contains a 6-membered conjugated aromatic carbon ring (benzene-like). */
    @JvmStatic
    fun hasSixMemberedAromaticRing(molecule: Molecule): Boolean {
        val g = molecule.graph
        val sp2Carbons = g.atoms.filter { a ->
            a.element.atomicNumber == 6 && g.neighbors(a.id).any { it.second == BondOrder.DOUBLE }
        }
        return sp2Carbons.size >= 6 && g.bonds.count { b ->
            g.atom(b.first).element.atomicNumber == 6 && g.atom(b.second).element.atomicNumber == 6
        } >= 6
    }

    private fun isAromaticElectrophile(molecule: Molecule): Boolean {
        val f = molecule.formula()
        val atoms = molecule.graph.atoms
        val isDiatomicHalogen = atoms.size == 2 &&
            atoms[0].element.atomicNumber == atoms[1].element.atomicNumber &&
            atoms[0].element.atomicNumber in setOf(17, 35)
        return isDiatomicHalogen || f == "HNO3" || f == "H2SO4" || f == "SO3"
    }

    /** True if the molecule contains an organomagnesium `C-Mg` bond (Grignard reagent). */
    @JvmStatic
    fun hasCarbonMagnesiumBond(molecule: Molecule): Boolean {
        val g = molecule.graph
        return g.bonds.any { b ->
            val z1 = g.atom(b.first).element.atomicNumber
            val z2 = g.atom(b.second).element.atomicNumber
            (z1 == 6 && z2 == 12) || (z1 == 12 && z2 == 6)
        }
    }

    /** True if the molecule contains an aldehyde or ketone `C=O` (excluding carboxylic acids/esters). */
    @JvmStatic
    fun hasAldehydeOrKetoneCarbonyl(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (c in g.atoms) {
            if (c.element.atomicNumber != 6 || !isCarbonylCarbon(g, c.id)) continue
            val hasSingleO = g.neighbors(c.id).any { (n, ord) -> n.element.atomicNumber == 8 && ord == BondOrder.SINGLE }
            if (!hasSingleO) return true
        }
        return false
    }

    /** True if a carbonyl carbon has an adjacent sp3 alpha-carbon bearing at least one H (for enolate/aldol). */
    @JvmStatic
    fun hasAlphaHydrogenCarbonyl(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (c in g.atoms) {
            if (c.element.atomicNumber != 6 || !isCarbonylCarbon(g, c.id)) continue
            val hasSingleO = g.neighbors(c.id).any { (n, ord) -> n.element.atomicNumber == 8 && ord == BondOrder.SINGLE }
            if (hasSingleO) continue
            for ((nb, ord) in g.neighbors(c.id)) {
                if (nb.element.atomicNumber == 6 && ord == BondOrder.SINGLE && hCount(g, nb.id) >= 1) {
                    return true
                }
            }
        }
        return false
    }

    /** True if the molecule contains a conjugated 1,3-diene motif (`C=C-C=C`). */
    @JvmStatic
    fun hasConjugatedDieneMotif(molecule: Molecule): Boolean {
        val g = molecule.graph
        for (bond in g.bonds) {
            if (bond.order != BondOrder.SINGLE) continue
            val c2 = g.atom(bond.first)
            val c3 = g.atom(bond.second)
            if (c2.element.atomicNumber != 6 || c3.element.atomicNumber != 6) continue
            val c2HasDoubleC = g.neighbors(c2.id).any { (n, o) -> n.id != c3.id && n.element.atomicNumber == 6 && o == BondOrder.DOUBLE }
            val c3HasDoubleC = g.neighbors(c3.id).any { (n, o) -> n.id != c2.id && n.element.atomicNumber == 6 && o == BondOrder.DOUBLE }
            if (c2HasDoubleC && c3HasDoubleC) return true
        }
        return false
    }

    /** True if the molecule contains a `C#C` alkyne triple bond. */
    @JvmStatic
    fun hasCarbonCarbonTripleBond(molecule: Molecule): Boolean {
        val g = molecule.graph
        return g.bonds.any { b ->
            b.order == BondOrder.TRIPLE &&
                g.atom(b.first).element.atomicNumber == 6 &&
                g.atom(b.second).element.atomicNumber == 6
        }
    }
}
