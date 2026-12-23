package io.github.antonovichkorp.chemmod.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.Arrays;

/**
 * Lazy 8x8x8 sub-voxel excavation state (512 bits = long[8] = 64 bytes per touched rock block,
 * 0 bytes for untouched world blocks!):
 * slice y in 0..7 -> masks[y], bit index = (z * 8) + x where x, z in 0..7 (each cell is 12.5 cm = 2 pixels).
 * Dynamically builds the exact carved VoxelShape (merged along X runs for crisp performance!) so hitting
 * a rock face carves a real 12.5 cm physical cavity or blast hole!
 */
public final class ExcavatedRockBlockEntity extends BlockEntity {
    private final long[] sliceMasks = new long[8]; // 8 vertical slices of 8x8 bits = 512 sub-voxels
    private VoxelShape cachedShape = null;

    public ExcavatedRockBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.EXCAVATED_ROCK.get(), pos, state);
        Arrays.fill(sliceMasks, -1L);
    }

    public int remainingSubVoxels() {
        int count = 0;
        for (long m : sliceMasks) count += Long.bitCount(m);
        return count;
    }

    /** Carves out sub-voxel (cx, cy, cz) in 0..7 and returns true if rock was actually removed. */
    public boolean carveCell(int cx, int cy, int cz) {
        if (cx < 0 || cx > 7 || cy < 0 || cy > 7 || cz < 0 || cz > 7) return false;
        long flag = 1L << ((cz << 3) | cx);
        if ((sliceMasks[cy] & flag) == 0L) return false;
        sliceMasks[cy] &= ~flag;
        cachedShape = null;
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
        return true;
    }

    public VoxelShape carvedShape() {
        if (cachedShape != null) return cachedShape;
        int rem = remainingSubVoxels();
        if (rem == 0) {
            cachedShape = Shapes.empty();
            return cachedShape;
        }
        if (rem == 512) {
            cachedShape = Shapes.block();
            return cachedShape;
        }
        VoxelShape shape = Shapes.empty();
        // Merge contiguous runs along X per (y, z) row so VoxelShape stays fast & compact
        for (int cy = 0; cy < 8; cy++) {
            long mask = sliceMasks[cy];
            if (mask == 0L) continue;
            if (mask == -1L) {
                shape = Shapes.or(shape, Block.box(0.0, cy * 2.0, 0.0, 16.0, (cy + 1) * 2.0, 16.0));
                continue;
            }
            for (int cz = 0; cz < 8; cz++) {
                int row = (int) ((mask >>> (cz << 3)) & 0xFFL);
                if (row == 0) continue;
                int x = 0;
                while (x < 8) {
                    if ((row & (1 << x)) == 0) {
                        x++;
                        continue;
                    }
                    int start = x;
                    while (x < 8 && (row & (1 << x)) != 0) x++;
                    shape = Shapes.or(shape, Block.box(
                        start * 2.0, cy * 2.0, cz * 2.0,
                        x * 2.0, (cy + 1) * 2.0, (cz + 1) * 2.0
                    ));
                }
            }
        }
        cachedShape = shape.optimize();
        return cachedShape;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLongArray("slices", sliceMasks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("slices")) {
            long[] loaded = tag.getLongArray("slices");
            if (loaded.length == 8) {
                System.arraycopy(loaded, 0, sliceMasks, 0, 8);
                cachedShape = null;
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
