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
}

/**
 * First-principles Periodic Law derivations from [Element] atomic number Z and per-element
 * properties (`electronegativity`, `valences`, `commonIonCharges`) — zero per-substance tables.
 */
object PeriodicLaw {
    private val METALLOID_Z = setOf(5, 14, 32, 33, 51, 52)
    private val POST_TRANSITION_Z = setOf(13, 31, 49, 50, 81, 82, 83, 84, 113, 114, 115, 116)
    private val DIATOMIC_Z = setOf(1, 7, 8, 9, 17, 35, 53)

    /** Period 1..7 derived from noble-gas shell closures (2, 10, 18, 36, 54, 86, 118). */
    @JvmStatic
    fun period(element: Element): Int = periodOf(element.atomicNumber)

    @JvmStatic
    fun periodOf(z: Int): Int = when {
        z <= 2 -> 1
        z <= 10 -> 2
        z <= 18 -> 3
        z <= 36 -> 4
        z <= 54 -> 5
        z <= 86 -> 6
        else -> 7
    }

    /** IUPAC group 1..18 derived from Z; returns null for f-block lanthanides (57..71) and actinides (89..103). */
    @JvmStatic
    fun group(element: Element): Int? = groupOf(element.atomicNumber)

    @JvmStatic
    fun groupOf(z: Int): Int? = when {
        z == 1 -> 1
        z == 2 -> 18
        z in 3..4 -> z - 2
        z in 5..10 -> z + 8
        z in 11..12 -> z - 10
        z in 13..18 -> z
        z in 19..36 -> z - 18
        z in 37..54 -> z - 36
        z in 55..56 -> z - 54
        z in 57..71 -> null // Lanthanides
        z in 72..86 -> z - 68
        z in 87..88 -> z - 86
        z in 89..103 -> null // Actinides
        z in 104..118 -> z - 100
        else -> null
    }

    @JvmStatic
    fun family(element: Element): ElementFamily {
        val z = element.atomicNumber
        val g = groupOf(z)
        return when {
            z == 1 -> ElementFamily.HYDROGEN
            z in 57..71 -> ElementFamily.LANTHANIDE
            z in 89..103 -> ElementFamily.ACTINIDE
            g == 18 -> ElementFamily.NOBLE_GAS
            g == 17 -> ElementFamily.HALOGEN
            g == 1 -> ElementFamily.ALKALI_METAL
            g == 2 -> ElementFamily.ALKALINE_EARTH_METAL
            g in 3..12 -> ElementFamily.TRANSITION_METAL
            z in METALLOID_Z -> ElementFamily.METALLOID
            z in POST_TRANSITION_Z -> ElementFamily.POST_TRANSITION_METAL
            else -> ElementFamily.REACTIVE_NONMETAL
        }
    }

    @JvmStatic
    fun isMetal(element: Element): Boolean = when (family(element)) {
        ElementFamily.ALKALI_METAL,
        ElementFamily.ALKALINE_EARTH_METAL,
        ElementFamily.TRANSITION_METAL,
        ElementFamily.POST_TRANSITION_METAL,
        ElementFamily.LANTHANIDE,
        ElementFamily.ACTINIDE,
        -> true
        else -> false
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
     * Negative E° => metal displaces H2 from acids; E° < -2.0 V => reacts vigorously with cold water;
     * positive E° => noble metal (Cu, Ag, Hg, Pt, Au) does not displace H2 from non-oxidizing acids.
     */
    @JvmStatic
    fun estimatedReductionPotentialVolts(element: Element): Double? {
        if (!isMetal(element)) return null
        val fam = family(element)
        val p = period(element)
        val en = element.electronegativity ?: return null
        return when (fam) {
            // Group 1 alkali metals: very negative E° (-2.7 to -3.05 V), reactivity increases down the group
            ElementFamily.ALKALI_METAL -> -2.70 - 0.05 * (p - 2)
            // Group 2 alkaline-earth metals: E° becomes more negative down the group (Be -> Mg -> Ca -> Sr -> Ba)
            ElementFamily.ALKALINE_EARTH_METAL -> -1.85 - 0.25 * (p - 2)
            // Transition / post-transition / f-block metals: linear correlation with Pauling EN (H = 2.20 -> 0 V)
            else -> (en - 1.88) * 2.1
        }
    }

    /**
     * Canonical elemental form SMILES-like notation derived from Periodic Law:
     * homonuclear diatomics for H, N, O, F, Cl, Br, I; monatomic `[Symbol]` for metals & noble gases.
     */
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
            else -> "$sym-$sym" // F-F, Cl-Cl, Br-Br, I-I
        }
    }
}
