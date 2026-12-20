package io.github.antonovichkorp.chemmod.core.physiology

/**
 * Physical PPE properties carried strictly by worn armor/equipment items (plan 8.2).
 * Player skin textures are NEVER parsed; unprotected skin has zero resistance.
 */
data class PpeProtectionProfile @JvmOverloads constructor(
    /** Thermal resistance factor [0.0..1.0] against ambient heat/cold and contact burns. */
    val thermalInsulation: Double = 0.0,
    /** Maximum surface/ambient temperature (K) the PPE material resists before degrading. */
    val degradationTemperatureKelvin: Double = 333.15,
    /** Chemical splash resistance [0.0..1.0] against acids and alkalis. */
    val acidAlkaliResistance: Double = 0.0,
    /** Puncture/splinter resistance [0.0..1.0] (e.g., leather/kevlar work gloves). */
    val mechanicalPunctureResistance: Double = 0.0,
) {
    init {
        require(thermalInsulation in 0.0..1.0)
        require(degradationTemperatureKelvin.isFinite() && degradationTemperatureKelvin > 0.0)
        require(acidAlkaliResistance in 0.0..1.0)
        require(mechanicalPunctureResistance in 0.0..1.0)
    }

    companion object {
        @JvmField val NONE = PpeProtectionProfile()
        @JvmField val HEAT_SUIT = PpeProtectionProfile(
            thermalInsulation = 0.92,
            degradationTemperatureKelvin = 673.15,
            acidAlkaliResistance = 0.60,
            mechanicalPunctureResistance = 0.70,
        )
        @JvmField val CHEMICAL_SUIT = PpeProtectionProfile(
            thermalInsulation = 0.45,
            degradationTemperatureKelvin = 423.15,
            acidAlkaliResistance = 0.95,
            mechanicalPunctureResistance = 0.50,
        )
    }
}

enum class ChemicalBurnMechanism {
    /** Acid: coagulation necrosis (eschar limits depth). */
    COAGULATION_NECROSIS,
    /** Alkali: colliquative saponification (deep spreading tissue penetration). */
    COLLIQUATIVE_SAPONIFICATION,
}

enum class WoundInfectionState {
    CLEAN,
    LOCAL_INFLAMMATION,
    ANAEROBIC_TETANUS_RISK,
    TETANUS_ACTIVE,
}

/**
 * Climate thermoregulation, contact/chemical/cryogenic injuries, and wound microbiology (plan 8.2).
 */
object ClimateAndInjuryModel {
    const val NORMAL_BODY_TEMP_KELVIN: Double = 310.15 // 37.0 °C
    const val HYPERTHERMIA_THRESHOLD_KELVIN: Double = 311.65 // 38.5 °C
    const val HYPOTHERMIA_THRESHOLD_KELVIN: Double = 308.15 // 35.0 °C
    const val CONTACT_BURN_SURFACE_THRESHOLD_KELVIN: Double = 333.15 // 60.0 °C
    const val CRYOGENIC_THRESHOLD_KELVIN: Double = 150.0
    const val AUTOCLAVE_STERILIZATION_KELVIN: Double = 394.15 // 121.0 °C

    /**
     * Advances core body temperature (K) over [elapsedSeconds] in [ambientTempKelvin] with [ppe].
     * Without thermal PPE in extreme heat (e.g. 330 K / 57 °C), body temperature rises into
     * hyperthermia; with an adequate heat suit, thermal transfer is suppressed and homeostasis holds.
     */
    @JvmStatic
    fun stepBodyTemperatureKelvin(
        currentBodyTempKelvin: Double,
        ambientTempKelvin: Double,
        elapsedSeconds: Double,
        ppe: PpeProtectionProfile = PpeProtectionProfile.NONE,
    ): Double {
        require(currentBodyTempKelvin > 250.0 && currentBodyTempKelvin < 350.0)
        require(ambientTempKelvin > 0.0 && ambientTempKelvin.isFinite())
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())

        val effectiveInsulation = if (ambientTempKelvin <= ppe.degradationTemperatureKelvin) {
            ppe.thermalInsulation
        } else {
            ppe.thermalInsulation * 0.25 // PPE degraded above T_deg
        }
        val heatLoadDelta = ambientTempKelvin - NORMAL_BODY_TEMP_KELVIN
        val netThermalDrive = heatLoadDelta * (1.0 - effectiveInsulation)

        // Homeostasis pulls toward 310.15 K at 0.008 K/s; external drive overcomes it when uninsulated
        val externalRateKPerSec = when {
            netThermalDrive > 5.0 -> (netThermalDrive - 5.0) * 0.0025
            netThermalDrive < -15.0 -> (netThermalDrive + 15.0) * 0.0020
            else -> 0.0
        }
        val homeostasisPull = (NORMAL_BODY_TEMP_KELVIN - currentBodyTempKelvin) * 0.015
        val next = currentBodyTempKelvin + (externalRateKPerSec + homeostasisPull) * elapsedSeconds
        return next.coerceIn(298.0, 317.0)
    }

    /**
     * Computes contact burn damage (HP) when touching a pipe/apparatus at [surfaceTempKelvin].
     * Uninsulated surfaces > 60 °C (333.15 K) burn unprotected skin; mineral-wool lagging
     * (`isInsulatedPipe = true`) or thermal PPE below T_deg prevents the burn.
     */
    @JvmStatic
    fun contactBurnDamage(
        surfaceTempKelvin: Double,
        isInsulatedPipe: Boolean,
        ppe: PpeProtectionProfile = PpeProtectionProfile.NONE,
    ): Double {
        if (isInsulatedPipe) return 0.0
        if (surfaceTempKelvin <= CONTACT_BURN_SURFACE_THRESHOLD_KELVIN) return 0.0
        if (ppe.thermalInsulation >= 0.85 && surfaceTempKelvin <= ppe.degradationTemperatureKelvin) {
            return 0.0
        }
        val excessK = surfaceTempKelvin - CONTACT_BURN_SURFACE_THRESHOLD_KELVIN
        val mitigation = 1.0 - if (surfaceTempKelvin <= ppe.degradationTemperatureKelvin) ppe.thermalInsulation else 0.0
        return (excessK * 0.05 * mitigation).coerceAtLeast(0.5)
    }

    /**
     * Evaluates chemical burn damage (alkali colliquative saponification penetrates deeper than acid
     * coagulation necrosis). Using a Safety Shower (`rinsedWithSafetyShower = true`) cuts ongoing damage.
     */
    @JvmStatic
    fun chemicalBurnDamage(
        mechanism: ChemicalBurnMechanism,
        concentrationFactor: Double,
        ppe: PpeProtectionProfile = PpeProtectionProfile.NONE,
        rinsedWithSafetyShower: Boolean = false,
    ): Double {
        require(concentrationFactor >= 0.0 && concentrationFactor.isFinite())
        val base = when (mechanism) {
            ChemicalBurnMechanism.COAGULATION_NECROSIS -> 3.0
            ChemicalBurnMechanism.COLLIQUATIVE_SAPONIFICATION -> 4.5
        }
        val showerFactor = if (rinsedWithSafetyShower) 0.15 else 1.0
        return base * concentrationFactor * (1.0 - ppe.acidAlkaliResistance) * showerFactor
    }

    /**
     * Evaluates deep anaerobic puncture wound (e.g. rusty nail / construction debris) progression
     * toward *Clostridium tetani* (tetanus). Oxidizer irrigation (`irrigatedWithPeroxide = true`,
     * e.g. H2O2) aerates/sterilizes the anaerobic pocket and prevents tetanus!
     */
    @JvmStatic
    fun evaluatePunctureWound(
        isDeepAnaerobicPuncture: Boolean,
        contaminatedWithSoilOrRust: Boolean,
        elapsedHours: Double,
        irrigatedWithPeroxide: Boolean,
        ppe: PpeProtectionProfile = PpeProtectionProfile.NONE,
    ): WoundInfectionState {
        if (ppe.mechanicalPunctureResistance >= 0.9) return WoundInfectionState.CLEAN
        if (irrigatedWithPeroxide) return WoundInfectionState.CLEAN
        if (!isDeepAnaerobicPuncture) {
            return if (contaminatedWithSoilOrRust) WoundInfectionState.LOCAL_INFLAMMATION else WoundInfectionState.CLEAN
        }
        if (!contaminatedWithSoilOrRust) return WoundInfectionState.LOCAL_INFLAMMATION
        return if (elapsedHours >= 24.0) {
            WoundInfectionState.TETANUS_ACTIVE
        } else {
            WoundInfectionState.ANAEROBIC_TETANUS_RISK
        }
    }

    /** Steam autoclave sterilization check (>= 121 °C / 394.15 K for >= 15 minutes). */
    @JvmStatic
    fun isAutoclaveSterilized(temperatureKelvin: Double, durationMinutes: Double): Boolean =
        temperatureKelvin >= AUTOCLAVE_STERILIZATION_KELVIN && durationMinutes >= 15.0
}
