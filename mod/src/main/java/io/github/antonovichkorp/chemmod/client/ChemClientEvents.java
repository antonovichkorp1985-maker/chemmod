package io.github.antonovichkorp.chemmod.client;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** Client-only screen registration; the server never loads renderer classes. */
@EventBusSubscriber(modid = ChemMod.MOD_ID, value = Dist.CLIENT)
public final class ChemClientEvents {
    @SubscribeEvent
    public static void registerRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(io.github.antonovichkorp.chemmod.content.ChemBlockEntities.LABORATORY_HOLDER.get(),
            LaboratoryHolderRenderer::new);
    }

    @SubscribeEvent
    public static void clientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
            io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get(),
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "contents"),
            (stack, level, entity, seed) -> {
                if (Boolean.TRUE.equals(stack.get(io.github.antonovichkorp.chemmod.content.ChemComponents.UNSEALED_SAMPLE.get()))) {
                    var sc = stack.get(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get());
                    if (sc != null) {
                        var atoms = sc.molecule().getGraph().getAtoms();
                        boolean pureMetal = atoms.size() == 1
                            && io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw.isMetal(atoms.get(0).getElement());
                        return pureMetal ? 3F : 4F;
                    }
                    return 4F;
                }
                return stack.has(io.github.antonovichkorp.chemmod.content.ChemComponents.MIXTURE.get()) ? 2F
                    : stack.has(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get()) ? 1F : 0F;
            }));
    }

    private ChemClientEvents() {}

    @SubscribeEvent
    public static void registerParticles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(io.github.antonovichkorp.chemmod.content.ChemParticles.BURNING_FRAGMENT.get(),
            BurningFragmentParticle.Provider::new);
        event.registerSpriteSet(io.github.antonovichkorp.chemmod.content.ChemParticles.SHOCKWAVE_FLASH.get(),
            ShockwaveFlashParticle.Provider::new);
    }

    @SubscribeEvent
    public static void registerGuiLayers(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) {
        event.registerAboveAll(DosimeterHudOverlay.LAYER_ID, new DosimeterHudOverlay());
    }

    @SubscribeEvent
    public static void registerKeyMappings(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) {
        event.register(ChemKeyBindings.UNSEAL_AND_TOSS);
        event.register(ChemKeyBindings.MIX_HANDS);
        event.register(ChemKeyBindings.VENT_OR_POUR);
        event.register(ChemKeyBindings.TOGGLE_HUD);
    }
}
