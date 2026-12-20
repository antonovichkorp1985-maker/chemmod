package io.github.antonovichkorp.chemmod.material;

import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasField;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.material.MaterialBatch;
import io.github.antonovichkorp.chemmod.core.material.MetalOxidationCatalog;
import io.github.antonovichkorp.chemmod.core.material.MetalOxidationEngine;
import io.github.antonovichkorp.chemmod.core.material.MetalOxidationKt;
import io.github.antonovichkorp.chemmod.core.material.MetalOxidationRule;
import io.github.antonovichkorp.chemmod.core.material.OxidationEnvironment;
import io.github.antonovichkorp.chemmod.core.material.OxidationProduct;
import io.github.antonovichkorp.chemmod.core.material.OxidationResult;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * World-side metal oxidation ticker.
 * 
 * Periodically checks metal blocks and machines in loaded chunks for oxidation
 * based on the local gas field environment. Unprotected iron/steel rusts,
 * aluminum passivates, copper patinas. Machines with unprotected metal components degrade.
 */
public final class MetalOxidationTicker {
    private static final int OXIDATION_CHECK_INTERVAL_TICKS = 200; // Every 10 seconds
    private static final double OXIDATION_CHECK_SECONDS = OXIDATION_CHECK_INTERVAL_TICKS / 20.0;

    private final MetalOxidationCatalog catalog;
    private final MetalOxidationEngine engine;
    private final Map<BlockPos, Integer> checkTimers = new HashMap<>();
    private final Map<BlockPos, OxidationState> blockOxidationState = new HashMap<>();

    public MetalOxidationTicker() {
        this.catalog = MetalOxidationCatalog.bundled();
        Set<String> aggressiveGases = Set.of("Cl2", "HCl", "SO2", "NO2", "CO2", "HF", "NH3", "O3", "H2S");
        this.engine = new MetalOxidationEngine(this.catalog, aggressiveGases);
    }

    /**
     * Called once per gas-field step (every 20 ticks = 1 second) on the server level.
     * Checks a subset of tracked positions each step to spread load.
     */
    public void tick(Level level, WorldGasField gasField) {
        if (level.isClientSide()) return;

        int batchSize = Math.max(1, checkTimers.size() / 20 + 1);
        int processed = 0;

        var iterator = checkTimers.entrySet().iterator();
        while (iterator.hasNext() && processed < batchSize) {
            Map.Entry<BlockPos, Integer> entry = iterator.next();
            BlockPos pos = entry.getKey();
            int timer = entry.getValue() - 20;

            if (timer <= 0) {
                checkOxidationAt(level, gasField, pos);
                timer = OXIDATION_CHECK_INTERVAL_TICKS;
                processed++;
            }

            if (timer > 0) {
                entry.setValue(timer);
            } else {
                iterator.remove();
                blockOxidationState.remove(pos);
            }
        }
    }

    /** Immediate single-position check (used by tests and explicit world events). */
    public OxidationState checkNow(Level level, WorldGasField gasField, BlockPos pos) {
        checkOxidationAt(level, gasField, pos);
        return blockOxidationState.get(pos.immutable());
    }

    /** Inspect tracked oxidation state at a world position, or null if not yet oxidized. */
    public OxidationState getOxidationState(BlockPos pos) {
        return blockOxidationState.get(pos.immutable());
    }

    public void trackPosition(BlockPos pos) {
        checkTimers.put(pos.immutable(), OXIDATION_CHECK_INTERVAL_TICKS);
    }

    public void untrackPosition(BlockPos pos) {
        checkTimers.remove(pos);
        blockOxidationState.remove(pos);
    }

    public boolean isTracked(BlockPos pos) {
        return checkTimers.containsKey(pos);
    }

    private void checkOxidationAt(Level level, WorldGasField gasField, BlockPos pos) {
        if (!level.isLoaded(pos)) return;

        var state = level.getBlockState(pos);
        var blockEntity = level.getBlockEntity(pos);

        String materialId = getMaterialId(state, blockEntity);
        if (materialId == null) return;

        if (!MetalOxidationKt.rulesFor(catalog, materialId).isEmpty()) {
            double temperature = getBlockTemperature(level, pos, blockEntity);
            Map<String, Double> atmosphere = gasField.atmosphereCompositionAt(pos);
            OxidationEnvironment env = MetalOxidationKt.fromCell(
                atmosphere,
                temperature,
                Set.of("Cl2", "HCl", "SO2", "NO2", "CO2", "HF", "NH3", "O3", "H2S")
            );
            OxidationResult result = MetalOxidationKt.evaluateEnvironment(engine, materialId, env);
            if (result != null) {
                applyOxidationToBlock(level, pos, state, blockEntity, materialId, result, gasField);
            }
        }
    }

    private String getMaterialId(net.minecraft.world.level.block.state.BlockState state, BlockEntity blockEntity) {
        if (blockEntity instanceof MaterialHolder holder) {
            MaterialBatch batch = holder.getMaterialBatch();
            if (batch != null) return MetalOxidationKt.getMaterialIdValue(batch);
        }
        if (state.is(net.minecraft.world.level.block.Blocks.IRON_BLOCK)
            || state.is(io.github.antonovichkorp.chemmod.content.ChemBlocks.GAS_TANK.get())) {
            return "chemmod:iron";
        }
        if (state.is(net.minecraft.world.level.block.Blocks.COPPER_BLOCK)
            || state.is(io.github.antonovichkorp.chemmod.content.ChemBlocks.COPPER_BLOCK.get())) {
            return "chemmod:copper";
        }
        return null;
    }

    private double getBlockTemperature(Level level, BlockPos pos, BlockEntity blockEntity) {
        if (blockEntity instanceof TemperatureSource source) {
            return source.getTemperatureKelvin();
        }
        return WorldGasField.AMBIENT_TEMPERATURE_KELVIN;
    }

    private void applyOxidationToBlock(
            Level level,
            BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state,
            BlockEntity blockEntity,
            String materialId,
            OxidationResult result,
            WorldGasField gasField
    ) {
        OxidationState oxidationState = blockOxidationState.computeIfAbsent(
                pos.immutable(),
                k -> new OxidationState(materialId)
        );

        Map<String, Double> molesMap = createMolesMap(gasField, pos);
        if (oxidationState.isPassivated() && MetalOxidationKt.willPassivate(
                engine, materialId, MetalOxidationKt.fromCell(
                        molesMap,
                        WorldGasField.AMBIENT_TEMPERATURE_KELVIN,
                        Set.of("Cl2", "HCl", "SO2", "NO2", "CO2", "HF", "NH3", "O3", "H2S")
                )
        )) {
            return;
        }

        if (blockEntity instanceof MaterialHolder holder) {
            MaterialBatch batch = holder.getMaterialBatch();
            if (batch != null && MetalOxidationKt.getMaterialIdValue(batch).equals(materialId)) {
                var applied = MetalOxidationKt.applyOxidation(engine, batch, result, OXIDATION_CHECK_SECONDS);
                List<MaterialBatch> products = applied.getFirst();
                MaterialBatch remaining = applied.getSecond();

                holder.setMaterialBatch(remaining);

                for (MaterialBatch product : products) {
                    oxidationState.addOxideLayer(
                            MetalOxidationKt.getMaterialIdValue(product),
                            MetalOxidationKt.getMassMicrograms(product)
                    );
                }

                if (MetalOxidationKt.isPassivates(MetalOxidationKt.getRule(result))) {
                    oxidationState.setPassivated(true);
                }

                blockEntity.setChanged();
            }
        } else {
            MetalOxidationRule rule = MetalOxidationKt.getRule(result);
            for (OxidationProduct product : MetalOxidationKt.getProducts(rule)) {
                oxidationState.addOxideLayer(
                        MetalOxidationKt.getMaterialIdValue(product),
                        (long) (MetalOxidationKt.getEffectiveRatePerSecond(result) * OXIDATION_CHECK_SECONDS * 1_000_000)
                );
            }
            if (MetalOxidationKt.isPassivates(rule)) {
                oxidationState.setPassivated(true);
            }
        }
    }

    private Map<String, Double> createMolesMap(WorldGasField gasField, BlockPos pos) {
        return gasField.atmosphereCompositionAt(pos);
    }

    public interface MaterialHolder {
        MaterialBatch getMaterialBatch();
        void setMaterialBatch(MaterialBatch batch);
    }

    public interface TemperatureSource {
        double getTemperatureKelvin();
    }

    public static class OxidationState {
        private final String originalMaterialId;
        private final Map<String, Long> oxideLayers = new HashMap<>();
        private boolean passivated = false;

        public OxidationState(String originalMaterialId) {
            this.originalMaterialId = originalMaterialId;
        }

        public String getOriginalMaterialId() { return originalMaterialId; }
        public Map<String, Long> getOxideLayers() { return oxideLayers; }
        public boolean isPassivated() { return passivated; }
        public void setPassivated(boolean passivated) { this.passivated = passivated; }
        public void addOxideLayer(String materialId, long massMicrograms) {
            oxideLayers.merge(materialId, massMicrograms, Long::sum);
        }

        public CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putString("material", originalMaterialId);
            tag.putBoolean("passivated", passivated);
            CompoundTag layers = new CompoundTag();
            for (Map.Entry<String, Long> entry : oxideLayers.entrySet()) {
                layers.putLong(entry.getKey(), entry.getValue());
            }
            tag.put("oxideLayers", layers);
            return tag;
        }

        public static OxidationState fromTag(CompoundTag tag) {
            OxidationState state = new OxidationState(tag.getString("material"));
            state.passivated = tag.getBoolean("passivated");
            if (tag.contains("oxideLayers")) {
                CompoundTag layers = tag.getCompound("oxideLayers");
                for (String key : layers.getAllKeys()) {
                    state.oxideLayers.put(key, layers.getLong(key));
                }
            }
            return state;
        }
    }
}