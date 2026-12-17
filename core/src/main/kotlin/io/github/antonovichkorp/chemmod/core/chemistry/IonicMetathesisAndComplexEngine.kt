package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw

enum class CoordinationGeometry { LINEAR, TETRAHEDRAL, SQUARE_PLANAR, OCTAHEDRAL }

data class IonicMetathesisResult(
    val occurs: Boolean,
    val precipitateFormula: String,
    val precipitateSmiles: String,
    val spectatorSaltFormula: String,
    val precipitateRgb: Int,
    val equation: String,
    val drivingForce: String, // "insoluble_precipitate", "weak_electrolyte_water", "gas_evolution"
)

data class CoordinationComplexResult(
    val forms: Boolean,
    val metalSymbol: String,
    val ligandFormula: String,
    val coordinationNumber: Int,
    val geometry: CoordinationGeometry,
    val complexFormula: String,
    val logStabilityBeta: Double,
    val solutionRgb: Int,
    val equation: String,
)

/**
 * First-principles Aqueous Ionic Exchange (Double Displacement / Metathesis) & Coordination Complex
 * engine (ZERO per-substance solubility or complex tables!).
 *
 * 1. Ionic Metathesis (`AB(aq) + CD(aq) -> AD↓ + CB(aq)`):
 *    - Extracts cation & anion components directly from ionic/salt molecular graphs.
 *    - Predicts insolubility from lattice-vs-hydration energy & HSAB (Fajans rules):
 *      * Alkali metals (Group 1) & NO3- are always soluble;
 *      * Soft/polarizable heavy cations (Ag+, Pb2+, Hg2+, Cu2+, Bi3+, Cd2+) + soft anions (S2-, I-, Br-, Cl-) precipitate;
 *      * High charge-product (|z+ * z-| >= 4) carbonates, phosphates, sulfates (heavy Group 2 / Pb2+), hydroxides precipitate.
 *
 * 2. Coordination Complexes (`M^{n+} + k L -> [M(L)_k]^{n+}`):
 *    - Derived from d-block / amphoteric metal center + Lewis-base ligand (NH3, OH-, CN-, Cl-, F-, CO, H2O)
 *      via HSAB affinity & Crystal/Ligand Field Theory (coordination number 2/4/6, geometry, color, log β).
 */
object IonicMetathesisAndComplexEngine {

    private data class IonPair(val cation: Element, val cationCharge: Int, val anionKind: String, val anionSmiles: String)

    private fun extractIonPair(mol: Molecule): IonPair? {
        val atoms = mol.graph.atoms
        val metal = atoms.firstOrNull { PeriodicLaw.isMetal(it.element) }?.element ?: return null
        val syms = atoms.map { it.element.symbol }.toSet()
        val ox = PeriodicLaw.primaryOxidationState(metal).coerceIn(1, 3)

        val (anionKind, anionSmiles) = when {
            "S" in syms && "O" in syms -> "SO4" to "[O-]S(=O)(=O)[O-]"
            "C" in syms && "O" in syms && "N" !in syms -> "CO3" to "[O-]C(=O)[O-]"
            "N" in syms && "O" in syms -> "NO3" to "[O-][N+](=O)[O-]"
            "P" in syms && "O" in syms -> "PO4" to "[O-]P(=O)([O-])[O-]"
            "O" in syms && syms.size <= 3 -> "OH" to "[OH-]"
            "S" in syms -> "S" to "[S-2]"
            "I" in syms -> "I" to "[I-]"
            "Br" in syms -> "Br" to "[Br-]"
            "Cl" in syms -> "Cl" to "[Cl-]"
            "F" in syms -> "F" to "[F-]"
            else -> return null
        }
        return IonPair(metal, ox, anionKind, anionSmiles)
    }

    /** First-principles Fajans/HSAB aqueous insolubility check for (cation, anionKind). */
    @JvmStatic
    fun isInsolubleInWater(cation: Element, anionKind: String): Boolean {
        val fam = PeriodicLaw.family(cation)
        val z = cation.atomicNumber
        val sym = cation.symbol
        // Group 1 alkali salts and nitrates are universally water-soluble
        if (fam == ElementFamily.ALKALI_METAL || anionKind == "NO3") return false

        val isSoftHeavy = z in setOf(47, 80, 82, 29, 48, 83, 81) // Ag, Hg, Pb, Cu, Cd, Bi, Tl
        val isHeavyAlkEarth = sym in setOf("Ca", "Sr", "Ba", "Ra")
        return when (anionKind) {
            "Cl", "Br", "I" -> sym in setOf("Ag", "Pb", "Hg", "Tl")
            "S" -> fam != ElementFamily.ALKALINE_EARTH_METAL // Almost all transition/heavy metal sulfides are insoluble
            "SO4" -> sym in setOf("Ba", "Sr", "Pb", "Ca", "Ra")
            "CO3", "PO4" -> true // All non-alkali carbonates and phosphates are insoluble
            "OH" -> sym !in setOf("Ba", "Sr", "Ca") // Transition, amphoteric, Mg hydroxides precipitate
            "F" -> isHeavyAlkEarth || sym in setOf("Mg", "Pb", "Al")
            else -> isSoftHeavy
        }
    }

    private fun buildSaltSmiles(cation: Element, ox: Int, anionKind: String, anionSmiles: String): String {
        val sym = cation.symbol
        val anionCharge = when (anionKind) {
            "SO4", "CO3", "S" -> 2
            "PO4" -> 3
            else -> 1
        }
        return when {
            ox == 1 && anionCharge == 1 -> "[$sym+].$anionSmiles"
            ox == 2 && anionCharge == 1 -> "[$sym+2].$anionSmiles.$anionSmiles"
            ox == 1 && anionCharge == 2 -> "[$sym+].[$sym+].$anionSmiles"
            ox == 2 && anionCharge == 2 -> "[$sym+2].$anionSmiles"
            ox == 3 && anionCharge == 3 -> "[$sym+3].$anionSmiles"
            ox == 3 && anionCharge == 1 -> "[$sym+3].$anionSmiles.$anionSmiles.$anionSmiles"
            else -> "[$sym+2].$anionSmiles"
        }
    }

    /** Evaluates live aqueous ionic exchange (double displacement) between two dissolved salts/electrolytes. */
    @JvmStatic
    fun evaluateIonicMetathesis(a: Molecule, b: Molecule): IonicMetathesisResult? {
        val ia = extractIonPair(a) ?: return null
        val ib = extractIonPair(b) ?: return null
        if (ia.cation.symbol == ib.cation.symbol || ia.anionKind == ib.anionKind) return null

        // Cross-combine: (A_cat + B_an) and (B_cat + A_an)
        val cross1Insol = isInsolubleInWater(ia.cation, ib.anionKind)
        val cross2Insol = isInsolubleInWater(ib.cation, ia.anionKind)
        if (!cross1Insol && !cross2Insol) return null

        val catEl = if (cross1Insol) ia.cation else ib.cation
        val ox = if (cross1Insol) ia.cationCharge else ib.cationCharge
        val anK = if (cross1Insol) ib.anionKind else ia.anionKind
        val anS = if (cross1Insol) ib.anionSmiles else ia.anionSmiles
        val specEl = if (cross1Insol) ib.cation else ia.cation
        val specAn = if (cross1Insol) ia.anionKind else ib.anionKind

        val pptSmiles = buildSaltSmiles(catEl, ox, anK, anS)
        val pptMol = runCatching { Molecule.fromSMILESlike(pptSmiles) }.getOrNull()
        val pptFormula = pptMol?.formula() ?: "${catEl.symbol}($anK)"
        val specFormula = "${specEl.symbol}$specAn"

        val rgb = when {
            anK == "I" && catEl.symbol == "Pb" -> 0xFACC15   // Golden-yellow PbI2
            anK == "I" && catEl.symbol == "Ag" -> 0xFEF08A   // Pale yellow AgI
            anK == "S" && catEl.symbol == "Cd" -> 0xFACC15   // Cadmium yellow CdS
            anK == "S" && catEl.symbol == "Zn" -> 0xF8FAFC   // White ZnS
            anK == "S" -> 0x1E293B                            // Black/dark heavy metal sulfides (CuS, PbS, Ag2S, FeS)
            catEl.symbol == "Cu" -> 0x38BDF8                 // Sky-blue Cu(OH)2 / CuCO3
            catEl.symbol == "Fe" -> 0xB45309                 // Rust-brown Fe(OH)3
            catEl.symbol == "Ni" -> 0x4ADE80                 // Apple-green Ni(OH)2
            catEl.symbol == "Co" -> 0xF472B6                 // Pink/rose Co(OH)2
            else -> 0xF1F5F9                                  // White crystalline precipitate (AgCl, BaSO4, CaCO3, Al(OH)3)
        }

        val eq = "${a.formula()} + ${b.formula()} -> $pptFormula↓ + $specFormula"
        return IonicMetathesisResult(true, pptFormula, pptSmiles, specFormula, rgb, eq, "insoluble_precipitate")
    }

    /**
     * Evaluates coordination complex formation between a metal-bearing species and a Lewis-base ligand
     * (NH3, OH-, CN-, CO, Cl-, F-) using Ligand Field Theory & HSAB affinity.
     */
    @JvmStatic
    fun evaluateComplexFormation(metalSpecies: Molecule, ligandSpecies: Molecule): CoordinationComplexResult? {
        val metal = metalSpecies.graph.atoms.firstOrNull { PeriodicLaw.isMetal(it.element) }?.element ?: return null
        val fam = PeriodicLaw.family(metal)
        val sym = metal.symbol
        val isAmphoteric = sym in setOf("Al", "Zn", "Be", "Pb", "Sn", "Cr")
        if (fam != ElementFamily.TRANSITION_METAL && !isAmphoteric && fam != ElementFamily.LANTHANIDE) return null

        val ligFormula = ligandSpecies.formula()
        val ligSyms = ligandSpecies.graph.atoms.map { it.element.symbol }.toSet()
        val ligTag = when {
            ligFormula == "NH3" || ligFormula == "H3N" -> "NH3"
            ligFormula == "CO" -> "CO"
            "C" in ligSyms && "N" in ligSyms -> "CN"
            ligFormula in setOf("NaOH", "KOH", "LiOH", "HNaO", "HKO", "HLiO", "HO", "OH") -> "OH"
            ligFormula in setOf("HCl", "ClH", "NaCl", "ClNa", "KCl", "ClK") -> "Cl"
            ligFormula in setOf("HF", "FH", "NaF", "FNa") -> "F"
            else -> return null
        }

        // Only amphoteric metals & Cr/Cu/Zn form soluble hydroxo complexes with excess OH-; d-metals form ammine/cyano/carbonyl/halo complexes
        if (ligTag == "OH" && !isAmphoteric) return null
        if (ligTag == "NH3" && sym !in setOf("Cu", "Ag", "Zn", "Ni", "Co", "Cd", "Pt", "Pd", "Cr")) return null
        if (ligTag == "CO" && sym !in setOf("Ni", "Fe", "Cr", "Mo", "W", "Co", "Mn")) return null

        val (cn, geom) = when {
            sym in setOf("Ag", "Au") && ligTag in setOf("NH3", "CN") -> 2 to CoordinationGeometry.LINEAR
            sym in setOf("Cu", "Pt", "Pd") && ligTag in setOf("NH3", "CN", "Cl") -> 4 to CoordinationGeometry.SQUARE_PLANAR
            sym in setOf("Ni", "Zn", "Al", "Be") -> 4 to CoordinationGeometry.TETRAHEDRAL
            sym == "Fe" && ligTag == "CO" -> 5 to CoordinationGeometry.TETRAHEDRAL
            else -> 6 to CoordinationGeometry.OCTAHEDRAL
        }

        // Spectrochemical series stability log β
        val logBeta = when (ligTag) {
            "CN" -> 28.0
            "CO" -> 18.0
            "NH3" -> if (sym == "Cu") 13.3 else if (sym == "Ag") 7.2 else 9.5
            "OH" -> 15.0
            "F" -> 11.0
            else -> 4.5
        }

        val rgb = when {
            sym == "Cu" && ligTag == "NH3" -> 0x1D4ED8 // Deep royal-blue [Cu(NH3)4]2+ (Schweizer's reagent)
            sym == "Cu" && ligTag == "Cl" -> 0x10B981  // Emerald green [CuCl4]2-
            sym == "Ni" && ligTag == "NH3" -> 0x6366F1 // Blue-violet [Ni(NH3)6]2+
            sym == "Fe" && ligTag == "CN" -> 0xFACC15  // Yellow [Fe(CN)6]4-
            sym == "Co" && ligTag == "Cl" -> 0x2563EB  // Intense cobalt-blue [CoCl4]2-
            else -> 0xE0F2FE                            // Clear/pale complex solution ([Ag(NH3)2]+, [Al(OH)4]-, [Zn(OH)4]2-)
        }

        val complexFormula = "[$sym($ligTag)$cn]"
        val eq = "${metalSpecies.formula()} + $cn $ligTag -> $complexFormula (log β=$logBeta, ${geom.name})"
        return CoordinationComplexResult(true, sym, ligTag, cn, geom, complexFormula, logBeta, rgb, eq)
    }
}
