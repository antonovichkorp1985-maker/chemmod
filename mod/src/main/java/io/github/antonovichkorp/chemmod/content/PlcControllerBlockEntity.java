package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.electrical.ElectricalNetwork;
import io.github.antonovichkorp.chemmod.core.electrical.ElectricalNetworkKt;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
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

import java.util.ArrayList;
import java.util.List;

public class PlcControllerBlockEntity extends BlockEntity {
    private static final int MAX_RULES = 32;

    private final List<PlcRule> rules = new ArrayList<>();
    private final List<Boolean> ruleLastStates = new ArrayList<>();
    private int activeRules = 0;

    public PlcControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.PLC_CONTROLLER.get(), pos, state);
    }

    public void addRule(PlcRule rule) {
        if (rules.size() >= MAX_RULES) throw new IllegalStateException("PLC rule limit reached: " + MAX_RULES);
        rules.add(rule);
        ruleLastStates.add(false);
        activeRules++;
        setChanged();
    }

    public void removeRule(int index) {
        if (index < 0 || index >= rules.size()) throw new IndexOutOfBoundsException("Rule index out of range: " + index);
        rules.remove(index);
        ruleLastStates.remove(index);
        activeRules--;
        setChanged();
    }

    public PlcRule getRule(int index) {
        return rules.get(index);
    }

    public int getRuleCount() {
        return rules.size();
    }

    public boolean getRuleLastState(int index) {
        return ruleLastStates.get(index);
    }

    public void tick(Level level) {
        if (level.isClientSide()) return;
        if (rules.isEmpty()) return;

        for (int i = 0; i < rules.size(); i++) {
            PlcRule rule = rules.get(i);
            boolean lastState = ruleLastStates.get(i);
            double inputValue = readInput(level, rule);
            boolean newState = rule.evaluate(inputValue, lastState);
            ruleLastStates.set(i, newState);
            if (newState != lastState) {
                applyOutput(level, rule, newState);
                setChanged();
            }
        }
    }

    private double readInput(Level level, PlcRule rule) {
        switch (rule.inputType()) {
            case GAS_PRESSURE, GAS_COMBUSTIBLE, GAS_TOXIC -> {
                var gasField = level.getData(ChemAttachments.GAS_FIELD.get());
                if (gasField == null) return 0.0;
                GasSensorReader.SensorReading reading = GasSensorReader.read(
                    gasField.field(), gasField.cellOf(new BlockPos(rule.inputX(), rule.inputY(), rule.inputZ())));
                return switch (rule.inputType()) {
                    case GAS_PRESSURE -> reading.pressurePascals();
                    case GAS_COMBUSTIBLE -> reading.combustibleMoleFraction();
                    case GAS_TOXIC -> reading.toxicMoleFraction();
                    default -> 0.0;
                };
            }
            case TEMP_BODY -> {
                BlockEntity be = level.getBlockEntity(new BlockPos(rule.inputX(), rule.inputY(), rule.inputZ()));
                if (be instanceof ThermoSensorBlockEntity tse) return tse.bodyTemperatureKelvin();
                return ApparatusThermalModel.AMBIENT_TEMPERATURE_KELVIN;
            }
            case TEMP_AMBIENT -> {
                return ApparatusThermalModel.AMBIENT_TEMPERATURE_KELVIN;
            }
            case TELEMETRY -> {
                BlockEntity be = level.getBlockEntity(new BlockPos(rule.inputX(), rule.inputY(), rule.inputZ()));
                if (be instanceof TelemetryChannelBlockEntity tc) return tc.getChannelValue(rule.telemetryChannel());
                return 0.0;
            }
            default -> {
                return 0.0;
            }
        }
    }

    private void applyOutput(Level level, PlcRule rule, boolean active) {
        double value = active ? rule.onValue() : rule.offValue();
        BlockEntity be = level.getBlockEntity(new BlockPos(rule.outputX(), rule.outputY(), rule.outputZ()));
        if (be == null) return;
        switch (rule.outputType()) {
            case RELAY_VOLTAGE -> {
                if (be instanceof RelayContactorBlockEntity rce) rce.updateCoilVoltage(value);
            }
            case VALVE_VOLTAGE -> {
                if (be instanceof ElectricValveBlockEntity eve) eve.setControlVoltage(value);
            }
            case CABLE_VOLTAGE -> {
                if (be instanceof ShieldedCableTerminalBlockEntity sct) sct.updateVoltage(value);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        CompoundTag rulesTag = new CompoundTag();
        for (int i = 0; i < rules.size(); i++) {
            PlcRule rule = rules.get(i);
            CompoundTag ruleTag = new CompoundTag();
            ruleTag.putInt("input_x", rule.inputX());
            ruleTag.putInt("input_y", rule.inputY());
            ruleTag.putInt("input_z", rule.inputZ());
            ruleTag.putString("input_type", rule.inputType().toStringId());
            ruleTag.putInt("telemetry_channel", rule.telemetryChannel());
            ruleTag.putString("operator", rule.op().toStringId());
            ruleTag.putDouble("threshold", rule.threshold());
            ruleTag.putDouble("hysteresis", rule.hysteresis());
            ruleTag.putInt("output_x", rule.outputX());
            ruleTag.putInt("output_y", rule.outputY());
            ruleTag.putInt("output_z", rule.outputZ());
            ruleTag.putString("output_type", rule.outputType().toStringId());
            ruleTag.putDouble("on_value", rule.onValue());
            ruleTag.putDouble("off_value", rule.offValue());
            ruleTag.putBoolean("enabled", rule.enabled());
            rulesTag.put("rule_" + i, ruleTag);
        }
        tag.put("rules", rulesTag);
        tag.putInt("active_rules", activeRules);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        rules.clear();
        ruleLastStates.clear();
        activeRules = 0;
        if (tag.contains("rules")) {
            CompoundTag rulesTag = tag.getCompound("rules");
            for (String key : rulesTag.getAllKeys()) {
                if (!key.startsWith("rule_")) continue;
                CompoundTag ruleTag = rulesTag.getCompound(key);
                PlcRule rule = new PlcRule(
                    ruleTag.getInt("input_x"),
                    ruleTag.getInt("input_y"),
                    ruleTag.getInt("input_z"),
                    PlcInputType.fromString(ruleTag.getString("input_type")),
                    ruleTag.getInt("telemetry_channel"),
                    PlcOperator.fromString(ruleTag.getString("operator")),
                    ruleTag.getDouble("threshold"),
                    ruleTag.getDouble("hysteresis"),
                    ruleTag.getInt("output_x"),
                    ruleTag.getInt("output_y"),
                    ruleTag.getInt("output_z"),
                    PlcOutputType.fromString(ruleTag.getString("output_type")),
                    ruleTag.getDouble("on_value"),
                    ruleTag.getDouble("off_value"),
                    ruleTag.getBoolean("enabled")
                );
                rules.add(rule);
                ruleLastStates.add(false);
                activeRules++;
            }
        }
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
