package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.MapCodec;
import io.github.antonovichkorp.chemmod.core.electrical.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class FePowerGatewayBlock extends BaseEntityBlock {
    public static final MapCodec<FePowerGatewayBlock> CODEC = simpleCodec(FePowerGatewayBlock::new);

    public FePowerGatewayBlock(Properties properties) {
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
        return new FePowerGatewayBlockEntity(pos, state);
    }
}