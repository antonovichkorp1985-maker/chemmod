package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.core.electrical.SparkIgnitionEvaluator;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.gas.VolumetricGasCloud;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Electric shock and spark physics.
 *
 * Handles:
 * - Electric shock damage to entities based on current, voltage, and duration
 * - Spark generation from short circuits and arcing
 * - Ignition of gas clouds via WorldGasField.igniteVolumetricCloud
 * - No redstone: pure electrodynamics and thermodynamics
 */
public class ElectricShockSpark {

    /** Minimum current (A) for perceptible shock. */
    public static final double THRESHOLD_PERCEPTIBLE_A = 0.001; // 1 mA

    /** Minimum current (A) for painful shock. */
    public static final double THRESHOLD_PAINFUL_A = 0.01; // 10 mA

    /** Minimum current (A) for muscular contraction (can't let go). */
    public static final double THRESHOLD_CONTRACTION_A = 0.015; // 15 mA

    /** Minimum current (A) for ventricular fibrillation risk (AC, 1s). */
    public static final double THRESHOLD_FIBRILLATION_A = 0.1; // 100 mA

    /** Minimum current (A) for severe burns. */
    public static final double THRESHOLD_BURNS_A = 1.0; // 1 A

    /** Human body resistance (ohm) — dry skin, hand-to-hand. */
    public static final double BODY_RESISTANCE_DRY_OHM = 100_000.0;

    /** Human body resistance (ohm) — wet skin, hand-to-hand. */
    public static final double BODY_RESISTANCE_WET_OHM = 1_000.0;

    /** Human body resistance (ohm) — internal (hand-to-foot, wet). */
    public static final double BODY_RESISTANCE_INTERNAL_OHM = 300.0;

    /** Damage per joule of energy deposited in body. */
    private static final double DAMAGE_PER_JOULE = 0.5;

    /** Maximum search radius for gas clouds around spark (metres). */
    private static final double CLOUD_SEARCH_RADIUS = 3.0;

    /**
     * Calculate current through a body given voltage and resistance (Ohm's law).
     */
    public static double currentThroughBody(double voltageVolts, double bodyResistanceOhm) {
        if (bodyResistanceOhm <= 0.0) return Double.MAX_VALUE;
        return voltageVolts / bodyResistanceOhm;
    }

    /**
     * Calculate energy deposited in body (J) = I^2 * R_body * t.
     */
    public static double energyDeposited(double currentAmps, double bodyResistanceOhm, double durationSeconds) {
        return currentAmps * currentAmps * bodyResistanceOhm * durationSeconds;
    }

    /**
     * Determine shock severity from current (A).
     */
    public static ShockSeverity shockSeverity(double currentAmps) {
        double absCurrent = Math.abs(currentAmps);
        if (absCurrent >= THRESHOLD_FIBRILLATION_A) return ShockSeverity.FIBRILLATION;
        if (absCurrent >= THRESHOLD_BURNS_A) return ShockSeverity.SEVERE_BURNS;
        if (absCurrent >= THRESHOLD_CONTRACTION_A) return ShockSeverity.MUSCULAR_CONTRACTION;
        if (absCurrent >= THRESHOLD_PAINFUL_A) return ShockSeverity.PAINFUL;
        if (absCurrent >= THRESHOLD_PERCEPTIBLE_A) return ShockSeverity.PERCEPTIBLE;
        return ShockSeverity.NONE;
    }

    /**
     * Apply electric shock damage to an entity.
     *
     * @param entity the entity to shock
     * @param voltageVolts voltage across the entity
     * @param durationSeconds duration of contact
     * @param wet whether the entity is wet (reduces body resistance)
     * @return true if damage was applied
     */
    public static boolean applyShock(LivingEntity entity, double voltageVolts, double durationSeconds, boolean wet) {
        if (entity.level().isClientSide()) return false;

        double bodyResistance = wet ? BODY_RESISTANCE_WET_OHM : BODY_RESISTANCE_DRY_OHM;
        double current = currentThroughBody(voltageVolts, bodyResistance);
        ShockSeverity severity = shockSeverity(current);

        if (severity == ShockSeverity.NONE) return false;

        double energyJoules = energyDeposited(current, bodyResistance, durationSeconds);
        float damage = (float) (energyJoules * DAMAGE_PER_JOULE);

        // Scale damage by severity
        damage *= severity.damageMultiplier();

        // Apply damage via generic magic damage (bypasses armor)
        DamageSource source = entity.level().damageSources().magic();
        entity.hurt(source, damage);

        // Apply knockback for strong shocks
        if (severity == ShockSeverity.MUSCULAR_CONTRACTION ||
            severity == ShockSeverity.FIBRILLATION ||
            severity == ShockSeverity.SEVERE_BURNS) {
            Vec3 away = entity.position().subtract(new Vec3(entity.getX(), entity.getY(), entity.getZ())).normalize();
            entity.push(away.x * 0.5, 0.2, away.z * 0.5);
        }

        return true;
    }

    /**
     * Apply shock to all entities in a radius around a position.
     */
    public static int shockEntitiesInRadius(Level level, BlockPos pos, double voltageVolts, double durationSeconds, double radius, boolean wet) {
        if (level.isClientSide()) return 0;

        AABB box = new AABB(pos).inflate(radius);
        List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class, box);
        int affected = 0;

        for (LivingEntity entity : entities) {
            if (applyShock(entity, voltageVolts, durationSeconds, wet)) {
                affected++;
            }
        }
        return affected;
    }

    /**
     * Generate a spark at a position with given energy.
     * Attempts to ignite nearby gas clouds via WorldGasField.igniteVolumetricCloud.
     *
     * @param level the world level
     * @param pos position of the spark
     * @param voltageVolts voltage of the spark source
     * @param currentAmps current of the spark source
     * @param durationSeconds duration of the spark
     * @return true if any gas cloud was ignited
     */
    public static boolean generateSpark(Level level, BlockPos pos, double voltageVolts, double currentAmps, double durationSeconds) {
        if (level.isClientSide()) return false;
        if (!(level instanceof ServerLevel serverLevel)) return false;

        // Calculate spark energy: E = V * I * t (power * time)
        double sparkEnergyJoules = voltageVolts * currentAmps * durationSeconds;

        // Get WorldGasField to check for ignitable clouds
        WorldGasField gasField = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
        if (gasField == null) return false;

        // Search for volumetric gas clouds in radius
        List<VolumetricGasCloud> clouds = gasField.getCloudsInRadius(
            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, CLOUD_SEARCH_RADIUS);
        boolean anyIgnited = false;

        for (VolumetricGasCloud cloud : clouds) {
            // Evaluate ignition using SparkIgnitionEvaluator
            var cellContents = gasField.molecularContentsIn(gasField.cellOf(pos));
            var result = SparkIgnitionEvaluator.INSTANCE.evaluate(sparkEnergyJoules, cellContents);

            if (result.component1()) {
                boolean ignited = gasField.igniteVolumetricCloud(pos, cloud);
                if (ignited) {
                    anyIgnited = true;
                    // Spark consumed the cloud, break
                    break;
                }
            }
        }

        // Even if no cloud ignited, spark may cause block damage or particle effects
        if (sparkEnergyJoules > 100.0) {
            // High energy spark - could damage blocks
            // TODO: block damage integration
        }

        return anyIgnited;
    }

    /**
     * Generate spark from short circuit between two terminals.
     */
    public static boolean generateShortCircuitSpark(Level level, BlockPos pos1, BlockPos pos2,
                                                     double voltageVolts, double currentAmps, double durationSeconds) {
        if (level.isClientSide()) return false;

        // Spark at midpoint
        BlockPos midPos = new BlockPos(
            (pos1.getX() + pos2.getX()) / 2,
            (pos1.getY() + pos2.getY()) / 2,
            (pos1.getZ() + pos2.getZ()) / 2
        );

        return generateSpark(level, midPos, voltageVolts, currentAmps, durationSeconds);
    }

    /**
     * Shock severity levels.
     */
    public enum ShockSeverity {
        NONE(0.0),
        PERCEPTIBLE(0.1),        // Tingling sensation
        PAINFUL(0.5),            // Pain, involuntary reaction
        MUSCULAR_CONTRACTION(1.0), // Can't let go, muscle lock
        FIBRILLATION(5.0),       // Heart fibrillation risk
        SEVERE_BURNS(10.0);      // Tissue damage, burns

        private final double damageMultiplier;

        ShockSeverity(double damageMultiplier) {
            this.damageMultiplier = damageMultiplier;
        }

        public double damageMultiplier() {
            return damageMultiplier;
        }
    }

    /**
     * Result of a shock evaluation.
     */
    public record ShockResult(
        double currentAmps,
        double energyJoules,
        ShockSeverity severity,
        float damage,
        boolean applied
    ) {}

    /**
     * Evaluate shock parameters without applying damage.
     */
    public static ShockResult evaluateShock(double voltageVolts, double bodyResistanceOhm, double durationSeconds) {
        double current = currentThroughBody(voltageVolts, bodyResistanceOhm);
        double energy = energyDeposited(current, bodyResistanceOhm, durationSeconds);
        ShockSeverity severity = shockSeverity(current);
        float damage = (float) (energy * DAMAGE_PER_JOULE * severity.damageMultiplier());
        return new ShockResult(current, energy, severity, damage, severity != ShockSeverity.NONE);
    }
}