package io.github.antonovichkorp.chemmod.gas;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.GasAppearance;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.material.MetalOxidationTicker;
import io.github.antonovichkorp.chemmod.radiation.EntityRadiationDose;
import io.github.antonovichkorp.chemmod.radiation.WorldRadiationField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * Advances the world gas field on the server and shows it.
 *
 * <p>The plan diffuses every N ticks rather than every tick, so one step covers a whole second of
 * simulated time; the solver takes real seconds, so the step length is a physical quantity and not
 * a per-tick fudge. Clients never advance the field - they read what the server saved.
 *
 * <p>The cloud is drawn from its own composition, per ADR-0004 decision 7: the tint comes from the
 * species actually in the cell and its opacity from how much of the volume is coloured. A colourless
 * gas is drawn as nothing at all, because inventing a hue for hydrogen would be a lie about what is
 * in the room.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class GasFieldTicker {
    /** One field step per second of game time. */
    public static final int TICKS_PER_STEP = 20;

    /** Only draw cells this close to a player; the field itself is world-wide. */
    private static final double DRAW_RADIUS = 32.0;
    private static final int PARTICLES_PER_CELL = 14;

    private static final MetalOxidationTicker OXIDATION_TICKER = new MetalOxidationTicker();

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        Level level = event.getLevel();
        if (level.isClientSide() || level.getGameTime() % TICKS_PER_STEP != 0) {
            return;
        }
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        if (level instanceof ServerLevel server && server.players().isEmpty() && gas.occupiedCells().isEmpty()) {
            return;
        }
        WorldRadiationField radiation = level.getData(ChemAttachments.RADIATION_FIELD.get());
        double stepSeconds = TICKS_PER_STEP / 20.0;
        radiation.advanceRadon(level, gas, stepSeconds);
        gas.advance(level, stepSeconds);
        if (level instanceof ServerLevel server) {
            advectWithWindAndBuoyancy(server, gas);
            io.github.antonovichkorp.chemmod.world.WorldChemistryEvents.checkOccupiedCellsForIgnition(server, gas);
            applyPlayerExposure(server, gas, radiation, stepSeconds);
            draw(server, gas);
            OXIDATION_TICKER.tick(server, gas);
        }
    }

    /**
     * Real atmospheric aerodynamics & buoyancy on the gas field:
     *  - Outdoor cells advect downwind (stronger in rain/thunderstorms & at altitude) and slowly dilute into air.
     *  - Buoyancy shifts light gases (M < 28.97 g/mol, e.g. H2, CH4, He) upward and heavy gases (Cl2, NO2, Br2, CO2) downward.
     */
    private static void advectWithWindAndBuoyancy(ServerLevel level, WorldGasField gas) {
        if (level.players().isEmpty()) return;
        var occupied = java.util.List.copyOf(gas.occupiedCells());
        if (occupied.isEmpty()) return;

        // Default wind vector from PMWeather when installed, else atmospheric breeze
        double angle = (level.getGameTime() / 2400.0) % (Math.PI * 2.0);
        double fallbackSpeed = level.isThundering() ? 0.65 : (level.isRaining() ? 0.42 : 0.24);

        for (GasCell cell : occupied) {
            BlockPos origin = WorldGasField.representativeBlock(cell);
            var contents = gas.molecularContentsIn(cell);
            if (contents.isEmpty()) continue;

            // CRITICAL: Never touch unloaded chunks (prevents synchronous chunk-load TPS freezes!)
            // Also dissipate cells that drifted far from all players or reached sky/bedrock limits.
            boolean outOfBounds = !level.isLoaded(origin)
                || origin.getY() >= level.getMaxBuildHeight() - 8
                || origin.getY() <= level.getMinBuildHeight() + 4
                || level.getNearestPlayer(origin.getX() + 2.0, origin.getY() + 2.0, origin.getZ() + 2.0, 96.0, false) == null;
            if (outOfBounds) {
                for (GasMolecularAmount entry : contents) {
                    gas.field().removeMoles(cell, entry.getMolecule(), entry.getMoles());
                }
                continue;
            }
            boolean outdoors = level.canSeeSky(origin.above(2));

            // Hygroscopic P4O10 dehydration in moist air / near water (P4O10 + 6 H2O -> 4 H3PO4 + hiss!)
            dehydrateWithP4O10(level, gas, cell, origin);

            // Generalized first-principles World Gas <-> Solid Block chemistry (glass, metals incl. Al/Fe/Cu, carbonates, organics)
            io.github.antonovichkorp.chemmod.world.WorldGasBlockChemistry.tickCellBlockChemistry(level, gas, cell, origin);

            // Live UV sunlight photochemistry (generalized: ANY alkane + Cl2/Br2/F2!)
            double uv = io.github.antonovichkorp.chemmod.integration.SolarIrradianceAdapter.uvTransmissionFraction(level, origin.above(2));
            if (contents.size() >= 2) {
                Molecule halogen = null;
                Molecule alkane = null;
                for (GasMolecularAmount amt : contents) {
                    String f = amt.getMolecule().formula();
                    if (f.equals("F2") || f.equals("Cl2") || f.equals("Br2")) halogen = amt.getMolecule();
                    else if (isAlkaneMolecule(amt.getMolecule())) alkane = amt.getMolecule();
                }
                if (halogen != null && alkane != null && (halogen.formula().equals("F2") || uv > 0.05)) {
                    double nHal = gas.field().molesOf(cell, halogen);
                    double nAlk = gas.field().molesOf(cell, alkane);
                    double reacted = Math.min(nHal, nAlk) * (halogen.formula().equals("F2") ? 0.65 : 0.30);
                    if (reacted > 1.0e-4) {
                        String halSym = halogen.getGraph().getAtoms().get(0).getElement().getSymbol();
                        String haloAlkaneSmiles = alkane.structuralWitness() + halSym;
                        Molecule haloAlkane = runCatchingMolecule(haloAlkaneSmiles, alkane);
                        Molecule hx = Molecule.Companion.fromSMILESlike(halSym);
                        gas.field().removeMoles(cell, alkane, reacted);
                        gas.field().removeMoles(cell, halogen, reacted);
                        gas.field().addMoles(cell, haloAlkane, reacted);
                        gas.field().addMoles(cell, hx, reacted);
                        io.github.antonovichkorp.chemmod.world.FundamentalScienceLogger.log("PHOTOCHEM",
                            String.format(java.util.Locale.ROOT, "%s + %s -> %s + %s (%.3f mol, UV=%.0f%%) at (%d,%d,%d)",
                                alkane.formula(), halogen.formula(), haloAlkane.formula(), hx.formula(),
                                reacted, uv * 100.0, origin.getX(), origin.getY(), origin.getZ()));
                    }
                }
            }

            // Query real PMWeather wind vector at this cell when PMWeather is loaded;
            // on calm days match Minecraft/shader cloud drift direction (-X westward)!
            net.minecraft.world.phys.Vec3 pmWind = outdoors
                ? io.github.antonovichkorp.chemmod.integration.PmWeatherWindAdapter.queryWind(level, origin)
                : null;
            int windDx;
            int windDz;
            double windSpeed;
            if (pmWind != null && (Math.abs(pmWind.x) > 0.05 || Math.abs(pmWind.z) > 0.05)) {
                double mag = Math.hypot(pmWind.x, pmWind.z);
                windDx = (int) Math.round(pmWind.x / mag);
                windDz = (int) Math.round(pmWind.z / mag);
                windSpeed = Math.min(0.75, Math.max(0.15, mag / 18.0));
            } else {
                windDx = -1; // Vanilla & shader clouds drift westward (-X)
                windDz = 0;
                windSpeed = fallbackSpeed;
            }
            if (windDx == 0 && windDz == 0) windDx = -1;

            for (GasMolecularAmount entry : contents) {
                double moles = entry.getMoles();
                if (moles < 1.0e-5) continue;
                Molecule mol = entry.getMolecule();

                // 1. Wind advection outdoors (carries the gas cloud downwind!)
                if (outdoors) {
                    if (moles < 0.005) {
                        gas.field().removeMoles(cell, mol, moles);
                        continue;
                    }
                    double advectFrac = Math.min(0.65, windSpeed);
                    double moved = moles * advectFrac;
                    GasCell downwind = new GasCell(cell.getX() + windDx, cell.getY(), cell.getZ() + windDz);
                    BlockPos downwindPos = WorldGasField.representativeBlock(downwind);
                    gas.field().removeMoles(cell, mol, moved);
                    // Only deposit downwind if chunk is loaded and not blocked by solid wall; ~22% disperses into open sky
                    if (moved * 0.78 >= 0.005
                        && level.isLoaded(downwindPos)
                        && !level.getBlockState(downwindPos).isSolidRender(level, downwindPos)) {
                        gas.field().addMoles(downwind, mol, moved * 0.78);
                    }
                    moles -= moved;
                }

                // 2. Buoyancy: compare molar mass to dry air (28.97 g/mol)
                double molarMass = mol.molarMass();
                int dy = molarMass < 25.0 ? +1 : (molarMass > 36.0 ? -1 : 0);
                if (dy != 0 && moles > 0.005) {
                    double buoyFrac = Math.min(0.35, Math.abs(28.97 - molarMass) / 60.0);
                    double shifted = moles * buoyFrac;
                    GasCell vertical = new GasCell(cell.getX(), cell.getY() + dy, cell.getZ());
                    BlockPos vPos = WorldGasField.representativeBlock(vertical);
                    if (level.isLoaded(vPos) && !level.getBlockState(vPos).isSolidRender(level, vPos)) {
                        gas.field().removeMoles(cell, mol, shifted);
                        gas.field().addMoles(vertical, mol, shifted);
                    }
                }
            }
        }
    }

    /**
     * Returns the oxidation ticker for external registration of metal blocks/machines.
     */
    public static MetalOxidationTicker getOxidationTicker() {
        return OXIDATION_TICKER;
    }

    private static void applyPlayerExposure(
        ServerLevel level,
        WorldGasField gas,
        WorldRadiationField radiation,
        double stepSeconds
    ) {
        for (ServerPlayer player : level.players()) {
            GasExposureEffects.applyExposure(player, gas, player.blockPosition());
            EntityRadiationDose dose = player.getData(ChemAttachments.RADIATION_DOSE.get());
            dose.applyExposure(player, radiation, gas, stepSeconds);
        }
    }

    public static void draw(ServerLevel level, WorldGasField gas) {
        if (level.players().isEmpty()) return;
        for (ServerPlayer player : level.players()) {
            java.util.List<io.github.antonovichkorp.chemmod.network.GasCloudSyncPayload.GasCloudEntry> visible = new java.util.ArrayList<>();
            for (GasCell cell : gas.occupiedCells()) {
                Map<Molecule, Double> contentsMap = gas.molecularContentsIn(cell).stream()
                    .collect(Collectors.toMap(GasMolecularAmount::getMolecule, GasMolecularAmount::getMoles));
                Integer tint = GasAppearance.INSTANCE.tintArgb(contentsMap);
                if (tint == null) {
                    tint = volumetricMistTint(contentsMap);
                }
                if (tint == null) continue;
                BlockPos corner = WorldGasField.representativeBlock(cell);
                double centreX = corner.getX() + WorldGasField.CELL_SIZE_METRES / 2.0;
                double centreY = corner.getY() + WorldGasField.CELL_SIZE_METRES / 2.0;
                double centreZ = corner.getZ() + WorldGasField.CELL_SIZE_METRES / 2.0;
                if (player.distanceToSqr(centreX, centreY, centreZ) > (DRAW_RADIUS + 12.0) * (DRAW_RADIUS + 12.0)) {
                    continue;
                }
                int alpha = (tint >>> 24) & 0xFF;
                float opacity = Math.max(0.18F, alpha / 255.0F);
                visible.add(new io.github.antonovichkorp.chemmod.network.GasCloudSyncPayload.GasCloudEntry(
                    (float) centreX, (float) centreY, (float) centreZ, tint, 1.45F + 1.05F * opacity
                ));
            }
            // Keep the 56 nearest visible cells for zero GPU overdraw lag
            if (visible.size() > 56) {
                visible.sort(java.util.Comparator.comparingDouble(e -> player.distanceToSqr(e.x(), e.y(), e.z())));
                visible = new java.util.ArrayList<>(visible.subList(0, 56));
            }
            net.minecraft.world.phys.Vec3 wind = io.github.antonovichkorp.chemmod.integration.PmWeatherWindAdapter
                .queryWind(level, player.blockPosition());
            float wx = (wind != null && Double.isFinite(wind.x)) ? (float) Math.max(-2.0, Math.min(2.0, wind.x * 0.08)) : -0.25F;
            float wz = (wind != null && Double.isFinite(wind.z)) ? (float) Math.max(-2.0, Math.min(2.0, wind.z * 0.08)) : 0.0F;
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, new io.github.antonovichkorp.chemmod.network.GasCloudSyncPayload(visible, wx, wz)
            );
        }
    }

    private static boolean isAlkaneMolecule(Molecule mol) {
        var atoms = mol.getGraph().getAtoms();
        if (atoms.isEmpty()) return false;
        boolean hasC = false;
        for (var a : atoms) {
            String s = a.getElement().getSymbol();
            if (s.equals("C")) hasC = true;
            else if (!s.equals("H")) return false;
        }
        return hasC && mol.getGraph().getBonds().stream().allMatch(b -> b.getOrder() == io.github.antonovichkorp.chemmod.core.model.BondOrder.SINGLE);
    }

    private static Molecule runCatchingMolecule(String smiles, Molecule fallback) {
        try {
            Molecule m = Molecule.Companion.fromSMILESlike(smiles);
            if (m.validate().isEmpty()) return m;
        } catch (Throwable ignored) {}
        return fallback;
    }

    /** Volumetric cloud/mist tint for ALL colored & fuming gases via PrecipitateAndGasColorModel (NO2, F2, Cl2, Br2, I2, O3, P4O10, etc.). */
    private static Integer volumetricMistTint(Map<Molecule, Double> contents) {
        double bestMoles = 0.0;
        Integer bestRgb = null;
        double p4o10 = 0.0;
        double faintHaze = 0.0;
        for (Map.Entry<Molecule, Double> e : contents.entrySet()) {
            Molecule mol = e.getKey();
            double m = e.getValue();
            if (m < 0.005) continue;
            String f = mol.formula();
            if (f.equals("O10P4") || f.equals("P4O10")) {
                p4o10 += m;
                continue;
            }
            Integer rgb = io.github.antonovichkorp.chemmod.core.chemistry.PrecipitateAndGasColorModel.gasPlumeRgb(mol);
            if (rgb != null && m > bestMoles) {
                bestMoles = m;
                bestRgb = rgb;
            } else if (f.equals("H3N") || f.equals("NH3") || f.equals("H2S") || f.equals("O2S") || f.equals("SO2") || f.equals("O3S") || f.equals("SO3")) {
                faintHaze += m;
            }
        }
        if (bestRgb != null) {
            int a = Math.min(230, Math.max(85, (int) (bestMoles * 220.0)));
            return (a << 24) | (bestRgb & 0xFFFFFF);
        }
        if (p4o10 >= 0.01) {
            int a = Math.min(235, Math.max(100, (int) (p4o10 * 240.0)));
            return (a << 24) | 0xF8FAFC; // Blinding dense white P4O10 smoke screen!
        }
        if (faintHaze >= 0.04) {
            int a = Math.min(145, Math.max(50, (int) (faintHaze * 130.0)));
            return (a << 24) | 0xF1F5F9; // Soft vapor haze
        }
        return null;
    }

    /** Hygroscopic P4O10 violently strips water/snow/ice from the surroundings (P4O10 + 6 H2O -> 4 H3PO4). */
    private static void dehydrateWithP4O10(ServerLevel level, WorldGasField gas, GasCell cell, BlockPos origin) {
        Molecule p4o10 = null;
        double moles = 0.0;
        for (GasMolecularAmount amt : gas.molecularContentsIn(cell)) {
            String f = amt.getMolecule().formula();
            if ((f.equals("O10P4") || f.equals("P4O10")) && amt.getMoles() >= 0.05) {
                p4o10 = amt.getMolecule();
                moles = amt.getMoles();
                break;
            }
        }
        if (p4o10 == null) return;

        int dried = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 4 && dried < 2 && moles >= 0.05; dx++) {
            for (int dy = -1; dy <= 4 && dried < 2 && moles >= 0.05; dy++) {
                for (int dz = -1; dz <= 4 && dried < 2 && moles >= 0.05; dz++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!level.isLoaded(cursor)) continue;
                    var state = level.getBlockState(cursor);
                    if (state.is(net.minecraft.world.level.block.Blocks.WATER)
                        || state.is(net.minecraft.world.level.block.Blocks.SNOW)
                        || state.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK)
                        || state.is(net.minecraft.world.level.block.Blocks.ICE)) {
                        double used = Math.min(moles, 0.25);
                        gas.field().removeMoles(cell, p4o10, used);
                        moles -= used;
                        level.setBlockAndUpdate(cursor, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                        level.playSound(null, cursor, net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.9F, 1.5F);
                        io.github.antonovichkorp.chemmod.world.FundamentalScienceLogger.log("P4O10_DEHYDRATE",
                            String.format(java.util.Locale.ROOT, "P4O10 + 6 H2O -> 4 H3PO4 (dried water/ice at %d,%d,%d)",
                                cursor.getX(), cursor.getY(), cursor.getZ()));
                        dried++;
                    }
                }
            }
        }
        // In rain, P4O10 rapidly hydrates with rainwater
        if (moles >= 0.05 && level.isRainingAt(origin.above(2))) {
            gas.field().removeMoles(cell, p4o10, moles * 0.35);
            level.playSound(null, origin, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.6F, 1.4F);
        }
    }

    private GasFieldTicker() {
    }
}
