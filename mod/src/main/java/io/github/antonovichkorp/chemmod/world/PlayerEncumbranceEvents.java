package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.content.MaterialBatchContents;
import io.github.antonovichkorp.chemmod.content.SubstanceContents;
import io.github.antonovichkorp.chemmod.core.physics.InventoryLoadAssessment;
import io.github.antonovichkorp.chemmod.core.physics.EncumbranceTier;
import io.github.antonovichkorp.chemmod.core.physics.RealisticInventoryPhysicsEngine;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Locale;

/**
 * Live realistic physical carry-weight, bulk-volume, and ergonomics encumbrance system:
 * computes real mass (kg) and bulk volume (L) of every carried item/substance/block,
 * applies movement speed, sprint, and exhaustion penalties in Survival mode, and rewards
 * using real sacks/backpacks (or wheelbarrows/minecarts/cranes for heavy rock & ore).
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class PlayerEncumbranceEvents {
    private static final ResourceLocation ENCUMBRANCE_SPEED_ID =
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "carry_weight_encumbrance");

    private PlayerEncumbranceEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % 20 != 0) return;

        AttributeInstance speedAttr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr == null) return;

        // Creative / Spectator players are never encumbered or fatigued
        if (player.getAbilities().instabuild || player.isSpectator()) {
            speedAttr.removeModifier(ENCUMBRANCE_SPEED_ID);
            player.getPersistentData().putDouble("chemmod_stamina", 100.0);
            return;
        }

        double totalKg = 0.0;
        double totalLiters = 0.0;
        double bonusComfortKg = 0.0;
        double bonusMaxKg = 0.0;
        double bonusVolL = 0.0;

        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.isEmpty()) continue;
            String itemPath = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath().toLowerCase(Locale.ROOT);
            if (itemPath.contains("backpack") || itemPath.contains("rucksack")) {
                bonusComfortKg = Math.max(bonusComfortKg, 22.0);
                bonusMaxKg = Math.max(bonusMaxKg, 38.0);
                bonusVolL += 50.0;
                totalKg += 1.6;
                continue;
            }
            if (itemPath.contains("sack") || itemPath.contains("pouch") || itemPath.contains("satchel") || itemPath.contains("bag")) {
                bonusComfortKg = Math.max(bonusComfortKg, 10.0);
                bonusMaxKg = Math.max(bonusMaxKg, 15.0);
                bonusVolL += 25.0;
                totalKg += 0.4;
                continue;
            }
            totalKg += estimateStackMassKg(st);
            totalLiters += estimateStackVolumeLiters(st);
        }

        InventoryLoadAssessment load = RealisticInventoryPhysicsEngine.evaluateCarryLoad(
            totalKg, totalLiters, bonusComfortKg, bonusMaxKg, bonusVolL
        );

        double deltaMult = load.getSpeedMultiplier() - 1.0;
        speedAttr.removeModifier(ENCUMBRANCE_SPEED_ID);
        if (deltaMult < -0.01) {
            speedAttr.addTransientModifier(new AttributeModifier(
                ENCUMBRANCE_SPEED_ID,
                deltaMult,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
            ));
        }

        if (!load.getCanSprint() && player.isSprinting()) {
            player.setSprinting(false);
        }
        boolean isMoving = player.getDeltaMovement().horizontalDistanceSqr() > 0.002;
        if (load.getTier() != EncumbranceTier.UNENCUMBERED && isMoving) {
            player.causeFoodExhaustion((float) (0.04 * load.getExhaustionMultiplier()));
        }

        // Physiological Stamina (0..100%) coupled to carried weight, exertion & local mine CO2/O2 air quality!
        double curStamina = player.getPersistentData().contains("chemmod_stamina")
            ? player.getPersistentData().getDouble("chemmod_stamina")
            : 100.0;
        double co2Frac = 0.0004;
        double o2Frac = 0.2095;
        if (player.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            var gas = serverLevel.getData(io.github.antonovichkorp.chemmod.gas.ChemAttachments.GAS_FIELD.get());
            var cell = gas.cellOf(player.blockPosition());
            for (var ga : gas.molecularContentsIn(cell)) {
                String f = ga.getMolecule().formula();
                double conc = ga.getMoles() / 2_600.0; // approx mole fraction in 64 m^3 cell
                if (f.equals("CO2") || f.equals("CO")) {
                    co2Frac += conc;
                    o2Frac = Math.max(0.05, o2Frac - conc);
                }
            }
        }
        double nextStamina = RealisticInventoryPhysicsEngine.stepStamina(
            curStamina,
            1.0,
            player.isSprinting(),
            isMoving,
            player.isInWater(),
            player.swinging,
            load.getTotalMassKg(),
            o2Frac,
            co2Frac
        );
        player.getPersistentData().putDouble("chemmod_stamina", nextStamina);
        boolean winded = nextStamina < 15.0;
        if (winded && player.isSprinting()) {
            player.setSprinting(false);
        }
        if (winded) {
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                net.minecraft.world.effect.MobEffects.DIG_SLOWDOWN, 35, 0, true, false, false));
        }

        if (winded || nextStamina < 75.0 || load.getTier() == EncumbranceTier.OVERLOADED || load.getTier() == EncumbranceTier.IMMOBILIZED || load.getVolumeExceeded()) {
            int filled = Math.round((float) (nextStamina / 10.0));
            String bar = "[" + "█".repeat(Math.max(0, Math.min(10, filled))) + "░".repeat(Math.max(0, 10 - filled)) + "]";
            player.displayClientMessage(
                Component.literal(String.format(
                    Locale.ROOT,
                    "Stamina %s %.0f%% | Load: %.1f / %.0f kg",
                    bar, nextStamina, load.getTotalMassKg(), load.getMaxLiftableMassKg()
                )).withStyle(winded || load.getTier() == EncumbranceTier.IMMOBILIZED ? ChatFormatting.RED : ChatFormatting.GOLD),
                true
            );
        }
    }

    public static double estimateStackMassKg(ItemStack stack) {
        int count = stack.getCount();
        SubstanceContents sc = stack.get(ChemComponents.SUBSTANCE.get());
        if (sc != null) {
            double substanceKg = ((sc.micromoles() / 1_000_000.0) * sc.molecule().molarMass()) / 1_000.0;
            boolean unsealed = Boolean.TRUE.equals(stack.get(ChemComponents.UNSEALED_SAMPLE.get()));
            return count * (substanceKg + (unsealed ? 0.0 : 0.15));
        }
        MaterialBatchContents mb = stack.get(ChemComponents.MATERIAL_BATCH.get());
        if (mb != null) {
            return count * (mb.massMicrograms() / 1_000_000_000.0);
        }
        if (stack.getItem() instanceof BlockItem blockItem) {
            float hardness = blockItem.getBlock().defaultDestroyTime();
            if (hardness < 0.0F || hardness >= 2.0F) return count * 18.0; // Stone, ore, metal blocks
            if (hardness >= 0.8F) return count * 6.0;                      // Wood, dirt, brick
            return count * 1.5;                                            // Soft blocks, wool, leaves
        }
        return count * 0.6;
    }

    public static double estimateStackVolumeLiters(ItemStack stack) {
        int count = stack.getCount();
        if (stack.is(ChemItems.SUBSTANCE_VIAL.get())) return count * 0.25;
        if (stack.getItem() instanceof BlockItem) return count * 4.5;
        return count * 0.35;
    }
}
