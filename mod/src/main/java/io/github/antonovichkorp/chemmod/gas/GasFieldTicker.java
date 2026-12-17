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

            // Live F2 / HF glass etching in the world! (SiO2 + 2 F2 -> SiF4↑ + O2↑; SiO2 + 4 HF -> SiF4↑ + 2 H2O)
            etchAdjacentGlassBlocks(level, gas, cell, origin);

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

    private static void draw(ServerLevel level, WorldGasField gas) {
        for (GasCell cell : gas.occupiedCells()) {
            Map<Molecule, Double> contentsMap = gas.molecularContentsIn(cell).stream()
                .collect(Collectors.toMap(GasMolecularAmount::getMolecule, GasMolecularAmount::getMoles));
            Integer tint = GasAppearance.INSTANCE.tintArgb(contentsMap);
            if (tint == null) {
                continue;
            }
            BlockPos corner = WorldGasField.representativeBlock(cell);
            double centreX = corner.getX() + WorldGasField.CELL_SIZE_METRES / 2.0;
            double centreY = corner.getY() + WorldGasField.CELL_SIZE_METRES / 2.0;
            double centreZ = corner.getZ() + WorldGasField.CELL_SIZE_METRES / 2.0;
            if (level.getNearestPlayer(centreX, centreY, centreZ, DRAW_RADIUS, false) == null) {
                continue;
            }
            int alpha = (tint >>> 24) & 0xFF;
            float opacity = alpha / 255.0F;
            Vector3f colour = new Vector3f(
                ((tint >> 16) & 0xFF) / 255.0F,
                ((tint >> 8) & 0xFF) / 255.0F,
                (tint & 0xFF) / 255.0F);
            level.sendParticles(
                new DustParticleOptions(colour, 0.8F + 2.2F * opacity),
                centreX, centreY, centreZ,
                Math.max(1, Math.round(PARTICLES_PER_CELL * opacity)),
                WorldGasField.CELL_SIZE_METRES / 2.0,
                WorldGasField.CELL_SIZE_METRES / 2.0,
                WorldGasField.CELL_SIZE_METRES / 2.0,
                0.0);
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

    /** Physically etches & dissolves glass blocks touched by F2 or HF gas in the world! */
    private static void etchAdjacentGlassBlocks(ServerLevel level, WorldGasField gas, GasCell cell, BlockPos origin) {
        Molecule f2 = Molecule.Companion.fromSMILESlike("FF");
        Molecule hf = Molecule.Companion.fromSMILESlike("F");
        double nF2 = gas.field().molesOf(cell, f2);
        double nHf = gas.field().molesOf(cell, hf);
        if (nF2 < 0.08 && nHf < 0.08) return;

        int etched = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 4 && etched < 2; dx++) {
            for (int dy = -1; dy <= 4 && etched < 2; dy++) {
                for (int dz = -1; dz <= 4 && etched < 2; dz++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!level.isLoaded(cursor)) continue;
                    var state = level.getBlockState(cursor);
                    if (state.isAir()) continue;
                    String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
                    if (!path.contains("glass")) continue;

                    boolean useF2 = nF2 >= 0.08;
                    double consumed = useF2 ? Math.min(nF2, 0.25) : Math.min(nHf, 0.35);
                    if (useF2) {
                        gas.field().removeMoles(cell, f2, consumed);
                        nF2 -= consumed;
                    } else {
                        gas.field().removeMoles(cell, hf, consumed);
                        nHf -= consumed;
                    }
                    // Release SiF4 gas from etched SiO2 glass!
                    gas.field().addMoles(cell, Molecule.Companion.fromSMILESlike("F[Si](F)(F)F"), consumed * 0.25);
                    level.destroyBlock(cursor, false);
                    level.playSound(null, cursor, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                        net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 1.3F);
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayersNear(
                        level, null, cursor.getX() + 0.5, cursor.getY() + 0.5, cursor.getZ() + 0.5, 32.0,
                        new io.github.antonovichkorp.chemmod.network.ChemicalReactionEffectPayload(
                            io.github.antonovichkorp.chemmod.network.ChemicalReactionEffectPayload.EffectKind.VESSEL_CORROSION,
                            cursor.getX() + 0.5, cursor.getY() + 0.5, cursor.getZ() + 0.5,
                            1.2F, 0xD9F99D, 0xE0F2FE
                        )
                    );
                    io.github.antonovichkorp.chemmod.world.FundamentalScienceLogger.log("GLASS_ETCH",
                        String.format(java.util.Locale.ROOT, "%s etched %s at (%d,%d,%d) -> SiF4↑",
                            useF2 ? "F2" : "HF", path, cursor.getX(), cursor.getY(), cursor.getZ()));
                    etched++;
                }
            }
        }
    }

    private GasFieldTicker() {
    }
}
