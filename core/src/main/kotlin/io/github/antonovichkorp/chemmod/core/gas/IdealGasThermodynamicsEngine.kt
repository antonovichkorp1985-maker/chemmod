package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.math.ln
import kotlin.math.pow

/** Classical thermodynamic ideal-gas process types governed by PV = nRT. */
enum class IsoProcessType {
    /** P = const: gas expands freely (open atmosphere / moving piston). */
    ISOBARIC,
    /** V = const: gas confined in rigid container/room; all heat raises P and T. */
    ISOCHORIC,
    /** T = const: P1*V1 = P2*V2 (Boyle-Mariotte); ΔU = 0, Q = A = nRT ln(V2/V1). */
    ISOTHERMAL,
    /** Q = 0: P*V^γ = const (Poisson); fast compression/expansion without heat exchange. */
    ADIABATIC,
}

data class GasThermodynamicState(
    val pressurePa: Double,
    val volumeM3: Double,
    val moles: Double,
    val temperatureK: Double,
)

data class GasProcessOutcome(
    val processType: IsoProcessType,
    val initialState: GasThermodynamicState,
    val finalState: GasThermodynamicState,
    /** Adiabatic index γ = Cp / Cv derived from molecular degrees of freedom. */
    val adiabaticIndexGamma: Double,
    /** Work performed BY the gas A = ∫P dV (J). */
    val workDoneByGasJoules: Double,
    /** Change in internal energy ΔU = n * Cv * ΔT (J). */
    val deltaInternalEnergyJoules: Double,
    /** Heat absorbed Q = ΔU + A (J). */
    val heatAbsorbedJoules: Double,
)

data class ConfinedDetonationProfile(
    /** 0.0 = open outdoor air (isobaric relief), 1.0 = sealed rigid room (isochoric pressure spike). */
    val confinementFactor: Double,
    /** Peak overpressure ΔP above ambient (kPa) from PV = nRT heating. */
    val peakOverpressureKpa: Double,
    /** Effective structural blast power scaled by confinement (much higher indoors than outdoors). */
    val effectiveBlastPower: Float,
    /** Dominant thermodynamic regime of the blast. */
    val regime: IsoProcessType,
)

/**
 * First-principles Ideal Gas Law (Mendeleev–Clapeyron `PV = nRT`), thermodynamic isoprocesses
 * (isobaric, isochoric, isothermal, adiabatic), and blast confinement physics.
 */
object IdealGasThermodynamicsEngine {
    const val GAS_CONSTANT_R: Double = 8.31446261815324

    @JvmStatic
    fun pressurePa(moles: Double, temperatureK: Double, volumeM3: Double): Double {
        require(moles >= 0.0 && temperatureK > 0.0 && volumeM3 > 0.0)
        return (moles * GAS_CONSTANT_R * temperatureK) / volumeM3
    }

    @JvmStatic
    fun volumeM3(moles: Double, temperatureK: Double, pressurePa: Double): Double {
        require(moles >= 0.0 && temperatureK > 0.0 && pressurePa > 0.0)
        return (moles * GAS_CONSTANT_R * temperatureK) / pressurePa
    }

    @JvmStatic
    fun moles(pressurePa: Double, volumeM3: Double, temperatureK: Double): Double {
        require(pressurePa >= 0.0 && volumeM3 >= 0.0 && temperatureK > 0.0)
        return (pressurePa * volumeM3) / (GAS_CONSTANT_R * temperatureK)
    }

    @JvmStatic
    fun temperatureK(pressurePa: Double, volumeM3: Double, moles: Double): Double {
        require(pressurePa > 0.0 && volumeM3 > 0.0 && moles > 0.0)
        return (pressurePa * volumeM3) / (moles * GAS_CONSTANT_R)
    }

    /**
     * Derives translational + rotational degrees of freedom `f` directly from the molecular graph:
     *  - Monatomic gas (He, Ne, Ar, ...): f = 3 -> γ = 5/3 ≈ 1.667
     *  - Diatomic gas (H2, O2, N2, Cl2, HCl, CO): f = 5 -> γ = 7/5 = 1.400
     *  - Polyatomic gas (H2O, CH4, CO2, NH3, ...): f = 6 -> γ = 4/3 ≈ 1.333
     */
    @JvmStatic
    fun degreesOfFreedom(molecule: Molecule): Int {
        val g = molecule.graph
        val totalAtoms = g.atoms.size + g.atoms.sumOf {
            if (it.element.symbol == "H") 0 else it.explicitHydrogens + g.implicitHydrogens(it.id)
        }
        return when {
            totalAtoms <= 1 -> 3
            totalAtoms == 2 -> 5
            else -> 6
        }
    }

    @JvmStatic
    fun adiabaticIndexGamma(molecule: Molecule): Double {
        val f = degreesOfFreedom(molecule).toDouble()
        return (f + 2.0) / f
    }

    /**
     * Evaluates a thermodynamic process from [initialState] to [targetValue]:
     *  - ISOBARIC: [targetValue] = final temperature T2 (K); V2 = V1 * (T2/T1)
     *  - ISOCHORIC: [targetValue] = final temperature T2 (K); P2 = P1 * (T2/T1), A = 0
     *  - ISOTHERMAL: [targetValue] = final volume V2 (m^3); P2 = P1 * (V1/V2), ΔU = 0
     *  - ADIABATIC: [targetValue] = final volume V2 (m^3); P2 = P1 * (V1/V2)^γ, T2 = T1 * (V1/V2)^(γ-1), Q = 0
     */
    @JvmStatic
    fun evaluateProcess(
        initialState: GasThermodynamicState,
        processType: IsoProcessType,
        targetValue: Double,
        molecule: Molecule,
    ): GasProcessOutcome {
        require(targetValue > 0.0 && targetValue.isFinite()) { "Target value must be finite and positive" }
        val f = degreesOfFreedom(molecule).toDouble()
        val cv = 0.5 * f * GAS_CONSTANT_R
        val gamma = (f + 2.0) / f
        val n = initialState.moles
        val p1 = initialState.pressurePa
        val v1 = initialState.volumeM3
        val t1 = initialState.temperatureK

        return when (processType) {
            IsoProcessType.ISOBARIC -> {
                val t2 = targetValue
                val v2 = v1 * (t2 / t1)
                val work = p1 * (v2 - v1)
                val dU = n * cv * (t2 - t1)
                GasProcessOutcome(
                    processType = processType,
                    initialState = initialState,
                    finalState = GasThermodynamicState(p1, v2, n, t2),
                    adiabaticIndexGamma = gamma,
                    workDoneByGasJoules = work,
                    deltaInternalEnergyJoules = dU,
                    heatAbsorbedJoules = dU + work,
                )
            }
            IsoProcessType.ISOCHORIC -> {
                val t2 = targetValue
                val p2 = p1 * (t2 / t1)
                val dU = n * cv * (t2 - t1)
                GasProcessOutcome(
                    processType = processType,
                    initialState = initialState,
                    finalState = GasThermodynamicState(p2, v1, n, t2),
                    adiabaticIndexGamma = gamma,
                    workDoneByGasJoules = 0.0,
                    deltaInternalEnergyJoules = dU,
                    heatAbsorbedJoules = dU,
                )
            }
            IsoProcessType.ISOTHERMAL -> {
                val v2 = targetValue
                val p2 = p1 * (v1 / v2)
                val work = n * GAS_CONSTANT_R * t1 * ln(v2 / v1)
                GasProcessOutcome(
                    processType = processType,
                    initialState = initialState,
                    finalState = GasThermodynamicState(p2, v2, n, t1),
                    adiabaticIndexGamma = gamma,
                    workDoneByGasJoules = work,
                    deltaInternalEnergyJoules = 0.0,
                    heatAbsorbedJoules = work,
                )
            }
            IsoProcessType.ADIABATIC -> {
                val v2 = targetValue
                val ratio = v1 / v2
                val p2 = p1 * ratio.pow(gamma)
                val t2 = t1 * ratio.pow(gamma - 1.0)
                val dU = n * cv * (t2 - t1)
                val work = -dU // Q = 0 => A = -ΔU
                GasProcessOutcome(
                    processType = processType,
                    initialState = initialState,
                    finalState = GasThermodynamicState(p2, v2, n, t2),
                    adiabaticIndexGamma = gamma,
                    workDoneByGasJoules = work,
                    deltaInternalEnergyJoules = dU,
                    heatAbsorbedJoules = 0.0,
                )
            }
        }
    }

    /**
     * Evaluates how confinement (0.0 = open outdoors, 1.0 = sealed rigid box) transforms a gas
     * detonation from mostly isobaric open-air fireball into a high-overpressure isochoric blast.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateConfinedDetonation(
        baseExplosionPower: Float,
        confinementFactor: Double,
        ambientPressurePa: Double = 101_325.0,
        ambientTempK: Double = 293.15,
        adiabaticFlameTempK: Double = 2400.0,
        productToReactantMoleRatio: Double = 0.67, // 2 H2 + O2 -> 2 H2O (2/3)
    ): ConfinedDetonationProfile {
        val c = confinementFactor.coerceIn(0.0, 1.0)
        // Isochoric peak pressure P_iso = P0 * (n2/n1) * (T_flame / T0)
        val isochoricPeakPa = ambientPressurePa * productToReactantMoleRatio * (adiabaticFlameTempK / ambientTempK)
        val isochoricOverpressureKpa = ((isochoricPeakPa - ambientPressurePa) / 1000.0).coerceAtLeast(10.0)
        // Open air relieves pressure isobarically (~15% of isochoric peak overpressure)
        val effectiveOverpressureKpa = isochoricOverpressureKpa * (0.15 + 0.85 * c * c)
        // Confinement amplifies structural blast power up to ~2.35x in a sealed box vs 0.85x in open air
        val powerScale = (0.85 + 1.50 * c * c).toFloat()
        val effectivePower = (baseExplosionPower * powerScale).coerceIn(1.0F, 9.0F)
        val regime = if (c >= 0.55) IsoProcessType.ISOCHORIC else IsoProcessType.ISOBARIC
        return ConfinedDetonationProfile(
            confinementFactor = c,
            peakOverpressureKpa = effectiveOverpressureKpa,
            effectiveBlastPower = effectivePower,
            regime = regime,
        )
    }
}
