package io.github.antonovichkorp.chemmod.gas;

import io.github.antonovichkorp.chemmod.content.GasMaskItem;
import io.github.antonovichkorp.chemmod.core.gas.GasExposure;
import io.github.antonovichkorp.chemmod.core.gas.GasToxicity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies exposure effects from the gas field to living entities.
 *
 * <p>Uses the core {@link GasExposure} model which evaluates mechanisms structurally:
 * acid gases with moisture, carbon monoxide binding, oxidisers, and oxygen displacement.
 * Effects are time-integrated (chronic dose) and acute (IDLH).
 * <p>A worn {@link GasMaskItem} with a valid {@link RespiratorFilterItem} cartridge reduces
 * inhalation exposure for species the filter can absorb (per {@link GasScrubberRule}).
 */
public final class GasExposureEffects {
    /** One gas field step per second of game time (matches GasFieldTicker). */
    private static final int TICKS_PER_STEP = 20;
    private static final double STEP_SECONDS = TICKS_PER_STEP / 20.0;

    /** Per-entity chronic dose accumulation (ppm × minutes). Key = entity UUID + species. */
    private static final Map<String, Map<String, Double>> CHRONIC_DOSE = new ConcurrentHashMap<>();

    public static void applyExposure(LivingEntity entity, WorldGasField gas, BlockPos pos) {
        Map<String, Double> composition = gas.atmosphereCompositionAt(pos);
        if (composition.isEmpty()) {
            return;
        }

        String entityKey = entity.getUUID().toString();
        Map<String, Double> entityDose = CHRONIC_DOSE.computeIfAbsent(entityKey, k -> new ConcurrentHashMap<>());

        var result = GasExposure.INSTANCE.evaluate(composition, STEP_SECONDS, entityDose);
        var exposures = result.getFirst();
        var updatedDose = result.getSecond();

        // Update stored chronic dose
        updatedDose.forEach(entityDose::put);

        // Check for gas mask with filter
        var maskStack = GasMaskItem.getWornMask(entity);

        for (GasExposure.ExposureResult exposure : exposures) {
            String species = exposure.getSpecies();
            boolean filtered = false;

            if (!maskStack.isEmpty() && GasMaskItem.canProtectAgainst(maskStack, species)) {
                // Filter can absorb this species - consume filter capacity proportional to inhaled amount
                // Inhaled moles per step = concentration (mole fraction) * tidal volume (~0.5 L) * breaths per step
                // Simplified: consume micromoles proportional to ppm * stepSeconds
                double ppm = exposure.getConcentrationPpm();
                double inhaledMicromoles = ppm * STEP_SECONDS * 0.5 * 12.0 / 60.0; // ~0.5L * 12 breaths/min
                double inhaledMoles = inhaledMicromoles * 1.0e-6;
                filtered = GasMaskItem.tryConsumeFilter(maskStack, inhaledMoles);
            }

            if (!filtered) {
                applyMechanismEffect(entity, exposure);
            }
        }
    }

    private static void applyMechanismEffect(LivingEntity entity, GasExposure.ExposureResult exposure) {
        if (exposure.getSeverity() == 0) return;

        String mechanism = exposure.getMechanism().name();
        int severity = exposure.getSeverity();

        // Damage from datapack config
        double dps = GasExposureConfig.getInstance().getDamagePerSecond(mechanism, severity);
        if (dps > 0.0) {
            // Scale to half-hearts per step
            float damage = (float) (dps * STEP_SECONDS * 2.0); // half-hearts
            entity.hurt(entity.damageSources().generic(), damage);
        }

        // Potion effects from datapack config
        String effectTypeStr = GasExposureConfig.getInstance().getEffectType(mechanism, severity);
        if (!"none".equals(effectTypeStr)) {
            int duration = TICKS_PER_STEP * 2; // 2 seconds, refreshed each step
            int amplifier = GasExposureConfig.getInstance().getEffectAmplifier(mechanism, severity);
            Holder<MobEffect> effect = switch (effectTypeStr) {
                case "weakness" -> MobEffects.WEAKNESS;
                case "wither" -> MobEffects.WITHER;
                case "poison" -> MobEffects.POISON;
                default -> null;
            };
            if (effect != null) {
                entity.addEffect(new MobEffectInstance(effect, duration, amplifier));
            }
        }
    }

    /** Clear chronic dose for an entity (e.g. on death, dimension change). */
    public static void clearDose(LivingEntity entity) {
        CHRONIC_DOSE.remove(entity.getUUID().toString());
    }

    private GasExposureEffects() {}
}
