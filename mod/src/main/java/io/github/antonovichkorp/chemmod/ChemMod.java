package io.github.antonovichkorp.chemmod;

import io.github.antonovichkorp.chemmod.content.ChemBlockEntities;
import io.github.antonovichkorp.chemmod.content.ChemBlocks;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.content.ChemParticles;
import io.github.antonovichkorp.chemmod.content.GasMaskItem;
import io.github.antonovichkorp.chemmod.content.ChemMenus;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.GasExposureConfig;
import io.github.antonovichkorp.chemmod.integration.create.CreateIntegration;
import io.github.antonovichkorp.chemmod.network.ChemActionKeyPayload;
import io.github.antonovichkorp.chemmod.network.ChemicalReactionEffectPayload;
import io.github.antonovichkorp.chemmod.network.GasCloudSyncPayload;
import io.github.antonovichkorp.chemmod.network.PlayerBiologyStatePayload;
import io.github.antonovichkorp.chemmod.world.ChemFeatures;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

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
        ChemParticles.register(modEventBus);
        GasMaskItem.registerMaterials(modEventBus);
        ChemMenus.register(modEventBus);
        ChemFeatures.register(modEventBus);
        modEventBus.addListener(ChemMod::registerPayloads);
        NeoForge.EVENT_BUS.addListener(ChemMod::registerReloadListeners);
        if (ModList.get().isLoaded(CreateIntegration.MOD_ID)) {
            CreateIntegration.register(modEventBus);
        }
    }

    private static void registerReloadListeners(AddReloadListenerEvent event) {
        event.addListener((ResourceManagerReloadListener) resourceManager -> {
            GasExposureConfig.getInstance().reload(resourceManager);
            io.github.antonovichkorp.chemmod.core.bridge.ScriptedChemistryRegistry.clear();
        });
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(ChemicalReactionEffectPayload.TYPE,
            ChemicalReactionEffectPayload.STREAM_CODEC, ChemicalReactionEffectPayload::handle);
        registrar.playToClient(PlayerBiologyStatePayload.TYPE,
            PlayerBiologyStatePayload.STREAM_CODEC, PlayerBiologyStatePayload::handle);
        registrar.playToClient(GasCloudSyncPayload.TYPE,
            GasCloudSyncPayload.STREAM_CODEC, GasCloudSyncPayload::handle);
        registrar.playToServer(ChemActionKeyPayload.TYPE,
            ChemActionKeyPayload.STREAM_CODEC, ChemActionKeyPayload::handle);
    }
}