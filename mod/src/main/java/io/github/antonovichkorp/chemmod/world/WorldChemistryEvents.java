package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.content.SubstanceContents;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasExplosionEngine;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.List;
import java.util.Map;

/**
 * Live world chemistry interactions (Periodic Law in-world):
 * 1) Dropping reactive elements/substances (e.g. Na, K, Li, Rb, Cs, Ca, Ba, F2, CaO) into water
 *    triggers live exothermic reactions, H2 gas release into WorldGasField, and scaled explosions.
 * 2) Igniting flammable gas clouds (e.g. H2 + O2) with flint & steel, fire, torch, or lava triggers
 *    atom-balanced GasExplosionEngine detonations (2 H2 + O2 -> 2 H2O) right in the world.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class WorldChemistryEvents {
    private WorldChemistryEvents() {}

    /**
     * Evaluates dropped ChemMod substance vials entering liquid water (e.g. throwing [Na] or [K] into water).
     */
    @SubscribeEvent
    public static void onItemEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity itemEntity)) return;
        if (!(itemEntity.level() instanceof ServerLevel level)) return;
        if (itemEntity.tickCount % 5 != 0) return;
        if (!itemEntity.isInWater()) return;

        ItemStack stack = itemEntity.getItem();
        if (!stack.is(ChemItems.SUBSTANCE_VIAL.get())) return;
        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return;

        double moles = (contents.micromoles() / 1_000_000.0) * stack.getCount();
        LiveInorganicReaction outcome = PeriodicInorganicEngine.reactWithWater(contents.molecule(), moles, 298.15);
        if (outcome == null) return;

        executeLiveWaterReaction(level, itemEntity.blockPosition(), itemEntity.getX(), itemEntity.getY(), itemEntity.getZ(), outcome);
        itemEntity.discard();
    }

    /**
     * Clicking Flint & Steel or Fire Charge immediately attempts to ignite any flammable gas cloud at the target.
     */
    @SubscribeEvent
    public static void onIgniteUse(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.FLINT_AND_STEEL) && !stack.is(Items.FIRE_CHARGE)) return;
        BlockPos target = event.getPos().relative(event.getFace() != null ? event.getFace() : net.minecraft.core.Direction.UP);
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        checkAndExplodeCell(level, gas, target);
    }

    /** Executes a Periodic Law water reaction live in the world at (x, y, z). */
    public static void executeLiveWaterReaction(
        ServerLevel level,
        BlockPos pos,
        double x,
        double y,
        double z,
        LiveInorganicReaction outcome
    ) {
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        if (!outcome.getReleasedGases().isEmpty()) {
            gas.releaseMolecules(pos, outcome.getReleasedGases());
        }

        level.sendParticles(ParticleTypes.CLOUD, x, y + 0.3, z, 18, 0.35, 0.25, 0.35, 0.06);
        level.sendParticles(ParticleTypes.BUBBLE_POP, x, y + 0.2, z, 14, 0.3, 0.1, 0.3, 0.05);
        if (outcome.getAutoIgnitesGas()) {
            level.sendParticles(ParticleTypes.FLAME, x, y + 0.4, z, 20, 0.3, 0.3, 0.3, 0.08);
        }
        level.playSound(null, x, y, z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.2F, 1.3F);

        if (outcome.getExplosionPower() > 0.0F) {
            level.explode(
                null,
                x, y + 0.2, z,
                outcome.getExplosionPower(),
                outcome.getAutoIgnitesGas(),
                Level.ExplosionInteraction.TNT
            );
        }

        // If auto-igniting (Na/K/Rb/Cs/F2), also check if the newly evolved H2 cloud detonates
        if (outcome.getAutoIgnitesGas()) {
            checkAndExplodeCell(level, gas, pos);
        }
    }

    /**
     * Scans occupied gas cells near players for open flame / lava / torch ignition sources and
     * detonates ignitable flammable mixtures (e.g. 2 H2 + O2 -> 2 H2O) live in the world.
     */
    public static void checkOccupiedCellsForIgnition(ServerLevel level, WorldGasField gas) {
        for (GasCell cell : gas.occupiedCells()) {
            BlockPos origin = WorldGasField.representativeBlock(cell);
            if (level.getNearestPlayer(origin.getX() + 2.0, origin.getY() + 2.0, origin.getZ() + 2.0, 48.0, false) == null) {
                continue;
            }
            BlockPos ignitionPos = findIgnitionSourceInCell(level, origin);
            if (ignitionPos != null) {
                checkAndExplodeCell(level, gas, ignitionPos);
            }
        }
    }

    /**
     * Evaluates the gas cell at [pos] via {@link GasExplosionEngine} and executes an atom-balanced
     * live detonation if a flammable gas is within LEL..UEL with oxygen.
     */
    public static boolean checkAndExplodeCell(ServerLevel level, WorldGasField gas, BlockPos pos) {
        GasCell cell = gas.cellOf(pos);
        List<GasMolecularAmount> contents = gas.molecularContentsIn(cell);
        if (contents.isEmpty()) return false;

        // First check full 4^3 cell (64 m^3), then local 1 m^3 ignition pocket around the spark
        GasExplosionEngine.CellExplosionPlan plan = GasExplosionEngine.INSTANCE.evaluateCell(
            contents, 64.0, 293.15, 101_325.0, true
        );
        if (plan == null) {
            plan = GasExplosionEngine.INSTANCE.evaluateCell(
                contents, 1.0, 293.15, 101_325.0, true
            );
        }
        if (plan == null) {
            // Pure stoichiometric pocket (e.g. H2 + O2 vented together)
            plan = GasExplosionEngine.INSTANCE.evaluateCell(
                contents, 1.0, 293.15, 101_325.0, false
            );
        }
        if (plan == null) return false;

        // Consume burned fuel & O2, release stoichiometric products (e.g. H2O steam)
        gas.field().removeMoles(cell, plan.getFuelMolecule(), plan.getFuelMolesBurned());
        Molecule o2 = Molecule.Companion.fromSMILESlike("O=O");
        double explicitO2 = gas.field().molesOf(cell, o2);
        if (explicitO2 > 0.0) {
            gas.field().removeMoles(cell, o2, Math.min(explicitO2, plan.getOxygenMolesConsumed()));
        }
        for (Map.Entry<Molecule, Double> prod : plan.getProductsProduced().entrySet()) {
            if (prod.getValue() > 0.0) {
                gas.field().addMoles(cell, prod.getKey(), prod.getValue());
            }
        }

        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 1, 0.0, 0.0, 0.0, 0.0);
        level.explode(
            null,
            cx, cy, cz,
            Math.max(1.8F, plan.getExplosionPower()),
            true,
            Level.ExplosionInteraction.TNT
        );
        return true;
    }

    private static BlockPos findIgnitionSourceInCell(ServerLevel level, BlockPos cellOrigin) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 4; dx++) {
            for (int dy = 0; dy < 4; dy++) {
                for (int dz = 0; dz < 4; dz++) {
                    cursor.set(cellOrigin.getX() + dx, cellOrigin.getY() + dy, cellOrigin.getZ() + dz);
                    if (isIgnitionBlock(level.getBlockState(cursor))) {
                        return cursor.immutable();
                    }
                }
            }
        }
        return null;
    }

    private static boolean isIgnitionBlock(BlockState state) {
        return state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.LAVA)
            || state.is(Blocks.TORCH)
            || state.is(Blocks.WALL_TORCH)
            || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE);
    }
}
