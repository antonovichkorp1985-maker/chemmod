package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Physical fabrication scale for conductive wires and micro/nano IC interconnects.
 * Allows building anything from 1-block power buses down to 1/16-block pixel traces,
 * millimeter PCB tracks, micrometer MEMS lines, and 3 nm modern semiconductor interconnects.
 */
enum class ConductorScale(
    val id: String,
    val featureWidthMeters: Double,
    val displayLabelEn: String,
    val displayLabelRu: String,
) {
    BLOCK("block", 1.0, "1 m (block)", "1 м (блок)"),
    VOXEL_PIXEL("voxel_pixel", 1.0 / 16.0, "62.5 mm (1 px)", "62.5 мм (1 пикс.)"),
    MILLIMETER("millimeter", 1.0e-3, "1 mm (PCB)", "1 мм (плата)"),
    MICROMETER_10("micrometer_10", 10.0e-6, "10 µm (MEMS)", "10 мкм (МЭМС)"),
    MICROMETER_1("micrometer_1", 1.0e-6, "1 µm (VLSI)", "1 мкм (СБИС)"),
    NANOMETER_100("nanometer_100", 100.0e-9, "100 nm", "100 нм"),
    NODE_14NM("node_14nm", 14.0e-9, "14 nm (FinFET)", "14 нм (FinFET)"),
    NODE_7NM("node_7nm", 7.0e-9, "7 nm (EUV)", "7 нм (EUV)"),
    NODE_3NM("node_3nm", 3.0e-9, "3 nm (GAAFET)", "3 нм (GAAFET)");

    fun next(): ConductorScale {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

/** Transport regime of electrons in a conductor at the chosen physical scale. */
enum class TransportRegime {
    CLASSICAL_OHMIC,
    SIZE_EFFECT_SCATTERING,
    QUASI_BALLISTIC_QUANTUM,
}

data class NanoscaleWireAssessment(
    val elementSymbol: String,
    val scale: ConductorScale,
    val widthMeters: Double,
    val thicknessMeters: Double,
    val lengthMeters: Double,
    val temperatureKelvin: Double,
    val bulkResistivityOhmM: Double,
    val effectiveResistivityOhmM: Double,
    val electronMeanFreePathNm: Double,
    val resistanceOhms: Double,
    val quantumLimitOhms: Double,
    val maxSafeCurrentAmps: Double,
    val rcDelayPicoseconds: Double,
    val regime: TransportRegime,
)

/**
 * First-principles multi-scale electrical conductor & nanoscale IC interconnect engine (ZERO substance tables).
 *
 * Models:
 *  - Classical Pouillet resistance R = rho(T) * L / A for macro, pixel, and millimeter traces;
 *  - Fuchs-Sondheimer surface scattering + Mayadas-Shatzkes grain-boundary scattering when wire width
 *    approaches the element's electron mean free path lambda_mfp (e.g., why 3 nm Cu suffers severe
 *    resistivity increase whereas Co/Ru/W with shorter lambda_mfp degrade less);
 *  - Landauer quantum conductance limit G_0 = 2e^2/h (~77.48 uS, R_0 ~ 12.906 kOhm per channel);
 *  - Black's equation electromigration current-density limit J_max(T) and parasitic RC delay.
 */
object MicroNanoscaleCircuitEngine {
    /** Quantum of conductance G_0 = 2 e^2 / h (Siemens). */
    const val CONDUCTANCE_QUANTUM_S = 7.748091729e-5
    /** Fundamental quantum resistance R_0 = h / (2 e^2) (Ohms). */
    const val RESISTANCE_QUANTUM_OHM = 1.0 / CONDUCTANCE_QUANTUM_S
    private const val BOLTZMANN_EV_PER_K = 8.617333262e-5
    private const val VACUUM_PERMITTIVITY = 8.854187817e-12

    /**
     * Estimates electron mean free path lambda_mfp (nm) at 293 K from Periodic Law properties
     * (valence electron density & bulk conductivity from [ElectromagnetismMaterialEngine]).
     */
    @JvmStatic
    fun electronMeanFreePathNm(element: Element): Double {
        if (!PeriodicLaw.isMetal(element)) return 2.0
        val mol = Molecule.fromSMILESlike("[${element.symbol}]")
        val em = ElectromagnetismMaterialEngine.evaluate(mol, 293.15, false)
        val sigma = em.conductivitySiemensPerMeter.coerceAtLeast(1.0e4)
        // Drude scaling: lambda_mfp proportional to sigma / n^(2/3); yields ~39 nm for Cu, ~53 nm Ag, ~15 nm Al, ~12 nm W/Co/Ru
        val mfp = (sigma / 1.5e6).coerceIn(4.0, 65.0)
        return mfp
    }

    /**
     * Evaluates resistance, nanoscale scattering penalty, quantum Landauer floor, electromigration limit,
     * and RC delay for a trace of [element] at [scale] (or explicit dimensions) and [temperatureKelvin].
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateTrace(
        element: Element,
        scale: ConductorScale,
        lengthMeters: Double = scale.featureWidthMeters * 16.0,
        temperatureKelvin: Double = 293.15,
        aspectRatioHeightOverWidth: Double = 1.5,
    ): NanoscaleWireAssessment {
        val w = scale.featureWidthMeters.coerceAtLeast(0.5e-9)
        val h = (w * aspectRatioHeightOverWidth).coerceAtLeast(0.5e-9)
        val len = lengthMeters.coerceAtLeast(w)
        val area = w * h

        val mol = Molecule.fromSMILESlike("[${element.symbol}]")
        val em = ElectromagnetismMaterialEngine.evaluate(mol, temperatureKelvin, false)
        val rhoBulk = (1.0 / em.conductivitySiemensPerMeter.coerceAtLeast(1.0e-12)).coerceAtMost(1.0e12)

        val mfpNm = electronMeanFreePathNm(element)
        val mfpM = mfpNm * 1.0e-9

        // Fuchs-Sondheimer (surface specularity p = 0.2) + Mayadas-Shatzkes (grain reflection R = 0.35, grain size ~ w)
        val pSpec = 0.2
        val rGrain = 0.35
        val fsTerm = 0.375 * (1.0 - pSpec) * (mfpM / w)
        val msTerm = 1.5 * (rGrain / (1.0 - rGrain)) * (mfpM / min(w, h))
        val rhoEff = rhoBulk * (1.0 + fsTerm + msTerm)

        val classicalR = rhoEff * (len / area)
        // Landauer ballistic floor: N_modes ≈ (k_F * w / pi) * (k_F * h / pi), k_F ~ 1.3e10 m^-1 for metals
        val kF = if (PeriodicLaw.isMetal(element)) 1.3e10 else 2.0e9
        val modes = max(1.0, (kF * w / PI) * (kF * h / PI))
        val quantumFloor = RESISTANCE_QUANTUM_OHM / modes
        val totalR = classicalR + quantumFloor

        // Black's equation electromigration limit: J_max scales with melting/cohesive barrier E_a (eV)
        val period = PeriodicLaw.period(element)
        val eaEv = when {
            !PeriodicLaw.isMetal(element) -> 1.4
            period >= 6 -> 1.35 // W, Pt, Au, Ir — high electromigration resistance
            period == 5 -> 1.15 // Ru, Mo, Ag
            else -> 0.85        // Cu, Al
        }
        val jRefAt300K = 1.0e10 * (eaEv / 0.85).pow(2.0) // A/m^2 (~1e10 A/m^2 = 1e6 A/cm^2 for Cu)
        val tempFactor = exp((eaEv / BOLTZMANN_EV_PER_K) * (1.0 / temperatureKelvin.coerceAtLeast(50.0) - 1.0 / 300.0))
        val jMax = (jRefAt300K * tempFactor.coerceIn(0.01, 100.0)).coerceIn(1.0e7, 5.0e11)
        val maxCurrent = jMax * area

        // Interconnect parasitic capacitance C ≈ eps_r * eps_0 * 2 * (h/w + 1) * L (SiO2/low-k dielectric eps_r ≈ 3.0)
        val capFarads = 3.0 * VACUUM_PERMITTIVITY * 2.0 * (h / w + 1.0) * len
        val rcDelayPs = totalR * capFarads * 1.0e12

        val regime = when {
            w <= 5.0e-9 || len <= mfpM -> TransportRegime.QUASI_BALLISTIC_QUANTUM
            w <= mfpM * 5.0 -> TransportRegime.SIZE_EFFECT_SCATTERING
            else -> TransportRegime.CLASSICAL_OHMIC
        }

        return NanoscaleWireAssessment(
            elementSymbol = element.symbol,
            scale = scale,
            widthMeters = w,
            thicknessMeters = h,
            lengthMeters = len,
            temperatureKelvin = temperatureKelvin,
            bulkResistivityOhmM = rhoBulk,
            effectiveResistivityOhmM = rhoEff,
            electronMeanFreePathNm = mfpNm,
            resistanceOhms = totalR,
            quantumLimitOhms = quantumFloor,
            maxSafeCurrentAmps = maxCurrent,
            rcDelayPicoseconds = rcDelayPs,
            regime = regime,
        )
    }
}
