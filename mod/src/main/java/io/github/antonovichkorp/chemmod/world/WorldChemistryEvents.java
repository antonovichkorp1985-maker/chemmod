package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.content.SubstanceContents;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.gas.ConfinedDetonationProfile;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasExplosionEngine;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine;
import io.github.antonovichkorp.chemmod.core.gas.IsoProcessType;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.core.physics.EddyCurrentAndElectricalBreakdownEngine;
import io.github.antonovichkorp.chemmod.core.physics.ElectricalBreakdownResult;
import io.github.antonovichkorp.chemmod.core.physics.FlameTestProfile;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.network.ChemicalReactionEffectPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;

/**
 * Live world chemistry interactions (Periodic Law in-world):
 * 1) Dropping reactive elements/substances (e.g. Na, K, Li, Rb, Cs, Ca, Ba, F2, CaO) into water
 *    triggers live exothermic reactions, H2 gas release into WorldGasField, and scaled explosions.
 * 2) Igniting flammable gas clouds (e.g. H2 + O2) with flint & steel, fire, torch, or lava triggers
 *    atom-balanced GasExplosionEngine detonations (2 H2 + O2 -> 2 H2O) right in the world.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class WorldChemistryEvents {
    private WorldChemistryEvents() {}

    /**
     * Evaluates dropped ChemMod substance vials entering liquid water (e.g. throwing [Na] or [K] into water).
     */
    @SubscribeEvent
    public static void onItemEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity itemEntity)) return;
        if (!(itemEntity.level() instanceof ServerLevel level)) return;
        if (itemEntity.tickCount % 2 != 0) return;

        ItemStack stack = itemEntity.getItem();
        if (!stack.is(ChemItems.SUBSTANCE_VIAL.get())) return;
        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return;

        double moles = (contents.micromoles() / 1_000_000.0) * stack.getCount();
        String formula = contents.molecule().formula();

        // Phosphorus allotrope physics (strictly from molecular graph ring strain!):
        //  - White phosphorus (strained P4 tetrahedron, 4 P atoms & 6 P-P bonds, or elemental P sample): pyrophoric in air -> P4O10↑!
        //  - Red/black polymeric phosphorus (chain/unstrained, no 3-membered ring strain): air-stable unless ignited near fire/lava!
        boolean isWhiteP = formula.equals("P4") && contents.molecule().getGraph().getBonds().size() >= 6;
        boolean isElementalP = formula.equals("P");
        boolean nearHeat = hasIgnitionSourceNearby(level, itemEntity.blockPosition());
        if (!itemEntity.isInWater() && (isWhiteP || isElementalP || (formula.startsWith("P") && nearHeat)) && itemEntity.tickCount >= 10) {
            BlockPos pos = itemEntity.blockPosition();
            WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
            Molecule p4o10 = Molecule.Companion.fromSMILESlike("O=P12OP3(=O)OP(=O)(O1)OP(=O)(O2)O3");
            gas.releaseMolecules(pos, Map.of(p4o10, Math.max(0.5, moles * 0.75)));
            if (level.getBlockState(pos).isAir()) {
                level.setBlockAndUpdate(pos, Blocks.FIRE.defaultBlockState());
            }
            level.playSound(null, pos, SoundEvents.BLAZE_SHOOT, SoundSource.BLOCKS, 1.0F, 1.3F);
            level.sendParticles(ParticleTypes.FLASH, itemEntity.getX(), itemEntity.getY() + 0.2, itemEntity.getZ(), 1, 0, 0, 0, 0);
            FundamentalScienceLogger.log("PYROPHORIC", String.format(java.util.Locale.ROOT,
                "4 P + 5 O2 -> P4O10↑ (%.2f mol dense white smoke) at (%d,%d,%d)",
                moles, pos.getX(), pos.getY(), pos.getZ()));
            itemEntity.discard();
            return;
        }

        // Live Atomic Emission Flame Test: throwing any metal/boron salt vial into fire, campfire, or lava
        // thermally excites valence electrons -> vivid colored flame plume (Li red, Na yellow, K lilac, Ba green, Cu teal, etc.)!
        if (!itemEntity.isInWater() && (itemEntity.isOnFire() || nearHeat)) {
            FlameTestProfile flame = LuminescenceEngine.evaluateFlameTest(contents.molecule());
            if (flame != null) {
                emitColoredFlamePlume(level, itemEntity.getX(), itemEntity.getY() + 0.15, itemEntity.getZ(), flame, formula);
                if (itemEntity.tickCount >= 40) {
                    itemEntity.discard();
                }
                return;
            }
        }

        if (!itemEntity.isInWater()) return;
        LiveInorganicReaction outcome = PeriodicInorganicEngine.reactWithWater(contents.molecule(), moles, 298.15);
        if (outcome == null) return;

        executeLiveWaterReaction(level, itemEntity.blockPosition(), itemEntity.getX(), itemEntity.getY(), itemEntity.getZ(), outcome);
        itemEntity.discard();
    }

    /**
     * Clicking Flint & Steel or Fire Charge immediately attempts to ignite any flammable gas cloud at the target.
     */
    @SubscribeEvent
    public static void onIgniteUse(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ItemStack stack = event.getItemStack();
        // Right-clicking fire, campfire, or lava with a substance vial performs a live Bunsen/flame test!
        if (stack.is(ChemItems.SUBSTANCE_VIAL.get())) {
            BlockState clicked = level.getBlockState(event.getPos());
            BlockPos above = event.getPos().above();
            boolean isFlameSource = clicked.is(Blocks.FIRE) || clicked.is(Blocks.SOUL_FIRE)
                || clicked.is(Blocks.CAMPFIRE) || clicked.is(Blocks.SOUL_CAMPFIRE)
                || clicked.is(Blocks.LAVA) || level.getBlockState(above).is(Blocks.FIRE);
            if (isFlameSource) {
                SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
                if (contents != null) {
                    FlameTestProfile flame = LuminescenceEngine.evaluateFlameTest(contents.molecule());
                    if (flame != null) {
                        BlockPos pos = event.getPos();
                        emitColoredFlamePlume(level, pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5, flame, contents.molecule().formula());
                        event.getEntity().displayClientMessage(
                            net.minecraft.network.chat.Component.literal(String.format(
                                java.util.Locale.ROOT,
                                "Flame test [%s]: %s — %s (%.1f nm, %.2f eV)",
                                contents.molecule().formula(), flame.getEmittingElementSymbol(),
                                flame.getColorName(), flame.getWavelengthNm(), flame.getPhotonEnergyEv()
                            )),
                            true
                        );
                        event.setCanceled(true);
                        return;
                    }
                }
            }
        }
        if (!stack.is(Items.FLINT_AND_STEEL) && !stack.is(Items.FIRE_CHARGE)) return;
        BlockPos target = event.getPos().relative(event.getFace() != null ? event.getFace() : net.minecraft.core.Direction.UP);
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        checkAndExplodeCell(level, gas, target);
    }

    private static void emitColoredFlamePlume(ServerLevel level, double x, double y, double z, FlameTestProfile flame, String formula) {
        int rgb = flame.getFlameRgb();
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        DustParticleOptions coloredFlame = new DustParticleOptions(new Vector3f(r, g, b), 1.6F);
        level.sendParticles(coloredFlame, x, y + 0.35, z, 24, 0.14, 0.45, 0.14, 0.02);
        level.sendParticles(ParticleTypes.SMOKE, x, y + 0.65, z, 4, 0.10, 0.25, 0.10, 0.01);
        level.playSound(null, BlockPos.containing(x, y, z), SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 0.5F, 1.4F);
        FundamentalScienceLogger.log("FLAME_TEST", String.format(java.util.Locale.ROOT,
            "%s -> %s emission: %s (%.1f nm, %.2f eV) at (%.1f,%.1f,%.1f)",
            formula, flame.getEmittingElementSymbol(), flame.getColorName(), flame.getWavelengthNm(), flame.getPhotonEnergyEv(), x, y, z));
    }

    /** Executes a Periodic Law water reaction live in the world at (x, y, z). */
    public static void executeLiveWaterReaction(
        ServerLevel level,
        BlockPos pos,
        double x,
        double y,
        double z,
        LiveInorganicReaction outcome
    ) {
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        if (!outcome.getReleasedGases().isEmpty()) {
            gas.releaseMolecules(pos, outcome.getReleasedGases());
        }
        FundamentalScienceLogger.log("WATER_RXN", String.format(java.util.Locale.ROOT,
            "%s | ΔH=-%.0f kJ/mol | blast=%.2f | pos=(%d,%d,%d)",
            outcome.getEquation(), outcome.getHeatKilojoulesPerMole(), outcome.getExplosionPower(),
            pos.getX(), pos.getY(), pos.getZ()));

        int spectralRgb = PeriodicLaw.flameEmissionRgb(outcome.getPrimaryElementZ());
        ChemicalReactionEffectPayload.EffectKind effectKind = switch (outcome.getReactionClass()) {
            case "fluorine_water_oxidation" -> ChemicalReactionEffectPayload.EffectKind.HALOGEN_CORROSIVE_FLAME;
            case "basic_oxide_slaking" -> ChemicalReactionEffectPayload.EffectKind.THERMAL_EFFERVESCENCE;
            default -> ChemicalReactionEffectPayload.EffectKind.ALKALI_WATER_SPLASH;
        };
        int secondaryRgb = effectKind == ChemicalReactionEffectPayload.EffectKind.HALOGEN_CORROSIVE_FLAME
            ? 0xA3E635
            : 0xF1F5F9;
        float visualIntensity = Math.max(0.8F, outcome.getExplosionPower() > 0.0F ? outcome.getExplosionPower() : 1.0F);
        double surfaceY = findWaterSurfaceY(level, pos, y);
        PacketDistributor.sendToPlayersNear(
            level, null, x, surfaceY, z, 64.0,
            new ChemicalReactionEffectPayload(effectKind, x, surfaceY + 0.15, z, visualIntensity, spectralRgb, secondaryRgb)
        );

        if (outcome.getExplosionPower() > 0.0F) {
            level.explode(
                null, null, null,
                x, surfaceY + 0.2, z,
                outcome.getExplosionPower(),
                outcome.getAutoIgnitesGas(),
                Level.ExplosionInteraction.TNT,
                ParticleTypes.CLOUD,
                ParticleTypes.FLASH,
                Holder.direct(SoundEvents.FIREWORK_ROCKET_BLAST)
            );
        }
        // Flying incandescent molten metal droplets ignite nearby flammable blocks (wood, leaves, wool, grass)!
        if (outcome.getAutoIgnitesGas()) {
            igniteFlammableLandingSites(level, pos, Math.max(2, (int) Math.ceil(outcome.getExplosionPower() + 1.5)));
        }
    }

    /** Walks upward from a potentially submerged reaction block to find the top water surface Y. */
    private static double findWaterSurfaceY(ServerLevel level, BlockPos pos, double fallbackY) {
        BlockPos cursor = pos;
        for (int i = 0; i < 6; i++) {
            if (!level.getFluidState(cursor).isEmpty() && level.getFluidState(cursor.above()).isEmpty()) {
                return Math.max(fallbackY, cursor.getY() + 0.92);
            }
            if (level.getFluidState(cursor.above()).isEmpty()) break;
            cursor = cursor.above();
        }
        return fallbackY;
    }

    private static void igniteFlammableLandingSites(ServerLevel level, BlockPos center, int radius) {
        var rng = level.random;
        int droplets = Math.min(12, 4 + radius * 2);
        for (int i = 0; i < droplets; i++) {
            int dx = rng.nextInt(radius * 2 + 1) - radius;
            int dz = rng.nextInt(radius * 2 + 1) - radius;
            if (dx == 0 && dz == 0) continue;
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos target = center.offset(dx, dy, dz);
                BlockState state = level.getBlockState(target);
                if (state.isAir() || !state.getFluidState().isEmpty()) continue;
                BlockPos above = target.above();
                if (level.getBlockState(above).isAir() && state.getFlammability(level, target, net.minecraft.core.Direction.UP) > 0) {
                    level.setBlockAndUpdate(above, Blocks.FIRE.defaultBlockState());
                }
                break;
            }
        }
    }

    /**
     * Scans occupied gas cells near players for open flame / lava / torch ignition sources and
     * detonates ignitable flammable mixtures (e.g. 2 H2 + O2 -> 2 H2O) live in the world.
     */
    public static void checkOccupiedCellsForIgnition(ServerLevel level, WorldGasField gas) {
        for (GasCell cell : gas.occupiedCells()) {
            BlockPos origin = WorldGasField.representativeBlock(cell);
            if (!level.isLoaded(origin)) continue;
            if (level.getNearestPlayer(origin.getX() + 2.0, origin.getY() + 2.0, origin.getZ() + 2.0, 48.0, false) == null) {
                continue;
            }
            BlockPos ignitionPos = findIgnitionSourceInCell(level, origin);
            if (ignitionPos != null) {
                checkAndExplodeCell(level, gas, ignitionPos);
            }
        }
    }

    /**
     * Evaluates the gas cell at [pos] via {@link GasExplosionEngine} and executes an atom-balanced
     * live detonation if a flammable gas is within LEL..UEL with oxygen.
     */
    public static boolean checkAndExplodeCell(ServerLevel level, WorldGasField gas, BlockPos pos) {
        GasCell cell = gas.cellOf(pos);
        List<GasMolecularAmount> contents = gas.molecularContentsIn(cell);
        if (contents.isEmpty()) return false;

        // First check full 4^3 cell (64 m^3), then local 1 m^3 ignition pocket around the spark
        GasExplosionEngine.CellExplosionPlan plan = GasExplosionEngine.INSTANCE.evaluateCell(
            contents, 64.0, 293.15, 101_325.0, true
        );
        if (plan == null) {
            plan = GasExplosionEngine.INSTANCE.evaluateCell(
                contents, 1.0, 293.15, 101_325.0, true
            );
        }
        if (plan == null) {
            // Pure stoichiometric pocket (e.g. H2 + O2 vented together)
            plan = GasExplosionEngine.INSTANCE.evaluateCell(
                contents, 1.0, 293.15, 101_325.0, false
            );
        }
        if (plan == null) return false;

        // Consume burned fuel & O2, release stoichiometric products (e.g. H2O steam)
        gas.field().removeMoles(cell, plan.getFuelMolecule(), plan.getFuelMolesBurned());
        Molecule o2 = Molecule.Companion.fromSMILESlike("O=O");
        double explicitO2 = gas.field().molesOf(cell, o2);
        if (explicitO2 > 0.0) {
            gas.field().removeMoles(cell, o2, Math.min(explicitO2, plan.getOxygenMolesConsumed()));
        }
        for (Map.Entry<Molecule, Double> prod : plan.getProductsProduced().entrySet()) {
            if (prod.getValue() > 0.0) {
                gas.field().addMoles(cell, prod.getKey(), prod.getValue());
            }
        }

        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;
        // Measure physical confinement (0.0 = open outdoor air isobaric relief, 1.0 = sealed room isochoric spike)
        double confinement = measureConfinementFactor(level, pos);
        ConfinedDetonationProfile blast = IdealGasThermodynamicsEngine.evaluateConfinedDetonation(
            Math.max(1.8F, plan.getExplosionPower()), confinement
        );
        float power = blast.getEffectiveBlastPower();
        FundamentalScienceLogger.log("DETONATION", String.format(java.util.Locale.ROOT,
            "fuel=%s (%.2f mol) + O2 (%.2f mol) | confinement=%.2f (%s) | ΔP=%.0f kPa | power=%.2f | pos=(%d,%d,%d)",
            plan.getFuelMolecule().formula(), plan.getFuelMolesBurned(), plan.getOxygenMolesConsumed(),
            confinement, blast.getRegime().name(), blast.getPeakOverpressureKpa(), power,
            pos.getX(), pos.getY(), pos.getZ()));
        boolean isHydrogen = plan.getFuelMolecule().formula().equals("H2");
        int primaryRgb = isHydrogen ? 0xE0F7FF : 0xFDBA74;
        int secondaryRgb = isHydrogen ? 0x38BDF8 : 0xEA580C;
        ChemicalReactionEffectPayload.EffectKind effectKind = blast.getRegime() == IsoProcessType.ISOCHORIC
            ? ChemicalReactionEffectPayload.EffectKind.CONFINED_GAS_DETONATION
            : ChemicalReactionEffectPayload.EffectKind.GAS_DETONATION;
        PacketDistributor.sendToPlayersNear(
            level, null, cx, cy, cz, 64.0,
            new ChemicalReactionEffectPayload(
                effectKind,
                cx, cy, cz, power, primaryRgb, secondaryRgb
            )
        );
        level.explode(
            null, null, null,
            cx, cy, cz,
            power,
            true,
            Level.ExplosionInteraction.TNT,
            io.github.antonovichkorp.chemmod.content.ChemParticles.SHOCKWAVE_FLASH.get(),
            ParticleTypes.FLASH,
            Holder.direct(blast.getRegime() == IsoProcessType.ISOCHORIC
                ? SoundEvents.GENERIC_EXPLODE.value()
                : SoundEvents.FIREWORK_ROCKET_LARGE_BLAST)
        );
        return true;
    }

    /**
     * Live high-voltage electrical arc flash & enclosed switchgear overpressure blast (e.g. 6 kV substation fault):
     * Computes Paschen breakdown, Ayrton arc power, electrodynamic busbar force, and confined cabinet delta_P,
     * then renders a blinding blue-white plasma flash, spraying incandescent molten metal sparks, thunderous crack,
     * and scaled shockwave/fire when the conductor vaporizes or the arc is confined.
     */
    public static ElectricalBreakdownResult triggerLiveArcFlash(
        ServerLevel level,
        BlockPos pos,
        double voltageVolts,
        double faultCurrentAmps,
        double gapMeters
    ) {
        ElectricalBreakdownResult arc = EddyCurrentAndElectricalBreakdownEngine.evaluateArcAndShortCircuit(
            voltageVolts, faultCurrentAmps, gapMeters, 101_325.0, 0.15, 0.005, 0.25, 50_000.0
        );
        if (!arc.getBreakdownOccurs()) {
            return arc;
        }
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;
        double confinement = measureConfinementFactor(level, pos);
        double enclosureVolumeM3 = Math.max(0.5, 4.0 * (1.0 - 0.75 * confinement));
        double cabinetDeltaP = EddyCurrentAndElectricalBreakdownEngine.evaluateEnclosedArcPressurePa(
            arc.getArcPowerWatts(), 0.25, enclosureVolumeM3, 0.5, 1.4
        );

        // Blinding blue-white plasma arc flash + electric sparks + molten copper/steel droplets
        level.sendParticles(io.github.antonovichkorp.chemmod.content.ChemParticles.SHOCKWAVE_FLASH.get(), cx, cy, cz, 4, 0.15, 0.15, 0.15, 0.0);
        level.sendParticles(ParticleTypes.FLASH, cx, cy + 0.2, cz, 3, 0.2, 0.2, 0.2, 0.0);
        DustParticleOptions plasmaCore = new DustParticleOptions(rgbVec(0xE0F2FE), 2.4F);
        DustParticleOptions arcBlue = new DustParticleOptions(rgbVec(0x38BDF8), 2.0F);
        level.sendParticles(plasmaCore, cx, cy + 0.2, cz, 45, 0.35, 0.45, 0.35, 0.04);
        level.sendParticles(arcBlue, cx, cy + 0.3, cz, 55, 0.65, 0.65, 0.65, 0.06);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.2, cz, 80, 0.6, 0.6, 0.6, 0.45);
        level.sendParticles(ParticleTypes.LAVA, cx, cy + 0.2, cz, 35, 0.4, 0.4, 0.4, 0.35);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, cy + 0.7, cz, 18, 0.4, 0.6, 0.4, 0.04);

        level.playSound(null, pos, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.BLOCKS, 2.0F, 1.35F);
        level.playSound(null, pos, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 1.8F, 1.1F);

        if (arc.getArcFlashVaporizesConductor() || cabinetDeltaP >= 25_000.0) {
            float blastPower = (float) Math.max(1.2, Math.min(5.0, Math.log10(Math.max(10.0, arc.getArcPowerWatts() / 1_000.0)) * (0.9 + 0.8 * confinement)));
            level.explode(null, null, null, cx, cy, cz, blastPower, true, Level.ExplosionInteraction.TNT,
                io.github.antonovichkorp.chemmod.content.ChemParticles.SHOCKWAVE_FLASH.get(),
                ParticleTypes.FLASH, Holder.direct(SoundEvents.GENERIC_EXPLODE.value()));
        }

        FundamentalScienceLogger.log("ARC_FLASH", String.format(java.util.Locale.ROOT,
            "%.0f V / %.0f A arc flash: P_arc=%.1f kW, busbar=%.1f N/m, cabinet_dP=%.1f kPa (confinement=%.2f) at (%d,%d,%d)",
            voltageVolts, faultCurrentAmps, arc.getArcPowerWatts() / 1_000.0,
            arc.getBusbarElectrodynamicForceNPerM(), cabinetDeltaP / 1_000.0, confinement,
            pos.getX(), pos.getY(), pos.getZ()));
        return arc;
    }

    /** True if an open ignition source (fire, lava, torch, campfire) exists within 2 blocks of [pos]. */
    public static boolean hasIgnitionSourceNearby(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    cursor.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    if (isIgnitionBlock(level.getBlockState(cursor))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Measures geometric confinement around [pos] in [0.0, 1.0] by probing all 6 cardinal directions
     * up to 5 blocks: open air -> ~0.17 (only floor), sealed room/box -> 1.0 (isochoric overpressure).
     */
    public static double measureConfinementFactor(ServerLevel level, BlockPos pos) {
        int blockedDirections = 0;
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
            for (int dist = 1; dist <= 5; dist++) {
                BlockPos p = pos.relative(dir, dist);
                BlockState state = level.getBlockState(p);
                if (!state.isAir() && state.isSolidRender(level, p)) {
                    blockedDirections++;
                    break;
                }
            }
        }
        // Subtract 1 for typical ground floor so open outdoor ground reads 0.0, fully boxed room reads 1.0
        return Math.max(0.0, Math.min(1.0, (blockedDirections - 1) / 5.0));
    }

    private static Vector3f rgbVec(int rgb) {
        return new Vector3f(
            ((rgb >> 16) & 0xFF) / 255.0F,
            ((rgb >> 8) & 0xFF) / 255.0F,
            (rgb & 0xFF) / 255.0F
        );
    }

    private static BlockPos findIgnitionSourceInCell(ServerLevel level, BlockPos cellOrigin) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 4; dx++) {
            for (int dy = 0; dy < 4; dy++) {
                for (int dz = 0; dz < 4; dz++) {
                    cursor.set(cellOrigin.getX() + dx, cellOrigin.getY() + dy, cellOrigin.getZ() + dz);
                    if (isIgnitionBlock(level.getBlockState(cursor))) {
                        return cursor.immutable();
                    }
                }
            }
        }
        return null;
    }

    private static boolean isIgnitionBlock(BlockState state) {
        return state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE)
            || state.is(Blocks.LAVA)
            || state.is(Blocks.TORCH)
            || state.is(Blocks.WALL_TORCH)
            || state.is(Blocks.CAMPFIRE)
            || state.is(Blocks.SOUL_CAMPFIRE);
    }
}
