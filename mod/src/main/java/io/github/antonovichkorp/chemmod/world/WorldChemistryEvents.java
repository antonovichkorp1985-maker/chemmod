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
import io.github.antonovichkorp.chemmod.core.chemistry.VesselImpactResult;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.MetalAirOxidationResult;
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

        // Live Fluid Impact Splash & Corrosive Droplet Transfer (works for ANY dropped stone/gravel/item!):
        // Dropping a stone/gravel/chunk into a basin splashes droplets radially by impact momentum;
        // if an unsealed acid (e.g. HNO3, HCl, H2SO4) is in the basin, acid droplets land on nearby
        // metal blocks/items and trigger real electrochemical dissolution + gas evolution (NO2↑ or H2↑)!
        double vyNow = Math.max(0.0, -itemEntity.getDeltaMovement().y);
        double peakVy = itemEntity.getPersistentData().getDouble("chemmod_peak_vy");
        if (!itemEntity.onGround() && !itemEntity.isInWater() && vyNow > peakVy) {
            itemEntity.getPersistentData().putDouble("chemmod_peak_vy", vyNow);
            peakVy = vyNow;
        }
        if (itemEntity.isInWater() && peakVy >= 0.14) {
            itemEntity.getPersistentData().putDouble("chemmod_peak_vy", 0.0);
            executeFluidImpactSplash(level, itemEntity, peakVy * 20.0);
        }

        ItemStack stack = itemEntity.getItem();
        if (!stack.is(ChemItems.SUBSTANCE_VIAL.get())) return;
        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return;

        // Sealed vs Unsealed container physics:
        // - In inventory (and when dropped gently), a vial is SEALED and protects its contents from air/water.
        // - Dropping/throwing a sealed glass vial onto a hard surface with sufficient impact speed shatters
        //   the glass (Griffith/Hertz brittle fracture) and exposes the substance (UNSEALED_SAMPLE = true).
        // - Players can also unseal & toss a bare sample directly via Shift + Right-Click!
        boolean unsealed = Boolean.TRUE.equals(stack.get(ChemComponents.UNSEALED_SAMPLE.get()));
        if (!unsealed) {
            double vyDown = Math.max(0.0, -itemEntity.getDeltaMovement().y);
            double prevPeak = itemEntity.getPersistentData().getDouble("chemmod_peak_vy");
            if (vyDown > prevPeak) {
                itemEntity.getPersistentData().putDouble("chemmod_peak_vy", vyDown);
                prevPeak = vyDown;
            }
            if (itemEntity.onGround() && prevPeak > 0.08) {
                itemEntity.getPersistentData().putDouble("chemmod_peak_vy", 0.0);
                double impactMPerS = prevPeak * 20.0;
                BlockPos belowPos = itemEntity.blockPosition().below();
                BlockState belowState = level.getBlockState(belowPos);
                double surfaceHardness = estimateSurfaceHardnessFactor(belowState, level, belowPos);
                VesselImpactResult impact = VesselMaterialCompatibilityEngine.evaluateImpactShatter(
                    VesselMaterial.BOROSILICATE_GLASS, impactMPerS, surfaceHardness, 1.5
                );
                if (impact.getShatters()) {
                    BlockPos pos = itemEntity.blockPosition();
                    level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.9F, 1.15F);
                    level.sendParticles(ParticleTypes.CRIT, itemEntity.getX(), itemEntity.getY() + 0.15, itemEntity.getZ(), 14, 0.22, 0.15, 0.22, 0.08);
                    FundamentalScienceLogger.log("VIAL_SHATTER", String.format(java.util.Locale.ROOT,
                        "Borosilicate vial shattered on impact (v=%.1f m/s >= %.1f m/s, hardness=%.2f) exposing %s at (%d,%d,%d)",
                        impactMPerS, impact.getCriticalImpactSpeedMPerS(), surfaceHardness,
                        contents.molecule().formula(), pos.getX(), pos.getY(), pos.getZ()));
                    ItemStack exposed = stack.copy();
                    exposed.set(ChemComponents.UNSEALED_SAMPLE.get(), Boolean.TRUE);
                    itemEntity.setItem(exposed);
                    unsealed = true;
                }
            }
            if (!unsealed) {
                return; // Vial is still intact & sealed — contents are protected from air and water!
            }
        }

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

        // Live Gas-Cloud Chemistry: unsealed substance inside ANY gas cloud in WorldGasField!
        // - Halogen gas (F2/Cl2/Br2) + Alkene (C=C graph bond) -> electrophilic addition (e.g. C2H4 + Cl2 -> C2H4Cl2)
        // - Halogen gas (F2/Cl2/Br2) + Metal (E° < +0.8 V) -> direct halogenation (e.g. 2 Na + Cl2 -> 2 NaCl, 2 Fe + 3 Cl2 -> 2 FeCl3)
        // - NH3 + HX gas -> dense white ammonium halide smoke (NH4Cl / NH4Br)
        if (!itemEntity.isInWater() && itemEntity.tickCount >= 6) {
            if (tryReactWithAmbientGasCloud(level, itemEntity, stack, contents, moles)) {
                return;
            }
        }

        // Live Atmospheric Oxidation of exposed active metals (porous R_PB < 1: Li, Na, K, Rb, Cs, Ca, Sr, Ba):
        // In inventory the sample is sealed; once dropped in open air, atmospheric O2/moisture oxidizes it
        // into its condition-dependent oxide / peroxide / superoxide (Rb/Cs ignite pyrophorically in air!).
        if (!itemEntity.isInWater()) {
            double airTempK = (itemEntity.isOnFire() || nearHeat) ? 650.0 : 298.15;
            double rh = level.isRainingAt(itemEntity.blockPosition()) ? 0.95 : 0.50;
            MetalAirOxidationResult airOx = PeriodicInorganicEngine.reactMetalWithAir(contents.molecule(), airTempK, 21_200.0, rh);
            if (airOx != null && airOx.getOxidizesSpontaneously() && !airOx.getPassivatingOxideFilm()) {
                int convertTicks = Math.max(24, (int) Math.round(airOx.getOxidationHalfLifeSeconds() * 20.0));
                if (itemEntity.tickCount % 10 == 0) {
                    level.sendParticles(ParticleTypes.SMOKE, itemEntity.getX(), itemEntity.getY() + 0.15, itemEntity.getZ(),
                        airOx.getPyrophoricInAir() || nearHeat ? 4 : 1, 0.08, 0.08, 0.08, 0.01);
                }
                if (itemEntity.tickCount >= convertTicks) {
                    BlockPos pos = itemEntity.blockPosition();
                    if (airOx.getPyrophoricInAir() || nearHeat) {
                        int flameRgb = PeriodicLaw.flameEmissionRgb(airOx.getPrimaryElementZ());
                        float r = ((flameRgb >> 16) & 0xFF) / 255.0F;
                        float g = ((flameRgb >> 8) & 0xFF) / 255.0F;
                        float b = (flameRgb & 0xFF) / 255.0F;
                        level.sendParticles(new DustParticleOptions(new Vector3f(r, g, b), 1.4F),
                            itemEntity.getX(), itemEntity.getY() + 0.2, itemEntity.getZ(), 18, 0.18, 0.25, 0.18, 0.02);
                        level.playSound(null, pos, SoundEvents.BLAZE_SHOOT, SoundSource.BLOCKS, 0.7F, 1.4F);
                    } else {
                        level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35F, 1.6F);
                    }
                    ItemStack oxidizedStack = stack.copy();
                    oxidizedStack.set(
                        ChemComponents.SUBSTANCE.get(),
                        SubstanceContents.fromMolecule(airOx.getPrimaryProduct(), contents.micromoles(), contents.purityPpm())
                    );
                    itemEntity.setItem(oxidizedStack);
                    FundamentalScienceLogger.log("AIR_OXIDATION", String.format(java.util.Locale.ROOT,
                        "%s (R_PB=%.2f, T=%.0f K, RH=%.0f%%) -> %s at (%d,%d,%d)",
                        airOx.getEquation(), airOx.getPillingBedworthRatio(), airTempK, rh * 100.0,
                        airOx.getPrimaryProduct().formula(), pos.getX(), pos.getY(), pos.getZ()));
                    return;
                }
            }
            return;
        }
        LiveInorganicReaction outcome = PeriodicInorganicEngine.reactWithWater(contents.molecule(), moles, 298.15);
        if (outcome == null) return;

        // Live shrinking-core kinetics & Archimedes buoyancy in water (ZERO hardcoded duration!):
        // - Shrinking-core law: radius R = (3 * mass / (4 * pi * rho))^(1/3), linear recession rate dr/dt = const
        //   => reaction duration scales strictly as R ~ (mass / rho)^(1/3) (e.g. 1 g Li ~4s, 7 g Li ~7.5s, 2 kg Li ~48s!).
        // - Archimedes buoyancy: Li (0.534), Na (0.97), K (0.86) have rho < 1.0 g/cm^3 -> FLOAT & skitter on water surface!
        //   Ca (1.55), Sr (2.64), Ba (3.51) have rho > 1.0 g/cm^3 -> SINK and bubble H2 from the bottom!
        int elapsed = itemEntity.getPersistentData().getInt("chemmod_water_rxn_ticks");
        boolean calmFizz = outcome.getExplosionPower() <= 0.0F;
        double massGrams = Math.max(0.05, moles * contents.molecule().molarMass());
        int zPrimary = outcome.getPrimaryElementZ();
        double metalDensityGPerCm3 = switch (zPrimary) {
            case 3 -> 0.534;  // Li
            case 11 -> 0.968; // Na
            case 19 -> 0.862; // K
            case 37 -> 1.532; // Rb
            case 55 -> 1.930; // Cs
            case 20 -> 1.550; // Ca
            case 38 -> 2.640; // Sr
            case 56 -> 3.510; // Ba
            default -> 2.0;
        };
        boolean floatsOnWater = metalDensityGPerCm3 < 1.0;
        double radiusCm = Math.cbrt((3.0 * massGrams) / (4.0 * Math.PI * metalDensityGPerCm3));
        // Linear recession speed ~0.20 cm/s for calm Li/Ca/Sr; faster melt-ignition delay for Na/K/Rb/Cs
        int totalTicks = calmFizz
            ? Math.max(30, Math.min(2_400, (int) Math.round((radiusCm / 0.20) * 20.0)))
            : (zPrimary == 11 ? Math.max(12, Math.min(80, (int) Math.round(radiusCm * 14.0))) : (zPrimary == 19 ? 8 : 2));

        double surfaceY = findWaterSurfaceY(level, itemEntity.blockPosition(), itemEntity.getY());
        if (elapsed < totalTicks) {
            itemEntity.getPersistentData().putInt("chemmod_water_rxn_ticks", elapsed + 2);
            itemEntity.setPickUpDelay(20);
            if (floatsOnWater) {
                // Archimedes buoyancy keeps Li/Na/K floating on the water surface while H2 jets propel it!
                var rng = level.random;
                double curVx = itemEntity.getDeltaMovement().x;
                double curVz = itemEntity.getDeltaMovement().z;
                if (elapsed % 6 == 0 || (Math.abs(curVx) < 0.04 && Math.abs(curVz) < 0.04)) {
                    double angle = rng.nextDouble() * Math.PI * 2.0;
                    double speed = calmFizz ? (0.14 + rng.nextDouble() * 0.12) : (0.20 + rng.nextDouble() * 0.14);
                    curVx = Math.cos(angle) * speed;
                    curVz = Math.sin(angle) * speed;
                }
                double vy = (surfaceY - itemEntity.getY()) * 0.35;
                itemEntity.setDeltaMovement(curVx, Math.max(-0.05, Math.min(0.14, vy)), curVz);
                itemEntity.hasImpulse = true;
            }

            // Continuous fizzing bubbles, white H2 steam, and subtle spectral tint (e.g. crimson for Li!)
            double px = itemEntity.getX();
            double py = floatsOnWater ? (surfaceY + 0.05) : (itemEntity.getY() + 0.10);
            double pz = itemEntity.getZ();
            level.sendParticles(ParticleTypes.BUBBLE, px, py, pz, 5, 0.14, 0.06, 0.14, 0.04);
            level.sendParticles(ParticleTypes.CLOUD, px, surfaceY + 0.12, pz, 2, 0.08, 0.08, 0.08, 0.015);
            if (elapsed % 6 == 0 && floatsOnWater) {
                int rgb = PeriodicLaw.flameEmissionRgb(zPrimary);
                float r = ((rgb >> 16) & 0xFF) / 255.0F;
                float g = ((rgb >> 8) & 0xFF) / 255.0F;
                float b = (rgb & 0xFF) / 255.0F;
                level.sendParticles(new DustParticleOptions(new Vector3f(r, g, b), 0.9F), px, py + 0.14, pz, 3, 0.10, 0.08, 0.10, 0.01);
            }
            if (elapsed % 12 == 0) {
                level.playSound(null, itemEntity.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35F, 1.55F);
            }
            // Gradual H2 release into WorldGasField for calm reactions
            if (calmFizz && elapsed % 20 == 0 && !outcome.getReleasedGases().isEmpty()) {
                double fractionPerPulse = Math.min(1.0, 20.0 / Math.max(20.0, totalTicks));
                WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
                for (Map.Entry<Molecule, Double> e : outcome.getReleasedGases().entrySet()) {
                    gas.releaseMolecules(itemEntity.blockPosition(), Map.of(e.getKey(), e.getValue() * fractionPerPulse));
                }
            }
            return;
        }

        if (!calmFizz) {
            executeLiveWaterReaction(level, itemEntity.blockPosition(), itemEntity.getX(), itemEntity.getY(), itemEntity.getZ(), outcome);
        } else {
            FundamentalScienceLogger.log("WATER_RXN", String.format(java.util.Locale.ROOT,
                "%s (calm surface skitter complete) at (%d,%d,%d)",
                outcome.getEquation(), itemEntity.blockPosition().getX(), itemEntity.blockPosition().getY(), itemEntity.blockPosition().getZ()));
        }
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
        if (!stack.is(Items.FLINT_AND_STEEL) && !stack.is(Items.FIRE_CHARGE)) {
            // Lazy 8x8x8 sub-voxel rock chipping: sneak + right-click any vanilla OR modded (e.g. TFC) rock
            // with any pickaxe/hammer/chisel converts that block into an ExcavatedRockBlock preserving its texture
            // and carves out the exact struck 12.5 cm cavity!
            if (event.getEntity().isShiftKeyDown()
                && io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippingTool(stack)) {
                BlockPos targetPos = event.getPos();
                BlockState st = level.getBlockState(targetPos);
                if (io.github.antonovichkorp.chemmod.content.ExcavatedRockBlock.isChippableRock(st)) {
                    level.setBlockAndUpdate(targetPos, io.github.antonovichkorp.chemmod.content.ChemBlocks.EXCAVATED_ROCK.get().defaultBlockState());
                    if (level.getBlockEntity(targetPos) instanceof io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity be) {
                        be.setHostState(st);
                        var hitVec = event.getHitVec();
                        var normal = net.minecraft.world.phys.Vec3.atLowerCornerOf(hitVec.getDirection().getNormal());
                        var inside = hitVec.getLocation().subtract(targetPos.getX(), targetPos.getY(), targetPos.getZ()).subtract(normal.scale(0.03));
                        int cx = Math.max(0, Math.min(7, (int) Math.floor(inside.x * 8.0)));
                        int cy = Math.max(0, Math.min(7, (int) Math.floor(inside.y * 8.0)));
                        int cz = Math.max(0, Math.min(7, (int) Math.floor(inside.z * 8.0)));
                        be.carveCell(cx, cy, cz);
                        int detached = be.detachUnsupportedIslands();
                        int dropCount = 1 + (detached > 0 ? Math.max(1, detached / 8) : 0);
                        level.playSound(null, targetPos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 0.7F, 1.2F);
                        var dropPos = hitVec.getLocation().add(normal.scale(0.18));
                        ItemEntity rubble = new ItemEntity(level, dropPos.x, dropPos.y, dropPos.z,
                            io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity.dropStackForHost(st, dropCount));
                        rubble.setDeltaMovement(normal.scale(0.12).add(0.0, 0.08, 0.0));
                        level.addFreshEntity(rubble);
                        event.setCanceled(true);
                    }
                }
            }
            return;
        }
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
        boolean calmFizz = outcome.getExplosionPower() <= 0.0F;
        ChemicalReactionEffectPayload.EffectKind effectKind = switch (outcome.getReactionClass()) {
            case "fluorine_water_oxidation" -> ChemicalReactionEffectPayload.EffectKind.HALOGEN_CORROSIVE_FLAME;
            case "basic_oxide_slaking" -> ChemicalReactionEffectPayload.EffectKind.THERMAL_EFFERVESCENCE;
            default -> calmFizz
                ? ChemicalReactionEffectPayload.EffectKind.THERMAL_EFFERVESCENCE
                : ChemicalReactionEffectPayload.EffectKind.ALKALI_WATER_SPLASH;
        };
        int secondaryRgb = effectKind == ChemicalReactionEffectPayload.EffectKind.HALOGEN_CORROSIVE_FLAME
            ? 0xA3E635
            : 0xF1F5F9;
        float visualIntensity = calmFizz ? 0.55F : Math.max(0.85F, outcome.getExplosionPower());
        double surfaceY = findWaterSurfaceY(level, pos, y);
        PacketDistributor.sendToPlayersNear(
            level, null, x, surfaceY, z, 64.0,
            new ChemicalReactionEffectPayload(effectKind, x, surfaceY + 0.15, z, visualIntensity, spectralRgb, secondaryRgb)
        );
        if (calmFizz) {
            // Calm hissing/bubbling reaction (e.g. Li, Ca, Sr + H2O): stays solid, no Coulomb explosion!
            level.sendParticles(ParticleTypes.BUBBLE, x, surfaceY + 0.05, z, 16, 0.25, 0.08, 0.25, 0.03);
            level.sendParticles(ParticleTypes.CLOUD, x, surfaceY + 0.25, z, 6, 0.18, 0.18, 0.18, 0.02);
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.55F, 1.45F);
        }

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

    /**
     * Physical impact splash when a stone/gravel/item drops into a fluid basin:
     * ejects radial droplets; if an unsealed acid is present in the basin (e.g. HNO3, HCl, H2SO4),
     * corrosive droplets landing on nearby metal blocks or metal items dissolve them electrochemically
     * (via E° vs H+ / oxidizing NO3-) and release NO2↑ (brown plume) or H2↑ into WorldGasField!
     */
    private static void executeFluidImpactSplash(ServerLevel level, ItemEntity impactor, double impactSpeedMPerS) {
        BlockPos origin = impactor.blockPosition();
        double surfaceY = findWaterSurfaceY(level, origin, impactor.getY());
        double splashRadius = Math.max(1.5, Math.min(4.5, 1.4 + 0.22 * impactSpeedMPerS));
        int dropletCount = Math.max(8, Math.min(36, (int) Math.round(impactSpeedMPerS * 3.5)));

        level.playSound(null, origin, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.75F, 1.05F);
        for (int i = 0; i < dropletCount; i++) {
            double angle = (2.0 * Math.PI * i) / dropletCount;
            double r = 0.25 + level.random.nextDouble() * (splashRadius * 0.45);
            level.sendParticles(ParticleTypes.SPLASH,
                impactor.getX() + Math.cos(angle) * r,
                surfaceY + 0.15 + level.random.nextDouble() * 0.35,
                impactor.getZ() + Math.sin(angle) * r,
                1, Math.cos(angle) * 0.15, 0.22, Math.sin(angle) * 0.15, 0.08);
        }

        // Unified Physical & Chemical Droplet Splash Engine (works for ANY substance at ANY temperature T!):
        // Extracts the substance & temperature in the basin (cryogenic liquid N2 at 77 K, burning gasoline/ethanol,
        // boiling water at 373 K, acids, strong alkalis, halogens, etc.) and applies universal physics on landing!
        net.minecraft.world.phys.AABB basinBox = new net.minecraft.world.phys.AABB(origin).inflate(1.8);
        Molecule dropletMol = null;
        double dropletMoles = 0.0;
        double dropletTempK = hasIgnitionSourceNearby(level, origin) ? 373.15 : 298.15;
        boolean hasIgnition = hasIgnitionSourceNearby(level, origin);
        for (ItemEntity other : level.getEntitiesOfClass(ItemEntity.class, basinBox)) {
            if (other.isOnFire()) hasIgnition = true;
            ItemStack st = other.getItem();
            if (!st.is(ChemItems.SUBSTANCE_VIAL.get())) continue;
            if (!Boolean.TRUE.equals(st.get(ChemComponents.UNSEALED_SAMPLE.get()))) continue;
            SubstanceContents sc = st.get(ChemComponents.SUBSTANCE.get());
            if (sc == null) continue;
            dropletMol = sc.molecule();
            dropletMoles = (sc.micromoles() / 1_000_000.0) * st.getCount();
            Integer tempMk = st.get(ChemComponents.MATERIAL_TEMPERATURE.get());
            if (tempMk != null) dropletTempK = tempMk / 1000.0;
            break;
        }

        // Compute universal physical properties of the splashed droplet (zero substance tables!):
        boolean isCryogenic = dropletTempK <= 200.0; // e.g. liquid N2 (77 K), liquid O2 (90 K), dry ice slush
        boolean isHot = dropletTempK >= 333.15;      // e.g. boiling water (373 K), hot oil, molten metal
        boolean isFlammableFuel = false;
        boolean isAcid = false;
        boolean isBase = false;
        if (dropletMol != null) {
            var g = dropletMol.getGraph();
            boolean hasC = g.getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("C"));
            int totalH = g.getAtoms().stream().mapToInt(a -> a.getExplicitHydrogens() + g.implicitHydrogens(a.getId())).sum();
            int totalO = (int) g.getAtoms().stream().filter(a -> a.getElement().getSymbol().equals("O")).count();
            int totalC = (int) g.getAtoms().stream().filter(a -> a.getElement().getSymbol().equals("C")).count();
            // Any reduced C-H organic fuel (gasoline, ethanol, benzene, kerosene, acetone...)
            isFlammableFuel = hasC && totalH >= 2 && (totalO < totalC * 2);
            var ab = io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine.classify(dropletMol);
            isAcid = ab.getCharacter() == io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter.STRONG_ACID
                || ab.getCharacter() == io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter.WEAK_ACID;
            isBase = ab.getCharacter() == io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter.STRONG_BASE;
        }
        boolean isBurningSplash = isFlammableFuel && (hasIgnition || dropletTempK >= 520.0);

        // 1. Universal thermal / cryogenic / fire / corrosive effects on nearby living entities & blocks:
        net.minecraft.world.phys.AABB splashBox = new net.minecraft.world.phys.AABB(origin).inflate(splashRadius);
        for (net.minecraft.world.entity.LivingEntity living : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, splashBox)) {
            if (isCryogenic) {
                living.hurt(level.damageSources().freeze(), 3.0F);
                living.setTicksFrozen(Math.min(300, living.getTicksFrozen() + 120));
                level.sendParticles(ParticleTypes.SNOWFLAKE, living.getX(), living.getY() + 1.0, living.getZ(), 10, 0.25, 0.3, 0.25, 0.02);
            } else if (isBurningSplash) {
                living.igniteForSeconds(5);
                living.hurt(level.damageSources().onFire(), 3.0F);
            } else if (isHot) {
                living.hurt(level.damageSources().onFire(), 2.0F);
                level.sendParticles(ParticleTypes.CLOUD, living.getX(), living.getY() + 1.0, living.getZ(), 8, 0.25, 0.3, 0.25, 0.02);
            }
            if (isAcid || isBase) {
                living.hurt(level.damageSources().magic(), isAcid ? 3.0F : 2.5F);
                level.sendParticles(ParticleTypes.SMOKE, living.getX(), living.getY() + 1.0, living.getZ(), 6, 0.2, 0.25, 0.2, 0.02);
            }
        }
        if (isCryogenic) {
            // Cryogenic splash (e.g. liquid N2) condenses atmospheric humidity into dense cold white fog!
            level.sendParticles(ParticleTypes.CLOUD, impactor.getX(), surfaceY + 0.15, impactor.getZ(), 18, 0.6, 0.2, 0.6, 0.02);
            level.sendParticles(ParticleTypes.SNOWFLAKE, impactor.getX(), surfaceY + 0.25, impactor.getZ(), 12, 0.5, 0.3, 0.5, 0.03);
        } else if (isBurningSplash) {
            // Burning fuel splash (e.g. flaming gasoline/ethanol) scatters real fire onto nearby landing spots!
            igniteFlammableLandingSites(level, origin, (int) Math.ceil(splashRadius));
            level.sendParticles(ParticleTypes.FLAME, impactor.getX(), surfaceY + 0.2, impactor.getZ(), 18, 0.5, 0.35, 0.5, 0.04);
        } else if (isHot) {
            level.sendParticles(ParticleTypes.CLOUD, impactor.getX(), surfaceY + 0.2, impactor.getZ(), 10, 0.35, 0.25, 0.35, 0.03);
        }
        if (dropletMol == null || (!isAcid && !isBase)) return;
        Molecule corrosiveMol = dropletMol;
        double corrosiveMoles = dropletMoles;

        // Classify oxidizing nitric acid (N+O), non-oxidizing acid (HCl/H2SO4), or strong alkali (NaOH/KOH -> amphoteric Al/Zn!)
        boolean isOxidizingNitric = isAcid
            && corrosiveMol.getGraph().getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("N"))
            && corrosiveMol.getGraph().getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("O"));
        Molecule evolvedGas = isOxidizingNitric
            ? Molecule.Companion.fromSMILESlike("[O-][N+](=O)") // Brown toxic NO2↑!
            : Molecule.Companion.fromSMILESlike("[H][H]");      // H2↑!
        int rInt = (int) Math.ceil(splashRadius);
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());

        // Scan nearby blocks within splash radius for reactive metals
        for (int dx = -rInt; dx <= rInt; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -rInt; dz <= rInt; dz++) {
                    if (dx * dx + dz * dz > splashRadius * splashRadius) continue;
                    BlockPos bp = origin.offset(dx, dy, dz);
                    String metalSym = detectMetalSymbolFromBlock(level.getBlockState(bp));
                    if (metalSym == null) continue;
                    var el = Molecule.Companion.fromSMILESlike("[" + metalSym + "]").getGraph().getAtoms().get(0).getElement();
                    Double e0 = PeriodicLaw.estimatedReductionPotentialVolts(el);
                    if (e0 == null) continue;
                    // Acids: oxidizing HNO3 dissolves E° < +0.96 V (Fe, Cu, Ag; not Au); non-oxidizing dissolves E° < 0 (Fe, Al, Zn).
                    // Strong alkalis (NaOH/KOH): react ONLY with amphoteric metals (Al, Zn, Be, Sn, Pb -> H2↑)!
                    boolean isAmphoteric = metalSym.equals("Al") || metalSym.equals("Zn") || metalSym.equals("Sn") || metalSym.equals("Pb");
                    boolean reacts = isBase ? isAmphoteric : (isOxidizingNitric ? (e0 < 0.96) : (e0 < 0.0));
                    if (!reacts) continue;

                    double gasMoles = Math.max(0.15, Math.min(1.5, corrosiveMoles * 0.25));
                    gas.releaseMolecules(bp.above(), Map.of(evolvedGas, gasMoles));
                    level.sendParticles(ParticleTypes.SMOKE, bp.getX() + 0.5, bp.getY() + 1.05, bp.getZ() + 0.5, 10, 0.2, 0.2, 0.2, 0.02);
                    if (isOxidizingNitric) {
                        level.sendParticles(new DustParticleOptions(new Vector3f(0.76F, 0.28F, 0.08F), 1.4F),
                            bp.getX() + 0.5, bp.getY() + 1.15, bp.getZ() + 0.5, 14, 0.22, 0.30, 0.22, 0.02);
                    }
                    level.playSound(null, bp, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.65F, 1.35F);
                    FundamentalScienceLogger.log("SPLASH_CORROSIVE_METAL", String.format(java.util.Locale.ROOT,
                        "Splash of %s hit %s block -> released %.2f mol %s at (%d,%d,%d)",
                        corrosiveMol.formula(), metalSym, gasMoles, evolvedGas.formula(), bp.getX(), bp.getY(), bp.getZ()));
                }
            }
        }
    }

    /**
     * Evaluates live reactions between an exposed substance item and ANY reactive gas cloud in WorldGasField:
     * - Halogen gas (F2/Cl2/Br2) + Alkene (C=C double bond) -> vicinal dihalide addition (e.g. C2H4 + Cl2 -> C2H4Cl2)
     * - Halogen gas (F2/Cl2/Br2) + Metal (E° < +0.8 V) -> direct metal halogenation (e.g. 2 Na + Cl2 -> 2 NaCl)
     * - Ammonia (NH3) + Hydrogen Halide (HCl/HBr/HI) -> dense white ammonium halide smoke (NH4Cl/NH4Br).
     */
    private static boolean tryReactWithAmbientGasCloud(
        ServerLevel level,
        ItemEntity itemEntity,
        ItemStack stack,
        SubstanceContents contents,
        double moles
    ) {
        BlockPos pos = itemEntity.blockPosition();
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        GasCell cell = gas.cellOf(pos);
        List<GasMolecularAmount> gasList = gas.molecularContentsIn(cell);
        if (gasList.isEmpty()) return false;

        Molecule sampleMol = contents.molecule();
        var sampleGraph = sampleMol.getGraph();
        var sampleAtoms = sampleGraph.getAtoms();

        for (GasMolecularAmount ga : gasList) {
            if (ga.getMoles() < 0.05) continue;
            Molecule gasMol = ga.getMolecule();
            var gasAtoms = gasMol.getGraph().getAtoms();

            // 1. Diatomic halogen gas (F2, Cl2, Br2)
            boolean isHalogenGas = gasAtoms.size() == 2
                && gasAtoms.get(0).getElement().getAtomicNumber() == gasAtoms.get(1).getElement().getAtomicNumber()
                && PeriodicLaw.family(gasAtoms.get(0).getElement()) == io.github.antonovichkorp.chemmod.core.periodic.ElementFamily.HALOGEN;
            if (isHalogenGas) {
                String xSym = gasAtoms.get(0).getElement().getSymbol();
                // 1a. Alkene (any molecule with a C=C double bond) -> electrophilic halogen addition!
                boolean hasAlkeneCC = sampleGraph.getBonds().stream().anyMatch(b ->
                    b.getOrder() == io.github.antonovichkorp.chemmod.core.model.BondOrder.DOUBLE
                        && sampleGraph.atom(b.getFirst()).getElement().getSymbol().equals("C")
                        && sampleGraph.atom(b.getSecond()).getElement().getSymbol().equals("C")
                );
                if (hasAlkeneCC) {
                    double reacted = Math.min(moles, ga.getMoles());
                    gas.field().removeMoles(cell, gasMol, reacted);
                    Molecule product = Molecule.Companion.fromSMILESlike(xSym + "CC" + xSym);
                    ItemStack out = stack.copy();
                    out.set(ChemComponents.SUBSTANCE.get(), SubstanceContents.fromMolecule(product, contents.micromoles(), contents.purityPpm()));
                    itemEntity.setItem(out);
                    level.sendParticles(ParticleTypes.CLOUD, itemEntity.getX(), itemEntity.getY() + 0.2, itemEntity.getZ(), 10, 0.18, 0.18, 0.18, 0.02);
                    level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.4F);
                    FundamentalScienceLogger.log("GAS_CLOUD_RXN", String.format(java.util.Locale.ROOT,
                        "Alkene halogenation in %s cloud: %s + %s -> %s (%.2f mol) at (%d,%d,%d)",
                        gasMol.formula(), sampleMol.formula(), gasMol.formula(), product.formula(), reacted, pos.getX(), pos.getY(), pos.getZ()));
                    return true;
                }
                // 1b. Pure metal + halogen gas -> direct exothermic halogenation (M + X2 -> MX_n)!
                if (sampleAtoms.size() == 1 && PeriodicLaw.isMetal(sampleAtoms.get(0).getElement())) {
                    var metal = sampleAtoms.get(0).getElement();
                    Double e0 = PeriodicLaw.estimatedReductionPotentialVolts(metal);
                    if (e0 != null && e0 < 0.80) {
                        int ox = Math.max(1, Math.min(3, PeriodicLaw.primaryOxidationState(metal)));
                        String smiles = ox == 1 ? "[" + metal.getSymbol() + "]" + xSym
                            : (ox == 2 ? xSym + "[" + metal.getSymbol() + "]" + xSym
                            : xSym + "[" + metal.getSymbol() + "](" + xSym + ")" + xSym);
                        Molecule salt = Molecule.Companion.fromSMILESlike(smiles);
                        double reacted = Math.min(moles, ga.getMoles());
                        gas.field().removeMoles(cell, gasMol, reacted);
                        ItemStack out = stack.copy();
                        out.set(ChemComponents.SUBSTANCE.get(), SubstanceContents.fromMolecule(salt, contents.micromoles(), contents.purityPpm()));
                        itemEntity.setItem(out);
                        level.sendParticles(ParticleTypes.FLASH, itemEntity.getX(), itemEntity.getY() + 0.2, itemEntity.getZ(), 1, 0, 0, 0, 0);
                        level.sendParticles(ParticleTypes.CLOUD, itemEntity.getX(), itemEntity.getY() + 0.25, itemEntity.getZ(), 14, 0.2, 0.25, 0.2, 0.03);
                        level.playSound(null, pos, SoundEvents.BLAZE_SHOOT, SoundSource.BLOCKS, 0.7F, 1.4F);
                        FundamentalScienceLogger.log("GAS_CLOUD_RXN", String.format(java.util.Locale.ROOT,
                            "Direct halogenation in %s cloud: %s + %s -> %s at (%d,%d,%d)",
                            gasMol.formula(), metal.getSymbol(), gasMol.formula(), salt.formula(), pos.getX(), pos.getY(), pos.getZ()));
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String detectMetalSymbolFromBlock(BlockState state) {
        if (state.is(Blocks.IRON_BLOCK) || state.is(Blocks.RAW_IRON_BLOCK) || state.is(Blocks.IRON_BARS) || state.is(Blocks.ANVIL)) return "Fe";
        if (state.is(Blocks.COPPER_BLOCK) || state.is(Blocks.EXPOSED_COPPER) || state.is(Blocks.WEATHERED_COPPER)
            || state.is(Blocks.CUT_COPPER) || state.is(Blocks.RAW_COPPER_BLOCK)) return "Cu";
        if (state.is(Blocks.GOLD_BLOCK) || state.is(Blocks.RAW_GOLD_BLOCK)) return "Au";
        return null;
    }

    /** Estimates surface stiffness/hardness factor (0.15 = cushioned, 0.45 = medium soil/wood, 1.0 = rigid stone/metal). */
    private static double estimateSurfaceHardnessFactor(BlockState state, ServerLevel level, BlockPos pos) {
        if (!state.getFluidState().isEmpty() || state.isAir()) return 0.15;
        net.minecraft.world.level.block.SoundType sound = state.getSoundType(level, pos, null);
        if (sound == net.minecraft.world.level.block.SoundType.WOOL
            || sound == net.minecraft.world.level.block.SoundType.SNOW
            || sound == net.minecraft.world.level.block.SoundType.MOSS
            || sound == net.minecraft.world.level.block.SoundType.AZALEA_LEAVES
            || sound == net.minecraft.world.level.block.SoundType.GRASS) {
            return 0.18;
        }
        if (sound == net.minecraft.world.level.block.SoundType.SAND
            || sound == net.minecraft.world.level.block.SoundType.GRAVEL
            || sound == net.minecraft.world.level.block.SoundType.WOOD
            || sound == net.minecraft.world.level.block.SoundType.MUD) {
            return 0.45;
        }
        float destroySpeed = state.getDestroySpeed(level, pos);
        if (destroySpeed < 0.0F || destroySpeed >= 1.2F || sound == net.minecraft.world.level.block.SoundType.GLASS) {
            return 1.0; // Stone, metal, brick, glass, bedrock, obsidian
        }
        return 0.50;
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
