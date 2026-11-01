package io.github.antonovichkorp.chemmod.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class ThermoSensorBlockEntity extends BlockEntity {
    private double bodyTemperatureKelvin = ApparatusThermalModel.AMBIENT_TEMPERATURE_KELVIN;

    public ThermoSensorBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.THERMO_SENSOR.get(), pos, state);
    }

    public void tick(Level level) {
        if (level.isClientSide()) return;
        bodyTemperatureKelvin = ApparatusThermalModel.advance(
            bodyTemperatureKelvin, 1.0, null);
    }

    public double bodyTemperatureKelvin() { return bodyTemperatureKelvin; }
    public double environmentTemperatureKelvin() {
        return ApparatusThermalModel.AMBIENT_TEMPERATURE_KELVIN;
    }

    public int getSignalStrength() {
        double ambientTemp = ApparatusThermalModel.AMBIENT_TEMPERATURE_KELVIN;
        double delta = bodyTemperatureKelvin - ambientTemp;
        if (delta <= 0.0) return 0;
        if (delta >= 10.0) return 15;
        return (int) (delta * 15.0 / 10.0);
    }

    public void setBodyTemperatureKelvin(double temperature) {
        this.bodyTemperatureKelvin = temperature;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("body_temperature_kelvin", bodyTemperatureKelvin);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        bodyTemperatureKelvin = tag.getDouble("body_temperature_kelvin");
    }
}