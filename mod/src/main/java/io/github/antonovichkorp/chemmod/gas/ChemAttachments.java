package io.github.antonovichkorp.chemmod.gas;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.radiation.EntityRadiationDose;
import io.github.antonovichkorp.chemmod.radiation.WorldRadiationField;
import io.github.antonovichkorp.chemmod.world.PlayerBiologyAttachment;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Level and entity attachments. The gas and radiation fields are per level so dimensions do not
 * share an atmosphere or dose map, and entity radiation dose persists per living entity.
 */
public final class ChemAttachments {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
        DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ChemMod.MOD_ID);

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<WorldGasField>> GAS_FIELD =
        ATTACHMENTS.register("gas_field",
            () -> AttachmentType.builder(WorldGasField::new).serialize(WorldGasField.CODEC).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<WorldRadiationField>> RADIATION_FIELD =
        ATTACHMENTS.register("radiation_field",
            () -> AttachmentType.builder(WorldRadiationField::new).serialize(WorldRadiationField.CODEC).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<EntityRadiationDose>> RADIATION_DOSE =
        ATTACHMENTS.register("radiation_dose",
            () -> AttachmentType.builder(EntityRadiationDose::new).serialize(EntityRadiationDose.CODEC).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerBiologyAttachment>> PLAYER_BIOLOGY =
        ATTACHMENTS.register("player_biology",
            () -> AttachmentType.builder(PlayerBiologyAttachment::new).serialize(PlayerBiologyAttachment.CODEC).build());

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
    }

    private ChemAttachments() {
    }
}
