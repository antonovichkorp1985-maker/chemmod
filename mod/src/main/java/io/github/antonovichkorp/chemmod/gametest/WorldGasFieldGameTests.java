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

        io.github.antonovichkorp.chemmod.core.gas.GasCell originCell = gas.cellOf(pos);
        boolean waterProduced = gas.occupiedCells().stream()
            .filter(cell -> Math.abs(cell.getX() - originCell.getX()) <= 2
                && Math.abs(cell.getY() - originCell.getY()) <= 2
                && Math.abs(cell.getZ() - originCell.getZ()) <= 2)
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

    // ========== 4.1 Toxidromes, 4.2 Mask Filter, 4.3 H2 Explosion, 4.7 Oxidation, 4.8 G3 ==========

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void chlorineChamberCausesExposureWhileNitrogenAtSameConcentrationDoesNot(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos cl2Pos = helper.absolutePos(HERE.above(20));
        BlockPos n2Pos = helper.absolutePos(HERE.above(28));
        var victimCl2 = helper.spawn(EntityType.ZOMBIE, HERE.above(20));
        var victimN2 = helper.spawn(EntityType.ZOMBIE, HERE.above(28));

        // 5 mol Cl2 + 80 mol H2O in 64 m^3 cell (~1800 ppm Cl2, humid) -> IDLH acid + oxidiser
        gas.releaseMolecules(cl2Pos, Map.of(
            Molecule.Companion.fromSMILESlike("ClCl"), 5.0,
            Molecule.Companion.fromSMILESlike("O"), 80.0
        ));
        // Same 5 mol N2 + 80 mol H2O -> benign (O2 still > 19.5%)
        gas.releaseMolecules(n2Pos, Map.of(
            Molecule.Companion.fromSMILESlike("N#N"), 5.0,
            Molecule.Companion.fromSMILESlike("O"), 80.0
        ));

        float healthBeforeCl2 = victimCl2.getHealth();
        float healthBeforeN2 = victimN2.getHealth();
        GasExposureEffects.clearDose(victimCl2);
        GasExposureEffects.clearDose(victimN2);
        GasExposureEffects.applyExposure(victimCl2, gas, cl2Pos);
        GasExposureEffects.applyExposure(victimN2, gas, n2Pos);

        helper.assertTrue(victimCl2.getHealth() < healthBeforeCl2
                || victimCl2.hasEffect(net.minecraft.world.effect.MobEffects.POISON),
            "chlorine chamber did not harm or poison the entity");
        helper.assertTrue(victimN2.getHealth() == healthBeforeN2
                && !victimN2.hasEffect(net.minecraft.world.effect.MobEffects.POISON),
            "nitrogen at same concentration harmed or poisoned the entity");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void gasMaskFilterProtectsAgainstChlorineUntilSaturatedAndIgnoresNitrogen(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos cl2Pos = helper.absolutePos(HERE.above(36));
        var entity = helper.spawn(EntityType.ZOMBIE, HERE.above(36));

        var mask = new net.minecraft.world.item.ItemStack(io.github.antonovichkorp.chemmod.content.ChemItems.GAS_MASK.get());
        // Small filter capacity (500 µmol = 5e-4 mol) so we can verify consumption & saturation
        var filter = io.github.antonovichkorp.chemmod.content.RespiratorFilterItem.freshFilter(5.0e-4);
        io.github.antonovichkorp.chemmod.content.GasMaskItem.setFilter(mask, filter);
        entity.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, mask);

        // Inert N2 must not be absorbed by the filter
        helper.assertTrue(!io.github.antonovichkorp.chemmod.content.GasMaskItem.canProtectAgainst(mask, "N2"),
            "filter must not consume capacity on inert N2");
        helper.assertTrue(io.github.antonovichkorp.chemmod.content.GasMaskItem.canProtectAgainst(mask, "Cl2"),
            "filter must protect against reactive Cl2");

        // Release ~50 ppm Cl2 (0.14 mol in 64 m^3 cell) + moisture
        gas.releaseMolecules(cl2Pos, Map.of(
            Molecule.Companion.fromSMILESlike("ClCl"), 0.14,
            Molecule.Companion.fromSMILESlike("O"), 80.0
        ));

        float healthBefore = entity.getHealth();
        GasExposureEffects.clearDose(entity);
        GasExposureEffects.applyExposure(entity, gas, cl2Pos);

        double remainingAfterStep = io.github.antonovichkorp.chemmod.content.RespiratorFilterItem
            .getContents(io.github.antonovichkorp.chemmod.content.GasMaskItem.getFilter(mask)).remainingMoles();
        helper.assertTrue(remainingAfterStep < 5.0e-4, "live filter did not consume molar capacity on Cl2");
        helper.assertTrue(entity.getHealth() == healthBefore, "live filter failed to protect entity from Cl2");

        // Saturate filter completely -> protection drops to 0
        io.github.antonovichkorp.chemmod.content.GasMaskItem.tryConsumeFilter(mask, remainingAfterStep);
        helper.assertTrue(!io.github.antonovichkorp.chemmod.content.GasMaskItem.canProtectAgainst(mask, "Cl2"),
            "saturated filter still claimed protection");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void hydrogenInsideFlammabilityEnvelopeExplodesToWaterWhileBelowLelDoesNot(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        Molecule h2 = Molecule.Companion.fromSMILESlike("[H][H]");

        // 1. Below LEL (~1.5% H2 = 40 mol in 64 m^3 cell): NO explosion
        BlockPos leanPos = helper.absolutePos(HERE.above(44));
        GasCell leanCell = gas.cellOf(leanPos);
        BlockPos leanFire = WorldGasField.representativeBlock(leanCell).offset(1, 0, 1);
        helper.getLevel().setBlock(leanFire.below(), Blocks.NETHERRACK.defaultBlockState(), 3);
        helper.getLevel().setBlock(leanFire, Blocks.FIRE.defaultBlockState(), 3);
        gas.releaseMolecules(leanPos, Map.of(h2, 40.0));
        double h2BeforeLean = gas.molesAt(leanPos, h2);
        gas.advance(helper.getLevel(), 1.0);
        // Lean H2 should NOT undergo explosive consumption (majority remains)
        helper.assertTrue(gas.molesAt(leanPos, h2) > h2BeforeLean * 0.5,
            "lean H2 below LEL exploded unexpectedly");

        // 2. Inside [4%, 75%] envelope (~10% H2 = 300 mol in 64 m^3 cell): EXPLODES -> H2O steam!
        BlockPos richPos = helper.absolutePos(HERE.above(56));
        GasCell richCell = gas.cellOf(richPos);
        BlockPos richFire = WorldGasField.representativeBlock(richCell).offset(1, 0, 1);
        helper.getLevel().setBlock(richFire.below(), Blocks.NETHERRACK.defaultBlockState(), 3);
        helper.getLevel().setBlock(richFire, Blocks.FIRE.defaultBlockState(), 3);
        gas.releaseMolecules(richPos, Map.of(h2, 300.0));

        gas.advance(helper.getLevel(), 1.0);

        double steam = gas.molecularContentsIn(richCell).stream()
            .filter(a -> a.getMolecule().formula().equals("H2O"))
            .mapToDouble(GasMolecularAmount::getMoles)
            .sum();
        helper.assertTrue(steam > 100.0,
            "explosive H2 inside LEL..UEL did not convert to steam (H2O), got " + steam);
        helper.assertTrue(gas.molesAt(richPos, h2) < 10.0,
            "explosive H2 was not consumed during explosion");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void metalOxidationRustsIronAndPatinatesCopperInWorldGasField(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        var level = helper.getLevel();
        var ticker = io.github.antonovichkorp.chemmod.gas.GasFieldTicker.getOxidationTicker();

        BlockPos ironPos = helper.absolutePos(new BlockPos(1, 1, 1).above(20));
        BlockPos copperPos = helper.absolutePos(new BlockPos(2, 1, 1).above(20));
        level.setBlock(ironPos, Blocks.IRON_BLOCK.defaultBlockState(), 3);
        level.setBlock(copperPos, io.github.antonovichkorp.chemmod.content.ChemBlocks.COPPER_BLOCK.get().defaultBlockState(), 3);

        // Humid air + CO2 in cell (release at both positions in case they straddle a 4m cell boundary)
        Map<Molecule, Double> humidCo2 = Map.of(
            Molecule.Companion.fromSMILESlike("O"), 80.0,
            Molecule.Companion.fromSMILESlike("O=C=O"), 20.0
        );
        gas.releaseMolecules(ironPos, humidCo2);
        gas.releaseMolecules(copperPos, humidCo2);

        var ironState = ticker.checkNow(level, gas, ironPos);
        var copperState = ticker.checkNow(level, gas, copperPos);

        helper.assertTrue(ironState != null && ironState.getOxideLayers().containsKey("chemmod:iron_oxide"),
            "iron block in humid oxygenated gas cell did not form iron oxide rust");
        helper.assertTrue(!ironState.isPassivated(), "iron rust must not passivate");
        helper.assertTrue(copperState != null && copperState.getOxideLayers().containsKey("chemmod:copper_carbonate"),
            "copper block in humid CO2+O2 gas cell did not form patina");
        helper.assertTrue(copperState.isPassivated(), "copper patina must passivate");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void twoHundredActiveLeaksStayWithinTwoMillisecondTickBudget(GameTestHelper helper) {
        // Use an isolated WorldGasField instance on the live ServerLevel so 200 leaks do not pollute
        // neighbouring GameTests sharing the same overworld attachment.
        WorldGasField gas = new WorldGasField();
        Molecule cl2 = Molecule.Companion.fromSMILESlike("ClCl");
        Molecule co2 = Molecule.Companion.fromSMILESlike("O=C=O");
        BlockPos origin = helper.absolutePos(HERE.above(64));
        java.util.List<BlockPos> observer = java.util.List.of(origin);

        for (int i = 0; i < 200; i++) {
            BlockPos p = origin.offset((i % 20) * 12, 0, (i / 20) * 12);
            gas.releaseMolecules(p, Map.of(i % 2 == 0 ? cl2 : co2, 0.5));
        }

        // Warmup + measure 5 advance steps with real ServerLevel chunk scanning and far-LOD throttling
        gas.advance(helper.getLevel(), 1.0, observer);
        long totalNanos = 0L;
        int throttledCount = 0;
        for (int s = 0; s < 5; s++) {
            gas.advance(helper.getLevel(), 1.0, observer);
            totalNanos += gas.lastAdvanceNanos();
            throttledCount += gas.lastThrottledFarCellCount();
        }
        double msPerStep = (totalNanos / 1_000_000.0) / 5.0;
        double amortizedMsPerTick = msPerStep / 20.0;
        helper.assertTrue(throttledCount > 0, "far-LOD throttling did not throttle distant cells");
        helper.assertTrue(gas.lastActiveCellCount() > 0, "active 4^3 zone around observer was not stepped");
        helper.assertTrue(amortizedMsPerTick < 2.0,
            "200 active leaks in WorldGasField exceeded 2.0 ms/tick: " + amortizedMsPerTick + " ms/tick");
        helper.succeed();
    }
}
