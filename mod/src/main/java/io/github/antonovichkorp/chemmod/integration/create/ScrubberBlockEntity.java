package io.github.antonovichkorp.chemmod.integration.create;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.gas.GasExhaustSource;
import io.github.antonovichkorp.chemmod.gas.GasScrubberRule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.Map;

/** Passive filtration block that selectively absorbs reactive gases. */
public final class ScrubberBlockEntity extends BlockEntity implements GasExhaustSource {
    private static final double MAX_CAPACITY_MOLES = 1.0e-3; // 1000 micromoles = 1e-3 mol
    private static final GasScrubberRule SCRUBBER_RULE = GasScrubberRule.DEFAULT;

    private double consumedMoles = 0.0;
    private final Map<String, Double> adsorbedMolesBySpecies = new LinkedHashMap<String, Double>();

    public ScrubberBlockEntity(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        super(io.github.antonovichkorp.chemmod.content.ChemBlockEntities.SCRUBBER.get(), pos, state);
    }

    public void tick() {
    // no-op
    }

    protected boolean isNoisy() {
        return false;
    }

    @Override
    public double gasRemovalRatePerSecond() {
        if (consumedMoles >= MAX_CAPACITY_MOLES) return 0.0D;
        return 0.01D; // first-order rate constant (s^-1)
    }

    public double remainingCapacityMoles() {
        return MAX_CAPACITY_MOLES - consumedMoles;
    }

    public double remainingCapacityMicromoles() {
        return (MAX_CAPACITY_MOLES - consumedMoles) * 1.0e6;
    }

    public Map<String, Double> adsorbedMoles() {
        return adsorbedMolesBySpecies;
    }

    public boolean hasCapacityRemaining() {
        return consumedMoles < MAX_CAPACITY_MOLES;
    }

    public double consumedMoles() {
        return consumedMoles;
    }

    public double consumedMicromoles() {
        return consumedMoles * 1.0e6;
    }

    /** Check if this species is absorbable by the scrubber's chemical media. */
    public boolean canAbsorb(String species) {
        Boolean result = SCRUBBER_RULE.shouldAbsorb(species);
        return result != null && result;
    }

    /** Check if this molecule is absorbable by the scrubber's chemical media. */
    public boolean canAbsorbMolecule(Molecule molecule) {
        Boolean result = SCRUBBER_RULE.shouldAbsorb(molecule);
        return result != null && result;
    }

    /**
     * Track that [moles] of [species] have been adsorbed. Called by WorldGasField.
     * @return actual moles adsorbed (may be less than [moles] if capacity is nearly full)
     */
    public double recordAdsorption(String species, double moles) {
        if (moles <= 0.0) return 0.0D;
        if (!canAbsorb(species)) return 0.0D;
        double remaining = MAX_CAPACITY_MOLES - consumedMoles;
        double toRecord = Math.min(moles, remaining);
        if (toRecord <= 0.0) return 0.0D;
        adsorbedMolesBySpecies.merge(species, toRecord, Double::sum);
        consumedMoles += toRecord;
        return toRecord;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("consumed_moles", consumedMoles);
        var molesTag = new CompoundTag();
        for (Map.Entry<String, Double> entry : adsorbedMolesBySpecies.entrySet()) {
            molesTag.putDouble(entry.getKey(), entry.getValue());
        }
        tag.put("adsorbed_moles", molesTag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        consumedMoles = tag.getDouble("consumed_moles");
        if (tag.contains("adsorbed_moles")) {
            var molesTag = tag.getCompound("adsorbed_moles");
            for (String key : molesTag.getAllKeys()) {
                adsorbedMolesBySpecies.put(key, molesTag.getDouble(key));
            }
        }
        // Migration from old format (consumed_micromoles)
        if (consumedMoles == 0.0 && tag.contains("consumed_micromoles")) {
            consumedMoles = tag.getDouble("consumed_micromoles") * 1.0e-6;
        }
    }

    @Override
    public BlockPos intakePosition() {
        BlockState state = getBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction intake = state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
            return worldPosition.relative(intake);
        }
        return worldPosition;
    }

    @Override
    public BlockPos exhaustPosition() {
        BlockState state = getBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction exhaust = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            return worldPosition.relative(exhaust);
        }
        return worldPosition;
    }

    @Override
    public Direction exhaustDirection() {
        BlockState state = getBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        }
        return Direction.NORTH;
    }
}