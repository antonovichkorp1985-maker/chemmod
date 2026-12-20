package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.physics.GlassType;
import io.github.antonovichkorp.chemmod.core.physics.GlassblowingAssessment;
import io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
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
 * Survival Glassblower's Blowpipe (стеклодувная трубка), shaped physically against stone (NO crafting table!).
 *
 * Player freely controls BOTH:
 *  - Composition: derived from the actual raw material held in offhand/inventory
 *    (sand -> SODA_LIME, glass/borate -> BOROSILICATE, quartz -> FUSED_QUARTZ);
 *  - Vessel shape & wall thickness: Shift + Right-Click in air cycles freeform blown shapes
 *    (Test Tube, Round-Bottom Flask, Thick-Wall Pressure Ampoule, Wide Beaker).
 */
public final class GlassBlowpipeItem extends Item {
    private static final String[] SHAPE_NAMES_RU = {
        "Тонкостенная пробирка",
        "Круглодонная колба",
        "Толстостенная ампула давления",
        "Широкий лабораторный стакан"
    };
    private static final double[] SHAPE_BLOW_PRESSURE_KPA = { 8.5, 6.0, 2.5, 7.0 };
    private static final double[] SHAPE_BLOW_SECONDS = { 3.5, 3.0, 1.5, 2.8 };

    public GlassBlowpipeItem(Properties properties) {
        super(properties);
    }

    private static int selectedShape(ItemStack stack) {
        Integer idx = stack.get(ChemComponents.SENSOR_SIGNAL.get());
        return idx != null && idx >= 0 && idx < SHAPE_NAMES_RU.length ? idx : 0;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isCrouching()) {
            int next = (selectedShape(stack) + 1) % SHAPE_NAMES_RU.length;
            if (!level.isClientSide) {
                stack.set(ChemComponents.SENSOR_SIGNAL.get(), next);
                player.displayClientMessage(Component.literal(
                    "[Форма выдувания] " + SHAPE_NAMES_RU[next]
                ).withStyle(ChatFormatting.AQUA), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        return InteractionResultHolder.pass(stack);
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
                    "[Стеклодувание] Положите сырьё в инвентарь или левую руку (песок = натриевое, стекло = боросиликатное, кварц = кварцевое)!"
                ).withStyle(ChatFormatting.GOLD), true);
                return InteractionResult.SUCCESS;
            }

            ItemStack rawStack = rawSlot >= 0 ? player.getInventory().getItem(rawSlot) : new ItemStack(Items.GLASS);
            GlassType type = glassTypeFromRawMaterial(rawStack);
            // Quartz requires extreme furnace/lava heat; allow refractory furnace/lava to melt quartz cleanly
            double effectiveTempK = (type == GlassType.FUSED_QUARTZ && heatTempK >= 1400.0) ? 2050.0 : heatTempK;

            int shapeIdx = selectedShape(context.getItemInHand());
            GlassblowingAssessment assess = GlassblowingEngine.evaluateGlassblowing(
                type, effectiveTempK, SHAPE_BLOW_PRESSURE_KPA[shapeIdx], SHAPE_BLOW_SECONDS[shapeIdx], true
            );
            if (!assess.isWorkable()) {
                player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                    "[Стеклодувание] %s при %.0f K: log10(η)=%.1f (%s) — нужен более жаркий источник!",
                    type.name(), effectiveTempK, assess.getLog10ViscosityPaS(), assess.getStatus()
                )).withStyle(ChatFormatting.RED), true);
                return InteractionResult.SUCCESS;
            }

            if (rawSlot >= 0 && !player.getAbilities().instabuild) {
                rawStack.shrink(1);
            }
            ItemStack blown = new ItemStack(ChemItems.SUBSTANCE_VIAL.get(), 2);
            blown.set(DataComponents.CUSTOM_NAME, Component.literal(String.format(Locale.ROOT,
                "%s (%s, %.1f мм)", SHAPE_NAMES_RU[shapeIdx], type.name().toLowerCase(Locale.ROOT), assess.getWallThicknessMm()
            )));
            if (!player.getInventory().add(blown)) {
                player.drop(blown, false);
            }
            serverLevel.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 10, 0.2, 0.2, 0.2, 0.02);
            serverLevel.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 6, 0.15, 0.2, 0.15, 0.01);
            serverLevel.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7F, 1.5F);
            player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                "[Стеклодувание] Выдуто: %s (%s, стенка %.1f мм, ΔT_max=%.0f K)!",
                SHAPE_NAMES_RU[shapeIdx], type.name(), assess.getWallThicknessMm(), assess.getMaxThermalShockDeltaK()
            )).withStyle(ChatFormatting.AQUA), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static GlassType glassTypeFromRawMaterial(ItemStack raw) {
        if (raw.is(Items.QUARTZ)) return GlassType.FUSED_QUARTZ;
        if (raw.is(Items.GLASS) || raw.is(Items.GLASS_PANE)) return GlassType.BOROSILICATE;
        return GlassType.SODA_LIME;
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
        // Check offhand first so player can directly choose exact glass composition!
        ItemStack off = player.getOffhandItem();
        if (isSilicaSource(off)) return 40;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (isSilicaSource(player.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    private static boolean isSilicaSource(ItemStack s) {
        return !s.isEmpty() && (s.is(ItemTags.SAND) || s.is(Items.GLASS) || s.is(Items.QUARTZ) || s.is(Items.GLASS_PANE));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        int idx = selectedShape(stack);
        tooltip.add(Component.literal("Выбранная форма: " + SHAPE_NAMES_RU[idx] + " (Shift+ПКМ в воздух — сменить)")
            .withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("Материал берётся из левой руки/инвентаря: песок (натриевое), стекло (боросиликат), кварц (кварцевое)")
            .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("Вытачивается о камень из железного слитка (Shift+ПКМ по камню) — без верстака!")
            .withStyle(ChatFormatting.DARK_GRAY));
    }
}
