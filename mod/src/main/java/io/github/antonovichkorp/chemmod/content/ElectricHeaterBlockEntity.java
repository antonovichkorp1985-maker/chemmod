package io.github.antonovichkorp.chemmod.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

public class ElectricHeaterBlockEntity extends BlockEntity {
    private static final int CAPACITY = 10000;
    private static final int MAX_TRANSFER = 500;
    private static final double RESISTANCE_OHMS = 10.0;
    private static final double MAX_TEMPERATURE_C = 1200.0;
    private static final double HEAT_LOSS_PER_TICK = 0.5;

    private int energyStored = 0;

    private double currentTemperatureC = 20.0;
    private double lastPowerWatts = 0.0;
    private boolean networkInitialized = false;
    private int voltageNode = 0;
    private int groundNode = 1;

    public ElectricHeaterBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.ELECTRIC_HEATER.get(), pos, state);
    }

    public int getEnergyStored() {
        return energyStored;
    }

    public int getMaxEnergyStored() {
        return CAPACITY;
    }

    public int extractEnergy(int maxExtract, boolean simulate) {
        int extracted = Math.min(energyStored, Math.min(maxExtract, MAX_TRANSFER));
        if (!simulate) {
            energyStored -= extracted;
            setChanged();
        }
        return extracted;
    }

    public int receiveEnergy(int maxReceive, boolean simulate) {
        int received = Math.min(CAPACITY - energyStored, Math.min(maxReceive, MAX_TRANSFER));
        if (!simulate) {
            energyStored += received;
            setChanged();
        }
        return received;
    }

    public double getTemperatureC() {
        return currentTemperatureC;
    }

    public double getPowerWatts() {
        return lastPowerWatts;
    }

    public void ensureNetwork(Level level) {
        if (networkInitialized) return;
        networkInitialized = true;
        setChanged();
    }

    public void consumeEnergy() {
        if (!networkInitialized) return;
        int energyStored = getEnergyStored();
        if (energyStored <= 0) {
            coolDown();
            return;
        }

        int maxConsume = MAX_TRANSFER;
        int consumed = extractEnergy(maxConsume, false);
        if (consumed > 0) {
            lastPowerWatts = consumed * 10.0;
            currentTemperatureC += lastPowerWatts * 0.01;
            if (currentTemperatureC > MAX_TEMPERATURE_C) {
                currentTemperatureC = MAX_TEMPERATURE_C;
            }
        } else {
            coolDown();
        }
    }

    private void coolDown() {
        lastPowerWatts = 0.0;
        currentTemperatureC -= HEAT_LOSS_PER_TICK;
        if (currentTemperatureC < 20.0) {
            currentTemperatureC = 20.0;
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("temperature_c", currentTemperatureC);
        tag.putDouble("power_watts", lastPowerWatts);
        tag.putInt("energy", energyStored);
        tag.putInt("voltage_node", voltageNode);
        tag.putInt("ground_node", groundNode);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        currentTemperatureC = tag.getDouble("temperature_c");
        lastPowerWatts = tag.getDouble("power_watts");
        energyStored = tag.getInt("energy");
        voltageNode = tag.getInt("voltage_node");
        groundNode = tag.getInt("ground_node");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}