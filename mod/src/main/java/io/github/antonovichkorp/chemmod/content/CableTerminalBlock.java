package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class CableTerminalBlock extends BaseEntityBlock {
    private final boolean insulated;
    public static final MapCodec<CableTerminalBlock> BARE_CODEC = simpleCodec(props -> new CableTerminalBlock(false, props));
    public static final MapCodec<CableTerminalBlock> INSULATED_CODEC = simpleCodec(props -> new CableTerminalBlock(true, props));

    public CableTerminalBlock(boolean insulated, Properties properties) {
        super(properties);
        this.insulated = insulated;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return insulated ? INSULATED_CODEC : BARE_CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CableTerminalBlockEntity(pos, state);
    }
}