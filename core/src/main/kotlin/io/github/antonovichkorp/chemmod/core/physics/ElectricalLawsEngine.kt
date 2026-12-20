package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule

data class ConductorAssessment(
    val resistanceOhms: Double,
    val currentAmps: Double,
    val powerWatts: Double,
    /** Joule-Lenz heat generated over dtSeconds (J). */
    val jouleHeatJoules: Double,
    /** True if Joule heating exceeds safe current density and melts/fuses the conductor. */
    val willFuse: Boolean,
)

/**
 * First-principles Electrical Laws engine (ZERO hardcoded machine tables — pure physical laws):
 *  - Ohm's Law: `I = U / R`, `R = L / (σ(T) * A)` using [ElectromagnetismMaterialEngine]
 *  - Joule–Lenz Heating: `P = I^2 * R = U * I`, `Q = P * t`
 *  - Kirchhoff's Circuit Laws (series & parallel equivalent resistance)
 *  - Faraday's Laws of Electrolysis: `m = (M * I * t) / (z * F)`
 *  - Faraday's Law of Electromagnetic Induction: `ε = -N * ΔΦ / Δt`
 */
object ElectricalLawsEngine {
    const val FARADAY_CONSTANT_C_PER_MOL: Double = 96_485.33212

    /** Evaluates resistance R = L / (σ(T) * A), Ohm's current I = U / R, and Joule–Lenz heating. */
    @JvmStatic
    @JvmOverloads
    fun evaluateConductor(
        material: Molecule,
        lengthMeters: Double,
        crossSectionAreaM2: Double,
        appliedVoltageVolts: Double,
        temperatureK: Double = 293.15,
        dtSeconds: Double = 1.0,
    ): ConductorAssessment {
        require(lengthMeters > 0.0 && crossSectionAreaM2 > 0.0 && dtSeconds >= 0.0)
        val em = ElectromagnetismMaterialEngine.evaluate(material, temperatureK, false)
        val sigma = em.conductivitySiemensPerMeter.coerceAtLeast(1.0e-15)
        val resistance = lengthMeters / (sigma * crossSectionAreaM2)
        val current = if (resistance.isFinite() && resistance > 1.0e-15) appliedVoltageVolts / resistance else 0.0
        val power = current * appliedVoltageVolts
        val heat = power * dtSeconds
        // Fusing check: current density > 1.5e8 A/m^2 or Joule heat melts wire rapidly
        val currentDensity = kotlin.math.abs(current) / crossSectionAreaM2
        val willFuse = currentDensity > 1.5e8
        return ConductorAssessment(
            resistanceOhms = resistance,
            currentAmps = current,
            powerWatts = power,
            jouleHeatJoules = heat,
            willFuse = willFuse,
        )
    }

    /** Kirchhoff series resistance: R_eq = Σ R_i. */
    @JvmStatic
    fun seriesResistanceOhms(resistances: List<Double>): Double {
        require(resistances.all { it >= 0.0 })
        return resistances.sum()
    }

    /** Kirchhoff parallel resistance: 1 / R_eq = Σ (1 / R_i). */
    @JvmStatic
    fun parallelResistanceOhms(resistances: List<Double>): Double {
        require(resistances.isNotEmpty() && resistances.all { it > 0.0 })
        val invSum = resistances.sumOf { 1.0 / it }
        return 1.0 / invSum
    }

    /** Faraday's law of electrolysis: mass deposited/evolved m = (M * I * t) / (z * F) in grams. */
    @JvmStatic
    fun faradayElectrolysisMassGrams(
        molarMassGramsPerMol: Double,
        currentAmps: Double,
        durationSeconds: Double,
        electronsPerFormulaUnitZ: Int,
    ): Double {
        require(molarMassGramsPerMol > 0.0 && currentAmps >= 0.0 && durationSeconds >= 0.0 && electronsPerFormulaUnitZ > 0)
        return (molarMassGramsPerMol * currentAmps * durationSeconds) / (electronsPerFormulaUnitZ * FARADAY_CONSTANT_C_PER_MOL)
    }

    /** Faraday's law of electromagnetic induction: ε = -N * (ΔΦ / Δt) in Volts. */
    @JvmStatic
    fun faradayInducedEmfVolts(turnsN: Int, deltaFluxWebers: Double, dtSeconds: Double): Double {
        require(turnsN > 0 && dtSeconds > 0.0)
        return -turnsN * (deltaFluxWebers / dtSeconds)
    }
}
