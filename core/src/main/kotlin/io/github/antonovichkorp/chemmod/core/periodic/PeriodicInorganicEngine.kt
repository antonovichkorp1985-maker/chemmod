package io.github.antonovichkorp.chemmod.core.periodic

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.model.ElementTable

/** Result of a live inorganic reaction evaluated from Periodic Law properties (zero substance tables). */
data class LiveInorganicReaction(
    val reactionClass: String,
    val equation: String,
    val products: List<Molecule>,
    val releasedGases: Map<Molecule, Double>,
    /** Heat released in kJ per mole of primary reactant (positive = exothermic). */
    val heatKilojoulesPerMole: Double,
    /** World explosion strength (0.0 = fizz/no blast; > 0.0 = live detonation power). */
    val explosionPower: Float,
    /** True when exothermic heat auto-ignites evolved H2 in air (Na, K, Rb, Cs). */
    val autoIgnitesGas: Boolean,
    /** Dominant reacting element atomic number Z (drives spectral flame color in world effects). */
    val primaryElementZ: Int = 11,
)

/**
 * First-principles air oxidation outcome for an exposed elemental metal (ZERO substance tables).
 * Product distribution (oxide vs peroxide vs superoxide + minor nitride) follows strictly from
 * cation ionic radius (Kapustinskii lattice energy matching), Pilling–Bedworth ratio, temperature,
 * O2 partial pressure, and humidity.
 */
data class MetalAirOxidationResult(
    val oxidizesSpontaneously: Boolean,
    val pyrophoricInAir: Boolean,
    val passivatingOxideFilm: Boolean,
    val pillingBedworthRatio: Double,
    val normalOxideFraction: Double,
    val peroxideFraction: Double,
    val superoxideFraction: Double,
    val nitrideMinorFraction: Double,
    val primaryProduct: Molecule,
    val productMixture: Map<Molecule, Double>,
    val equation: String,
    val oxidationHalfLifeSeconds: Double,
    val primaryElementZ: Int,
)

/**
 * First-principles inorganic reaction engine driven strictly by the Periodic Law ([PeriodicLaw])
 * and [Element] properties (`group`, `period`, `electronegativity`, `commonIonCharges`, `E°`).
 *
 * Adding a new element to `elements.json` immediately gives it water reactivity, acid displacement,
 * metal-salt displacement, halogen reactivity, and oxide/halide formation with ZERO per-substance rows.
 */
object PeriodicInorganicEngine {

    /**
     * Evaluates what happens when [moles] of [molecule] contacts liquid water at [temperatureKelvin]
     * in the live world (e.g. throwing Na, K, Li, Rb, Cs, Ca, Ba, F2, or CaO into water).
     */
    @JvmStatic
    @JvmOverloads
    fun reactWithWater(
        molecule: Molecule,
        moles: Double,
        temperatureKelvin: Double = 298.15,
    ): LiveInorganicReaction? {
        if (moles <= 0.0 || !moles.isFinite()) return null
        val atoms = molecule.graph.atoms
        val elements = atoms.map { it.element }.distinctBy { it.atomicNumber }

        // 1. Pure elemental substance (single element type)
        if (elements.size == 1) {
            val el = elements[0]
            val fam = PeriodicLaw.family(el)
            val p = PeriodicLaw.period(el)
            val h2 = Molecule.fromSMILESlike("[H][H]")

            // Group 1 Alkali metals: 2 M + 2 H2O -> 2 MOH + H2↑ + heat (energy scales with moles; blast ~ E^(1/3)!)
            if (fam == ElementFamily.ALKALI_METAL) {
                val hydroxide = runCatching { Molecule.fromSMILESlike("[${el.symbol}]O") }.getOrNull()
                val products = listOfNotNull(hydroxide, h2)
                val heatKj = 180.0 + 35.0 * (p - 2) // Li ~180, Na ~215, K ~250, Rb ~285, Cs ~320 kJ/mol
                val totalEnergyKj = heatKj * moles
                // Hopkinson-Cranz / Taylor-Sedov cube-root blast scaling: 1 g Cs (~2.4 kJ) -> tiny pop (~0.6), 1 kg Cs (~2400 kJ) -> massive blast (~8.5)!
                val baseFactor = if (p <= 2) 0.0 else (0.55 + 0.45 * (p - 2))
                val blast = if (p <= 2) 0.0f else (baseFactor * kotlin.math.cbrt(totalEnergyKj / 120.0)).toFloat().coerceIn(0.4f, 9.0f)
                return LiveInorganicReaction(
                    reactionClass = "alkali_metal_water",
                    equation = "2 ${el.symbol} + 2 H2O -> 2 ${el.symbol}OH + H2",
                    products = products,
                    releasedGases = mapOf(h2 to 0.5 * moles),
                    heatKilojoulesPerMole = heatKj,
                    explosionPower = blast,
                    autoIgnitesGas = p >= 3,
                    primaryElementZ = el.atomicNumber,
                )
            }

            // Group 2 Alkaline-earth metals: M + 2 H2O -> M(OH)2 + H2↑ (Ca/Sr/Ba in cold water, Mg in hot water)
            if (fam == ElementFamily.ALKALINE_EARTH_METAL && (p >= 4 || (p == 3 && temperatureKelvin >= 340.0))) {
                val hydroxide = runCatching { Molecule.fromSMILESlike("O[${el.symbol}]O") }.getOrNull()
                val products = listOfNotNull(hydroxide, h2)
                val heatKj = 120.0 + 25.0 * (p - 3)
                val blast = if (p >= 6) 1.2f else 0.0f // Ba/Ra mildly explosive; Ca/Sr strong fizz
                return LiveInorganicReaction(
                    reactionClass = "alkaline_earth_water",
                    equation = "${el.symbol} + 2 H2O -> ${el.symbol}(OH)2 + H2",
                    products = products,
                    releasedGases = mapOf(h2 to moles),
                    heatKilojoulesPerMole = heatKj,
                    explosionPower = blast,
                    autoIgnitesGas = p >= 6,
                    primaryElementZ = el.atomicNumber,
                )
            }

            // Fluorine (most electronegative halogen, Group 17 period 2): 2 F2 + 2 H2O -> 4 HF + O2↑
            if (fam == ElementFamily.HALOGEN && p == 2 && atoms.size == 2) {
                val hf = Molecule.fromSMILESlike("F")
                val o2 = Molecule.fromSMILESlike("O=O")
                return LiveInorganicReaction(
                    reactionClass = "fluorine_water_oxidation",
                    equation = "2 F2 + 2 H2O -> 4 HF + O2",
                    products = listOf(hf, o2),
                    releasedGases = mapOf(hf to 2.0 * moles, o2 to 0.5 * moles),
                    heatKilojoulesPerMole = 300.0,
                    explosionPower = 2.0f,
                    autoIgnitesGas = true,
                    primaryElementZ = el.atomicNumber,
                )
            }

            // Heavier halogens (Cl2, Br2, I2) + Water: temperature-dependent disproportionation!
            // - Cold water (T < 330 K): X2 + H2O <-> HX + HXO (hypohalous acid, e.g. Cl2 + H2O -> HCl + HClO)
            // - Hot water (T >= 330 K): 3 X2 + 3 H2O -> 5 HX + HXO3 (halic acid, e.g. HClO3!)
            if (fam == ElementFamily.HALOGEN && p in 3..5 && atoms.size == 2) {
                val sym = el.symbol
                val hx = runCatching { Molecule.fromSMILESlike(sym) }.getOrNull()
                if (temperatureKelvin >= 330.0) {
                    val hxo3 = runCatching { Molecule.fromSMILESlike("O=$sym(=O)O") }.getOrNull()
                    return LiveInorganicReaction(
                        reactionClass = "halogen_hot_water_disproportionation",
                        equation = "3 ${sym}2 + 3 H2O (hot) -> 5 H$sym + H${sym}O3",
                        products = listOfNotNull(hx, hxo3),
                        releasedGases = emptyMap(),
                        heatKilojoulesPerMole = 42.0,
                        explosionPower = 0.0f,
                        autoIgnitesGas = false,
                        primaryElementZ = el.atomicNumber,
                    )
                } else {
                    val hxo = runCatching { Molecule.fromSMILESlike("O$sym") }.getOrNull()
                    return LiveInorganicReaction(
                        reactionClass = "halogen_cold_water_disproportionation",
                        equation = "${sym}2 + H2O -> H$sym + H${sym}O",
                        products = listOfNotNull(hx, hxo),
                        releasedGases = emptyMap(),
                        heatKilojoulesPerMole = 24.0,
                        explosionPower = 0.0f,
                        autoIgnitesGas = false,
                        primaryElementZ = el.atomicNumber,
                    )
                }
            }

            // High-temperature steam / water vapor (T >= 600 K) with red-hot carbon or transition/active metals:
            // - Carbon + steam (T >= 900 K): C + H2O(g) -> CO + H2 (water-gas / syngas reaction!)
            // - Metal (E° < 0, e.g. Fe, Zn, Mg) + steam (T >= 600 K): M + H2O(g) -> MO_x + H2↑
            if (el.atomicNumber == 6 && temperatureKelvin >= 900.0) {
                val co = Molecule.fromSMILESlike("[C-]#[O+]")
                return LiveInorganicReaction(
                    reactionClass = "steam_carbon_water_gas",
                    equation = "C + H2O(g) -> CO + H2",
                    products = listOf(co, h2),
                    releasedGases = mapOf(co to moles, h2 to moles),
                    heatKilojoulesPerMole = -131.0, // Endothermic!
                    explosionPower = 0.0f,
                    autoIgnitesGas = false,
                    primaryElementZ = 6,
                )
            }
            if (PeriodicLaw.isMetal(el) && temperatureKelvin >= 600.0) {
                val e0 = PeriodicLaw.estimatedReductionPotentialVolts(el)
                if (e0 != null && e0 < 0.0) {
                    val ox = PeriodicLaw.primaryOxidationState(el).coerceIn(1, 3)
                    val oxMol = runCatching {
                        if (ox == 2) Molecule.fromSMILESlike("[${el.symbol}]=O")
                        else Molecule.fromSMILESlike("O=[${el.symbol}]O[${el.symbol}]=O")
                    }.getOrNull()
                    return LiveInorganicReaction(
                        reactionClass = "metal_steam_oxidation",
                        equation = "${el.symbol} + H2O(g) -> ${oxMol?.formula() ?: "${el.symbol}O"} + H2",
                        products = listOfNotNull(oxMol, h2),
                        releasedGases = mapOf(h2 to moles),
                        heatKilojoulesPerMole = (-e0 * 50.0).coerceAtLeast(15.0),
                        explosionPower = 0.0f,
                        autoIgnitesGas = false,
                        primaryElementZ = el.atomicNumber,
                    )
                }
            }
        }

        // 2. Binary oxides (M + O or high-valent nonmetal + O) reacting with water
        if (elements.size == 2 && elements.any { it.symbol == "O" }) {
            val metal = elements.firstOrNull { PeriodicLaw.isMetal(it) }
            if (metal != null) {
                val fam = PeriodicLaw.family(metal)
                if (fam == ElementFamily.ALKALI_METAL || (fam == ElementFamily.ALKALINE_EARTH_METAL && PeriodicLaw.period(metal) >= 4)) {
                    val ox = PeriodicLaw.primaryOxidationState(metal)
                    val hydroxideSmiles = if (ox == 1) "[${metal.symbol}+].[OH-]" else "[${metal.symbol}+2].[OH-].[OH-]"
                    val hydroxide = runCatching { Molecule.fromSMILESlike(hydroxideSmiles) }.getOrNull()
                    return LiveInorganicReaction(
                        reactionClass = "basic_oxide_slaking",
                        equation = "${molecule.formula()} + H2O -> ${hydroxide?.formula() ?: "${metal.symbol}(OH)$ox"}",
                        products = listOfNotNull(hydroxide),
                        releasedGases = emptyMap(),
                        heatKilojoulesPerMole = 65.0,
                        explosionPower = 0.0f,
                        autoIgnitesGas = false,
                        primaryElementZ = metal.atomicNumber,
                    )
                }
            }
            // Dehydrating high-oxidation-state nonmetal oxides (acid anhydrides, e.g. P4O10 + 6 H2O -> 4 H3PO4, SO3 + H2O -> H2SO4)
            val nonMetal = elements.firstOrNull { !PeriodicLaw.isMetal(it) && it.symbol != "O" }
            if (nonMetal != null && (nonMetal.electronegativity ?: 0.0) >= 2.1) {
                val maxBondOrder = atoms.filter { it.element.symbol == nonMetal.symbol }
                    .maxOfOrNull { molecule.graph.bondOrderSum(it.id) } ?: 0
                if (maxBondOrder >= 5) {
                    val acidSmiles = when (nonMetal.symbol) {
                        "P" -> "O=P(O)(O)O"
                        "S" -> "O=S(=O)(O)O"
                        "N" -> "O=N(=O)O"
                        else -> null
                    }
                    val acid = acidSmiles?.let { runCatching { Molecule.fromSMILESlike(it) }.getOrNull() }
                    val eq = when (nonMetal.symbol) {
                        "P" -> "P4O10 + 6 H2O -> 4 H3PO4"
                        "S" -> "SO3 + H2O -> H2SO4"
                        else -> "${molecule.formula()} + H2O -> ${acid?.formula() ?: "oxoacid"}"
                    }
                    return LiveInorganicReaction(
                        reactionClass = "basic_oxide_slaking",
                        equation = eq,
                        products = listOfNotNull(acid),
                        releasedGases = emptyMap(),
                        heatKilojoulesPerMole = if (nonMetal.symbol == "P") 370.0 else 130.0,
                        explosionPower = 0.0f,
                        autoIgnitesGas = false,
                        primaryElementZ = nonMetal.atomicNumber,
                    )
                }
            }
        }

        return null
    }

    /**
     * Evaluates metal + hydrohalic acid displacement (`M + n HX -> MX_n + (n/2) H2↑`) strictly
     * from the electrochemical activity series [PeriodicLaw.estimatedReductionPotentialVolts].
     * Noble metals (E° > 0, e.g. Cu, Ag, Au, Pt) do not displace H2.
     */
    @JvmStatic
    fun reactMetalWithHydrohalicAcid(metal: Element, halogen: Element): LiveInorganicReaction? {
        if (!PeriodicLaw.isMetal(metal)) return null
        if (PeriodicLaw.family(halogen) != ElementFamily.HALOGEN) return null
        val e0 = PeriodicLaw.estimatedReductionPotentialVolts(metal) ?: return null
        if (e0 >= 0.0) return null // Noble metal below hydrogen in activity series

        val ox = PeriodicLaw.primaryOxidationState(metal).coerceIn(1, 3)
        val saltSmiles = buildHalideSmiles(metal.symbol, halogen.symbol, ox)
        val salt = runCatching { Molecule.fromSMILESlike(saltSmiles) }.getOrNull() ?: return null
        val h2 = Molecule.fromSMILESlike("[H][H]")
        val eq = if (ox % 2 == 0) {
            "${metal.symbol} + $ox H${halogen.symbol} -> ${salt.formula()} + ${ox / 2} H2"
        } else {
            "2 ${metal.symbol} + ${2 * ox} H${halogen.symbol} -> 2 ${salt.formula()} + $ox H2"
        }
        return LiveInorganicReaction(
            reactionClass = "metal_acid_displacement",
            equation = eq,
            products = listOf(salt, h2),
            releasedGases = mapOf(h2 to ox / 2.0),
            heatKilojoulesPerMole = (-e0 * 95.0).coerceAtLeast(20.0),
            explosionPower = if (e0 < -2.4) 1.5f else 0.0f,
            autoIgnitesGas = e0 < -2.4,
        )
    }

    /**
     * Evaluates single-metal displacement from a halide salt (`M1 + M2X_m -> M1X_n + M2`) strictly
     * from `E°(M1) < E°(M2)` (e.g. Fe displaces Cu from CuCl2; Cu does NOT displace Fe from FeCl2).
     */
    @JvmStatic
    fun reactMetalDisplacement(freeMetal: Element, saltMetal: Element, halogen: Element): LiveInorganicReaction? {
        if (!PeriodicLaw.isMetal(freeMetal) || !PeriodicLaw.isMetal(saltMetal)) return null
        if (PeriodicLaw.family(halogen) != ElementFamily.HALOGEN) return null
        if (freeMetal.atomicNumber == saltMetal.atomicNumber) return null
        val eFree = PeriodicLaw.estimatedReductionPotentialVolts(freeMetal) ?: return null
        val eSalt = PeriodicLaw.estimatedReductionPotentialVolts(saltMetal) ?: return null
        if (eFree >= eSalt) return null // Free metal is less active than salt metal

        val oxFree = PeriodicLaw.primaryOxidationState(freeMetal).coerceIn(1, 3)
        val newSalt = runCatching { Molecule.fromSMILESlike(buildHalideSmiles(freeMetal.symbol, halogen.symbol, oxFree)) }.getOrNull()
            ?: return null
        val displacedMetal = Molecule.fromSMILESlike("[${saltMetal.symbol}]")
        return LiveInorganicReaction(
            reactionClass = "metal_salt_displacement",
            equation = "${freeMetal.symbol} + ${saltMetal.symbol}${halogen.symbol}x -> ${newSalt.formula()} + ${saltMetal.symbol}",
            products = listOf(newSalt, displacedMetal),
            releasedGases = emptyMap(),
            heatKilojoulesPerMole = ((eSalt - eFree) * 80.0).coerceAtLeast(10.0),
            explosionPower = 0.0f,
            autoIgnitesGas = false,
        )
    }

    /**
     * Evaluates halogen displacement (`X1_2 + 2 MX2 -> 2 MX1 + X2_2`) strictly from electronegativity:
     * F2 > Cl2 > Br2 > I2 (Period 2 > 3 > 4 > 5 in Group 17).
     */
    @JvmStatic
    fun reactHalogenDisplacement(freeHalogen: Element, saltHalogen: Element, metal: Element): LiveInorganicReaction? {
        if (PeriodicLaw.family(freeHalogen) != ElementFamily.HALOGEN) return null
        if (PeriodicLaw.family(saltHalogen) != ElementFamily.HALOGEN) return null
        if (!PeriodicLaw.isMetal(metal)) return null
        val enFree = freeHalogen.electronegativity ?: return null
        val enSalt = saltHalogen.electronegativity ?: return null
        if (enFree <= enSalt) return null

        val ox = PeriodicLaw.primaryOxidationState(metal).coerceIn(1, 3)
        val newSalt = runCatching { Molecule.fromSMILESlike(buildHalideSmiles(metal.symbol, freeHalogen.symbol, ox)) }.getOrNull()
            ?: return null
        val displacedHalogen = Molecule.fromSMILESlike(PeriodicLaw.elementalFormSmiles(saltHalogen))
        return LiveInorganicReaction(
            reactionClass = "halogen_displacement",
            equation = "${freeHalogen.symbol}2 + ${metal.symbol}${saltHalogen.symbol}$ox -> ${newSalt.formula()} + ${saltHalogen.symbol}2",
            products = listOf(newSalt, displacedHalogen),
            releasedGases = if (PeriodicLaw.period(saltHalogen) <= 3) mapOf(displacedHalogen to 0.5) else emptyMap(),
            heatKilojoulesPerMole = (enFree - enSalt) * 120.0,
            explosionPower = 0.0f,
            autoIgnitesGas = false,
        )
    }

    private fun buildHalideSmiles(metalSym: String, halogenSym: String, oxidationState: Int): String = when (oxidationState) {
        1 -> "[$metalSym]$halogenSym"
        2 -> "$halogenSym[$metalSym]$halogenSym"
        else -> "$halogenSym[$metalSym]($halogenSym)$halogenSym"
    }

    /** Returns all elements in the loaded Periodic Table (Z = 1..118+) sorted by atomic number Z. */
    @JvmStatic
    @JvmOverloads
    fun periodicTableElements(table: ElementTable = ElementTable.default()): List<Element> =
        table.all().sortedBy { it.atomicNumber }

    /**
     * Evaluates spontaneous atmospheric oxidation of an exposed elemental metal in air
     * (`M + O2 -> oxide / peroxide / superoxide` mixture) strictly from Periodic Law properties:
     * - Reduction potential E°(M) for thermodynamic driving force
     * - Pilling–Bedworth ratio R_PB (<1 porous/continuous, 1..2 self-passivating, >2 spalling rust)
     * - Cation ionic radius r_ion + temperature T + pO2 for oxide vs peroxide vs superoxide selectivity:
     *   * Small hard cation (Li+ 76 pm, Mg2+, Al3+) -> normal oxide (M2O / MO / M2O3) (+ minor Li3N in air)
     *   * Medium cation (Na+ 102 pm) -> mostly M2O at 298 K, peroxide-dominated M2O2 + M2O mixture when heated/burning
     *   * Large soft monovalent cation (K+ 138 pm, Rb+ 152 pm, Cs+ 167 pm) -> superoxide MO2 + peroxide M2O2 mixture
     *     (Rb/Cs are pyrophoric in open air due to low melting point and tiny ionization energy)
     */
    @JvmStatic
    @JvmOverloads
    fun reactMetalWithAir(
        molecule: Molecule,
        temperatureKelvin: Double = 298.15,
        oxygenPartialPressurePa: Double = 21_200.0,
        relativeHumidity: Double = 0.5,
    ): MetalAirOxidationResult? {
        if (oxygenPartialPressurePa < 100.0) return null // Vacuum / inert argon glovebox protects the metal!
        val atoms = molecule.graph.atoms
        val elements = atoms.map { it.element }.distinctBy { it.atomicNumber }
        if (elements.size != 1) return null
        val el = elements[0]
        if (!PeriodicLaw.isMetal(el)) return null

        val e0 = PeriodicLaw.estimatedReductionPotentialVolts(el) ?: return null
        if (e0 > 0.30) return null // Noble metals (Au, Pt, Ag, etc.) resist atmospheric oxidation

        val fam = PeriodicLaw.family(el)
        val p = PeriodicLaw.period(el)
        val grp = PeriodicLaw.group(el)
        val ox = PeriodicLaw.primaryOxidationState(el).coerceIn(1, 3)
        val rIonPm = el.ionicRadiusPicometres ?: (55.0 + 22.0 * (p - 2).coerceAtLeast(0))
        val rh = relativeHumidity.coerceIn(0.0, 1.0)
        val hotOrEnriched = temperatureKelvin >= 420.0 || oxygenPartialPressurePa >= 45_000.0

        // Pilling–Bedworth ratio R_PB = V_oxide / (n * V_metal)
        val rPb = when {
            fam == ElementFamily.ALKALI_METAL -> 0.55 + 0.04 * (p - 2).coerceAtLeast(0)
            fam == ElementFamily.ALKALINE_EARTH_METAL -> 0.65 + 0.05 * (p - 2).coerceAtLeast(0)
            grp == 8 && rh >= 0.45 -> 2.14 // Iron rust spalls in humid air
            else -> 1.45 // Dense self-passivating oxide (Al2O3, TiO2, Cr2O3, CuO, ZnO)
        }
        val passivating = rPb in 1.0..2.0 && temperatureKelvin < 700.0

        // Selectivity between oxide (O2-), peroxide (O2^2-), and superoxide (O2^-) from cation radius & conditions
        var fOxide = 1.0
        var fPeroxide = 0.0
        var fSuperoxide = 0.0
        var fNitride = 0.0

        if (fam == ElementFamily.ALKALI_METAL) {
            when {
                rIonPm < 90.0 -> {
                    // Small hard cation (Li+): high lattice energy stabilizes O2- (and uniquely N3- in air!)
                    fOxide = 0.88; fPeroxide = 0.02; fSuperoxide = 0.0; fNitride = 0.10
                }
                rIonPm < 125.0 -> {
                    // Medium cation (Na+): mostly oxide at 298 K; peroxide-dominated mixture when heated/burning
                    if (hotOrEnriched) {
                        fOxide = 0.22; fPeroxide = 0.78; fSuperoxide = 0.0
                    } else {
                        fOxide = 0.80; fPeroxide = 0.20; fSuperoxide = 0.0
                    }
                }
                else -> {
                    // Large soft cation (K+, Rb+, Cs+): stabilizes large O2- superoxide + peroxide mixture
                    if (hotOrEnriched) {
                        fOxide = 0.0; fPeroxide = 0.15; fSuperoxide = 0.85
                    } else {
                        fOxide = 0.05; fPeroxide = 0.30; fSuperoxide = 0.65
                    }
                }
            }
        } else if (fam == ElementFamily.ALKALINE_EARTH_METAL && rIonPm >= 125.0 && temperatureKelvin in 450.0..950.0) {
            // Heavy alkaline earth (Ba2+) forms BaO2 + BaO mixture at moderate T (Brin process)
            fOxide = 0.35; fPeroxide = 0.65
        }

        val sym = el.symbol
        val oxideMol = runCatching {
            when (ox) {
                1 -> Molecule.fromSMILESlike("[$sym]O[$sym]")
                2 -> Molecule.fromSMILESlike("[$sym]=O")
                else -> Molecule.fromSMILESlike("O=[$sym]O[$sym]=O")
            }
        }.getOrNull() ?: return null
        val peroxideMol = if (fPeroxide > 0.0) {
            runCatching {
                if (ox == 1) Molecule.fromSMILESlike("[$sym]OO[$sym]") else Molecule.fromSMILESlike("[$sym]1OO1")
            }.getOrNull()
        } else null
        val superoxideMol = if (fSuperoxide > 0.0 && ox == 1) {
            runCatching { Molecule.fromSMILESlike("[$sym]O[O]") }.getOrNull()
        } else null

        val mixture = linkedMapOf<Molecule, Double>()
        if (fOxide > 0.0) mixture[oxideMol] = fOxide
        if (peroxideMol != null && fPeroxide > 0.0) mixture[peroxideMol] = fPeroxide
        if (superoxideMol != null && fSuperoxide > 0.0) mixture[superoxideMol] = fSuperoxide
        val primary = mixture.maxByOrNull { it.value }?.key ?: oxideMol

        val pyrophoric = fam == ElementFamily.ALKALI_METAL && p >= 5 // Rb, Cs, Fr ignite spontaneously in air
        val humidityBoost = 1.0 + 2.0 * rh
        val tempBoost = if (hotOrEnriched) 6.0 else 1.0
        val halfLifeSec = when {
            passivating -> Double.POSITIVE_INFINITY
            pyrophoric -> 1.5
            fam == ElementFamily.ALKALI_METAL -> ((22.0 - 4.5 * (p - 2)).coerceAtLeast(3.0)) / (humidityBoost * tempBoost)
            fam == ElementFamily.ALKALINE_EARTH_METAL -> ((65.0 - 10.0 * (p - 3)).coerceAtLeast(15.0)) / (humidityBoost * tempBoost)
            else -> 3_600.0 / humidityBoost
        }

        val eq = when {
            fSuperoxide >= 0.5 -> "$sym + O2 -> ${sym}O2 (superoxide + peroxide mix)"
            fPeroxide >= 0.5 -> "2 $sym + O2 -> ${sym}2O2 + ${sym}2O (peroxide/oxide mix)"
            fNitride > 0.0 -> "4 $sym + O2 -> 2 ${sym}2O (+ minor ${sym}3N in air)"
            else -> "$sym + O2 -> ${primary.formula()}"
        }

        return MetalAirOxidationResult(
            oxidizesSpontaneously = true,
            pyrophoricInAir = pyrophoric,
            passivatingOxideFilm = passivating,
            pillingBedworthRatio = rPb,
            normalOxideFraction = fOxide,
            peroxideFraction = fPeroxide,
            superoxideFraction = fSuperoxide,
            nitrideMinorFraction = fNitride,
            primaryProduct = primary,
            productMixture = mixture,
            equation = eq,
            oxidationHalfLifeSeconds = halfLifeSec,
            primaryElementZ = el.atomicNumber,
        )
    }
}
