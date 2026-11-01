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

public class ThermoSensorBlock extends BaseEntityBlock {
    private static final MapCodec<ThermoSensorBlock> CODEC = simpleCodec(ThermoSensorBlock::new);

    public ThermoSensorBlock(Properties properties) {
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
        return new ThermoSensorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
        Level level, BlockState state, BlockEntityType<T> type
    ) {
        return level.isClientSide()
            ? null
            : createTickerHelper(type, ChemBlockEntities.THERMO_SENSOR.get(),
                (l, p, s, e) -> ((ThermoSensorBlockEntity) e).tick(l));
    }

    public int getWeakPower(BlockState state, Level level, BlockPos pos, Direction side) {
        var entity = level.getBlockEntity(pos);
        if (entity instanceof ThermoSensorBlockEntity) {
            return ((ThermoSensorBlockEntity) entity).getSignalStrength();
        }
        return 0;
    }

    public boolean isSignalSource(BlockState state, Level level, BlockPos pos) {
        return true;
    }
}