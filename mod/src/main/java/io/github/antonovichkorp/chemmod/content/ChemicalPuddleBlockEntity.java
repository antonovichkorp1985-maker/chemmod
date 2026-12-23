package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

import java.util.Map;

/**
 * Persistent state of a live physical liquid puddle on the ground (acid, alkali, liquid N2,
 * gasoline, ethanol, mercury, water, etc.) — ZERO substance tables!
 */
public final class ChemicalPuddleBlockEntity extends BlockEntity {
    private String smiles = "O";
    private long micromoles = 500_000L;
    private double temperatureK = 298.15;

    public ChemicalPuddleBlockEntity(BlockPos pos, BlockState state) {
        super(ChemBlockEntities.CHEMICAL_PUDDLE.get(), pos, state);
    }

    public void setContents(Molecule molecule, long micromoles, double temperatureK) {
        this.smiles = molecule.structuralWitness();
        this.micromoles = Math.max(1_000L, micromoles);
        this.temperatureK = Math.max(4.0, temperatureK);
        setChanged();
    }

    public Molecule molecule() {
        try {
            return Molecule.Companion.fromSMILESlike(smiles);
        } catch (Exception e) {
            return Molecule.Companion.fromSMILESlike("O");
        }
    }

    public long micromoles() { return micromoles; }
    public double temperatureK() { return temperatureK; }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ChemicalPuddleBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        if (serverLevel.getGameTime() % 10 != 0) return;

        Molecule mol = be.molecule();
        double moles = be.micromoles / 1_000_000.0;
        boolean isCryo = be.temperatureK <= 200.0;
        boolean isMolten = be.temperatureK >= 1_000.0;
        boolean isHot = be.temperatureK >= 333.15;
        boolean isSilicateMagma = mol.getGraph().getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("Si"));
        var ab = AcidBaseEngine.classify(mol);
        boolean isAcid = ab.getCharacter() == AcidBaseCharacter.STRONG_ACID || ab.getCharacter() == AcidBaseCharacter.WEAK_ACID;
        boolean isBase = ab.getCharacter() == AcidBaseCharacter.STRONG_BASE;

        var g = mol.getGraph();
        int totalC = (int) g.getAtoms().stream().filter(a -> a.getElement().getSymbol().equals("C")).count();
        int totalH = g.getAtoms().stream().mapToInt(a -> a.getExplicitHydrogens() + g.implicitHydrogens(a.getId())).sum();
        int totalO = (int) g.getAtoms().stream().filter(a -> a.getElement().getSymbol().equals("O")).count();
        boolean isFlammable = totalC >= 1 && totalH >= 2 && totalO < totalC * 2;

        // 1. Cryogenic boiling / incandescent molten silicate magma / hot steam
        if (isCryo) {
            serverLevel.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5, 4, 0.35, 0.12, 0.35, 0.015);
            serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5, 2, 0.3, 0.1, 0.3, 0.01);
        } else if (isMolten) {
            serverLevel.sendParticles(ParticleTypes.LAVA, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5, 3, 0.25, 0.1, 0.25, 0.02);
            serverLevel.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5, 2, 0.25, 0.08, 0.25, 0.01);
        } else if (isHot) {
            serverLevel.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5, 2, 0.25, 0.15, 0.25, 0.01);
        }

        // 2. Contact effects on living entities stepping in the puddle
        AABB box = new AABB(pos).inflate(0.1, 0.35, 0.1);
        for (LivingEntity entity : serverLevel.getEntitiesOfClass(LivingEntity.class, box)) {
            if (isCryo) {
                entity.hurt(serverLevel.damageSources().freeze(), 2.5F);
                entity.setTicksFrozen(Math.min(300, entity.getTicksFrozen() + 60));
            } else if (isHot) {
                entity.hurt(serverLevel.damageSources().onFire(), 1.5F);
            }
            if (isAcid || isBase) {
                entity.hurt(serverLevel.damageSources().magic(), isAcid ? 2.5F : 2.0F);
            }
        }

        // 3. Flammable puddle ignition near open fire/lava
        if (isFlammable && (serverLevel.getBlockState(pos.above()).is(Blocks.FIRE)
            || serverLevel.getBlockState(pos.north()).is(Blocks.FIRE)
            || serverLevel.getBlockState(pos.south()).is(Blocks.FIRE)
            || serverLevel.getBlockState(pos.east()).is(Blocks.FIRE)
            || serverLevel.getBlockState(pos.west()).is(Blocks.FIRE))) {
            if (serverLevel.getBlockState(pos.above()).isAir()) {
                serverLevel.setBlockAndUpdate(pos.above(), Blocks.FIRE.defaultBlockState());
            }
            serverLevel.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5, 6, 0.3, 0.15, 0.3, 0.02);
            be.micromoles -= 45_000L;
        }

        // 4. Corrosive acid/base puddle attacking the block directly underneath (e.g. Fe/Cu/Al block!)
        if ((isAcid || isBase) && serverLevel.getGameTime() % 20 == 0) {
            BlockState below = serverLevel.getBlockState(pos.below());
            String sym = below.is(Blocks.IRON_BLOCK) || below.is(Blocks.RAW_IRON_BLOCK) ? "Fe"
                : (below.is(Blocks.COPPER_BLOCK) || below.is(Blocks.CUT_COPPER) ? "Cu" : null);
            if (sym != null && isAcid) {
                boolean isNitric = g.getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("N")) && totalO >= 2;
                var el = Molecule.Companion.fromSMILESlike("[" + sym + "]").getGraph().getAtoms().get(0).getElement();
                Double e0 = PeriodicLaw.estimatedReductionPotentialVolts(el);
                if (e0 != null && (isNitric ? e0 < 0.96 : e0 < 0.0)) {
                    Molecule gasMol = isNitric ? Molecule.Companion.fromSMILESlike("[O-][N+](=O)") : Molecule.Companion.fromSMILESlike("[H][H]");
                    WorldGasField gas = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
                    gas.releaseMolecules(pos, Map.of(gasMol, Math.min(0.15, moles * 0.2)));
                    if (isNitric) {
                        serverLevel.sendParticles(new DustParticleOptions(new Vector3f(0.76F, 0.28F, 0.08F), 1.2F),
                            pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5, 6, 0.2, 0.2, 0.2, 0.02);
                    } else {
                        serverLevel.sendParticles(ParticleTypes.BUBBLE, pos.getX() + 0.5, pos.getY() + 0.12, pos.getZ() + 0.5, 4, 0.2, 0.05, 0.2, 0.02);
                    }
                    serverLevel.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.3F, 1.5F);
                    be.micromoles -= 30_000L;
                }
            }
        }

        // 5. Evaporation into WorldGasField & thermal equilibration with ambient air
        if (isSilicateMagma) {
            // Molten silicate magma cools down and solidifies into real igneous rock (BASALT or water-quenched OBSIDIAN)
            boolean waterQuenched = serverLevel.isRainingAt(pos.above())
                || serverLevel.getBlockState(pos.north()).is(Blocks.WATER)
                || serverLevel.getBlockState(pos.south()).is(Blocks.WATER)
                || serverLevel.getBlockState(pos.east()).is(Blocks.WATER)
                || serverLevel.getBlockState(pos.west()).is(Blocks.WATER);
            be.temperatureK -= waterQuenched ? 180.0 : 18.0;
            if (be.temperatureK < 1_050.0) {
                serverLevel.setBlockAndUpdate(pos, (waterQuenched ? Blocks.OBSIDIAN : Blocks.BASALT).defaultBlockState());
                serverLevel.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 1.1F);
                return;
            }
            be.setChanged();
            return;
        }
        long evapMicro = isCryo ? 60_000L : (isFlammable || isHot ? 15_000L : 5_000L);
        long actualEvap = Math.min(be.micromoles, evapMicro);
        if (actualEvap > 0L) {
            WorldGasField gas = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
            gas.releaseMolecules(pos, Map.of(mol, actualEvap / 1_000_000.0));
            be.micromoles -= actualEvap;
        }
        be.temperatureK += (293.15 - be.temperatureK) * 0.04;
        if (be.micromoles <= 0L) {
            serverLevel.removeBlock(pos, false);
        } else {
            be.setChanged();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("smiles", smiles);
        tag.putLong("micromoles", micromoles);
        tag.putDouble("temperature_k", temperatureK);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("smiles")) smiles = tag.getString("smiles");
        if (tag.contains("micromoles")) micromoles = tag.getLong("micromoles");
        if (tag.contains("temperature_k")) temperatureK = tag.getDouble("temperature_k");
    }
}
