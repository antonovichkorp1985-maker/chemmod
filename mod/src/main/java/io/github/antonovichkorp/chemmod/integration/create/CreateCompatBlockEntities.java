package io.github.antonovichkorp.chemmod.integration.create;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Persistent machine state for the optional Create-powered separator. */
public final class CreateCompatBlockEntities {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ChemMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<KineticOreSeparatorBlockEntity>>
        KINETIC_ORE_SEPARATOR = BLOCK_ENTITY_TYPES.register(
            "kinetic_ore_separator",
            () -> BlockEntityType.Builder.of(
                KineticOreSeparatorBlockEntity::new,
                CreateCompatBlocks.KINETIC_ORE_SEPARATOR.get()
            ).build(null)
        );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<KineticGasExhaustBlockEntity>>
        KINETIC_GAS_EXHAUST = BLOCK_ENTITY_TYPES.register(
            "kinetic_gas_exhaust",
            () -> BlockEntityType.Builder.of(
                KineticGasExhaustBlockEntity::new,
                CreateCompatBlocks.KINETIC_GAS_EXHAUST.get()
            ).build(null)
        );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ScrubberBlockEntity>>
    SCRUBBER = BLOCK_ENTITY_TYPES.register(
        "scrubber",
        () -> BlockEntityType.Builder.of(ScrubberBlockEntity::new, CreateCompatBlocks.SCRUBBER.get()).build(null)
    );

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITY_TYPES.register(eventBus);
    }
}
