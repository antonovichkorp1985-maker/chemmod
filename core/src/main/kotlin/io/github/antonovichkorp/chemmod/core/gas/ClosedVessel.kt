package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.FormulaCalculator
import kotlin.math.roundToInt

/**
 * A rigid, sealed gas volume — a tank, a vial headspace, a closed room. The state is the mole
 * count of each species plus a single uniform temperature; everything else is thermodynamics.
 *
 * Species identity is the molecular graph (canonicalKey), not a formula string. Isomers are
 * distinct: ethanol (CCO) ≠ dimethyl ether (COC) even though both have formula C2H6O.
 *
 * Pressure is the ideal-gas law over the total mole count (Dalton: partial pressures add), so
 * filling the volume, heating it, or running a reaction that changes the mole count all move the
 * pressure, and a vessel whose pressure exceeds its wall strength bursts. Combustion is the
 * Hindenburg case: a flammable species with oxygen inside its limits, given an ignition source,
 * converts stoichiometrically to products, releases its heat of combustion into the gas, and the
 * resulting temperature and mole-count change produce the pressure spike that ruptures weak tanks.
 */
class ClosedVessel(val volumeCubicMeters: Double, val wallStrengthPascals: Double) {
    private val moles = linkedMapOf<String, Double>() // key = canonicalKey ("mol:...")
    private val witnesses = linkedMapOf<String, Molecule>() // key = canonicalKey -> molecule witness
    var temperatureKelvin: Double = 293.15
        private set

    init {
        require(volumeCubicMeters > 0.0) { "A vessel must have positive volume" }
        require(wallStrengthPascals > 0.0) { "Wall strength must be positive" }
        // Pre-populate witnesses for known gases
        SPECIES_BY_KEY.forEach { (key, data) -> witnesses[key] = data.molecule }
    }

    /** Add moles of a species identified by its molecular graph. */
    fun addMoles(molecule: Molecule, amount: Double) {
        require(amount >= 0.0) { "Cannot add a negative amount" }
        require(molecule.validate().isEmpty()) { "Gas species must be a valid molecular graph" }
        val key = GasField.identityKey(molecule)
        // Store/update witness for this molecular identity
        witnesses[key] = molecule
        moles[key] = (moles[key] ?: 0.0) + amount
    }

    /** Remove moles of a specific molecular species (e.g. consumed by in-vessel polymerization). */
    fun removeMoles(molecule: Molecule, amount: Double): Double {
        if (amount <= 0.0) return 0.0
        val key = GasField.identityKey(molecule)
        val cur = moles[key] ?: 0.0
        val removed = minOf(cur, amount)
        val left = cur - removed
        if (left < 1e-12) moles.remove(key) else moles[key] = left
        return removed
    }

    /** Legacy formula-based add (for backwards compatibility with old saves). */
    @Deprecated("Use addMoles(Molecule, Double); formula cannot distinguish isomers", replaceWith = ReplaceWith("addMoles(Molecule.fromSMILESlike(species), amount)"))
    fun addMoles(species: String, amount: Double) {
        addMoles(Molecule.fromSMILESlike(species), amount)
    }

    fun molesOf(molecule: Molecule): Double = moles[GasField.identityKey(molecule)] ?: 0.0

    /** Legacy formula-based query. */
    @Deprecated("Use molesOf(Molecule); formula cannot distinguish isomers")
    fun molesOf(species: String): Double = molesOf(Molecule.fromSMILESlike(species))

    fun totalMoles(): Double = moles.values.sum()

    fun species(): Set<String> = moles.filterValues { it > 1e-12 }.keys

    /** Total pressure in pascals, P = (Σn)·R·T / V. */
    fun pressurePascals(): Double =
        totalMoles() * GasPhase.UNIVERSAL_GAS_CONSTANT * temperatureKelvin / volumeCubicMeters

    /** Dalton partial pressure of one species. */
    fun partialPressurePascals(molecule: Molecule): Double =
        molesOf(molecule) * GasPhase.UNIVERSAL_GAS_CONSTANT * temperatureKelvin / volumeCubicMeters

    /** A wall fails when the internal pressure exceeds what its material and shape carry. */
    fun bursts(wallStrengthPascals: Double): Boolean = pressurePascals() > wallStrengthPascals

    /** Release gas when pressure exceeds a threshold in pascals; returns moles released or 0. */
    fun releaseAtPressure(maxPressurePascals: Double): Double {
        val current = pressurePascals()
        if (current <= maxPressurePascals) return 0.0
        // Ideal gas: P * V = n * R * T, so n at max pressure = P_max * V / (R * T)
        val targetMoles = maxPressurePascals * volumeCubicMeters / (GasPhase.UNIVERSAL_GAS_CONSTANT * temperatureKelvin)
        val releaseAmount = totalMoles() - targetMoles
        if (releaseAmount <= 0.0) return 0.0
        // Proportional release from all species
        val factor = releaseAmount / totalMoles()
        moles.keys.toList().forEach { key ->
            val currentAmount = moles[key] ?: 0.0
            val newAmount = currentAmount * (1.0 - factor)
            moles[key] = if (newAmount < 1e-12) { moles.remove(key); 0.0 } else newAmount
        }
        return releaseAmount
    }

    /** Manual vent: remove the given moles proportionally from all species; returns moles actually removed. */
    fun ventMoles(requestedMoles: Double): Double {
        require(requestedMoles >= 0.0) { "Cannot vent negative moles" }
        val available = totalMoles()
        if (available <= 0.0) return 0.0
        val actual = if (requestedMoles < available) requestedMoles else available
        val factor = actual / available
        moles.keys.toList().forEach { key ->
            val currentAmount = moles[key] ?: 0.0
            val newAmount = currentAmount * (1.0 - factor)
            moles[key] = if (newAmount < 1e-12) { moles.remove(key); 0.0 } else newAmount
        }
        return actual
    }

    /** Empty the vessel completely; returns the total moles removed. */
    fun empty(): Double = ventMoles(totalMoles())

    /**
     * Ignite every flammable species that has oxygen within its flammability envelope. Returns the
     * heat released in joules (0 if nothing burns). Combustion is limited by the scarcer of fuel
     * and stoichiometric oxygen, consumes both, adds products, and deposits the heat of combustion
     * into the gas, raising its temperature.
     */
    fun ignite(): Double {
        var released = 0.0
        for ((key, data) in SPECIES_BY_KEY) {
            val combustion = data.combustion ?: continue
            val fuelMoles = moles[key] ?: 0.0
            if (fuelMoles <= 0.0) continue

            val oxygenKey = GasField.identityKey(Molecule.fromSMILESlike("O=O"))
            val oxygen = moles[oxygenKey] ?: 0.0
            if (oxygen <= 0.0) continue
            if (!withinFlammabilityEnvelope(key)) continue

            val byOxygen = oxygen / combustion.oxygenDemand
            val burned = if (fuelMoles < byOxygen) fuelMoles else byOxygen
            if (burned <= 0.0) continue

            moles[key] = fuelMoles - burned
            moles[oxygenKey] = oxygen - burned * combustion.oxygenDemand
            for ((product, perFuel) in combustion.products) {
                val productMolecule = Molecule.fromSMILESlike(product)
                val productKey = GasField.identityKey(productMolecule)
                moles[productKey] = (moles[productKey] ?: 0.0) + burned * perFuel
            }
            released += burned * combustion.heatOfCombustionJoulesPerMole
        }
        if (released > 0.0) heat(released)
        return released
    }

    /** Volume-percent of a species in the gas, for the flammability envelope check. */
    private fun volumePercent(key: String): Double {
        val total = totalMoles()
        return if (total <= 0.0) 0.0 else 100.0 * (moles[key] ?: 0.0) / total
    }

    private fun withinFlammabilityEnvelope(key: String): Boolean {
        val data = SPECIES_BY_KEY[key] ?: return false
        val limits = GasPhase.flammabilityLimits(data.formula) ?: return false
        val fuelPct = volumePercent(key)
        return fuelPct >= limits.lowerVolumePercent && fuelPct <= limits.upperVolumePercent
    }

    /** Raise the gas temperature by deposited energy, using the mixture heat capacity. */
    fun heat(energyJoules: Double) {
        val heatCapacity = moles.entries.sumOf { (key, n) ->
            val cvOverR = SPECIES_BY_KEY[key]?.cvOverR ?: 2.5
            n * cvOverR
        } * GasPhase.UNIVERSAL_GAS_CONSTANT
        if (heatCapacity <= 0.0) return
        temperatureKelvin += energyJoules / heatCapacity
    }

    /** Tint for rendering, or null for a colourless gas. */
    fun tintArgb(): Int? = GasAppearance.tintArgb(molecularContents().associateWith { molesOf(it) })

    /** Graph-aware contents for rendering and inspection. */
    fun molecularContents(): List<Molecule> = moles.keys.mapNotNull { key ->
        witnesses[key]
    }.filter { moles[GasField.identityKey(it)]!! > 1e-12 }.distinct()

    companion object {
        /**
         * Migrate a legacy v1 formula label (such as "H2", "N2", "CO2", "Cl2") or SMILES-like
         * witness into a canonical molecular graph without guessing unknown formulas.
         */
        @JvmStatic
        fun resolveLegacySpecies(label: String): Molecule? {
            val byFormula = SPECIES_BY_KEY.values.firstOrNull { it.molecule.formula() == label }?.molecule
            if (byFormula != null) return byFormula
            return runCatching { Molecule.fromSMILESlike(label) }.getOrNull()
        }
    }
}

object GasAppearance {
    /** Tint of a single species, or null when that gas is colourless. */
    fun tintArgb(molecule: Molecule): Int? = SPECIES_BY_KEY[GasField.identityKey(molecule)]?.tintArgb

    /** Tint of a volume given its contents in moles, or null when nothing in it is coloured. */
    fun tintArgb(molesByMolecule: Map<Molecule, Double>): Int? {
        val total = molesByMolecule.values.sum()
        if (total <= 0.0) return null
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        var colouredFraction = 0.0
        for ((molecule, amount) in molesByMolecule) {
            val tint = SPECIES_BY_KEY[GasField.identityKey(molecule)]?.tintArgb ?: continue
            val weight = amount / total
            colouredFraction += weight
            red += ((tint shr 16) and 0xFF) * weight
            green += ((tint shr 8) and 0xFF) * weight
            blue += (tint and 0xFF) * weight
        }
        if (colouredFraction <= 0.0) return null
        val alpha = (255.0 * colouredFraction.coerceAtMost(1.0)).toInt().coerceIn(1, 255)
        return (alpha shl 24) or
            ((red / colouredFraction).roundToInt().coerceIn(0, 255) shl 16) or
            ((green / colouredFraction).roundToInt().coerceIn(0, 255) shl 8) or
            (blue / colouredFraction).roundToInt().coerceIn(0, 255)
    }
}

/** Fixed physical data per species: formula for the flammability rule, heat capacity, combustion. */
data class GasSpeciesData(
    val molecule: Molecule,
    val formula: Map<String, Int>,
    val cvOverR: Double,
    val tintArgb: Int? = null,
    val combustion: Combustion? = null,
)

data class Combustion(
    val oxygenDemand: Double,
    val heatOfCombustionJoulesPerMole: Double,
    val products: Map<String, Double>,
)

private val SPECIES_BY_KEY: Map<String, GasSpeciesData> = buildMap {
    // Pre-populate with known gases
    listOf(
        "H2" to GasSpeciesData(Molecule.fromSMILESlike("[H][H]"), mapOf("H" to 2), 2.5,
            combustion = Combustion(0.5, 241_800.0, mapOf("O" to 1.0))),
        "CH4" to GasSpeciesData(Molecule.fromSMILESlike("C"), mapOf("C" to 1, "H" to 4), 3.0,
            combustion = Combustion(2.0, 802_000.0, mapOf("O=C=O" to 1.0, "O" to 2.0))),
        "CO" to GasSpeciesData(Molecule.fromSMILESlike("C#O"), mapOf("C" to 1, "O" to 1), 2.5,
            combustion = Combustion(0.5, 283_000.0, mapOf("O=C=O" to 1.0))),
        "O2" to GasSpeciesData(Molecule.fromSMILESlike("O=O"), mapOf("O" to 2), 2.5),
        "N2" to GasSpeciesData(Molecule.fromSMILESlike("N#N"), mapOf("N" to 2), 2.5),
        "H2O" to GasSpeciesData(Molecule.fromSMILESlike("O"), mapOf("H" to 2, "O" to 1), 3.0),
        "CO2" to GasSpeciesData(Molecule.fromSMILESlike("O=C=O"), mapOf("C" to 1, "O" to 2), 3.5),
        "Cl2" to GasSpeciesData(Molecule.fromSMILESlike("ClCl"), mapOf("Cl" to 2), 2.5, tintArgb = 0xFF_5E_8C_2A.toInt()),
        "NO2" to GasSpeciesData(Molecule.fromSMILESlike("O=N=O"), mapOf("N" to 1, "O" to 2), 3.5, tintArgb = 0xFF_8C_4A_1E.toInt()),
    ).forEach { (_, data) ->
        put(GasField.identityKey(data.molecule), data)
    }
}

/** Lookup a species by its canonical formula (for backwards compatibility with flammability checks). */
fun formulaForSpecies(formula: Map<String, Int>): GasSpeciesData? {
    return SPECIES_BY_KEY.values.find { it.formula == formula }
}