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
    private net.minecraft.world.level.block.state.BlockState hostState = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
    private VoxelShape cachedShape = null;

    public ExcavatedRockBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.EXCAVATED_ROCK.get(), pos, state);
        Arrays.fill(sliceMasks, -1L);
    }

    public void setHostState(BlockState state) {
        if (state != null && !state.isAir()) {
            this.hostState = state;
            setChanged();
            if (level != null) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    public BlockState hostState() {
        return hostState;
    }

    public int remainingSubVoxels() {
        int count = 0;
        for (long m : sliceMasks) count += Long.bitCount(m);
        return count;
    }

    public boolean isCellSolid(int cx, int cy, int cz) {
        if (cx < 0 || cx > 7 || cy < 0 || cy > 7 || cz < 0 || cz > 7) return false;
        return (sliceMasks[cy] & (1L << ((cz << 3) | cx))) != 0L;
    }

    /**
     * 3D BFS connected-component check on the 8x8x8 bitmask:
     * Anchors every occupied sub-voxel touching a solid neighboring world block (or bottom-most cells if floating).
     * Any sub-voxel island completely cut loose from all anchors detaches and is removed, returning the detached cell count!
     */
    public int detachUnsupportedIslands() {
        int total = remainingSubVoxels();
        if (total <= 1) return 0;

        boolean[] visited = new boolean[512];
        int[] queue = new int[512];
        int head = 0;
        int tail = 0;

        boolean solidDown = level != null && !level.getBlockState(worldPosition.below()).isAir();
        boolean solidUp = level != null && !level.getBlockState(worldPosition.above()).isAir();
        boolean solidNorth = level != null && !level.getBlockState(worldPosition.north()).isAir();
        boolean solidSouth = level != null && !level.getBlockState(worldPosition.south()).isAir();
        boolean solidWest = level != null && !level.getBlockState(worldPosition.west()).isAir();
        boolean solidEast = level != null && !level.getBlockState(worldPosition.east()).isAir();

        for (int cy = 0; cy < 8; cy++) {
            long mask = sliceMasks[cy];
            if (mask == 0L) continue;
            for (int cz = 0; cz < 8; cz++) {
                for (int cx = 0; cx < 8; cx++) {
                    if ((mask & (1L << ((cz << 3) | cx))) == 0L) continue;
                    boolean anchored = (cy == 0 && solidDown) || (cy == 7 && solidUp)
                        || (cz == 0 && solidNorth) || (cz == 7 && solidSouth)
                        || (cx == 0 && solidWest) || (cx == 7 && solidEast);
                    if (anchored) {
                        int idx = (cy << 6) | (cz << 3) | cx;
                        visited[idx] = true;
                        queue[tail++] = idx;
                    }
                }
            }
        }

        // If block is completely floating in air (zero solid neighbors), anchor the lowest occupied slice
        if (tail == 0) {
            for (int cy = 0; cy < 8 && tail == 0; cy++) {
                long mask = sliceMasks[cy];
                if (mask == 0L) continue;
                for (int cz = 0; cz < 8; cz++) {
                    for (int cx = 0; cx < 8; cx++) {
                        if ((mask & (1L << ((cz << 3) | cx))) != 0L) {
                            int idx = (cy << 6) | (cz << 3) | cx;
                            visited[idx] = true;
                            queue[tail++] = idx;
                        }
                    }
                }
            }
        }

        final int[] dx = {1, -1, 0, 0, 0, 0};
        final int[] dy = {0, 0, 1, -1, 0, 0};
        final int[] dz = {0, 0, 0, 0, 1, -1};
        while (head < tail) {
            int cur = queue[head++];
            int cx = cur & 7;
            int cz = (cur >> 3) & 7;
            int cy = (cur >> 6) & 7;
            for (int d = 0; d < 6; d++) {
                int nx = cx + dx[d];
                int ny = cy + dy[d];
                int nz = cz + dz[d];
                if (nx < 0 || nx > 7 || ny < 0 || ny > 7 || nz < 0 || nz > 7) continue;
                int nIdx = (ny << 6) | (nz << 3) | nx;
                if (!visited[nIdx] && isCellSolid(nx, ny, nz)) {
                    visited[nIdx] = true;
                    queue[tail++] = nIdx;
                }
            }
        }

        int detached = 0;
        for (int cy = 0; cy < 8; cy++) {
            long mask = sliceMasks[cy];
            if (mask == 0L) continue;
            for (int cz = 0; cz < 8; cz++) {
                for (int cx = 0; cx < 8; cx++) {
                    long bit = 1L << ((cz << 3) | cx);
                    if ((mask & bit) != 0L) {
                        int idx = (cy << 6) | (cz << 3) | cx;
                        if (!visited[idx]) {
                            sliceMasks[cy] &= ~bit;
                            detached++;
                        }
                    }
                }
            }
        }
        if (detached > 0) {
            cachedShape = null;
            setChanged();
            if (level != null) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
            }
        }
        return detached;
    }

    /** Returns the physical rock fragment item matching the host BlockState (vanilla OR TFC/modded rocks). */
    public static net.minecraft.world.item.ItemStack dropStackForHost(BlockState hostState, int count) {
        int clamped = Math.max(1, Math.min(16, count));
        if (hostState.is(net.minecraft.world.level.block.Blocks.STONE)) {
            return new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, clamped);
        }
        net.minecraft.world.item.Item item = hostState.getBlock().asItem();
        if (item != net.minecraft.world.item.Items.AIR) {
            return new net.minecraft.world.item.ItemStack(item, clamped);
        }
        return new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, clamped);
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
        tag.put("host_state", net.minecraft.nbt.NbtUtils.writeBlockState(hostState));
        var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(hostState.getBlock());
        tag.putString("host_block", key.toString());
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
        if (tag.contains("host_state", CompoundTag.TAG_COMPOUND)) {
            try {
                hostState = net.minecraft.nbt.NbtUtils.readBlockState(
                    registries.lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),
                    tag.getCompound("host_state")
                );
            } catch (Exception ignored) {
                loadHostBlockFallback(tag);
            }
        } else {
            loadHostBlockFallback(tag);
        }
    }

    private void loadHostBlockFallback(CompoundTag tag) {
        if (tag.contains("host_block")) {
            var rl = net.minecraft.resources.ResourceLocation.tryParse(tag.getString("host_block"));
            if (rl != null && net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(rl)) {
                hostState = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(rl).defaultBlockState();
            }
        }
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider lookupProvider) {
        super.handleUpdateTag(tag, lookupProvider);
        cachedShape = null;
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider lookupProvider) {
        super.onDataPacket(net, pkt, lookupProvider);
        cachedShape = null;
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
