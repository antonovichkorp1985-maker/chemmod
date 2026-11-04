package io.github.antonovichkorp.chemmod.integration.create;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft world.level.block.BlockBehaviour;
import net.minecraft world.level.block.state.BlockState;
import net.minecraft world.level.block.state.StateDefinition;
import net.minecraft world.level.block.state.properties.BlockStateProperties;
import net.minecraft world.level.block.state.properties.DirectionProperty;
import net.minecraft world.level.material.MapColor;

/** Passive filtration block that selectively absorbs reactive gases. */
public final class ScrubberBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public ScrubberBlock() {
        super(new Block.Properties()
            .mapColor(MapColor.COLOR_GRAY)
            .strength(3.0F, 5.0F)
            .requiresCorrectToolForDrops()
            .sound(net.minecraft.world.level.block.SoundType.STONE)
        );
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ScrubberBlockEntity(pos, state);
    }
}
