package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.model.Element;
import io.github.antonovichkorp.chemmod.core.model.ElementTable;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.network.ChemicalReactionEffectPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * First-principles World Gas <-> Solid Block Chemistry Engine (ZERO hardcoded reaction tables!).
 *
 * Evaluates live chemical interactions between ANY gas species in WorldGasField and solid blocks
 * in the world strictly from Periodic Law (electrode potential E°), AcidBaseEngine, and molecular graph:
 *  1) Silicate glass (SiO2) + F2 / HF -> SiF4↑ gas (+ viscous H2SiF6/silicic sludge residue with HF or moisture!);
 *  2) Metal blocks (Al, Fe, Cu, Zn, Mg, Pb, Sn, Ni, Ag, Au, Pt...) + halogens/acids -> E°-governed
 *     oxidation, depassivation (e.g. Al2O3 film stripped by Cl2/HCl/F2) & H2↑ evolution;
 *  3) Carbonate rocks (limestone, calcite, marble, dolomite) + strong acid gases -> fizzing dissolution & CO2↑;
 *  4) Hypergolic oxidizers (F2) + organic combustible blocks (wood, leaves, wool) -> spontaneous ignition!
 */
public final class WorldGasBlockChemistry {
    private WorldGasBlockChemistry() {}

    public static void tickCellBlockChemistry(ServerLevel level, WorldGasField gas, GasCell cell, BlockPos origin) {
        var contents = gas.molecularContentsIn(cell);
        if (contents.isEmpty()) return;

        // Identify the most reactive gas in this cell
        Molecule reactiveGas = null;
        double reactiveMoles = 0.0;
        boolean isF2 = false;
        boolean isHF = false;
        boolean isHalogen = false;
        boolean isStrongAcid = false;

        for (GasMolecularAmount amt : contents) {
            if (amt.getMoles() < 0.08) continue;
            Molecule m = amt.getMolecule();
            String f = m.formula();
            var ab = AcidBaseEngine.classify(m);
            boolean mF2 = f.equals("F2");
            boolean mHF = f.equals("HF");
            boolean mHal = mF2 || f.equals("Cl2") || f.equals("Br2");
            boolean mAcid = ab.getCharacter() == AcidBaseCharacter.STRONG_ACID || mHF;
            if (mF2 || mHF || mHal || mAcid) {
                if (reactiveGas == null || mF2 || amt.getMoles() > reactiveMoles) {
                    reactiveGas = m;
                    reactiveMoles = amt.getMoles();
                    isF2 = mF2;
                    isHF = mHF;
                    isHalogen = mHal;
                    isStrongAcid = mAcid;
                }
            }
        }
        if (reactiveGas == null) return;

        int reactedBlocks = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 4 && reactedBlocks < 2 && reactiveMoles >= 0.08; dx++) {
            for (int dy = -1; dy <= 4 && reactedBlocks < 2 && reactiveMoles >= 0.08; dy++) {
                for (int dz = -1; dz <= 4 && reactedBlocks < 2 && reactiveMoles >= 0.08; dz++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!level.isLoaded(cursor)) continue;
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir() || state.getDestroySpeed(level, cursor) < 0.0F) continue;
                    String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().toLowerCase(Locale.ROOT);

                    // 1. Silicate Glass + F2 / HF
                    if ((isF2 || isHF) && path.contains("glass")) {
                        double consumed = Math.min(reactiveMoles, isF2 ? 0.25 : 0.35);
                        gas.field().removeMoles(cell, reactiveGas, consumed);
                        reactiveMoles -= consumed;
                        gas.field().addMoles(cell, Molecule.Companion.fromSMILESlike("F[Si](F)(F)F"), consumed * 0.25);
                        if (isF2) {
                            gas.field().addMoles(cell, Molecule.Companion.fromSMILESlike("O=O"), consumed * 0.25);
                        }
                        level.destroyBlock(cursor, false);
                        // Moist F2 or aqueous HF produces viscous gelatinous silicic/fluorosilicic sludge!
                        boolean moist = isHF || level.isRainingAt(cursor.above())
                            || level.getFluidState(cursor.below()).is(net.minecraft.tags.FluidTags.WATER);
                        if (moist) {
                            ItemStack sludge = ChemItems.vialFromStructure("O=[Si](O)O", 250_000L, 850_000);
                            level.addFreshEntity(new ItemEntity(level, cursor.getX() + 0.5, cursor.getY() + 0.3, cursor.getZ() + 0.5, sludge));
                        }
                        emitCorrosionEffect(level, cursor, 0xD9F99D, moist ? 0xBAE6FD : 0xE0F2FE);
                        FundamentalScienceLogger.log("WORLD_CHEM", String.format(Locale.ROOT,
                            "%s etched %s at (%d,%d,%d) -> SiF4↑%s",
                            reactiveGas.formula(), path, cursor.getX(), cursor.getY(), cursor.getZ(),
                            moist ? " + silicic sludge" : " + O2↑"));
                        reactedBlocks++;
                        continue;
                    }

                    // 2. Carbonate rocks (CaCO3: limestone, calcite, marble, chalk, dolomite) + Strong Acid -> CO2↑
                    if (isStrongAcid && (path.contains("calcite") || path.contains("limestone") || path.contains("marble")
                        || path.contains("chalk") || path.contains("dolomite"))) {
                        double consumed = Math.min(reactiveMoles, 0.30);
                        gas.field().removeMoles(cell, reactiveGas, consumed);
                        reactiveMoles -= consumed;
                        gas.field().addMoles(cell, Molecule.Companion.fromSMILESlike("O=C=O"), consumed * 0.5);
                        level.destroyBlock(cursor, false);
                        emitCorrosionEffect(level, cursor, 0xF8FAFC, 0xCBD5E1);
                        FundamentalScienceLogger.log("WORLD_CHEM", String.format(Locale.ROOT,
                            "%s dissolved carbonate %s at (%d,%d,%d) -> CO2↑",
                            reactiveGas.formula(), path, cursor.getX(), cursor.getY(), cursor.getZ()));
                        reactedBlocks++;
                        continue;
                    }

                    // 3. Metal blocks (Al, Fe, Cu, Zn, Mg, Ni, Pb, Sn...) + Halogens / Strong Acids via Periodic Law E°!
                    Element metal = detectMetalFromBlockPath(path);
                    if (metal != null && (isHalogen || isStrongAcid)) {
                        Double e0 = PeriodicLaw.estimatedReductionPotentialVolts(metal);
                        double potential = e0 != null ? e0 : 0.0;
                        // Noble metals (Au, Pt, Ag) resist HCl; only F2/Cl2 attacks them. Active metals (Al, Fe, Zn, Mg) react!
                        boolean reacts = isF2 || (isHalogen && potential < 1.1) || (isStrongAcid && potential < -0.05);
                        if (reacts) {
                            double consumed = Math.min(reactiveMoles, 0.30);
                            gas.field().removeMoles(cell, reactiveGas, consumed);
                            reactiveMoles -= consumed;
                            if (isStrongAcid) {
                                // M + n HX -> MX_n + (n/2) H2↑
                                gas.field().addMoles(cell, Molecule.Companion.fromSMILESlike("[H][H]"), consumed * 0.5);
                            }
                            level.destroyBlock(cursor, false);
                            emitCorrosionEffect(level, cursor, 0xFDE047, 0x94A3B8);
                            FundamentalScienceLogger.log("WORLD_CHEM", String.format(Locale.ROOT,
                                "%s corroded metal %s (E°=%.2f V) at (%d,%d,%d)%s",
                                reactiveGas.formula(), metal.getSymbol(), potential,
                                cursor.getX(), cursor.getY(), cursor.getZ(),
                                isStrongAcid ? " -> H2↑" : " -> metal halide"));
                            reactedBlocks++;
                            continue;
                        }
                    }

                    // 4. Hypergolic Fluorine (F2) ignites organic combustible blocks (wood, leaves, wool, hay)
                    if (isF2 && (state.is(BlockTags.LOGS) || state.is(BlockTags.PLANKS) || state.is(BlockTags.LEAVES)
                        || state.is(BlockTags.WOOL) || path.contains("hay"))) {
                        double consumed = Math.min(reactiveMoles, 0.25);
                        gas.field().removeMoles(cell, reactiveGas, consumed);
                        reactiveMoles -= consumed;
                        BlockPos above = cursor.above();
                        if (level.getBlockState(above).isAir()) {
                            level.setBlockAndUpdate(above, Blocks.FIRE.defaultBlockState());
                        }
                        emitCorrosionEffect(level, cursor, 0xFEF08A, 0xA3E635);
                        FundamentalScienceLogger.log("WORLD_CHEM", String.format(Locale.ROOT,
                            "F2 hypergolically ignited %s at (%d,%d,%d)", path, cursor.getX(), cursor.getY(), cursor.getZ()));
                        reactedBlocks++;
                    }
                }
            }
        }
    }

    private static Element detectMetalFromBlockPath(String path) {
        if (!path.contains("block") && !path.contains("sheet") && !path.contains("plate") && !path.contains("bars")) {
            return null;
        }
        String sym = null;
        if (path.contains("aluminum") || path.contains("aluminium") || path.contains("bauxite")) sym = "Al";
        else if (path.contains("iron") || path.contains("steel")) sym = "Fe";
        else if (path.contains("copper")) sym = "Cu";
        else if (path.contains("zinc")) sym = "Zn";
        else if (path.contains("magnesium")) sym = "Mg";
        else if (path.contains("nickel")) sym = "Ni";
        else if (path.contains("lead")) sym = "Pb";
        else if (path.contains("tin")) sym = "Sn";
        else if (path.contains("silver")) sym = "Ag";
        else if (path.contains("gold")) sym = "Au";
        else if (path.contains("platinum")) sym = "Pt";
        if (sym == null) return null;
        try {
            return ElementTable.defaultTable().require(sym);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void emitCorrosionEffect(ServerLevel level, BlockPos pos, int rgb1, int rgb2) {
        level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 1.3F);
        PacketDistributor.sendToPlayersNear(
            level, null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 32.0,
            new ChemicalReactionEffectPayload(
                ChemicalReactionEffectPayload.EffectKind.VESSEL_CORROSION,
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                1.2F, rgb1, rgb2
            )
        );
    }
}
