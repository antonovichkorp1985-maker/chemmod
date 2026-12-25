package io.github.antonovichkorp.chemmod.gas;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.CommonSubstance;
import io.github.antonovichkorp.chemmod.core.CommonSubstances;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine;
import io.github.antonovichkorp.chemmod.core.physics.ElectricalBreakdownResult;
import io.github.antonovichkorp.chemmod.core.physics.SuperconductivityAndPlasmaEngine;
import io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine;
import io.github.antonovichkorp.chemmod.world.GeophysicsWorldEvents;
import io.github.antonovichkorp.chemmod.world.WorldChemistryEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Operator-only finite-catalog tools for exercising and inspecting the world gas field. */
@EventBusSubscriber(modid = ChemMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class ChemGasCommands {
    private static final double MAX_RELEASE_MOLES = 1_000_000.0;
    private static final SimpleCommandExceptionType UNKNOWN_SUBSTANCE =
        new SimpleCommandExceptionType(Component.translatable("command.chemmod.gas.unknown_substance"));
    private static final SimpleCommandExceptionType INVALID_GRAPH =
        new SimpleCommandExceptionType(Component.translatable("command.chemmod.gas.invalid_graph"));

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chem")
            .then(Commands.literal("gas")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("release")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("substance", StringArgumentType.word())
                            .then(Commands.argument("moles", DoubleArgumentType.doubleArg(1.0e-9, MAX_RELEASE_MOLES))
                                .executes(context -> release(
                                    context.getSource(),
                                    EntityArgument.getPlayer(context, "player"),
                                    StringArgumentType.getString(context, "substance"),
                                    DoubleArgumentType.getDouble(context, "moles")
                                ))))))
                .then(Commands.literal("inspect")
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(context -> inspect(
                            context.getSource(), EntityArgument.getPlayer(context, "player")
                        )))))
            .then(Commands.literal("arc")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("volts", DoubleArgumentType.doubleArg(100.0, 1_000_000.0))
                    .then(Commands.argument("amps", DoubleArgumentType.doubleArg(1.0, 200_000.0))
                        .executes(context -> triggerArc(
                            context.getSource(),
                            DoubleArgumentType.getDouble(context, "volts"),
                            DoubleArgumentType.getDouble(context, "amps")
                        )))))
            .then(Commands.literal("quake")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("magnitude", DoubleArgumentType.doubleArg(2.5, 9.0))
                    .executes(context -> triggerQuake(
                        context.getSource(),
                        DoubleArgumentType.getDouble(context, "magnitude")
                    ))))
            .then(Commands.literal("volcano")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("silica_percent", DoubleArgumentType.doubleArg(45.0, 78.0))
                    .executes(context -> triggerVolcano(
                        context.getSource(),
                        DoubleArgumentType.getDouble(context, "silica_percent")
                    ))))
            .then(Commands.literal("plasma")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("temperature_k", DoubleArgumentType.doubleArg(300.0, 5.0e8))
                    .then(Commands.argument("field_tesla", DoubleArgumentType.doubleArg(0.0, 50.0))
                        .executes(context -> inspectPlasma(
                            context.getSource(),
                            DoubleArgumentType.getDouble(context, "temperature_k"),
                            DoubleArgumentType.getDouble(context, "field_tesla")
                        )))))
            .then(Commands.literal("tectonics")
                .executes(context -> inspectTectonics(context.getSource())))
            .then(Commands.literal("rift")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("length", DoubleArgumentType.doubleArg(12.0, 96.0))
                    .then(Commands.argument("depth", DoubleArgumentType.doubleArg(6.0, 32.0))
                        .executes(context -> triggerRift(
                            context.getSource(),
                            (int) DoubleArgumentType.getDouble(context, "length"),
                            (int) DoubleArgumentType.getDouble(context, "depth")
                        )))))
            .then(Commands.literal("core")
                .then(Commands.argument("depth_km", DoubleArgumentType.doubleArg(0.0, 6_371.0))
                    .executes(context -> inspectCore(
                        context.getSource(),
                        DoubleArgumentType.getDouble(context, "depth_km")
                    )))));
    }

    private static int triggerRift(CommandSourceStack source, int length, int depth) {
        net.minecraft.core.BlockPos center = net.minecraft.core.BlockPos.containing(source.getPosition());
        int carved = GeophysicsWorldEvents.carveSurfaceRiftFissure(source.getLevel(), center, length, depth);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Tectonic rift canyon opened! Length=%d m, depth=%d m (%d blocks displaced, CO2/SO2/H2S vented)",
            length, depth, carved
        )), true);
        return 1;
    }

    private static int inspectTectonics(CommandSourceStack source) {
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(source.getPosition());
        var s = TectonicPlateEngine.sampleTectonics(source.getLevel().getSeed(), pos.getX(), pos.getZ());
        double rockTempK = TectonicPlateEngine.minecraftDepthTemperatureK(pos.getY(), s.getTectonicHazardIndex());
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Plate #%d (%s, %s) | v=%.1f cm/yr | Fault dist=%.0f m (%s) | Hazard=%.0f%% | Max M_w=%.1f | Ores: %s | Rock T=%.1f K",
            s.getPlateId(), s.getCrustType().name(), s.getDominantRockAssociation(),
            s.getPlateVelocityCmPerYear(), s.getDistanceToBoundaryBlocks(), s.getBoundaryType().name(),
            s.getTectonicHazardIndex() * 100.0, s.getMaxEarthquakeMw(),
            String.join(", ", s.getExpectedOreProvinces()), rockTempK
        )), false);
        return 1;
    }

    private static int inspectCore(CommandSourceStack source, double depthKm) {
        var c = TectonicPlateEngine.samplePlanetaryInterior(depthKm);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Depth %.0f km [%s]: T=%.0f K | P=%.1f GPa | rho=%.0f kg/m^3 | %s | v_P=%.1f km/s, v_S=%.1f km/s%s | Geodynamo=%s",
            c.getDepthKm(), c.getLayerName(), c.getTemperatureK(), c.getPressureGPa(), c.getDensityKgPerM3(),
            c.isLiquid() ? "LIQUID" : "SOLID", c.getPWaveSpeedKmPerS(), c.getSWaveSpeedKmPerS(),
            c.getSWaveBlocked() ? " (S-WAVE BLOCKED!)" : "", c.getGeodynamoActive()
        )), false);
        return 1;
    }

    private static int triggerQuake(CommandSourceStack source, double magnitude) {
        net.minecraft.core.BlockPos center = net.minecraft.core.BlockPos.containing(source.getPosition());
        AtmosphericOzoneAndMechanicsEngine.SeismicEventResult res =
            GeophysicsWorldEvents.triggerEarthquake(source.getLevel(), center, magnitude);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Earthquake M_w %.1f triggered! E=%.2e J | v_P=%.0f m/s, v_S=%.0f m/s | P-S warning=%.1f s",
            res.getMomentMagnitudeMw(), res.getSeismicEnergyJoules(),
            res.getPWaveSpeedMPerS(), res.getSWaveSpeedMPerS(), res.getPsArrivalWarningSeconds()
        )), true);
        return 1;
    }

    private static int triggerVolcano(CommandSourceStack source, double silicaPercent) {
        net.minecraft.world.entity.Entity entity = source.getEntity();
        net.minecraft.core.BlockPos vent = entity != null
            ? net.minecraft.core.BlockPos.containing(entity.getEyePosition().add(entity.getLookAngle().scale(8.0)))
            : net.minecraft.core.BlockPos.containing(source.getPosition());
        var res = GeophysicsWorldEvents.triggerVolcanicEruption(source.getLevel(), vent, silicaPercent);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Volcanic eruption (%.0f%% SiO2): %s | log10(eta)=%.1f Pa*s | stratospheric SO2 risk=%s",
            silicaPercent, res.getEruptionStyle(), res.getLog10MagmaViscosityPaS(), res.getStratosphericSo2WinterRisk()
        )), true);
        return 1;
    }

    private static int inspectPlasma(CommandSourceStack source, double tempK, double fieldT) {
        var res = SuperconductivityAndPlasmaEngine.evaluatePlasmaPhysics(tempK, 1.0e20, fieldT, 2.5, 13.6, 3.0);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Plasma @ %.2e K, %.1f T: alpha=%.4f (%s) | lambda_D=%.2e m | f_pe=%.2e Hz | r_L=%.4f m | Lawson=%.2e keV*s/m^3 | D-T ignition=%s",
            tempK, fieldT, res.getIonizationFraction(), res.isPlasma() ? "PLASMA" : "NEUTRAL GAS",
            res.getDebyeLengthMeters(), res.getPlasmaFrequencyHz(), res.getIonLarmorRadiusMeters(),
            res.getLawsonTripleProductKeVSecPerM3(), res.getReachesDtIgnition()
        )), false);
        return 1;
    }

    private static int triggerArc(CommandSourceStack source, double volts, double amps) {
        net.minecraft.server.level.ServerLevel level = source.getLevel();
        net.minecraft.world.phys.Vec3 pos = source.getPosition();
        net.minecraft.world.entity.Entity entity = source.getEntity();
        net.minecraft.core.BlockPos target = entity != null
            ? net.minecraft.core.BlockPos.containing(entity.getEyePosition().add(entity.getLookAngle().scale(4.0)))
            : net.minecraft.core.BlockPos.containing(pos);
        ElectricalBreakdownResult res = WorldChemistryEvents.triggerLiveArcFlash(level, target, volts, amps, 0.0015);
        if (!res.getBreakdownOccurs()) {
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "No breakdown at %.0f V (Paschen threshold: %.0f V)", volts, res.getPaschenBreakdownVolts())), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "ARC FLASH! %.0f V / %.0f A -> %.1f kW plasma arc, busbar force %.1f N/m",
            volts, amps, res.getArcPowerWatts() / 1_000.0, res.getBusbarElectrodynamicForceNPerM())), true);
        return 1;
    }

    private static int release(CommandSourceStack source, ServerPlayer target, String name, double moles)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommonSubstance sample = CommonSubstances.INSTANCE.find(name);
        if (sample == null) throw UNKNOWN_SUBSTANCE.create();

        Molecule molecule = Molecule.Companion.fromSMILESlike(sample.getStructure());
        if (!molecule.validate().isEmpty()) throw INVALID_GRAPH.create();

        WorldGasField gas = target.serverLevel().getData(ChemAttachments.GAS_FIELD.get());
        var cell = gas.cellOf(target.blockPosition());
        var origin = WorldGasField.representativeBlock(cell);
        gas.releaseMolecules(target.blockPosition(), Map.of(molecule, moles));
        source.sendSuccess(() -> Component.translatable(
            "command.chemmod.gas.release.success", sample.getCanonicalName(), molecule.formula(), moles,
            target.getDisplayName(), origin.getX(), origin.getY(), origin.getZ()), true);
        return 1;
    }

    private static int inspect(CommandSourceStack source, ServerPlayer target) {
        WorldGasField gas = target.serverLevel().getData(ChemAttachments.GAS_FIELD.get());
        var cell = gas.cellOf(target.blockPosition());
        var origin = WorldGasField.representativeBlock(cell);
        List<GasMolecularAmount> contents = gas.molecularContentsIn(cell);
        if (contents.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.chemmod.gas.inspect.empty", target.getDisplayName(),
                origin.getX(), origin.getY(), origin.getZ()), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("command.chemmod.gas.inspect.header", target.getDisplayName(),
            origin.getX(), origin.getY(), origin.getZ()), false);
        Map<String, Double> composition = gas.atmosphereCompositionAt(target.blockPosition());
        double oxygenPercent = composition.getOrDefault("O2", 0.0) * 100.0;
        String formattedOxygenPercent = String.format(Locale.ROOT, "%.2f", oxygenPercent);
        source.sendSuccess(() -> Component.translatable(
            "command.chemmod.gas.inspect.oxygen", formattedOxygenPercent), false);
        for (GasMolecularAmount amount : contents) {
            String formula = amount.getMolecule().formula();
            double fraction = composition.getOrDefault(formula, 0.0);
            String volumePercent = String.format(Locale.ROOT, "%.3f", fraction * 100.0);
            String partsPerMillion = String.format(Locale.ROOT, "%.1f", fraction * 1_000_000.0);
            source.sendSuccess(() -> Component.translatable(
                "command.chemmod.gas.inspect.entry",
                formula, amount.getMolecule().structuralWitness(), amount.getMoles(),
                volumePercent, partsPerMillion), false);
        }
        return contents.size();
    }

    private ChemGasCommands() {
    }
}
