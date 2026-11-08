package io.github.antonovichkorp.chemmod.content;

public enum PlcOutputType {
    RELAY_VOLTAGE,
    VALVE_VOLTAGE,
    CABLE_VOLTAGE;

    public static PlcOutputType fromString(String s) {
        return switch (s) {
            case "relay_voltage" -> RELAY_VOLTAGE;
            case "valve_voltage" -> VALVE_VOLTAGE;
            case "cable_voltage" -> CABLE_VOLTAGE;
            default -> throw new IllegalArgumentException("Unknown PLC output type: " + s);
        };
    }

    public String toStringId() {
        return switch (this) {
            case RELAY_VOLTAGE -> "relay_voltage";
            case VALVE_VOLTAGE -> "valve_voltage";
            case CABLE_VOLTAGE -> "cable_voltage";
        };
    }
}