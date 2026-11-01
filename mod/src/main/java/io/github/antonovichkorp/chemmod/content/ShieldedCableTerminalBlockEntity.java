package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.electrical.CablePhysics;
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

public class ShieldedCableTerminalBlockEntity extends BlockEntity {
    private static final double INSULATION_RESISTANCE_OHMS_PER_M = 1e12; // Very high insulation resistance
    private static final double SHIELD_CAPACITANCE_F_PER_M = 100e-12; // 100 pF/m shield capacitance
    private static final double MAX_VOLTAGE_RATING = 1000.0; // 1kV rating

    private double cableLengthM = 1.0;
    private double lastVoltage = 0.0;
    private double leakageCurrent = 0.0;
    private boolean shieldGrounded = true;

    public ShieldedCableTerminalBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.SHIELDED_CABLE_TERMINAL.get(), pos, state);
    }

    public void setCableLength(double lengthM) {
        this.cableLengthM = Math.max(0.1, lengthM);
        setChanged();
    }

    public void setShieldGrounded(boolean grounded) {
        this.shieldGrounded = grounded;
        setChanged();
    }

    public void updateVoltage(double volts) {
        lastVoltage = volts;
        // Calculate leakage current through insulation
        double insulationR = INSULATION_RESISTANCE_OHMS_PER_M * cableLengthM;
        leakageCurrent = volts / insulationR;
        setChanged();
    }

    public double getLeakageCurrent() {
        return leakageCurrent;
    }

    public double getShieldCapacitance() {
        return SHIELD_CAPACITANCE_F_PER_M * cableLengthM;
    }

    public double getVoltageRating() {
        return MAX_VOLTAGE_RATING;
    }

    public boolean isOvervoltage(double volts) {
        return Math.abs(volts) > MAX_VOLTAGE_RATING;
    }

    public double getInsulationResistance() {
        return INSULATION_RESISTANCE_OHMS_PER_M * cableLengthM;
    }

    public double getDcResistancePerMetre() {
        return CablePhysics.INSTANCE.resistancePerMetre(false); // Insulated conductor
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("cable_length_m", cableLengthM);
        tag.putDouble("last_voltage", lastVoltage);
        tag.putDouble("leakage_current", leakageCurrent);
        tag.putBoolean("shield_grounded", shieldGrounded);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        cableLengthM = tag.getDouble("cable_length_m");
        lastVoltage = tag.getDouble("last_voltage");
        leakageCurrent = tag.getDouble("leakage_current");
        shieldGrounded = tag.getBoolean("shield_grounded");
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