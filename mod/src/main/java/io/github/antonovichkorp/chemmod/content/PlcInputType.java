package io.github.antonovichkorp.chemmod.content;

public enum PlcInputType {
    GAS_PRESSURE,
    GAS_COMBUSTIBLE,
    GAS_TOXIC,
    TEMP_BODY,
    TEMP_AMBIENT,
    TELEMETRY;

    public static PlcInputType fromString(String s) {
        return switch (s) {
            case "gas_pressure" -> GAS_PRESSURE;
            case "gas_combustible" -> GAS_COMBUSTIBLE;
            case "gas_toxic" -> GAS_TOXIC;
            case "temp_body" -> TEMP_BODY;
            case "temp_ambient" -> TEMP_AMBIENT;
            case "telemetry" -> TELEMETRY;
            default -> throw new IllegalArgumentException("Unknown PLC input type: " + s);
        };
    }

    public String toStringId() {
        return switch (this) {
            case GAS_PRESSURE -> "gas_pressure";
            case GAS_COMBUSTIBLE -> "gas_combustible";
            case GAS_TOXIC -> "gas_toxic";
            case TEMP_BODY -> "temp_body";
            case TEMP_AMBIENT -> "temp_ambient";
            case TELEMETRY -> "telemetry";
        };
    }
}