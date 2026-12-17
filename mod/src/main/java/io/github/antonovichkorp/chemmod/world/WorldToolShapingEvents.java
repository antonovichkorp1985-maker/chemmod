package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Physical in-world tool shaping / grinding against stone (TerraFirmaCraft-style — ZERO crafting table!).
 *
 * Shift + Right-Click any stone block, anvil, or metalworking bench while holding an iron ingot
 * to progressively grind/draw it into a Glassblower's Blowpipe in 3 physical strikes with sparks.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class WorldToolShapingEvents {
    private static final TagKey<Item> IRON_INGOTS =
        TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "ingots/iron"));
    private static final TagKey<Block> C_STONES =
        TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "stones"));

    private static final Map<UUID, Integer> SHAPING_PROGRESS = new ConcurrentHashMap<>();

    private WorldToolShapingEvents() {}

    @SubscribeEvent
    public static void onRightClickStone(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (!player.isCrouching()) return;
        ItemStack held = event.getItemStack();
        if (!held.is(IRON_INGOTS)) return;

        BlockPos pos = event.getPos();
        BlockState state = event.getLevel().getBlockState(pos);
        boolean validWorkSurface = state.is(BlockTags.STONE_ORE_REPLACEABLES)
            || state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)
            || state.is(C_STONES)
            || state.is(BlockTags.ANVIL)
            || state.is(Blocks.COBBLESTONE)
            || state.is(Blocks.SMOOTH_STONE);
        if (!validWorkSurface) return;

        if (event.getLevel() instanceof ServerLevel serverLevel) {
            int hits = SHAPING_PROGRESS.merge(player.getUUID(), 1, Integer::sum);
            serverLevel.sendParticles(ParticleTypes.CRIT,
                pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5, 8, 0.15, 0.1, 0.15, 0.08);
            serverLevel.playSound(null, pos,
                hits >= 3 ? SoundEvents.ANVIL_USE : SoundEvents.GRINDSTONE_USE,
                SoundSource.PLAYERS, 0.85F, 1.0F + hits * 0.12F);

            if (hits >= 3) {
                SHAPING_PROGRESS.remove(player.getUUID());
                if (!player.getAbilities().instabuild) {
                    held.shrink(1);
                }
                ItemStack pipe = new ItemStack(ChemItems.GLASS_BLOWPIPE.get());
                if (!player.getInventory().add(pipe)) {
                    player.drop(pipe, false);
                }
                player.displayClientMessage(Component.literal(
                    "[Ковка/Вытачивание] Вы выточили стеклодувную трубку о камень!"
                ).withStyle(ChatFormatting.AQUA), true);
            } else {
                player.displayClientMessage(Component.literal(
                    "[Вытачивание о камень] Прогресс формирования трубки: " + hits + "/3"
                ).withStyle(ChatFormatting.GRAY), true);
            }
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
    }
}
