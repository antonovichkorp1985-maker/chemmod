package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw

/** Physical light-emission mechanism derived from molecular electronic structure & temperature. */
enum class LuminescenceMechanism {
    NONE,
    FLUORESCENCE_PI_CONJUGATED,
    PHOSPHORESCENCE_LANTHANIDE_OR_D10,
    CHEMILUMINESCENCE,
    RADIOLUMINESCENCE,
    THERMAL_INCANDESCENCE,
}

data class LuminescenceProfile(
    val mechanism: LuminescenceMechanism,
    /** Dominant emission wavelength λ (nm), or null if non-emissive. */
    val wavelengthNm: Double?,
    /** Visible emission RGB (0xRRGGBB), or null if non-emissive. */
    val emissionRgb: Int?,
    /** Relative visual brightness (0.0..1.0). */
    val intensity: Double,
)

data class FlameTestProfile(
    val emittingElementSymbol: String,
    val wavelengthNm: Double,
    val flameRgb: Int,
    val colorName: String,
    val photonEnergyEv: Double,
)

/**
 * First-principles Luminescence, Fluorescence, Radioluminescence & Incandescence engine
 * (ZERO substance tables).
 *
 * Derives optical emission strictly from:
 *  - Thermal incandescence (Planck/Wien blackbody glow at T >= 780 K)
 *  - Radioluminescence (heavy radioactive elements Z >= 84: Ra, Po, Ac, Th, U, Pu -> ionized air glow)
 *  - Lanthanide f-f transitions (Eu red, Tb green, Ce blue, Dy yellow) & d10 ZnS/CdS phosphors
 *  - Chemiluminescence (white phosphorus P4 air oxidation glow)
 *  - π-conjugated organic fluorescence (particle-in-a-box HOMO-LUMO gap shrinking with conjugation length)
 */
object LuminescenceEngine {

    @JvmStatic
    @JvmOverloads
    fun evaluate(molecule: Molecule, temperatureK: Double = 293.15): LuminescenceProfile {
        // 1. Thermal incandescence dominates whenever the substance is red-hot or hotter (T >= 780 K)
        val incandRgb = HeatTransferEngine.blackbodyGlowRgb(temperatureK)
        if (incandRgb != null) {
            return LuminescenceProfile(
                mechanism = LuminescenceMechanism.THERMAL_INCANDESCENCE,
                wavelengthNm = HeatTransferEngine.wienPeakWavelengthNm(temperatureK),
                emissionRgb = incandRgb,
                intensity = ((temperatureK - 780.0) / 1200.0).coerceIn(0.25, 1.0),
            )
        }

        val g = molecule.graph
        val atoms = g.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()

        // 2. Radioluminescence (Z >= 84: Po, Ra, Ac, Th, U, Pu, ... -> Cherenkov / N2-excitation blue-green glow)
        val maxZ = atoms.maxOfOrNull { it.element.atomicNumber } ?: 0
        if (maxZ >= 84) {
            val rgb = if (maxZ == 88) 0x4ADE80 else 0x38BDF8 // Ra green-cyan, actinides Cherenkov blue
            return LuminescenceProfile(
                mechanism = LuminescenceMechanism.RADIOLUMINESCENCE,
                wavelengthNm = if (maxZ == 88) 520.0 else 475.0,
                emissionRgb = rgb,
                intensity = 0.65,
            )
        }

        // 3. Lanthanide f-f luminescence (Eu3+, Tb3+, Ce3+, Dy3+, Sm3+) or d10 sulfide phosphors (ZnS, CdS)
        val lanthanide = atoms.firstOrNull { PeriodicLaw.family(it.element) == ElementFamily.LANTHANIDE }?.element
        if (lanthanide != null) {
            val (wl, rgb) = when (lanthanide.atomicNumber) {
                63 -> 615.0 to 0xEF4444 // Eu: vivid red
                65 -> 545.0 to 0x22C55E // Tb: vivid green
                58 -> 430.0 to 0x60A5FA // Ce: blue
                66 -> 575.0 to 0xFACC15 // Dy: yellow
                62 -> 600.0 to 0xFB923C // Sm: orange-red
                else -> 510.0 to 0x34D399
            }
            return LuminescenceProfile(
                mechanism = LuminescenceMechanism.PHOSPHORESCENCE_LANTHANIDE_OR_D10,
                wavelengthNm = wl,
                emissionRgb = rgb,
                intensity = 0.75,
            )
        }
        if (symbols.contains("S") && (symbols.contains("Zn") || symbols.contains("Cd"))) {
            val isZn = symbols.contains("Zn")
            return LuminescenceProfile(
                mechanism = LuminescenceMechanism.PHOSPHORESCENCE_LANTHANIDE_OR_D10,
                wavelengthNm = if (isZn) 520.0 else 585.0,
                emissionRgb = if (isZn) 0x4ADE80 else 0xFACC15,
                intensity = 0.70,
            )
        }

        // 4. Chemiluminescence: elemental phosphorus (P4 / P) glows pale green in air
        if (symbols == setOf("P")) {
            return LuminescenceProfile(
                mechanism = LuminescenceMechanism.CHEMILUMINESCENCE,
                wavelengthNm = 525.0,
                emissionRgb = 0x86EFAC,
                intensity = 0.60,
            )
        }

        // 5. Organic π-conjugated fluorescence: count sp2 atoms participating in double/aromatic bonds
        val sp2Atoms = atoms.count { a ->
            a.element.atomicNumber in setOf(6, 7, 8) &&
                g.neighbors(a.id).any { it.second == BondOrder.DOUBLE }
        }
        if (sp2Atoms >= 6) {
            // Particle-in-a-box shift: longer conjugation lowers HOMO-LUMO gap -> longer wavelength
            val wl = (380.0 + (sp2Atoms - 5) * 26.0).coerceIn(400.0, 660.0)
            val rgb = wavelengthToRgb(wl)
            return LuminescenceProfile(
                mechanism = LuminescenceMechanism.FLUORESCENCE_PI_CONJUGATED,
                wavelengthNm = wl,
                emissionRgb = rgb,
                intensity = 0.55,
            )
        }

        return LuminescenceProfile(LuminescenceMechanism.NONE, null, null, 0.0)
    }

    /**
     * Atomic Emission Flame Test (thermal excitation of valence electrons in a flame -> radiative relaxation
     * E = h*c / lambda). Derived strictly from the emitting element's atomic number in the molecular graph,
     * so ANY salt, oxide, hydroxide, or pure sample of that element (e.g. NaCl, Na2SO4, CuSO4, BaCl2, Li2CO3)
     * automatically produces its characteristic flame color without any per-substance table!
     */
    @JvmStatic
    fun evaluateFlameTest(molecule: Molecule): FlameTestProfile? {
        // Priority: strong visible atomic emitters (alkali, alkaline-earth, Cu, B, Tl, Pb, Zn, In)
        val atoms = molecule.graph.atoms
        val candidates = atoms.mapNotNull { atom ->
            val z = atom.element.atomicNumber
            val sym = atom.element.symbol
            when (z) {
                3 -> FlameTestProfile(sym, 670.8, 0xE11D48, "Crimson Red", 1239.84 / 670.8)        // Li+
                11 -> FlameTestProfile(sym, 589.3, 0xFACC15, "Golden Yellow", 1239.84 / 589.3)     // Na+ (D-doublet)
                19 -> FlameTestProfile(sym, 404.4, 0xC084FC, "Lilac Violet", 1239.84 / 404.4)      // K+
                37 -> FlameTestProfile(sym, 420.2, 0xA855F7, "Red-Violet", 1239.84 / 420.2)        // Rb+
                55 -> FlameTestProfile(sym, 455.5, 0x38BDF8, "Sky Blue", 1239.84 / 455.5)          // Cs+
                20 -> FlameTestProfile(sym, 622.0, 0xEA580C, "Brick Red", 1239.84 / 622.0)         // Ca2+
                38 -> FlameTestProfile(sym, 650.0, 0xDC2626, "Carmine Red", 1239.84 / 650.0)       // Sr2+
                56 -> FlameTestProfile(sym, 524.2, 0x84CC16, "Apple Green", 1239.84 / 524.2)       // Ba2+
                29 -> FlameTestProfile(sym, 510.6, 0x14B8A6, "Blue-Green", 1239.84 / 510.6)        // Cu2+
                5 -> FlameTestProfile(sym, 546.0, 0x22C55E, "Bright Green", 1239.84 / 546.0)       // B (borates)
                81 -> FlameTestProfile(sym, 535.0, 0x60A5FA, "Pale Blue-Green", 1239.84 / 535.0)   // Tl+
                82 -> FlameTestProfile(sym, 540.0, 0xA3E635, "Yellow-Green", 1239.84 / 540.0)      // Pb2+
                30 -> FlameTestProfile(sym, 481.0, 0xE0F2FE, "Bluish White", 1239.84 / 481.0)      // Zn2+
                49 -> FlameTestProfile(sym, 451.1, 0x4F46E5, "Indigo Blue", 1239.84 / 451.1)       // In3+
                else -> null
            }
        }
        if (candidates.isEmpty()) return null
        // Na+ D-line dominates mixtures visually (classic analytical chemistry interference!), otherwise first emitter
        return candidates.firstOrNull { it.emittingElementSymbol == "Na" } ?: candidates.first()
    }

    private fun wavelengthToRgb(wlNm: Double): Int = when {
        wlNm < 450.0 -> 0x6366F1 // Violet-blue
        wlNm < 495.0 -> 0x38BDF8 // Cyan-blue
        wlNm < 550.0 -> 0x4ADE80 // Fluorescent green
        wlNm < 590.0 -> 0xFACC15 // Yellow
        wlNm < 625.0 -> 0xFB923C // Orange
        else -> 0xEF4444         // Red
    }
}
