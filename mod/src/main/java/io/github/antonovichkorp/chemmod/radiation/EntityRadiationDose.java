package io.github.antonovichkorp.chemmod.radiation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.GasMaskItem;
import io.github.antonovichkorp.chemmod.content.SurfaceContaminationContents;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationDoseModel;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationSicknessStage;
import io.github.antonovichkorp.chemmod.core.radiation.RadonEmanationModel;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Per-entity accumulated radiation dose and sickness state (plan 6.3).
 * Integrates external shielded field dose, carried contaminated items (6.7),
 * and airborne Rn-220 inhalation dose cut by a live gas-mask filter (4.2 + 6.5).
 */
public final class EntityRadiationDose {
    private double accumulatedMicrosievert;
    private double lastDoseRateMicrosievertPerHour;

    public static final Codec<EntityRadiationDose> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.DOUBLE.optionalFieldOf("accumulated_usv", 0.0).forGetter(EntityRadiationDose::accumulatedMicrosievert),
        Codec.DOUBLE.optionalFieldOf("last_rate_usv_h", 0.0).forGetter(EntityRadiationDose::lastDoseRateMicrosievertPerHour)
    ).apply(instance, EntityRadiationDose::new));

    public EntityRadiationDose() {
        this(0.0, 0.0);
    }

    public EntityRadiationDose(double accumulatedMicrosievert, double lastDoseRateMicrosievertPerHour) {
        this.accumulatedMicrosievert = Math.max(0.0, accumulatedMicrosievert);
        this.lastDoseRateMicrosievertPerHour = Math.max(0.0, lastDoseRateMicrosievertPerHour);
    }

    public double accumulatedMicrosievert() {
        return accumulatedMicrosievert;
    }

    public double lastDoseRateMicrosievertPerHour() {
        return lastDoseRateMicrosievertPerHour;
    }

    public RadiationSicknessStage stage() {
        return RadiationDoseModel.bundled().stageForDose(accumulatedMicrosievert);
    }

    public void reset() {
        this.accumulatedMicrosievert = 0.0;
        this.lastDoseRateMicrosievertPerHour = 0.0;
    }

    /**
     * Advances radiation exposure for [entity] over [elapsedSeconds] and applies
     * radiation sickness effects according to data-defined thresholds.
     */
    public double applyExposure(
        LivingEntity entity,
        WorldRadiationField radField,
        WorldGasField gasField,
        double elapsedSeconds
    ) {
        if (elapsedSeconds <= 0.0) return 0.0;
        RadiationDoseModel model = RadiationDoseModel.bundled();
        Level level = entity.level();

        // 1. External shielded field dose + carried contaminated item dose (6.7)
        double externalRate = radField.doseRateMicrosievertPerHourAt(level, entity.position());
        externalRate += carriedContaminationDoseRate(entity);

        // 2. Airborne radon inhalation dose (6.5) cut by gas mask filter (4.2)
        double radonMoles = gasField.molesAt(entity.blockPosition(), RadonEmanationModel.radonMolecule());
        double cellVol = WorldGasField.CELL_SIZE_METRES * WorldGasField.CELL_SIZE_METRES * WorldGasField.CELL_SIZE_METRES;
        double radonConc = radonMoles / cellVol;
        double inhalationRate = RadonEmanationModel.inhalationDoseRateMicrosievertPerHour(radonConc, model);

        boolean hasLiveFilter = false;
        if (inhalationRate > 0.0) {
            ItemStack mask = GasMaskItem.getWornMask(entity);
            if (!mask.isEmpty() && GasMaskItem.hasLiveFilter(mask)) {
                // Consume a small proportional molar amount from the respirator cartridge
                double filterConsumptionMoles = Math.max(1.0e-7, radonConc * 0.0005 * elapsedSeconds);
                hasLiveFilter = GasMaskItem.tryConsumeFilter(mask, filterConsumptionMoles);
            }
        }

        double effectiveInhalationRate = hasLiveFilter
            ? inhalationRate * (1.0 - model.getRespiratorInhalationProtection())
            : inhalationRate;
        this.lastDoseRateMicrosievertPerHour = externalRate + effectiveInhalationRate;

        double delta = model.doseIncrementMicrosievert(externalRate, inhalationRate, elapsedSeconds, hasLiveFilter);
        if (delta > 0.0) {
            this.accumulatedMicrosievert += delta;
        } else if (this.accumulatedMicrosievert > 0.0) {
            double recovery = model.getBiologicalRecoveryMicrosievertPerSecond() * elapsedSeconds;
            this.accumulatedMicrosievert = Math.max(0.0, this.accumulatedMicrosievert - recovery);
        }

        applySicknessEffects(entity, stage());
        return delta;
    }

    public static double carriedContaminationDoseRate(LivingEntity entity) {
        double total = 0.0;
        if (entity instanceof Player player) {
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack stack = player.getInventory().getItem(i);
                SurfaceContaminationContents contam = stack.get(ChemComponents.SURFACE_CONTAMINATION.get());
                if (contam != null && !contam.isClean()) {
                    total += contam.doseRateMicrosievertPerHour() * stack.getCount();
                }
            }
        } else {
            for (ItemStack stack : entity.getHandSlots()) {
                SurfaceContaminationContents contam = stack.get(ChemComponents.SURFACE_CONTAMINATION.get());
                if (contam != null && !contam.isClean()) {
                    total += contam.doseRateMicrosievertPerHour() * stack.getCount();
                }
            }
        }
        return total;
    }

    private static void applySicknessEffects(LivingEntity entity, RadiationSicknessStage stage) {
        switch (stage) {
            case NONE -> {}
            case MILD -> entity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 80, 0, true, false));
            case MODERATE -> {
                entity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, true, false));
                entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 0, true, false));
            }
            case SEVERE -> {
                entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 120, 1, true, false));
                entity.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 0, true, false));
            }
            case CRITICAL -> {
                entity.addEffect(new MobEffectInstance(MobEffects.WITHER, 100, 0, true, false));
                entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 120, 1, true, false));
            }
            case LETHAL -> {
                entity.addEffect(new MobEffectInstance(MobEffects.WITHER, 120, 2, true, false));
                entity.hurt(entity.damageSources().magic(), 4.0F);
            }
        }
    }
}
