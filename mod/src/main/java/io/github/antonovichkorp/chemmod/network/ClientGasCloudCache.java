package io.github.antonovichkorp.chemmod.network;

import java.util.Collections;
import java.util.List;

/** Client-side cache of nearby visible volumetric gas clouds synced from the server. */
public final class ClientGasCloudCache {
    private static volatile List<GasCloudSyncPayload.GasCloudEntry> cells = Collections.emptyList();
    private static volatile float windX = -0.3F;
    private static volatile float windZ = 0.0F;
    private static volatile long lastUpdateMs = 0L;

    private ClientGasCloudCache() {}

    public static void update(List<GasCloudSyncPayload.GasCloudEntry> next, float wx, float wz) {
        cells = next == null ? Collections.emptyList() : List.copyOf(next);
        windX = wx;
        windZ = wz;
        lastUpdateMs = System.currentTimeMillis();
    }

    public static List<GasCloudSyncPayload.GasCloudEntry> cells() {
        if (System.currentTimeMillis() - lastUpdateMs > 4000L) {
            return Collections.emptyList();
        }
        return cells;
    }

    public static float windX() { return windX; }
    public static float windZ() { return windZ; }
}
