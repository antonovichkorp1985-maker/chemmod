package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.electrical.GalvanicCellModel;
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

public class GalvanicBatteryBlockEntity extends BlockEntity {
    private String cathodeMaterial = "Cu";
    private String anodeMaterial = "Zn";
    private double currentAmps = 0.0;
    private double lastEmfVolts = 0.0;

    public GalvanicBatteryBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.GALVANIC_BATTERY.get(), pos, state);
    }

    public void setElectrodes(String cathode, String anode) {
        this.cathodeMaterial = cathode;
        this.anodeMaterial = anode;
        updateEmf();
        setChanged();
    }

    private void updateEmf() {
        GalvanicCellModel.CellResult result = GalvanicCellModel.INSTANCE.assessCell(cathodeMaterial, anodeMaterial, currentAmps, 2);
        if (result != null) {
            lastEmfVolts = result.getEmfVolts();
        }
    }

    public double getEmfVolts() {
        return lastEmfVolts;
    }

    public void setCurrentAmps(double amps) {
        this.currentAmps = amps;
        updateEmf();
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("cathode", cathodeMaterial);
        tag.putString("anode", anodeMaterial);
        tag.putDouble("current_amps", currentAmps);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        cathodeMaterial = tag.getString("cathode");
        anodeMaterial = tag.getString("anode");
        currentAmps = tag.getDouble("current_amps");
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