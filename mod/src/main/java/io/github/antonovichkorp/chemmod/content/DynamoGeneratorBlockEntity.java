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

public class DynamoGeneratorBlockEntity extends BlockEntity {
    private static final int CAPACITY = 10000;
    private static final int MAX_TRANSFER = 500;
    private static final double VOLTS_PER_RPM = 0.1;
    private static final double INTERNAL_RESISTANCE_OHMS = 0.5;

    private int energyStored = 0;

    private double currentRpm = 0.0;
    private double lastEmfVolts = 0.0;
    private boolean networkInitialized = false;
    private int voltageNode = 0;
    private int groundNode = 1;

    public DynamoGeneratorBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.DYNAMO_GENERATOR.get(), pos, state);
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

    public void setRpm(double rpm) {
        this.currentRpm = Math.max(0.0, rpm);
        updateEmf();
        setChanged();
    }

    public double getRpm() {
        return currentRpm;
    }

    public double getEmfVolts() {
        return lastEmfVolts;
    }

    private void updateEmf() {
        lastEmfVolts = currentRpm * VOLTS_PER_RPM;
    }

    public void ensureNetwork(Level level) {
        if (networkInitialized) return;
        networkInitialized = true;
        setChanged();
    }

    public void generateEnergy() {
        if (!networkInitialized || currentRpm <= 0.0) return;
        double powerWatts = lastEmfVolts * lastEmfVolts / INTERNAL_RESISTANCE_OHMS;
        int feGenerated = (int) (powerWatts * 0.1);
        if (feGenerated > 0) {
            receiveEnergy(feGenerated, false);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("rpm", currentRpm);
        tag.putDouble("emf_volts", lastEmfVolts);
        tag.putInt("energy", energyStored);
        tag.putInt("voltage_node", voltageNode);
        tag.putInt("ground_node", groundNode);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        currentRpm = tag.getDouble("rpm");
        lastEmfVolts = tag.getDouble("emf_volts");
        energyStored = tag.getInt("energy");
        voltageNode = tag.getInt("voltage_node");
        groundNode = tag.getInt("ground_node");
        updateEmf();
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