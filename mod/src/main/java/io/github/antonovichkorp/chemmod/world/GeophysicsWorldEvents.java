package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemBlocks;
import io.github.antonovichkorp.chemmod.content.ChemicalPuddleBlockEntity;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine;
import io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Live in-world Geophysics engine:
 *  - Two-stage Earthquakes (P-wave rumble + real P-S warning -> S-wave shear shaking, rock cracking,
 *    unsupported mine ceiling cave-ins, and tectonic fissure gas release into WorldGasField);
 *  - Volcanic Eruptions (effusive basaltic silicate magma flows vs explosive Plinian pyroclastic plumes
 *    with real SO2/H2S/CO2 outgassing and ballistic incandescent volcanic bombs);
 *  - Real Silicate Magma replacement of vanilla "magic lava": exposed vanilla lava emits volcanic SO2/CO2/H2S
 *    and cools/solidifies into real basalt or water-quenched obsidian instead of staying magically molten forever.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class GeophysicsWorldEvents {
    private static final List<PendingSWave> PENDING_S_WAVES = new ArrayList<>();

    private record PendingSWave(
        ServerLevel level,
        BlockPos epicenter,
        double magnitudeMw,
        int ticksRemaining,
        int durationTicks
    ) {}

    private GeophysicsWorldEvents() {}

    /**
     * Literally splits the ground open into a jagged tectonic rift canyon/fissure (divergent plate rupture),
     * exposing fractured rock, basalt/magma at the rift floor, and venting CO2/H2S/SO2 into WorldGasField!
     */
    public static int carveSurfaceRiftFissure(ServerLevel level, BlockPos center, int lengthBlocks, int depthBlocks) {
        RandomSource rng = level.getRandom();
        double angle = rng.nextDouble() * Math.PI;
        double dirX = Math.cos(angle);
        double dirZ = Math.sin(angle);
        double perpX = -dirZ;
        double perpZ = dirX;

        int halfLen = Math.max(8, Math.min(48, lengthBlocks / 2));
        int maxDepth = Math.max(6, Math.min(32, depthBlocks));
        int carved = 0;

        for (int s = -halfLen; s <= halfLen; s++) {
            // Taper width & depth smoothly toward the two tips of the rift
            double tipFactor = 1.0 - Math.pow((double) s / (halfLen + 1.0), 2.0);
            double meander = Math.sin(s * 0.25) * 2.2;
            int localDepth = Math.max(3, (int) Math.round(maxDepth * tipFactor));
            int halfWidth = Math.max(1, (int) Math.round(2.5 * tipFactor));

            double cx = center.getX() + dirX * s + perpX * meander;
            double cz = center.getZ() + dirZ * s + perpZ * meander;

            for (int w = -halfWidth; w <= halfWidth; w++) {
                int bx = (int) Math.round(cx + perpX * w);
                int bz = (int) Math.round(cz + perpZ * w);
                int topY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                int colDepth = Math.max(2, localDepth - Math.abs(w) * 2);
                for (int dy = 0; dy <= colDepth; dy++) {
                    BlockPos p = new BlockPos(bx, topY - dy, bz);
                    if (p.getY() <= level.getMinBuildHeight() + 2) break;
                    BlockState st = level.getBlockState(p);
                    if (st.isAir() || st.is(Blocks.BEDROCK)) continue;
                    if (dy == colDepth) {
                        // Rift floor: hot fractured basalt / occasional glowing magma seam
                        level.setBlockAndUpdate(p, (rng.nextFloat() < 0.25F ? Blocks.MAGMA_BLOCK : Blocks.BASALT).defaultBlockState());
                    } else {
                        level.removeBlock(p, false);
                        carved++;
                    }
                }
            }
        }

        level.playSound(null, center, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 3.0F, 0.3F);
        level.playSound(null, center, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 2.5F, 0.4F);
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        gas.releaseMolecules(center, Map.of(
            Molecule.Companion.fromSMILESlike("O=C=O"), 25.0,
            Molecule.Companion.fromSMILESlike("O=S=O"), 8.0,
            Molecule.Companion.fromSMILESlike("S"), 3.0
        ));
        return carved;
    }

    /**
     * Triggers a physically scaled two-stage Earthquake (P-wave now, S-wave after P-S warning delay).
     */
    public static AtmosphericOzoneAndMechanicsEngine.SeismicEventResult triggerEarthquake(
        ServerLevel level, BlockPos epicenter, double targetMagnitudeMw
    ) {
        double mwClamped = Math.max(2.5, Math.min(9.0, targetMagnitudeMw));
        // Invert Hanks-Kanamori Mw = (2/3)*log10(M0) - 6.07 -> M0 = 10^(1.5*(Mw + 6.07))
        double m0 = Math.pow(10.0, 1.5 * (mwClamped + 6.07));
        double shearModulusPa = 3.0e10; // granitic crust
        double slipM = Math.max(0.01, Math.min(20.0, Math.pow(10.0, 0.5 * (mwClamped - 5.0))));
        double faultAreaM2 = Math.max(10.0, m0 / (shearModulusPa * slipM));
        double distanceM = 18_000.0; // regional fault ~18 km away -> realistic ~2.3 s P-S warning

        var res = AtmosphericOzoneAndMechanicsEngine.evaluateEarthquakeAndSeismicWaves(
            shearModulusPa, 5.0e10, 2_700.0, faultAreaM2, slipM, distanceM
        );

        // Stage 1: P-wave arrival (compressional rumble + small vertical jolt + seismograph alert)
        level.playSound(null, epicenter, SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 2.5F, 0.45F);
        level.playSound(null, epicenter, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 0.8F, 0.35F);

        int delayTicks = (int) Math.max(25, Math.min(100, Math.round(res.getPsArrivalWarningSeconds() * 20.0)));
        int durationTicks = (int) Math.max(40, Math.min(160, Math.round((mwClamped - 2.0) * 20.0)));

        AABB notifyBox = new AABB(epicenter).inflate(96.0);
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, notifyBox)) {
            player.push(0.0, 0.08 * Math.min(2.0, mwClamped / 4.0), 0.0);
            player.hurtMarked = true;
            player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                "§e[Seismograph] P-wave detected! M_w %.1f | v_P=%.0f m/s, v_S=%.0f m/s | S-wave in %.1f s!",
                res.getMomentMagnitudeMw(), res.getPWaveSpeedMPerS(), res.getSWaveSpeedMPerS(),
                delayTicks / 20.0
            )), true);
        }

        PENDING_S_WAVES.add(new PendingSWave(level, epicenter.immutable(), res.getMomentMagnitudeMw(), delayTicks, durationTicks));
        return res;
    }

    /**
     * Triggers a live Volcanic Eruption driven by SiO2 polymerization rheology:
     *  - ~50% SiO2: effusive basaltic silicate magma flow + SO2/CO2 steam;
     *  - ~70% SiO2: explosive Plinian eruption with towering ash plume, toxic SO2/H2S/CO2 cloud,
     *    and ballistic incandescent volcanic bombs.
     */
    public static AtmosphericOzoneAndMechanicsEngine.VolcanicEruptionResult triggerVolcanicEruption(
        ServerLevel level, BlockPos ventPos, double silicaPercent
    ) {
        double sio2 = Math.max(0.45, Math.min(0.78, silicaPercent / 100.0));
        double dissolvedGas = sio2 >= 0.62 ? 0.055 : 0.015;
        double magmaTempK = sio2 >= 0.62 ? 1_120.0 : 1_450.0;

        var eruption = AtmosphericOzoneAndMechanicsEngine.evaluateVolcanicMagmaEruption(sio2, dissolvedGas, magmaTempK);
        var magmaChem = AtmosphericOzoneAndMechanicsEngine.evaluateSilicateMagmaChemistry(sio2, 1.0 - sio2 - 0.30, dissolvedGas, magmaTempK, 0.5);

        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        Molecule so2 = Molecule.Companion.fromSMILESlike("O=S=O");
        Molecule co2 = Molecule.Companion.fromSMILESlike("O=C=O");
        Molecule h2s = Molecule.Companion.fromSMILESlike("S");
        Molecule sio2Mol = Molecule.Companion.fromSMILESlike("O=[Si]=O");

        double gasScale = eruption.getExplosiveFragmentation() ? 35.0 : 8.0;
        gas.releaseMolecules(ventPos, Map.of(
            so2, gasScale * magmaChem.getSo2OutgassingFraction(),
            co2, gasScale * magmaChem.getCo2OutgassingFraction(),
            h2s, gasScale * 0.05
        ));

        RandomSource rng = level.getRandom();
        if (eruption.getExplosiveFragmentation()) {
            // Explosive Plinian / Vulcanian eruption!
            level.playSound(null, ventPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 3.0F, 0.35F);
            level.playSound(null, ventPos, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.BLOCKS, 2.5F, 0.5F);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, ventPos.getX() + 0.5, ventPos.getY() + 2.0, ventPos.getZ() + 0.5, 4, 2.0, 2.0, 2.0, 0.1);
            // Towering pyroclastic ash column
            for (int h = 1; h <= 24; h += 2) {
                double spread = 0.8 + h * 0.22;
                level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, ventPos.getX() + 0.5, ventPos.getY() + h, ventPos.getZ() + 0.5, 10, spread, 0.8, spread, 0.05);
                level.sendParticles(ParticleTypes.LAVA, ventPos.getX() + 0.5, ventPos.getY() + Math.min(h, 12), ventPos.getZ() + 0.5, 6, spread * 0.6, 0.6, spread * 0.6, 0.1);
            }
            // Ballistic incandescent volcanic bombs
            int bombCount = eruption.getStratosphericSo2WinterRisk() ? 12 : 6;
            for (int i = 0; i < bombCount; i++) {
                BlockPos spawnPos = ventPos.above(2);
                BlockState bombState = (i % 2 == 0 ? Blocks.MAGMA_BLOCK : Blocks.BASALT).defaultBlockState();
                FallingBlockEntity bomb = FallingBlockEntity.fall(level, spawnPos, bombState);
                double vx = (rng.nextDouble() - 0.5) * 1.1;
                double vy = 0.75 + rng.nextDouble() * 0.65;
                double vz = (rng.nextDouble() - 0.5) * 1.1;
                bomb.setDeltaMovement(vx, vy, vz);
                bomb.setHurtsEntities(3.0F, 20);
            }
            // Ignite rim around vent
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx * dx + dz * dz <= 9 && rng.nextFloat() < 0.35F) {
                        BlockPos p = ventPos.offset(dx, 0, dz);
                        if (level.getBlockState(p).isAir() && !level.getBlockState(p.below()).isAir()) {
                            level.setBlockAndUpdate(p, Blocks.FIRE.defaultBlockState());
                        }
                    }
                }
            }
        } else {
            // Effusive basaltic silicate magma flow (low viscosity ~10^2 Pa*s)
            level.playSound(null, ventPos, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 2.0F, 0.6F);
            level.sendParticles(ParticleTypes.LAVA, ventPos.getX() + 0.5, ventPos.getY() + 1.0, ventPos.getZ() + 0.5, 25, 1.5, 1.0, 1.5, 0.08);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, ventPos.getX() + 0.5, ventPos.getY() + 1.5, ventPos.getZ() + 0.5, 15, 1.2, 1.0, 1.2, 0.03);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx * dx + dz * dz <= 5) {
                        BlockPos p = ventPos.offset(dx, 0, dz);
                        if (level.getBlockState(p).isAir() && level.getBlockState(p.below()).isSolid()) {
                            level.setBlockAndUpdate(p, ChemBlocks.CHEMICAL_PUDDLE.get().defaultBlockState());
                            if (level.getBlockEntity(p) instanceof ChemicalPuddleBlockEntity puddle) {
                                puddle.setContents(sio2Mol, 2_000_000L, magmaTempK);
                            }
                        }
                    }
                }
            }
        }
        return eruption;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        // 1. Advance active S-wave seismic sequences
        if (!PENDING_S_WAVES.isEmpty()) {
            Iterator<PendingSWave> it = PENDING_S_WAVES.iterator();
            while (it.hasNext()) {
                PendingSWave wave = it.next();
                if (wave.level() != level) continue;
                int rem = wave.ticksRemaining() - 1;
                if (rem > 0) {
                    PENDING_S_WAVES.set(PENDING_S_WAVES.indexOf(wave),
                        new PendingSWave(wave.level(), wave.epicenter(), wave.magnitudeMw(), rem, wave.durationTicks()));
                    continue;
                }
                int dur = wave.durationTicks() - 1;
                applySWaveTick(level, wave.epicenter(), wave.magnitudeMw(), dur);
                if (dur <= 0) {
                    it.remove();
                } else {
                    PENDING_S_WAVES.set(PENDING_S_WAVES.indexOf(wave),
                        new PendingSWave(wave.level(), wave.epicenter(), wave.magnitudeMw(), 0, dur));
                }
            }
        }

        // 2. Real Silicate Magma overhaul of exposed vanilla Blocks.LAVA (every 40 ticks / 2 s)
        long gameTime = level.getGameTime();
        if (gameTime % 40 == 0 && !level.players().isEmpty()) {
            processVanillaLavaAsRealMagma(level);
        }

        // 3. Natural Tectonic Plate Boundary activity (checked every 600 ticks / 30 s, Overworld only)
        if (gameTime % 600 == 0 && level.dimension() == net.minecraft.world.level.Level.OVERWORLD && !level.players().isEmpty()) {
            tickNaturalTectonicBoundaries(level);
        }
    }

    /**
     * Evaluates real Voronoi tectonic plate boundaries around players:
     * - Intraplate interiors stay completely calm & safe for bases;
     * - Active fault belts (distance < 140 blocks) experience rare natural tremors/earthquakes,
     *   deep geothermal heat & fissure outgassing, and occasional volcanic eruptions at subduction/rift zones!
     */
    private static void tickNaturalTectonicBoundaries(ServerLevel level) {
        long seed = level.getSeed();
        RandomSource rng = level.getRandom();
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        Molecule co2 = Molecule.Companion.fromSMILESlike("O=C=O");
        Molecule h2s = Molecule.Companion.fromSMILESlike("S");

        for (ServerPlayer player : level.players()) {
            BlockPos pos = player.blockPosition();
            var sample = TectonicPlateEngine.sampleTectonics(seed, pos.getX(), pos.getZ());

            // Deep geothermal heating near active tectonic conduits (y < -40)
            double rockTempK = TectonicPlateEngine.minecraftDepthTemperatureK(pos.getY(), sample.getTectonicHazardIndex());
            if (rockTempK >= 420.0 && !player.isCreative() && !player.isSpectator()) {
                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 4, 1.5, 0.5, 1.5, 0.01);
                gas.releaseMolecules(pos, Map.of(co2, 0.06, h2s, 0.01));
            }

            if (sample.getBoundaryType() == TectonicPlateEngine.PlateBoundaryType.INTRAPLATE_STABLE) {
                continue; // Inside a stable plate -> zero random seismic griefing!
            }

            // Rare natural earthquake along active fault line (~0.4% per 30 s -> ~1 event per ~2 hours on a fault line)
            double quakeProb = 0.004 * sample.getTectonicHazardIndex();
            if (rng.nextDouble() < quakeProb) {
                double mw = 3.5 + rng.nextDouble() * Math.max(1.0, sample.getMaxEarthquakeMw() - 4.0);
                double clampedMw = Math.min(7.0, mw);
                triggerEarthquake(level, pos, clampedMw);
                if (sample.getBoundaryType() == TectonicPlateEngine.PlateBoundaryType.DIVERGENT_RIFT && clampedMw >= 5.5) {
                    int ox = rng.nextInt(41) - 20;
                    int oz = rng.nextInt(41) - 20;
                    carveSurfaceRiftFissure(level, pos.offset(ox, 0, oz), 36, 16);
                }
                continue;
            }

            // Even rarer natural volcanic vent eruption strictly on convergent subduction or divergent rift boundaries
            if (sample.getVolcanismPossible() && rng.nextDouble() < 0.0012 * sample.getTectonicHazardIndex()) {
                int ox = rng.nextInt(33) - 16;
                int oz = rng.nextInt(33) - 16;
                BlockPos vent = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, pos.offset(ox, 0, oz));
                triggerVolcanicEruption(level, vent, sample.getExpectedMagmaSiO2Percent());
            }
        }
    }

    private static void applySWaveTick(ServerLevel level, BlockPos epicenter, double mw, int remainingDur) {
        RandomSource rng = level.getRandom();
        double intensity = Math.max(0.15, Math.min(1.2, (mw - 3.0) * 0.22));
        double radius = Math.min(80.0, 24.0 + mw * 7.0);

        if (remainingDur % 4 == 0) {
            AABB box = new AABB(epicenter).inflate(radius);
            for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (entity.onGround()) {
                    double sx = (rng.nextDouble() - 0.5) * 0.45 * intensity;
                    double sz = (rng.nextDouble() - 0.5) * 0.45 * intensity;
                    entity.push(sx, 0.06 * intensity, sz);
                    entity.hurtMarked = true;
                }
            }
            if (remainingDur % 12 == 0) {
                level.playSound(null, epicenter, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 1.5F, 0.45F);
            }
        }

        // Rock cracking & unsupported mine ceiling cave-ins for M_w >= 5.0
        if (mw >= 5.0 && remainingDur % 8 == 0) {
            int checks = mw >= 6.5 ? 8 : 3;
            for (int i = 0; i < checks; i++) {
                int rx = rng.nextInt(33) - 16;
                int ry = rng.nextInt(13) - 4;
                int rz = rng.nextInt(33) - 16;
                BlockPos p = epicenter.offset(rx, ry, rz);
                BlockState st = level.getBlockState(p);
                if (st.is(Blocks.STONE) || st.is(Blocks.DEEPSLATE)) {
                    if (level.getBlockState(p.below()).isAir()) {
                        // Unsupported mine ceiling collapses!
                        level.removeBlock(p, false);
                        FallingBlockEntity fallen = FallingBlockEntity.fall(level, p, Blocks.COBBLESTONE.defaultBlockState());
                        fallen.setHurtsEntities(2.0F, 12);
                    } else if (rng.nextFloat() < 0.35F) {
                        level.setBlockAndUpdate(p, st.is(Blocks.DEEPSLATE) ? Blocks.COBBLED_DEEPSLATE.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState());
                    }
                }
            }
        }

        // Tectonic fissure outgassing (CO2 + H2S released from fractured crust)
        if (remainingDur == 20 && mw >= 4.5) {
            WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
            gas.releaseMolecules(epicenter, Map.of(
                Molecule.Companion.fromSMILESlike("O=C=O"), mw * 1.5,
                Molecule.Companion.fromSMILESlike("S"), mw * 0.15
            ));
        }
    }

    /**
     * Replaces vanilla "magical eternal lava" behavior with real silicate magma physics:
     *  - Emits real volcanic SO2 / CO2 / H2S into WorldGasField;
     *  - Slowly cools & crystallizes exposed surface lava into real BASALT (or OBSIDIAN in rain/water)
     *    when not surrounded by a deep magma chamber.
     */
    private static void processVanillaLavaAsRealMagma(ServerLevel level) {
        RandomSource rng = level.getRandom();
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        Molecule so2 = Molecule.Companion.fromSMILESlike("O=S=O");
        Molecule co2 = Molecule.Companion.fromSMILESlike("O=C=O");

        for (ServerPlayer player : level.players()) {
            BlockPos center = player.blockPosition();
            for (int i = 0; i < 12; i++) {
                int dx = rng.nextInt(25) - 12;
                int dy = rng.nextInt(11) - 5;
                int dz = rng.nextInt(25) - 12;
                BlockPos pos = center.offset(dx, dy, dz);
                if (!level.isLoaded(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (!state.is(Blocks.LAVA)) continue;

                boolean exposedToAir = level.getBlockState(pos.above()).isAir();
                if (!exposedToAir) continue;

                // 1. Real silicate magma volatile outgassing (SO2 + CO2)
                gas.releaseMolecules(pos.above(), Map.of(so2, 0.04, co2, 0.08));
                level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 1, 0.2, 0.1, 0.2, 0.01);

                // 2. Real cooling & igneous solidification: isolated surface lava cools to basalt / obsidian!
                int lavaNeighbors = 0;
                if (level.getBlockState(pos.north()).is(Blocks.LAVA)) lavaNeighbors++;
                if (level.getBlockState(pos.south()).is(Blocks.LAVA)) lavaNeighbors++;
                if (level.getBlockState(pos.east()).is(Blocks.LAVA)) lavaNeighbors++;
                if (level.getBlockState(pos.west()).is(Blocks.LAVA)) lavaNeighbors++;
                if (level.getBlockState(pos.below()).is(Blocks.LAVA)) lavaNeighbors += 2;

                boolean rainingOnIt = level.isRainingAt(pos.above());
                double coolChance = rainingOnIt ? 0.35 : (lavaNeighbors <= 2 ? 0.06 : 0.0);
                if (coolChance > 0.0 && rng.nextDouble() < coolChance) {
                    var chem = AtmosphericOzoneAndMechanicsEngine.evaluateSilicateMagmaChemistry(
                        0.50, 0.20, 0.01, 1_100.0, rainingOnIt ? 25.0 : 0.5
                    );
                    BlockState cooled = "OBSIDIAN".equals(chem.getSolidifiedRockType())
                        ? Blocks.OBSIDIAN.defaultBlockState()
                        : Blocks.BASALT.defaultBlockState();
                    level.setBlockAndUpdate(pos, cooled);
                    level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.4F, 1.2F);
                    level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 4, 0.3, 0.2, 0.3, 0.02);
                }
            }
        }
    }
}
