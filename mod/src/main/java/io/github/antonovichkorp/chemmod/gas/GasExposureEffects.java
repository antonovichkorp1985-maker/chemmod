package io.github.antonovichkorp.chemmod.gas;

import io.github.antonovichkorp.chemmod.content.GasMaskItem;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.GasAtmosphere;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasExposure;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.gas.GasOrganoleptics;
import io.github.antonovichkorp.chemmod.core.gas.GasToxicity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies exposure effects, toxidromes, delayed pulmonary edema, and diegetic organoleptic
 * sensations from the gas field to living entities (plan 4.1 & 4.2).
 *
 * <p>Uses the core {@link GasExposure} and {@link GasOrganoleptics} models derived strictly from
 * molecular structure and volatility. A worn {@link GasMaskItem} with a valid cartridge reduces
 * inhalation exposure for species the filter can absorb.
 */
public final class GasExposureEffects {
    /** One gas field step per second of game time (matches GasFieldTicker). */
    private static final int TICKS_PER_STEP = 20;
    private static final double STEP_SECONDS = TICKS_PER_STEP / 20.0;
    /** Minimum interval between repeated Action Bar sensory notices (ticks). */
    private static final long SENSATION_COOLDOWN_TICKS = 100L;

    /** Per-entity chronic dose accumulation (ppm × minutes). Key = entity UUID -> (species -> dose). */
    private static final Map<String, Map<String, Double>> CHRONIC_DOSE = new ConcurrentHashMap<>();
    /** Per-entity delayed pulmonary edema state (phosgene/NO2/perfluoroalkene class). */
    private static final Map<String, GasExposure.PulmonaryEdemaState> EDEMA_STATE = new ConcurrentHashMap<>();
    /** Last game-time tick when a sensory Action Bar hint was sent to a player. */
    private static final Map<String, Long> LAST_SENSATION_TICK = new ConcurrentHashMap<>();

    public static void applyExposure(LivingEntity entity, WorldGasField gas, BlockPos pos) {
        Map<String, Double> composition = gas.atmosphereCompositionAt(pos);
        String entityKey = entity.getUUID().toString();
        GasExposure.ExertionLevel exertion = assessExertion(entity);

        if (composition.isEmpty()) {
            advancePulmonaryEdema(entity, entityKey, 0.0, exertion);
            return;
        }

        Map<String, Double> entityDose = CHRONIC_DOSE.computeIfAbsent(entityKey, k -> new ConcurrentHashMap<>());
        List<GasExposure.ExposureResult> exposures = new ArrayList<>();

        // 1. Evaluate formula-level atmosphere composition (includes O2 displacement & legacy species)
        var formulaResult = GasExposure.INSTANCE.evaluate(composition, STEP_SECONDS, entityDose);
        exposures.addAll(formulaResult.getFirst());
        formulaResult.getSecond().forEach(entityDose::put);

        // 2. Evaluate graph-native molecular contents for toxidromes only visible from full structure
        // (e.g. organophosphates, acyl halides, polyfluoroalkenes, cyanides, volatile amines)
        GasCell cell = gas.cellOf(pos);
        List<GasMolecularAmount> molecularAmounts = gas.molecularContentsIn(cell);
        Map<Molecule, Double> moleculeMap = new LinkedHashMap<>();
        if (!molecularAmounts.isEmpty()) {
            double cellVolume = WorldGasField.CELL_SIZE_METRES * WorldGasField.CELL_SIZE_METRES * WorldGasField.CELL_SIZE_METRES;
            double backgroundMoles = GasAtmosphere.STANDARD_PRESSURE_PASCALS * cellVolume /
                (io.github.antonovichkorp.chemmod.core.gas.GasPhase.UNIVERSAL_GAS_CONSTANT * WorldGasField.AMBIENT_TEMPERATURE_KELVIN);
            double cellMolSum = molecularAmounts.stream().mapToDouble(GasMolecularAmount::getMoles).sum();
            double totalMoles = backgroundMoles + cellMolSum;
            for (GasMolecularAmount amount : molecularAmounts) {
                if (amount.getMoles() > 0.0) {
                    moleculeMap.put(amount.getMolecule(), amount.getMoles() / totalMoles);
                }
            }
            double o2Frac = composition.getOrDefault("O2", 0.2095);
            double h2oFrac = composition.getOrDefault("H2O", 0.0);
            var graphResult = GasExposure.INSTANCE.evaluateMolecules(
                moleculeMap, STEP_SECONDS, entityDose, o2Frac, h2oFrac);
            for (GasExposure.ExposureResult ge : graphResult.getFirst()) {
                boolean duplicate = exposures.stream().anyMatch(e ->
                    e.getMechanism() == ge.getMechanism() && e.getSpecies().equals(ge.getSpecies()));
                if (!duplicate) {
                    exposures.add(ge);
                }
            }
            graphResult.getSecond().forEach(entityDose::put);
        }

        // Check for gas mask with filter
        var maskStack = GasMaskItem.getWornMask(entity);
        boolean wearingLiveFilter = false;
        double inhaledPulmonotoxinPpm = 0.0;

        for (GasExposure.ExposureResult exposure : exposures) {
            String species = exposure.getSpecies();
            boolean filtered = false;

            if (!maskStack.isEmpty() && GasMaskItem.canProtectAgainst(maskStack, species)) {
                double ppm = exposure.getConcentrationPpm();
                double inhaledMicromoles = ppm * STEP_SECONDS * 0.5 * 12.0 / 60.0;
                double inhaledMoles = inhaledMicromoles * 1.0e-6;
                filtered = GasMaskItem.tryConsumeFilter(maskStack, inhaledMoles);
                if (filtered) {
                    wearingLiveFilter = true;
                }
            }

            if (!filtered) {
                if (exposure.getMechanism() == GasToxicity.Mechanism.DELAYED_PULMONARY_EDEMA) {
                    inhaledPulmonotoxinPpm += exposure.getConcentrationPpm();
                }
                applyMechanismEffect(entity, exposure);
            }
        }

        // Advance delayed pulmonary edema state even after leaving the contaminated room
        advancePulmonaryEdema(entity, entityKey, inhaledPulmonotoxinPpm, exertion);

        // Diegetic organoleptic sensations (blocked when wearing a working filter)
        if (!wearingLiveFilter && !moleculeMap.isEmpty() && entity instanceof ServerPlayer player) {
            applyOrganolepticSensations(player, entityKey, moleculeMap, WorldGasField.AMBIENT_TEMPERATURE_KELVIN);
        }
    }

    private static GasExposure.ExertionLevel assessExertion(LivingEntity entity) {
        if (entity.isSprinting() || !entity.onGround()) {
            return GasExposure.ExertionLevel.SPRINTING_OR_HEAVY_LOAD;
        }
        double horizontalSpeedSq = entity.getDeltaMovement().horizontalDistanceSqr();
        if (horizontalSpeedSq > 0.0025) {
            return GasExposure.ExertionLevel.WALKING;
        }
        return GasExposure.ExertionLevel.RESTING;
    }

    private static void advancePulmonaryEdema(
        LivingEntity entity,
        String entityKey,
        double inhaledPulmonotoxinPpm,
        GasExposure.ExertionLevel exertion
    ) {
        GasExposure.PulmonaryEdemaState current = EDEMA_STATE.get(entityKey);
        if (current == null && inhaledPulmonotoxinPpm <= 0.0) return;

        GasExposure.PulmonaryEdemaState base = current != null ? current : new GasExposure.PulmonaryEdemaState();
        GasExposure.PulmonaryEdemaState updated = base.advance(STEP_SECONDS, inhaledPulmonotoxinPpm, exertion);

        if (!updated.isTriggered() && !updated.getHemoptysisActive() && updated.getInhaledDosePpmMin() <= 0.0) {
            EDEMA_STATE.remove(entityKey);
            return;
        }
        EDEMA_STATE.put(entityKey, updated);

        if (updated.getHemoptysisActive()) {
            double dps = updated.hemoptysisDamagePerSecond(exertion);
            if (dps > 0.0) {
                entity.hurt(entity.damageSources().generic(), (float) (dps * STEP_SECONDS * 2.0));
            }
            entity.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, TICKS_PER_STEP * 3, 1));
            entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, TICKS_PER_STEP * 3, 1));
            if (entity instanceof ServerPlayer player) {
                sendSensationWithCooldown(player, entityKey, "sensation.chemmod.hemoptysis", ChatFormatting.DARK_RED);
                // Coughing fit nudges aim slightly
                player.setXRot(Math.max(-90.0F, Math.min(90.0F, player.getXRot() + 1.5F)));
            }
        }
    }

    private static void applyOrganolepticSensations(
        ServerPlayer player,
        String entityKey,
        Map<Molecule, Double> moleculeFractions,
        double temperatureKelvin
    ) {
        GasOrganoleptics.OrganolepticAssessment assessment =
            GasOrganoleptics.INSTANCE.assessMixture(moleculeFractions, temperatureKelvin);
        if (assessment == null) return;

        ChatFormatting color = assessment.getOlfactoryFatigue()
            ? ChatFormatting.DARK_RED
            : ChatFormatting.GRAY;
        sendSensationWithCooldown(player, entityKey, assessment.getDescriptor().getTranslationKey(), color);

        if (assessment.getCausesCough()) {
            player.setXRot(Math.max(-90.0F, Math.min(90.0F, player.getXRot() + 1.0F)));
        }
        if (assessment.getCausesTearing()) {
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, TICKS_PER_STEP * 2, 0, false, false));
        }
    }

    private static void sendSensationWithCooldown(
        ServerPlayer player,
        String entityKey,
        String translationKey,
        ChatFormatting color
    ) {
        long now = player.level().getGameTime();
        Long last = LAST_SENSATION_TICK.get(entityKey);
        if (last != null && now - last < SENSATION_COOLDOWN_TICKS) return;
        LAST_SENSATION_TICK.put(entityKey, now);
        player.displayClientMessage(Component.translatable(translationKey).withStyle(color), true);
    }

    private static void applyMechanismEffect(LivingEntity entity, GasExposure.ExposureResult exposure) {
        if (exposure.getSeverity() == 0) return;

        String mechanism = exposure.getMechanism().name();
        int severity = exposure.getSeverity();

        // Damage from datapack config
        double dps = GasExposureConfig.getInstance().getDamagePerSecond(mechanism, severity);
        if (dps > 0.0) {
            float damage = (float) (dps * STEP_SECONDS * 2.0); // half-hearts
            entity.hurt(entity.damageSources().generic(), damage);
        }

        // Potion effects from datapack config
        String effectTypeStr = GasExposureConfig.getInstance().getEffectType(mechanism, severity);
        if (!"none".equals(effectTypeStr)) {
            int duration = TICKS_PER_STEP * 2;
            int amplifier = GasExposureConfig.getInstance().getEffectAmplifier(mechanism, severity);
            Holder<MobEffect> effect = switch (effectTypeStr) {
                case "weakness" -> MobEffects.WEAKNESS;
                case "wither" -> MobEffects.WITHER;
                case "poison" -> MobEffects.POISON;
                case "nausea" -> MobEffects.CONFUSION;
                case "darkness" -> MobEffects.DARKNESS;
                case "blindness" -> MobEffects.BLINDNESS;
                case "mining_fatigue" -> MobEffects.DIG_SLOWDOWN;
                default -> null;
            };
            if (effect != null) {
                entity.addEffect(new MobEffectInstance(effect, duration, amplifier));
            }
        }
    }

    /** Inspect current pulmonary edema state for an entity (tests & diagnostics). */
    public static GasExposure.PulmonaryEdemaState pulmonaryEdemaStateOf(LivingEntity entity) {
        return EDEMA_STATE.get(entity.getUUID().toString());
    }

    /** Clear chronic dose and toxidrome states for an entity (e.g. on death, dimension change). */
    public static void clearDose(LivingEntity entity) {
        String key = entity.getUUID().toString();
        CHRONIC_DOSE.remove(key);
        EDEMA_STATE.remove(key);
        LAST_SENSATION_TICK.remove(key);
    }

    private GasExposureEffects() {}
}
