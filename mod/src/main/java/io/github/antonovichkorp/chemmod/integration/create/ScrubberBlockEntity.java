package io.github.antonovichkorp.chemmod.integration.create;

import io.github.antonovichkorp.chemmod.gas.GasExhaustSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Passive filtration block that selectively absorbs reactive gases. */
public final class ScrubberBlockEntity extends BlockEntity implements GasExhaustSource {
    private static final double MAX_CAPACITY_MICROMOLES = 1000.0;
    private double consumedMicromoles = 0.0;
    private final java.util.Map<String, Double> adsorbedMolesBySpecies = new java.util.LinkedHashMap<String, Double>();

    public ScrubberBlockEntity(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        super(CreateCompatBlockEntities.SCRUBBER.get(), pos, state);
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

    public java.util.Map<String, Double> adsorbedMoles() {
        return adsorbedMolesBySpecies;
    }

    public boolean hasCapacityRemaining() {
        return consumedMicromoles < MAX_CAPACITY_MICROMOLES;
    }

    /** Track that [micromoles] of [species] have been adsorbed. Called by WorldGasField. */
    void recordAdsorption(String species, double micromoles) {
        if (micromoles <= 0.0) return;
        double remaining = MAX_CAPACITY_MICROMOLES - consumedMicromoles;
        double toRecord = Math.min(micromoles, remaining);
        adsorbedMolesBySpecies.merge(species, toRecord, Double::sum);
        consumedMicromoles += toRecord;
    }

    /** NBT serialization. */
    public CompoundTag save(CompoundTag tag) {
        tag.putDouble("consumed_micromoles", consumedMicromoles);
        var molesTag = new CompoundTag();
        for (var entry : adsorbedMolesBySpecies.entrySet()) {
            molesTag.putDouble(entry.getKey(), entry.getValue());
        }
        tag.put("adsorbed_moles", molesTag);
        return tag;
    }

    /** NBT deserialization. */
    public static ScrubberBlockEntity load(BlockPos pos, net.minecraft.world.level.block.state.BlockState state, CompoundTag tag) {
        ScrubberBlockEntity entity = new ScrubberBlockEntity(pos, state);
        entity.consumedMicromoles = tag.getDouble("consumed_micromoles");
        if (tag.contains("adsorbed_moles")) {
            var molesTag = tag.getCompound("adsorbed_moles");
            for (String key : molesTag.getAllKeys()) {
                entity.adsorbedMolesBySpecies.put(key, molesTag.getDouble(key));
                entity.consumedMicromoles += molesTag.getDouble(key);
            }
        }
        return entity;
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

    /** Create the BlockEntityType registry. */
    public static void register(DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> registry) {
        registry.register(
            "scrubber",
            () -> BlockEntityType.Builder.<ScrubberBlockEntity>of(
                ScrubberBlockEntity::new,
                CreateCompatBlocks.SCRUBBER.get()
            ).build(null)
        );
    }
}