package io.github.antonovichkorp.chemmod.electrical;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.electrical.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

public class ElectricalNetworkSavedData extends SavedData {
    private static final String DATA_FILE = "chemmod_electrical_networks";
    private static final int CURRENT_SCHEMA = 1;
    private static final String NETWORK_KEY = "networks";

    private static final SavedData.Factory<ElectricalNetworkSavedData> FACTORY = new SavedData.Factory<>(
        ElectricalNetworkSavedData::new,
        ElectricalNetworkSavedData::load
    );

    private final List<ElectricalNetworkData> networks = new ArrayList<>();

    private ElectricalNetworkSavedData() {}

    private ElectricalNetworkSavedData(List<ElectricalNetworkData> networks) {
        this.networks.addAll(networks);
    }

    public static ElectricalNetworkSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_FILE);
    }

    public void addNetwork(ElectricalNetwork network, int groundNodeId) {
        networks.add(new ElectricalNetworkData(network, groundNodeId));
        setDirty();
    }

    public ElectricalNetworkData getNetwork(int index) {
        if (index >= 0 && index < networks.size()) {
            return networks.get(index);
        }
        return null;
    }

    public int networkCount() {
        return networks.size();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", CURRENT_SCHEMA);
        ListTag serialized = new ListTag();
        for (ElectricalNetworkData netData : networks) {
            serialized.add(netData.serialize(registries));
        }
        tag.put(NETWORK_KEY, serialized);
        return tag;
    }

    @SuppressWarnings("unchecked")
    public static ElectricalNetworkSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        int schema = tag.contains("schema_version", Tag.TAG_INT) ? tag.getInt("schema_version") : 1;
        if (schema != CURRENT_SCHEMA) {
            throw new IllegalArgumentException("Unsupported ChemMod electrical network schema: " + schema);
        }

        List<ElectricalNetworkData> loaded = new ArrayList<>();
        ListTag serialized = tag.getList(NETWORK_KEY, Tag.TAG_COMPOUND);
        for (Tag rawNet : serialized) {
            CompoundTag netTag = (CompoundTag) rawNet;
            ElectricalNetworkData data = ElectricalNetworkData.deserialize(netTag, registries);
            loaded.add(data);
        }
        return new ElectricalNetworkSavedData(loaded);
    }
}