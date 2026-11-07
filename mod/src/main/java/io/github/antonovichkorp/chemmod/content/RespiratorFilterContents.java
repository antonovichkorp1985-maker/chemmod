package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Sorbent cartridge state: capacity and consumed amount in moles. */
public record RespiratorFilterContents(
    int schemaVersion,
    double capacityMoles,
    double consumedMoles
) {
    static final int CURRENT_SCHEMA = 1;

    /** Lazy holder for Codec to avoid classloading issues in tests without Mojang datafixers on classpath. */
    private static class CodecHolder {
        static final Codec<RespiratorFilterContents> INSTANCE = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("schema_version", 1).forGetter(RespiratorFilterContents::schemaVersion),
            Codec.DOUBLE.fieldOf("capacity_moles").forGetter(RespiratorFilterContents::capacityMoles),
            Codec.DOUBLE.fieldOf("consumed_moles").forGetter(RespiratorFilterContents::consumedMoles)
        ).apply(instance, RespiratorFilterContents::new));
    }

    public static Codec<RespiratorFilterContents> codec() {
        return CodecHolder.INSTANCE;
    }

    /** Lazy holder for StreamCodec to avoid classloading issues in tests without Minecraft on classpath. */
    private static class StreamCodecHolder {
        static final StreamCodec<RegistryFriendlyByteBuf, RespiratorFilterContents> INSTANCE = new StreamCodec<>() {
            @Override
            public RespiratorFilterContents decode(RegistryFriendlyByteBuf buffer) {
                return new RespiratorFilterContents(
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer)
                );
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, RespiratorFilterContents value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.schemaVersion());
                ByteBufCodecs.DOUBLE.encode(buffer, value.capacityMoles());
                ByteBufCodecs.DOUBLE.encode(buffer, value.consumedMoles());
            }
        };
    }

    public static StreamCodec<RegistryFriendlyByteBuf, RespiratorFilterContents> streamCodec() {
        return StreamCodecHolder.INSTANCE;
    }

    static RespiratorFilterContents fresh(double capacityMoles) {
        return new RespiratorFilterContents(CURRENT_SCHEMA, capacityMoles, 0.0);
    }

    public double remainingMoles() {
        return capacityMoles - consumedMoles;
    }

    public double remainingMicromoles() {
        return remainingMoles() * 1_000_000.0;
    }

    public boolean isSaturated() {
        return consumedMoles >= capacityMoles;
    }

    public RespiratorFilterContents withConsumed(double additionalMoles) {
        return new RespiratorFilterContents(schemaVersion, capacityMoles, consumedMoles + additionalMoles);
    }
}