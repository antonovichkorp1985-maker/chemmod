package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public class GasSensorBlock extends BaseEntityBlock {
    private static final MapCodec<GasSensorBlock> CODEC = simpleCodec(GasSensorBlock::new);

    public GasSensorBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GasSensorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
        Level level, BlockState state, BlockEntityType<T> type
    ) {
        return level.isClientSide()
            ? null
            : createTickerHelper(type, ChemBlockEntities.GAS_SENSOR.get(),
                (l, p, s, e) -> ((GasSensorBlockEntity) e).tick(l));
    }

    public int getWeakPower(BlockState state, Level level, BlockPos pos, Direction side) {
        var entity = level.getBlockEntity(pos);
        if (entity instanceof GasSensorBlockEntity) {
            return ((GasSensorBlockEntity) entity).getSignalStrength();
        }
        return 0;
    }

    public boolean isSignalSource(BlockState state, Level level, BlockPos pos) {
        return true;
    }
}