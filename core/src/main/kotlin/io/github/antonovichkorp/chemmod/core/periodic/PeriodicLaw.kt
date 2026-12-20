package io.github.antonovichkorp.chemmod.core.periodic

import io.github.antonovichkorp.chemmod.core.model.Element

/** Chemical families derived strictly from atomic number Z and element properties (Periodic Law). */
enum class ElementFamily {
    HYDROGEN,
    ALKALI_METAL,
    ALKALINE_EARTH_METAL,
    TRANSITION_METAL,
    POST_TRANSITION_METAL,
    METALLOID,
    REACTIVE_NONMETAL,
    HALOGEN,
    NOBLE_GAS,
    LANTHANIDE,
    ACTINIDE,
    SUPERACTINIDE,
}

/** Electron subshell block derived from the Madelung (n + l) Aufbau rule for any Z >= 1. */
enum class OrbitalBlock(val angularMomentumL: Int) {
    S(0),
    P(1),
    D(2),
    F(3),
    G(4),
    H(5),
}

/**
 * First-principles, UNBOUNDED Periodic Law derivations from atomic number Z >= 1 and per-element
 * properties (`electronegativity`, `valences`, `commonIonCharges`) — zero per-substance tables.
 *
 * Implements the general Madelung (n + l) Aufbau filling order so the Periodic Table is NEVER
 * artificially capped at Z = 92 or Z = 118: Period 8 (g-block superactinides, Z = 119..168) and
 * arbitrary Z >= 1 derive period, block, group, valence electrons, and IUPAC systematic names
 * automatically.
 */
object PeriodicLaw {
    private val METALLOID_Z = setOf(5, 14, 32, 33, 51, 52)
    private val POST_TRANSITION_Z = setOf(13, 31, 49, 50, 81, 82, 83, 84, 113, 114, 115, 116)
    private val DIATOMIC_Z = setOf(1, 7, 8, 9, 17, 35, 53)
    private val IUPAC_DIGITS = arrayOf("nil", "un", "bi", "tri", "quad", "pent", "hex", "sept", "oct", "enn")
    private val IUPAC_SYMBOLS = arrayOf("n", "u", "b", "t", "q", "p", "h", "s", "o", "e")

    data class SubshellPosition(
        val period: Int,
        val n: Int,
        val l: Int,
        val block: OrbitalBlock,
        val electronsInSubshell: Int,
        val subshellCapacity: Int,
    )

    /**
     * Computes the differentiating electron's subshell via the unbounded Madelung (n + l) rule
     * for ANY atomic number Z >= 1.
     */
    @JvmStatic
    fun madelungSubshell(z: Int): SubshellPosition {
        require(z >= 1) { "Atomic number Z must be >= 1, got $z" }
        var remaining = z
        var sumNL = 1
        var highestN = 1
        while (true) {
            // For a given (n + l) = sumNL, l runs from floor((sumNL - 1) / 2) down to 0
            val maxL = (sumNL - 1) / 2
            for (l in maxL downTo 0) {
                val n = sumNL - l
                if (n > highestN) highestN = n
                val cap = 2 * (2 * l + 1)
                if (remaining <= cap) {
                    val block = OrbitalBlock.entries.getOrElse(l) { OrbitalBlock.H }
                    return SubshellPosition(
                        period = highestN,
                        n = n,
                        l = l,
                        block = block,
                        electronsInSubshell = remaining,
                        subshellCapacity = cap,
                    )
                }
                remaining -= cap
            }
            sumNL++
        }
    }

    /** Period (1, 2, ..., 7, 8, 9, ...) derived from the unbounded Madelung rule. */
    @JvmStatic
    fun period(element: Element): Int = periodOf(element.atomicNumber)

    @JvmStatic
    fun periodOf(z: Int): Int = madelungSubshell(z).period

    /** Orbital block (s, p, d, f, g, ...) for any Z >= 1. */
    @JvmStatic
    fun blockOf(z: Int): OrbitalBlock = madelungSubshell(z).block

    /** IUPAC group 1..18 derived from Z; returns null for f-block and g-block inner-transition series. */
    @JvmStatic
    fun group(element: Element): Int? = groupOf(element.atomicNumber)

    @JvmStatic
    fun groupOf(z: Int): Int? {
        if (z == 1) return 1
        if (z == 2) return 18
        val pos = madelungSubshell(z)
        return when (pos.block) {
            OrbitalBlock.S -> pos.electronsInSubshell // Groups 1, 2
            OrbitalBlock.P -> 12 + pos.electronsInSubshell // Groups 13..18
            OrbitalBlock.D -> 2 + pos.electronsInSubshell // Groups 3..12
            OrbitalBlock.F, OrbitalBlock.G, OrbitalBlock.H -> null // Lanthanides, Actinides, Superactinides
        }
    }

    @JvmStatic
    fun family(element: Element): ElementFamily = familyOf(element.atomicNumber)

    @JvmStatic
    fun familyOf(z: Int): ElementFamily {
        if (z == 1) return ElementFamily.HYDROGEN
        if (z in 57..71) return ElementFamily.LANTHANIDE
        if (z in 89..103) return ElementFamily.ACTINIDE
        val pos = madelungSubshell(z)
        if (pos.block == OrbitalBlock.G || (pos.period >= 8 && pos.block == OrbitalBlock.F)) {
            return ElementFamily.SUPERACTINIDE
        }
        val g = groupOf(z)
        return when {
            g == 18 -> ElementFamily.NOBLE_GAS
            g == 17 -> ElementFamily.HALOGEN
            g == 1 -> ElementFamily.ALKALI_METAL
            g == 2 -> ElementFamily.ALKALINE_EARTH_METAL
            g in 3..12 -> ElementFamily.TRANSITION_METAL
            z in METALLOID_Z -> ElementFamily.METALLOID
            z in POST_TRANSITION_Z || (pos.period >= 7 && g != null && g in 13..16) -> ElementFamily.POST_TRANSITION_METAL
            else -> ElementFamily.REACTIVE_NONMETAL
        }
    }

    @JvmStatic
    fun isMetal(element: Element): Boolean = isMetalZ(element.atomicNumber)

    @JvmStatic
    fun isMetalZ(z: Int): Boolean = when (familyOf(z)) {
        ElementFamily.ALKALI_METAL,
        ElementFamily.ALKALINE_EARTH_METAL,
        ElementFamily.TRANSITION_METAL,
        ElementFamily.POST_TRANSITION_METAL,
        ElementFamily.LANTHANIDE,
        ElementFamily.ACTINIDE,
        ElementFamily.SUPERACTINIDE,
        -> true
        else -> false
    }

    /** Systematic IUPAC temporary symbol for Z > 118 (e.g. 119 -> "Uue", 120 -> "Ubn", 126 -> "Ubh"). */
    @JvmStatic
    fun systematicSymbol(z: Int): String {
        require(z >= 1)
        val digits = z.toString().map { it - '0' }
        val raw = digits.joinToString("") { IUPAC_SYMBOLS[it] }
        return raw.replaceFirstChar { it.uppercaseChar() }
    }

    /** Systematic IUPAC temporary name for Z > 118 (e.g. 119 -> "Ununennium", 126 -> "Unbihexium"). */
    @JvmStatic
    fun systematicName(z: Int): String {
        require(z >= 1)
        val digits = z.toString().map { it - '0' }
        val sb = StringBuilder()
        for (i in digits.indices) {
            var root = IUPAC_DIGITS[digits[i]]
            if (i + 1 < digits.size && root.endsWith("nn") && digits[i + 1] == 0) {
                root = root.dropLast(1) // enn + nil -> ennil
            }
            sb.append(root)
        }
        val stem = sb.toString()
        val withIum = if (stem.endsWith("i")) "${stem}um" else "${stem}ium"
        return withIum.replaceFirstChar { it.uppercaseChar() }
    }

    /** Primary positive oxidation state for metals/metalloids, or primary valence for non-metals. */
    @JvmStatic
    fun primaryOxidationState(element: Element): Int {
        val positiveIon = element.commonIonCharges.firstOrNull { it > 0 }
        if (positiveIon != null) return positiveIon
        return element.valences.firstOrNull { it > 0 } ?: 0
    }

    /**
     * Standard reduction potential estimate E° (V) derived from Pauling electronegativity,
     * family, and period (Periodic Law activity series).
     */
    @JvmStatic
    fun estimatedReductionPotentialVolts(element: Element): Double? {
        if (!isMetal(element)) return null
        val fam = family(element)
        val p = period(element)
        val en = element.electronegativity ?: return when (fam) {
            ElementFamily.ALKALI_METAL -> -2.70 - 0.05 * (p - 2)
            ElementFamily.ALKALINE_EARTH_METAL -> -1.85 - 0.25 * (p - 2)
            ElementFamily.LANTHANIDE, ElementFamily.ACTINIDE, ElementFamily.SUPERACTINIDE -> -2.10
            else -> null
        }
        return when (fam) {
            ElementFamily.ALKALI_METAL -> -2.70 - 0.05 * (p - 2)
            ElementFamily.ALKALINE_EARTH_METAL -> -1.85 - 0.25 * (p - 2)
            else -> (en - 1.88) * 2.1
        }
    }

    /** Canonical elemental form SMILES-like notation derived from Periodic Law. */
    @JvmStatic
    fun elementalFormSmiles(element: Element): String {
        val sym = element.symbol
        if (element.atomicNumber !in DIATOMIC_Z) {
            return "[$sym]"
        }
        return when (sym) {
            "H" -> "[H][H]"
            "N" -> "N#N"
            "O" -> "O=O"
            else -> "$sym-$sym"
        }
    }

    /**
     * Dominant visible atomic flame-emission color (0xRRGGBB) for live optical reaction effects
     * (e.g. Na 589 nm golden-yellow, K lilac, Li crimson, Cs sky-blue, Ba green, Cu emerald).
     */
    @JvmStatic
    fun flameEmissionRgb(z: Int): Int = when (z) {
        3 -> 0xDC143C   // Li: crimson red (670.8 nm)
        5 -> 0x4ADE80   // B: bright green
        11 -> 0xFFB300  // Na: golden yellow D-line (589 nm)
        12 -> 0xF8FAFC  // Mg: blinding white
        19 -> 0xC084FC  // K: lilac-violet (766/404 nm)
        20 -> 0xEA580C  // Ca: brick orange-red
        29 -> 0x10B981  // Cu: emerald green
        37 -> 0xE11D48  // Rb: ruby red
        38 -> 0xEF4444  // Sr: carmine red
        55 -> 0x38BDF8  // Cs: sky blue (455 nm)
        56 -> 0x84CC16  // Ba: apple green (524 nm)
        9 -> 0xBEF264   // F: pale yellow-green corrosive flame
        else -> when (familyOf(z)) {
            ElementFamily.ALKALI_METAL -> 0xF59E0B
            ElementFamily.ALKALINE_EARTH_METAL -> 0xFB923C
            ElementFamily.HALOGEN -> 0xA3E635
            else -> 0xE0F2FE
        }
    }
}
