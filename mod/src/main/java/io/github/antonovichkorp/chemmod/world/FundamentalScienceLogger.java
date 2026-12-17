package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Dedicated diagnostic log for Fundamental Science (`logs/fundamental_science.log` + `/fsci log [N]`).
 *
 * Records live chemistry & physics events (gas releases, wind advection, photochemistry,
 * water reactions, gas detonations with confinement & overpressure, vessel corrosion/bursts,
 * and exothermic vial heating) so playtesters can see EXACTLY what reacted, where, and why.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class FundamentalScienceLogger {
    private static final int MAX_MEMORY_ENTRIES = 120;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Deque<String> RECENT = new ArrayDeque<>(MAX_MEMORY_ENTRIES);
    private static final Path LOG_FILE = Path.of("logs", "fundamental_science.log");

    private FundamentalScienceLogger() {}

    public static synchronized void log(String category, String message) {
        String line = "[" + LocalTime.now().format(TIME_FMT) + "] [" + category + "] " + message;
        if (RECENT.size() >= MAX_MEMORY_ENTRIES) {
            RECENT.removeFirst();
        }
        RECENT.addLast(line);
        try {
            if (LOG_FILE.getParent() != null) {
                Files.createDirectories(LOG_FILE.getParent());
            }
            Files.writeString(
                LOG_FILE,
                line + System.lineSeparator(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
            );
        } catch (IOException ignored) {}
    }

    public static synchronized List<String> recent(int count) {
        int n = Math.max(1, Math.min(count, RECENT.size()));
        List<String> all = new ArrayList<>(RECENT);
        return all.subList(Math.max(0, all.size() - n), all.size());
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
            Commands.literal("fsci")
                .then(Commands.literal("log")
                    .executes(ctx -> printLog(ctx.getSource(), 12))
                    .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 50))
                        .executes(ctx -> printLog(ctx.getSource(),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "count")))))
        );
    }

    private static int printLog(net.minecraft.commands.CommandSourceStack source, int count) {
        List<String> lines = recent(count);
        if (lines.isEmpty()) {
            source.sendSuccess(() -> Component.literal("[Fundamental Science] Лог пока пуст (logs/fundamental_science.log)")
                .withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        source.sendSuccess(() -> Component.literal("=== Fundamental Science Log (последние " + lines.size() + ") ===")
            .withStyle(ChatFormatting.AQUA), false);
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
        }
        return lines.size();
    }
}
