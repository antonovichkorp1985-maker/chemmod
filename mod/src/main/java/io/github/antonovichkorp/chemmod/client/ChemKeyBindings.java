package io.github.antonovichkorp.chemmod.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.network.ChemActionKeyPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * All Fundamental Science keybindings — 100% rebindable in Minecraft Options -> Controls -> Key Binds!
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID, value = Dist.CLIENT)
public final class ChemKeyBindings {
    public static final String CATEGORY = "key.categories.chemmod";

    public static final KeyMapping UNSEAL_AND_TOSS = new KeyMapping(
        "key.chemmod.unseal_toss",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_R,
        CATEGORY
    );

    public static final KeyMapping MIX_HANDS = new KeyMapping(
        "key.chemmod.mix_hands",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_G,
        CATEGORY
    );

    public static final KeyMapping VENT_OR_POUR = new KeyMapping(
        "key.chemmod.vent_pour",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_V,
        CATEGORY
    );

    public static final KeyMapping TOGGLE_HUD = new KeyMapping(
        "key.chemmod.toggle_hud",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_H,
        CATEGORY
    );

    private ChemKeyBindings() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        while (UNSEAL_AND_TOSS.consumeClick()) {
            PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.UNSEAL_AND_TOSS));
        }
        while (MIX_HANDS.consumeClick()) {
            PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.MIX_MAIN_AND_OFFHAND));
        }
        while (VENT_OR_POUR.consumeClick()) {
            PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.VENT_OR_POUR));
        }
        while (TOGGLE_HUD.consumeClick()) {
            boolean enabled = DosimeterHudOverlay.toggleEnabled();
            mc.player.displayClientMessage(
                Component.translatable(enabled ? "message.chemmod.hud.shown" : "message.chemmod.hud.hidden"),
                true
            );
        }
    }
}
