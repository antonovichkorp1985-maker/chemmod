package io.github.antonovichkorp.chemmod.network;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server-to-client sync packet for live neuromuscular hand tremor & opisthotonus spinal arching
 * (tetanus spasms, arm/spine injuries).
 */
public record PlayerBiologyStatePayload(
    float handTremorDegrees,
    float spinalArchDegrees,
    boolean activeSpasm
) implements CustomPacketPayload {

    public static final Type<PlayerBiologyStatePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "player_biology_state")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerBiologyStatePayload> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeFloat(p.handTremorDegrees());
            buf.writeFloat(p.spinalArchDegrees());
            buf.writeBoolean(p.activeSpasm());
        },
        buf -> new PlayerBiologyStatePayload(buf.readFloat(), buf.readFloat(), buf.readBoolean())
    );

    @Override
    public Type<PlayerBiologyStatePayload> type() {
        return TYPE;
    }

    public static void handle(PlayerBiologyStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientBiologyState.update(
            payload.handTremorDegrees(),
            payload.spinalArchDegrees(),
            payload.activeSpasm()
        ));
    }
}
