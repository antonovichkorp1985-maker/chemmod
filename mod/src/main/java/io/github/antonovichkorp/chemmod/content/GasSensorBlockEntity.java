package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class GasSensorBlockEntity extends BlockEntity {
    private double pressurePascals = 0.0;
    private double combustibleMoleFraction = 0.0;
    private double toxicMoleFraction = 0.0;

    public GasSensorBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.GAS_SENSOR.get(), pos, state);
    }

    public void tick(Level level) {
        if (level.isClientSide()) return;
        var gasField = level.getData(ChemAttachments.GAS_FIELD.get());
        if (gasField == null) {
            this.combustibleMoleFraction = 0.0;
            return;
        }
        GasSensorReader.SensorReading reading = GasSensorReader.read(
            gasField.field(), gasField.cellOf(worldPosition));
        this.pressurePascals = reading.pressurePascals();
        this.combustibleMoleFraction = reading.combustibleMoleFraction();
        this.toxicMoleFraction = reading.toxicMoleFraction();
    }

    public double pressurePascals() { return pressurePascals; }
    public double combustibleMoleFraction() { return combustibleMoleFraction; }
    public double toxicMoleFraction() { return toxicMoleFraction; }

    public int getSignalStrength() {
        return (int) Math.min(15.0, combustibleMoleFraction * 15.0);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("pressure_pascals", pressurePascals);
        tag.putDouble("combustible_mole_fraction", combustibleMoleFraction);
        tag.putDouble("toxic_mole_fraction", toxicMoleFraction);
        tag.putInt("sensor_signal", getSignalStrength());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        pressurePascals = tag.getDouble("pressure_pascals");
        combustibleMoleFraction = tag.getDouble("combustible_mole_fraction");
        toxicMoleFraction = tag.getDouble("toxic_mole_fraction");
        if (tag.contains("sensor_signal")) {
            // signal loaded from NBT, but getSignalStrength() will recompute from current gas
        }
    }
}