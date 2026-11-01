package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.material.MaterialProcessExports;
import io.github.antonovichkorp.chemmod.core.material.MaterialTransitionSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class ReflowOvenBlockEntity extends BlockEntity {
    private static final List<MaterialTransitionSpec> REFLOW_TRANSITIONS =
        MaterialProcessExports.bundledReflowTransitions();

    public ReflowOvenBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.REFLOW_OVEN.get(), pos, state);
    }

    public boolean canReflow(MaterialBatchContents batch) {
        if (batch == null) return false;
        for (MaterialTransitionSpec spec : REFLOW_TRANSITIONS) {
            if (spec.getMaterialId().equals(batch.materialId())
                && spec.getInputForm().equals(batch.form())) {
                return true;
            }
        }
        return false;
    }

    public MaterialBatchContents reflow(MaterialBatchContents batch) {
        if (batch == null || !canReflow(batch)) return null;
        for (MaterialTransitionSpec spec : REFLOW_TRANSITIONS) {
            if (spec.getMaterialId().equals(batch.materialId())
                && spec.getInputForm().equals(batch.form())) {
                return new MaterialBatchContents(
                    batch.materialId(),
                    spec.getOutputForm(),
                    batch.massMicrograms(),
                    batch.primaryMassMicrograms(),
                    batch.impurityMassMicrograms()
                );
            }
        }
        return null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
    }

    @Override
    public void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    public static Component transitionName(MaterialTransitionSpec spec) {
        return Component.translatable("process.chemmod.reflow", spec.getInputForm(), spec.getOutputForm());
    }
}
