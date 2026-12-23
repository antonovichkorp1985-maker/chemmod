package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Anatomical severity of a musculoskeletal injury. */
enum class LimbInjuryGrade {
    HEALTHY,
    SPRAINED,   // Ligament/tendon strain: painful, moderate penalty, heals steadily with rest
    FRACTURED,  // Cortical bone fracture: severe penalty, high pain on load, requires immobilization/rest
}

data class FallTraumaResult(
    val impactVelocityMps: Double,
    val peakImpactForceNewtons: Double,
    val legInjury: LimbInjuryGrade,
    val spineInjury: LimbInjuryGrade,
)

data class NeuromuscularSpasmState(
    /** High-frequency hand tremor amplitude in degrees (0 = steady, up to ~2.5°). */
    val handTremorDegrees: Double,
    /** Involuntary opisthotonus spinal backward-arching angle in degrees (0 = neutral, up to ~24°). */
    val spinalArchDegrees: Double,
    /** True during an active painful tetanic spasm wave. */
    val activeSpasm: Boolean,
    /** Movement speed multiplier from rigidity/spasms (0.35..1.0). */
    val rigiditySpeedMultiplier: Double,
)

/**
 * First-principles Musculoskeletal Biomechanics, Bone Fracture, and Neuromuscular Spasm engine.
 *
 * Models:
 *  - Fall & blunt-impact bone stress: F_peak = m_total * v_impact / Δt_stop, compared against
 *    human tibia/femur (~4–6 kN) and lumbar spine (~7–9 kN) thresholds modulated by bone mineral
 *    density (Vitamin D / Ca diet score -> rickets lowers fracture threshold by up to 40%);
 *  - Upper-limb (arm/wrist) sprain & fracture from blunt/blast/defensive impacts;
 *  - Clostridial neurotoxin (tetanus) & severe spinal trauma neuromuscular symptoms:
 *    hand tremor (aim instability) and opisthotonus (involuntary backward spinal arching).
 */
object TraumaAndBiomechanicsEngine {

    /**
     * Evaluates leg & spinal injury from a vertical fall of [fallDistanceMeters] while carrying [totalMassKg]
     * (body ~75 kg + inventory load) with [vitaminDLevel] (0..1 bone density factor).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateFallImpact(
        fallDistanceMeters: Double,
        totalMassKg: Double = 75.0,
        vitaminDLevel: Double = 0.8,
        stoppingTimeSeconds: Double = 0.08,
    ): FallTraumaResult {
        if (fallDistanceMeters <= 2.2) {
            return FallTraumaResult(0.0, 0.0, LimbInjuryGrade.HEALTHY, LimbInjuryGrade.HEALTHY)
        }
        val v = sqrt(2.0 * 9.80665 * fallDistanceMeters)
        val dt = max(0.03, stoppingTimeSeconds)
        val peakForceN = max(40.0, totalMassKg) * v / dt

        // Rickets / low Vitamin D reduces cortical bone strength down to 60%
        val boneStrengthFactor = (0.60 + 0.40 * vitaminDLevel.coerceIn(0.0, 1.0))
        val legSprainThresholdN = 6_200.0 * boneStrengthFactor
        val legFractureThresholdN = 10_500.0 * boneStrengthFactor
        val spineSprainThresholdN = 13_500.0 * boneStrengthFactor
        val spineFractureThresholdN = 18_500.0 * boneStrengthFactor

        val leg = when {
            peakForceN >= legFractureThresholdN -> LimbInjuryGrade.FRACTURED
            peakForceN >= legSprainThresholdN -> LimbInjuryGrade.SPRAINED
            else -> LimbInjuryGrade.HEALTHY
        }
        val spine = when {
            peakForceN >= spineFractureThresholdN -> LimbInjuryGrade.FRACTURED
            peakForceN >= spineSprainThresholdN -> LimbInjuryGrade.SPRAINED
            else -> LimbInjuryGrade.HEALTHY
        }
        return FallTraumaResult(v, peakForceN, leg, spine)
    }

    /** Evaluates arm/wrist sprain or fracture from a heavy blunt/explosion hit of [damagePoints]. */
    @JvmStatic
    @JvmOverloads
    fun evaluateArmImpact(damagePoints: Double, vitaminDLevel: Double = 0.8): LimbInjuryGrade {
        val boneStrengthFactor = (0.60 + 0.40 * vitaminDLevel.coerceIn(0.0, 1.0))
        val sprainThreshold = 7.0 * boneStrengthFactor
        val fractureThreshold = 13.0 * boneStrengthFactor
        return when {
            damagePoints >= fractureThreshold -> LimbInjuryGrade.FRACTURED
            damagePoints >= sprainThreshold -> LimbInjuryGrade.SPRAINED
            else -> LimbInjuryGrade.HEALTHY
        }
    }

    /**
     * Evaluates neuromuscular hand tremor & opisthotonus spinal arching from active spore neurotoxin
     * load ([tetanusLoad] 0..1), spinal injury, arm injury, and rhythmic spasm phase ([timeSeconds]).
     */
    @JvmStatic
    fun evaluateNeuromuscularState(
        tetanusLoad: Double,
        spineInjury: LimbInjuryGrade,
        armInjury: LimbInjuryGrade,
        timeSeconds: Double,
    ): NeuromuscularSpasmState {
        val tox = tetanusLoad.coerceIn(0.0, 1.0)
        // Tetanus symptoms emerge once neurotoxin load crosses incubation (> 0.25)
        val neuroSeverity = ((tox - 0.25) / 0.75).coerceIn(0.0, 1.0)
        // Periodic opisthotonus spasm waves every ~18 seconds when neuroSeverity > 0.15
        val cycle = kotlin.math.sin(timeSeconds * (2.0 * Math.PI / 18.0))
        val spasmActive = neuroSeverity > 0.15 && cycle > 0.55

        val armTremor = when (armInjury) {
            LimbInjuryGrade.FRACTURED -> 1.15
            LimbInjuryGrade.SPRAINED -> 0.45
            LimbInjuryGrade.HEALTHY -> 0.0
        }
        val toxinTremor = neuroSeverity * (if (spasmActive) 2.2 else 1.1)
        val totalTremor = min(2.8, armTremor + toxinTremor)

        val spineBaseArch = when (spineInjury) {
            LimbInjuryGrade.FRACTURED -> 10.0
            LimbInjuryGrade.SPRAINED -> 4.0
            LimbInjuryGrade.HEALTHY -> 0.0
        }
        val opisthotonusArch = neuroSeverity * (if (spasmActive) 22.0 else 6.0)
        val totalArch = min(26.0, spineBaseArch + opisthotonusArch)

        val speedMult = (1.0 - neuroSeverity * (if (spasmActive) 0.50 else 0.25) -
            (if (spineInjury == LimbInjuryGrade.FRACTURED) 0.35 else if (spineInjury == LimbInjuryGrade.SPRAINED) 0.12 else 0.0))
            .coerceIn(0.25, 1.0)

        return NeuromuscularSpasmState(
            handTremorDegrees = totalTremor,
            spinalArchDegrees = totalArch,
            activeSpasm = spasmActive,
            rigiditySpeedMultiplier = speedMult,
        )
    }

    /**
     * Hydrostatic Blood & CSF Fluid Shift across Gravity Regimes (0g Microgravity SANS -> 1g -> High-G G-LOC):
     * - Hydrostatic column delta_P = rho * g * h (heart-to-head h ~ 0.35 m, rho ~ 1060 kg/m^3).
     * - At 0g (microgravity): hydrostatic gradient vanishes -> cephalad fluid shift raises intracranial
     *   pressure (ICP) -> Spaceflight Associated Neuro-ocular Syndrome (SANS, globe flattening / hyperopia).
     * - At high +Gz (>= 5g): blood drains from brain -> retinal gray-out / G-LOC blackout!
     */
    data class GravityFluidShiftResult(
        val intracranialPressureMmHg: Double,
        val sansVisionRisk: Boolean,
        val highGBlackoutRisk: Boolean,
    )

    @JvmStatic
    fun evaluateGravityFluidShiftAndIcp(effectiveGravityG: Double): GravityFluidShiftResult {
        val g = effectiveGravityG.coerceAtLeast(0.0)
        // Normal upright 1g ICP ~ 10 mmHg; at 0g cephalad shift raises ICP toward ~20-24 mmHg (SANS)
        val deltaMmHg = (1.0 - g) * 12.0
        val icp = (10.0 + deltaMmHg).coerceIn(0.0, 35.0)
        return GravityFluidShiftResult(
            intracranialPressureMmHg = icp,
            sansVisionRisk = g < 0.25 && icp >= 18.0,
            highGBlackoutRisk = g >= 5.0,
        )
    }
}
