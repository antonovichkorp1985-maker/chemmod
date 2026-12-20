package io.github.antonovichkorp.chemmod.network;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-to-client snapshot of nearby visible volumetric gas cells for smooth translucent rendering
 * (replaces blocky vanilla DustParticle squares with real soft billowing gas clouds).
 */
public record GasCloudSyncPayload(
    List<GasCloudEntry> cells,
    float windX,
    float windZ
) implements CustomPacketPayload {

    public record GasCloudEntry(float x, float y, float z, int argb, float radius) {}

    public static final Type<GasCloudSyncPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "gas_cloud_sync")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, GasCloudSyncPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeFloat(payload.windX());
            buf.writeFloat(payload.windZ());
            buf.writeVarInt(payload.cells().size());
            for (GasCloudEntry e : payload.cells()) {
                buf.writeFloat(e.x());
                buf.writeFloat(e.y());
                buf.writeFloat(e.z());
                buf.writeInt(e.argb());
                buf.writeFloat(e.radius());
            }
        },
        buf -> {
            float wx = buf.readFloat();
            float wz = buf.readFloat();
            int n = Math.min(256, buf.readVarInt());
            List<GasCloudEntry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new GasCloudEntry(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readInt(), buf.readFloat()));
            }
            return new GasCloudSyncPayload(list, wx, wz);
        }
    );

    @Override
    public Type<GasCloudSyncPayload> type() {
        return TYPE;
    }

    public static void handle(GasCloudSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientGasCloudCache.update(payload.cells(), payload.windX(), payload.windZ()));
    }
}
