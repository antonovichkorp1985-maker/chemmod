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

    /**
     * Result of Chua's 4th fundamental passive circuit element — the Memristor (dΦ = M(q) dq),
     * physically realized via ionic-vacancy drift in a thin semiconductor/oxide film (Strukov model).
     */
    data class MemristorStateResult(
        val updatedDopedFractionWOverD: Double,
        val memristanceOhms: Double,
        val voltageVolts: Double,
        val deltaFluxWebers: Double,
        val nonVolatileStateRetained: Boolean,
    )

    /**
     * Evaluates one charge/current step on a physical ionic-drift memristor (dΦ = M(q) dq):
     * - M(w) = R_ON * (w / D) + R_OFF * (1 - w / D)
     * - dw/dt = mu_v * (R_ON / D) * i(t) -> doped region drifts with passed charge dq = i * dt
     * - When i = 0, w/D stays frozen (non-volatile analog resistance memory / pinched I-V hysteresis).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateMemristorStep(
        initialDopedFraction: Double,
        currentAmps: Double,
        dtSeconds: Double,
        rOnOhms: Double = 100.0,
        rOffOhms: Double = 16_000.0,
        filmThicknessMeters: Double = 10.0e-9,
        vacancyMobilityM2PerVs: Double = 1.0e-14,
    ): MemristorStateResult {
        val d = filmThicknessMeters.coerceAtLeast(1.0e-9)
        val rOn = rOnOhms.coerceAtLeast(1.0e-3)
        val rOff = rOffOhms.coerceAtLeast(rOn)
        val dq = currentAmps * dtSeconds.coerceAtLeast(0.0)
        val deltaWOverD = (vacancyMobilityM2PerVs * rOn / (d * d)) * dq
        val newFrac = (initialDopedFraction.coerceIn(0.0, 1.0) + deltaWOverD).coerceIn(0.0, 1.0)
        val memristance = rOn * newFrac + rOff * (1.0 - newFrac)
        val voltage = memristance * currentAmps
        val dPhi = voltage * dtSeconds.coerceAtLeast(0.0)
        return MemristorStateResult(
            updatedDopedFractionWOverD = newFrac,
            memristanceOhms = memristance,
            voltageVolts = voltage,
            deltaFluxWebers = dPhi,
            nonVolatileStateRetained = true,
        )
    }

    /** Complex AC RLC circuit impedance Z = R + j(wL - 1/(wC)), phase angle, resonance, and power factor. */
    data class AcRlcImpedanceResult(
        val resistanceOhms: Double,
        val reactanceOhms: Double,
        val impedanceMagnitudeOhms: Double,
        val phaseAngleRad: Double,
        val resonantFrequencyHz: Double,
        val qualityFactorQ: Double,
        val powerFactorCosPhi: Double,
        val rmsCurrentAmps: Double,
        val activePowerWatts: Double,
        val reactivePowerVar: Double,
    )

    @JvmStatic
    fun evaluateAcRlcImpedance(
        rmsVoltageVolts: Double,
        frequencyHz: Double,
        resistanceOhms: Double,
        inductanceHenries: Double,
        capacitanceFarads: Double,
    ): AcRlcImpedanceResult {
        val f = frequencyHz.coerceAtLeast(1.0e-6)
        val omega = 2.0 * kotlin.math.PI * f
        val r = resistanceOhms.coerceAtLeast(1.0e-9)
        val l = inductanceHenries.coerceAtLeast(0.0)
        val c = capacitanceFarads.coerceAtLeast(1.0e-18)

        val xl = omega * l
        val xc = 1.0 / (omega * c)
        val x = xl - xc
        val zMag = kotlin.math.sqrt(r * r + x * x)
        val phi = kotlin.math.atan2(x, r)
        val f0 = if (l > 0.0) 1.0 / (2.0 * kotlin.math.PI * kotlin.math.sqrt(l * c)) else 0.0
        val q = if (l > 0.0) (1.0 / r) * kotlin.math.sqrt(l / c) else 0.0
        val cosPhi = r / zMag
        val iRms = rmsVoltageVolts.coerceAtLeast(0.0) / zMag
        val pActive = rmsVoltageVolts * iRms * cosPhi
        val qReactive = rmsVoltageVolts * iRms * kotlin.math.sin(phi)

        return AcRlcImpedanceResult(
            resistanceOhms = r,
            reactanceOhms = x,
            impedanceMagnitudeOhms = zMag,
            phaseAngleRad = phi,
            resonantFrequencyHz = f0,
            qualityFactorQ = q,
            powerFactorCosPhi = cosPhi,
            rmsCurrentAmps = iRms,
            activePowerWatts = pActive,
            reactivePowerVar = qReactive,
        )
    }
}
