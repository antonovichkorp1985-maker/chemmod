package io.github.antonovichkorp.chemmod.network;

/** Client-side holder for the local player's synced tremor & spinal arching state. */
public final class ClientBiologyState {
    private static volatile float handTremorDegrees = 0.0F;
    private static volatile float spinalArchDegrees = 0.0F;
    private static volatile boolean activeSpasm = false;

    private ClientBiologyState() {}

    public static void update(float tremor, float arch, boolean spasm) {
        handTremorDegrees = Math.max(0.0F, tremor);
        spinalArchDegrees = Math.max(0.0F, arch);
        activeSpasm = spasm;
    }

    public static float handTremorDegrees() { return handTremorDegrees; }
    public static float spinalArchDegrees() { return spinalArchDegrees; }
    public static boolean activeSpasm() { return activeSpasm; }
}
