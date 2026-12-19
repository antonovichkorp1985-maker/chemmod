package io.github.antonovichkorp.chemmod.core.chemistry

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.sqrt

data class SolidStateBatteryResult(
    val ionicConductivitySPerCm: Double,
    val sandsTimeSeconds: Double,
    val criticalCurrentDensityMaPerCm2: Double,
    val dendritesNucleate: Boolean,
    val dendritePenetrationTimeSeconds: Double?,
    val interfacialResistanceOhmCm2: Double,
    val contactLossDueToBreathing: Boolean,
    val seiThicknessNm: Double,
    val butlerVolmerOverpotentialVolts: Double,
    val thermalRunawayRisk: Boolean,
)

/**
 * First-principles Solid-State & Metal-Anode Battery Electrochemistry engine (ZERO substance tables).
 *
 * Models why solid-state batteries are fundamentally hard to commercialize:
 * - Arrhenius ionic conductivity in solid electrolytes: sigma_i * T = sigma_0 * exp(-E_a / (k_B * T))
 * - Butler–Volmer charge-transfer overpotential
 * - Sand's time tau_Sand ~ (C_0 / J)^2 for ion depletion at the plating interface
 * - Critical current density J_crit & Monroe–Newman shear-modulus dendrite suppression vs grain-boundary penetration
 * - Electrode volume breathing (delta_V / V), void formation, and external mechanical stack pressure P_stack
 * - Diffusion-limited parabolic SEI film growth (delta_SEI ~ sqrt(t)) & short-circuit thermal runaway
 */
object SolidStateBatteryAndElectroplatingEngine {

    const val BOLTZMANN_EV_K = 8.617333262e-5
    const val R_GAS = 8.314462618
    const val FARADAY_C_MOL = 96_485.33212

    @JvmStatic
    fun evaluateSolidStateCell(
        temperatureKelvin: Double,
        activationEnergyEv: Double,
        preExponentialConductivitySKPerCm: Double,
        chargingCurrentDensityMaPerCm2: Double,
        electrolyteThicknessMicrons: Double,
        electrolyteShearModulusGPa: Double,
        anodeShearModulusGPa: Double,
        stackPressureMPa: Double,
        electrodeVolumeBreathingFraction: Double,
        cycleCount: Int,
        ionDiffusivityCm2PerSec: Double = 1.0e-7,
        bulkIonConcentrationMolPerCm3: Double = 0.001,
        exchangeCurrentDensityMaPerCm2: Double = 2.0,
        flammableLiquidElectrolyte: Boolean = false,
    ): SolidStateBatteryResult {
        val t = temperatureKelvin.coerceAtLeast(150.0)
        val jMa = chargingCurrentDensityMaPerCm2.coerceAtLeast(0.001)
        val jAmpsPerCm2 = jMa * 1.0e-3

        // Arrhenius solid-state ionic conductivity: sigma * T = sigma_0 * exp(-Ea / kT)
        val sigma = (preExponentialConductivitySKPerCm / t) *
            exp((-activationEnergyEv / (BOLTZMANN_EV_K * t)).coerceAtLeast(-60.0))

        // Sand's time: tau_Sand = pi * D * (F * C_0 / (2 * J))^2
        val sandsTime = kotlin.math.PI * ionDiffusivityCm2PerSec.coerceAtLeast(1.0e-12) *
            ((FARADAY_C_MOL * bulkIonConcentrationMolPerCm3) / (2.0 * jAmpsPerCm2)).pow(2.0)

        // Monroe–Newman mechanical suppression + grain-boundary flaw limit:
        // Optimal stack pressure (~2..10 MPa) maintains contact; excessive pressure (>25 MPa) extrudes metal into pores
        val modulusRatio = electrolyteShearModulusGPa / anodeShearModulusGPa.coerceAtLeast(0.5)
        val pressureFactor = when {
            stackPressureMPa < 0.5 -> 0.4 // poor contact -> current focusing -> low J_crit
            stackPressureMPa <= 15.0 -> 1.0 + 0.15 * sqrt(stackPressureMPa)
            else -> (1.58 - 0.025 * (stackPressureMPa - 15.0)).coerceAtLeast(0.25) // mechanical extrusion short
        }
        val jCritMa = (0.8 + 1.2 * minOf(modulusRatio, 3.0)) * pressureFactor * (sigma / 1.0e-3).coerceIn(0.1, 4.0)
        val dendrites = jMa > jCritMa

        // Dendrite growth rate proportional to excess current density (Faraday's law plating velocity)
        val thickCm = electrolyteThicknessMicrons.coerceAtLeast(1.0) * 1.0e-4
        val penetrationTime = if (dendrites) {
            val vGrowthCmPerSec = (jAmpsPerCm2 - jCritMa * 1.0e-3).coerceAtLeast(1.0e-5) * 1.35e-4 * 20.0
            thickCm / vGrowthCmPerSec
        } else {
            null
        }

        // Solid-solid interface contact loss from electrode volume breathing when stack pressure is insufficient
        val breathingStressMPa = electrodeVolumeBreathingFraction.coerceAtLeast(0.0) * 12.0
        val contactLoss = stackPressureMPa < breathingStressMPa && electrodeVolumeBreathingFraction > 0.05
        val baseR = thickCm / sigma.coerceAtLeast(1.0e-9)
        val voidPenalty = if (contactLoss) 1.0 + 4.0 * electrodeVolumeBreathingFraction * sqrt(cycleCount.coerceAtLeast(1).toDouble()) else 1.0
        val rInt = baseR * voidPenalty

        // Parabolic diffusion-limited SEI layer growth: delta_SEI ~ k * sqrt(cycles)
        val seiNm = 5.0 + 1.8 * sqrt(cycleCount.coerceAtLeast(0).toDouble()) * exp(-0.15 / (BOLTZMANN_EV_K * t) + 5.8)

        // Inverted symmetric Butler–Volmer (alpha = 0.5): eta = (2RT/F) * asinh(J / (2 * J0))
        val ratio = jMa / (2.0 * exchangeCurrentDensityMaPerCm2.coerceAtLeast(1.0e-4))
        val asinhVal = kotlin.math.ln(ratio + sqrt(ratio * ratio + 1.0))
        val overpotential = (2.0 * R_GAS * t / FARADAY_C_MOL) * asinhVal

        // Thermal runaway: severe when dendrites short a flammable liquid electrolyte or huge Joule heat
        val thermalRunaway = dendrites && (flammableLiquidElectrolyte || (jAmpsPerCm2 * jAmpsPerCm2 * rInt > 5.0))

        return SolidStateBatteryResult(
            ionicConductivitySPerCm = sigma,
            sandsTimeSeconds = sandsTime,
            criticalCurrentDensityMaPerCm2 = jCritMa,
            dendritesNucleate = dendrites,
            dendritePenetrationTimeSeconds = penetrationTime,
            interfacialResistanceOhmCm2 = rInt,
            contactLossDueToBreathing = contactLoss,
            seiThicknessNm = seiNm,
            butlerVolmerOverpotentialVolts = overpotential,
            thermalRunawayRisk = thermalRunaway,
        )
    }
}
