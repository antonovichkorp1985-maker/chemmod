package io.github.antonovichkorp.chemmod.content;

public record PlcRule(
    int inputX, int inputY, int inputZ,
    PlcInputType inputType,
    int telemetryChannel,
    PlcOperator op,
    double threshold,
    double hysteresis,
    int outputX, int outputY, int outputZ,
    PlcOutputType outputType,
    double onValue,
    double offValue,
    boolean enabled
) {
    public PlcRule {
        if (hysteresis < 0.0) throw new IllegalArgumentException("Hysteresis must be non-negative");
    }

    public boolean evaluate(double inputValue, boolean lastState) {
        if (!enabled) return lastState;
        boolean raw = op.test(inputValue, threshold);
        // Hysteresis: once triggered, stay triggered until value crosses back through hysteresis band
        if (lastState) {
            return op == PlcOperator.GT || op == PlcOperator.GTE
                ? inputValue > threshold - hysteresis
                : inputValue < threshold + hysteresis;
        }
        return raw;
    }
}