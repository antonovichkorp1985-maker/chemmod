package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ChemComponents {
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
        DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, ChemMod.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<SubstanceContents>> SUBSTANCE =
        COMPONENTS.register("substance", () -> DataComponentType.<SubstanceContents>builder()
            .persistent(SubstanceContents.CODEC)
            .networkSynchronized(SubstanceContents.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<MixtureContents>> MIXTURE =
        COMPONENTS.register("mixture", () -> DataComponentType.<MixtureContents>builder()
            .persistent(MixtureContents.CODEC)
            .networkSynchronized(MixtureContents.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<MaterialBatchContents>> MATERIAL_BATCH =
        COMPONENTS.register("material_batch", () -> DataComponentType.<MaterialBatchContents>builder()
            .persistent(MaterialBatchContents.CODEC)
            .networkSynchronized(MaterialBatchContents.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> MATERIAL_TEMPERATURE =
        COMPONENTS.register("material_temperature_millikelvin", () -> DataComponentType.<Integer>builder()
            .persistent(Codec.INT)
            .networkSynchronized(ByteBufCodecs.VAR_INT)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> SENSOR_SIGNAL =
        COMPONENTS.register("sensor_signal", () -> DataComponentType.<Integer>builder()
            .persistent(Codec.INT)
            .networkSynchronized(ByteBufCodecs.VAR_INT)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RadioactiveContents>> RADIOACTIVE_CONTENTS =
        COMPONENTS.register("radioactive_contents", () -> DataComponentType.<RadioactiveContents>builder()
            .persistent(RadioactiveContents.CODEC)
            .networkSynchronized(RadioactiveContents.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<PackedLaboratoryHolder>> PACKED_HOLDER =
        COMPONENTS.register("packed_laboratory_holder", () -> DataComponentType.<PackedLaboratoryHolder>builder()
            .persistent(PackedLaboratoryHolder.CODEC)
            .networkSynchronized(PackedLaboratoryHolder.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RespiratorFilterContents>> RESPIRATOR_FILTER =
        COMPONENTS.register("respirator_filter", () -> DataComponentType.<RespiratorFilterContents>builder()
            .persistent(RespiratorFilterContents.codec())
            .networkSynchronized(RespiratorFilterContents.streamCodec())
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<SurfaceContaminationContents>> SURFACE_CONTAMINATION =
        COMPONENTS.register("surface_contamination", () -> DataComponentType.<SurfaceContaminationContents>builder()
            .persistent(SurfaceContaminationContents.CODEC)
            .networkSynchronized(SurfaceContaminationContents.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<FoodCompositionContents>> FOOD_COMPOSITION =
        COMPONENTS.register("food_composition", () -> DataComponentType.<FoodCompositionContents>builder()
            .persistent(FoodCompositionContents.CODEC)
            .networkSynchronized(FoodCompositionContents.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GarmentIntegrityData>> GARMENT_BREACH =
        COMPONENTS.register("garment_breach", () -> DataComponentType.<GarmentIntegrityData>builder()
            .persistent(GarmentIntegrityData.CODEC)
            .networkSynchronized(GarmentIntegrityData.STREAM_CODEC)
            .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> UNSEALED_SAMPLE =
        COMPONENTS.register("unsealed_sample", () -> DataComponentType.<Boolean>builder()
            .persistent(Codec.BOOL)
            .networkSynchronized(ByteBufCodecs.BOOL)
            .build());

    /** Stopper/valve opening level on a vial: 0 = sealed (0%), 1..10000 = 0.01%..100.00%. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> VIAL_VALVE_OPENING =
        COMPONENTS.register("vial_valve_opening", () -> DataComponentType.<Integer>builder()
            .persistent(Codec.INT)
            .networkSynchronized(ByteBufCodecs.VAR_INT)
            .build());

    /** Frozen 3D glassblowing / pottery lathe radial profile. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GlassShapeData>> GLASS_SHAPE =
        COMPONENTS.register("glass_shape", () -> DataComponentType.<GlassShapeData>builder()
            .persistent(GlassShapeData.CODEC)
            .networkSynchronized(GlassShapeData.STREAM_CODEC)
            .build());

    private ChemComponents() {}

    public static void register(IEventBus eventBus) {
        COMPONENTS.register(eventBus);
    }
}
