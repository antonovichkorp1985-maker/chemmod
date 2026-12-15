package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.api.ChemFieldApi;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.FoodCompositionContents;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.telemetry.TelemetryChannel;
import io.github.antonovichkorp.chemmod.core.telemetry.TelemetryReading;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.telemetry.FieldSensorService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Phase 7 (M7) and Phase 8 world-side GameTests: read-only ChemFieldApi (7.1), direct field
 * sensors publishing to TelemetryChannel (7.3), and FoodCompositionContents component (8.3).
 */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase7And8GameTests {

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void readOnlyFieldApiQueriesAllThreeFields(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.setBlock(new BlockPos(2, 1, 2), Blocks.LAVA);

        ChemFieldApi.GasSectionSnapshot gasSnap = ChemFieldApi.gasField(helper.getLevel(), SectionPos.of(pos));
        ChemFieldApi.RadiationSectionSnapshot radSnap = ChemFieldApi.radField(helper.getLevel(), SectionPos.of(pos));
        ChemFieldApi.ThermalPointSnapshot thermalSnap = ChemFieldApi.thermalField(helper.getLevel(), pos);

        if (gasSnap.densityKgPerCubicMetre() <= 0.0 || gasSnap.ambientPressurePascals() <= 0.0) {
            helper.fail("Expected positive atmospheric density and pressure from gasField()");
            return;
        }
        if (radSnap.ambientDoseRateMicrosievertPerHour() < 0.0) {
            helper.fail("Radiation dose rate cannot be negative");
            return;
        }
        if (!thermalSnap.nearHeatSource() || !thermalSnap.contactBurnHazard() || thermalSnap.temperatureKelvin() <= 333.15) {
            helper.fail("Expected lava neighbor to raise thermalField above 60C contact-burn threshold, got " + thermalSnap.temperatureKelvin());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void compositionSensorPublishesCl2AndZeroWhenAbsent(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos cleanPos = helper.absolutePos(new BlockPos(1, 2, 1)).offset(48, 0, 48);
        BlockPos chamberPos = helper.absolutePos(new BlockPos(3, 2, 3));
        Molecule cl2 = Molecule.Companion.fromSMILESlike("ClCl");

        TelemetryChannel channel = new TelemetryChannel();
        List<TelemetryReading> readings = new ArrayList<>();
        channel.subscribe("lab/cl2", readings::add);

        FieldSensorService.sampleGasConcentration(helper.getLevel(), cleanPos, cl2, channel, "lab/cl2");
        gas.releaseMolecules(chamberPos, Map.of(cl2, 2.0));
        FieldSensorService.sampleGasConcentration(helper.getLevel(), chamberPos, cl2, channel, "lab/cl2");

        if (readings.size() != 2) {
            helper.fail("Expected 2 telemetry readings, got " + readings.size());
            return;
        }
        if (readings.get(0).getValue() != 0.0) {
            helper.fail("Expected 0.0 Cl2 in clean room, got " + readings.get(0).getValue());
            return;
        }
        if (readings.get(1).getValue() <= 0.0) {
            helper.fail("Expected positive Cl2 concentration in chamber, got " + readings.get(1).getValue());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void foodCompositionComponentPersistsOnItemStack(GameTestHelper helper) {
        ItemStack apple = new ItemStack(Items.APPLE);
        FoodCompositionContents comp = new FoodCompositionContents(0.5, 0.2, 14.0, 85.0, 8.0, 0.0, 1.0);
        apple.set(ChemComponents.FOOD_COMPOSITION.get(), comp);

        FoodCompositionContents read = apple.get(ChemComponents.FOOD_COMPOSITION.get());
        if (read == null || read.vitaminCMg() != 8.0 || read.freshness() != 1.0) {
            helper.fail("FoodCompositionContents failed to store/retrieve on ItemStack");
            return;
        }
        helper.succeed();
    }
}
