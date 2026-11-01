package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.electrical.ElectricalNetwork;
import io.github.antonovichkorp.chemmod.core.electrical.ElectricalNetworkKt;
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

import java.util.HashMap;
import java.util.Map;

public class TelemetryChannelBlockEntity extends BlockEntity {
    private static final int MAX_CHANNELS = 8;
    private static final double CARRIER_FREQUENCY_HZ = 10000.0; // 10 kHz carrier
    private static final double BAUD_RATE = 9600.0;

    private final Map<Integer, Double> channelValues = new HashMap<>();
    private final Map<Integer, String> channelLabels = new HashMap<>();
    private boolean networkInitialized = false;
    private int signalNode = 0;
    private int groundNode = 1;
    private ElectricalNetwork network;

    public TelemetryChannelBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.TELEMETRY_CHANNEL.get(), pos, state);
    }

    public void ensureNetwork(Level level) {
        if (networkInitialized) return;
        network = ElectricalNetworkKt.electricalNetwork(2, 1);
        network.addResistor(signalNode, groundNode, 100.0); // Modem input impedance
        networkInitialized = true;
        setChanged();
    }

    public void setChannelValue(int channel, double value, String label) {
        if (channel < 0 || channel >= MAX_CHANNELS) return;
        channelValues.put(channel, value);
        channelLabels.put(channel, label);
        setChanged();
    }

    public double getChannelValue(int channel) {
        return channelValues.getOrDefault(channel, 0.0);
    }

    public String getChannelLabel(int channel) {
        return channelLabels.getOrDefault(channel, "ch" + channel);
    }

    public int getActiveChannelCount() {
        return channelValues.size();
    }

    public void transmitTelemetry(Level level) {
        if (!networkInitialized) return;
        // Modulate carrier with channel data (simplified: sum of values as amplitude)
        double totalSignal = 0.0;
        for (double v : channelValues.values()) {
            totalSignal += Math.abs(v);
        }
        // Inject small AC signal on top of DC
        network.addVoltageSource(signalNode, groundNode, totalSignal * 0.1, 100.0);
        network.solve();
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        CompoundTag channelsTag = new CompoundTag();
        for (Map.Entry<Integer, Double> entry : channelValues.entrySet()) {
            channelsTag.putDouble("ch_" + entry.getKey(), entry.getValue());
        }
        tag.put("channels", channelsTag);
        CompoundTag labelsTag = new CompoundTag();
        for (Map.Entry<Integer, String> entry : channelLabels.entrySet()) {
            labelsTag.putString("lbl_" + entry.getKey(), entry.getValue());
        }
        tag.put("labels", labelsTag);
        tag.putInt("signal_node", signalNode);
        tag.putInt("ground_node", groundNode);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        channelValues.clear();
        channelLabels.clear();
        if (tag.contains("channels")) {
            CompoundTag channelsTag = tag.getCompound("channels");
            for (String key : channelsTag.getAllKeys()) {
                if (key.startsWith("ch_")) {
                    int ch = Integer.parseInt(key.substring(3));
                    channelValues.put(ch, channelsTag.getDouble(key));
                }
            }
        }
        if (tag.contains("labels")) {
            CompoundTag labelsTag = tag.getCompound("labels");
            for (String key : labelsTag.getAllKeys()) {
                if (key.startsWith("lbl_")) {
                    int ch = Integer.parseInt(key.substring(4));
                    channelLabels.put(ch, labelsTag.getString(key));
                }
            }
        }
        signalNode = tag.getInt("signal_node");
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