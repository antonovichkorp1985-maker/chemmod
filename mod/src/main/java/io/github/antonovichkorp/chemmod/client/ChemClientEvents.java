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
        event.registerBlockEntityRenderer(io.github.antonovichkorp.chemmod.content.ChemBlockEntities.EXCAVATED_ROCK.get(),
            ExcavatedRockRenderer::new);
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
        event.register(ChemKeyBindings.ADJUST_VALVE);
        event.register(ChemKeyBindings.TOGGLE_HUD);
    }

    /**
     * First-principles ItemColor tinting for unsealed bare chunks & powders:
     * metals and compounds show their real optical color (Au gold, Cu copper-orange, Cs pale gold,
     * Li dark grey, Na bright silver, S yellow, P4 waxy yellow, C black, transition-metal salts from
     * PrecipitateAndGasColorModel) instead of all looking identical grey!
     */
    @SubscribeEvent
    public static void registerItemColors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
        event.register((stack, tintIndex) -> {
            if (tintIndex != 0) return -1;
            if (!Boolean.TRUE.equals(stack.get(io.github.antonovichkorp.chemmod.content.ChemComponents.UNSEALED_SAMPLE.get()))) {
                return -1; // Intact glass vial keeps its normal texture
            }
            var sc = stack.get(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get());
            if (sc == null) return -1;
            var mol = sc.molecule();
            var atoms = mol.getGraph().getAtoms();
            if (atoms.size() == 1) {
                int z = atoms.get(0).getElement().getAtomicNumber();
                int rgb = switch (z) {
                    case 79 -> 0xFACC15; // Au: metallic gold
                    case 29 -> 0xD97742; // Cu: reddish-orange copper
                    case 55 -> 0xE6D38A; // Cs: pale golden-silver
                    case 3  -> 0x6B7280; // Li: dull dark grey
                    case 11 -> 0xE2E8F0; // Na: bright soft silver
                    case 19 -> 0xCBD5E1; // K: cool bluish-silver
                    case 37 -> 0xD1D5DB; // Rb: silvery-white
                    case 20, 38, 56 -> 0x9CA3AF; // Ca, Sr, Ba: matte grey-silver
                    case 26 -> 0x94A3B8; // Fe: steel grey
                    case 16 -> 0xFDE047; // S: bright yellow
                    case 6  -> 0x27272A; // C: charcoal black
                    case 15 -> 0xFEF08A; // P: pale waxy yellow
                    case 53 -> 0x581C87; // I: deep violet-black
                    default -> io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw.isMetal(atoms.get(0).getElement())
                        ? 0xCBD5E1 : 0xF1F5F9;
                };
                return 0xFF000000 | rgb;
            }
            String formula = mol.formula();
            if (formula.equals("P4")) return 0xFFFEF08A; // White phosphorus waxy yellow
            if (formula.startsWith("P") && atoms.stream().allMatch(a -> a.getElement().getAtomicNumber() == 15)) return 0xFFB91C1C; // Red P
            int pptRgb = io.github.antonovichkorp.chemmod.core.chemistry.PrecipitateAndGasColorModel.precipitateRgb(mol);
            return 0xFF000000 | pptRgb;
        }, io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get());
    }
}
