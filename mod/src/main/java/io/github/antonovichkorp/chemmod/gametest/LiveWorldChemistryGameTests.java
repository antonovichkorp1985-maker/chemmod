package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine;
import io.github.antonovichkorp.chemmod.core.chemistry.CompatibilitySeverity;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine;
import io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityAssessment;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityModel;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.world.WorldChemistryEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

/**
 * Live world chemistry GameTests: alkali metal + water (Na -> H2 + blast) and live H2 + O2
 * gas-cloud detonation (2 H2 + O2 -> 2 H2O).
 */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LiveWorldChemistryGameTests {

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void sodiumInWaterReactsExothermicallyAndEvolvesHydrogen(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));

        Molecule sodium = Molecule.Companion.fromSMILESlike("[Na]");
        LiveInorganicReaction reaction = PeriodicInorganicEngine.reactWithWater(sodium, 2.0, 298.15);
        if (reaction == null || reaction.getExplosionPower() <= 0.0F) {
            helper.fail("Expected sodium + water to produce an exothermic explosive reaction");
            return;
        }

        WorldChemistryEvents.executeLiveWaterReaction(
            helper.getLevel(), pos, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, reaction
        );

        Molecule h2 = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule h2o = Molecule.Companion.fromSMILESlike("O");
        double h2Moles = gas.molesAt(pos, h2);
        double h2oMoles = gas.molesAt(pos, h2o);
        gas.field().removeMoles(gas.cellOf(pos), h2, h2Moles);
        gas.field().removeMoles(gas.cellOf(pos), h2o, h2oMoles);
        if (h2Moles <= 0.0 && h2oMoles <= 0.0) {
            helper.fail("Expected sodium + water to evolve H2 (or burn it to H2O steam) in WorldGasField");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void hydrogenAndOxygenCloudDetonatesLiveIntoWaterVapor(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(new BlockPos(3, 2, 3)).above(24);

        Molecule h2 = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule o2 = Molecule.Companion.fromSMILESlike("O=O");
        Molecule h2o = Molecule.Companion.fromSMILESlike("O");

        gas.releaseMolecules(pos, Map.of(h2, 4.0, o2, 2.0));
        boolean exploded = WorldChemistryEvents.checkAndExplodeCell(helper.getLevel(), gas, pos);
        double steamAfter = gas.molesAt(pos, h2o);
        gas.field().removeMoles(gas.cellOf(pos), h2o, steamAfter);

        if (!exploded) {
            helper.fail("Expected ignitable H2 + O2 cloud to detonate live");
            return;
        }
        if (steamAfter < 3.9) {
            helper.fail("Expected 2 H2 + O2 -> 2 H2O stoichiometry (~4.0 mol H2O), got " + steamAfter);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void unboundedPeriodicLawAndIslandOfStabilityAndPhWorkInModRuntime(GameTestHelper helper) {
        if (PeriodicInorganicEngine.periodicTableElements().size() < 118) {
            helper.fail("Expected all 118 elements exposed in periodicTableElements()");
            return;
        }
        if (PeriodicLaw.periodOf(126) != 8 || PeriodicLaw.blockOf(126) != OrbitalBlock.G) {
            helper.fail("Expected Z=126 (Unbihexium) in Period 8 g-block");
            return;
        }
        NuclearStabilityAssessment fl298 = NuclearStabilityModel.assess(114, 298);
        if (!fl298.getInIslandOfStability()) {
            helper.fail("Expected Fl-298 (Z=114, N=184) to be inside the Island of Stability");
            return;
        }
        Molecule hcl = Molecule.Companion.fromSMILESlike("Cl");
        double ph = AcidBaseEngine.computeSolutionPh(Map.of(hcl, 0.1));
        if (ph < 0.8 || ph > 1.2) {
            helper.fail("Expected 0.1 M HCl pH ~ 1.0, got " + ph);
            return;
        }
        Molecule hf = Molecule.Companion.fromSMILESlike("F");
        if (VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.BOROSILICATE_GLASS, hf, 298.15).getSeverity() != CompatibilitySeverity.SEVERE_CORROSION) {
            helper.fail("Expected HF to severely etch borosilicate glass");
            return;
        }
        if (LuminescenceEngine.evaluate(Molecule.Companion.fromSMILESlike("[Ra]"), 293.15).getMechanism() != LuminescenceMechanism.RADIOLUMINESCENCE) {
            helper.fail("Expected Radium to exhibit radioluminescence");
            return;
        }
        if (HeatTransferEngine.stepThermalState(293.15, 293.15, 120.0, 0.008, 12.0, 0.88, 0.0, 6000.0, 1.0).getFinalTempK() <= 330.0) {
            helper.fail("Expected exothermic heat to raise vial temperature");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void excavatedRockCarvingPreservesStateDetachesIslandsAndFiltersBlocksTools(GameTestHelper helper) {
        var level = helper.getLevel();
        // 1. Eligible vs ineligible rocks & tools
        if (!io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState())
            || !io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(net.minecraft.world.level.block.Blocks.BASALT.defaultBlockState())
            || !io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState())) {
            helper.fail("Expected stone/basalt/deepslate to be chippable rocks");
            return;
        }
        if (io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState())
            || io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState())
            || io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState())) {
            helper.fail("Non-rock blocks (planks/chest/iron) must NOT be chippable");
            return;
        }
        if (!io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippingTool(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE))
            || !io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippingTool(new net.minecraft.world.item.ItemStack(io.github.antonovichkorp.chemmod.content.ChemItems.METALWORKING_HAMMER.get()))
            || !io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippingTool(new net.minecraft.world.item.ItemStack(io.github.antonovichkorp.chemmod.content.ChemItems.METALWORKING_CHISEL.get()))) {
            helper.fail("Expected pickaxe/hammer/chisel to be valid chipping tools");
            return;
        }
        if (io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippingTool(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK))) {
            helper.fail("Stick must NOT be a valid chipping tool");
            return;
        }

        // 2. Full BlockState property preservation (Basalt with AXIS=X) + carving + BFS island detachment + drop fragment
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.north(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.south(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.east(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.west(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos, io.github.antonovichkorp.chemmod.content.ChemBlocks.EXCAVATED_ROCK.get().defaultBlockState());
        if (!(level.getBlockEntity(pos) instanceof io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity be)) {
            helper.fail("Expected ExcavatedRockBlockEntity at target pos");
            return;
        }
        var rotatedBasalt = net.minecraft.world.level.block.Blocks.BASALT.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.X);
        be.setHostState(rotatedBasalt);
        var savedTag = be.saveWithoutMetadata(level.registryAccess());
        var reloaded = new io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity(pos, be.getBlockState());
        reloaded.loadWithComponents(savedTag, level.registryAccess());
        if (!reloaded.hostState().equals(rotatedBasalt)) {
            helper.fail("Expected full BlockState properties (basalt axis=x) to round-trip, got " + reloaded.hostState());
            return;
        }

        // Carve corner neighbors of (7,7,7) to isolate (7,7,7) into a floating island!
        be.carveCell(6, 7, 7);
        be.carveCell(7, 6, 7);
        be.carveCell(7, 7, 6);
        int detached = be.detachUnsupportedIslands();
        if (detached != 1 || be.isCellSolid(7, 7, 7) || be.remainingSubVoxels() != 508) {
            helper.fail("Expected isolated sub-voxel (7,7,7) to detach! detached=" + detached + ", rem=" + be.remainingSubVoxels());
            return;
        }
        var basaltDrop = io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity.dropStackForHost(rotatedBasalt, 1);
        var stoneDrop = io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity.dropStackForHost(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 1);
        if (!basaltDrop.is(net.minecraft.world.item.Items.BASALT) || !stoneDrop.is(net.minecraft.world.item.Items.COBBLESTONE)) {
            helper.fail("Expected host-matched rock drops (basalt->basalt, stone->cobblestone)");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void shiftRightClickVialTossesSampleInAirAndOverWaterAndPreservesTwoHandMix(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        // Put water 2 blocks north of player
        level.setBlockAndUpdate(origin.north(2), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());

        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
        player.setYRot(180.0F); // looking North toward water
        player.setXRot(0.0F);
        player.setShiftKeyDown(true);

        var naMol = Molecule.Companion.fromSMILESlike("[Na]");
        var vialMain = new net.minecraft.world.item.ItemStack(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get());
        vialMain.set(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get(),
            io.github.antonovichkorp.chemmod.content.SubstanceContents.fromMolecule(naMol, 1_000_000L, 999_000));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, vialMain);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, net.minecraft.world.item.ItemStack.EMPTY);

        var box = new net.minecraft.world.phys.AABB(origin).inflate(6.0);
        // 1. Shift+RMB aiming directly toward water -> MUST spawn a thrown unsealed sample (not direct pour!)
        vialMain.getItem().use(level, player, net.minecraft.world.InteractionHand.MAIN_HAND);
        var tossedAfterWaterAim = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box,
            e -> Boolean.TRUE.equals(e.getItem().get(io.github.antonovichkorp.chemmod.content.ChemComponents.UNSEALED_SAMPLE.get())));
        if (tossedAfterWaterAim.size() != 1) {
            helper.fail("Expected Shift+RMB aiming at water to spawn 1 thrown unsealed sample, got " + tossedAfterWaterAim.size());
            return;
        }

        // 2. Shift+RMB from OFF_HAND aiming at air (looking up) -> MUST spawn another thrown unsealed sample!
        player.setXRot(-45.0F);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, vialMain);
        vialMain.getItem().use(level, player, net.minecraft.world.InteractionHand.OFF_HAND);
        var tossedAfterOffhand = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box,
            e -> Boolean.TRUE.equals(e.getItem().get(io.github.antonovichkorp.chemmod.content.ChemComponents.UNSEALED_SAMPLE.get())));
        if (tossedAfterOffhand.size() != 2) {
            helper.fail("Expected Shift+RMB in offhand aiming at air to spawn a 2nd thrown sample, got " + tossedAfterOffhand.size());
            return;
        }

        // 3. Two-handed Shift+RMB mixing when BOTH hands hold filled vials (HCl + NaOH) -> preserves mixing!
        var hclVial = new net.minecraft.world.item.ItemStack(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get());
        hclVial.set(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get(),
            io.github.antonovichkorp.chemmod.content.SubstanceContents.fromMolecule(Molecule.Companion.fromSMILESlike("Cl"), 500_000L, 999_000));
        var naohVial = new net.minecraft.world.item.ItemStack(io.github.antonovichkorp.chemmod.content.ChemItems.SUBSTANCE_VIAL.get());
        naohVial.set(io.github.antonovichkorp.chemmod.content.ChemComponents.SUBSTANCE.get(),
            io.github.antonovichkorp.chemmod.content.SubstanceContents.fromMolecule(Molecule.Companion.fromSMILESlike("[Na+].[OH-]"), 500_000L, 999_000));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, hclVial);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, naohVial);
        hclVial.getItem().use(level, player, net.minecraft.world.InteractionHand.MAIN_HAND);
        var tossedAfterMix = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box,
            e -> Boolean.TRUE.equals(e.getItem().get(io.github.antonovichkorp.chemmod.content.ChemComponents.UNSEALED_SAMPLE.get())));
        if (tossedAfterMix.size() != 2) {
            helper.fail("Expected two-handed Shift+RMB to mix instead of tossing a 3rd sample!");
            return;
        }
        helper.succeed();
    }
}
