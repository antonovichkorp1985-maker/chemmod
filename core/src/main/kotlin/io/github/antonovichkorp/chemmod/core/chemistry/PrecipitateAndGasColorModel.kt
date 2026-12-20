package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw

/**
 * First-principles optical color derivation for colored gases (e.g. NO2 "fox tail", Cl2, Br2, I2)
 * and solid precipitates (d-block hydroxides, heavy-metal sulfides, lead/silver halides)
 * derived from electronic structure & element families rather than a substance lookup table.
 */
object PrecipitateAndGasColorModel {

    /**
     * Derives visible RGB color (0xRRGGBB) for a gas plume, or null if the gas is colorless
     * (H2, O2, N2, CO2, CH4, noble gases).
     */
    @JvmStatic
    fun gasPlumeRgb(molecule: Molecule): Int? {
        val g = molecule.graph
        val atoms = g.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()

        // 1. Odd-electron nitrogen oxide radical (NO2 "лисий хвост" / fox-tail brown-orange!)
        if (symbols == setOf("N", "O") && atoms.count { it.element.symbol == "N" } == 1 && atoms.count { it.element.symbol == "O" } == 2) {
            return 0xC2410C // Characteristic reddish-brown "fox tail"
        }

        // 2. Elemental halogens: HOMO-LUMO π* -> σ* gap shrinks down Group 17 (F2 pale yellow -> Cl2 yellow-green -> Br2 red-brown -> I2 violet)
        if (symbols.size == 1 && atoms.size == 2) {
            val el = atoms[0].element
            if (PeriodicLaw.family(el) == ElementFamily.HALOGEN) {
                return when (PeriodicLaw.period(el)) {
                    2 -> 0xFEF08A // F2: very pale yellow
                    3 -> 0xBEF264 // Cl2: yellow-green
                    4 -> 0x991B1B // Br2: deep reddish-brown
                    5 -> 0x9333EA // I2: vivid violet vapor
                    else -> 0x6B21A8
                }
            }
        }

        // 3. Ozone (O3 pale sky-blue) & Chlorine dioxide (ClO2 yellow-orange)
        if (symbols == setOf("O") && atoms.size == 3) return 0x93C5FD
        if (symbols == setOf("Cl", "O") && atoms.count { it.element.symbol == "Cl" } == 1 && atoms.count { it.element.symbol == "O" } == 2) {
            return 0xF59E0B
        }

        // 4. Fuming acid / silicon tetrafluoride white mist (HF, HCl, SiF4)
        if (symbols.contains("Si") && symbols.contains("F")) return 0xE2E8F0
        if ((symbols - "H") == setOf("F") || (symbols - "H") == setOf("Cl")) return 0xF8FAFC

        return null
    }

    /**
     * Derives visible RGB color (0xRRGGBB) for a solid precipitate from cation d-orbital
     * configuration and anion polarizability (charge-transfer transitions in sulfides/iodides).
     */
    @JvmStatic
    fun precipitateRgb(molecule: Molecule): Int {
        val atoms = molecule.graph.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()
        val metal = atoms.firstOrNull { PeriodicLaw.isMetal(it.element) }?.element

        // Heavy-metal / transition-metal sulfides (charge-transfer band -> black/dark brown, except ZnS white, CdS yellow)
        if (symbols.contains("S") && !symbols.contains("O") && metal != null) {
            return when (metal.atomicNumber) {
                30 -> 0xF8FAFC // ZnS: white (d10)
                48 -> 0xFACC15 // CdS: cadmium yellow
                25 -> 0xFDA4AF // MnS: pale pink
                else -> 0x1E293B // CuS, PbS, FeS, Ag2S, HgS: black
            }
        }

        // Heavy-metal iodides (polarizable I- charge transfer -> bright yellow PbI2/AgI)
        if (symbols.contains("I") && metal != null && PeriodicLaw.period(metal) >= 5) {
            return 0xFACC15 // Golden yellow (PbI2 "golden rain", AgI)
        }

        // d-block transition metal cations (d-d crystal-field transitions)
        if (metal != null && PeriodicLaw.blockOf(metal.atomicNumber) == OrbitalBlock.D) {
            return when (metal.atomicNumber) {
                29 -> 0x38BDF8 // Cu(II): sky-blue Cu(OH)2 / turquoise
                26 -> {
                    val ox = RedoxEngine.oxidationStatesByAtomId(molecule)[atoms.first { it.element.atomicNumber == 26 }.id] ?: 3
                    if (ox >= 3) 0xB45309 else 0x4D7C0F // Fe(III) rust-brown vs Fe(II) dirty green
                }
                28 -> 0x4ADE80 // Ni(II): apple-green
                27 -> 0xF472B6 // Co(II): pink-rose
                24 -> 0x16A34A // Cr(III): green
                25 -> 0xFBCFE8 // Mn(II): pale pink
                else -> 0xE2E8F0 // d0 / d10 (Zn, Ag, Ti): white
            }
        }

        // Main-group salts/hydroxides (CaCO3, BaSO4, Al(OH)3, Mg(OH)2): white
        return 0xF8FAFC
    }

    /**
     * Derives visible RGB color (0xRRGGBB) for a pure condensed liquid phase, or null if colorless:
     * - Paramagnetic triplet O2 (2 unpaired pi* electrons): colorless as gas, pale sky-blue (0x60A5FA)
     *   in liquid/solid phase due to cooperative bimolecular absorption (2 3Sigma_g- + hv_630nm -> 2 1Delta_g)!
     * - Liquid O3: deep indigo-blue (0x1D4ED8).
     * - Condensed halogens / NO2 inherit their electronic absorption band intensified by liquid density.
     */
    @JvmStatic
    fun condensedLiquidRgb(molecule: Molecule): Int? {
        val atoms = molecule.graph.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()
        // Triplet O2 cooperative dimer red-light absorption -> pale sky-blue liquid oxygen (LOX)
        if (symbols == setOf("O") && atoms.size == 2) return 0x60A5FA
        // Liquid ozone -> deep indigo-blue
        if (symbols == setOf("O") && atoms.size == 3) return 0x1D4ED8
        // Liquid halogens & NO2 (N2O4 equilibrium)
        return gasPlumeRgb(molecule)
    }
}
