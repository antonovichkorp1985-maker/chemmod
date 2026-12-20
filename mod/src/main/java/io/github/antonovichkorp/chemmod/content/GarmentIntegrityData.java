package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Physical structural integrity of any worn garment/armor piece (NO vanilla durability bar!).
 *
 * Tracks real localized holes/breaches burned or corroded through the fabric/plate:
 *  - [breachFraction]: 0.0 (intact) .. 1.0 (completely shredded/holed), directly reducing
 *    thermal insulation (clo) and allowing cold air, rain, and corrosive reagents to hit bare skin.
 *  - [holeCount]: number of distinct burned/torn holes.
 *  - [lastAgent]: chemical formula or thermal cause that burned the hole (e.g. "H2SO4", "HF", "fire").
 */
public record GarmentIntegrityData(
    float breachFraction,
    int holeCount,
    String lastAgent
) {
    public static final Codec<GarmentIntegrityData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.FLOAT.fieldOf("breach_fraction").forGetter(GarmentIntegrityData::breachFraction),
        Codec.INT.fieldOf("hole_count").forGetter(GarmentIntegrityData::holeCount),
        Codec.STRING.optionalFieldOf("last_agent", "").forGetter(GarmentIntegrityData::lastAgent)
    ).apply(instance, GarmentIntegrityData::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, GarmentIntegrityData> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.FLOAT, GarmentIntegrityData::breachFraction,
        ByteBufCodecs.VAR_INT, GarmentIntegrityData::holeCount,
        ByteBufCodecs.STRING_UTF8, GarmentIntegrityData::lastAgent,
        GarmentIntegrityData::new
    );

    public GarmentIntegrityData withAddedBreach(float deltaFraction, String agent) {
        float next = Math.max(0.0F, Math.min(1.0F, this.breachFraction + Math.max(0.0F, deltaFraction)));
        return new GarmentIntegrityData(next, this.holeCount + 1, agent == null ? this.lastAgent : agent);
    }

    public float intactFraction() {
        return Math.max(0.0F, 1.0F - Math.max(0.0F, Math.min(1.0F, breachFraction)));
    }
}
