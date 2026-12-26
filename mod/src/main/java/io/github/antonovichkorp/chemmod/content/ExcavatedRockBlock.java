package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Sub-voxel 4x4x4 rock excavation block: chipping with a pickaxe/hammer carves out exact 25 cm
 * cavities in the rock face and drops loose chipped stone rubble onto the floor instead of
 * pocketing an entire 2.7-ton cubic meter!
 */
public final class ExcavatedRockBlock extends BaseEntityBlock {
    public static final MapCodec<ExcavatedRockBlock> CODEC = simpleCodec(ExcavatedRockBlock::new);

    public ExcavatedRockBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    public static boolean isChippingTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof PickaxeItem
            || stack.is(net.minecraft.tags.ItemTags.PICKAXES)
            || stack.is(ChemItems.METALWORKING_HAMMER.get())
            || stack.is(ChemItems.METALWORKING_CHISEL.get())) {
            return true;
        }
        String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.contains("pickaxe") || path.contains("hammer") || path.contains("chisel");
    }

    public static boolean isChippableRock(BlockState st) {
        if (st.isAir() || st.hasBlockEntity() || st.is(ChemBlocks.EXCAVATED_ROCK.get())) return false;
        if (st.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
            || st.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)) {
            return true;
        }
        String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
        return path.contains("stone") || path.contains("rock") || path.contains("deepslate")
            || path.contains("granite") || path.contains("diorite") || path.contains("andesite")
            || path.contains("basalt") || path.contains("tuff") || path.contains("cobble")
            || path.contains("limestone") || path.contains("marble") || path.contains("slate")
            || path.contains("gabbro") || path.contains("rhyolite") || path.contains("shale")
            || path.contains("chert") || path.contains("quartzite") || path.contains("gneiss")
            || path.contains("schist") || path.contains("phyllite") || path.contains("chalk")
            || path.contains("dolomite") || path.contains("conglomerate") || path.contains("dacite")
            || path.contains("sandstone") || path.contains("calcite") || path.contains("blackstone")
            || path.contains("netherrack");
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (level.getBlockEntity(pos) instanceof ExcavatedRockBlockEntity be) {
            return be.carvedShape();
        }
        return Shapes.block();
    }

    @Override
    protected ItemInteractionResult useItemOn(
        ItemStack stack,
        BlockState state,
        Level level,
        BlockPos pos,
        Player player,
        InteractionHand hand,
        BlockHitResult hit
    ) {
        if (!isChippingTool(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;

        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ExcavatedRockBlockEntity be) {
            Vec3 loc = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
            // Nudge slightly inward along the opposite face normal to pick the struck sub-voxel
            Vec3 normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
            Vec3 inside = loc.subtract(normal.scale(0.03));
            int cx = Math.max(0, Math.min(7, (int) Math.floor(inside.x * 8.0)));
            int cy = Math.max(0, Math.min(7, (int) Math.floor(inside.y * 8.0)));
            int cz = Math.max(0, Math.min(7, (int) Math.floor(inside.z * 8.0)));

            if (be.carveCell(cx, cy, cz)) {
                int detached = be.detachUnsupportedIslands();
                int dropCount = 1 + (detached > 0 ? Math.max(1, detached / 8) : 0);
                level.playSound(null, pos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 0.7F, 1.2F);
                // Drop physical chipped rubble matching the host rock onto the floor right outside the struck face
                Vec3 dropPos = hit.getLocation().add(normal.scale(0.18));
                ItemEntity rubble = new ItemEntity(level, dropPos.x, dropPos.y, dropPos.z,
                    ExcavatedRockBlockEntity.dropStackForHost(be.hostState(), dropCount));
                rubble.setDeltaMovement(normal.scale(0.12).add(0.0, 0.08, 0.0));
                level.addFreshEntity(rubble);
                if (be.remainingSubVoxels() == 0) {
                    level.removeBlock(pos, false);
                }
                return ItemInteractionResult.CONSUME;
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ExcavatedRockBlockEntity(pos, state);
    }
}
