package io.github.antonovichkorp.chemmod;

import io.github.antonovichkorp.chemmod.content.ChemBlockEntities;
import io.github.antonovichkorp.chemmod.content.ChemBlocks;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.content.GasMaskItem;
import io.github.antonovichkorp.chemmod.content.ChemMenus;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.GasExposureConfig;
import io.github.antonovichkorp.chemmod.integration.create.CreateIntegration;
import io.github.antonovichkorp.chemmod.network.ReactorDiscoveryPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Entry point for gameplay registrations only; diagnostic chemistry stays in the development CLI and CI. */
@Mod(ChemMod.MOD_ID)
public final class ChemMod {
    public static final String MOD_ID = "chemmod";

    public ChemMod(IEventBus modEventBus) {
        ChemComponents.register(modEventBus);
        ChemAttachments.register(modEventBus);
        ChemBlocks.register(modEventBus);
        ChemBlockEntities.register(modEventBus);
        ChemItems.register(modEventBus);
        GasMaskItem.registerMaterials(modEventBus);
        ChemMenus.register(modEventBus);
        modEventBus.addListener(ChemMod::registerPayloads);
        modEventBus.addListener(ChemMod::registerReloadListeners);
        if (ModList.get().isLoaded(CreateIntegration.MOD_ID)) {
            CreateIntegration.register(modEventBus);
        }
    }

    private static void registerReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new PreparableReloadListener() {
            @Override
            public CompletableFuture<Void> reload(PreparableReloadListener.PreparationBarrier preparationBarrier, ResourceManager resourceManager, ProfilerFiller preparationsProfiler, ProfilerFiller reloadProfiler, Executor backgroundExecutor, Executor gameExecutor) {
                return CompletableFuture.supplyAsync(() -> {
                    GasExposureConfig.getInstance().reload(resourceManager);
                    return null;
                }, backgroundExecutor).thenCompose(v -> {
                    try {
                        preparationBarrier.wait();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return CompletableFuture.completedFuture(null);
                });
            }
        });
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(ReactorDiscoveryPayload.TYPE,
            ReactorDiscoveryPayload.STREAM_CODEC, ReactorDiscoveryPayload::handle);
    }
}