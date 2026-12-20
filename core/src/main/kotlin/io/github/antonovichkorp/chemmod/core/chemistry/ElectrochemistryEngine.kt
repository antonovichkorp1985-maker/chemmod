package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

data class ElectrolysisResult(
    val depositedElement: String,
    val electronsTransferredZ: Int,
    val molesDeposited: Double,
    val massGramsDeposited: Double,
    val minimumDecompositionVoltageV: Double,
    val electricalEnergyKilojoules: Double,
    val proceeds: Boolean,
)

data class GalvanicCellResult(
    val anodeSymbol: String,
    val cathodeSymbol: String,
    val standardEmfVolts: Double,
    val nernstEmfVolts: Double,
)

/**
 * First-principles Electrochemistry & Electrolysis engine (ZERO substance tables).
 *
 * Implements:
 *  - Faraday's 1st & 2nd laws of electrolysis: n = (I * t) / (z * F), m = n * M;
 *  - Nernst equation: E = E° - (R * T) / (z * F) * ln(Q);
 *  - Galvanic cell EMF & bimetallic corrosion polarity derived from [PeriodicLaw.estimatedReductionPotentialVolts];
 *  - Molten-salt & aqueous electrolysis (e.g. NaCl -> Na + Cl2, Hall-Héroult Al2O3 -> Al, H2O -> H2 + O2).
 */
object ElectrochemistryEngine {
    const val FARADAY_C_PER_MOL = 96_485.33212
    private const val R_GAS = 8.314462618

    /** Evaluates Faraday electrolysis of [cationElement] at current [currentAmps] for [durationSeconds]. */
    @JvmStatic
    @JvmOverloads
    fun evaluateElectrolysis(
        cationElement: Element,
        appliedVoltageVolts: Double,
        currentAmps: Double,
        durationSeconds: Double,
        anodePotentialVolts: Double = 1.23, // O2 evolution default (1.36 V for Cl2)
        overpotentialVolts: Double = 0.35,
    ): ElectrolysisResult {
        val z = PeriodicLaw.primaryOxidationState(cationElement).coerceIn(1, 4)
        val eCathode = PeriodicLaw.estimatedReductionPotentialVolts(cationElement) ?: 0.0
        val minVoltage = max(0.0, anodePotentialVolts - eCathode) + overpotentialVolts
        val proceeds = appliedVoltageVolts >= minVoltage && currentAmps > 0.0 && durationSeconds > 0.0

        val chargeCoulombs = if (proceeds) currentAmps * durationSeconds else 0.0
        val moles = chargeCoulombs / (z * FARADAY_C_PER_MOL)
        val massGrams = moles * cationElement.atomicMass
        val energyKj = (appliedVoltageVolts * chargeCoulombs) / 1000.0

        return ElectrolysisResult(
            depositedElement = cationElement.symbol,
            electronsTransferredZ = z,
            molesDeposited = moles,
            massGramsDeposited = massGrams,
            minimumDecompositionVoltageV = minVoltage,
            electricalEnergyKilojoules = energyKj,
            proceeds = proceeds,
        )
    }

    /** Evaluates a galvanic cell / bimetallic corrosion pair between any two metals via the Nernst equation. */
    @JvmStatic
    @JvmOverloads
    fun evaluateGalvanicCell(
        metalA: Element,
        metalB: Element,
        reactionQuotientQ: Double = 1.0,
        temperatureKelvin: Double = 298.15,
    ): GalvanicCellResult? {
        val eA = PeriodicLaw.estimatedReductionPotentialVolts(metalA) ?: return null
        val eB = PeriodicLaw.estimatedReductionPotentialVolts(metalB) ?: return null
        val (anode, eAnode, cathode, eCathode) = if (eA <= eB) {
            listOf(metalA, eA, metalB, eB)
        } else {
            listOf(metalB, eB, metalA, eA)
        }
        val aEl = anode as Element
        val cEl = cathode as Element
        val e0 = (eCathode as Double) - (eAnode as Double)
        val z = max(PeriodicLaw.primaryOxidationState(aEl), PeriodicLaw.primaryOxidationState(cEl)).coerceIn(1, 4)
        val eNernst = e0 - ((R_GAS * temperatureKelvin) / (z * FARADAY_C_PER_MOL)) * ln(reactionQuotientQ.coerceAtLeast(1.0e-12))
        return GalvanicCellResult(aEl.symbol, cEl.symbol, e0, eNernst)
    }
}
