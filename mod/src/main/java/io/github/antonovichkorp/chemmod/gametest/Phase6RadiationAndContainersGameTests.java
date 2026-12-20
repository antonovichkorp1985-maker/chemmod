package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.material.ContainerMaterial;
import io.github.antonovichkorp.chemmod.core.radiation.DecontaminationMethod;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationEmission;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationKind;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationSourceProfile;
import io.github.antonovichkorp.chemmod.core.radiation.RadonEmanationModel;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.radiation.ContainerIntegrityService;
import io.github.antonovichkorp.chemmod.radiation.EntityRadiationDose;
import io.github.antonovichkorp.chemmod.radiation.WorldRadiationField;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Phase 6 (M6) world-side GameTests: shielding attenuation (6.3/6.4), Rn-220 emanation and
 * ventilation (6.5), structural container breach + gas-field leak (6.6), and item
 * contamination/decontamination (6.7).
 */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase6RadiationAndContainersGameTests {

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void radiationDoseDropsBehindLeadWall(GameTestHelper helper) {
        WorldRadiationField rad = helper.getLevel().getData(ChemAttachments.RADIATION_FIELD.get());
        rad.clearSources();

        BlockPos sourcePos = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos probePos = helper.absolutePos(new BlockPos(5, 2, 1));
        RadiationSourceProfile gammaSource = new RadiationSourceProfile(
            "test_gamma_source",
            List.of(new RadiationEmission(RadiationKind.GAMMA, 500.0))
        );
        rad.addSource(sourcePos, gammaSource);

        // Clear air between source and probe
        helper.setBlock(new BlockPos(2, 2, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(3, 2, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(4, 2, 1), Blocks.AIR);
        double openAirRate = rad.doseRateMicrosievertPerHourAt(helper.getLevel(), probePos);

        // Place 2-block obsidian/lead-equivalent shield wall
        helper.setBlock(new BlockPos(3, 2, 1), Blocks.OBSIDIAN);
        helper.setBlock(new BlockPos(4, 2, 1), Blocks.OBSIDIAN);
        double shieldedRate = rad.doseRateMicrosievertPerHourAt(helper.getLevel(), probePos);

        rad.clearSources();

        if (openAirRate <= 1.0) {
            helper.fail("Expected significant open-air dose rate, got " + openAirRate);
            return;
        }
        if (shieldedRate >= openAirRate * 0.05) {
            helper.fail("Expected heavy shield to attenuate gamma strongly: open=" + openAirRate + ", shielded=" + shieldedRate);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void radonAccumulatesWithoutVentilationAndClearsWithExhaust(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        WorldRadiationField rad = helper.getLevel().getData(ChemAttachments.RADIATION_FIELD.get());

        BlockPos closedShaft = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos ventedShaft = helper.absolutePos(new BlockPos(2, 2, 2)).offset(16, 0, 0);

        rad.setRadonEmanator(closedShaft, 0.1);
        rad.setRadonEmanator(ventedShaft, 0.1);
        rad.setVentilationExtraction(ventedShaft, 0.5);

        for (int i = 0; i < 20; i++) {
            rad.advanceRadon(helper.getLevel(), gas, 1.0);
        }

        double closedMoles = gas.molesAt(closedShaft, RadonEmanationModel.radonMolecule());
        double ventedMoles = gas.molesAt(ventedShaft, RadonEmanationModel.radonMolecule());

        rad.setRadonEmanator(closedShaft, 0.0);
        rad.setRadonEmanator(ventedShaft, 0.0);
        rad.setVentilationExtraction(ventedShaft, 0.0);

        if (closedMoles <= 0.1) {
            helper.fail("Expected Rn-220 to accumulate in unventilated shaft, got " + closedMoles);
            return;
        }
        if (ventedMoles > 1.0e-6) {
            helper.fail("Expected ventilation to keep Rn-220 cleared, got " + ventedMoles);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void hfAndNovelFluoroacidBreachGlassAndLeakWhilePtfeSurvives(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos leakPos = helper.absolutePos(new BlockPos(3, 2, 3));

        Molecule hf = Molecule.Companion.fromSMILESlike("F");
        Molecule fluorosulfonicAcid = Molecule.Companion.fromSMILESlike("O=S(=O)(O)F");

        boolean ptfeBreached = ContainerIntegrityService.checkAndLeakIfBreached(
            helper.getLevel(), gas, leakPos, ContainerMaterial.PTFE, hf, 1.5, 298.15, 3600.0
        );
        if (ptfeBreached) {
            helper.fail("HF should never breach PTFE at room temperature");
            return;
        }

        boolean glassBreachedByHf = ContainerIntegrityService.checkAndLeakIfBreached(
            helper.getLevel(), gas, leakPos, ContainerMaterial.GLASS, hf, 1.5, 298.15, 30.0
        );
        double leakedHf = gas.molesAt(leakPos, hf);
        if (!glassBreachedByHf || leakedHf < 1.49) {
            helper.fail("Expected HF to breach glass at 30s and leak into gas field (breached=" + glassBreachedByHf + ", leaked=" + leakedHf + ")");
            return;
        }

        boolean glassBreachedByNovel = ContainerIntegrityService.checkAndLeakIfBreached(
            helper.getLevel(), gas, leakPos, ContainerMaterial.GLASS, fluorosulfonicAcid, 0.5, 298.15, 30.0
        );
        if (!glassBreachedByNovel) {
            helper.fail("Expected novel fluoroacid O=S(=O)(O)F to breach glass by structure without ID table");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void contaminatedItemCarriesDoseUntilDecontaminated(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        WorldRadiationField.contaminateItem(pickaxe, "chemmod:thorium_232", 4000.0, 500.0);
        player.getInventory().setItem(0, pickaxe);

        double dirtyRate = EntityRadiationDose.carriedContaminationDoseRate(player);
        if (dirtyRate <= 0.0) {
            helper.fail("Expected contaminated item in inventory to emit positive dose rate, got " + dirtyRate);
            return;
        }

        WorldRadiationField.decontaminateItem(pickaxe, DecontaminationMethod.DISASSEMBLY);
        double cleanRate = EntityRadiationDose.carriedContaminationDoseRate(player);
        if (cleanRate != 0.0 || pickaxe.has(ChemComponents.SURFACE_CONTAMINATION.get())) {
            helper.fail("Expected decontaminated item to carry zero dose and no contamination component, got " + cleanRate);
            return;
        }
        helper.succeed();
    }
}
