package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.physics.GlassType;
import io.github.antonovichkorp.chemmod.core.physics.GlassblowingAssessment;
import io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;

/**
 * Survival Glassblower's Blowpipe (стеклодувная трубка).
 *
 * Right-click a high-temperature heat source (lit furnace, blast furnace, refractory furnace, lava,
 * or fire/campfire) while carrying sand, quartz, or glass in inventory to melt a gather and blow
 * real borosilicate/soda-lime glass vials using Vogel-Fulcher-Tammann viscosity physics!
 */
public final class GlassBlowpipeItem extends Item {
    public GlassBlowpipeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);

        double heatTempK = detectHeatSourceTempK(state);
        if (heatTempK < 900.0) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal(
                    "[Стеклодувание] Нужен источник жара ≥ 1000 K (горящая печь, домна, костёр или лава)!"
                ).withStyle(ChatFormatting.YELLOW), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level instanceof ServerLevel serverLevel) {
            int rawSlot = findSilicaSourceSlot(player);
            if (rawSlot < 0 && !player.getAbilities().instabuild) {
                player.displayClientMessage(Component.literal(
                    "[Стеклодувание] Нужен песок, кварц или стекло в инвентаре для выдувания пробирки!"
                ).withStyle(ChatFormatting.GOLD), true);
                return InteractionResult.SUCCESS;
            }

            GlassType type = heatTempK >= 1300.0 ? GlassType.BOROSILICATE : GlassType.SODA_LIME;
            GlassblowingAssessment assess = GlassblowingEngine.evaluateGlassblowing(type, heatTempK, 6.0, 3.0, true);
            if (!assess.isWorkable()) {
                player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                    "[Стеклодувание] T=%.0f K, log10(η)=%.1f — %s (нужно 1050–1500 K).",
                    heatTempK, assess.getLog10ViscosityPaS(), assess.getStatus()
                )).withStyle(ChatFormatting.RED), true);
                return InteractionResult.SUCCESS;
            }

            if (rawSlot >= 0 && !player.getAbilities().instabuild) {
                player.getInventory().getItem(rawSlot).shrink(1);
            }
            ItemStack blownVials = new ItemStack(ChemItems.SUBSTANCE_VIAL.get(), 2);
            if (!player.getInventory().add(blownVials)) {
                player.drop(blownVials, false);
            }
            serverLevel.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 10, 0.2, 0.2, 0.2, 0.02);
            serverLevel.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 6, 0.15, 0.2, 0.15, 0.01);
            serverLevel.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7F, 1.5F);
            player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                "[Стеклодувание] Выдуто 2 стеклянные пробирки (%s, стенка %.1f мм, ΔT_max=%.0f K)!",
                type.name(), assess.getWallThicknessMm(), assess.getMaxThermalShockDeltaK()
            )).withStyle(ChatFormatting.AQUA), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static double detectHeatSourceTempK(BlockState state) {
        if (state.is(Blocks.LAVA)) return 1450.0;
        if (state.is(Blocks.BLAST_FURNACE) && state.hasProperty(AbstractFurnaceBlock.LIT) && state.getValue(AbstractFurnaceBlock.LIT)) {
            return 1380.0;
        }
        if (state.hasProperty(AbstractFurnaceBlock.LIT) && state.getValue(AbstractFurnaceBlock.LIT)) {
            return 1220.0;
        }
        if (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)) {
            return 1120.0;
        }
        if (state.is(ChemBlocks.REFRACTORY_FURNACE.get())) return 1420.0;
        return 293.15;
    }

    private static int findSilicaSourceSlot(Player player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.isEmpty()) continue;
            if (s.is(ItemTags.SAND) || s.is(Items.GLASS) || s.is(Items.QUARTZ) || s.is(Items.GLASS_PANE)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("ПКМ по горящей печи, домне, костру или лаве (с песком/кварцем/стеклом в инвентаре) — выдувает пробирки")
            .withStyle(ChatFormatting.GRAY));
    }
}
