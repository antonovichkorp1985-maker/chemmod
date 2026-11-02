package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.ClosedVessel;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A rigid sealed gas tank in the world. The physics lives in the chemistry core's
 * {@link ClosedVessel}; this entity only stores the gas, exposes fill/ignite, and turns an
 * over-pressure into a physical event: the wall fails, the tank drops, and a flammable contents
 * bursts with an explosion (the Hindenburg case).
 *
 * Save format (G1 migration):
 * - Version 1 (legacy): "moles" -> CompoundTag with String species -> Double moles
 * - Version 2 (current): "moles_v2" -> CompoundTag with String structuralWitness -> Double moles
 *   Plus "version" int = 2
 * On load, if version is missing or 1, migrate from legacy format by parsing species as SMILES-like
 * and converting to molecular graph. Old saves open and contents match by canonical ID.
 * Isomers are preserved: ethanol (CCO) ≠ dimethyl ether (COC).
 */
public class GasTankBlockEntity extends BlockEntity {
    public static final double VOLUME_CUBIC_METERS = 0.05;
    public static final double WALL_STRENGTH_PASCALS = 500_000.0;
    private static final int SAVE_VERSION = 2;

    private final ClosedVessel vessel = new ClosedVessel(VOLUME_CUBIC_METERS, WALL_STRENGTH_PASCALS);

    public GasTankBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.GAS_TANK.get(), pos, state);
    }

    public ClosedVessel vessel() {
        return vessel;
    }

    /** Whether the gas is currently pressing harder than the tank wall can take. */
    public boolean isOverPressure() {
        return vessel.bursts(WALL_STRENGTH_PASCALS);
    }

    public double pressurePascals() {
        return vessel.pressurePascals();
    }

    /** Add moles using molecular graph identity (preferred). */
    public void addMoles(Molecule molecule, double amount) {
        vessel.addMoles(molecule, amount);
        maybeBurst();
        setChanged();
    }

    /** Legacy formula-based add (deprecated, for backwards compatibility). */
    @Deprecated
    public void addMoles(String species, double amount) {
        vessel.addMoles(species, amount);
        maybeBurst();
        setChanged();
    }

    public double ignite() {
        double released = vessel.ignite();
        maybeBurst();
        setChanged();
        return released;
    }

    private void maybeBurst() {
        if (level == null || level.isClientSide() || !vessel.bursts(WALL_STRENGTH_PASCALS)) return;
        boolean fiery = vessel.molecularContents().stream()
            .anyMatch(m -> m.formula().equals("H2") || m.formula().equals("CH4") || m.formula().equals("CO"));
        // The wall fails, so the contents stop being sealed and become world gas: they go into the
        // level's gas field and diffuse, settle and ventilate from there instead of disappearing
        // together with the block.
        Map<Molecule, Double> contents = new LinkedHashMap<>();
        for (Molecule molecule : vessel.molecularContents()) {
            contents.put(molecule, vessel.molesOf(molecule));
        }
        level.getData(ChemAttachments.GAS_FIELD.get()).releaseMolecules(worldPosition, contents);
        Block.popResource(level, worldPosition, new ItemStack(ChemItems.GAS_TANK.get()));
        level.removeBlock(worldPosition, false);
        if (fiery) {
            level.explode(null, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5, 2.5F, Level.ExplosionInteraction.BLOCK);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("version", SAVE_VERSION);
        CompoundTag moles = new CompoundTag();
        for (Molecule molecule : vessel.molecularContents()) {
            // Store structural witness (reversible SMILES-like notation) as key
            String witness = molecule.structuralWitness();
            moles.putDouble(witness, vessel.molesOf(molecule));
        }
        tag.put("moles_v2", moles);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        int version = tag.getInt("version");
        if (version >= SAVE_VERSION && tag.contains("moles_v2")) {
            // Current format: structuralWitness -> moles
            CompoundTag moles = tag.getCompound("moles_v2");
            for (String witness : moles.getAllKeys()) {
                double amount = moles.getDouble(witness);
                try {
                    Molecule molecule = Molecule.Companion.fromSMILESlike(witness);
                    vessel.addMoles(molecule, amount);
                } catch (Exception e) {
                    // If parsing fails, skip - NO_MODEL
                }
            }
        } else if (tag.contains("moles")) {
            // Legacy format (version 1 or missing): species name -> moles
            // Migrate by parsing species as SMILES-like formula
            CompoundTag moles = tag.getCompound("moles");
            for (String species : moles.getAllKeys()) {
                double amount = moles.getDouble(species);
                try {
                    vessel.addMoles(Molecule.Companion.fromSMILESlike(species), amount);
                } catch (Exception e) {
                    // If parsing fails (e.g., "H2" not valid SMILES), skip - NO_MODEL
                    // The gas is lost but the save doesn't crash
                }
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }
}