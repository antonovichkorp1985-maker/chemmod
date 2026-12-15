package io.github.antonovichkorp.chemmod.core.radiation

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.gas.GasCell
import io.github.antonovichkorp.chemmod.core.gas.GasField
import kotlin.math.exp

/**
 * Radon-220 (thoron) emanation, decay, and ventilation model in [GasField] (plan 6.5).
 *
 * Rn-220 is a heavy monatomic noble gas (~220 g/mol, ~7.6x denser than air) that emanates from
 * thorium/uranium-bearing rock veins, accumulates in unventilated mine shafts, decays with its
 * data-defined half-life from [IsotopeData] (55.6 s), and is cleared by active exhaust/ventilation.
 */
object RadonEmanationModel {
    /** Canonical monatomic radon molecule in the graph-based gas field. */
    @JvmStatic
    fun radonMolecule(): Molecule = Molecule.fromSMILESlike("[Rn]")

    /** Decay constant λ (s^-1) read strictly from [IsotopeData] (never hardcoded). */
    @JvmStatic
    fun radon220DecayConstantPerSecond(isotopeData: IsotopeData = IsotopeData.default()): Double {
        val rn220 = requireNotNull(isotopeData.find("Rn", 220)) { "Rn-220 missing from IsotopeData" }
        return isotopeData.network().decayConstantPerSecond(rn220.nuclide)
    }

    /**
     * Advances a radon emanation source in [gasField] at [cell] for [elapsedSeconds]:
     * 1) Injects freshly emanated Rn-220 (`emanationRateMolesPerSecond * elapsedSeconds`),
     * 2) Applies analytical radioactive decay over [elapsedSeconds] (`exp(-λ·dt)`),
     * 3) Applies optional ventilation extraction (`ventilationExtractionMolesPerSecond * elapsedSeconds`).
     *
     * Returns the resulting Rn-220 molar concentration in [cell] (mol / m^3).
     */
    @JvmStatic
    @JvmOverloads
    fun stepRadonCell(
        gasField: GasField,
        cell: GasCell,
        emanationRateMolesPerSecond: Double,
        elapsedSeconds: Double,
        ventilationExtractionMolesPerSecond: Double = 0.0,
        isotopeData: IsotopeData = IsotopeData.default(),
    ): Double {
        require(emanationRateMolesPerSecond >= 0.0 && emanationRateMolesPerSecond.isFinite())
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())
        require(ventilationExtractionMolesPerSecond >= 0.0 && ventilationExtractionMolesPerSecond.isFinite())

        val radon = radonMolecule()
        val lambda = radon220DecayConstantPerSecond(isotopeData)

        // 1. Decay existing radon in the cell
        val existing = gasField.molesOf(cell, radon)
        if (existing > 0.0 && elapsedSeconds > 0.0) {
            val decayed = existing * (1.0 - exp(-lambda * elapsedSeconds))
            if (decayed > 0.0) {
                gasField.removeMoles(cell, radon, decayed)
            }
        }

        // 2. Emanate fresh radon from ore vein
        if (emanationRateMolesPerSecond > 0.0 && elapsedSeconds > 0.0) {
            gasField.addMoles(cell, radon, emanationRateMolesPerSecond * elapsedSeconds)
        }

        // 3. Extract via ventilation / kinetic gas exhaust
        if (ventilationExtractionMolesPerSecond > 0.0 && elapsedSeconds > 0.0) {
            val current = gasField.molesOf(cell, radon)
            val toRemove = (ventilationExtractionMolesPerSecond * elapsedSeconds).coerceAtMost(current)
            if (toRemove > 0.0) {
                gasField.removeMoles(cell, radon, toRemove)
            }
        }

        val cellVolumeCubicMetres = gasField.cellSizeMetres * gasField.cellSizeMetres * gasField.cellSizeMetres
        return gasField.molesOf(cell, radon) / cellVolumeCubicMetres
    }

    /** Inhalation dose rate (µSv/h) for a given airborne Rn-220 concentration (mol/m^3). */
    @JvmStatic
    @JvmOverloads
    fun inhalationDoseRateMicrosievertPerHour(
        radonMolesPerCubicMetre: Double,
        doseModel: RadiationDoseModel = RadiationDoseModel.bundled(),
    ): Double {
        require(radonMolesPerCubicMetre >= 0.0 && radonMolesPerCubicMetre.isFinite())
        return radonMolesPerCubicMetre * doseModel.radonDoseFactorMicrosievertPerHourPerMolePerCubicMetre
    }
}
