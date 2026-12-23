package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.ElementTable
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw

/** Physical material of a chemical vessel / container. */
enum class VesselMaterial {
    BOROSILICATE_GLASS,
    QUARTZ,
    CARBON_STEEL,
    STAINLESS_STEEL,
    PTFE_FLUOROPOLYMER,
    PLATINUM,
}

enum class CompatibilitySeverity {
    COMPATIBLE,
    SLOW_ATTACK,
    SEVERE_CORROSION,
}

data class VesselCompatibilityResult(
    val vessel: VesselMaterial,
    val severity: CompatibilitySeverity,
    /** Estimated seconds before vessel wall breaches under severe attack (null if compatible). */
    val breachSeconds: Double?,
    /** Gas evolved during vessel attack (e.g. SiF4 for HF in glass, H2 for HCl in steel), or null. */
    val evolvedGasSmiles: String?,
    val reactionEquation: String?,
    val reason: String,
)

/** Result of a brittle-fracture drop/impact check for a chemical vessel (Griffith/Hertz mechanics). */
data class VesselImpactResult(
    val vessel: VesselMaterial,
    val shatters: Boolean,
    val impactSpeedMPerS: Double,
    val criticalImpactSpeedMPerS: Double,
    val equivalentDropHeightMeters: Double,
    val criticalDropHeightMeters: Double,
)

/**
 * First-principles vessel-substance compatibility engine (ZERO substance tables).
 *
 * Computes whether a substance attacks its container strictly from vessel chemistry
 * (SiO2 silicate network, Fe metallic E° < 0, inert C-F PTFE, noble Pt) and molecular graph:
 *  - HF / F2 etch SiO2 glass (`SiO2 + 4 HF -> SiF4↑ + 2 H2O`) -> severe breach!
 *  - Hot concentrated strong bases (NaOH/KOH, T >= 340 K) slowly leach silicate glass.
 *  - Strong acids corrode carbon steel (`Fe + 2 H+ -> Fe2+ + H2↑`) because E°(Fe) < 0.
 *  - PTFE and Platinum resist HF, strong acids, and strong bases.
 */
object VesselMaterialCompatibilityEngine {

    @JvmStatic
    @JvmOverloads
    fun evaluate(
        vessel: VesselMaterial,
        molecule: Molecule,
        temperatureKelvin: Double = 298.15,
    ): VesselCompatibilityResult {
        val g = molecule.graph
        val atoms = g.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()
        val ab = AcidBaseEngine.classify(molecule)

        val isHydrofluoric = (symbols - "H") == setOf("F") && atoms.size == 1 && (g.implicitHydrogens(atoms[0].id) + atoms[0].explicitHydrogens) == 1
        val isFluorineGas = symbols == setOf("F") && atoms.size == 2
        val isFluoroSuperacid = symbols.contains("F") && ab.character == AcidBaseCharacter.STRONG_ACID

        when (vessel) {
            VesselMaterial.BOROSILICATE_GLASS, VesselMaterial.QUARTZ -> {
                if (isHydrofluoric || isFluorineGas || isFluoroSuperacid) {
                    val eq = when {
                        isFluorineGas -> "SiO2 + 2 F2 -> SiF4↑ + O2↑"
                        isHydrofluoric -> "SiO2 + 4 HF -> SiF4↑ + 2 H2O"
                        else -> "SiO2 + 4 HF(superacid) -> SiF4↑ + 2 H2O"
                    }
                    val reason = when {
                        isFluorineGas -> "Elemental fluorine gas (F2) oxidizes silicate glass, displacing O2 and forming volatile SiF4!"
                        else -> "Hydrofluoric acid / fluoride attacks the Si-O silicate network of glass, forming volatile SiF4 and breaching the vessel!"
                    }
                    return VesselCompatibilityResult(
                        vessel = vessel,
                        severity = CompatibilitySeverity.SEVERE_CORROSION,
                        breachSeconds = if (isFluorineGas) 3.0 else 6.0,
                        evolvedGasSmiles = "F[Si](F)(F)F", // SiF4↑
                        reactionEquation = eq,
                        reason = reason,
                    )
                }
                if (ab.character == AcidBaseCharacter.STRONG_BASE && temperatureKelvin >= 340.0) {
                    return VesselCompatibilityResult(
                        vessel = vessel,
                        severity = CompatibilitySeverity.SLOW_ATTACK,
                        breachSeconds = 120.0,
                        evolvedGasSmiles = null,
                        reactionEquation = "SiO2 + 2 OH- -> SiO3^2- + H2O",
                        reason = "Hot strong alkali slowly leaches silicate glass",
                    )
                }
            }
            VesselMaterial.CARBON_STEEL -> {
                val fe = ElementTable.default().require("Fe")
                val eFe = PeriodicLaw.estimatedReductionPotentialVolts(fe) ?: -0.44
                if (eFe < 0.0 && (ab.character == AcidBaseCharacter.STRONG_ACID || isHydrofluoric || isFluorineGas)) {
                    return VesselCompatibilityResult(
                        vessel = vessel,
                        severity = CompatibilitySeverity.SEVERE_CORROSION,
                        breachSeconds = 10.0,
                        evolvedGasSmiles = "[H][H]",
                        reactionEquation = "Fe + 2 H+ -> Fe2+ + H2↑",
                        reason = "Acid corrodes carbon steel (E°(Fe) < 0), evolving H2 gas and eating through the wall",
                    )
                }
            }
            VesselMaterial.STAINLESS_STEEL -> {
                if (isHydrofluoric || isFluorineGas || (symbols.contains("Cl") && ab.character == AcidBaseCharacter.STRONG_ACID)) {
                    return VesselCompatibilityResult(
                        vessel = vessel,
                        severity = CompatibilitySeverity.SLOW_ATTACK,
                        breachSeconds = 60.0,
                        evolvedGasSmiles = "[H][H]",
                        reactionEquation = "Cr2O3/Fe + HCl/HF -> pitting corrosion + H2↑",
                        reason = "Halide ions break down the Cr2O3 passive film on stainless steel",
                    )
                }
            }
            VesselMaterial.PTFE_FLUOROPOLYMER, VesselMaterial.PLATINUM -> {
                // Chemically inert to HF, mineral acids, and alkalis (only molten alkali metals attack PTFE)
                if (vessel == VesselMaterial.PTFE_FLUOROPOLYMER &&
                    atoms.size == 1 &&
                    PeriodicLaw.family(atoms[0].element) == io.github.antonovichkorp.chemmod.core.periodic.ElementFamily.ALKALI_METAL &&
                    temperatureKelvin >= 370.0
                ) {
                    return VesselCompatibilityResult(
                        vessel = vessel,
                        severity = CompatibilitySeverity.SLOW_ATTACK,
                        breachSeconds = 45.0,
                        evolvedGasSmiles = null,
                        reactionEquation = "(-CF2-)n + 2n M -> n C + 2n MF",
                        reason = "Molten alkali metal defluorinates PTFE",
                    )
                }
            }
        }

        return VesselCompatibilityResult(
            vessel = vessel,
            severity = CompatibilitySeverity.COMPATIBLE,
            breachSeconds = null,
            evolvedGasSmiles = null,
            reactionEquation = null,
            reason = "Vessel material is chemically compatible",
        )
    }

    /**
     * First-principles brittle-fracture drop/impact check (Griffith/Hertz contact stress):
     * - Brittle silicate vessels (borosilicate glass, fused quartz) shatter when impact speed onto
     *   a surface of stiffness [surfaceHardnessFactor] (0.15 = water/wool, 0.45 = dirt/wood, 1.0 = stone/metal)
     *   exceeds the fracture threshold scaling with sqrt(wallThicknessMm) and K_Ic.
     * - Ductile/polymeric vessels (steel, platinum, PTFE) deform elastically/plastically and never shatter on drop.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateImpactShatter(
        vessel: VesselMaterial,
        impactSpeedMPerS: Double,
        surfaceHardnessFactor: Double = 1.0,
        wallThicknessMm: Double = 1.5,
    ): VesselImpactResult {
        val v = impactSpeedMPerS.coerceAtLeast(0.0)
        val g = 9.80665
        val eqHeight = (v * v) / (2.0 * g)
        val hardness = surfaceHardnessFactor.coerceIn(0.10, 1.25)
        val thicknessScale = kotlin.math.sqrt((wallThicknessMm.coerceAtLeast(0.3)) / 1.5)

        val baseCriticalSpeed = when (vessel) {
            VesselMaterial.BOROSILICATE_GLASS -> 4.8 // ~1.17 m onto stone for 1.5 mm lab glass
            VesselMaterial.QUARTZ -> 6.5 // ~2.15 m onto stone (higher K_Ic & strength)
            VesselMaterial.PTFE_FLUOROPOLYMER,
            VesselMaterial.CARBON_STEEL,
            VesselMaterial.STAINLESS_STEEL,
            VesselMaterial.PLATINUM -> Double.POSITIVE_INFINITY
        }

        val vCrit = if (baseCriticalSpeed.isFinite()) {
            (baseCriticalSpeed * thicknessScale) / hardness
        } else {
            Double.POSITIVE_INFINITY
        }
        val hCrit = if (vCrit.isFinite()) (vCrit * vCrit) / (2.0 * g) else Double.POSITIVE_INFINITY

        return VesselImpactResult(
            vessel = vessel,
            shatters = v >= vCrit,
            impactSpeedMPerS = v,
            criticalImpactSpeedMPerS = vCrit,
            equivalentDropHeightMeters = eqHeight,
            criticalDropHeightMeters = hCrit,
        )
    }
}
