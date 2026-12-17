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
                .then(Commands.literal("physics")
                    .then(Commands.literal("nuclear").executes(ctx -> printNuclearDemo(ctx.getSource())))
                    .then(Commands.literal("quantum").executes(ctx -> printQuantumDemo(ctx.getSource())))
                    .then(Commands.literal("fluid").executes(ctx -> printFluidDemo(ctx.getSource()))))
                .then(Commands.literal("weight")
                    .executes(ctx -> {
                        var player = ctx.getSource().getPlayerOrException();
                        double kg = PlayerCarryWeightEvents.computeInventoryMassKg(player);
                        var a = io.github.antonovichkorp.chemmod.core.physics.StructuralAndErgonomicsEngine.evaluateCarryLoad(kg);
                        ctx.getSource().sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                            "[Carry Weight] Масса в инвентаре: %.2f кг (комфорт до %.0f кг) | Скорость: %.0f%% | Расход: %.1f ккал/мин",
                            kg, a.getMaxComfortableKg(), a.getMovementSpeedMultiplier() * 100.0, a.getMetabolicBurnKcalPerMin()
                        )).withStyle(a.isOverloaded() ? ChatFormatting.YELLOW : ChatFormatting.GREEN), false);
                        return 1;
                    }))
                .then(Commands.literal("geology")
                    .executes(ctx -> {
                        var player = ctx.getSource().getPlayerOrException();
                        var pos = player.blockPosition();
                        var seed = player.serverLevel().getSeed();
                        var p = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine
                            .veinProvinceAt(pos.getX(), pos.getY(), pos.getZ(), seed);
                        var geo = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine
                            .geothermalAt(pos.getY(), 288.15);
                        ctx.getSource().sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                            "[Geology] Провинция (%d,%d,%d) | Зона: %s\n"
                                + "  Осн: %s (%s) | Втор: %s | Порода: %s | Примесь: %s\n"
                                + "  Геотермия (y=%d): T=%.1f °C | P_лит=%.1f МПа | P_пор=%.1f МПа",
                            p.getProvinceX(), p.getProvinceY(), p.getProvinceZ(), p.getZone().name(),
                            p.getPrimary().getMolecule().formula(), p.getPrimary().getMineralFamily(),
                            p.getSecondary().getMolecule().formula(),
                            p.getBetween().getMolecule().formula(),
                            p.getSporadic().getMolecule().formula(),
                            pos.getY(), geo.getRockTemperatureK() - 273.15,
                            geo.getLithostaticPressureMPa(), geo.getHydrostaticPressureMPa()
                        )).withStyle(ChatFormatting.AQUA), false);
                        return 1;
                    }))
                .then(Commands.literal("health")
                    .executes(ctx -> {
                        var player = ctx.getSource().getPlayerOrException();
                        var bio = player.getData(io.github.antonovichkorp.chemmod.gas.ChemAttachments.PLAYER_BIOLOGY.get());
                        var pathogen = bio.activePathogen();
                        double tetLoad = (pathogen == io.github.antonovichkorp.chemmod.core.physics.PathogenClass.BACTERIAL_SPORE)
                            ? bio.pathogenLoad() : 0.0;
                        var neuro = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine
                            .evaluateNeuromuscularState(tetLoad, bio.spineGrade(), bio.armGrade(), player.tickCount * 0.05);
                        double clo = PlayerBiologyEvents.computeClothingClo(player);
                        double ambC = PlayerBiologyEvents.estimateAmbientTempC(player);
                        ctx.getSource().sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                            "[Health] T тела: %.1f °C (воздух %.1f °C) | Одежда: %s\n"
                                + "  Ожоги: Терм=%d ст. | Хим=%d ст. | Обморожение=%d ст.\n"
                                + "  Инфекция: %s (%.0f%%) | Иммунитет: %.0f%% | Вит.C=%.0f%% Вит.D=%.0f%% Fe=%.0f%%\n"
                                + "  ОДА: Ноги=%s | Руки=%s | Позвоночник=%s | Тремор=%.2f° | Изгиб=%.1f°",
                            bio.bodyTemperatureC(), ambC,
                            clo < 0.05 ? "ГОЛЫЙ (0.0 clo)" : String.format(java.util.Locale.ROOT, "%.2f clo", clo),
                            bio.thermalBurn().getLevel(), bio.chemicalBurn().getLevel(), bio.frostbiteBurn().getLevel(),
                            pathogen != null ? pathogen.name() : "нет",
                            bio.pathogenLoad() * 100.0, bio.immunityLevel() * 100.0,
                            bio.vitaminC() * 100.0, bio.vitaminD() * 100.0, bio.iron() * 100.0,
                            bio.legGrade().name(), bio.armGrade().name(), bio.spineGrade().name(),
                            neuro.getHandTremorDegrees(), neuro.getSpinalArchDegrees()
                        )).withStyle(ChatFormatting.GREEN), false);
                        return 1;
                    }))
                .then(Commands.literal("optics")
                    .then(Commands.literal("trace")
                        .executes(ctx -> {
                            var player = ctx.getSource().getPlayerOrException();
                            var bounces = WorldOpticsEngine.traceOpticalBeam(
                                player.serverLevel(), player.getEyePosition(), player.getLookAngle(), 6, 32.0
                            );
                            if (bounces.isEmpty()) {
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                    "[Optics] Луч поглощён диффузной поверхностью или ушёл в небо (нет отражения)."
                                ).withStyle(ChatFormatting.GRAY), false);
                                return 1;
                            }
                            StringBuilder sb = new StringBuilder("[Optics] Отражений: ").append(bounces.size());
                            for (int i = 0; i < bounces.size(); i++) {
                                var b = bounces.get(i);
                                sb.append(String.format(java.util.Locale.ROOT,
                                    "\n  #%d %s @ (%d,%d,%d) | θ=%.1f° | R=%.1f%% | I=%.1f%%",
                                    i + 1, b.blockName(), b.blockPos().getX(), b.blockPos().getY(), b.blockPos().getZ(),
                                    b.incidenceAngleDeg(), b.reflectancePercent(), b.remainingIntensity() * 100.0
                                ));
                            }
                            ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.AQUA), false);
                            return bounces.size();
                        })))
                .then(Commands.literal("infect")
                    .requires(src -> src.hasPermission(2))
                    .then(Commands.literal("tetanus").executes(ctx -> {
                        var p = ctx.getSource().getPlayerOrException();
                        p.getData(io.github.antonovichkorp.chemmod.gas.ChemAttachments.PLAYER_BIOLOGY.get())
                            .setInfection(io.github.antonovichkorp.chemmod.core.physics.PathogenClass.BACTERIAL_SPORE, 0.75);
                        ctx.getSource().sendSuccess(() -> Component.literal("[Test] Активирован столбняк (тремор рук + опистотонус позвоночника).").withStyle(ChatFormatting.RED), false);
                        return 1;
                    }))
                    .then(Commands.literal("clear").executes(ctx -> {
                        var p = ctx.getSource().getPlayerOrException();
                        p.getData(io.github.antonovichkorp.chemmod.gas.ChemAttachments.PLAYER_BIOLOGY.get()).resetOnRespawn();
                        ctx.getSource().sendSuccess(() -> Component.literal("[Test] Все инфекции и травмы сняты.").withStyle(ChatFormatting.GREEN), false);
                        return 1;
                    })))
        );
    }

    private static int printNuclearDemo(net.minecraft.commands.CommandSourceStack source) {
        var u235 = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateFission(92, 235);
        var dt = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateFusion(1, 2, 1, 3, 15.0, 2.0e20, 3.0);
        var kin = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateReactorKinetics(1.002, 12);
        source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
            "[Nuclear] U-235: fissile=%s, Q=%.1f MeV, ν=%.2f, m_crit=%.1f kg | D+T: Q=%.2f MeV, ignition=%s | k_eff=%.3f (%s)",
            u235.isThermallyFissile(), u235.getEnergyReleasedMeV(), u235.getPromptNeutronsNu(),
            u235.getBareCriticalMassKg() != null ? u235.getBareCriticalMassKg() : 0.0,
            dt.getQValueMeV(), dt.getAchievesIgnition(), kin.getKEffective(), kin.getRegime()
        )).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int printQuantumDemo(net.minecraft.commands.CommandSourceStack source) {
        var cs = io.github.antonovichkorp.chemmod.core.model.ElementTable.defaultTable().require("Cs");
        var pe = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.evaluatePhotoelectric(cs, 450.0);
        var tun = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.evaluateTunneling(3.0, 1.0, 1.0);
        double kAlphaCu = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.moseleyKAlphaEnergyEv(29);
        source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
            "[Quantum] Cs @ 450nm: Kmax=%.2f eV (Φ=%.2f eV) | 1nm barrier T=%.3e | Cu Kα=%.0f eV",
            pe.getMaxKineticEnergyEv(), pe.getWorkFunctionEv(), tun.getTransmissionProbability(), kAlphaCu
        )).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static int printFluidDemo(net.minecraft.commands.CommandSourceStack source) {
        var pipe = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluatePipeFlow(998.0, 2.0, 0.05, 10.0, 0.001);
        var aero = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluateAerodynamics(400.0);
        double carnot = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.carnotEfficiency(900.0, 300.0);
        source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
            "[Thermo/Hydro/Aero] Pipe Re=%.0f (%s, ΔP=%.0f Pa) | v=400 m/s: Ma=%.2f (%s, T0=%.0f K) | Carnot(900/300K)=%.1f%%",
            pipe.getReynoldsNumber(), pipe.getRegime().name(), pipe.getPressureDropPa(),
            aero.getMachNumber(), aero.getRegime().name(), aero.getStagnationTemperatureK(), carnot * 100.0
        )).withStyle(ChatFormatting.GREEN), false);
        return 1;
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
