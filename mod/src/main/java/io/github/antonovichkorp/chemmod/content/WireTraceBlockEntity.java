package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.model.Element;
import io.github.antonovichkorp.chemmod.core.model.ElementTable;
import io.github.antonovichkorp.chemmod.core.physics.ConductorScale;
import io.github.antonovichkorp.chemmod.core.physics.MicroNanoscaleCircuitEngine;
import io.github.antonovichkorp.chemmod.core.physics.NanoscaleWireAssessment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.BitSet;

/**
 * Persistent sub-block 16x16 pixel-grid conductive trace + nanoscale fabrication node state.
 *
 * Each cell in the 16x16 grid (256 sub-pixels per block face) can independently hold a conductive trace.
 * The physical scale ([ConductorScale]) can be scaled from 62.5 mm (1 pixel) down to 1 mm, 10 um,
 * 1 um, 100 nm, 14 nm, 7 nm, or 3 nm (modern GAAFET semiconductor interconnect), computing real
 * Fuchs-Sondheimer / Mayadas-Shatzkes resistivity, Landauer quantum resistance floor, and
 * electromigration limits from the conductor's [Element].
 */
public final class WireTraceBlockEntity extends BlockEntity {
    private static final int GRID_SIZE = 16;
    private static final int TOTAL_PIXELS = GRID_SIZE * GRID_SIZE;

    private final BitSet pixels = new BitSet(TOTAL_PIXELS);
    private String conductorElement = "Cu";
    private ConductorScale scale = ConductorScale.VOXEL_PIXEL;

    public WireTraceBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.WIRE_TRACE.get(), pos, state);
        // Default center 2x2 pixel pad so a freshly placed trace is immediately active
        setPixel(7, 7, true);
        setPixel(8, 7, true);
        setPixel(7, 8, true);
        setPixel(8, 8, true);
    }

    public boolean togglePixel(int u, int v) {
        int idx = clamp(u) + clamp(v) * GRID_SIZE;
        boolean next = !pixels.get(idx);
        pixels.set(idx, next);
        setChanged();
        return next;
    }

    public void setPixel(int u, int v, boolean active) {
        pixels.set(clamp(u) + clamp(v) * GRID_SIZE, active);
        setChanged();
    }

    public boolean hasPixel(int u, int v) {
        return pixels.get(clamp(u) + clamp(v) * GRID_SIZE);
    }

    public int activePixelCount() {
        return Math.max(1, pixels.cardinality());
    }

    public String conductorElement() {
        return conductorElement;
    }

    public void setConductorElement(String symbol) {
        if (ElementTable.defaultTable().find(symbol) != null) {
            this.conductorElement = symbol;
            setChanged();
        }
    }

    public ConductorScale scale() {
        return scale;
    }

    /** Cycles ONLY physical hand-crafted scales (62.5 mm pixel <-> 1 mm wire); um/nm require photolithography! */
    public ConductorScale cycleManualScale() {
        this.scale = (this.scale == ConductorScale.VOXEL_PIXEL)
            ? ConductorScale.MILLIMETER
            : ConductorScale.VOXEL_PIXEL;
        setChanged();
        return this.scale;
    }

    /** Sets a fabricated scale produced by a real photolithography / etching process. */
    public void setFabricatedScale(ConductorScale fabricated) {
        this.scale = fabricated;
        setChanged();
    }

    public NanoscaleWireAssessment evaluate(double temperatureKelvin) {
        Element el = ElementTable.defaultTable().find(conductorElement);
        if (el == null) el = ElementTable.defaultTable().require("Cu");
        double lengthMeters = scale.getFeatureWidthMeters() * activePixelCount();
        return MicroNanoscaleCircuitEngine.evaluateTrace(el, scale, lengthMeters, temperatureKelvin);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByteArray("Pixels", pixels.toByteArray());
        tag.putString("Element", conductorElement);
        tag.putString("Scale", scale.name());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        pixels.clear();
        if (tag.contains("Pixels")) {
            BitSet loaded = BitSet.valueOf(tag.getByteArray("Pixels"));
            pixels.or(loaded);
        }
        if (tag.contains("Element")) {
            conductorElement = tag.getString("Element");
        }
        if (tag.contains("Scale")) {
            try {
                scale = ConductorScale.valueOf(tag.getString("Scale"));
            } catch (IllegalArgumentException ignored) {
                scale = ConductorScale.VOXEL_PIXEL;
            }
        }
    }

    private static int clamp(int coord) {
        return Math.max(0, Math.min(GRID_SIZE - 1, coord));
    }
}
