package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.electrical.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public class FePowerGatewayBlockEntity extends BlockEntity {
    public static final double VOLTS_PER_FE_PER_TICK = 1.0;
    public static final double FE_PER_TICK_PER_VOLT = 0.1;

    private ElectricalNetwork network;
    private int voltageNode = 0;
    private int groundNode = 1;
    private boolean networkInitialized = false;

    public FePowerGatewayBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.FE_POWER_GATEWAY.get(), pos, state);
    }

    public void ensureNetwork(Level level) {
        if (networkInitialized) return;
        network = ElectricalNetworkKt.electricalNetwork(2, 1);
        network.addVoltageSource(voltageNode, groundNode, 0.0, 1.0);
        networkInitialized = true;
        setChanged();
    }

    public void updateEnergyStorage(double feReceived) {
        if (!networkInitialized) return;
        double volts = feReceived * VOLTS_PER_FE_PER_TICK;
        network.addVoltageSource(voltageNode, groundNode, volts, 1.0);
        double[] result = network.solve();
        setChanged();
    }

    public double getNetworkVoltage() {
        if (!networkInitialized) return 0.0;
        double[] V = network.solve();
        return V[voltageNode];
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("voltage_node", voltageNode);
        tag.putInt("ground_node", groundNode);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        voltageNode = tag.getInt("voltage_node");
        groundNode = tag.getInt("ground_node");
    }
}