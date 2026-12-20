package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.MaterialBatchContents;
import io.github.antonovichkorp.chemmod.content.SubstanceContents;
import io.github.antonovichkorp.chemmod.core.physics.CarryLoadAssessment;
import io.github.antonovichkorp.chemmod.core.physics.StructuralAndErgonomicsEngine;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Pure physical carry-weight law: sums exact chemical & material mass in a player's inventory
 * (`MaterialBatchContents` micrograms + `SubstanceContents` moles * molarMass) and applies
 * realistic movement speed slowdown when overloaded in Survival (never interferes in Creative).
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class PlayerCarryWeightEvents {
    private static final ResourceLocation OVERLOAD_MODIFIER_ID =
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "carry_weight_overload");

    private PlayerCarryWeightEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % 40 != 0) return;

        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;

        if (player.getAbilities().instabuild || player.isSpectator()) {
            speed.removeModifier(OVERLOAD_MODIFIER_ID);
            return;
        }

        double massKg = computeInventoryMassKg(player);
        CarryLoadAssessment assessment = StructuralAndErgonomicsEngine.evaluateCarryLoad(massKg);
        speed.removeModifier(OVERLOAD_MODIFIER_ID);
        if (assessment.isOverloaded()) {
            double delta = assessment.getMovementSpeedMultiplier() - 1.0; // negative multiplier
            speed.addTransientModifier(new AttributeModifier(
                OVERLOAD_MODIFIER_ID,
                delta,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
            ));
        }
    }

    /** Computes total carried mass (kg) from exact chemical/material data components in inventory. */
    public static double computeInventoryMassKg(ServerPlayer player) {
        double totalGrams = 0.0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            int count = stack.getCount();

            MaterialBatchContents batch = stack.get(ChemComponents.MATERIAL_BATCH.get());
            if (batch != null) {
                totalGrams += (batch.massMicrograms() / 1_000_000.0) * count;
                continue;
            }
            SubstanceContents sub = stack.get(ChemComponents.SUBSTANCE.get());
            if (sub != null) {
                try {
                    double moles = sub.micromoles() / 1_000_000.0;
                    totalGrams += (moles * sub.molecule().molarMass() + 35.0) * count; // +35 g glass vial
                } catch (IllegalArgumentException ignored) {
                    totalGrams += 35.0 * count;
                }
            }
        }
        return totalGrams / 1000.0;
    }
}
