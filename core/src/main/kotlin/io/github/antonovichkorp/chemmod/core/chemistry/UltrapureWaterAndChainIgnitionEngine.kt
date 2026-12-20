package io.github.antonovichkorp.chemmod.core.chemistry

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sqrt

data class UltrapureWaterResult(
    val resistivityMOhmCm: Double,
    val conductivityMicroSPerCm: Double,
    val equilibriumPhWithAirCo2: Double,
    val nernstLeachingPotentialShiftVolts: Double,
    val aggressivelyLeachesMetals: Boolean,
    val debyeLengthNm: Double,
    val colloidsCoagulate: Boolean,
)

data class ChainIgnitionPeninsulaResult(
    val regime: String,
    val firstLimitPa: Double,
    val secondLimitPa: Double,
    val thirdLimitPa: Double,
    val netBranchingFactorPhi: Double,
    val chemiluminescenceIntensity: Double,
)

/**
 * First-principles Ultrapure Water (UPW) Electrochemistry, Electric Double Layer / DLVO Colloidal Stability,
 * and Semenov–Hinshelwood Branched-Chain Ignition Peninsula & Chemiluminescence engine.
 *
 * ZERO substance tables:
 * - UPW: water autoprotolysis (18.2 MOhm*cm at 25 °C), Nernst ion-hunger driving metal dissolution
 *   when [M^n+] -> 0, rapid atmospheric CO2 acidification to pH ~5.6, and Debye screening length.
 * - Semenov peninsula: 1st wall-termination limit, 2nd three-body volume-termination limit,
 *   3rd thermal explosion limit — unified law for white phosphorus cold glow, H2+O2 explosions,
 *   and cool flames.
 */
object UltrapureWaterAndChainIgnitionEngine {

    const val R_GAS = 8.314462618
    const val FARADAY_C_MOL = 96_485.33212

    /**
     * Evaluates ultrapure water (UPW) resistivity, Nernst metal-leaching thermodynamic driving shift,
     * atmospheric CO2 absorption pH drop, and Debye–Hückel electric double-layer screening length.
     */
    @JvmStatic
    fun evaluateUltrapureWater(
        ionicStrengthMolPerL: Double,
        metalIonConcentrationMolPerL: Double,
        metalChargeN: Int = 2,
        exposedToAirCo2Ppm: Double = 420.0,
        temperatureKelvin: Double = 298.15,
    ): UltrapureWaterResult {
        val t = temperatureKelvin.coerceAtLeast(273.15)
        val iMol = ionicStrengthMolPerL.coerceAtLeast(0.0)

        // Intrinsic water autoprotolysis at 25 °C: [H+] = [OH-] = 1e-7 M -> conductivity = 0.0549 uS/cm (18.2 MOhm*cm)
        val kwScale = exp((55_800.0 / R_GAS) * (1.0 / 298.15 - 1.0 / t))
        val intrinsicCondMicroS = 0.0549 * sqrt(kwScale)
        // Added electrolyte ionic molar conductivity (~120 S*cm^2/mol = 1.2e8 uS/cm per M)
        val totalCondMicroS = intrinsicCondMicroS + iMol * 1.2e8
        val resistivityMOhmCm = (1.0 / totalCondMicroS).coerceAtLeast(1.0e-6)

        // Atmospheric CO2 dissolution: H2CO3* (Ka1 = 4.45e-7, Henry KH = 3.4e-2 M/atm)
        val pCo2Atm = (exposedToAirCo2Ppm.coerceAtLeast(0.0) * 1.0e-6)
        val hFromCo2 = sqrt(4.45e-7 * 3.4e-2 * pCo2Atm)
        val hTotal = maxOf(1.0e-7 * sqrt(kwScale), hFromCo2)
        val phAir = (-log10(hTotal)).coerceIn(3.5, 7.5)

        // Nernst shift: E = E0 + (RT / nF) * ln([M^n+]) -> strongly negative at [M^n+] -> 0 ("ion hunger")
        val cMetal = metalIonConcentrationMolPerL.coerceAtLeast(1.0e-15)
        val nernstShift = (R_GAS * t / (metalChargeN.coerceAtLeast(1) * FARADAY_C_MOL)) * ln(cMetal)
        val aggressive = resistivityMOhmCm >= 5.0 && nernstShift <= -0.25

        // Debye screening length in water at 25 °C: kappa^-1 ≈ 0.304 / sqrt(I_eff) nm
        val iEff = maxOf(iMol, 1.0e-7)
        val debyeNm = (0.304 / sqrt(iEff)).coerceAtMost(1_000.0)
        // DLVO: when Debye length shrinks below ~3 nm (high salt), van der Waals dominates -> coagulation
        val coagulates = debyeNm <= 3.0

        return UltrapureWaterResult(
            resistivityMOhmCm = resistivityMOhmCm,
            conductivityMicroSPerCm = totalCondMicroS,
            equilibriumPhWithAirCo2 = phAir,
            nernstLeachingPotentialShiftVolts = nernstShift,
            aggressivelyLeachesMetals = aggressive,
            debyeLengthNm = debyeNm,
            colloidsCoagulate = coagulates,
        )
    }

    /**
     * Semenov–Hinshelwood branched-chain ignition peninsula & gas-phase chemiluminescence:
     * Net branching factor phi = f(P, T) - g_wall(P, d) - g_volume(P^2).
     * - Below 1st limit (low P): wall termination dominates -> dark/slow.
     * - Between 1st and 2nd limit: branched chain active -> chemiluminescent glow (e.g. P4 + O2)
     *   or chain explosion!
     * - Between 2nd and 3rd limit: three-body volume termination (R + O2 + M -> RO2 + M) quenches glow!
     * - Above 3rd limit: thermal explosion.
     */
    @JvmStatic
    fun evaluateChainIgnitionPeninsula(
        oxygenPartialPressurePa: Double,
        temperatureKelvin: Double,
        vesselDiameterMeters: Double = 0.1,
        branchingActivationEnergyJPerMol: Double = 35_000.0,
        referenceFirstLimitPaAt300K: Double = 5.0,
        referenceSecondLimitPaAt300K: Double = 60_000.0,
        referenceThirdLimitPaAt300K: Double = 300_000.0,
    ): ChainIgnitionPeninsulaResult {
        val p = oxygenPartialPressurePa.coerceAtLeast(0.0)
        val t = temperatureKelvin.coerceAtLeast(150.0)
        val d = vesselDiameterMeters.coerceAtLeast(0.002)

        // Arrhenius scaling of branching rate with temperature
        val arrhenius = exp((branchingActivationEnergyJPerMol / R_GAS) * (1.0 / 300.0 - 1.0 / t))
        // 1st limit scales inversely with vessel diameter (smaller vessel -> faster wall quenching -> higher P1)
        val p1 = (referenceFirstLimitPaAt300K * (0.1 / d) / arrhenius.coerceAtLeast(1.0e-3)).coerceAtLeast(0.1)
        // 2nd limit rises with temperature (branching beats 3-body quenching)
        val p2 = (referenceSecondLimitPaAt300K * arrhenius).coerceAtLeast(p1 * 1.5)
        // 3rd (thermal) limit drops with temperature
        val p3 = (referenceThirdLimitPaAt300K / sqrt(arrhenius.coerceAtLeast(1.0e-3))).coerceAtLeast(p2 * 1.2)

        val (regime, phi, glow) = when {
            p < p1 -> Triple("BELOW_FIRST_LIMIT_WALL_QUENCHED", -1.0 * (1.0 - p / p1), 0.0)
            p <= p2 -> {
                val norm = ((p - p1) / (p2 - p1)).coerceIn(0.0, 1.0)
                // Peak chemiluminescence / branching inside the peninsula
                val bell = 4.0 * norm * (1.0 - norm)
                Triple("BRANCHED_CHAIN_PENINSULA", bell, bell)
            }
            p < p3 -> Triple("ABOVE_SECOND_LIMIT_VOLUME_QUENCHED", -0.5, 0.02)
            else -> Triple("THIRD_LIMIT_THERMAL_EXPLOSION", 2.0, 1.0)
        }

        return ChainIgnitionPeninsulaResult(
            regime = regime,
            firstLimitPa = p1,
            secondLimitPa = p2,
            thirdLimitPa = p3,
            netBranchingFactorPhi = phi,
            chemiluminescenceIntensity = glow,
        )
    }
}
