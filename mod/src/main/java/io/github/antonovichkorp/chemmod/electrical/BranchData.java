package io.github.antonovichkorp.chemmod.electrical;

import io.github.antonovichkorp.chemmod.core.electrical.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public class BranchData {
    private final BranchType type;
    private final int fromNode;
    private final int toNode;
    private final int secondaryFromNode;
    private final int secondaryToNode;
    private final double turnsRatio;
    private final double rPrimaryOhm;
    private final double rSecondaryOhm;
    private final double gCoreSiemens;
    private final double sRatedVA;
    private final double resistance;
    private final double emf;
    private final double internalResistance;
    private final double ratedA;
    private final double iTripInstantA;
    private final double thermalConstantA2S;

    public enum BranchType {
        RESISTOR, VOLTAGE_SOURCE, TRANSFORMER, CIRCUIT_BREAKER
    }

    public BranchData(BranchType type, int fromNode, int toNode,
                      int secondaryFromNode, int secondaryToNode,
                      double turnsRatio, double rPrimaryOhm, double rSecondaryOhm,
                      double gCoreSiemens, double sRatedVA,
                      double resistance, double emf, double internalResistance,
                      double ratedA, double iTripInstantA, double thermalConstantA2S) {
        this.type = type;
        this.fromNode = fromNode;
        this.toNode = toNode;
        this.secondaryFromNode = secondaryFromNode;
        this.secondaryToNode = secondaryToNode;
        this.turnsRatio = turnsRatio;
        this.rPrimaryOhm = rPrimaryOhm;
        this.rSecondaryOhm = rSecondaryOhm;
        this.gCoreSiemens = gCoreSiemens;
        this.sRatedVA = sRatedVA;
        this.resistance = resistance;
        this.emf = emf;
        this.internalResistance = internalResistance;
        this.ratedA = ratedA;
        this.iTripInstantA = iTripInstantA;
        this.thermalConstantA2S = thermalConstantA2S;
    }

    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", type.name());
        tag.putInt("from_node", fromNode);
        tag.putInt("to_node", toNode);
        tag.putInt("secondary_from_node", secondaryFromNode);
        tag.putInt("secondary_to_node", secondaryToNode);
        tag.putDouble("turns_ratio", turnsRatio);
        tag.putDouble("r_primary_ohm", rPrimaryOhm);
        tag.putDouble("r_secondary_ohm", rSecondaryOhm);
        tag.putDouble("g_core_siemens", gCoreSiemens);
        tag.putDouble("s_rated_va", sRatedVA);
        tag.putDouble("resistance", resistance);
        tag.putDouble("emf", emf);
        tag.putDouble("internal_resistance", internalResistance);
        tag.putDouble("rated_a", ratedA);
        tag.putDouble("i_trip_instant_a", iTripInstantA);
        tag.putDouble("thermal_constant_a2s", thermalConstantA2S);
        return tag;
    }

    public static BranchData deserialize(CompoundTag tag) {
        BranchType type = BranchType.valueOf(tag.getString("type"));
        int fromNode = tag.getInt("from_node");
        int toNode = tag.getInt("to_node");
        int secondaryFromNode = tag.contains("secondary_from_node", Tag.TAG_INT) ? tag.getInt("secondary_from_node") : 0;
        int secondaryToNode = tag.contains("secondary_to_node", Tag.TAG_INT) ? tag.getInt("secondary_to_node") : 0;
        double turnsRatio = tag.contains("turns_ratio", Tag.TAG_DOUBLE) ? tag.getDouble("turns_ratio") : 1.0;
        double rPrimaryOhm = tag.contains("r_primary_ohm", Tag.TAG_DOUBLE) ? tag.getDouble("r_primary_ohm") : 0.0;
        double rSecondaryOhm = tag.contains("r_secondary_ohm", Tag.TAG_DOUBLE) ? tag.getDouble("r_secondary_ohm") : 0.0;
        double gCoreSiemens = tag.contains("g_core_siemens", Tag.TAG_DOUBLE) ? tag.getDouble("g_core_siemens") : 0.0;
        double sRatedVA = tag.contains("s_rated_va", Tag.TAG_DOUBLE) ? tag.getDouble("s_rated_va") : 1.0;
        double resistance = tag.contains("resistance", Tag.TAG_DOUBLE) ? tag.getDouble("resistance") : 0.0;
        double emf = tag.contains("emf", Tag.TAG_DOUBLE) ? tag.getDouble("emf") : 0.0;
        double internalResistance = tag.contains("internal_resistance", Tag.TAG_DOUBLE) ? tag.getDouble("internal_resistance") : 0.0;
        double ratedA = tag.contains("rated_a", Tag.TAG_DOUBLE) ? tag.getDouble("rated_a") : 10.0;
        double iTripInstantA = tag.contains("i_trip_instant_a", Tag.TAG_DOUBLE) ? tag.getDouble("i_trip_instant_a") : 100.0;
        double thermalConstantA2S = tag.contains("thermal_constant_a2s", Tag.TAG_DOUBLE) ? tag.getDouble("thermal_constant_a2s") : 1000000.0;
        return new BranchData(type, fromNode, toNode, secondaryFromNode, secondaryToNode,
            turnsRatio, rPrimaryOhm, rSecondaryOhm, gCoreSiemens, sRatedVA,
            resistance, emf, internalResistance, ratedA, iTripInstantA, thermalConstantA2S);
    }

    public static BranchData fromBranch(Branch branch) {
        if (branch instanceof ResistorBranch rb) {
            return new BranchData(BranchType.RESISTOR, rb.getFromNode(), rb.getToNode(),
                0, 0, 1.0, 0.0, 0.0, 0.0, 1.0,
                rb.getResistance(), 0.0, 0.0, 0.0, 0.0, 0.0);
        } else if (branch instanceof VoltageSourceBranch vsb) {
            return new BranchData(BranchType.VOLTAGE_SOURCE, vsb.getFromNode(), vsb.getToNode(),
                0, 0, 1.0, 0.0, 0.0, 0.0, 1.0,
                0.0, vsb.getEmf(), vsb.getInternalResistance(), 0.0, 0.0, 0.0);
        } else if (branch instanceof TransformerBranch tb) {
            return new BranchData(BranchType.TRANSFORMER, tb.getFromNode(), tb.getToNode(),
                tb.getSecondaryFromNode(), tb.getSecondaryToNode(),
                tb.getTurnsRatio(), tb.getRPrimaryOhm(), tb.getRSecondaryOhm(),
                tb.getGCoreSiemens(), tb.getSRatedVA(),
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        } else if (branch instanceof CircuitBreakerBranch cbb) {
            return new BranchData(BranchType.CIRCUIT_BREAKER, cbb.getFromNode(), cbb.getToNode(),
                0, 0, 1.0, 0.0, 0.0, 0.0, 1.0,
                0.0, 0.0, 0.0,
                cbb.getRatedCurrentA(), cbb.getInstantTripCurrentA(), cbb.getThermalTripConstantA2S());
        }
        throw new IllegalArgumentException("Unknown branch type: " + branch.getClass().getName());
    }

    public void applyToNetwork(ElectricalNetwork network) {
        switch (type) {
            case RESISTOR ->
                network.addResistor(fromNode, toNode, resistance);
            case VOLTAGE_SOURCE ->
                network.addVoltageSource(fromNode, toNode, emf, internalResistance);
            case TRANSFORMER ->
                network.addTransformer(fromNode, toNode, secondaryFromNode, secondaryToNode,
                    turnsRatio, rPrimaryOhm, rSecondaryOhm, gCoreSiemens, sRatedVA);
            case CIRCUIT_BREAKER ->
                network.addCircuitBreaker(fromNode, toNode, ratedA, iTripInstantA, thermalConstantA2S);
        }
    }
}