package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/**
 * Frozen 3D glassblowing / pottery lathe shape profile stored on any player-shaped vessel:
 * 12 radial profile rings (mm) along height + wall thickness (mm) + frozen state.
 * While hot (T > T_g) or wet clay, the player inflates/pulls the radii; once cooled below T_g
 * (or kiln-fired), frozen = true locks this exact unique geometry permanently!
 */
public record GlassShapeData(
    List<Float> radialProfileMm,
    float wallThicknessMm,
    float totalHeightMm,
    boolean frozen
) {
    public static final GlassShapeData DEFAULT_VIAL = new GlassShapeData(
        List.of(10f, 12f, 12f, 12f, 12f, 12f, 12f, 11f, 9f, 7f, 7f, 8f),
        1.5f,
        90.0f,
        true
    );

    public static final Codec<GlassShapeData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.FLOAT.listOf().fieldOf("radii_mm").forGetter(GlassShapeData::radialProfileMm),
        Codec.FLOAT.fieldOf("wall_mm").forGetter(GlassShapeData::wallThicknessMm),
        Codec.FLOAT.fieldOf("height_mm").forGetter(GlassShapeData::totalHeightMm),
        Codec.BOOL.fieldOf("frozen").forGetter(GlassShapeData::frozen)
    ).apply(instance, GlassShapeData::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, GlassShapeData> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), GlassShapeData::radialProfileMm,
        ByteBufCodecs.FLOAT, GlassShapeData::wallThicknessMm,
        ByteBufCodecs.FLOAT, GlassShapeData::totalHeightMm,
        ByteBufCodecs.BOOL, GlassShapeData::frozen,
        GlassShapeData::new
    );

    /** Computes exact internal volume (mL) by integrating pi * r(z)^2 dz over the lathe rings. */
    public double internalVolumeMl() {
        if (radialProfileMm.size() < 2) return 10.0;
        double dzMm = totalHeightMm / (radialProfileMm.size() - 1);
        double volMm3 = 0.0;
        for (int i = 0; i < radialProfileMm.size() - 1; i++) {
            double r1 = Math.max(0.5, radialProfileMm.get(i) - wallThicknessMm);
            double r2 = Math.max(0.5, radialProfileMm.get(i + 1) - wallThicknessMm);
            volMm3 += (Math.PI / 3.0) * dzMm * (r1 * r1 + r1 * r2 + r2 * r2);
        }
        return volMm3 / 1_000.0; // 1000 mm^3 = 1 mL
    }
}
