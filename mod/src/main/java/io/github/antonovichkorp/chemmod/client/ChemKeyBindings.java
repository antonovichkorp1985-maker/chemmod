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

    public static final KeyMapping ADJUST_VALVE = new KeyMapping(
        "key.chemmod.adjust_valve",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_B,
        CATEGORY
    );

    private static int lastAnalogSentPercent = -1;
    private static boolean scrolledWhileHoldingValve = false;

    private ChemKeyBindings() {}

    /**
     * Ultra-precise analog stopper/valve adjustment (0.00%..100.00%, stored in basis points 0..10000):
     * - Hold B + Scroll: 1.00% step (100 bps)
     * - Hold B + Shift + Scroll: 0.10% step (10 bps)
     * - Hold B + Shift + Ctrl/Alt + Scroll: 0.01% step (1 bp — micro-dosing!)
     */
    @SubscribeEvent
    public static void onMouseScroll(net.neoforged.neoforge.client.event.InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (!ADJUST_VALVE.isDown()) return;
        var held = mc.player.getMainHandItem();
        if (!held.is(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get())
            || !held.has(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get())) return;

        int curBps = held.getOrDefault(io.github.antonovichkorp.chemmod.content.ChemComponents.VIAL_VALVE_OPENING.get(), 0);
        boolean shift = net.minecraft.client.gui.screens.Screen.hasShiftDown();
        boolean ctrlOrAlt = net.minecraft.client.gui.screens.Screen.hasControlDown() || net.minecraft.client.gui.screens.Screen.hasAltDown();
        int stepBps = (shift && ctrlOrAlt) ? 1 : (shift ? 10 : 100); // 0.01%, 0.10%, or 1.00%
        int delta = event.getScrollDeltaY() > 0 ? stepBps : -stepBps;
        int nextBps = Math.max(0, Math.min(10_000, curBps + delta));
        scrolledWhileHoldingValve = true;
        PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.SET_VALVE_PERCENT, nextBps));
        event.setCanceled(true);
    }

    /**
     * Ensures Shift + Right-Click ALWAYS routes to the exact same unseal-and-toss path as R
     * (whether aiming at air OR directly at water, walking OR flying in Creative, main hand OR offhand)
     * with ZERO direct-pour shortcut and ZERO double-firing, while preserving two-handed vial mixing!
     */
    @SubscribeEvent
    public static void onRightClickInput(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        boolean shiftHeld = mc.options.keyShift.isDown()
            || mc.player.isShiftKeyDown()
            || net.minecraft.client.gui.screens.Screen.hasShiftDown();
        if (!shiftHeld) return;

        var main = mc.player.getMainHandItem();
        var off = mc.player.getOffhandItem();
        boolean mainSubstance = main.is(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get())
            && main.has(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get());
        boolean offSubstance = off.is(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get())
            && off.has(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get());
        boolean mainAnyChem = mainSubstance || (main.is(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get())
            && main.has(io.github.antonovichkorp.chemmod.content.ChemComponents.MIXTURE.get()));
        boolean offAnyChem = offSubstance || (off.is(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get())
            && off.has(io.github.antonovichkorp.chemmod.content.ChemComponents.MIXTURE.get()));

        if (mainAnyChem && offAnyChem) {
            // Preserve two-handed mixing when BOTH hands hold filled vials (no double-firing!)
            PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.MIX_MAIN_AND_OFFHAND));
            event.setSwingHand(true);
            event.setCanceled(true);
        } else if (mainSubstance) {
            PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.UNSEAL_AND_TOSS, 0));
            event.setSwingHand(true);
            event.setCanceled(true);
        } else if (offSubstance && !mainAnyChem
            && !io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippingTool(main)) {
            PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.UNSEAL_AND_TOSS, 1));
            event.setSwingHand(true);
            event.setCanceled(true);
        }
    }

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
        while (ADJUST_VALVE.consumeClick()) {
            if (!scrolledWhileHoldingValve) {
                PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.ADJUST_VALVE_OPENING));
            }
        }
        if (!ADJUST_VALVE.isDown()) {
            scrolledWhileHoldingValve = false;
            lastAnalogSentPercent = -1;
        } else if (GLFW.glfwJoystickPresent(GLFW.GLFW_JOYSTICK_1)) {
            // Real analog gamepad stick / right trigger smooth 0..100% valve control while holding valve key!
            var axes = GLFW.glfwGetJoystickAxes(GLFW.GLFW_JOYSTICK_1);
            if (axes != null && axes.limit() >= 2) {
                // Use right-stick Y (axis 3) if present, else left-stick Y (axis 1), mapped smoothly to 0..100%
                float raw = axes.limit() >= 4 ? -axes.get(3) : -axes.get(1);
                if (Math.abs(raw) > 0.12F) {
                    int bps = Math.max(0, Math.min(10_000, Math.round(((raw + 1.0F) * 0.5F) * 10_000.0F)));
                    if (Math.abs(bps - lastAnalogSentPercent) >= 50) {
                        lastAnalogSentPercent = bps;
                        scrolledWhileHoldingValve = true;
                        PacketDistributor.sendToServer(new ChemActionKeyPayload(ChemActionKeyPayload.Action.SET_VALVE_PERCENT, bps));
                    }
                }
            }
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
