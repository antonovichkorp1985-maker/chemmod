package io.github.antonovichkorp.chemmod.electrical;

import io.github.antonovichkorp.chemmod.core.electrical.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

public class ElectricalNetworkData {
    private final int nodeCount;
    private final int groundNodeId;
    private final List<BranchData> branches = new ArrayList<>();

    public ElectricalNetworkData(ElectricalNetwork network, int groundNodeId) {
        this.nodeCount = network.getNodeCount();
        this.groundNodeId = groundNodeId;
        for (Branch branch : network.getBranches()) {
            branches.add(BranchData.fromBranch(branch));
        }
    }

    public int getNodeCount() {
        return nodeCount;
    }

    public int getGroundNodeId() {
        return groundNodeId;
    }

    public List<BranchData> getBranches() {
        return List.copyOf(branches);
    }

    public CompoundTag serialize(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("node_count", nodeCount);
        tag.putInt("ground_node_id", groundNodeId);

        ListTag branchTags = new ListTag();
        for (BranchData branch : branches) {
            branchTags.add(branch.serialize());
        }
        tag.put("branches", branchTags);
        return tag;
    }

    @SuppressWarnings("unchecked")
    public static ElectricalNetworkData deserialize(CompoundTag tag, HolderLookup.Provider registries) {
        int nodeCount = tag.getInt("node_count");
        int groundNodeId = tag.getInt("ground_node_id");

        ElectricalNetworkData data = new ElectricalNetworkData(nodeCount, groundNodeId);
        ListTag branchTags = tag.getList("branches", Tag.TAG_COMPOUND);
        for (Tag rawNet : branchTags) {
            CompoundTag branchTag = (CompoundTag) rawNet;
            BranchData branch = BranchData.deserialize(branchTag);
            data.branches.add(branch);
        }
        return data;
    }

    private ElectricalNetworkData(int nodeCount, int groundNodeId) {
        this.nodeCount = nodeCount;
        this.groundNodeId = groundNodeId;
    }

    public ElectricalNetwork toNetwork() {
        ElectricalNetwork network = ElectricalNetworkKt.electricalNetwork(nodeCount, groundNodeId);
        for (BranchData branch : branches) {
            branch.applyToNetwork(network);
        }
        return network;
    }
}