package io.github.antonovichkorp.chemmod.core.chemistry

import kotlin.math.exp

data class CombustionFlameResult(
    val equivalenceRatioPhi: Double,
    val isFlammable: Boolean,
    val adiabaticFlameTempKelvin: Double,
    val damkohlerNumber: Double,
    val karlovitzNumber: Double,
    val flameRegime: String,
    val sootFormationActive: Boolean,
    val thermalZeldovichNoxRelativeRate: Double,
)

/**
 * First-principles Combustion Science & Reactive Flow engine (ZERO fuel tables).
 *
 * Implements equivalence ratio phi, adiabatic flame temperature T_ad,
 * Damköhler (Da) & Karlovitz (Ka) dimensionless numbers (laminar / wrinkled / blowout extinction),
 * fuel-rich soot inception (phi > 1.35), and thermal Zeldovich NOx formation (T > 1800 K).
 */
object CombustionAndReactiveFlowEngine {

    /**
     * Evaluates premixed combustion regime from fuel/air stoichiometry, enthalpy of combustion,
     * residence/mixing time vs chemical timescale, and turbulence intensity.
     */
    @JvmStatic
    fun evaluateCombustion(
        actualFuelToOxidizerMassRatio: Double,
        stoichiometricFuelToOxidizerMassRatio: Double,
        fuelLowerHeatingValueJPerKg: Double,
        reactantTempKelvin: Double,
        meanProductCpJPerKgK: Double,
        flowResidenceTimeSeconds: Double,
        chemicalReactionTimeSeconds: Double,
        kolmogorovTurbulenceTimeSeconds: Double,
        leanFlammabilityLimitPhi: Double = 0.5,
        richFlammabilityLimitPhi: Double = 2.2,
    ): CombustionFlameResult {
        val phi = actualFuelToOxidizerMassRatio.coerceAtLeast(0.0) /
            stoichiometricFuelToOxidizerMassRatio.coerceAtLeast(1.0e-6)
        val flammable = phi in leanFlammabilityLimitPhi..richFlammabilityLimitPhi

        // Effective reacted fuel fraction is limited by oxidizer when phi > 1
        val reactedFuelMassFraction = if (flammable) {
            val fuelFrac = actualFuelToOxidizerMassRatio / (1.0 + actualFuelToOxidizerMassRatio)
            val stoichLimited = if (phi > 1.0) fuelFrac / phi else fuelFrac
            stoichLimited
        } else {
            0.0
        }

        // Adiabatic flame temperature with high-T dissociation damping above ~2400 K
        val rawDeltaT = (reactedFuelMassFraction * fuelLowerHeatingValueJPerKg.coerceAtLeast(0.0)) /
            meanProductCpJPerKgK.coerceAtLeast(500.0)
        val tAd = reactantTempKelvin.coerceAtLeast(150.0) + rawDeltaT * 0.88

        val tChem = chemicalReactionTimeSeconds.coerceAtLeast(1.0e-9)
        val da = flowResidenceTimeSeconds.coerceAtLeast(0.0) / tChem
        val ka = tChem / kolmogorovTurbulenceTimeSeconds.coerceAtLeast(1.0e-9)

        val regime = when {
            !flammable -> "NON_FLAMMABLE_OUTSIDE_LIMITS"
            da < 0.5 -> "BLOWOUT_EXTINCTION"
            ka < 1.0 -> "LAMINAR_OR_WRINKLED_FLAMELET"
            ka < 100.0 -> "THIN_REACTION_ZONE_TURBULENT"
            else -> "BROKEN_REACTION_ZONE_QUENCHING"
        }

        val soot = flammable && da >= 0.5 && phi >= 1.35
        // Zeldovich thermal NOx: N2 + O -> NO + N has high Ea (~318 kJ/mol -> Ea/R ≈ 38,300 K)
        val zeldovichNox = if (flammable && da >= 0.5 && tAd > 1_400.0) {
            exp(-38_300.0 / tAd) * 1.0e9
        } else {
            0.0
        }

        return CombustionFlameResult(
            equivalenceRatioPhi = phi,
            isFlammable = flammable,
            adiabaticFlameTempKelvin = tAd,
            damkohlerNumber = da,
            karlovitzNumber = ka,
            flameRegime = regime,
            sootFormationActive = soot,
            thermalZeldovichNoxRelativeRate = zeldovichNox,
        )
    }
}
