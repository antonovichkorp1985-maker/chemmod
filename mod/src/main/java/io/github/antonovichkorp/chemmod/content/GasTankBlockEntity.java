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
 * {@link ClosedVessel}; this entity stores the gas, exposes fill/ignite/vent/relief, and turns
 * over-pressure into a physical event: the wall fails, the tank drops, and flammable contents
 * burst with an explosion (the Hindenburg case).
 *
 * Save format (G1 migration):
 * - Version 1 (legacy): "moles" -> CompoundTag with String species -> Double moles
 * - Version 2 (current): "moles_v2" -> CompoundTag with String structuralWitness -> Double moles
 *   Plus "version" int = 2, "relief_threshold_pascals" double
 * On load, if version is missing or 1, migrate from legacy format by parsing species as SMILES-like
 * and converting to molecular graph. Old saves open and contents match by canonical ID.
 * Isomers are preserved: ethanol (CCO) ≠ dimethyl ether (COC).
 */
public class GasTankBlockEntity extends BlockEntity {
    public static final double VOLUME_CUBIC_METERS = 0.05;
    public static final double WALL_STRENGTH_PASCALS = 500_000.0;
    /** Default pressure relief threshold: 80% of wall strength. */
    public static final double DEFAULT_RELIEF_THRESHOLD_PASCALS = WALL_STRENGTH_PASCALS * 0.8;
    private static final int SAVE_VERSION = 2;

    private final ClosedVessel vessel = new ClosedVessel(VOLUME_CUBIC_METERS, WALL_STRENGTH_PASCALS);
    private double pressureReliefThresholdPascals = DEFAULT_RELIEF_THRESHOLD_PASCALS;
    private double solidPolymerMassGrams = 0.0;
    private String solidPolymerFormula = "";

    public double solidPolymerMassGrams() {
        return solidPolymerMassGrams;
    }

    public String solidPolymerFormula() {
        return solidPolymerFormula;
    }

    /**
     * Checks whether any pressurized alkene monomer inside this steel cylinder spontaneously
     * polymerizes on the iron wall (the 1938 Roy Plunkett / PTFE effect: gas pressure vanishes
     * while total cylinder mass is 100% conserved as solid polymer inside the tank!).
     */
    public boolean checkSpontaneousPolymerization() {
        double p = vessel.pressurePascals();
        if (p < 150_000.0) return false;
        boolean any = false;
        for (Molecule mol : new java.util.ArrayList<>(vessel.molecularContents())) {
            double moles = vessel.molesOf(mol);
            if (moles <= 0.0) continue;
            var res = io.github.antonovichkorp.chemmod.core.chemistry.PolymerScienceEngine
                .evaluateSpontaneousVesselPolymerization(mol, moles, p, vessel.getTemperatureKelvin(), true);
            if (res.getOccurred()) {
                vessel.removeMoles(mol, moles);
                solidPolymerMassGrams += res.getPolymerMassGrams();
                solidPolymerFormula = "(" + res.getMonomerFormula() + ")n";
                any = true;
                io.github.antonovichkorp.chemmod.world.FundamentalScienceLogger.log("VESSEL_POLYMERIZATION",
                    String.format(java.util.Locale.ROOT,
                        "Spontaneous polymerization in GasTank at (%d,%d,%d): %.2f mol %s -> %.1f g solid %s (gas pressure dropped!)",
                        worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(),
                        moles, res.getMonomerFormula(), res.getPolymerMassGrams(), solidPolymerFormula));
            }
        }
        if (any) setChanged();
        return any;
    }

    public GasTankBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.GAS_TANK.get(), pos, state);
    }

    public ClosedVessel vessel() {
        return vessel;
    }

    /** Configured pressure relief threshold in pascals. */
    public double getPressureReliefThresholdPascals() {
        return pressureReliefThresholdPascals;
    }

    /** Set the pressure relief threshold (must be positive and below wall strength). */
    public void setPressureReliefThresholdPascals(double threshold) {
        if (threshold <= 0.0 || threshold >= WALL_STRENGTH_PASCALS) {
            throw new IllegalArgumentException("Relief threshold must be > 0 and < wall strength");
        }
        this.pressureReliefThresholdPascals = threshold;
        setChanged();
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
        checkPressureRelief();
        maybeBurst();
        setChanged();
    }

    /** Legacy formula-based add (deprecated, for backwards compatibility). */
    @Deprecated
    public void addMoles(String species, double amount) {
        vessel.addMoles(species, amount);
        checkPressureRelief();
        maybeBurst();
        setChanged();
    }

    public double ignite() {
        double released = vessel.ignite();
        checkPressureRelief();
        maybeBurst();
        setChanged();
        return released;
    }

    /**
     * Check and activate the pressure relief valve if pressure exceeds the configured threshold.
     * Releases gas into the world gas field proportionally from all species, conserving mass.
     * @return moles actually released, or 0.0 if below threshold
     */
    public double checkPressureRelief() {
        if (level == null || level.isClientSide()) return 0.0;
        double totalBefore = vessel.totalMoles();
        if (totalBefore <= 0.0) return 0.0;
        Map<Molecule, Double> before = new LinkedHashMap<>();
        for (Molecule molecule : vessel.molecularContents()) {
            before.put(molecule, vessel.molesOf(molecule));
        }
        double released = vessel.releaseAtPressure(pressureReliefThresholdPascals);
        if (released > 0.0) {
            Map<Molecule, Double> toRelease = new LinkedHashMap<>();
            for (Map.Entry<Molecule, Double> entry : before.entrySet()) {
                double fraction = entry.getValue() / totalBefore;
                toRelease.put(entry.getKey(), released * fraction);
            }
            level.getData(ChemAttachments.GAS_FIELD.get()).releaseMolecules(worldPosition, toRelease);
            setChanged();
        }
        return released;
    }

    /**
     * Depressurize the tank completely into the world gas field (e.g. when the block is broken
     * or damaged while pressurized). Conserves all molecular species.
     */
    public double depressurizeToWorld() {
        if (level == null || level.isClientSide()) return 0.0;
        return ventMoles(vessel.totalMoles());
    }

    /**
     * Manual vent: release the requested moles (or all if less available) into the world gas field.
     * Proportional across all species. Returns moles actually released.
     */
    public double ventMoles(double requestedMoles) {
        if (level == null || level.isClientSide()) return 0.0;
        double available = vessel.totalMoles();
        if (available <= 0.0) return 0.0;
        double actual = Math.min(requestedMoles, available);
        // Capture composition before venting
        Map<Molecule, Double> before = new LinkedHashMap<>();
        for (Molecule molecule : vessel.molecularContents()) {
            before.put(molecule, vessel.molesOf(molecule));
        }
        double released = vessel.ventMoles(actual);
        if (released > 0.0) {
            // Release the vented gas into the world field proportionally
            Map<Molecule, Double> toRelease = new LinkedHashMap<>();
            for (Map.Entry<Molecule, Double> entry : before.entrySet()) {
                double fraction = entry.getValue() / available;
                toRelease.put(entry.getKey(), released * fraction);
            }
            level.getData(ChemAttachments.GAS_FIELD.get()).releaseMolecules(worldPosition, toRelease);
            setChanged();
        }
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
        tag.putDouble("relief_threshold_pascals", pressureReliefThresholdPascals);
        CompoundTag moles = new CompoundTag();
        for (Molecule molecule : vessel.molecularContents()) {
            // Store structural witness (reversible SMILES-like notation) as key
            String witness = molecule.structuralWitness();
            moles.putDouble(witness, vessel.molesOf(molecule));
        }
        tag.put("moles_v2", moles);
        if (solidPolymerMassGrams > 0.0) {
            tag.putDouble("solid_polymer_grams", solidPolymerMassGrams);
            tag.putString("solid_polymer_formula", solidPolymerFormula);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        solidPolymerMassGrams = tag.getDouble("solid_polymer_grams");
        solidPolymerFormula = tag.getString("solid_polymer_formula");
        int version = tag.getInt("version");
        if (version >= SAVE_VERSION && tag.contains("moles_v2")) {
            // Current format: structuralWitness -> moles
            if (tag.contains("relief_threshold_pascals")) {
                pressureReliefThresholdPascals = tag.getDouble("relief_threshold_pascals");
            }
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
            // Legacy format (version 1 or missing): species formula/SMILES -> moles
            // Migrate via ClosedVessel.resolveLegacySpecies so known v1 formulas (H2, N2, CO2, etc.)
            // and valid SMILES both migrate cleanly to canonical molecular graphs (G1).
            CompoundTag moles = tag.getCompound("moles");
            for (String species : moles.getAllKeys()) {
                double amount = moles.getDouble(species);
                Molecule resolved = ClosedVessel.resolveLegacySpecies(species);
                if (resolved != null && amount > 0.0) {
                    vessel.addMoles(resolved, amount);
                }
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }
}