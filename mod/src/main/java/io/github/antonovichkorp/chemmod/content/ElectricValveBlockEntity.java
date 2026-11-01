package io.github.antonovichkorp.chemmod.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class ElectricValveBlockEntity extends BlockEntity {
    private static final double ACTUATION_VOLTAGE_MIN = 12.0;
    private static final double ACTUATION_VOLTAGE_MAX = 48.0;
    private static final double MAX_FLOW_MOLES_PER_TICK = 0.01; // Max flow rate when fully open

    private double valvePosition = 0.0; // 0.0 = closed, 1.0 = fully open
    private double targetPosition = 0.0;
    private double controlVoltage = 0.0;
    private Direction gasInputFace = Direction.DOWN;
    private Direction gasOutputFace = Direction.UP;

    public ElectricValveBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.ELECTRIC_VALVE.get(), pos, state);
    }

    public void setControlVoltage(double volts) {
        controlVoltage = Math.max(0.0, volts);
        if (controlVoltage >= ACTUATION_VOLTAGE_MIN) {
            targetPosition = Math.min(1.0, (controlVoltage - ACTUATION_VOLTAGE_MIN) / (ACTUATION_VOLTAGE_MAX - ACTUATION_VOLTAGE_MIN));
        } else {
            targetPosition = 0.0;
        }
        setChanged();
    }

    public void tick(Level level) {
        if (level.isClientSide()) return;

        // Smooth valve movement
        double delta = targetPosition - valvePosition;
        if (Math.abs(delta) > 0.01) {
            valvePosition += delta * 0.1; // 10% per tick
            setChanged();
        } else {
            valvePosition = targetPosition;
        }

        // Transfer gas if valve is open
        if (valvePosition > 0.01 && level instanceof ServerLevel serverLevel) {
            var gasField = level.getData(ChemAttachments.GAS_FIELD.get());
            if (gasField == null) return;
            BlockPos inputPos = worldPosition.relative(gasInputFace);
            BlockPos outputPos = worldPosition.relative(gasOutputFace);

            double flowRate = MAX_FLOW_MOLES_PER_TICK * valvePosition;

            // Try to pull from input cell
            GasCell inputCell = gasField.cellOf(inputPos);
            List<GasMolecularAmount> amounts = gasField.molecularContentsIn(inputCell);
            for (GasMolecularAmount amount : amounts) {
                double transferMoles = Math.min(amount.getMoles(), flowRate);
                if (transferMoles > 0.0) {
                    // Remove from input by setting to remaining amount
                    String speciesKey = io.github.antonovichkorp.chemmod.core.gas.GasField.Companion.identityKey(amount.getMolecule());
                    gasField.field().setMoles(inputCell, speciesKey, amount.getMoles() - transferMoles);
                    // Add to output cell
                    GasCell outputCell = gasField.cellOf(outputPos);
                    gasField.field().addMoles(outputCell, amount.getMolecule(), transferMoles);
                    flowRate -= transferMoles;
                    if (flowRate <= 0.0) break;
                }
            }
        }
    }

    public double getValvePosition() {
        return valvePosition;
    }

    public double getControlVoltage() {
        return controlVoltage;
    }

    public void setGasInputFace(Direction face) {
        this.gasInputFace = face;
    }

    public void setGasOutputFace(Direction face) {
        this.gasOutputFace = face;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("valve_position", valvePosition);
        tag.putDouble("target_position", targetPosition);
        tag.putDouble("control_voltage", controlVoltage);
        tag.putInt("input_face", gasInputFace.get3DDataValue());
        tag.putInt("output_face", gasOutputFace.get3DDataValue());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        valvePosition = tag.getDouble("valve_position");
        targetPosition = tag.getDouble("target_position");
        controlVoltage = tag.getDouble("control_voltage");
        gasInputFace = Direction.from3DDataValue(tag.getInt("input_face"));
        gasOutputFace = Direction.from3DDataValue(tag.getInt("output_face"));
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