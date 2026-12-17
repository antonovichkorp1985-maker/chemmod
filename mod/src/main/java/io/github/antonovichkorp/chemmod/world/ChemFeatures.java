package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Worldgen Feature registrations for Fundamental Science concentrated geological deposits. */
public final class ChemFeatures {
    private static final DeferredRegister<Feature<?>> FEATURES =
        DeferredRegister.create(Registries.FEATURE, ChemMod.MOD_ID);

    public static final DeferredHolder<Feature<?>, GeologicalVeinFeature> GEOLOGICAL_VEIN =
        FEATURES.register("geological_vein", () -> new GeologicalVeinFeature(NoneFeatureConfiguration.CODEC));

    public static final DeferredHolder<Feature<?>, HydrocarbonReservoirFeature> HYDROCARBON_RESERVOIR =
        FEATURES.register("hydrocarbon_reservoir", () -> new HydrocarbonReservoirFeature(NoneFeatureConfiguration.CODEC));

    private ChemFeatures() {}

    public static void register(IEventBus eventBus) {
        FEATURES.register(eventBus);
    }
}
