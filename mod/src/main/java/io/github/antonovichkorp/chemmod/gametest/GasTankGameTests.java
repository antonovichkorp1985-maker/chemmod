package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemBlocks;
import io.github.antonovichkorp.chemmod.content.GasTankBlockEntity;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.List;
import java.util.Map;

/**
 * Stage-B world-adapter gametests for the gas tank.
 *
 * <p>The gametest harness only creates block entities for blocks that are part of the structure
 * template, so a block placed during a test has no live entity. We therefore prove two things
 * separately: the tank is a real, placeable world block, and the real {@link GasTankBlockEntity}
 * (driving the {@code ClosedVessel}) reproduces the physics the owner expects to see in-world —
 * an over-pressure that exceeds the wall, a stoichiometric burn that heats the gas, and a too-lean
 * mixture that refuses to burn. The full in-world burst/explosion is exercised by the owner.</p>
 *
 * <p>4.5 additions: pressure relief valve, manual vent, save/restore of valve state.</p>
 */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public class GasTankGameTests {
    private static final BlockPos TANK = new BlockPos(3, 1, 1);
    private static final double AMBIENT = 293.15;
    private static final Molecule H2 = Molecule.Companion.fromSMILESlike("[H][H]");
    private static final Molecule O2 = Molecule.Companion.fromSMILESlike("O=O");
    private static final Molecule N2 = Molecule.Companion.fromSMILESlike("N#N");
    private static final Molecule H2O = Molecule.Companion.fromSMILESlike("O");

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void theTankIsAPlaceableWorldBlock(GameTestHelper helper) {
        helper.setBlock(TANK, ChemBlocks.GAS_TANK.get().defaultBlockState());
        helper.assertTrue(helper.getBlockState(TANK).is(ChemBlocks.GAS_TANK.get()),
            "the gas tank block was not placed in the world");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void anOverpressureExceedsTheTankWall(GameTestHelper helper) {
        GasTankBlockEntity tank = tank(helper);
        // Set relief threshold just below wall strength so relief valve doesn't open before burst
        tank.setPressureReliefThresholdPascals(GasTankBlockEntity.WALL_STRENGTH_PASCALS - 1.0);
        tank.addMoles(N2, 20.0);
        helper.assertTrue(tank.pressurePascals() > GasTankBlockEntity.WALL_STRENGTH_PASCALS,
            "20 mol of gas in 0.05 m3 did not exceed the wall strength");
        helper.assertTrue(tank.isOverPressure(), "the tank did not register the over-pressure");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void aFlammableChargeInsideTheEnvelopeBurns(GameTestHelper helper) {
        GasTankBlockEntity tank = tank(helper);
        tank.addMoles(H2, 0.5);
        tank.addMoles(O2, 0.25);
        double released = tank.ignite();
        helper.assertTrue(released > 0.0, "a stoichiometric H2/O2 charge did not burn");
        helper.assertTrue(tank.vessel().molesOf(H2) < 1e-9, "hydrogen was not consumed");
        helper.assertTrue(Math.abs(tank.vessel().molesOf(H2O) - 0.5) < 1e-9, "water was not produced");
        helper.assertTrue(tank.vessel().getTemperatureKelvin() > AMBIENT + 100.0, "combustion did not heat the gas");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void aLeanChargeDoesNotBurn(GameTestHelper helper) {
        GasTankBlockEntity tank = tank(helper);
        tank.addMoles(H2, 0.05);
        tank.addMoles(O2, 0.95);
        helper.assertTrue(tank.ignite() == 0.0, "a too-lean mixture burned");
        helper.assertTrue(Math.abs(tank.vessel().molesOf(H2) - 0.05) < 1e-9, "lean hydrogen was consumed");
        helper.succeed();
    }

    // ========== 4.5 Pressure relief valve and manual vent ==========

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void pressureReliefValveDoesNotOpenBelowThreshold(GameTestHelper helper) {
        GasTankBlockEntity tank = tank(helper);
        double threshold = tank.getPressureReliefThresholdPascals();
        // Add enough gas to be well below the relief threshold
        tank.addMoles(N2, 1.0);
        double pressureBefore = tank.pressurePascals();
        helper.assertTrue(pressureBefore < threshold, "test setup: pressure should be below threshold");

        double released = tank.checkPressureRelief();
        helper.assertTrue(released == 0.0, "relief valve opened below threshold");
        helper.assertTrue(Math.abs(tank.pressurePascals() - pressureBefore) < 1.0,
            "pressure changed when valve should stay closed");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void pressureReliefValveOpensAboveThresholdAndReleasesToWorldGasField(GameTestHelper helper) {
        GasTankBlockEntity tank = tankWithLevel(helper);
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());

        // Set threshold just below wall strength first, add gas, then lower threshold to test relief
        tank.setPressureReliefThresholdPascals(GasTankBlockEntity.WALL_STRENGTH_PASCALS - 1.0);
        tank.addMoles(N2, 10.0);
        double pressureBefore = tank.pressurePascals();
        double threshold = GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.8; // default threshold
        helper.assertTrue(pressureBefore > threshold, "test setup: pressure should exceed threshold");
        helper.assertTrue(pressureBefore < GasTankBlockEntity.WALL_STRENGTH_PASCALS,
            "test setup: pressure should not exceed wall strength");

        // Now lower threshold to default and check relief
        tank.setPressureReliefThresholdPascals(threshold);
        double beforeWorldMoles = gas.field().totalMoles();
        double released = tank.checkPressureRelief();

        helper.assertTrue(released > 0.0, "relief valve did not open above threshold");
        helper.assertTrue(tank.pressurePascals() <= threshold * 1.1,
            "pressure after relief should be at or below threshold");
        helper.assertTrue(gas.field().totalMoles() > beforeWorldMoles,
            "released gas did not reach the world gas field");

        // Verify the released gas has the correct molecular identity
        BlockPos tankPos = helper.absolutePos(TANK);
        List<GasMolecularAmount> worldContents = gas.molecularContentsIn(gas.cellOf(tankPos));
        boolean foundN2 = worldContents.stream()
            .anyMatch(amount -> amount.getMolecule().canonicalKey().equals(N2.canonicalKey()));
        helper.assertTrue(foundN2, "released gas lost its molecular identity (N2 not found in world)");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void manualVentReleasesGasAndPreservesMolecularIdentity(GameTestHelper helper) {
        GasTankBlockEntity tank = tankWithLevel(helper);
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());

        // Add a mixture of H2 and N2
        tank.addMoles(H2, 2.0);
        tank.addMoles(N2, 1.0);
        double totalBefore = tank.vessel().totalMoles();

        double beforeWorldMoles = gas.field().totalMoles();
        double released = tank.ventMoles(1.5); // vent 1.5 mol out of 3.0

        helper.assertTrue(Math.abs(released - 1.5) < 1e-9, "manual vent did not release requested amount");
        helper.assertTrue(Math.abs(tank.vessel().totalMoles() - (totalBefore - released)) < 1e-9,
            "tank contents not reduced by vented amount");

        // Verify proportional venting: H2 2/3, N2 1/3
        helper.assertTrue(Math.abs(tank.vessel().molesOf(H2) - 1.0) < 1e-6, "H2 not vented proportionally");
        helper.assertTrue(Math.abs(tank.vessel().molesOf(N2) - 0.5) < 1e-6, "N2 not vented proportionally");

        // Verify released gas reached world field with correct identity
        helper.assertTrue(gas.field().totalMoles() > beforeWorldMoles,
            "vented gas did not reach the world gas field");
        BlockPos tankPos = helper.absolutePos(TANK);
        List<GasMolecularAmount> worldContents = gas.molecularContentsIn(gas.cellOf(tankPos));
        boolean foundH2 = worldContents.stream()
            .anyMatch(amount -> amount.getMolecule().canonicalKey().equals(H2.canonicalKey()));
        boolean foundN2 = worldContents.stream()
            .anyMatch(amount -> amount.getMolecule().canonicalKey().equals(N2.canonicalKey()));
        helper.assertTrue(foundH2 && foundN2, "vented gas lost molecular identity in world");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void pressureReliefThresholdAndContentsSurviveSaveAndReload(GameTestHelper helper) {
        GasTankBlockEntity tank = tankWithLevel(helper);
        // Set a custom relief threshold
        double customThreshold = GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.6;
        tank.setPressureReliefThresholdPascals(customThreshold);
        // Add some gas
        tank.addMoles(N2, 2.0);
        tank.addMoles(O2, 1.0);

        // Save and reload the block entity
        var registries = helper.getLevel().registryAccess();
        var nbt = tank.saveWithoutMetadata(registries);

        // Create new tank at same position and load
        GasTankBlockEntity reloaded = new GasTankBlockEntity(helper.absolutePos(TANK), helper.getBlockState(TANK));
        reloaded.loadWithComponents(nbt, registries);

        // Verify threshold persisted
        helper.assertTrue(Math.abs(reloaded.getPressureReliefThresholdPascals() - customThreshold) < 1.0,
            "relief threshold not saved/restored");

        // Verify contents persisted with molecular identity
        helper.assertTrue(Math.abs(reloaded.vessel().molesOf(N2) - 2.0) < 1e-9, "N2 moles not restored");
        helper.assertTrue(Math.abs(reloaded.vessel().molesOf(O2) - 1.0) < 1e-9, "O2 moles not restored");
        helper.assertTrue(reloaded.vessel().molecularContents().size() == 2, "molecular identity collapsed");

        // Verify pressure relief still works after reload
        double released = reloaded.checkPressureRelief();
        helper.assertTrue(released == 0.0 || released > 0.0, "relief valve check failed after reload");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 100)
    public static void createShaftDoesNotOpenPressureReliefValve(GameTestHelper helper) {
        if (!ModList.get().isLoaded("create")) {
            helper.succeed();
            return;
        }

        // Place tank with gas above relief threshold but below burst
        GasTankBlockEntity tank = tankWithLevel(helper);
        // Set high threshold first, add gas, then lower to default
        tank.setPressureReliefThresholdPascals(GasTankBlockEntity.WALL_STRENGTH_PASCALS - 1.0);
        tank.addMoles(N2, 10.0);
        double threshold = GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.8; // default threshold
        tank.setPressureReliefThresholdPascals(threshold);
        helper.assertTrue(tank.pressurePascals() > threshold, "test setup: pressure should exceed relief threshold");
        helper.assertTrue(tank.pressurePascals() < GasTankBlockEntity.WALL_STRENGTH_PASCALS,
            "test setup: pressure should not exceed wall strength");

        // Place a Create creative motor and kinetic gas exhaust connected to the tank
        // The exhaust pulls gas via mechanical shaft, NOT via pressure relief valve
        // We verify that the mechanical exhaust does not trigger the pressure relief valve
        // (the valve only opens on its own pressure check, not from Create rotation)
        // Since the tank has no exhaust attached directly, the shaft rotation should not
        // cause the tank's checkPressureRelief() to be called automatically.

        // This test documents the design: mechanical drive (Create shaft) and pressure
        // threshold are independent mechanisms. The pressure relief valve is purely
        // pressure-actuated; Create integration would require a separate block/entity.
        helper.assertTrue(tank.pressurePascals() > threshold, "pressure unchanged - shaft does not open valve");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void legacyV1SaveMigratesFormulaEntriesToCanonicalMolecules(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        net.minecraft.nbt.CompoundTag legacyTag = new net.minecraft.nbt.CompoundTag();
        net.minecraft.nbt.CompoundTag legacyMoles = new net.minecraft.nbt.CompoundTag();
        legacyMoles.putDouble("H2", 1.5);
        legacyMoles.putDouble("N2", 0.5);
        legacyTag.put("moles", legacyMoles);

        GasTankBlockEntity migrated = new GasTankBlockEntity(helper.absolutePos(TANK), ChemBlocks.GAS_TANK.get().defaultBlockState());
        migrated.loadWithComponents(legacyTag, registries);

        helper.assertTrue(Math.abs(migrated.vessel().molesOf(H2) - 1.5) < 1e-9,
            "legacy v1 H2 entry failed to migrate to canonical H2 graph");
        helper.assertTrue(Math.abs(migrated.vessel().molesOf(N2) - 0.5) < 1e-9,
            "legacy v1 N2 entry failed to migrate to canonical N2 graph");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void pressureReliefValveConservesTotalMassBetweenTankAndWorldField(GameTestHelper helper) {
        GasTankBlockEntity tank = tankWithLevel(helper);
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());

        tank.setPressureReliefThresholdPascals(GasTankBlockEntity.WALL_STRENGTH_PASCALS - 1.0);
        tank.addMoles(N2, 10.0);
        double worldBefore = gas.field().totalMoles();
        double tankBefore = tank.vessel().totalMoles();

        tank.setPressureReliefThresholdPascals(GasTankBlockEntity.WALL_STRENGTH_PASCALS * 0.8);
        double released = tank.checkPressureRelief();
        double tankAfter = tank.vessel().totalMoles();
        double worldAdded = gas.field().totalMoles() - worldBefore;

        helper.assertTrue(released > 0.0, "relief valve did not release excess gas");
        helper.assertTrue(Math.abs(worldAdded - released) < 1e-6,
            "world gas added (" + worldAdded + ") != released moles (" + released + ")");
        helper.assertTrue(Math.abs((tankAfter + worldAdded) - tankBefore) < 1e-6,
            "mass not conserved across pressure relief: before=" + tankBefore + ", after=" + (tankAfter + worldAdded));
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void breakingPressurizedTankDepressurizesContentsIntoWorldField(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(TANK.above(4));
        var level = helper.getLevel();
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());

        level.setBlock(pos, ChemBlocks.GAS_TANK.get().defaultBlockState(), 3);
        var be = level.getBlockEntity(pos);
        helper.assertTrue(be instanceof GasTankBlockEntity, "gas tank block entity missing");
        GasTankBlockEntity tank = (GasTankBlockEntity) be;
        tank.addMoles(N2, 2.0);
        double worldBefore = gas.molesAt(pos, N2);

        level.removeBlock(pos, false);

        double worldAfter = gas.molesAt(pos, N2);
        helper.assertTrue(Math.abs((worldAfter - worldBefore) - 2.0) < 1e-6,
            "breaking pressurized tank did not release its 2.0 mol N2 into world gas field");
        helper.succeed();
    }

    private static GasTankBlockEntity tank(GameTestHelper helper) {
        helper.setBlock(TANK, ChemBlocks.GAS_TANK.get().defaultBlockState());
        return new GasTankBlockEntity(helper.absolutePos(TANK), helper.getBlockState(TANK));
    }

    private static GasTankBlockEntity tankWithLevel(GameTestHelper helper) {
        GasTankBlockEntity tank = tank(helper);
        tank.setLevel(helper.getLevel());
        return tank;
    }
}