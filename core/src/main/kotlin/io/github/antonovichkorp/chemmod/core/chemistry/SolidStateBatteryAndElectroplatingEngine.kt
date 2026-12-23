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

data class IntercalationResult(
    val equilibriumPotentialVolts: Double,
    val stagingPhase: String,
    val expandedInterlayerSpacingNm: Double,
    val cAxisExpansionFraction: Double,
    val vdwGalleryOpeningWorkJPerM2: Double,
    val diffusionTimeSeconds: Double,
    val maxSafeCRatePerHour: Double,
    val surfaceOccupancyFraction: Double,
    val metalPlatingRisk: Boolean,
    val solventCoIntercalationExfoliation: Boolean,
)

/**
 * Goodenough electrolyte stability window (HOMO/LUMO vs electrode potentials), Faraday specific
 * energy density (Wh/kg & Wh/L), and cathode over-delithiation O2-release stability assessment.
 */
data class BatteryCellDesignResult(
    val openCircuitVoltageVolts: Double,
    val electrolyteWindowVolts: Double,
    val requiresAnodeSeiPassivation: Boolean,
    val requiresCathodeCeiPassivation: Boolean,
    val electrolyteGasDecomposition: Boolean,
    val anodeGravimetricCapacityMahPerG: Double,
    val cathodeGravimetricCapacityMahPerG: Double,
    val cellSpecificEnergyWhPerKg: Double,
    val cellVolumetricEnergyWhPerL: Double,
    val cathodeOxygenReleaseRisk: Boolean,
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

    /**
     * First-principles Electrochemical Ion Intercalation into van der Waals layered host crystals
     * (e.g., Li+ in graphite Li_xC_6, Li+ in layered transition-metal oxides, Na+/K+ in layered hosts).
     * ZERO substance tables — driven purely by ion geometry, van der Waals gap adhesion,
     * Frumkin/Nernst thermodynamics, Daumas–Hérold staging, and Fickian solid-state diffusion.
     */
    @JvmStatic
    fun evaluateIntercalation(
        occupancyFractionX: Double,
        standardPotentialVolts: Double,
        interactionParameterJPerMol: Double = -12_000.0,
        temperatureKelvin: Double = 298.15,
        ionValenceZ: Int = 1,
        hostInterlayerSpacingNm: Double = 0.335,
        guestIonDiameterNm: Double = 0.152,
        vdwInterlayerAdhesionJPerM2: Double = 0.32,
        particleRadiusMicrons: Double = 10.0,
        solidDiffusivityCm2PerSec: Double = 1.0e-10,
        cRatePerHour: Double = 1.0,
        seiPassivated: Boolean = true,
        solvatedIonDiameterNm: Double = 0.70,
    ): IntercalationResult {
        val t = temperatureKelvin.coerceAtLeast(150.0)
        val z = ionValenceZ.coerceAtLeast(1)
        val x = occupancyFractionX.coerceIn(1.0e-4, 1.0 - 1.0e-4)
        val d0 = hostInterlayerSpacingNm.coerceAtLeast(0.15)

        // Daumas–Hérold staging order in van der Waals galleries
        val stage = when {
            x < 0.08 -> "STAGE_IV_DILUTE"
            x < 0.25 -> "STAGE_III"
            x < 0.55 -> "STAGE_II"
            else -> "STAGE_I_FULL"
        }

        // Van der Waals gallery clearance (~35% of equilibrium spacing between pi-clouds)
        val effGuestNm = if (seiPassivated) guestIonDiameterNm.coerceAtLeast(0.05) else solvatedIonDiameterNm.coerceAtLeast(guestIonDiameterNm)
        val vdwClearanceNm = 0.35 * d0
        val maxDilationNm = (effGuestNm - vdwClearanceNm).coerceAtLeast(0.0)
        val expandedNm = d0 + x * maxDilationNm
        val strain = (expandedNm - d0) / d0

        // Work per unit area done against interlayer van der Waals adhesion to open gallery from d0 to expandedNm
        val vdwWork = vdwInterlayerAdhesionJPerM2.coerceAtLeast(0.0) * (1.0 - (d0 / expandedNm).pow(2.0))
        // Excessive interlayer strain (>45%) or solvent co-intercalation without SEI cleaves/exfoliates the host
        val exfoliates = !seiPassivated && strain > 0.45

        // Frumkin / Nernst intercalation isotherm:
        // E(x) = E0 - (RT / zF) * ln(x / (1 - x)) - (g_int / zF) * (x - 0.5)
        // When g_int < -4*R*T (strong attractive phase separation), Maxwell tie-line flattens the two-phase plateau.
        val eEq = if (interactionParameterJPerMol < -4.0 * R_GAS * t && x in 0.10..0.90) {
            standardPotentialVolts
        } else {
            standardPotentialVolts -
                (R_GAS * t / (z * FARADAY_C_MOL)) * kotlin.math.ln(x / (1.0 - x)) -
                (interactionParameterJPerMol / (z * FARADAY_C_MOL)) * (x - 0.5)
        }

        // Solid-state Fickian diffusion time tau_D = L^2 / D_s vs charging time t_charge = 3600 / C-rate
        val lCm = particleRadiusMicrons.coerceAtLeast(0.05) * 1.0e-4
        val dS = solidDiffusivityCm2PerSec.coerceAtLeast(1.0e-15)
        val tauD = (lCm * lCm) / dS
        val maxSafeC = (3_600.0 / tauD).coerceIn(0.01, 1_000.0)
        val tCharge = 3_600.0 / cRatePerHour.coerceAtLeast(0.01)
        val diffRatio = tauD / tCharge
        val xSurf = (x + 0.35 * diffRatio).coerceAtMost(1.0)

        // When fast charging saturates the particle surface (x_surf -> 1) on a low-potential anode, metal plates out
        val platingRisk = (xSurf >= 0.99 || diffRatio > 1.0) && standardPotentialVolts < 0.35

        return IntercalationResult(
            equilibriumPotentialVolts = eEq,
            stagingPhase = stage,
            expandedInterlayerSpacingNm = expandedNm,
            cAxisExpansionFraction = strain,
            vdwGalleryOpeningWorkJPerM2 = vdwWork,
            diffusionTimeSeconds = tauD,
            maxSafeCRatePerHour = maxSafeC,
            surfaceOccupancyFraction = xSurf,
            metalPlatingRisk = platingRisk,
            solventCoIntercalationExfoliation = exfoliates,
        )
    }

    /**
     * Goodenough electrolyte electrochemical stability window + Faraday specific energy density +
     * cathode over-delithiation lattice oxygen release (ZERO substance tables):
     * - Water window = 1.23 V -> high-voltage cells (>1.5 V) decompose water into H2/O2 gas!
     * - Organic carbonates (~0.8..4.3 V) operate with 0.1 V graphite ONLY because a passivating SEI forms.
     * - Faraday specific capacity Q = n * F / (3.6 * M) [mAh/g]; cell energy density Wh/kg & Wh/L.
     * - Layered oxides release lattice O2 when delithiated past the O 2p / M 3d band-overlap limit;
     *   covalent polyanion hosts (e.g. PO4^3- inductive effect) suppress O2 release.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateCellWindowAndEnergyDensity(
        anodePotentialVoltsVsRef: Double,
        cathodePotentialVoltsVsRef: Double,
        electrolyteLumoReductionVoltsVsRef: Double,
        electrolyteHomoOxidationVoltsVsRef: Double,
        electrolyteFormsPassivatingSei: Boolean,
        anodeMolarMassGPerMol: Double,
        anodeUsableElectrons: Double,
        anodeDensityGPerCm3: Double,
        cathodeMolarMassGPerMol: Double,
        cathodeUsableElectrons: Double,
        cathodeDensityGPerCm3: Double,
        cathodeDelithiationFraction: Double = 0.5,
        cathodeOxygenBandOverlapThreshold: Double = 0.55,
        inactiveMassFraction: Double = 0.35,
    ): BatteryCellDesignResult {
        val voc = (cathodePotentialVoltsVsRef - anodePotentialVoltsVsRef).coerceAtLeast(0.0)
        val windowV = (electrolyteHomoOxidationVoltsVsRef - electrolyteLumoReductionVoltsVsRef).coerceAtLeast(0.0)
        val needsSei = anodePotentialVoltsVsRef < electrolyteLumoReductionVoltsVsRef
        val needsCei = cathodePotentialVoltsVsRef > electrolyteHomoOxidationVoltsVsRef
        // Without a passivating SEI (e.g. aqueous electrolyte), exceeding the window evolves H2/O2 gas!
        val gasDecomp = (needsSei && !electrolyteFormsPassivatingSei) || (cathodePotentialVoltsVsRef > electrolyteHomoOxidationVoltsVsRef + 0.35)

        val qAnode = (anodeUsableElectrons.coerceAtLeast(0.01) * FARADAY_C_MOL) / (3.6 * anodeMolarMassGPerMol.coerceAtLeast(1.0))
        val qCathode = (cathodeUsableElectrons.coerceAtLeast(0.01) * FARADAY_C_MOL) / (3.6 * cathodeMolarMassGPerMol.coerceAtLeast(1.0))
        val activeMassFrac = (1.0 - inactiveMassFraction.coerceIn(0.05, 0.85))
        // Matched full-cell capacity: 1 / Q_active = 1 / Q_anode + 1 / Q_cathode
        val qCellMahPerG = activeMassFrac / (1.0 / qAnode + 1.0 / qCathode)
        val avgDensity = 0.5 * (anodeDensityGPerCm3.coerceAtLeast(0.2) + cathodeDensityGPerCm3.coerceAtLeast(0.2))
        val whPerKg = qCellMahPerG * voc
        val whPerL = whPerKg * avgDensity
        val o2Release = cathodeDelithiationFraction > cathodeOxygenBandOverlapThreshold

        return BatteryCellDesignResult(
            openCircuitVoltageVolts = voc,
            electrolyteWindowVolts = windowV,
            requiresAnodeSeiPassivation = needsSei,
            requiresCathodeCeiPassivation = needsCei,
            electrolyteGasDecomposition = gasDecomp,
            anodeGravimetricCapacityMahPerG = qAnode,
            cathodeGravimetricCapacityMahPerG = qCathode,
            cellSpecificEnergyWhPerKg = whPerKg,
            cellVolumetricEnergyWhPerL = whPerL,
            cathodeOxygenReleaseRisk = o2Release,
        )
    }
}
