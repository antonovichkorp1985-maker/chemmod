package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine
import kotlin.math.max
import kotlin.math.min

/** Medical burn / frostbite severity grade (I, II, or III degree tissue damage). */
enum class BurnDegree(val level: Int) {
    NONE(0),
    FIRST_DEGREE(1),   // Epidermal erythema / superficial frostnip
    SECOND_DEGREE(2),  // Dermal blistering / partial-thickness necrosis
    THIRD_DEGREE(3),   // Full-thickness tissue destruction / deep frostbite + infection risk
}

enum class ClothingMaterialKind {
    BARE_SKIN,      // 0.0 clo — regardless of Minecraft player skin!
    CLOTH_OR_WOOL,  // High thermal insulation, vulnerable to strong acids & flames
    LEATHER,        // Good thermal insulation & moderate splash protection, charred by H2SO4/HNO3
    METAL_ARMOR,    // Low thermal insulation (conducts cold/heat), corroded by strong acids
    SYNTHETIC_PPE,  // Chem-resistant polymer/hazmat
}

data class ThermoregulationStepResult(
    val nextCoreTempC: Double,
    val skinTempC: Double,
    val effectiveClo: Double,
    val isBareSkin: Boolean,
    val hypothermiaStage: Int, // 0 = normal, 1 = mild shivering, 2 = moderate, 3 = severe
    val frostbiteDegree: BurnDegree,
    val heatStrokeRisk: Boolean,
)

data class ChemicalExposureBurnResult(
    val corrosivityIndex: Double,    // 0..1 derived from pKa/pKb/oxidizer graph
    val clothingDamagePoints: Int,   // Durability chewed through jacket/armor
    val penetratedClothing: Boolean, // True if bare skin or acid burned through fabric
    val skinBurnDegree: BurnDegree,
)

/**
 * First-principles Human Thermoregulation, Thermal/Chemical/Frostbite Burns (I–III degree),
 * and Clothing/Armor Corrosion engine (ZERO substance or item tables).
 *
 * Key physical principles:
 *  - An unarmored player is physically BARE SKIN (0.0 clo), regardless of their visual MC skin.
 *  - Heat flux obeys Newton's law of cooling + wind chill + wetness multiplier (~4.5x in water/rain).
 *  - Corrosive molecules (strong acids/bases/halogens/peroxides detected from AcidBaseEngine & graph)
 *    chemically attack clothing/armor first (charring cloth/leather, corroding metal) before burning skin.
 */
object ThermoregulationAndBurnsEngine {

    /** Steps human core/skin temperature forward by [dtSeconds] and evaluates hypothermia & frostbite. */
    @JvmStatic
    @JvmOverloads
    fun stepThermoregulation(
        currentCoreTempC: Double,
        ambientTempC: Double,
        clothingClo: Double,
        isWet: Boolean = false,
        windSpeedMps: Double = 1.0,
        metabolicWatts: Double = 100.0, // ~80 W rest, ~250 W walking, ~500 W sprinting
        dtSeconds: Double = 1.0,
    ): ThermoregulationStepResult {
        val clo = max(0.0, clothingClo)
        val bare = clo < 0.05
        // Effective thermal resistance R_th (K*m^2/W): 1 clo = 0.155 K*m^2/W; wetness & wind collapse insulation
        val wetFactor = if (isWet) 0.25 else 1.0
        val windFactor = 1.0 / (1.0 + 0.12 * max(0.0, windSpeedMps))
        val rTotal = (0.08 + 0.155 * clo) * wetFactor * windFactor

        val bodyAreaM2 = 1.8
        val heatLossWatts = bodyAreaM2 * (currentCoreTempC - ambientTempC) / max(0.025, rTotal)

        // Autonomic shivering adds up to +180 W when core cools below 36.2 °C
        val shiverWatts = if (currentCoreTempC < 36.2) min(180.0, (36.2 - currentCoreTempC) * 90.0) else 0.0
        // Sweating/vasodilation removes up to 220 W when core rises above 37.2 °C
        val sweatWatts = if (currentCoreTempC > 37.2) min(220.0, (currentCoreTempC - 37.2) * 140.0) else 0.0

        val netWatts = metabolicWatts + shiverWatts - heatLossWatts - sweatWatts
        // Human body thermal capacity ~ 75 kg * 3470 J/(kg*K) ≈ 260,000 J/K (scaled 12x for MC gameplay pace)
        val dT = (netWatts * dtSeconds * 12.0) / 260_000.0
        val nextCore = (currentCoreTempC + dT).coerceIn(28.0, 42.5)

        // Skin temperature sits between core and ambient according to insulation ratio
        val insulFrac = (0.155 * clo * wetFactor) / max(0.03, rTotal)
        val skinTemp = ambientTempC + (nextCore - ambientTempC) * (0.28 + 0.62 * insulFrac.coerceIn(0.0, 1.0))

        val hypoStage = when {
            nextCore < 32.0 -> 3
            nextCore < 34.5 -> 2
            nextCore < 35.8 -> 1
            else -> 0
        }
        val frostbite = when {
            skinTemp < -14.0 || (skinTemp < -6.0 && bare) -> BurnDegree.THIRD_DEGREE
            skinTemp < -6.0 || (skinTemp < -2.0 && bare) -> BurnDegree.SECOND_DEGREE
            skinTemp < -0.5 -> BurnDegree.FIRST_DEGREE
            else -> BurnDegree.NONE
        }
        return ThermoregulationStepResult(
            nextCoreTempC = nextCore,
            skinTempC = skinTemp,
            effectiveClo = clo * wetFactor,
            isBareSkin = bare,
            hypothermiaStage = hypoStage,
            frostbiteDegree = frostbite,
            heatStrokeRisk = nextCore > 39.2,
        )
    }

    /** Evaluates thermal burn degree (I–III) from contact temperature [sourceTempC] & clothing barrier. */
    @JvmStatic
    @JvmOverloads
    fun evaluateThermalBurn(
        sourceTempC: Double,
        exposureSeconds: Double,
        clothingClo: Double = 0.0,
    ): BurnDegree {
        if (sourceTempC < 48.0 || exposureSeconds <= 0.0) return BurnDegree.NONE
        val barrier = 1.0 + clothingClo * 1.4
        val effectiveDose = ((sourceTempC - 45.0) * exposureSeconds) / barrier
        return when {
            effectiveDose >= 320.0 -> BurnDegree.THIRD_DEGREE
            effectiveDose >= 110.0 -> BurnDegree.SECOND_DEGREE
            effectiveDose >= 30.0 -> BurnDegree.FIRST_DEGREE
            else -> BurnDegree.NONE
        }
    }

    /**
     * Evaluates chemical burn degree (I–III) AND clothing/armor corrosion from any [molecule]
     * strictly via AcidBaseEngine & molecular graph structure (ZERO substance table!).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateChemicalBurnAndCorrosion(
        molecule: Molecule,
        molarExposure: Double,
        clothingKind: ClothingMaterialKind,
        clothingDurabilityRemaining: Int = 0,
    ): ChemicalExposureBurnResult {
        val profile = AcidBaseEngine.classify(molecule)
        val pka = profile.estimatedPka
        val pkb = profile.estimatedPkb
        val syms = molecule.graph.atoms.map { it.element.symbol }.toSet()

        val acidStrength = if (pka != null && pka < 4.5) ((4.5 - pka) / 7.5).coerceIn(0.0, 1.0) else 0.0
        val baseStrength = if (pkb != null && pkb < 4.5) ((4.5 - pkb) / 7.5).coerceIn(0.0, 1.0) else 0.0
        val halogenOxidizer = if (syms.any { it == "F" || it == "Cl" || it == "Br" } && syms.size <= 2) 0.85 else 0.0
        val hfPenetration = if ("F" in syms && "H" in syms && syms.size == 2) 0.95 else 0.0

        val corrosivity = maxOf(acidStrength, baseStrength, halogenOxidizer, hfPenetration)
        if (corrosivity < 0.15 || molarExposure <= 0.0) {
            return ChemicalExposureBurnResult(corrosivity, 0, false, BurnDegree.NONE)
        }

        // Material-specific chemical resistance (cloth/leather charred by acid; metal corroded by acid)
        val resistance = when (clothingKind) {
            ClothingMaterialKind.BARE_SKIN -> 0.0
            ClothingMaterialKind.CLOTH_OR_WOOL -> 0.25
            ClothingMaterialKind.LEATHER -> 0.45
            ClothingMaterialKind.METAL_ARMOR -> if (acidStrength > 0.35 || hfPenetration > 0.5) 0.35 else 0.75
            ClothingMaterialKind.SYNTHETIC_PPE -> 0.92
        }

        val rawDamage = corrosivity * min(3.0, molarExposure) * 18.0
        val armorDamage = if (clothingKind == ClothingMaterialKind.BARE_SKIN) 0
            else max(1, (rawDamage * (1.15 - resistance)).toInt())

        val penetrated = clothingKind == ClothingMaterialKind.BARE_SKIN
            || clothingDurabilityRemaining <= armorDamage
            || hfPenetration > 0.8
            || (corrosivity > 0.7 && resistance < 0.5)

        val skinSeverity = if (!penetrated) 0.0 else corrosivity * min(2.5, molarExposure) * (1.0 - resistance * 0.4)
        val burn = when {
            skinSeverity >= 1.1 -> BurnDegree.THIRD_DEGREE
            skinSeverity >= 0.5 -> BurnDegree.SECOND_DEGREE
            skinSeverity >= 0.18 -> BurnDegree.FIRST_DEGREE
            else -> BurnDegree.NONE
        }
        return ChemicalExposureBurnResult(corrosivity, armorDamage, penetrated, burn)
    }
}
