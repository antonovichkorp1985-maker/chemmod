package io.github.antonovichkorp.chemmod.network;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.SubstanceVialItem;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-server payload triggered by rebindable Fundamental Science keybinds
 * (Options -> Controls -> Key Binds -> Fundamental Science).
 */
public record ChemActionKeyPayload(int actionOrdinal, int value) implements CustomPacketPayload {

    public enum Action {
        UNSEAL_AND_TOSS,
        MIX_MAIN_AND_OFFHAND,
        VENT_OR_POUR,
        ADJUST_VALVE_OPENING,
        SET_VALVE_PERCENT,
    }

    public static final Type<ChemActionKeyPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "action_key"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ChemActionKeyPayload> STREAM_CODEC =
        StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ChemActionKeyPayload::actionOrdinal,
            ByteBufCodecs.VAR_INT, ChemActionKeyPayload::value,
            ChemActionKeyPayload::new
        );

    public ChemActionKeyPayload(Action action) {
        this(action.ordinal(), -1);
    }

    public ChemActionKeyPayload(Action action, int value) {
        this(action.ordinal(), value);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ChemActionKeyPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            Action[] values = Action.values();
            if (payload.actionOrdinal < 0 || payload.actionOrdinal >= values.length) return;
            switch (values[payload.actionOrdinal]) {
                case UNSEAL_AND_TOSS -> SubstanceVialItem.triggerUnsealAndTossFromKeybind(player, payload.value);
                case MIX_MAIN_AND_OFFHAND -> SubstanceVialItem.triggerMixHandsFromKeybind(player);
                case VENT_OR_POUR -> SubstanceVialItem.triggerVentOrPourFromKeybind(player);
                case ADJUST_VALVE_OPENING -> SubstanceVialItem.triggerAdjustValveFromKeybind(player);
                case SET_VALVE_PERCENT -> SubstanceVialItem.triggerSetValvePercentFromKeybind(player, payload.value);
            }
        });
    }
}
