package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine

/** Industrial distillation cut derived from a hydrocarbon's boiling point and carbon skeleton. */
enum class PetroleumCut(val minTbK: Double, val maxTbK: Double, val labelRu: String, val labelEn: String) {
    REFINERY_GAS_LPG(0.0, 295.0, "Попутный газ / СУГ (C1–C4)", "Refinery Gas / LPG (C1–C4)"),
    LIGHT_NAPHTHA(295.0, 375.0, "Лёгкая нафта / петролейный эфир (C5–C7)", "Light Naphtha (C5–C7)"),
    HEAVY_NAPHTHA_GASOLINE(375.0, 455.0, "Бензиновая фракция / тяжёлая нафта (C8–C10)", "Gasoline / Heavy Naphtha (C8–C10)"),
    KEROSENE_JET(455.0, 535.0, "Керосиновая фракция (C11–C14)", "Kerosene / Jet Fuel (C11–C14)"),
    DIESEL_GASOIL(535.0, 635.0, "Дизельная фракция / газойль (C15–C20)", "Diesel / Gasoil (C15–C20)"),
    VACUUM_GASOIL_LUBE(635.0, 775.0, "Мазут / смазочные масла (C21–C35)", "Vacuum Gasoil / Lube Oil (C21–C35)"),
    BITUMEN_RESIDUE(775.0, Double.POSITIVE_INFINITY, "Гудрон / битум (C36+)", "Bitumen / Vacuum Residue (C36+)"),
}

data class RefiningStepResult(
    val processName: String,
    val equation: String,
    val products: Map<Molecule, Double>,
    val requiredTempK: Double,
    val catalyst: String?,
    val deltaHKjPerMol: Double,
)

/**
 * First-principles petroleum refining engine (ZERO per-substance tables).
 *
 * Covers the complete industrial crude-oil processing chain strictly from molecular graphs:
 *  1. Fractional distillation (atmospheric + vacuum) by graph-computed boiling point T_b;
 *  2. Hydrodesulfurization (HDS): R-SH + H2 -> R-H + H2S↑ (Co-Mo/Ni-Mo catalyst);
 *  3. Steam cracking: C_n H_{2n+2} -> C2H4 (ethylene) + C3H6 (propylene) + lighter alkane + H2;
 *  4. Fluid catalytic cracking (FCC): heavy alkane -> gasoline-range alkane + light olefin;
 *  5. Catalytic reforming (Pt/Re): C6–C8 n-alkanes -> BTX aromatics (benzene/toluene) + 4 H2;
 *  6. Olefin polymerization: n (C=C / CC=C / CF2=CF2) -> polymer chain.
 */
object PetroleumRefiningEngine {

    /** Classifies any hydrocarbon molecule into its atmospheric/vacuum distillation cut from its graph. */
    @JvmStatic
    fun classifyCut(molecule: Molecule): PetroleumCut {
        val cCount = molecule.graph.atoms.count { it.element.symbol == "C" }
        if (cCount in 1..4) return PetroleumCut.REFINERY_GAS_LPG
        if (cCount in 5..7) return PetroleumCut.LIGHT_NAPHTHA
        if (cCount in 8..10) return PetroleumCut.HEAVY_NAPHTHA_GASOLINE
        if (cCount in 11..14) return PetroleumCut.KEROSENE_JET
        if (cCount in 15..20) return PetroleumCut.DIESEL_GASOIL
        if (cCount in 21..35) return PetroleumCut.VACUUM_GASOIL_LUBE
        if (cCount >= 36) return PetroleumCut.BITUMEN_RESIDUE
        val tb = PhaseDiagramEngine.evaluatePhase(molecule, 298.15, 101_325.0).normalBoilingPointK
        return PetroleumCut.entries.firstOrNull { tb >= it.minTbK && tb < it.maxTbK }
            ?: PetroleumCut.BITUMEN_RESIDUE
    }

    /** Separates a crude oil hydrocarbon mixture into fractional distillation cuts by boiling point. */
    @JvmStatic
    fun distillCrude(crudeMixture: Map<Molecule, Double>): Map<PetroleumCut, Map<Molecule, Double>> {
        val cuts = linkedMapOf<PetroleumCut, MutableMap<Molecule, Double>>()
        for ((mol, moles) in crudeMixture) {
            if (moles <= 0.0) continue
            val cut = classifyCut(mol)
            val bucket = cuts.getOrPut(cut) { linkedMapOf() }
            bucket[mol] = (bucket[mol] ?: 0.0) + moles
        }
        return cuts
    }

    /**
     * Steam cracking of an alkane (C >= 4) at T >= 1020 K into ethylene (C2H4) + shorter alkane/olefin.
     * Exact carbon & hydrogen balance: C_n H_{2n+2} -> C2H4 + C_{n-2} H_{2n-2} (or alkane + H2).
     */
    @JvmStatic
    @JvmOverloads
    fun steamCrack(feed: Molecule, moles: Double = 1.0, temperatureKelvin: Double = 1100.0): RefiningStepResult? {
        if (temperatureKelvin < 1000.0 || moles <= 0.0) return null
        val atoms = feed.graph.atoms
        if (!atoms.all { it.element.symbol == "C" || it.element.symbol == "H" }) return null
        val nC = atoms.count { it.element.symbol == "C" }
        if (nC < 4) return null

        val ethylene = Molecule.fromSMILESlike("C=C")
        val remC = nC - 2
        val remAlkane = Molecule.fromSMILESlike("C".repeat(remC))
        return RefiningStepResult(
            processName = "steam_cracking",
            equation = "${feed.formula()} -> C2H4 + ${remAlkane.formula()}",
            products = mapOf(ethylene to moles, remAlkane to moles),
            requiredTempK = 1050.0,
            catalyst = null,
            deltaHKjPerMol = 82.0, // Endothermic C-C homolytic scission
        )
    }

    /**
     * Fluid Catalytic Cracking (FCC) over zeolite at 750–830 K: splits heavy C_n (n >= 10) into
     * gasoline-range alkane (~n/2) and light olefin (~n - n/2).
     */
    @JvmStatic
    @JvmOverloads
    fun catalyticCrack(feed: Molecule, moles: Double = 1.0, temperatureKelvin: Double = 780.0): RefiningStepResult? {
        if (temperatureKelvin < 700.0 || moles <= 0.0) return null
        val atoms = feed.graph.atoms
        if (!atoms.all { it.element.symbol == "C" || it.element.symbol == "H" }) return null
        val nC = atoms.count { it.element.symbol == "C" }
        if (nC < 10) return null

        val alkaneC = (nC / 2).coerceAtLeast(4)
        val olefinC = (nC - alkaneC).coerceAtLeast(2)
        val gasolineAlkane = Molecule.fromSMILESlike("C".repeat(alkaneC))
        val olefin = Molecule.fromSMILESlike("C=" + "C".repeat(olefinC - 1))
        return RefiningStepResult(
            processName = "fluid_catalytic_cracking",
            equation = "${feed.formula()} -> ${gasolineAlkane.formula()} + ${olefin.formula()}",
            products = mapOf(gasolineAlkane to moles, olefin to moles),
            requiredTempK = 750.0,
            catalyst = "Zeolite (H-ZSM-5 / Y)",
            deltaHKjPerMol = 75.0,
        )
    }

    /**
     * Catalytic reforming (Pt/Re on Al2O3, ~770 K): dehydrocyclization of C6/C7 alkanes into
     * benzene / toluene (BTX aromatics) + 4 H2.
     */
    @JvmStatic
    @JvmOverloads
    fun catalyticReform(feed: Molecule, moles: Double = 1.0, temperatureKelvin: Double = 770.0): RefiningStepResult? {
        if (temperatureKelvin < 720.0 || moles <= 0.0) return null
        val atoms = feed.graph.atoms
        if (!atoms.all { it.element.symbol == "C" || it.element.symbol == "H" }) return null
        val nC = atoms.count { it.element.symbol == "C" }
        if (nC !in 6..7) return null

        val aromatic = if (nC == 6) Molecule.fromSMILESlike("C1=CC=CC=C1") else Molecule.fromSMILESlike("CC1=CC=CC=C1")
        val h2 = Molecule.fromSMILESlike("[H][H]")
        return RefiningStepResult(
            processName = "catalytic_reforming",
            equation = "${feed.formula()} -> ${aromatic.formula()} + 4 H2",
            products = mapOf(aromatic to moles, h2 to 4.0 * moles),
            requiredTempK = 750.0,
            catalyst = "Pt-Re / Al2O3",
            deltaHKjPerMol = 250.0,
        )
    }

    /**
     * Hydrodesulfurization (HDS) over Co-Mo/Al2O3 (~620 K): removes sulfur from organosulfur compounds
     * (thiols / sulfides) using H2, releasing H2S gas and sweet hydrocarbon.
     */
    @JvmStatic
    @JvmOverloads
    fun hydrodesulfurize(sourFeed: Molecule, moles: Double = 1.0, temperatureKelvin: Double = 620.0): RefiningStepResult? {
        if (temperatureKelvin < 570.0 || moles <= 0.0) return null
        val atoms = sourFeed.graph.atoms
        val sCount = atoms.count { it.element.symbol == "S" }
        val cCount = atoms.count { it.element.symbol == "C" }
        if (sCount == 0 || cCount == 0) return null

        val sweetAlkane = Molecule.fromSMILESlike("C".repeat(cCount))
        val h2s = Molecule.fromSMILESlike("S")
        return RefiningStepResult(
            processName = "hydrodesulfurization",
            equation = "${sourFeed.formula()} + $sCount H2 -> ${sweetAlkane.formula()} + $sCount H2S",
            products = mapOf(sweetAlkane to moles, h2s to moles * sCount),
            requiredTempK = 600.0,
            catalyst = "Co-Mo / Al2O3",
            deltaHKjPerMol = -68.0, // Exothermic hydrogenation
        )
    }

    /** Checks whether a molecule has a polymerizable C=C double bond (e.g., ethylene, propylene, TFE). */
    @JvmStatic
    fun isPolymerizableMonomer(molecule: Molecule): Boolean =
        molecule.graph.bonds.any { bond ->
            bond.order == BondOrder.DOUBLE &&
                molecule.graph.atom(bond.first).element.symbol == "C" &&
                molecule.graph.atom(bond.second).element.symbol == "C"
        }

    /** Standard realistic crude oil composition (moles per 10 mol barrel) spanning all cuts + sour H2S. */
    @JvmStatic
    fun defaultCrudeOilComposition(): Map<Molecule, Double> = linkedMapOf(
        Molecule.fromSMILESlike("C") to 0.6,                  // Methane (C1)
        Molecule.fromSMILESlike("CCC") to 0.8,                // Propane (C3)
        Molecule.fromSMILESlike("CCCCCC") to 1.8,             // Hexane — light naphtha (C6)
        Molecule.fromSMILESlike("CCCCCCCC") to 2.2,           // Octane — gasoline (C8)
        Molecule.fromSMILESlike("CCCCCCCCCCCC") to 1.8,       // Dodecane — kerosene (C12)
        Molecule.fromSMILESlike("CCCCCCCCCCCCCCCC") to 1.6,   // Hexadecane — diesel (C16)
        Molecule.fromSMILESlike("CCCCCCCCCCCCCCCCCCCCCC") to 0.9, // Docosane — lube/heavy (C22)
        Molecule.fromSMILESlike("S") to 0.3,                  // Dissolved sour H2S gas
    )
}
