package io.github.antonovichkorp.chemmod.integration.bridge;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.bridge.BridgeRejectionReason;
import io.github.antonovichkorp.chemmod.core.bridge.GregTechBridgeModel;
import io.github.antonovichkorp.chemmod.core.bridge.MekanismBridgeModel;
import io.github.antonovichkorp.chemmod.core.bridge.MekanismConversionResult;
import io.github.antonovichkorp.chemmod.core.bridge.MolarBridgePacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;

/**
 * Optional, toggleable runtime bridges for Mekanism (5.4 E1) and GregTech / GTCEu (5.5 E3).
 *
 * <p>Zero compile-time or runtime dependency on Mekanism or GTCEu: ChemMod remains 100% standalone.
 * Each bridge activates only when enabled AND the target mod is present (or when invoked explicitly
 * by tests/modpack scripts).
 */
public final class OptionalModBridges {
    public static final String MEKANISM_MOD_ID = "mekanism";
    public static final String GTCEU_MOD_ID = "gtceu";

    private static volatile boolean mekanismEnabled = true;
    private static volatile boolean gregTechEnabled = true;

    public static boolean isMekanismBridgeActive() {
        return mekanismEnabled && ModList.get().isLoaded(MEKANISM_MOD_ID);
    }

    public static boolean isGregTechBridgeActive() {
        return gregTechEnabled && ModList.get().isLoaded(GTCEU_MOD_ID);
    }

    public static void setMekanismEnabled(boolean enabled) {
        mekanismEnabled = enabled;
    }

    public static void setGregTechEnabled(boolean enabled) {
        gregTechEnabled = enabled;
    }

    /**
     * Convert a ChemMod substance into Mekanism molar units with >= 99.9% purity gate.
     * On rejection (e.g. < 99.9% purity or mixture), notifies the player via Action Bar toast.
     */
    public static MekanismConversionResult convertToMekanism(
        Molecule molecule,
        double moles,
        double purity,
        @Nullable ServerPlayer player
    ) {
        MekanismConversionResult result = MekanismBridgeModel.toMekanism(molecule, moles, purity);
        notifyIfRejected(result, player);
        return result;
    }

    /** Convert a mixture toward Mekanism; multi-component mixtures are rejected with a toast. */
    public static MekanismConversionResult convertMixtureToMekanism(
        Map<Molecule, Double> components,
        @Nullable ServerPlayer player
    ) {
        MekanismConversionResult result = MekanismBridgeModel.mixtureToMekanism(components);
        notifyIfRejected(result, player);
        return result;
    }

    /** Exact 1:1 molar conversion from ChemMod to GregTech. */
    public static MolarBridgePacket toGregTech(Molecule molecule, double chemModMoles) {
        return GregTechBridgeModel.toGregTech(molecule, chemModMoles);
    }

    /** Exact 1:1 molar conversion from GregTech to ChemMod. */
    public static MolarBridgePacket fromGregTech(Molecule molecule, double gtMoles) {
        return GregTechBridgeModel.fromGregTechMoles(molecule, gtMoles);
    }

    private static void notifyIfRejected(MekanismConversionResult result, @Nullable ServerPlayer player) {
        if (player == null || !(result instanceof MekanismConversionResult.Rejected rejected)) return;
        Component msg;
        if (rejected.getReason() == BridgeRejectionReason.PURITY_TOO_LOW && rejected.getActualPurity() != null) {
            msg = Component.translatable(
                rejected.getToastKey(),
                String.format(Locale.ROOT, "%.2f", rejected.getActualPurity() * 100.0)
            ).withStyle(ChatFormatting.RED);
        } else {
            msg = Component.translatable(rejected.getToastKey()).withStyle(ChatFormatting.RED);
        }
        player.displayClientMessage(msg, true);
    }

    private OptionalModBridges() {}
}
