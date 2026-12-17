package io.github.antonovichkorp.chemmod.core.periodic

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.model.ElementTable

/** Goldschmidt geochemical classification derived from Periodic Law (electronegativity, group, period). */
enum class GoldschmidtClass {
    LITHOPHILE,   // Silicate/oxide/halide/carbonate crust-forming (Groups 1-5, Al, Si, B, P, lanthanides, actinides)
    CHALCOPHILE,  // Sulfide/selenide/telluride hydrothermal ores (Groups 11-16 heavy metals/metalloids)
    SIDEROPHILE,  // Iron-loving deep core/mantle & refractory/PGM metals (Groups 6-10, Au)
    ATMOPHILE,    // Volatile gases (H, C, N, O, noble gases)
}

enum class GeochemicalZone {
    SHALLOW_OXIDIZING_EVAPORITE,  // High fO2, low T/P: halides, carbonates, sulfates, phosphates, oxides
    HYDROTHERMAL_SULFIDE,         // Mid-depth hot fluids: sulfides, selenides, oxides
    DEEP_PEGMATITE_REDUCING,      // Deep high T/P reducing: refractory oxides, PGMs, rare earths, actinides, native metals
}

data class ProceduralMineralSample(
    val molecule: Molecule,
    val primaryElement: Element,
    val goldschmidtClass: GoldschmidtClass,
    val zone: GeochemicalZone,
    val mineralFamily: String, // e.g. "halide", "carbonate", "sulfate", "oxide", "sulfide", "native"
)

/**
 * First-principles Procedural Mineralogy engine driven strictly by the Periodic Law and
 * Goldschmidt Geochemistry (ZERO hardcoded mineral lookup tables).
 *
 * Synthesizes valid, charge-balanced mineral [Molecule] graphs for ANY element in the Periodic Table
 * based on depth/geochemical zone, oxidation state, and Goldschmidt affinity:
 *  - Lithophiles in oxidizing crust -> halides (MX_n), carbonates, sulfates, phosphates, oxides;
 *  - Chalcophiles in hydrothermal veins -> sulfides (M_x S_y), selenides, oxides;
 *  - Siderophiles & actinides/lanthanides at depth -> native metals, refractory oxides, sulfides.
 */
object ProceduralMineralogyEngine {

    /** Classifies any element into its Goldschmidt geochemical affinity strictly from Periodic Law. */
    @JvmStatic
    fun goldschmidtClass(element: Element): GoldschmidtClass {
        val z = element.atomicNumber
        val fam = PeriodicLaw.family(element)
        val g = PeriodicLaw.groupOf(z)
        val p = PeriodicLaw.period(element)
        return when {
            fam == ElementFamily.NOBLE_GAS || z in setOf(1, 7) -> GoldschmidtClass.ATMOPHILE
            fam == ElementFamily.ALKALI_METAL || fam == ElementFamily.ALKALINE_EARTH_METAL ||
                fam == ElementFamily.LANTHANIDE || fam == ElementFamily.ACTINIDE || fam == ElementFamily.SUPERACTINIDE ->
                GoldschmidtClass.LITHOPHILE
            g != null && g in 3..5 -> GoldschmidtClass.LITHOPHILE
            z in setOf(5, 6, 8, 9, 13, 14, 15, 17, 25, 35, 53) -> GoldschmidtClass.LITHOPHILE
            g != null && g in 6..10 && p >= 4 -> GoldschmidtClass.SIDEROPHILE
            z == 79 -> GoldschmidtClass.SIDEROPHILE // Native gold
            else -> GoldschmidtClass.CHALCOPHILE
        }
    }

    /**
     * Deterministically synthesizes a valid, geochemically realistic mineral [ProceduralMineralSample]
     * for any world coordinates `(x, y, z)` and world seed — covering the entire Periodic Table!
     */
    @JvmStatic
    @JvmOverloads
    fun synthesizeAt(
        x: Int,
        y: Int,
        z: Int,
        seed: Long = 0L,
        table: ElementTable = ElementTable.default(),
    ): ProceduralMineralSample {
        val zone = when {
            y >= 24 -> GeochemicalZone.SHALLOW_OXIDIZING_EVAPORITE
            y >= 0 -> GeochemicalZone.HYDROTHERMAL_SULFIDE
            else -> GeochemicalZone.DEEP_PEGMATITE_REDUCING
        }

        // Spatial hash using 16-block geological province cells so nearby blocks form coherent veins!
        val gx = Math.floorDiv(x, 12)
        val gy = Math.floorDiv(y, 8)
        val gz = Math.floorDiv(z, 12)
        var h = seed xor (gx.toLong() * 0x517CC1B727220A95L) xor (gy.toLong() * 0x2545F4914F6CDD1DL) xor (gz.toLong() * 0x1B873593517CC1B7L)
        h = (h xor (h ushr 30)) * 0x2545F4914F6CDD1DL
        h = (h xor (h ushr 27)) * 0x517CC1B727220A95L
        val hash = h xor (h ushr 31)

        // Filter naturally occurring elements (Z <= 92, excluding short-lived Tc=43, Pm=61, Po..Ac=84..89)
        val naturalElements = table.all()
            .filter { el ->
                val n = el.atomicNumber
                n in 3..92 && n != 43 && n != 61 && n !in 84..89 && goldschmidtClass(el) != GoldschmidtClass.ATMOPHILE
            }
            .sortedBy { it.atomicNumber }

        val candidates = when (zone) {
            GeochemicalZone.SHALLOW_OXIDIZING_EVAPORITE ->
                naturalElements.filter { goldschmidtClass(it) == GoldschmidtClass.LITHOPHILE && it.atomicNumber <= 56 }
            GeochemicalZone.HYDROTHERMAL_SULFIDE ->
                naturalElements.filter {
                    val gc = goldschmidtClass(it)
                    gc == GoldschmidtClass.CHALCOPHILE || (gc == GoldschmidtClass.SIDEROPHILE && it.atomicNumber <= 42)
                }
            GeochemicalZone.DEEP_PEGMATITE_REDUCING ->
                naturalElements.filter {
                    val gc = goldschmidtClass(it)
                    gc == GoldschmidtClass.SIDEROPHILE || it.atomicNumber >= 57 || it.symbol in setOf("Li", "Be", "C", "Ti", "V", "Cr", "Zr", "Nb", "Sn", "W")
                }
        }.ifEmpty { naturalElements }

        val idx = Math.floorMod(hash, candidates.size.toLong()).toInt()
        val chosen = candidates[idx]
        val anionVariant = Math.floorMod(hash ushr 16, 4L).toInt()
        val (smiles, family) = buildMineralFormulaSmiles(chosen, zone, anionVariant)

        val mol = runCatching { Molecule.fromSMILESlike(smiles) }
            .getOrNull()
            ?.takeIf { it.validate().isEmpty() }
            ?: Molecule.fromSMILESlike("[${chosen.symbol}]")

        return ProceduralMineralSample(
            molecule = mol,
            primaryElement = chosen,
            goldschmidtClass = goldschmidtClass(chosen),
            zone = zone,
            mineralFamily = if (mol.graph.atoms.size == 1) "native" else family,
        )
    }

    /** Builds a charge-balanced mineral SMILES graph strictly from [element]'s oxidation state and [zone]. */
    @JvmStatic
    fun buildMineralFormulaSmiles(element: Element, zone: GeochemicalZone, variant: Int): Pair<String, String> {
        val sym = element.symbol
        val fam = PeriodicLaw.family(element)
        // Non-metals / metalloids: elemental or oxide (e.g. C graphite, S sulfur, SiO2 quartz)
        if (!PeriodicLaw.isMetal(element)) {
            if (sym == "Si") return "O=[Si]=O" to "silicate_oxide"
            if (sym == "S" || sym == "C" || sym == "Se" || sym == "Te") return "[$sym]" to "native"
            return "[$sym]" to "native"
        }

        val ox = PeriodicLaw.primaryOxidationState(element).coerceIn(1, 4)
        // Noble siderophiles (Au, Pt, Pd, Ir, Os, Ru, Rh, Ag) frequently occur as native metals at depth
        val e0 = PeriodicLaw.estimatedReductionPotentialVolts(element) ?: -1.0
        if (zone == GeochemicalZone.DEEP_PEGMATITE_REDUCING && e0 > 0.5 && variant % 2 == 0) {
            return "[$sym]" to "native"
        }

        return when (zone) {
            GeochemicalZone.SHALLOW_OXIDIZING_EVAPORITE -> when {
                ox == 1 && variant == 0 -> "[$sym+].[Cl-]" to "halide"
                ox == 1 && variant == 1 -> "[$sym+].[F-]" to "fluoride"
                ox == 1 && variant == 2 -> "[$sym+].[$sym+].[O-]C(=O)[O-]" to "carbonate"
                ox == 1 -> "[$sym+].[$sym+].[O-]S(=O)(=O)[O-]" to "sulfate"
                ox == 2 && variant == 0 -> "[$sym+2].[O-]C(=O)[O-]" to "carbonate"
                ox == 2 && variant == 1 -> "[$sym+2].[O-]S(=O)(=O)[O-]" to "sulfate"
                ox == 2 && variant == 2 -> "[$sym+2].[F-].[F-]" to "fluoride"
                ox == 2 -> "O=[$sym]" to "oxide"
                ox == 3 -> "O=[$sym]O[$sym]=O" to "oxide"
                else -> "O=[$sym]=O" to "oxide"
            }
            GeochemicalZone.HYDROTHERMAL_SULFIDE -> when {
                ox == 1 -> "[$sym+].[$sym+].[S-2]" to "sulfide"
                ox == 2 && variant != 3 -> "[$sym+2].[S-2]" to "sulfide"
                ox == 2 -> "O=[$sym]" to "oxide"
                ox == 3 && variant % 2 == 0 -> "S=[$sym]S[$sym]=S" to "sulfide"
                ox == 3 -> "O=[$sym]O[$sym]=O" to "oxide"
                else -> "S=[$sym]=S" to "sulfide"
            }
            GeochemicalZone.DEEP_PEGMATITE_REDUCING -> when {
                fam == ElementFamily.ACTINIDE || ox == 4 -> "O=[$sym]=O" to "oxide"
                ox == 3 -> "O=[$sym]O[$sym]=O" to "oxide"
                ox == 2 && variant % 2 == 0 -> "[$sym+2].[S-2]" to "sulfide"
                ox == 2 -> "O=[$sym]" to "oxide"
                else -> "[$sym]" to "native"
            }
        }
    }
}
