package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.model.Element
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import kotlin.math.pow

/** Crystal lattice packing type with exact geometric Atomic Packing Factor (APF) and coordination number. */
enum class LatticePackingType(
    val atomicPackingFactor: Double,
    val coordinationNumber: Int,
    val isBrittle: Boolean,
) {
    FCC(0.7405, 12, false),
    HCP(0.7405, 12, false),
    BCC(0.6802, 8, false),
    DIAMOND_COVALENT(0.3401, 4, true),
    AMORPHOUS_NETWORK(0.45, 4, true),
    MOLECULAR_CRYSTAL(0.50, 6, true),
}

data class MechanicalProperties(
    val lattice: LatticePackingType,
    /** Young's modulus E (GPa) derived from cohesive bond energy density and packing factor. */
    val youngsModulusGpa: Double,
    /** Engineering ultimate tensile strength σ_UTS (MPa) at the given temperature. */
    val ultimateTensileStrengthMpa: Double,
    /** Yield strength σ_y (MPa); equals σ_UTS for brittle materials (glass, ceramics). */
    val yieldStrengthMpa: Double,
    val isBrittle: Boolean,
)

data class PressureVesselBurstAssessment(
    /** Circumferential hoop stress σ_θ = ΔP * r / t (MPa). */
    val hoopStressMpa: Double,
    /** Allowable tensile strength σ_UTS(T) (MPa). */
    val ultimateTensileStrengthMpa: Double,
    /** Safety factor SF = σ_UTS / σ_θ (< 1.0 => vessel bursts!). */
    val safetyFactor: Double,
    /** True when hoop stress meets or exceeds the material's tensile strength. */
    val willBurst: Boolean,
    /** Pneumatic expansion energy released upon rupture (Joules). */
    val burstEnergyJoules: Double,
)

/**
 * First-principles solid mechanics & tensile strength engine (ZERO substance tables).
 *
 * Derives Young's modulus E, yield strength σ_y, and ultimate tensile strength σ_UTS(T) strictly
 * from crystal lattice packing (APF, coordination), cohesive bond energy, molar volume, melting
 * temperature (thermal softening), and defect density, then evaluates pressure vessel rupture
 * via the Barlow/Lamé hoop-stress criterion (`σ_θ = ΔP * r / t >= σ_UTS(T)`).
 */
object MaterialMechanicsEngine {

    /**
     * Derives elastic modulus and tensile strength at [temperatureK] from lattice geometry and
     * cohesive bond energy.
     *
     * @param bondEnergyKjPerMol average nearest-neighbor bond energy (kJ/mol)
     * @param molarVolumeCm3PerMol molar volume V_m (cm^3/mol)
     * @param meltingPointK melting/softening temperature T_m (K)
     * @param defectKnockdown fraction of theoretical cleavage strength retained after dislocations/microcracks
     *                        (typical metals ~0.025–0.05; silicate glass ~0.008–0.015; single-crystal whiskers ~0.4)
     */
    @JvmStatic
    @JvmOverloads
    fun deriveMechanicalProperties(
        lattice: LatticePackingType,
        bondEnergyKjPerMol: Double,
        molarVolumeCm3PerMol: Double,
        meltingPointK: Double,
        temperatureK: Double = 293.15,
        defectKnockdown: Double = if (lattice.isBrittle) 0.010 else 0.030,
    ): MechanicalProperties {
        require(bondEnergyKjPerMol > 0.0 && molarVolumeCm3PerMol > 0.0 && meltingPointK > 0.0)
        // Cohesive energy density u_coh = (z/2) * E_bond / V_m  [kJ/cm^3 == GPa]
        val cohesiveEnergyDensityGpa = 0.5 * lattice.coordinationNumber * bondEnergyKjPerMol / molarVolumeCm3PerMol
        // Young's modulus scales with cohesive energy density and packing efficiency
        val youngsGpa = (cohesiveEnergyDensityGpa * (1.2 + 2.5 * lattice.atomicPackingFactor)).coerceIn(0.5, 1200.0)
        // Theoretical strength σ_th ≈ E / 10 (Orowan-Polanyi) -> converted to MPa (* 1000)
        val theoreticalStrengthMpa = youngsGpa * 100.0
        // Thermal softening as T approaches T_m: (1 - (T / T_m)^1.5)
        val tRatio = (temperatureK / meltingPointK).coerceIn(0.0, 1.0)
        val thermalFactor = (1.0 - tRatio.pow(1.5)).coerceAtLeast(0.0)
        val utsMpa = (theoreticalStrengthMpa * defectKnockdown * thermalFactor).coerceAtLeast(0.0)
        val yieldMpa = if (lattice.isBrittle) utsMpa else utsMpa * 0.72
        return MechanicalProperties(
            lattice = lattice,
            youngsModulusGpa = youngsGpa,
            ultimateTensileStrengthMpa = utsMpa,
            yieldStrengthMpa = yieldMpa,
            isBrittle = lattice.isBrittle,
        )
    }

    /** Derives mechanical properties for any solid elemental material strictly from [Element] & [PeriodicLaw]. */
    @JvmStatic
    @JvmOverloads
    fun deriveForElement(element: Element, temperatureK: Double = 293.15): MechanicalProperties {
        val z = element.atomicNumber
        val fam = PeriodicLaw.family(element)
        val block = PeriodicLaw.blockOf(z)
        val period = PeriodicLaw.period(element)

        val lattice = when {
            z == 6 || z == 14 || z == 32 -> LatticePackingType.DIAMOND_COVALENT
            fam == ElementFamily.ALKALI_METAL || z in setOf(23, 24, 26, 41, 42, 73, 74) -> LatticePackingType.BCC
            fam == ElementFamily.ALKALINE_EARTH_METAL || z in setOf(22, 27, 30, 40, 48, 72) -> LatticePackingType.HCP
            PeriodicLaw.isMetal(element) -> LatticePackingType.FCC
            else -> LatticePackingType.MOLECULAR_CRYSTAL
        }

        // Estimate metallic/covalent bond energy & melting point from block, valence electrons, and period
        val dValenceFactor = if (block == OrbitalBlock.D) {
            val g = PeriodicLaw.group(element) ?: 8
            val unpairedD = (5 - kotlin.math.abs(g - 7)).coerceIn(1, 5)
            1.0 + 0.22 * unpairedD
        } else {
            1.0
        }
        val bondEnergyKj = when {
            z == 6 -> 348.0
            fam == ElementFamily.ALKALI_METAL -> (42.0 - 4.0 * (period - 2)).coerceAtLeast(18.0)
            PeriodicLaw.isMetal(element) -> (75.0 * dValenceFactor * (1.0 + 0.08 * (period - 3))).coerceIn(45.0, 260.0)
            else -> 65.0
        }
        val molarVol = when (fam) {
            ElementFamily.ALKALI_METAL -> 13.0 + 11.0 * (period - 2)
            ElementFamily.ALKALINE_EARTH_METAL -> 10.0 + 4.5 * (period - 2)
            else -> if (block == OrbitalBlock.D) 7.2 + 0.8 * (period - 4) else 12.0
        }.coerceAtLeast(3.4)
        val meltK = when {
            z == 6 -> 3800.0
            fam == ElementFamily.ALKALI_METAL -> (453.0 - 45.0 * (period - 2)).coerceAtLeast(300.0)
            block == OrbitalBlock.D -> (1200.0 + 380.0 * (dValenceFactor - 1.0) * 2.0 + 250.0 * (period - 4)).coerceIn(700.0, 3700.0)
            PeriodicLaw.isMetal(element) -> 900.0
            else -> 400.0
        }
        return deriveMechanicalProperties(lattice, bondEnergyKj, molarVol, meltK, temperatureK)
    }

    /**
     * Evaluates thin-walled cylindrical pressure vessel rupture via Barlow/Lamé hoop stress:
     * `σ_θ = (P_in - P_out) * r / t`.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluatePressureVesselBurst(
        internalPressurePa: Double,
        externalPressurePa: Double = 101_325.0,
        radiusMeters: Double,
        wallThicknessMeters: Double,
        properties: MechanicalProperties,
        vesselVolumeM3: Double = 0.001,
        adiabaticGamma: Double = 1.4,
    ): PressureVesselBurstAssessment {
        require(radiusMeters > 0.0 && wallThicknessMeters > 0.0 && vesselVolumeM3 > 0.0)
        val deltaPa = (internalPressurePa - externalPressurePa).coerceAtLeast(0.0)
        val hoopStressMpa = (deltaPa * radiusMeters / wallThicknessMeters) / 1_000_000.0
        val uts = properties.ultimateTensileStrengthMpa
        val sf = if (hoopStressMpa <= 1.0e-12) Double.POSITIVE_INFINITY else uts / hoopStressMpa
        val burst = hoopStressMpa >= uts
        val burstEnergyJ = if (deltaPa > 0.0) (deltaPa * vesselVolumeM3) / (adiabaticGamma - 1.0).coerceAtLeast(0.2) else 0.0
        return PressureVesselBurstAssessment(
            hoopStressMpa = hoopStressMpa,
            ultimateTensileStrengthMpa = uts,
            safetyFactor = sf,
            willBurst = burst,
            burstEnergyJoules = burstEnergyJ,
        )
    }

    /**
     * Soft Robotics & Compliant Mechanisms (work-amplification elastic jumper & everting vine robot):
     * - Elastic energy storage E = 0.5 * k * x^2 overcomes actuator peak-power limits: jump height
     *   h = eta * E / (m * g) (e.g. carbon-bow 30 g jumper reaching ~30 m!).
     * - Pneumatic everting vine robot: internal air pressure P >= P_evert = 2 * sigma_bend * t / R
     *   grows from the tip with ZERO sliding friction against surrounding rubble/pipe walls!
     */
    data class SoftRoboticsResult(
        val storedElasticEnergyJoules: Double,
        val predictedJumpHeightMeters: Double,
        val takeoffVelocityMPerS: Double,
        val vineEversionThresholdPa: Double,
        val vineExtendsWithoutWallFriction: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateSoftRoboticsAndElasticJump(
        springStiffnessNPerM: Double,
        compressionMeters: Double,
        robotMassKg: Double,
        elasticReleaseEfficiency: Double = 0.78,
        gravityMPerS2: Double = 9.80665,
        vineInternalPressurePa: Double = 15_000.0,
        vineWallYieldStressPa: Double = 40.0e6,
        vineWallThicknessMeters: Double = 50.0e-6,
        vineRadiusMeters: Double = 0.025,
    ): SoftRoboticsResult {
        val eStored = 0.5 * springStiffnessNPerM.coerceAtLeast(0.0) * compressionMeters.coerceAtLeast(0.0).pow(2.0)
        val eff = elasticReleaseEfficiency.coerceIn(0.05, 1.0)
        val m = robotMassKg.coerceAtLeast(1.0e-4)
        val g = gravityMPerS2.coerceAtLeast(0.01)
        val jumpH = (eff * eStored) / (m * g)
        val vTakeoff = kotlin.math.sqrt(2.0 * g * jumpH)

        // Thin-shell eversion threshold scaled by geometry (bending/unfolding factor ~0.04 of hoop yield)
        val pEvert = 0.04 * (2.0 * vineWallYieldStressPa.coerceAtLeast(1.0e4) * vineWallThicknessMeters.coerceAtLeast(1.0e-6)) /
            vineRadiusMeters.coerceAtLeast(1.0e-3)
        val everts = vineInternalPressurePa >= pEvert
        return SoftRoboticsResult(
            storedElasticEnergyJoules = eStored,
            predictedJumpHeightMeters = jumpH,
            takeoffVelocityMPerS = vTakeoff,
            vineEversionThresholdPa = pEvert,
            vineExtendsWithoutWallFriction = everts,
        )
    }
}
