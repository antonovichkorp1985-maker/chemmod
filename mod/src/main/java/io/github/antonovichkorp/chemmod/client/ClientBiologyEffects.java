package io.github.antonovichkorp.chemmod.client;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.network.ClientBiologyState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.Locale;

/**
 * Renders live physiological neuromuscular symptoms on the client camera:
 *  - High-frequency hand/aim tremor (arm fracture/sprain or tetanus neurotoxin);
 *  - Opisthotonus backward spinal arching (pitch tilt + involuntary roll tension during tetanic spasms).
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID, value = Dist.CLIENT)
public final class ClientBiologyEffects {
    private ClientBiologyEffects() {}

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;

        float tremor = ClientBiologyState.handTremorDegrees();
        float arch = ClientBiologyState.spinalArchDegrees();
        if (tremor <= 0.01F && arch <= 0.01F) return;

        double t = (mc.player.tickCount + event.getPartialTick()) * 0.05;
        float pitchOffset = 0.0F;
        float yawOffset = 0.0F;
        float rollOffset = 0.0F;

        if (tremor > 0.01F) {
            // High-frequency physiological tremor (~7-11 Hz)
            yawOffset += (float) (Math.sin(t * 47.0) * 0.65 + Math.cos(t * 71.0) * 0.35) * tremor;
            pitchOffset += (float) (Math.cos(t * 53.0) * 0.6 + Math.sin(t * 67.0) * 0.4) * tremor;
        }
        if (arch > 0.01F) {
            // Opisthotonus: involuntary backward arching of the spine (pulls head/gaze upward & twists torso slightly)
            float wave = ClientBiologyState.activeSpasm()
                ? (0.75F + 0.25F * (float) Math.sin(t * 8.0))
                : 0.45F;
            pitchOffset -= arch * wave;
            rollOffset += (float) Math.sin(t * 3.5) * arch * 0.35F * wave;
        }

        event.setPitch(Math.max(-90.0F, Math.min(90.0F, event.getPitch() + pitchOffset)));
        event.setYaw(event.getYaw() + yawOffset);
        event.setRoll(event.getRoll() + rollOffset);
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        var breach = event.getItemStack().get(ChemComponents.GARMENT_BREACH.get());
        if (breach == null || breach.breachFraction() <= 0.001F) return;
        event.getToolTip().add(Component.literal(String.format(Locale.ROOT,
            "Прожжённые дыры: %d (разрушено %.0f%% ткани, %s) — теплоизоляция и химзащита снижены",
            breach.holeCount(), breach.breachFraction() * 100.0F,
            breach.lastAgent().isEmpty() ? "повреждение" : breach.lastAgent()
        )).withStyle(ChatFormatting.RED));
    }
}
