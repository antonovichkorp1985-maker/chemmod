package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.antonovichkorp.chemmod.core.food.FoodComposition;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Data component storing chemical food composition (macros, micros, preservation, freshness) (plan 8.3).
 */
public record FoodCompositionContents(
    double proteinGrams,
    double fatGrams,
    double carbsGrams,
    double waterGrams,
    double vitaminCMg,
    double saltFraction,
    double freshness
) {
    public static final Codec<FoodCompositionContents> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.DOUBLE.fieldOf("protein_g").forGetter(FoodCompositionContents::proteinGrams),
        Codec.DOUBLE.fieldOf("fat_g").forGetter(FoodCompositionContents::fatGrams),
        Codec.DOUBLE.fieldOf("carbs_g").forGetter(FoodCompositionContents::carbsGrams),
        Codec.DOUBLE.fieldOf("water_g").forGetter(FoodCompositionContents::waterGrams),
        Codec.DOUBLE.optionalFieldOf("vitamin_c_mg", 0.0).forGetter(FoodCompositionContents::vitaminCMg),
        Codec.DOUBLE.optionalFieldOf("salt_fraction", 0.0).forGetter(FoodCompositionContents::saltFraction),
        Codec.DOUBLE.optionalFieldOf("freshness", 1.0).forGetter(FoodCompositionContents::freshness)
    ).apply(instance, FoodCompositionContents::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, FoodCompositionContents> STREAM_CODEC =
        StreamCodec.of(
            (buf, v) -> {
                buf.writeDouble(v.proteinGrams);
                buf.writeDouble(v.fatGrams);
                buf.writeDouble(v.carbsGrams);
                buf.writeDouble(v.waterGrams);
                buf.writeDouble(v.vitaminCMg);
                buf.writeDouble(v.saltFraction);
                buf.writeDouble(v.freshness);
            },
            buf -> new FoodCompositionContents(
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble()
            )
        );

    public FoodComposition toCore() {
        return new FoodComposition(
            proteinGrams, fatGrams, carbsGrams, waterGrams,
            vitaminCMg, 0.0, 0.0, saltFraction, 0.0, 0.0, false, freshness
        );
    }

    public static FoodCompositionContents fromCore(FoodComposition core) {
        return new FoodCompositionContents(
            core.getProteinGrams(),
            core.getFatGrams(),
            core.getCarbsGrams(),
            core.getWaterGrams(),
            core.getVitaminCMilligrams(),
            core.getSaltFraction(),
            core.getFreshness()
        );
    }
}
