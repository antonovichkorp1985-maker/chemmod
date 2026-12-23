package io.github.antonovichkorp.chemmod.client;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationSicknessStage;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.radiation.EntityRadiationDose;
import io.github.antonovichkorp.chemmod.radiation.WorldRadiationField;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;

/**
 * Diegetic HUD overlay shown while the player holds a Dosimeter in either hand (plan 6.3).
 */
public final class DosimeterHudOverlay implements LayeredDraw.Layer {
    public static final ResourceLocation LAYER_ID =
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "dosimeter_hud");

    private static boolean hudEnabled = true;

    public static boolean toggleEnabled() {
        hudEnabled = !hudEnabled;
        return hudEnabled;
    }

    @Override
    public void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (!hudEnabled || player == null || mc.options.hideGui) return;
        boolean holdingDosimeter = player.getMainHandItem().is(ChemItems.DOSIMETER.get())
            || player.getOffhandItem().is(ChemItems.DOSIMETER.get());
        if (!holdingDosimeter) return;

        WorldRadiationField radField = player.level().getData(ChemAttachments.RADIATION_FIELD.get());
        EntityRadiationDose dose = player.getData(ChemAttachments.RADIATION_DOSE.get());
        double rate = Math.max(
            dose.lastDoseRateMicrosievertPerHour(),
            radField.doseRateMicrosievertPerHourAt(player.level(), player.position())
                + EntityRadiationDose.carriedContaminationDoseRate(player)
        );
        double totalMsv = dose.accumulatedMicrosievert() / 1_000.0;
        RadiationSicknessStage stage = dose.stage();

        Component title = Component.translatable("hud.chemmod.dosimeter.title");
        Component rateLine = Component.translatable(
            "hud.chemmod.dosimeter.rate",
            String.format(Locale.ROOT, "%.2f", rate)
        );
        Component doseLine = Component.translatable(
            "hud.chemmod.dosimeter.dose",
            String.format(Locale.ROOT, "%.3f", totalMsv)
        );
        Component stageLine = Component.translatable(
            "hud.chemmod.dosimeter.stage",
            Component.translatable("radiation.chemmod.stage." + stage.name().toLowerCase(Locale.ROOT))
        );

        int x = 8;
        int y = 8;
        int width = Math.max(
            Math.max(mc.font.width(title), mc.font.width(rateLine)),
            Math.max(mc.font.width(doseLine), mc.font.width(stageLine))
        ) + 12;
        int height = 46;

        graphics.fill(x, y, x + width, y + height, 0xA8121614);
        int borderColor = stage == RadiationSicknessStage.NONE
            ? (rate > 10.0 ? 0xFFFFCC33 : 0xFF44CC66)
            : 0xFFFF4444;
        graphics.renderOutline(x, y, width, height, borderColor);

        graphics.drawString(mc.font, title, x + 6, y + 4, borderColor, false);
        graphics.drawString(mc.font, rateLine, x + 6, y + 14, 0xFFE6ECE8, false);
        graphics.drawString(mc.font, doseLine, x + 6, y + 24, 0xFFE6ECE8, false);
        graphics.drawString(mc.font, stageLine, x + 6, y + 34, borderColor, false);
    }
}
