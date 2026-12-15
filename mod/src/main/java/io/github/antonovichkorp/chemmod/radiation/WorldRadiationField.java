package io.github.antonovichkorp.chemmod.radiation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.SurfaceContaminationContents;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.radiation.DecontaminationMethod;
import io.github.antonovichkorp.chemmod.core.radiation.FieldCell;
import io.github.antonovichkorp.chemmod.core.radiation.FieldPosition;
import io.github.antonovichkorp.chemmod.core.radiation.FieldSource;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationEmission;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationField;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationKind;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationSourceProfile;
import io.github.antonovichkorp.chemmod.core.radiation.RadonEmanationModel;
import io.github.antonovichkorp.chemmod.core.radiation.ShieldingLayer;
import io.github.antonovichkorp.chemmod.core.radiation.ShieldingMaterial;
import io.github.antonovichkorp.chemmod.core.radiation.ShieldingMaterialCatalog;
import io.github.antonovichkorp.chemmod.core.radiation.SurfaceContamination;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-level world radiation field, shielding raycaster, radon emanation tracker, and chunk/item
 * surface contamination manager (plan 6.3, 6.4, 6.5, 6.7).
 */
public final class WorldRadiationField {
    private static final double RAY_STEP_METRES = 0.25;
    private static final double RAY_STEP_CENTIMETRES = RAY_STEP_METRES * 100.0;

    private final RadiationField field = new RadiationField();
    private final Map<BlockPos, Double> radonEmanators = new HashMap<>();
    private final Map<BlockPos, Double> activeVentilation = new HashMap<>();
    private final Map<FieldCell, SurfaceContamination> cellContamination = new HashMap<>();

    public static final Codec<WorldRadiationField> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE)
            .optionalFieldOf("radon_emanators", Map.of())
            .forGetter(WorldRadiationField::serializeEmanators),
        Codec.unboundedMap(Codec.STRING, SurfaceContaminationContents.CODEC)
            .optionalFieldOf("cell_contamination", Map.of())
            .forGetter(WorldRadiationField::serializeContamination)
    ).apply(instance, WorldRadiationField::fromSerialized));

    public WorldRadiationField() {}

    public RadiationField coreField() {
        return field;
    }

    public void addSource(BlockPos pos, RadiationSourceProfile profile) {
        field.addSource(new FieldSource(toFieldPosition(pos), profile));
    }

    public void addSource(FieldSource source) {
        field.addSource(source);
    }

    public void clearSources() {
        for (FieldSource src : new ArrayList<>(field.sources())) {
            field.removeSource(src);
        }
    }

    /** Registers a thorium/uranium vein block that emanates Rn-220 (mol/s) into the gas field (6.5). */
    public void setRadonEmanator(BlockPos pos, double molesPerSecond) {
        if (molesPerSecond <= 0.0) {
            radonEmanators.remove(pos.immutable());
        } else {
            radonEmanators.put(pos.immutable(), molesPerSecond);
        }
    }

    /** Registers active ventilation/exhaust extraction rate (mol/s) at [pos] for radon clearing. */
    public void setVentilationExtraction(BlockPos pos, double extractionMolesPerSecond) {
        if (extractionMolesPerSecond <= 0.0) {
            activeVentilation.remove(pos.immutable());
        } else {
            activeVentilation.put(pos.immutable(), extractionMolesPerSecond);
        }
    }

    /** Advances all radon emanators in [gasField] for [elapsedSeconds]. */
    public void advanceRadon(Level level, WorldGasField gasField, double elapsedSeconds) {
        if (radonEmanators.isEmpty() || elapsedSeconds <= 0.0) return;
        for (Map.Entry<BlockPos, Double> entry : radonEmanators.entrySet()) {
            BlockPos pos = entry.getKey();
            GasCell cell = gasField.cellOf(pos);
            double ventRate = 0.0;
            for (Map.Entry<BlockPos, Double> vent : activeVentilation.entrySet()) {
                if (gasField.cellOf(vent.getKey()).equals(cell)) {
                    ventRate += vent.getValue();
                }
            }
            RadonEmanationModel.stepRadonCell(
                gasField.field(),
                cell,
                entry.getValue(),
                elapsedSeconds,
                ventRate
            );
        }
    }

    /** Computes shielded ambient dose rate (µSv/h) at [pos] by raycasting through world blocks (6.4). */
    public double doseRateMicrosievertPerHourAt(Level level, BlockPos pos) {
        return doseRateMicrosievertPerHourAt(level, Vec3.atCenterOf(pos));
    }

    public double doseRateMicrosievertPerHourAt(Level level, Vec3 target) {
        FieldPosition targetPos = new FieldPosition(target.x, target.y, target.z);
        double sourceRate = field.doseRateMicrosievertPerHourAt(targetPos, source ->
            collectShieldingLayers(level, source.getPosition(), targetPos)
        );
        FieldCell cell = field.cellOf(targetPos, 0);
        SurfaceContamination surface = cellContamination.get(cell);
        double surfaceRate = surface != null ? surface.doseRateMicrosievertPerHour() : 0.0;
        return sourceRate + surfaceRate;
    }

    /** Contaminates the world cell containing [pos] (plan 6.7). */
    public void contaminateCell(BlockPos pos, String nuclideId, double removableBq, double fixedBq) {
        FieldCell cell = field.cellOf(toFieldPosition(pos), 0);
        SurfaceContamination existing = cellContamination.getOrDefault(cell, SurfaceContamination.clean(nuclideId));
        cellContamination.put(cell, existing.deposit(removableBq, fixedBq));
    }

    public SurfaceContamination cellContaminationAt(BlockPos pos) {
        FieldCell cell = field.cellOf(toFieldPosition(pos), 0);
        return cellContamination.getOrDefault(cell, SurfaceContamination.clean("chemmod:thorium_232"));
    }

    public void decontaminateCell(BlockPos pos, DecontaminationMethod method) {
        FieldCell cell = field.cellOf(toFieldPosition(pos), 0);
        SurfaceContamination existing = cellContamination.get(cell);
        if (existing == null) return;
        SurfaceContamination next = existing.decontaminate(method);
        if (next.isClean()) {
            cellContamination.remove(cell);
        } else {
            cellContamination.put(cell, next);
        }
    }

    /** Transfers surface contamination from a contaminated zone onto an ItemStack (6.7). */
    public static void contaminateItem(ItemStack stack, String nuclideId, double removableBq, double fixedBq) {
        if (stack.isEmpty()) return;
        SurfaceContaminationContents existing = stack.get(ChemComponents.SURFACE_CONTAMINATION.get());
        SurfaceContamination core = existing != null
            ? existing.toCore().deposit(removableBq, fixedBq)
            : new SurfaceContamination(nuclideId, removableBq, fixedBq);
        stack.set(ChemComponents.SURFACE_CONTAMINATION.get(), SurfaceContaminationContents.fromCore(core));
    }

    /** Decontaminates an ItemStack using [method]; removes the component once clean (6.7). */
    public static void decontaminateItem(ItemStack stack, DecontaminationMethod method) {
        if (stack.isEmpty()) return;
        SurfaceContaminationContents existing = stack.get(ChemComponents.SURFACE_CONTAMINATION.get());
        if (existing == null) return;
        SurfaceContaminationContents next = existing.decontaminate(method);
        if (next.isClean()) {
            stack.remove(ChemComponents.SURFACE_CONTAMINATION.get());
        } else {
            stack.set(ChemComponents.SURFACE_CONTAMINATION.get(), next);
        }
    }

    /** Raycasts from [from] to [to] and maps traversed blocks to data-defined [ShieldingLayer]s. */
    public static List<ShieldingLayer> collectShieldingLayers(Level level, FieldPosition from, FieldPosition to) {
        double dist = from.distanceTo(to);
        if (dist <= 1.0e-4) return List.of();
        ShieldingMaterialCatalog catalog = ShieldingMaterialCatalog.bundled();
        int steps = Math.max(1, (int) Math.ceil(dist / RAY_STEP_METRES));
        double stepCm = (dist / steps) * 100.0;
        List<ShieldingLayer> layers = new ArrayList<>(steps);
        BlockPos startBlock = BlockPos.containing(from.getX(), from.getY(), from.getZ());
        BlockPos endBlock = BlockPos.containing(to.getX(), to.getY(), to.getZ());

        for (int i = 0; i < steps; i++) {
            double t = (i + 0.5) / steps;
            double x = from.getX() + (to.getX() - from.getX()) * t;
            double y = from.getY() + (to.getY() - from.getY()) * t;
            double z = from.getZ() + (to.getZ() - from.getZ()) * t;
            BlockPos bp = BlockPos.containing(x, y, z);
            if (bp.equals(startBlock) || bp.equals(endBlock)) {
                layers.add(new ShieldingLayer(catalog.require("air"), stepCm));
                continue;
            }
            ShieldingMaterial mat = materialForBlock(level.getBlockState(bp), catalog);
            layers.add(new ShieldingLayer(mat, stepCm));
        }
        return layers;
    }

    public static ShieldingMaterial materialForBlock(BlockState state, ShieldingMaterialCatalog catalog) {
        if (state.isAir()) return catalog.require("air");
        if (state.is(Blocks.WATER)) return catalog.require("water");
        if (state.is(Blocks.OBSIDIAN) || state.is(Blocks.CRYING_OBSIDIAN) || state.is(Blocks.NETHERITE_BLOCK)) {
            return catalog.require("lead");
        }
        if (state.is(Blocks.IRON_BLOCK) || state.is(Blocks.COPPER_BLOCK) || state.is(Blocks.GOLD_BLOCK)) {
            return catalog.require("iron");
        }
        if (state.is(Blocks.GLASS) || state.is(Blocks.TINTED_GLASS)) {
            return catalog.require("glass");
        }
        if (state.is(BlockTags.LOGS) || state.is(BlockTags.PLANKS)) {
            return catalog.require("wood");
        }
        if (state.is(Blocks.COAL_BLOCK)) {
            return catalog.require("graphite");
        }
        if (!state.blocksMotion()) {
            return catalog.require("air");
        }
        return catalog.require("concrete");
    }

    public static FieldPosition toFieldPosition(BlockPos pos) {
        return new FieldPosition(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    private Map<String, Double> serializeEmanators() {
        Map<String, Double> out = new HashMap<>();
        for (Map.Entry<BlockPos, Double> e : radonEmanators.entrySet()) {
            BlockPos p = e.getKey();
            out.put(p.getX() + "," + p.getY() + "," + p.getZ(), e.getValue());
        }
        return out;
    }

    private Map<String, SurfaceContaminationContents> serializeContamination() {
        Map<String, SurfaceContaminationContents> out = new HashMap<>();
        for (Map.Entry<FieldCell, SurfaceContamination> e : cellContamination.entrySet()) {
            FieldCell c = e.getKey();
            out.put(c.getX() + "," + c.getY() + "," + c.getZ(), SurfaceContaminationContents.fromCore(e.getValue()));
        }
        return out;
    }

    private static WorldRadiationField fromSerialized(
        Map<String, Double> emanators,
        Map<String, SurfaceContaminationContents> contamination
    ) {
        WorldRadiationField result = new WorldRadiationField();
        for (Map.Entry<String, Double> e : emanators.entrySet()) {
            String[] p = e.getKey().split(",");
            if (p.length == 3) {
                result.radonEmanators.put(
                    new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])),
                    e.getValue()
                );
            }
        }
        for (Map.Entry<String, SurfaceContaminationContents> e : contamination.entrySet()) {
            String[] p = e.getKey().split(",");
            if (p.length == 3) {
                result.cellContamination.put(
                    new FieldCell(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])),
                    e.getValue().toCore()
                );
            }
        }
        return result;
    }
}
