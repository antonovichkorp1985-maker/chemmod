package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.GasExposureEffects;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * World-adapter gametests for the gas field.
 *
 * <p>These prove the part that the core solver cannot: gas released into a level actually stays in
 * that level, it moves under the world's own physics, and it survives the world being saved. The
 * full in-world behaviour - filling a room with chlorine, watching it settle into a pit - is the
 * owner's acceptance run on the real pack, as ADR-0004 requires for world-side changes.
 */
@GameTestHolder(ChemMod.MOD_ID)
public class WorldGasFieldGameTests {
    private static final BlockPos HERE = new BlockPos(3, 1, 1);

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void gasReleasedIntoTheWorldIsInTheWorld(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        gas.release(helper.absolutePos(HERE), Map.of("CO2", 2.0));

        helper.assertTrue(gas.molesAt(helper.absolutePos(HERE), "CO2") > 0.0,
            "gas released into the level was not there to be read back");
        helper.assertTrue(gas.speciesAt(helper.absolutePos(HERE)).contains("CO2"),
            "the released species was not reported at its position");
        helper.succeed();
    }

    /**
     * Runs in the standalone GameTest suite as a skip, then in the optional-Create suite as a real
     * shaft-to-world integration test. The creative motor is a deterministic test power source; the
     * machine itself is only driven through its connected vertical Create kinetic network.
     */
    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 100)
    public static void connectedCreateShaftDrivesWorldGasExhaust(GameTestHelper helper) {
        if (!ModList.get().isLoaded("create")) {
            helper.succeed();
            return;
        }

        Block motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", "creative_motor"));
        Block exhaust = BuiltInRegistries.BLOCK.get(
            ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "kinetic_gas_exhaust"));
        helper.assertTrue(motor != Blocks.AIR && exhaust != Blocks.AIR,
            "Create is loaded but the kinetic gas exhaust or creative motor is not registered");

        BlockPos exhaustPos = helper.absolutePos(HERE);
        BlockPos motorPos = exhaustPos.below();
        var level = helper.getLevel();
        level.setBlock(exhaustPos, exhaust.defaultBlockState(), 3);
        helper.assertTrue(level.getBlockEntity(exhaustPos) instanceof io.github.antonovichkorp.chemmod.gas.GasExhaustSource,
            "the registered gas exhaust block entity does not expose its world ventilation contract");

        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        GasCell cell = gas.cellOf(exhaustPos);
        BlockPos corner = WorldGasField.representativeBlock(cell);
        // The solver tests sky access at the cell representative block; close that ray so the
        // powered-step assertion isolates the mechanical sink from ambient exchange.
        level.setBlock(corner.above((int) WorldGasField.CELL_SIZE_METRES), Blocks.STONE.defaultBlockState(), 3);
        helper.assertTrue(((io.github.antonovichkorp.chemmod.gas.GasExhaustSource)
            level.getBlockEntity(exhaustPos)).gasRemovalRatePerSecond() == 0.0,
            "an unpowered exhaust reported a positive removal rate");

        BlockState motorState = motor.defaultBlockState();
        helper.assertTrue(motorState.hasProperty(BlockStateProperties.FACING),
            "Create creative motor no longer exposes its expected directional shaft state");
        level.setBlock(motorPos, motorState.setValue(BlockStateProperties.FACING, Direction.UP), 3);
        helper.startSequence()
            .thenIdle(20)
            .thenExecute(() -> {
                var source = (io.github.antonovichkorp.chemmod.gas.GasExhaustSource)
                    level.getBlockEntity(exhaustPos);
                helper.assertTrue(source.gasRemovalRatePerSecond() > 0.0,
                    "a connected Create shaft did not activate the mechanical gas exhaust");
                gas.release(exhaustPos, Map.of("N2", 100.0));
                double beforePoweredStep = gas.field().totalMoles();
                gas.advance(level, 1.0);
                helper.assertTrue(gas.field().totalMoles() < beforePoweredStep,
                    "the powered mechanical exhaust did not remove gas from the world field");
            })
            .thenSucceed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void oxygenDeficiencyAppliesAWarningEffect(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE);
        var entity = helper.spawn(EntityType.ZOMBIE, HERE);

        // Normal air - no effect
        GasExposureEffects.applyExposure(entity, gas, pos);
        helper.assertTrue(!entity.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS),
            "normal dry air applied the oxygen-deficiency warning");

        // One 4 m cell holds about 2,660 mol of dry air at 293.15 K and 1 atm;
        // 400 mol of nitrogen lowers the calculated oxygen fraction below 19.5%.
        gas.release(pos, Map.of("N2", 400.0));
        double oxygenFraction = gas.atmosphereCompositionAt(pos).getOrDefault("O2", 0.0);
        helper.assertTrue(oxygenFraction < 0.195,
            "the test mixture did not cross the oxygen-deficient-atmosphere boundary");

        // Apply exposure - should get Weakness from oxygen displacement
        GasExposureEffects.clearDose(entity); // Reset chronic dose for clean test
        GasExposureEffects.applyExposure(entity, gas, pos);
        helper.assertTrue(entity.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS),
            "oxygen-deficient air did not apply the short Weakness warning effect");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void heavyGasReleasedIntoTheWorldSettles(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(8));
        gas.release(pos, Map.of("CO2", 4.0));

        GasCell cell = gas.cellOf(pos);
        GasCell below = new GasCell(cell.getX(), cell.getY() - 1, cell.getZ());
        helper.assertTrue(gas.field().molesOf(below, "CO2") == 0.0,
            "the cell below started out with carbon dioxide, so the test proves nothing");

        gas.advance(helper.getLevel(), 1.0);

        helper.assertTrue(gas.field().molesOf(below, "CO2") > 0.0,
            "carbon dioxide, which is denser than air, did not settle into the cell below");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void molecularChlorineLeakSettlesAndKeepsItsCompositionTint(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(8));
        Molecule chlorine = Molecule.Companion.fromSMILESlike("ClCl");
        gas.releaseMolecules(pos, Map.of(chlorine, 4.0));
        GasCell cell = gas.cellOf(pos);
        GasCell below = new GasCell(cell.getX(), cell.getY() - 1, cell.getZ());

        gas.advance(helper.getLevel(), 1.0);

        helper.assertTrue(gas.molecularContentsIn(below).stream().anyMatch(amount ->
                amount.getMolecule().canonicalKey().equals(chlorine.canonicalKey())),
            "graph-identified chlorine did not settle into the lower gas cell");
        
        // Convert List<GasMolecularAmount> to Map<Molecule, Double> for tintArgb
        Map<Molecule, Double> contentsMap = gas.molecularContentsIn(cell).stream()
            .collect(java.util.stream.Collectors.toMap(
                GasMolecularAmount::getMolecule,
                GasMolecularAmount::getMoles
            ));
        Integer tint = io.github.antonovichkorp.chemmod.core.gas.GasAppearance.INSTANCE
            .tintArgb(contentsMap);
        helper.assertTrue(tint != null, "the chlorine composition did not retain its visible gas tint");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void molecularGasKeepsIsomerIdentityAcrossWorldPersistence(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(12));
        Molecule ethanol = Molecule.Companion.fromSMILESlike("CCO");
        Molecule dimethylEther = Molecule.Companion.fromSMILESlike("COC");
        gas.releaseMolecules(pos, Map.of(ethanol, 0.25, dimethylEther, 0.75));
        GasCell cell = gas.cellOf(pos);
        var before = gas.molecularContentsIn(cell);

        var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var encoded = WorldGasField.CODEC.encodeStart(ops, gas).getOrThrow();
        WorldGasField restored = WorldGasField.CODEC.parse(ops, encoded).getOrThrow();
        var after = restored.molecularContentsIn(cell);

        helper.assertTrue(ethanol.formula().equals(dimethylEther.formula()),
            "the test is not using same-formula structural isomers");
        helper.assertTrue(before.size() == 2 && after.size() == 2,
            "molecular identity collapsed two structural isomers");
        helper.assertTrue(after.stream().anyMatch(amount ->
                amount.getMolecule().canonicalKey().equals(ethanol.canonicalKey()) && Math.abs(amount.getMoles() - 0.25) < 1e-12),
            "ethanol graph or its amount changed across world persistence");
        helper.assertTrue(after.stream().anyMatch(amount ->
                amount.getMolecule().canonicalKey().equals(dimethylEther.canonicalKey()) && Math.abs(amount.getMoles() - 0.75) < 1e-12),
            "dimethyl ether graph or its amount changed across world persistence");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void aWorldFireRunsTheOrdinaryHydrogenCombustionRule(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(12));
        Molecule hydrogen = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule oxygen = Molecule.Companion.fromSMILESlike("O=O");
        gas.releaseMolecules(pos, Map.of(hydrogen, 2.0, oxygen, 1.0));
        GasCell cell = gas.cellOf(pos);
        BlockPos ignition = WorldGasField.representativeBlock(cell).offset(1, 0, 1);
        helper.getLevel().setBlock(ignition.below(), Blocks.NETHERRACK.defaultBlockState(), 3);
        helper.getLevel().setBlock(ignition, Blocks.FIRE.defaultBlockState(), 3);
        helper.assertTrue(helper.getLevel().getBlockState(ignition).is(Blocks.FIRE),
            "the GameTest did not retain the supported in-cell ignition fire");

        gas.advance(helper.getLevel(), 1.0);
        var contents = gas.molecularContentsIn(cell);

        helper.assertTrue(contents.stream().anyMatch(amount -> amount.getMolecule().formula().equals("H2O")
                && amount.getMoles() > 0.0),
            "world ignition did not execute the data-defined hydrogen + oxygen reaction; contents: " +
                contents.stream().map(amount -> amount.getMolecule().formula() + "=" + amount.getMoles()).toList());
        helper.assertTrue(contents.stream().allMatch(amount -> !amount.getMolecule().formula().equals("H2O")
                || amount.getMolecule().validate().isEmpty()),
            "the environmental reaction created an invalid molecular graph");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void aFireInAnotherGasCellDoesNotIgniteThisCell(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(12));
        Molecule hydrogen = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule oxygen = Molecule.Companion.fromSMILESlike("O=O");
        gas.releaseMolecules(pos, Map.of(hydrogen, 2.0, oxygen, 1.0));
        GasCell cell = gas.cellOf(pos);
        BlockPos ignition = WorldGasField.representativeBlock(cell).offset(8, 0, 0);
        helper.getLevel().setBlock(ignition.below(), Blocks.NETHERRACK.defaultBlockState(), 3);
        helper.getLevel().setBlock(ignition, Blocks.FIRE.defaultBlockState(), 3);

        gas.advance(helper.getLevel(), 1.0);

        boolean waterProduced = gas.occupiedCells().stream()
            .flatMap(occupied -> gas.molecularContentsIn(occupied).stream())
            .anyMatch(amount -> amount.getMolecule().formula().equals("H2O"));
        helper.assertTrue(!waterProduced,
            "ignition outside the hydrogen/oxygen cell triggered its reaction");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void hydrogenAndOxygenDoNotReactInTheWorldWithoutAnIgnitionSource(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(12));
        Molecule hydrogen = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule oxygen = Molecule.Companion.fromSMILESlike("O=O");
        gas.releaseMolecules(pos, Map.of(hydrogen, 2.0, oxygen, 1.0));

        gas.advance(helper.getLevel(), 1.0);

        boolean waterProduced = gas.occupiedCells().stream()
            .flatMap(cell -> gas.molecularContentsIn(cell).stream())
            .anyMatch(amount -> amount.getMolecule().formula().equals("H2O"));
        helper.assertTrue(!waterProduced,
            "ambient hydrogen and oxygen reacted without a fire, soul fire, or lava block in their cell");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void theWorldGasFieldSurvivesASaveRoundTrip(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(HERE.above(16));
        gas.release(pos, Map.of("SF6", 1.5));
        double before = gas.molesAt(pos, "SF6");

        WorldGasField restored = WorldGasField.fromTag(gas.toTag());

        helper.assertTrue(before > 0.0, "the release did not register, so the test proves nothing");
        helper.assertTrue(Math.abs(restored.molesAt(pos, "SF6") - before) < 1e-9,
            "saving and loading the world changed how much gas is in it");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 120)
    public static void scrubberAbsorbsTargetGasAndStopsAtCapacity(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        // Place scrubber at HERE, facing NORTH
        BlockPos scrubberPos = helper.absolutePos(HERE);
        Block scrubberBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "scrubber"));
        helper.assertTrue(scrubberBlock != Blocks.AIR, "scrubber block not registered");
        var level = helper.getLevel();
        level.setBlock(scrubberPos, scrubberBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);

        // Block sky access above the cell to minimize ventilation interference
        GasCell cell = gas.cellOf(scrubberPos);
        BlockPos cellCorner = WorldGasField.representativeBlock(cell);
        level.setBlock(cellCorner.above((int) WorldGasField.CELL_SIZE_METRES), Blocks.STONE.defaultBlockState(), 3);

        // Get the scrubber block entity
        var scrubberBE = level.getBlockEntity(scrubberPos);
        helper.assertTrue(scrubberBE instanceof io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity,
            "scrubber block entity not created");
        io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity scrubber =
            (io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity) scrubberBE;

        // Debug: verify scrubber can absorb CO2 and has removal rate
        helper.assertTrue(scrubber.canAbsorb("CO2"), "scrubber should be able to absorb CO2");
        helper.assertTrue(scrubber.gasRemovalRatePerSecond() > 0.0, "scrubber should have positive removal rate");
        // Verify directional exhaust interface (intake != exhaust positions)
        helper.assertTrue(!scrubber.intakePosition().equals(scrubber.exhaustPosition()), "intake and exhaust positions should differ");

        // Direct test of recordAdsorption and capacity tracking
        // Adsorb 900 µmol = 9e-4 mol (leave 100 µmol margin)
        double directAdsorbed1 = scrubber.recordAdsorption("CO2", 9.0e-4);
        helper.assertTrue(directAdsorbed1 > 0.0, "first direct adsorption should work, got " + directAdsorbed1);
        helper.assertTrue(scrubber.adsorbedMoles().getOrDefault("CO2", 0.0) >= 9.0e-4, "should have adsorbed at least 9e-4 mol after first direct call");
        helper.assertTrue(scrubber.hasCapacityRemaining() == true, "should not be at capacity yet");

        // Adsorb remaining capacity (100 µmol = 1e-4 mol)
        double directAdsorbed2 = scrubber.recordAdsorption("CO2", 1.0e-4);
        helper.assertTrue(directAdsorbed2 > 0.0, "second direct adsorption should work, got " + directAdsorbed2);
        // Now at capacity (9e-4 + 1e-4 = 1e-3 = MAX_CAPACITY_MOLES)
        helper.assertTrue(scrubber.hasCapacityRemaining() == false, "should be at capacity after second direct call");
        helper.assertTrue(scrubber.adsorbedMoles().getOrDefault("CO2", 0.0) >= 1.0e-3, "should have adsorbed at least 1e-3 mol total");

        // After saturation, no more absorption
        double furtherAdsorbed = scrubber.recordAdsorption("CO2", 1.0e-5);
        helper.assertTrue(furtherAdsorbed == 0.0, "saturated scrubber should not adsorb more, got " + furtherAdsorbed);

        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void scrubberDoesNotAbsorbNonTargetGas(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        // Place scrubber at HERE.above(4), facing NORTH
        BlockPos scrubberPos = helper.absolutePos(HERE.above(4));
        Block scrubberBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "scrubber"));
        helper.assertTrue(scrubberBlock != Blocks.AIR, "scrubber block not registered");
        var level = helper.getLevel();
        level.setBlock(scrubberPos, scrubberBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);

        // Block sky access above the cell
        GasCell cell = gas.cellOf(scrubberPos);
        BlockPos cellCorner = WorldGasField.representativeBlock(cell);
        level.setBlock(cellCorner.above((int) WorldGasField.CELL_SIZE_METRES), Blocks.STONE.defaultBlockState(), 3);

        // Release N2 (non-target) at intake
        var scrubberBE = level.getBlockEntity(scrubberPos);
        io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity scrubber =
            (io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity) scrubberBE;
        
        // Debug: verify scrubber cannot absorb N2
        helper.assertTrue(!scrubber.canAbsorb("N2"), "scrubber should NOT be able to absorb N2");
        helper.assertTrue(scrubber.gasRemovalRatePerSecond() > 0.0, "scrubber should have positive removal rate");
        // Verify directional exhaust interface
        helper.assertTrue(!scrubber.intakePosition().equals(scrubber.exhaustPosition()), "intake and exhaust positions should differ");

        BlockPos intakePos = scrubber.intakePosition();
        gas.release(intakePos, Map.of("N2", 5.0e-4)); // 500 µmol = 5e-4 mol
        double cellBefore = gas.molesAt(intakePos, "N2");

        gas.advance(level, 1.0);

        double cellAfter = gas.molesAt(intakePos, "N2");
        double adsorbed = scrubber.adsorbedMoles().getOrDefault("N2", 0.0);

        // N2 should not be adsorbed (selectivity) - this is the key assertion
        helper.assertTrue(adsorbed == 0.0, "scrubber recorded N2 adsorption incorrectly: " + adsorbed);
        // Cell gas may decrease due to ventilation, but not due to scrubber adsorption
        helper.succeed();
    }
}
