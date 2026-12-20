package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.radiation.RadiationSicknessStage;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.radiation.EntityRadiationDose;
import io.github.antonovichkorp.chemmod.radiation.WorldRadiationField;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Locale;

/**
 * Handheld dosimeter (plan 6.3).
 * Measures both an isotope sample in the off-hand (Bq) and the live shielded ambient radiation
 * field (µSv/h) plus the player's accumulated dose (mSv) and radiation sickness stage.
 */
public final class DosimeterItem extends Item {
    public DosimeterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack dosimeter = player.getItemInHand(hand);
        ItemStack sample = player.getItemInHand(hand == InteractionHand.MAIN_HAND
            ? InteractionHand.OFF_HAND
            : InteractionHand.MAIN_HAND);
        RadioactiveContents contents = sample.get(ChemComponents.RADIOACTIVE_CONTENTS.get());

        if (!level.isClientSide) {
            if (contents != null) {
                try {
                    double activity = RadiationNuclides.activityBecquerel(contents);
                    player.displayClientMessage(
                        Component.translatable(
                            "message.chemmod.dosimeter.reading",
                            sample.getHoverName(),
                            String.format(Locale.ROOT, "%.3f", activity)
                        ).withStyle(ChatFormatting.RED),
                        true
                    );
                } catch (IllegalArgumentException exception) {
                    player.displayClientMessage(
                        Component.translatable("message.chemmod.dosimeter.invalid", exception.getMessage())
                            .withStyle(ChatFormatting.RED),
                        true
                    );
                }
            } else {
                WorldRadiationField radField = level.getData(ChemAttachments.RADIATION_FIELD.get());
                EntityRadiationDose dose = player.getData(ChemAttachments.RADIATION_DOSE.get());
                double rateUsvH = radField.doseRateMicrosievertPerHourAt(level, player.position())
                    + EntityRadiationDose.carriedContaminationDoseRate(player);
                double totalMsv = dose.accumulatedMicrosievert() / 1_000.0;
                RadiationSicknessStage stage = dose.stage();
                ChatFormatting color = stage == RadiationSicknessStage.NONE
                    ? (rateUsvH > 10.0 ? ChatFormatting.YELLOW : ChatFormatting.GREEN)
                    : ChatFormatting.RED;
                player.displayClientMessage(
                    Component.translatable(
                        "message.chemmod.dosimeter.field_reading",
                        String.format(Locale.ROOT, "%.2f", rateUsvH),
                        String.format(Locale.ROOT, "%.3f", totalMsv),
                        Component.translatable("radiation.chemmod.stage." + stage.name().toLowerCase(Locale.ROOT))
                    ).withStyle(color),
                    true
                );
            }
        }
        return InteractionResultHolder.sidedSuccess(dosimeter, level.isClientSide);
    }

    @Override
    public void appendHoverText(
        ItemStack stack,
        TooltipContext context,
        List<Component> tooltip,
        TooltipFlag flag
    ) {
        tooltip.add(Component.translatable("tooltip.chemmod.dosimeter.usage")
            .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.chemmod.dosimeter.field_active")
            .withStyle(ChatFormatting.AQUA));
    }
}
