package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.sqrt

data class ThermoelectricEvaluation(
    val seebeckVoltageVolts: Double,
    val peltierCoeffVolts: Double,
    val electronicThermalConductivityWPerMK: Double,
    val totalThermalConductivityWPerMK: Double,
    val figureOfMeritZT: Double,
    val carnotEfficiency: Double,
    val maxGeneratorEfficiency: Double,
    val carrierType: String,
)

data class PeltierCoolerResult(
    val peltierHeatPumpedWatts: Double,
    val jouleHeatPenaltyWatts: Double,
    val backConductionLeakWatts: Double,
    val netCoolingPowerWatts: Double,
    val electricalInputPowerWatts: Double,
    val cop: Double,
    val thomsonHeatWatts: Double,
)

/**
 * First-principles Thermoelectrics & Phonon Transport engine (ZERO substance tables).
 *
 * Implements:
 * - Wiedemann–Franz electronic thermal conductivity kappa_e = L * sigma * T
 * - Phonon-glass electron-crystal lattice conductivity kappa_ph (alloy/boundary scattering)
 * - Onsager reciprocal relations: Seebeck (V = S * dT), Peltier (Pi = S * T), Thomson (K = T * dS/dT)
 * - Dimensionless figure of merit ZT = S^2 * sigma * T / (kappa_e + kappa_ph)
 * - RTG / thermoelectric generator efficiency & Peltier cooler COP balance
 */
object ThermoelectricsAndPhononEngine {

    /** Sommerfeld Lorenz number L = (pi^2 / 3) * (k_B / e)^2 ≈ 2.44e-8 W*Ohm/K^2. */
    const val LORENZ_NUMBER = 2.443e-8

    /**
     * Evaluates thermoelectric ZT and generator/RTG efficiency from fundamental transport properties.
     * Negative seebeckCoeffVPerK -> n-type (electrons, e.g. Bi2Te3 n-leg or E2P-TCNQ);
     * Positive seebeckCoeffVPerK -> p-type (holes, e.g. Sb2Te3).
     */
    @JvmStatic
    fun evaluateMaterial(
        seebeckCoeffVPerK: Double,
        electricalConductivitySPerM: Double,
        latticeThermalConductivityWPerMK: Double,
        hotTempKelvin: Double,
        coldTempKelvin: Double,
    ): ThermoelectricEvaluation {
        val th = hotTempKelvin.coerceAtLeast(1.0)
        val tc = coldTempKelvin.coerceIn(0.1, th)
        val tAvg = 0.5 * (th + tc)
        val deltaT = th - tc
        val sigma = electricalConductivitySPerM.coerceAtLeast(0.0)

        val kappaE = LORENZ_NUMBER * sigma * tAvg
        val kappaTotal = (kappaE + latticeThermalConductivityWPerMK.coerceAtLeast(1.0e-4))
        val zt = (seebeckCoeffVPerK * seebeckCoeffVPerK * sigma * tAvg) / kappaTotal

        val carnot = if (th > tc) (th - tc) / th else 0.0
        val root = sqrt(1.0 + zt)
        val genEff = if (th > tc && zt > 0.0) {
            carnot * ((root - 1.0) / (root + tc / th))
        } else {
            0.0
        }

        val type = when {
            seebeckCoeffVPerK < -1.0e-6 -> "N_TYPE"
            seebeckCoeffVPerK > 1.0e-6 -> "P_TYPE"
            else -> "INTRINSIC"
        }

        return ThermoelectricEvaluation(
            seebeckVoltageVolts = seebeckCoeffVPerK * deltaT,
            peltierCoeffVolts = seebeckCoeffVPerK * tAvg,
            electronicThermalConductivityWPerMK = kappaE,
            totalThermalConductivityWPerMK = kappaTotal,
            figureOfMeritZT = zt,
            carnotEfficiency = carnot,
            maxGeneratorEfficiency = genEff,
            carrierType = type,
        )
    }

    /**
     * Evaluates a Peltier thermoelectric cooler leg:
     * Q_c = |S| * I * T_c - 0.5 * I^2 * R - K_th * (T_h - T_c)
     * plus Thomson heat Q_T = -T * (dS/dT) * I * (T_h - T_c).
     */
    @JvmStatic
    fun evaluatePeltierCooler(
        seebeckCoeffVPerK: Double,
        electricalResistanceOhm: Double,
        thermalConductanceWPerK: Double,
        currentAmps: Double,
        coldTempKelvin: Double,
        hotTempKelvin: Double,
        seebeckTempSlopeVPerK2: Double = 0.0,
    ): PeltierCoolerResult {
        val i = currentAmps.coerceAtLeast(0.0)
        val tc = coldTempKelvin.coerceAtLeast(1.0)
        val th = hotTempKelvin.coerceAtLeast(tc)
        val dT = th - tc
        val sAbs = kotlin.math.abs(seebeckCoeffVPerK)

        val peltier = sAbs * i * tc
        val joulePenalty = 0.5 * i * i * electricalResistanceOhm.coerceAtLeast(1.0e-9)
        val backLeak = thermalConductanceWPerK.coerceAtLeast(0.0) * dT
        val thomson = -0.5 * (tc + th) * seebeckTempSlopeVPerK2 * i * dT
        val netCooling = peltier - joulePenalty - backLeak + 0.5 * thomson

        val pElec = (i * i * electricalResistanceOhm.coerceAtLeast(1.0e-9)) + (sAbs * i * dT)
        val cop = if (pElec > 1.0e-12 && netCooling > 0.0) netCooling / pElec else 0.0

        return PeltierCoolerResult(
            peltierHeatPumpedWatts = peltier,
            jouleHeatPenaltyWatts = joulePenalty,
            backConductionLeakWatts = backLeak,
            netCoolingPowerWatts = netCooling,
            electricalInputPowerWatts = pElec,
            cop = cop,
            thomsonHeatWatts = thomson,
        )
    }
}
