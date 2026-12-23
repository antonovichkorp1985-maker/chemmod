package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

data class PhotonicModulatorResult(
    val groupVelocityMPerS: Double,
    val pockelsPhaseShiftRad: Double,
    val kerrPhaseShiftRad: Double,
    val machZehnderTransmission: Double,
    val shgRelativeEfficiency: Double,
    val effectiveSpeedupWithEoBottleneck: Double,
)

data class CmosOverclockResult(
    val dynamicPowerWatts: Double,
    val staticLeakagePowerWatts: Double,
    val totalPowerWatts: Double,
    val maxStableFrequencyHz: Double,
    val junctionTempKelvin: Double,
    val thermalThrottled: Boolean,
    val blackElectromigrationMttfHours: Double,
)

data class RadiationHardeningResult(
    val criticalChargeFemtoCoulombs: Double,
    val depositedChargeFemtoCoulombs: Double,
    val singleEventUpsetOccurs: Boolean,
    val singleEventLatchupRisk: Boolean,
    val tidThresholdShiftVolts: Double,
    val tmrEffectiveErrorProbability: Double,
)

data class ZenerBreakdownResult(
    val mechanism: String,
    val tempCoeffMvPerK: Double,
    val clampedVoltageVolts: Double,
    val zenerCurrentAmps: Double,
    val zenerPowerWatts: Double,
    val overheatsWithoutSeriesResistor: Boolean,
)

data class WaferYieldResult(
    val poissonDieYield: Double,
    val redundantWaferScaleYield: Double,
    val offChipEnergyPenaltyFactor: Double,
)

data class ProcessorArchitectureResult(
    val landauerMinBitEnergyJoules: Double,
    val decoderAreaOverheadFactor: Double,
    val effectiveCpi: Double,
    val amatCycles: Double,
    val pollackPerformanceIndex: Double,
    val estimatedThroughputGops: Double,
    val dynamicPowerWatts: Double,
    val gopsPerWatt: Double,
)

data class TransistorAndChipletResult(
    val naturalScreeningLengthNm: Double,
    val subthresholdSwingMvPerDec: Double,
    val shortChannelDiblSevere: Boolean,
    val monolithicDieYield: Double,
    val chipletEffectiveYield: Double,
    val chipletYieldAdvantageFactor: Double,
)

/**
 * First-principles Photonics, Nonlinear Optics (Pockels chi(2), Kerr chi(3), SHG),
 * Mach–Zehnder Interferometer Modulators, E/O ADC/DAC Bottleneck,
 * p-n Junction (Shockley), MOSFET/CMOS Overclocking, and Black's Electromigration engine.
 *
 * ZERO hardcoded chip/GPU tables — derives optical compute limits and silicon degradation
 * directly from electrodynamics and semiconductor physics.
 */
object PhotonicsAndSemiconductorDeviceEngine {

    const val SPEED_OF_LIGHT_M_S = 299_792_458.0
    const val ELEMENTARY_CHARGE_C = 1.602176634e-19
    const val BOLTZMANN_EV_K = 8.617333262e-5
    const val BOLTZMANN_J_K = 1.380649e-23

    /**
     * Evaluates a photonic waveguide Mach–Zehnder electro-optic modulator:
     * - Group velocity v_g = c / n_eff
     * - Linear Pockels phase shift (chi(2)): dphi = pi * n^3 * r_eff * E * L / lambda
     * - Nonlinear optical Kerr shift (chi(3)): dphi_K = 2*pi * n2 * I * L / lambda
     * - MZI intensity transmission T = cos^2(dphi / 2)
     * - Amdahl-style E/O (ADC/DAC + memory) bottleneck showing why real photonic chip speedup
     *   is far below raw optical matrix multiplication speedup.
     */
    @JvmStatic
    fun evaluatePhotonicModulator(
        wavelengthMeters: Double,
        refractiveIndex: Double,
        pockelsCoeffMetersPerVolt: Double,
        electricFieldVoltsPerMeter: Double,
        armLengthMeters: Double,
        kerrIndexM2PerWatt: Double = 2.6e-20,
        opticalIntensityWPerM2: Double = 1.0e8,
        phaseMismatchDeltaKPerMeter: Double = 0.0,
        rawOpticalSpeedup: Double = 300.0,
        eoConversionFraction: Double = 0.15,
    ): PhotonicModulatorResult {
        val lam = wavelengthMeters.coerceAtLeast(1.0e-9)
        val n = refractiveIndex.coerceAtLeast(1.0)
        val l = armLengthMeters.coerceAtLeast(0.0)

        val vg = SPEED_OF_LIGHT_M_S / n
        val pockelsShift = (PI * n.pow(3.0) * pockelsCoeffMetersPerVolt * electricFieldVoltsPerMeter * l) / lam
        val kerrShift = (2.0 * PI * kerrIndexM2PerWatt * opticalIntensityWPerM2.coerceAtLeast(0.0) * l) / lam
        val totalShift = pockelsShift + kerrShift
        val transmission = cos(0.5 * totalShift).pow(2.0)

        // Second-Harmonic Generation (SHG) phase-matching sinc^2(delta_k * L / 2)
        val arg = 0.5 * phaseMismatchDeltaKPerMeter * l
        val shgEff = if (kotlin.math.abs(arg) < 1.0e-9) 1.0 else (kotlin.math.sin(arg) / arg).pow(2.0)

        // Amdahl's law with E/O (ADC/DAC + electronic memory) fraction
        val fEo = eoConversionFraction.coerceIn(0.0, 1.0)
        val effSpeedup = 1.0 / (fEo + (1.0 - fEo) / rawOpticalSpeedup.coerceAtLeast(1.0))

        return PhotonicModulatorResult(
            groupVelocityMPerS = vg,
            pockelsPhaseShiftRad = pockelsShift,
            kerrPhaseShiftRad = kerrShift,
            machZehnderTransmission = transmission,
            shgRelativeEfficiency = shgEff,
            effectiveSpeedupWithEoBottleneck = effSpeedup,
        )
    }

    /**
     * Shockley p-n junction diode equation: I = I_s * (exp(q * V / (n * k_B * T)) - 1).
     */
    @JvmStatic
    fun shockleyDiodeCurrentAmps(
        saturationCurrentAmps: Double,
        voltageVolts: Double,
        tempKelvin: Double,
        idealityFactor: Double = 1.2,
    ): Double {
        val vThermal = (BOLTZMANN_J_K * tempKelvin.coerceAtLeast(1.0)) / ELEMENTARY_CHARGE_C
        val exponent = (voltageVolts / (idealityFactor.coerceAtLeast(1.0) * vThermal)).coerceIn(-80.0, 40.0)
        return saturationCurrentAmps.coerceAtLeast(0.0) * (exp(exponent) - 1.0)
    }

    /**
     * CMOS switching power, temperature-dependent subthreshold leakage, f_max(V, T),
     * thermal throttling, and Black's equation for interconnect electromigration MTTF:
     * MTTF = A * J^(-n) * exp(E_a / (k_B * T))
     */
    @JvmStatic
    fun evaluateCmosOverclock(
        supplyVoltageVolts: Double,
        thresholdVoltageVolts: Double,
        clockFrequencyHz: Double,
        switchedCapacitanceFarads: Double,
        activityFactor: Double,
        baseLeakageAmpsAt300K: Double,
        ambientTempKelvin: Double,
        thermalResistanceKPerWatt: Double,
        throttleTempKelvin: Double = 373.15,
        currentDensityAmpsPerCm2: Double = 5.0e5,
        activationEnergyEv: Double = 0.9, // Cu interconnect electromigration Ea
        blackScaleConstant: Double = 1.0e8,
        blackExponentN: Double = 2.0,
    ): CmosOverclockResult {
        val v = supplyVoltageVolts.coerceAtLeast(0.1)
        val vth = thresholdVoltageVolts.coerceIn(0.05, v * 0.95)
        val f = clockFrequencyHz.coerceAtLeast(0.0)

        val pDyn = activityFactor.coerceIn(0.0, 1.0) * switchedCapacitanceFarads.coerceAtLeast(0.0) * v * v * f

        // Iterative self-consistent junction temperature with exponential leakage growth
        var tj = ambientTempKelvin + pDyn * thermalResistanceKPerWatt.coerceAtLeast(0.01)
        var pLeak = 0.0
        repeat(6) {
            val leakScale = exp(((tj - 300.0) / 30.0).coerceIn(-5.0, 12.0))
            pLeak = v * baseLeakageAmpsAt300K.coerceAtLeast(0.0) * leakScale
            tj = ambientTempKelvin + (pDyn + pLeak) * thermalResistanceKPerWatt.coerceAtLeast(0.01)
        }

        // Alpha-power MOSFET delay law: f_max ~ (V - Vth)^1.3 / V * (300 / Tj)^0.8
        val fMax = 5.0e9 * ((v - vth).pow(1.3) / v) * (300.0 / tj.coerceAtLeast(100.0)).pow(0.8)
        val throttled = tj >= throttleTempKelvin

        // Black's equation for electromigration MTTF (hours)
        val j = currentDensityAmpsPerCm2.coerceAtLeast(1.0)
        val mttfHours = blackScaleConstant * j.pow(-blackExponentN) *
            exp((activationEnergyEv / (BOLTZMANN_EV_K * tj.coerceAtLeast(50.0))).coerceAtMost(80.0))

        return CmosOverclockResult(
            dynamicPowerWatts = pDyn,
            staticLeakagePowerWatts = pLeak,
            totalPowerWatts = pDyn + pLeak,
            maxStableFrequencyHz = fMax,
            junctionTempKelvin = tj,
            thermalThrottled = throttled,
            blackElectromigrationMttfHours = mttfHours,
        )
    }

    /**
     * Semiconductor Radiation Effects (SEU / SEL / TID & Triple Modular Redundancy):
     * - Critical node charge Q_crit = C_node * V_dd scales down sharply with smaller process nodes (e.g. 3 nm vs 250 nm).
     * - Ionizing particle deposits Q_dep ~ LET * trackLength / E_ehp (3.6 eV/pair in Si -> ~10.3 fC per MeV*cm^2/mg per um).
     * - If Q_dep >= Q_crit -> Single-Event Upset (bit flip).
     * - Total Ionizing Dose (TID, krad) traps oxide charge, shifting MOSFET V_th.
     * - TMR reduces single-node error probability p to 3*p^2 - 2*p^3.
     */
    @JvmStatic
    fun evaluateRadiationHardening(
        featureSizeNm: Double,
        supplyVoltageVolts: Double,
        particleLetMeVCm2PerMg: Double,
        sensitiveDepthMicrons: Double = 1.0,
        totalIonizingDoseKrad: Double = 10.0,
        singleNodeUpsetProb: Double = 0.01,
        radHardSOI: Boolean = false,
    ): RadiationHardeningResult {
        val nodeNm = featureSizeNm.coerceAtLeast(1.0)
        // Node capacitance scales roughly linearly with feature size (~0.025 fF per nm for standard SRAM cell)
        val nodeCapFf = 0.025 * nodeNm
        val qCritFc = nodeCapFf * supplyVoltageVolts.coerceAtLeast(0.2)

        // Linear Energy Transfer in Silicon: ~10.3 fC / (MeV*cm^2/mg * um)
        val qDepFc = 10.3 * particleLetMeVCm2PerMg.coerceAtLeast(0.0) * sensitiveDepthMicrons.coerceAtLeast(0.05) *
            (if (radHardSOI) 0.15 else 1.0)
        val seu = qDepFc >= qCritFc
        // Bulk CMOS suffers thyristor latchup (SEL) at high LET; SOI isolates wells
        val selRisk = !radHardSOI && particleLetMeVCm2PerMg >= 35.0
        val vthShift = (if (radHardSOI) 0.0005 else 0.004) * totalIonizingDoseKrad.coerceAtLeast(0.0)
        val p = singleNodeUpsetProb.coerceIn(0.0, 1.0)
        val tmrProb = 3.0 * p * p - 2.0 * p * p * p

        return RadiationHardeningResult(
            criticalChargeFemtoCoulombs = qCritFc,
            depositedChargeFemtoCoulombs = qDepFc,
            singleEventUpsetOccurs = seu,
            singleEventLatchupRisk = selRisk,
            tidThresholdShiftVolts = vthShift,
            tmrEffectiveErrorProbability = tmrProb,
        )
    }

    /**
     * Reverse p-n junction breakdown (Zener vs Avalanche voltage regulation):
     * - V_z < 5.6 V: quantum Zener tunneling (negative tempco).
     * - V_z > 5.6 V: impact-ionization avalanche breakdown (positive tempco).
     * - Around ~5.6 V: near-zero tempco sweet spot.
     */
    @JvmStatic
    fun evaluateZenerBreakdown(
        supplyVoltageVolts: Double,
        zenerVoltageVolts: Double,
        seriesResistorOhm: Double,
        maxRatedPowerWatts: Double = 0.5,
        dynamicZenerResistanceOhm: Double = 8.0,
    ): ZenerBreakdownResult {
        val vz = zenerVoltageVolts.coerceAtLeast(1.8)
        val (mech, tempco) = when {
            vz < 5.1 -> "ZENER_TUNNELING" to -2.0
            vz <= 6.2 -> "MIXED_ZERO_TEMPCO" to 0.0
            else -> "AVALANCHE_MULTIPLICATION" to (0.6 * (vz - 5.6))
        }
        val rSeries = seriesResistorOhm.coerceAtLeast(0.01)
        val conducting = supplyVoltageVolts > vz
        val iZ = if (conducting) (supplyVoltageVolts - vz) / (rSeries + dynamicZenerResistanceOhm) else 0.0
        val vClamp = if (conducting) vz + iZ * dynamicZenerResistanceOhm else supplyVoltageVolts
        val pZ = vClamp * iZ
        return ZenerBreakdownResult(
            mechanism = mech,
            tempCoeffMvPerK = tempco,
            clampedVoltageVolts = vClamp,
            zenerCurrentAmps = iZ,
            zenerPowerWatts = pZ,
            overheatsWithoutSeriesResistor = pZ > maxRatedPowerWatts,
        )
    }

    /**
     * Poisson semiconductor die yield Y = exp(-D_0 * A) vs Wafer-Scale redundant-core routing
     * and memory-wall energy penalty (on-wafer SRAM ~0.5 pJ/bit vs off-chip DRAM ~20 pJ/bit).
     */
    @JvmStatic
    fun evaluateWaferYieldAndMemoryWall(
        dieAreaCm2: Double,
        defectDensityPerCm2: Double,
        spareCoreRedundancyFraction: Double = 0.02,
        onWaferSramAccessEnergyPjPerBit: Double = 0.5,
        offChipDramAccessEnergyPjPerBit: Double = 20.0,
    ): WaferYieldResult {
        val d0 = defectDensityPerCm2.coerceAtLeast(0.0)
        val a = dieAreaCm2.coerceAtLeast(0.01)
        val poisson = exp(-d0 * a)
        // With hardware spare cores & fault-tolerant fabric, local defects are bypassed unless defects exceed spare pool
        val expectedDefects = d0 * a
        val maxBypassable = (a * 20.0 * spareCoreRedundancyFraction.coerceIn(0.0, 0.25)).coerceAtLeast(1.0)
        val waferScaleYield = if (expectedDefects <= maxBypassable) {
            exp(-(expectedDefects / maxBypassable).pow(3.0) * 0.2)
        } else {
            poisson
        }
        val memPenalty = offChipDramAccessEnergyPjPerBit / onWaferSramAccessEnergyPjPerBit.coerceAtLeast(0.01)
        return WaferYieldResult(
            poissonDieYield = poisson,
            redundantWaferScaleYield = waferScaleYield.coerceIn(0.0, 1.0),
            offChipEnergyPenaltyFactor = memPenalty,
        )
    }

    /**
     * First-principles Computer Architecture Physics (supports ANY player-designed ISA:
     * CISC/x86-like, RISC/ARM/RISC-V-like, VLIW, dataflow, ternary, or reversible computing):
     * - Landauer thermodynamic limit: E_min = k_B * T * ln(2) per irreversible bit erasure (0 for reversible logic)
     * - Decoder overhead from variable-length vs fixed-length instruction encoding
     * - Pipeline CPI with branch misprediction penalty: CPI = CPI_base + f_branch * p_miss * N_stages + mem_stalls
     * - Memory hierarchy AMAT = t_L1 + m_L1 * (t_L2 + m_L2 * t_DRAM) (larger register file cuts memory traffic)
     * - Pollack's Rule: single-core perf scales as sqrt(Area) while power scales linearly with Area * V^2 * f.
     */
    @JvmStatic
    fun evaluateProcessorArchitecture(
        temperatureKelvin: Double,
        variableLengthInstructionSpanBytes: Int, // 1 for fixed 32-bit RISC-V/ARM, up to 15 for x86 CISC
        architecturalRegisterCount: Int,         // e.g. 16 (x86), 31 (ARM/RISC-V), 64+ (custom)
        pipelineStages: Int,
        branchFraction: Double = 0.18,
        branchMispredictRate: Double = 0.03,
        l1MissRate: Double = 0.04,
        l2MissRate: Double = 0.15,
        l1LatencyCycles: Double = 3.0,
        l2LatencyCycles: Double = 12.0,
        dramLatencyCycles: Double = 140.0,
        clockFrequencyGHz: Double = 3.5,
        coreAreaMm2: Double = 12.0,
        supplyVoltageVolts: Double = 0.9,
        reversibleLogic: Boolean = false,
        radixBase: Int = 2, // 2 = binary, 3 = ternary (higher info density per wire: ln(3)/ln(2))
    ): ProcessorArchitectureResult {
        val t = temperatureKelvin.coerceAtLeast(0.01)
        val landauerJ = if (reversibleLogic) 0.0 else BOLTZMANN_J_K * t * kotlin.math.ln(radixBase.coerceAtLeast(2).toDouble())

        // Variable-length instruction decoding (e.g. 1..15 bytes in x86) requires parallel prefix decoders + uop cache
        val span = variableLengthInstructionSpanBytes.coerceAtLeast(1)
        val decoderOverhead = 1.0 + 0.14 * (span - 1).toDouble()

        // More architectural registers reduce load/store memory spill traffic (~1 / sqrt(regs / 16))
        val regTrafficFactor = kotlin.math.sqrt(16.0 / architecturalRegisterCount.coerceAtLeast(4).toDouble()).coerceIn(0.4, 2.0)
        val amat = l1LatencyCycles + l1MissRate.coerceIn(0.0, 1.0) *
            (l2LatencyCycles + l2MissRate.coerceIn(0.0, 1.0) * dramLatencyCycles)

        val stages = pipelineStages.coerceAtLeast(1)
        val branchPenalty = branchFraction.coerceIn(0.0, 0.5) * branchMispredictRate.coerceIn(0.0, 1.0) * stages
        val memStallCycles = 0.25 * regTrafficFactor * (amat - l1LatencyCycles).coerceAtLeast(0.0) * 0.15
        val baseCpi = (1.0 / (kotlin.math.sqrt(coreAreaMm2.coerceAtLeast(0.5)) / 2.0)).coerceIn(0.25, 2.5)
        val effectiveCpi = baseCpi + branchPenalty + memStallCycles

        val radixDensityBonus = kotlin.math.ln(radixBase.coerceAtLeast(2).toDouble()) / kotlin.math.ln(2.0)
        val ipc = (1.0 / effectiveCpi) * radixDensityBonus
        val throughputGops = clockFrequencyGHz.coerceAtLeast(0.001) * ipc

        // Pollack's Rule: useful perf ~ sqrt(A), while switching power ~ A * decoderOverhead * V^2 * f
        val pollackIdx = kotlin.math.sqrt(coreAreaMm2.coerceAtLeast(0.1)) / decoderOverhead
        val revPowerScale = if (reversibleLogic) 0.15 else 1.0
        val powerWatts = (0.35 * coreAreaMm2.coerceAtLeast(0.1) * decoderOverhead *
            supplyVoltageVolts.coerceAtLeast(0.2).pow(2.0) * clockFrequencyGHz.coerceAtLeast(0.001) * revPowerScale)
            .coerceAtLeast(1.0e-6)

        return ProcessorArchitectureResult(
            landauerMinBitEnergyJoules = landauerJ,
            decoderAreaOverheadFactor = decoderOverhead,
            effectiveCpi = effectiveCpi,
            amatCycles = amat,
            pollackPerformanceIndex = pollackIdx,
            estimatedThroughputGops = throughputGops,
            dynamicPowerWatts = powerWatts,
            gopsPerWatt = throughputGops / powerWatts,
        )
    }

    /**
     * Gate Electrostatic Control (Planar MOSFET -> FinFET -> GAA Nanosheet) & Chiplet/CoWoS Yield Physics:
     * - Natural screening length lambda_nat = sqrt((eps_Si / (N_gate_sides * eps_ox)) * t_Si * t_ox)
     *   (N_gate_sides = 1 planar, 3 FinFET, 4 Gate-All-Around nanosheet).
     *   Short-channel DIBL / subthreshold leakage blows up unless L_gate >= 4 * lambda_nat!
     * - Splitting a large monolithic area A into M chiplets on a 2.5D silicon interposer (CoWoS)
     *   boosts known-good-die yield from exp(-D0*A) to exp(-D0*A/M) * Y_interposer.
     */
    @JvmStatic
    fun evaluateTransistorGateElectrostaticsAndChiplets(
        gateLengthNm: Double,
        channelThicknessNm: Double,
        equivalentOxideThicknessNm: Double,
        gateWrappedSides: Int, // 1 = Planar, 3 = FinFET, 4 = GAA Nanosheet
        totalSiliconAreaCm2: Double,
        chipletCountM: Int,
        defectDensityPerCm2: Double,
        interposerAssemblyYield: Double = 0.94,
        epsSiOverEpsOx: Double = 3.0, // Si (11.7) / SiO2 (3.9) ≈ 3.0
    ): TransistorAndChipletResult {
        val sides = gateWrappedSides.coerceIn(1, 4)
        val lambdaNat = kotlin.math.sqrt((epsSiOverEpsOx / sides.toDouble()) *
            channelThicknessNm.coerceAtLeast(0.5) * equivalentOxideThicknessNm.coerceAtLeast(0.3))
        val ratio = gateLengthNm.coerceAtLeast(1.0) / lambdaNat.coerceAtLeast(0.1)
        // Ideal room-temp Boltzmann subthreshold swing = 60 mV/dec; degrades sharply when L_gate < 4 * lambda_nat
        val ssMvPerDec = 60.0 * (1.0 + 1.8 * exp(-0.45 * ratio))
        val diblSevere = ratio < 3.5

        val d0 = defectDensityPerCm2.coerceAtLeast(0.0)
        val a = totalSiliconAreaCm2.coerceAtLeast(0.01)
        val m = chipletCountM.coerceAtLeast(1)
        val monoYield = exp(-d0 * a)
        val chipletYield = exp(-d0 * (a / m.toDouble())) * (if (m > 1) interposerAssemblyYield.coerceIn(0.5, 1.0) else 1.0)
        val advantage = chipletYield / monoYield.coerceAtLeast(1.0e-12)

        return TransistorAndChipletResult(
            naturalScreeningLengthNm = lambdaNat,
            subthresholdSwingMvPerDec = ssMvPerDec,
            shortChannelDiblSevere = diblSevere,
            monolithicDieYield = monoYield,
            chipletEffectiveYield = chipletYield,
            chipletYieldAdvantageFactor = advantage,
        )
    }

    /**
     * EUV Lithography Thermal Expansion Overlay Error & Laser-Produced Plasma (LPP) Wafer Power:
     * - Wafer thermal expansion shift: delta_x = alpha_CTE * L_wafer * delta_T
     *   (e.g. 0.01 K drift on 300 mm Si with alpha = 2.6e-6 /K -> 7.8 nm error > 2 nm overlay budget!).
     * - LPP droplet EUV source power at wafer: P_wafer = f_droplet * E_pulse * eta_CE * R_Bragg^N_mirrors
     *   (explains why 10 Bragg mirrors at 70% reflectivity pass only ~2.8% of the 13.5 nm plasma power!).
     */
    @JvmStatic
    fun evaluateLithographyThermalOverlayAndLpp(
        waferDiameterMeters: Double,
        substrateCtePerKelvin: Double,
        temperatureDriftKelvin: Double,
        overlayBudgetNm: Double,
        dropletFrequencyHz: Double = 50_000.0,
        laserPulseEnergyJoules: Double = 0.5,
        inBandConversionEfficiency: Double = 0.04,
        mirrorReflectivity: Double = 0.70,
        mirrorCount: Int = 10,
    ): Pair<Double, Double> {
        val overlayErrorNm = waferDiameterMeters.coerceAtLeast(0.001) *
            substrateCtePerKelvin.coerceAtLeast(0.0) *
            kotlin.math.abs(temperatureDriftKelvin) * 1.0e9
        val pSourceWatts = dropletFrequencyHz.coerceAtLeast(0.0) *
            laserPulseEnergyJoules.coerceAtLeast(0.0) *
            inBandConversionEfficiency.coerceIn(0.0, 1.0)
        val pWaferWatts = pSourceWatts * mirrorReflectivity.coerceIn(0.0, 1.0).pow(mirrorCount.coerceAtLeast(0).toDouble())
        return Pair(overlayErrorNm, pWaferWatts)
    }
}
