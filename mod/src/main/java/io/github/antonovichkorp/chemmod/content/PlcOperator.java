package io.github.antonovichkorp.chemmod.content;

public enum PlcOperator {
    GT, LT, GTE, LTE, EQ;

    public static PlcOperator fromString(String s) {
        return switch (s) {
            case "gt" -> GT;
            case "lt" -> LT;
            case "gte" -> GTE;
            case "lte" -> LTE;
            case "eq" -> EQ;
            default -> throw new IllegalArgumentException("Unknown PLC operator: " + s);
        };
    }

    public String toStringId() {
        return switch (this) {
            case GT -> "gt";
            case LT -> "lt";
            case GTE -> "gte";
            case LTE -> "lte";
            case EQ -> "eq";
        };
    }

    public boolean test(double value, double threshold) {
        return switch (this) {
            case GT -> value > threshold;
            case LT -> value < threshold;
            case GTE -> value >= threshold;
            case LTE -> value <= threshold;
            case EQ -> Math.abs(value - threshold) < 1e-6;
        };
    }
}