package io.github.antonovichkorp.chemmod.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * A sealed gas tank. Touching an adjacent fire ignites the contents; using it reads out the
 * stored pressure so the player can see a tank climb toward its burst point. Shift-right-click
 * vents gas manually; right-click with a wrench (or configurable tool) adjusts the relief valve.
 */
public class GasTankBlock extends Block implements EntityBlock {
    public GasTankBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GasTankBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide()) {
            if (level.getBlockEntity(pos) instanceof GasTankBlockEntity tank) {
                tank.depressurizeToWorld();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block,
                                   BlockPos fromPos, boolean isMoving) {
        super.neighborChanged(state, level, pos, block, fromPos, isMoving);
        if (level.isClientSide()) return;
        net.minecraft.world.level.block.state.BlockState neighbour = level.getBlockState(fromPos);
        boolean fire = neighbour.is(net.minecraft.world.level.block.Blocks.FIRE)
            || neighbour.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE);
        if (fire && level.getBlockEntity(pos) instanceof GasTankBlockEntity tank) {
            tank.ignite();
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof GasTankBlockEntity tank) {
            // Shift + right-click (empty hand) = manual vent
            if (player.isShiftKeyDown()) {
                double released = tank.ventMoles(tank.vessel().totalMoles());
                player.displayClientMessage(Component.translatable(
                    "message.chemmod.gas_tank.vented",
                    String.format("%.3f", released)), true);
                return InteractionResult.SUCCESS;
            }
            // Normal right-click = pressure readout
            player.displayClientMessage(Component.translatable(
                "message.chemmod.gas_tank.readout",
                String.format("%.0f", tank.pressurePascals() / 1000.0),
                String.format("%.0f", tank.vessel().getTemperatureKelvin()),
                String.format("%.0f", tank.getPressureReliefThresholdPascals() / 1000.0)), true);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.getBlockEntity(pos) instanceof GasTankBlockEntity tank) {
            // Wrench (or any item that can modify block entities) + right-click = adjust relief valve
            // For now, just cycle through preset thresholds: 50%, 70%, 80% (default), 90% of wall strength
            if (!held.isEmpty()) {
                double[] presets = {
                    GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.5,
                    GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.7,
                    GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.8,
                    GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.9
                };
                double current = tank.getPressureReliefThresholdPascals();
                double next = presets[0];
                for (int i = 0; i < presets.length - 1; i++) {
                    if (Math.abs(current - presets[i]) < 1.0) {
                        next = presets[i + 1];
                        break;
                    }
                }
                tank.setPressureReliefThresholdPascals(next);
                player.displayClientMessage(Component.translatable(
                    "message.chemmod.gas_tank.relief_set",
                    String.format("%.0f", next / 1000.0)), true);
                return ItemInteractionResult.SUCCESS;
            }
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
}
