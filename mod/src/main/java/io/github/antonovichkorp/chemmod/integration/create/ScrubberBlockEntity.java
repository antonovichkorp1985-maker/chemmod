package io.github.antonovichkorp.chemmod.integration.create;

import io.github.antonovichkorp.chemmod.gas.GasExhaustSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.Map;

/** Passive filtration block that selectively absorbs reactive gases. */
public final class ScrubberBlockEntity extends BlockEntity implements GasExhaustSource {
    private static final double MAX_CAPACITY_MICROMOLES = 1000.0;
    private double consumedMicromoles = 0.0;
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
        if (consumedMicromoles >= MAX_CAPACITY_MICROMOLES) return 0.0D;
        return 0.01D;
    }

    public double remainingCapacityMicromoles() {
        return MAX_CAPACITY_MICROMOLES - consumedMicromoles;
    }

    public Map<String, Double> adsorbedMoles() {
        return adsorbedMolesBySpecies;
    }

    public boolean hasCapacityRemaining() {
        return consumedMicromoles < MAX_CAPACITY_MICROMOLES;
    }

    public double consumedMicromoles() {
        return consumedMicromoles;
    }

    /** Track that [micromoles] of [species] have been adsorbed. Called by WorldGasField.
  * @return actual micromoles adsorbed (may be less than [micromoles] if capacity is nearly full) */
    public double recordAdsorption(String species, double micromoles) {
        if (micromoles <= 0.0) return 0.0D;
        double remaining = MAX_CAPACITY_MICROMOLES - consumedMicromoles;
        double toRecord = Math.min(micromoles, remaining);
        if (toRecord <= 0.0) return 0.0D;
        adsorbedMolesBySpecies.merge(species, toRecord, Double::sum);
        consumedMicromoles += toRecord;
        return toRecord;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("consumed_micromoles", consumedMicromoles);
        var molesTag = new CompoundTag();
        for (Map.Entry<String, Double> entry : adsorbedMolesBySpecies.entrySet()) {
            molesTag.putDouble(entry.getKey(), entry.getValue());
        }
        tag.put("adsorbed_moles", molesTag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        consumedMicromoles = tag.getDouble("consumed_micromoles");
        if (tag.contains("adsorbed_moles")) {
            var molesTag = tag.getCompound("adsorbed_moles");
            for (String key : molesTag.getAllKeys()) {
                adsorbedMolesBySpecies.put(key, molesTag.getDouble(key));
                consumedMicromoles += molesTag.getDouble(key);
            }
        }
    }

    @Override
    public BlockPos intakePosition() {
        Direction intake = KineticGasExhaustBlock.getIntakeDirection(getBlockState());
        return worldPosition.relative(intake);
    }

    @Override
    public BlockPos exhaustPosition() {
        Direction exhaust = KineticGasExhaustBlock.getExhaustDirection(getBlockState());
        return worldPosition.relative(exhaust);
    }

    @Override
    public Direction exhaustDirection() {
        return KineticGasExhaustBlock.getExhaustDirection(getBlockState());
    }
}