package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.electrical.*;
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

public class RelayContactorBlockEntity extends BlockEntity {
    private static final double COIL_VOLTAGE_RATED = 24.0; // 24V coil
    private static final double COIL_RESISTANCE_OHMS = 120.0; // 24V / 0.2A
    private static final double MAIN_CONTACT_RESISTANCE_OHMS = 0.001; // Very low when closed
    private static final double COIL_PULL_IN_VOLTS = 18.0; // Minimum to pull in
    private static final double COIL_DROP_OUT_VOLTS = 6.0; // Voltage below which it drops out

    private boolean mainContactsClosed = false;
    private double lastCoilVoltage = 0.0;
    private boolean networkInitialized = false;
    private int coilNode = 0;
    private int coilGroundNode = 1;
    private int mainNodeA = 2;
    private int mainNodeB = 3;
    private ElectricalNetwork network;

    public RelayContactorBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.RELAY_CONTACTOR.get(), pos, state);
    }

    public void ensureNetwork(Level level) {
        if (networkInitialized) return;
        network = ElectricalNetworkKt.electricalNetwork(4, 1);
        network.addResistor(coilNode, coilGroundNode, COIL_RESISTANCE_OHMS);
        network.addResistor(mainNodeA, mainNodeB, 1e9); // Open contact = near infinite resistance
        networkInitialized = true;
        setChanged();
    }

    public void updateCoilVoltage(double volts) {
        if (!networkInitialized) return;
        lastCoilVoltage = volts;

        // Coil energized logic with hysteresis
        boolean shouldClose = volts >= COIL_PULL_IN_VOLTS;
        boolean shouldOpen = volts <= COIL_DROP_OUT_VOLTS;

        if (shouldClose && !mainContactsClosed) {
            mainContactsClosed = true;
            // Replace open resistance with closed resistance
            network = ElectricalNetworkKt.electricalNetwork(4, 1);
            network.addResistor(coilNode, coilGroundNode, COIL_RESISTANCE_OHMS);
            network.addResistor(mainNodeA, mainNodeB, MAIN_CONTACT_RESISTANCE_OHMS);
        } else if (shouldOpen && mainContactsClosed) {
            mainContactsClosed = false;
            network = ElectricalNetworkKt.electricalNetwork(4, 1);
            network.addResistor(coilNode, coilGroundNode, COIL_RESISTANCE_OHMS);
            network.addResistor(mainNodeA, mainNodeB, 1e9);
        }

        if (networkInitialized) {
            network.solve();
            setChanged();
        }
    }

    public boolean getMainContactsClosed() {
        return mainContactsClosed;
    }

    public double getCoilVoltage() {
        return lastCoilVoltage;
    }

    public double getCoilCurrentAmps() {
        if (!networkInitialized) return 0.0;
        double[] V = network.solve();
        return (V[coilNode] - V[coilGroundNode]) / COIL_RESISTANCE_OHMS;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("main_contacts_closed", mainContactsClosed);
        tag.putDouble("last_coil_voltage", lastCoilVoltage);
        tag.putInt("coil_node", coilNode);
        tag.putInt("coil_ground_node", coilGroundNode);
        tag.putInt("main_node_a", mainNodeA);
        tag.putInt("main_node_b", mainNodeB);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        mainContactsClosed = tag.getBoolean("main_contacts_closed");
        lastCoilVoltage = tag.getDouble("last_coil_voltage");
        coilNode = tag.getInt("coil_node");
        coilGroundNode = tag.getInt("coil_ground_node");
        mainNodeA = tag.getInt("main_node_a");
        mainNodeB = tag.getInt("main_node_b");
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