package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.CommonSubstance;
import io.github.antonovichkorp.chemmod.core.CommonSubstances;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseProfile;
import io.github.antonovichkorp.chemmod.core.chemistry.CompatibilitySeverity;
import io.github.antonovichkorp.chemmod.core.chemistry.LewisAndSuperacidEngine;
import io.github.antonovichkorp.chemmod.core.chemistry.LewisProfile;
import io.github.antonovichkorp.chemmod.core.chemistry.LewisRole;
import io.github.antonovichkorp.chemmod.core.chemistry.PrecipitateAndGasColorModel;
import io.github.antonovichkorp.chemmod.core.chemistry.ReferenceMoleculeCatalog;
import io.github.antonovichkorp.chemmod.core.chemistry.SuperStrengthClass;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselCompatibilityResult;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine;
import io.github.antonovichkorp.chemmod.core.gas.Atmosphere;
import io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine;
import io.github.antonovichkorp.chemmod.core.model.Element;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.core.phase.AtmosphericPhaseEstimateModel;
import io.github.antonovichkorp.chemmod.core.phase.Phase;
import io.github.antonovichkorp.chemmod.core.physics.AggregateState;
import io.github.antonovichkorp.chemmod.core.physics.ConductivityClass;
import io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine;
import io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismProfile;
import io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine;
import io.github.antonovichkorp.chemmod.core.physics.LatticePackingType;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceProfile;
import io.github.antonovichkorp.chemmod.core.physics.MagneticClass;
import io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine;
import io.github.antonovichkorp.chemmod.core.physics.MechanicalProperties;
import io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine;
import io.github.antonovichkorp.chemmod.core.physics.PhaseStateAssessment;
import io.github.antonovichkorp.chemmod.core.physics.PressureVesselBurstAssessment;
import io.github.antonovichkorp.chemmod.core.physics.ThermalStepResult;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityAssessment;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityModel;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.integration.TfcClimateAdapter;
import io.github.antonovichkorp.chemmod.integration.WaterFluidAdapters;
import io.github.antonovichkorp.chemmod.network.ChemicalReactionEffectPayload;
import io.github.antonovichkorp.chemmod.world.WorldChemistryEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Locale;

public final class SubstanceVialItem extends Item {
    public SubstanceVialItem(Properties properties) {
        super(properties);
    }

    /**
     * Real vessel chemistry: storing HF or F2 in a borosilicate glass vial etches the SiO2 wall
     * (SiO2 + 4 HF -> SiF4↑ + 2 H2O), hissing, warning the player, and eventually shattering the vial!
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (level.isClientSide || !(level instanceof ServerLevel serverLevel)) return;
        if (entity.tickCount % 40 != 0) return; // Check every 2 seconds
        if (!(entity instanceof Player player)) return;

        // 0. Live chemical reactions inside MIXTURE vials (e.g. Cl2 + C4H10 in sunlight, F2 + alkane, Acid + Base)!
        MixtureContents mix = stack.get(ChemComponents.MIXTURE.get());
        if (mix != null) {
            tryReactMixtureInVial(serverLevel, player, stack, mix);
            return;
        }

        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return;
        Molecule molecule = contents.molecule();

        // 0b. Regulated Stopper / Valve Gas Venting: when a gas vial's stopper is cracked open (1..10000 bps = 0.01..100.00%),
        // continuously vent gas at a controlled rate into WorldGasField until sealed back to 0% or emptied!
        int valveBps = stack.getOrDefault(ChemComponents.VIAL_VALVE_OPENING.get(), 0);
        if (valveBps > 0 && isAmbientGas(serverLevel, player, molecule)) {
            double frac = Math.min(1.0, Math.max(0.0001, valveBps / 10_000.0));
            long ventMicro = Math.max(100L, Math.round(contents.micromoles() * Math.min(1.0, frac * 0.25)));
            long actualMicro = Math.min(contents.micromoles(), ventMicro);
            double ventMoles = actualMicro / 1_000_000.0;
            WorldGasField gas = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
            gas.releaseMolecules(player.blockPosition(), java.util.Map.of(molecule, ventMoles));
            io.github.antonovichkorp.chemmod.gas.GasFieldTicker.draw(serverLevel, gas);
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, (float) (0.15 + 0.40 * frac), 1.65F);
            long remaining = contents.micromoles() - actualMicro;
            if (!player.getAbilities().instabuild) {
                if (remaining <= 0L) {
                    stack.remove(ChemComponents.SUBSTANCE.get());
                    stack.remove(ChemComponents.VIAL_VALVE_OPENING.get());
                } else {
                    stack.set(ChemComponents.SUBSTANCE.get(),
                        SubstanceContents.fromMolecule(molecule, remaining, contents.purityPpm()));
                }
            }
        }

        // 1. Heat Transfer synchronized with TerraFirmaCraft seasonal ambient temperature!
        double ambientK = TfcClimateAdapter.ambientTemperatureKelvin(serverLevel, player.blockPosition());
        double tempK = vialTempK(stack);
        double nearbyHeatW = detectNearbyHeatSourceWatts(serverLevel, player.blockPosition());
        if (nearbyHeatW > 0.0 || Math.abs(tempK - ambientK) > 0.5) {
            ThermalStepResult step = HeatTransferEngine.stepThermalState(
                tempK, ambientK, 110.0, 0.008, 12.0, 0.88, nearbyHeatW, 0.0, 2.0
            );
            tempK = step.getFinalTempK();
            setVialTempK(stack, tempK);
            if (!player.getAbilities().instabuild && isSelected && tempK > 343.15) {
                player.hurt(serverLevel.damageSources().onFire(), 1.0F);
                player.displayClientMessage(
                    Component.translatable("message.chemmod.vial.hot_burn", String.format(Locale.ROOT, "%.0f", tempK - 273.15))
                        .withStyle(ChatFormatting.GOLD),
                    true
                );
            }
            // Overheated pressurized glass vial burst via Barlow/Lamé hoop stress vs lattice-derived UTS(T)
            if (!player.getAbilities().instabuild && tempK > 520.0 && isAmbientGas(serverLevel, player, molecule)) {
                double moles = contents.micromoles() / 1_000_000.0;
                double pIn = IdealGasThermodynamicsEngine.pressurePa(Math.max(0.05, moles), tempK, 0.0005);
                MechanicalProperties glass = MaterialMechanicsEngine.deriveMechanicalProperties(
                    LatticePackingType.AMORPHOUS_NETWORK, 452.0, 27.3, 1090.0, tempK, 0.010
                );
                PressureVesselBurstAssessment burst = MaterialMechanicsEngine.evaluatePressureVesselBurst(
                    pIn, 101_325.0, 0.012, 0.0015, glass, 0.0005, IdealGasThermodynamicsEngine.adiabaticIndexGamma(molecule)
                );
                if (burst.getWillBurst()) {
                    PacketDistributor.sendToPlayersNear(
                        serverLevel, null, player.getX(), player.getEyeY(), player.getZ(), 32.0,
                        new ChemicalReactionEffectPayload(
                            ChemicalReactionEffectPayload.EffectKind.VESSEL_CORROSION,
                            player.getX(), player.getEyeY() - 0.2, player.getZ(),
                            1.3F, 0xE0F2FE, 0xF8FAFC
                        )
                    );
                    serverLevel.getData(ChemAttachments.GAS_FIELD.get())
                        .releaseMolecules(player.blockPosition(), java.util.Map.of(molecule, moles));
                    player.hurt(serverLevel.damageSources().explosion(null), 4.0F);
                    stack.shrink(1);
                    player.displayClientMessage(
                        Component.translatable("message.chemmod.vessel.pressure_burst").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                        true
                    );
                    return;
                }
            }
        }

        // 2. Optical luminescence / fluorescence / radioluminescence / incandescence glow when held
        if (isSelected) {
            LuminescenceProfile glow = LuminescenceEngine.evaluate(molecule, tempK);
            if (glow.getMechanism() != LuminescenceMechanism.NONE && glow.getEmissionRgb() != null) {
                PacketDistributor.sendToPlayersNear(
                    serverLevel, null, player.getX(), player.getEyeY(), player.getZ(), 32.0,
                    new ChemicalReactionEffectPayload(
                        ChemicalReactionEffectPayload.EffectKind.LUMINESCENCE_GLOW,
                        player.getX(), player.getEyeY() - 0.3, player.getZ(),
                        (float) glow.getIntensity(), glow.getEmissionRgb(), glow.getEmissionRgb()
                    )
                );
            }
        }

        // 3. Real vessel chemistry: HF / F2 etches borosilicate glass in survival
        if (player.getAbilities().instabuild) return;
        VesselCompatibilityResult compat = VesselMaterialCompatibilityEngine.evaluate(
            VesselMaterial.BOROSILICATE_GLASS, molecule, tempK
        );
        if (compat.getSeverity() != CompatibilitySeverity.SEVERE_CORROSION) return;

        PacketDistributor.sendToPlayersNear(
            serverLevel, null, player.getX(), player.getEyeY(), player.getZ(), 32.0,
            new ChemicalReactionEffectPayload(
                ChemicalReactionEffectPayload.EffectKind.VESSEL_CORROSION,
                player.getX(), player.getEyeY() - 0.2, player.getZ(),
                1.0F, 0xE2E8F0, 0xCBD5E1
            )
        );
        player.displayClientMessage(
            Component.translatable("message.chemmod.vessel.glass_etching", compat.getReactionEquation() != null ? compat.getReactionEquation() : "SiO2 + HF")
                .withStyle(ChatFormatting.RED),
            true
        );

        // ~25% chance every 2 seconds -> average ~8s before glass vial breaches in survival
        if (serverLevel.random.nextInt(4) == 0) {
            WorldGasField gas = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
            double moles = contents.micromoles() / 1_000_000.0;
            if (compat.getEvolvedGasSmiles() != null) {
                try {
                    Molecule evolved = Molecule.Companion.fromSMILESlike(compat.getEvolvedGasSmiles());
                    gas.releaseMolecules(player.blockPosition(), java.util.Map.of(evolved, moles * 0.25));
                } catch (IllegalArgumentException ignored) {}
            }
            gas.releaseMolecules(player.blockPosition(), java.util.Map.of(contents.molecule(), moles * 0.5));
            player.hurt(serverLevel.damageSources().magic(), 3.0F);
            stack.shrink(1);
            player.displayClientMessage(
                Component.translatable("message.chemmod.vessel.glass_shattered").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                true
            );
        }
    }

    @Override
    public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
        Player player = context.getPlayer();
        ItemStack held = context.getItemInHand();
        if (player != null && player.isShiftKeyDown() && held.has(ChemComponents.SUBSTANCE.get())) {
            InteractionResultHolder<ItemStack> mixing = tryMixWithOppositeHand(context.getLevel(), player, context.getHand(), held);
            if (mixing != null) {
                return mixing.getResult();
            }
            return extractAndTossUnsealedSample(context.getLevel(), player, context.getHand(), held).getResult();
        }
        return super.useOn(context);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        InteractionResultHolder<ItemStack> mixing = tryMixWithOppositeHand(level, player, hand, held);
        if (mixing != null) return mixing;
        if (held.has(ChemComponents.SUBSTANCE.get())) {
            // Shift + Right-Click: extract & toss the unsealed bare sample out of the sealed vial into the world!
            if (player.isShiftKeyDown()) {
                return extractAndTossUnsealedSample(level, player, hand, held);
            }
            InteractionResultHolder<ItemStack> live = tryLiveWorldRelease(level, player, hand, held);
            if (live != null) return live;
            return InteractionResultHolder.pass(held);
        }
        if (held.has(ChemComponents.MIXTURE.get())) {
            return InteractionResultHolder.pass(held);
        }

        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return InteractionResultHolder.pass(held);
        }
        BlockPos position = hit.getBlockPos();
        var fluid = level.getFluidState(position);
        var classifiedWater = WaterFluidAdapters.classify(level, position, fluid);
        if (classifiedWater.isEmpty() || !fluid.isSource()) {
            return InteractionResultHolder.pass(held);
        }

        if (!level.isClientSide) {
            var classification = classifiedWater.get();
            WaterSampleData analysis = WaterSampleAnalyzer.analyze(
                level,
                position,
                classification.profile(),
                classification.evidenceFactor()
            );
            ItemStack filled = ChemItems.waterSample(1_000_000L, analysis);
            if (held.getCount() == 1 && !player.getAbilities().instabuild) {
                player.setItemInHand(hand, filled);
            } else {
                if (!player.getAbilities().instabuild) held.shrink(1);
                if (!player.getInventory().add(filled)) player.drop(filled, false);
            }
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    /** Invoked by rebindable keybind (default R) or Shift+RMB: unseal & toss bare sample from held vial. */
    public static void triggerUnsealAndTossFromKeybind(net.minecraft.server.level.ServerPlayer player) {
        triggerUnsealAndTossFromKeybind(player, -1);
    }

    /**
     * Unified server entry point for both R keybind (handCode = -1 auto) and Shift+RMB (0 = MAIN_HAND, 1 = OFF_HAND).
     */
    public static void triggerUnsealAndTossFromKeybind(net.minecraft.server.level.ServerPlayer player, int handCode) {
        InteractionHand hand;
        ItemStack held;
        if (handCode == 0) {
            hand = InteractionHand.MAIN_HAND;
            held = player.getMainHandItem();
        } else if (handCode == 1) {
            hand = InteractionHand.OFF_HAND;
            held = player.getOffhandItem();
        } else {
            hand = InteractionHand.MAIN_HAND;
            held = player.getMainHandItem();
            if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) {
                hand = InteractionHand.OFF_HAND;
                held = player.getOffhandItem();
            }
        }
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) return;
        extractAndTossUnsealedSample(player.level(), player, hand, held);
    }

    /** Invoked by rebindable keybind (default G): mix main-hand & off-hand substance vials. */
    public static void triggerMixHandsFromKeybind(net.minecraft.server.level.ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get())) return;
        tryMixWithOppositeHand(player.level(), player, InteractionHand.MAIN_HAND, held, true);
    }

    /** Invoked by rebindable keybind (default V): release gas or pour held vial sample into world. */
    public static void triggerVentOrPourFromKeybind(net.minecraft.server.level.ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        InteractionHand hand = InteractionHand.MAIN_HAND;
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) {
            held = player.getOffhandItem();
            hand = InteractionHand.OFF_HAND;
        }
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) return;
        InteractionResultHolder<ItemStack> res = tryLiveWorldRelease(player.level(), player, hand, held);
        if (res == null) {
            extractAndTossUnsealedSample(player.level(), player, hand, held);
        }
    }

    /** Invoked by quick tap on valve keybind (default B): cycle stopper/valve presets 0% -> 10% -> 25% -> 50% -> 100%. */
    public static void triggerAdjustValveFromKeybind(net.minecraft.server.level.ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) {
            held = player.getOffhandItem();
        }
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) return;
        int cur = held.getOrDefault(ChemComponents.VIAL_VALVE_OPENING.get(), 0);
        int nextBps = cur < 1_000 ? 1_000 : (cur < 2_500 ? 2_500 : (cur < 5_000 ? 5_000 : (cur < 10_000 ? 10_000 : 0)));
        triggerSetValvePercentFromKeybind(player, nextBps);
    }

    /** Invoked by analog scroll wheel (hold B + scroll) or gamepad stick: smoothly set exact 0..10000 bps (0.00..100.00%)! */
    public static void triggerSetValvePercentFromKeybind(net.minecraft.server.level.ServerPlayer player, int basisPoints) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) {
            held = player.getOffhandItem();
        }
        if (!held.is(ChemItems.SUBSTANCE_VIAL.get()) || !held.has(ChemComponents.SUBSTANCE.get())) return;
        int bps = Math.max(0, Math.min(10_000, basisPoints));
        held.set(ChemComponents.VIAL_VALVE_OPENING.get(), bps);
        double pct = bps / 100.0;
        int filledBars = Math.round((float) (pct / 10.0));
        String bar = "[" + "█".repeat(filledBars) + "░".repeat(10 - filledBars) + "]";
        String pctStr = (bps % 100 == 0) ? String.format(Locale.ROOT, "%.0f%%", pct)
            : ((bps % 10 == 0) ? String.format(Locale.ROOT, "%.1f%%", pct) : String.format(Locale.ROOT, "%.2f%%", pct));
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            bps == 0 ? SoundEvents.BOTTLE_FILL : SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 0.30F, 1.1F + (float) (pct * 0.005));
        player.displayClientMessage(
            Component.literal("Stopper " + bar + " " + pctStr + (bps == 0 ? " (SEALED)" : ""))
                .withStyle(bps == 0 ? ChatFormatting.GREEN : ChatFormatting.AQUA),
            true
        );
    }

    /**
     * Shift + Right-Click or keybind (R): uncorks/extracts a portion (controlled by stopper/valve level B:
     * 0.01..100.00% smooth analog, defaulting to 25% if sealed) and tosses the bare unsealed sample into the world!
     * When an active metal or white P4 vial empties, leaves behind its real protective storage medium
     * (mineral oil C12H26 for alkali/alkaline-earth metals, water H2O for white phosphorus P4)!
     */
    private static InteractionResultHolder<ItemStack> extractAndTossUnsealedSample(
        Level level,
        Player player,
        InteractionHand hand,
        ItemStack held
    ) {
        SubstanceContents contents = held.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return InteractionResultHolder.pass(held);
        if (level instanceof ServerLevel serverLevel) {
            Molecule molecule = contents.molecule();
            if (isAmbientGas(level, player, molecule)) {
                return tryLiveWorldRelease(level, player, hand, held);
            }
            int valveBps = held.getOrDefault(ChemComponents.VIAL_VALVE_OPENING.get(), 0);
            double doseFrac = valveBps > 0 ? Math.min(1.0, valveBps / 10_000.0) : 0.25; // Default 25% partial dose!
            long totalMicro = contents.micromoles();
            long tossMicro = Math.max(100L, Math.min(totalMicro, Math.round(totalMicro * doseFrac)));
            long remainMicro = totalMicro - tossMicro;
            double tossMoles = tossMicro / 1_000_000.0;

            SubstanceContents tossedContents = SubstanceContents.fromMolecule(molecule, tossMicro, contents.purityPpm());
            ItemStack unsealed = new ItemStack(ChemItems.SUBSTANCE_VIAL.get(), 1);
            unsealed.set(ChemComponents.SUBSTANCE.get(), tossedContents);
            unsealed.set(ChemComponents.UNSEALED_SAMPLE.get(), Boolean.TRUE);
            net.minecraft.world.phys.Vec3 look = player.getLookAngle();
            double sx = player.getX() + look.x * 0.85;
            double sy = player.getEyeY() - 0.25 + look.y * 0.35;
            double sz = player.getZ() + look.z * 0.85;
            net.minecraft.world.entity.item.ItemEntity thrown = new net.minecraft.world.entity.item.ItemEntity(
                serverLevel, sx, sy, sz, unsealed
            );
            thrown.setDeltaMovement(look.scale(0.38).add(0.0, 0.18, 0.0));
            thrown.setPickUpDelay(30);
            thrown.hasImpulse = true;
            serverLevel.addFreshEntity(thrown);
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 0.85F, 1.25F);
            player.swing(hand, true);
            player.displayClientMessage(
                Component.literal("Tossed [" + molecule.formula() + "] (" + String.format(Locale.ROOT, "%.2f", tossMoles)
                    + " mol | " + (int) Math.round(doseFrac * 100.0) + "%)")
                    .withStyle(ChatFormatting.YELLOW),
                true
            );
            if (!player.getAbilities().instabuild) {
                if (remainMicro > 0L) {
                    held.set(ChemComponents.SUBSTANCE.get(),
                        SubstanceContents.fromMolecule(molecule, remainMicro, contents.purityPpm()));
                } else {
                    // When active air-reactive metal vial empties, leave behind protective mineral oil (C12H26);
                    // when white phosphorus (P4) empties, leave behind protective water (H2O)!
                    var airOx = PeriodicInorganicEngine.reactMetalWithAir(molecule, 298.15, 21_200.0, 0.5);
                    if (airOx != null && airOx.getOxidizesSpontaneously() && !airOx.getPassivatingOxideFilm()) {
                        Molecule mineralOil = Molecule.Companion.fromSMILESlike("CCCCCCCCCCCC");
                        held.set(ChemComponents.SUBSTANCE.get(), SubstanceContents.fromMolecule(mineralOil, 500_000L, 999_000));
                        held.remove(ChemComponents.VIAL_VALVE_OPENING.get());
                    } else if (molecule.formula().equals("P4") || molecule.formula().equals("P")) {
                        Molecule water = Molecule.Companion.fromSMILESlike("O");
                        held.set(ChemComponents.SUBSTANCE.get(), SubstanceContents.fromMolecule(water, 500_000L, 999_000));
                        held.remove(ChemComponents.VIAL_VALVE_OPENING.get());
                    } else {
                        consumeOrEmptyVial(player, hand, held);
                    }
                }
            }
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    /**
     * Live world chemistry on right-click with a filled vial:
     * 1) Pouring a water-reactive substance (Na, K, Li, Rb, Cs, Ca, Ba, F2, CaO) onto water
     *    triggers the Periodic Law reaction live.
     * 2) Opening a vial containing a gas at local ambient conditions vents it directly into
     *    WorldGasField (and checks for immediate ignition near fire/lava/torches).
     */
    private static InteractionResultHolder<ItemStack> tryLiveWorldRelease(
        Level level,
        Player player,
        InteractionHand hand,
        ItemStack held
    ) {
        SubstanceContents contents = held.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return null;
        Molecule molecule = contents.molecule();
        double moles = contents.micromoles() / 1_000_000.0;

        // 1. Check pouring onto water block
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() == HitResult.Type.BLOCK && !level.getFluidState(hit.getBlockPos()).isEmpty()) {
            LiveInorganicReaction waterReaction = PeriodicInorganicEngine.reactWithWater(molecule, moles, 298.15);
            if (waterReaction != null) {
                if (level instanceof ServerLevel serverLevel) {
                    BlockPos pos = hit.getBlockPos();
                    WorldChemistryEvents.executeLiveWaterReaction(
                        serverLevel, pos, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, waterReaction
                    );
                    player.displayClientMessage(
                        Component.translatable("message.chemmod.world.water_reaction", waterReaction.getEquation())
                            .withStyle(ChatFormatting.GOLD),
                        true
                    );
                    consumeOrEmptyVial(player, hand, held);
                }
                return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
            }
        }

        // 1b. Pouring ANY liquid onto a solid ground block creates a live physical ChemicalPuddleBlock!
        if (!isAmbientGas(level, player, molecule) && hit.getType() == HitResult.Type.BLOCK && level.getFluidState(hit.getBlockPos()).isEmpty()) {
            BlockPos puddlePos = hit.getBlockPos().relative(hit.getDirection());
            if (level.getBlockState(puddlePos).isAir() && level.getBlockState(puddlePos.below()).isSolid()) {
                double ambientK = TfcClimateAdapter.ambientTemperatureKelvin(level, puddlePos);
                double ambientPa = TfcClimateAdapter.ambientPressurePa(level, puddlePos);
                PhaseStateAssessment phase = PhaseDiagramEngine.evaluatePhase(molecule, ambientK, ambientPa);
                if (phase.getState() == AggregateState.LIQUID || vialTempK(held) <= 200.0) {
                    if (level instanceof ServerLevel serverLevel) {
                        serverLevel.setBlockAndUpdate(puddlePos, ChemBlocks.CHEMICAL_PUDDLE.get().defaultBlockState());
                        if (serverLevel.getBlockEntity(puddlePos) instanceof ChemicalPuddleBlockEntity be) {
                            be.setContents(molecule, contents.micromoles(), vialTempK(held));
                        }
                        serverLevel.playSound(null, puddlePos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.7F, 1.15F);
                        player.displayClientMessage(
                            Component.literal("Poured [" + molecule.formula() + "] puddle (" + String.format(Locale.ROOT, "%.0f K", vialTempK(held)) + ")")
                                .withStyle(ChatFormatting.AQUA),
                            true
                        );
                        consumeOrEmptyVial(player, hand, held);
                    }
                    return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
                }
            }
        }

        // 2. Check venting a gas into WorldGasField (phase derived from graph, never a substance table)
        if (isAmbientGas(level, player, molecule)) {
            if (level instanceof ServerLevel serverLevel) {
                WorldGasField gas = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
                BlockPos pos = player.blockPosition();
                gas.releaseMolecules(pos, java.util.Map.of(molecule, moles));
                io.github.antonovichkorp.chemmod.gas.GasFieldTicker.draw(serverLevel, gas);
                io.github.antonovichkorp.chemmod.world.FundamentalScienceLogger.log("GAS_VENT",
                    String.format(Locale.ROOT, "%s (%.2f mol) vented at (%d,%d,%d)",
                        molecule.formula(), moles, pos.getX(), pos.getY(), pos.getZ()));
                Integer plumeRgb = PrecipitateAndGasColorModel.gasPlumeRgb(molecule);
                if (plumeRgb != null) {
                    PacketDistributor.sendToPlayersNear(
                        serverLevel, null, player.getX(), player.getEyeY(), player.getZ(), 48.0,
                        new ChemicalReactionEffectPayload(
                            ChemicalReactionEffectPayload.EffectKind.COLORED_GAS_PLUME,
                            player.getX(), player.getEyeY() - 0.15, player.getZ(),
                            1.2F, plumeRgb, plumeRgb
                        )
                    );
                } else {
                    serverLevel.sendParticles(
                        ParticleTypes.CLOUD,
                        player.getX(), player.getEyeY() - 0.2, player.getZ(),
                        10, 0.25, 0.2, 0.25, 0.04
                    );
                }
                serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.6F, 1.6F);
                player.displayClientMessage(
                    Component.translatable(
                        "message.chemmod.world.gas_vented",
                        molecule.formula(),
                        String.format(Locale.ROOT, "%.2f", moles)
                    ).withStyle(ChatFormatting.AQUA),
                    true
                );
                // Only ignite vented gas if there is an actual nearby ignition source (fire/lava/torch)!
                // Venting CH4 / H2 into open air with no flame NEVER self-detonates.
                if (WorldChemistryEvents.hasIgnitionSourceNearby(serverLevel, pos)) {
                    WorldChemistryEvents.checkAndExplodeCell(serverLevel, gas, pos);
                }
                consumeOrEmptyVial(player, hand, held);
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }
        return null;
    }

    private static boolean isAmbientGas(Level level, Player player, Molecule molecule) {
        double ambientK = TfcClimateAdapter.ambientTemperatureKelvin(level, player.blockPosition());
        double ambientPa = TfcClimateAdapter.ambientPressurePa(level, player.blockPosition());
        PhaseStateAssessment phase = PhaseDiagramEngine.evaluatePhase(molecule, ambientK, ambientPa);
        if (phase.getState() == AggregateState.GAS || phase.getState() == AggregateState.SUPERCRITICAL) {
            return true;
        }
        try {
            double alt = Math.max(0.0, player.getY() - level.getSeaLevel());
            var estimate = AtmosphericPhaseEstimateModel.INSTANCE.at(molecule, Atmosphere.EARTH, alt, "Earth ISA");
            if (estimate.getVerdict().getPhase() == Phase.GAS) return true;
        } catch (IllegalArgumentException ignored) {}
        return false;
    }

    private static void consumeOrEmptyVial(Player player, InteractionHand hand, ItemStack held) {
        if (player.getAbilities().instabuild) return;
        ItemStack empty = new ItemStack(ChemItems.SUBSTANCE_VIAL.get());
        if (held.getCount() == 1) {
            player.setItemInHand(hand, empty);
        } else {
            held.shrink(1);
            if (!player.getInventory().add(empty)) player.drop(empty, false);
        }
    }

    /** Sneak-use a filled vial while holding another filled vial to mix exact component quantities. */
    private static InteractionResultHolder<ItemStack> tryMixWithOppositeHand(
        Level level,
        Player player,
        InteractionHand hand,
        ItemStack held
    ) {
        return tryMixWithOppositeHand(level, player, hand, held, false);
    }

    private static InteractionResultHolder<ItemStack> tryMixWithOppositeHand(
        Level level,
        Player player,
        InteractionHand hand,
        ItemStack held,
        boolean bypassShiftCheck
    ) {
        if (!bypassShiftCheck && !player.isShiftKeyDown()) return null;
        InteractionHand otherHand = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack other = player.getItemInHand(otherHand);
        if (!other.is(ChemItems.SUBSTANCE_VIAL.get())) return null;

        final VialContentsState heldState;
        final VialContentsState otherState;
        try {
            heldState = VialContentsState.fromStack(held);
            otherState = VialContentsState.fromStack(other);
        } catch (IllegalArgumentException exception) {
            if (!level.isClientSide()) {
                player.displayClientMessage(Component.translatable("message.chemmod.mixture.invalid_contents"), true);
            }
            return InteractionResultHolder.fail(held);
        }
        if (heldState.isEmpty() || otherState.isEmpty()) return null;

        if (player.getAbilities().instabuild) {
            if (!level.isClientSide()) {
                try {
                    ItemStack output = new ItemStack(ChemItems.SUBSTANCE_VIAL.get());
                    VialMixingTransaction.combine(heldState, otherState).applyTo(output);
                    triggerLiveMixingEffects(level, player, heldState, otherState, output);
                    if (!player.getInventory().add(output)) player.drop(output, false);
                    player.displayClientMessage(Component.translatable("message.chemmod.mixture.mixed"), true);
                } catch (IllegalArgumentException | ArithmeticException exception) {
                    player.displayClientMessage(Component.translatable("message.chemmod.mixture.cannot_mix"), true);
                    return InteractionResultHolder.fail(held);
                }
            }
            return InteractionResultHolder.sidedSuccess(held, level.isClientSide);
        }

        // Replacing components of a stack would change every vial in that stack,
        // so the survival operation only accepts exactly one vial in each hand.
        if (held.getCount() != 1 || other.getCount() != 1) {
            if (!level.isClientSide()) {
                player.displayClientMessage(Component.translatable("message.chemmod.mixture.needs_single_vials"), true);
            }
            return InteractionResultHolder.fail(held);
        }

        final VialContentsState output;
        try {
            output = VialMixingTransaction.combine(heldState, otherState);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            if (!level.isClientSide()) {
                player.displayClientMessage(Component.translatable("message.chemmod.mixture.cannot_mix"), true);
            }
            return InteractionResultHolder.fail(held);
        }
        if (!level.isClientSide()) {
            output.applyTo(held);
            VialContentsState.empty().applyTo(other);
            triggerLiveMixingEffects(level, player, heldState, otherState, held);
            player.displayClientMessage(Component.translatable("message.chemmod.mixture.mixed"), true);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 0.8F, 1.0F);
        }
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide);
    }

    /** Fires live visual, optical & thermal feedback when two vials are poured together. */
    private static void triggerLiveMixingEffects(
        Level level,
        Player player,
        VialContentsState first,
        VialContentsState second,
        ItemStack outputStack
    ) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        SubstanceContents s1 = first.substance();
        SubstanceContents s2 = second.substance();
        if (s1 == null || s2 == null) return;
        Molecule m1 = s1.molecule();
        Molecule m2 = s2.molecule();

        AcidBaseCharacter c1 = AcidBaseEngine.classify(m1).getCharacter();
        AcidBaseCharacter c2 = AcidBaseEngine.classify(m2).getCharacter();
        boolean isNeutralization =
            ((c1 == AcidBaseCharacter.STRONG_ACID || c1 == AcidBaseCharacter.WEAK_ACID)
                && (c2 == AcidBaseCharacter.STRONG_BASE || c2 == AcidBaseCharacter.WEAK_BASE))
            || ((c2 == AcidBaseCharacter.STRONG_ACID || c2 == AcidBaseCharacter.WEAK_ACID)
                && (c1 == AcidBaseCharacter.STRONG_BASE || c1 == AcidBaseCharacter.WEAK_BASE));

        if (isNeutralization) {
            // Exothermic neutralization ΔH ≈ -57 kJ/mol heats the vial via HeatTransferEngine!
            double limitingMoles = Math.min(s1.micromoles(), s2.micromoles()) / 1_000_000.0;
            double reactionHeatJ = Math.min(18_000.0, limitingMoles * 57_300.0);
            ThermalStepResult heated = HeatTransferEngine.stepThermalState(
                vialTempK(outputStack), 293.15, 180.0, 0.008, 12.0, 0.88, 0.0, reactionHeatJ, 0.5
            );
            setVialTempK(outputStack, heated.getFinalTempK());
            player.displayClientMessage(
                Component.translatable("message.chemmod.vial.exothermic_heated",
                    String.format(Locale.ROOT, "%.1f", heated.getFinalTempK() - 273.15))
                    .withStyle(ChatFormatting.GOLD),
                true
            );
            PacketDistributor.sendToPlayersNear(
                serverLevel, null, player.getX(), player.getEyeY(), player.getZ(), 32.0,
                new ChemicalReactionEffectPayload(
                    ChemicalReactionEffectPayload.EffectKind.THERMAL_EFFERVESCENCE,
                    player.getX(), player.getEyeY() - 0.25, player.getZ(),
                    1.1F, 0xF8FAFC, 0xE2E8F0
                )
            );
            return;
        }

        // Check if mixing a transition/heavy metal salt with hydroxide/halide/sulfide triggers a colored precipitate
        boolean hasHeavyMetal = m1.getGraph().getAtoms().stream().anyMatch(a -> PeriodicLaw.isMetal(a.getElement()) && PeriodicLaw.period(a.getElement()) >= 4)
            || m2.getGraph().getAtoms().stream().anyMatch(a -> PeriodicLaw.isMetal(a.getElement()) && PeriodicLaw.period(a.getElement()) >= 4);
        boolean hasPrecipitatingPartner = c1 == AcidBaseCharacter.STRONG_BASE || c2 == AcidBaseCharacter.STRONG_BASE
            || m1.getGraph().getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("S") || a.getElement().getSymbol().equals("I") || a.getElement().getSymbol().equals("Cl"))
            || m2.getGraph().getAtoms().stream().anyMatch(a -> a.getElement().getSymbol().equals("S") || a.getElement().getSymbol().equals("I") || a.getElement().getSymbol().equals("Cl"));

        if (hasHeavyMetal && hasPrecipitatingPartner) {
            int precipRgb = m1.getGraph().getAtoms().stream().anyMatch(a -> PeriodicLaw.isMetal(a.getElement()) && PeriodicLaw.period(a.getElement()) >= 4)
                ? PrecipitateAndGasColorModel.precipitateRgb(m1)
                : PrecipitateAndGasColorModel.precipitateRgb(m2);
            PacketDistributor.sendToPlayersNear(
                serverLevel, null, player.getX(), player.getEyeY(), player.getZ(), 32.0,
                new ChemicalReactionEffectPayload(
                    ChemicalReactionEffectPayload.EffectKind.PRECIPITATE_FALLOUT,
                    player.getX(), player.getEyeY() - 0.25, player.getZ(),
                    1.0F, precipRgb, precipRgb
                )
            );
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        MixtureContents mixture = stack.get(ChemComponents.MIXTURE.get());
        if (contents != null && mixture != null) {
            return Component.translatable("item.chemmod.substance_vial.filled",
                Component.translatable("substance.chemmod.invalid_data"));
        }
        if (contents != null) {
            CommonSubstance common = CommonSubstances.INSTANCE.findByCanonicalKey(contents.canonicalKey());
            Component substanceName = common == null
                ? Component.translatable("substance.chemmod.custom")
                : Component.translatable("substance.chemmod." + common.getCanonicalName());
            return Component.translatable("item.chemmod.substance_vial.filled", substanceName);
        }
        if (mixture != null) {
            return Component.translatable(
                "item.chemmod.substance_vial.filled",
                Component.translatable("substance.chemmod.mixture", mixture.parts().size())
            );
        }
        return Component.translatable("item.chemmod.substance_vial.empty");
    }

    @Override
    public void appendHoverText(
        ItemStack stack,
        TooltipContext context,
        List<Component> tooltip,
        TooltipFlag flag
    ) {
        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        MixtureContents mixture = stack.get(ChemComponents.MIXTURE.get());
        if (contents != null && mixture != null) {
            tooltip.add(Component.translatable("tooltip.chemmod.invalid", "substance and mixture cannot coexist")
                .withStyle(ChatFormatting.RED));
            return;
        }
        if (mixture != null) {
            appendMixtureTooltip(mixture, tooltip, flag);
            return;
        }
        if (contents == null) {
            tooltip.add(Component.translatable("tooltip.chemmod.vial.empty").withStyle(ChatFormatting.GRAY));
            return;
        }

        try {
            Molecule molecule = contents.molecule();
            tooltip.add(Component.translatable("tooltip.chemmod.formula", molecule.formula())
                .withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable(
                "tooltip.chemmod.amount",
                String.format(Locale.ROOT, "%.6f", contents.micromoles() / 1_000_000.0)
            ).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable(
                "tooltip.chemmod.purity",
                String.format(Locale.ROOT, "%.4f", contents.purityPpm() / 10_000.0)
            ).withStyle(contents.purityPpm() >= 999_000 ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
            if (contents.purityPpm() < 1_000_000) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.impurities",
                    String.format(Locale.ROOT, "%.4f", (1_000_000 - contents.purityPpm()) / 10_000.0)
                ).withStyle(ChatFormatting.YELLOW));
            }
            WaterSampleData waterSample = contents.waterSample();
            if (waterSample.isAnalyzed()) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.water_source",
                    Component.translatable("water_profile.chemmod." + waterSample.profile())
                ).withStyle(ChatFormatting.BLUE));
                for (WaterSampleData.Impurity impurity : waterSample.impurities()) {
                    tooltip.add(Component.translatable(
                        "tooltip.chemmod.impurity_entry",
                        Component.translatable("impurity.chemmod." + impurity.id()),
                        String.format(Locale.ROOT, "%.4f", impurity.ppm() / 10_000.0)
                    ).withStyle(ChatFormatting.DARK_GRAY));
                }
                if (!waterSample.factors().isEmpty()) {
                    tooltip.add(Component.translatable("tooltip.chemmod.environmental_factors")
                        .withStyle(ChatFormatting.DARK_AQUA));
                    for (String factor : waterSample.factors()) {
                        tooltip.add(Component.translatable(
                            "tooltip.chemmod.environmental_factor",
                            Component.translatable("water_factor.chemmod." + factor)
                        ).withStyle(ChatFormatting.DARK_GRAY));
                    }
                }
            }
            tooltip.add(Component.translatable(
                "tooltip.chemmod.molar_mass",
                String.format(Locale.ROOT, "%.3f", molecule.molarMass())
            ).withStyle(ChatFormatting.DARK_GRAY));
            AcidBaseProfile ab = AcidBaseEngine.classify(molecule);
            if (ab.getCharacter() != AcidBaseCharacter.NEUTRAL) {
                ChatFormatting abColor = switch (ab.getCharacter()) {
                    case STRONG_ACID, WEAK_ACID -> ChatFormatting.RED;
                    case STRONG_BASE, WEAK_BASE -> ChatFormatting.BLUE;
                    default -> ChatFormatting.LIGHT_PURPLE;
                };
                String metric = ab.getEstimatedPka() != null
                    ? String.format(Locale.ROOT, "pKa %.1f", ab.getEstimatedPka())
                    : (ab.getEstimatedPkb() != null
                        ? String.format(Locale.ROOT, "pKb %.1f", ab.getEstimatedPkb())
                        : "");
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.acid_base." + ab.getCharacter().name().toLowerCase(Locale.ROOT),
                    metric
                ).withStyle(abColor));
            }
            LewisProfile lewis = LewisAndSuperacidEngine.classify(molecule);
            if (lewis.getSuperStrength() == SuperStrengthClass.SUPERACID) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.lewis.superacid",
                    lewis.getHammettH0() != null ? String.format(Locale.ROOT, "H0 %.1f", lewis.getHammettH0()) : "H0 < -12"
                ).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
            } else if (lewis.getSuperStrength() == SuperStrengthClass.SUPERBASE) {
                tooltip.add(Component.translatable("tooltip.chemmod.lewis.superbase")
                    .withStyle(ChatFormatting.DARK_BLUE, ChatFormatting.BOLD));
            } else if (lewis.getRole() == LewisRole.LEWIS_ACID && ab.getCharacter() == AcidBaseCharacter.NEUTRAL) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.lewis.acid",
                    lewis.getHardness().name().toLowerCase(Locale.ROOT)
                ).withStyle(ChatFormatting.GOLD));
            } else if (lewis.getRole() == LewisRole.LEWIS_BASE && ab.getCharacter() == AcidBaseCharacter.NEUTRAL) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.lewis.base",
                    lewis.getHardness().name().toLowerCase(Locale.ROOT)
                ).withStyle(ChatFormatting.DARK_AQUA));
            }
            double tempK = vialTempK(stack);
            PhaseStateAssessment phase = PhaseDiagramEngine.evaluatePhase(molecule, tempK, 101_325.0);
            double refTempC = phase.getState() == AggregateState.SOLID
                ? (phase.getNormalMeltingPointK() - 273.15)
                : (phase.getNormalBoilingPointK() - 273.15);
            tooltip.add(Component.translatable(
                "tooltip.chemmod.phase." + phase.getState().name().toLowerCase(Locale.ROOT),
                String.format(Locale.ROOT, "%.0f", refTempC),
                Component.translatable("tooltip.chemmod.cohesion." + phase.getDominantForce().name().toLowerCase(Locale.ROOT))
            ).withStyle(ChatFormatting.GRAY));
            if (Math.abs(tempK - 293.15) > 1.0) {
                ChatFormatting tColor = tempK > 340.0 ? ChatFormatting.RED
                    : (tempK > 305.0 ? ChatFormatting.GOLD : ChatFormatting.AQUA);
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.vial.temperature",
                    String.format(Locale.ROOT, "%.1f", tempK - 273.15),
                    String.format(Locale.ROOT, "%.0f", tempK)
                ).withStyle(tColor));
            }
            LuminescenceProfile lum = LuminescenceEngine.evaluate(molecule, tempK);
            if (lum.getMechanism() != LuminescenceMechanism.NONE && lum.getWavelengthNm() != null) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.luminescence." + lum.getMechanism().name().toLowerCase(Locale.ROOT),
                    String.format(Locale.ROOT, "%.0f", lum.getWavelengthNm())
                ).withStyle(ChatFormatting.GREEN));
            }
            ElectromagnetismProfile em = ElectromagnetismMaterialEngine.evaluate(molecule, tempK, false);
            if (em.getConductivityClass() == ConductivityClass.METALLIC_CONDUCTOR
                || em.getConductivityClass() == ConductivityClass.SEMICONDUCTOR) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.em.conductivity." + em.getConductivityClass().name().toLowerCase(Locale.ROOT),
                    Component.translatable("tooltip.chemmod.em.magnetism." + em.getMagneticClass().name().toLowerCase(Locale.ROOT))
                ).withStyle(em.getMagneticClass() == MagneticClass.FERROMAGNETIC ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.DARK_AQUA));
            }
            VesselCompatibilityResult vesselCompat = VesselMaterialCompatibilityEngine.evaluate(
                VesselMaterial.BOROSILICATE_GLASS, molecule, tempK
            );
            if (vesselCompat.getSeverity() == CompatibilitySeverity.SEVERE_CORROSION) {
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.vessel.glass_incompatible",
                    vesselCompat.getReactionEquation() != null ? vesselCompat.getReactionEquation() : "SiO2 + HF"
                ).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            }
            var distinctElements = molecule.getGraph().getAtoms().stream()
                .map(a -> a.getElement())
                .collect(java.util.stream.Collectors.toMap(Element::getAtomicNumber, e -> e, (a, b) -> a));
            if (distinctElements.size() == 1) {
                Element el = distinctElements.values().iterator().next();
                int z = el.getAtomicNumber();
                Integer group = PeriodicLaw.groupOf(z);
                String groupStr = group != null ? group.toString() : "f/g";
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.periodic_info",
                    z,
                    PeriodicLaw.periodOf(z),
                    groupStr,
                    PeriodicLaw.blockOf(z).name().toLowerCase(Locale.ROOT)
                ).withStyle(ChatFormatting.DARK_AQUA));
                int aEst = Math.max(z, (int) Math.round(el.getAtomicMass()));
                NuclearStabilityAssessment nuc = NuclearStabilityModel.assess(z, aEst);
                if (nuc.getInIslandOfStability()) {
                    tooltip.add(Component.translatable(
                        "tooltip.chemmod.nuclear.island_of_stability",
                        z,
                        nuc.getNeutronNumberN()
                    ).withStyle(ChatFormatting.LIGHT_PURPLE));
                }
            }
            if (CommonSubstances.INSTANCE.findByCanonicalKey(molecule.canonicalKey()) != null) {
                var catalogDescriptor = ReferenceMoleculeCatalog.INSTANCE.describe(molecule.getGraph());
                for (String classId : catalogDescriptor.getClasses()) {
                    tooltip.add(Component.translatable(
                        "tooltip.chemmod.molecular_class",
                        Component.translatable("chemistry_class.chemmod." + classId)
                    ).withStyle(ChatFormatting.DARK_AQUA));
                }
                if (catalogDescriptor.getLongestCarbonChainLength() > 0) {
                    tooltip.add(Component.translatable(
                        "tooltip.chemmod.carbon_chain_length",
                        catalogDescriptor.getLongestCarbonChainLength()
                    ).withStyle(ChatFormatting.DARK_AQUA));
                }
                if (catalogDescriptor.getSolubility() != io.github.antonovichkorp.chemmod.core.chemistry.CatalogSolubility.UNKNOWN) {
                    tooltip.add(Component.translatable(
                        "tooltip.chemmod.solubility." + catalogDescriptor.getSolubility().name().toLowerCase(Locale.ROOT)
                    ).withStyle(ChatFormatting.DARK_GRAY));
                }
            }
            if (flag.isAdvanced()) {
                tooltip.add(Component.translatable("tooltip.chemmod.schema", contents.schemaVersion())
                    .withStyle(ChatFormatting.DARK_GRAY));
                tooltip.add(Component.translatable("tooltip.chemmod.structure", contents.structuralWitness())
                    .withStyle(ChatFormatting.DARK_GRAY));
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.canonical_id",
                    contents.canonicalKey()
                ).withStyle(ChatFormatting.DARK_GRAY));
            } else {
                tooltip.add(Component.translatable("tooltip.chemmod.hold_shift")
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
            }
        } catch (Exception exception) {
            tooltip.add(Component.translatable("tooltip.chemmod.invalid", exception.getMessage())
                .withStyle(ChatFormatting.RED));
        }
    }

    private static void appendMixtureTooltip(
        MixtureContents mixture,
        List<Component> tooltip,
        TooltipFlag flag
    ) {
        tooltip.add(Component.translatable("tooltip.chemmod.mixture", mixture.parts().size())
            .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable(
            "tooltip.chemmod.amount",
            String.format(Locale.ROOT, "%.6f", mixture.totalMicromoles() / 1_000_000.0)
        ).withStyle(ChatFormatting.GRAY));
        for (MixtureContents.MixturePart part : mixture.parts()) {
            Molecule molecule = part.molecule();
            tooltip.add(Component.translatable(
                "tooltip.chemmod.mixture.component",
                molecule.formula(),
                String.format(Locale.ROOT, "%.6f", part.micromoles() / 1_000_000.0)
            ).withStyle(ChatFormatting.DARK_GRAY));
            if (flag.isAdvanced()) {
                tooltip.add(Component.translatable("tooltip.chemmod.mixture.component_key", part.canonicalKey())
                    .withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    public static double vialTempK(ItemStack stack) {
        Integer mk = stack.get(ChemComponents.MATERIAL_TEMPERATURE.get());
        return mk != null && mk > 0 ? mk / 1000.0 : 293.15;
    }

    public static void setVialTempK(ItemStack stack, double tempK) {
        if (Math.abs(tempK - 293.15) <= 0.5) {
            stack.remove(ChemComponents.MATERIAL_TEMPERATURE.get());
        } else {
            stack.set(ChemComponents.MATERIAL_TEMPERATURE.get(), Math.max(10_000, (int) Math.round(tempK * 1000.0)));
        }
    }

    private static double detectNearbyHeatSourceWatts(ServerLevel level, BlockPos center) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        double maxWatts = 0.0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    p.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    var state = level.getBlockState(p);
                    if (state.is(net.minecraft.world.level.block.Blocks.LAVA)) {
                        maxWatts = Math.max(maxWatts, 1400.0);
                    } else if (state.is(net.minecraft.world.level.block.Blocks.FIRE)
                        || state.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)
                        || state.is(net.minecraft.world.level.block.Blocks.CAMPFIRE)) {
                        maxWatts = Math.max(maxWatts, 650.0);
                    } else if (state.hasProperty(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)
                        && state.getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)) {
                        maxWatts = Math.max(maxWatts, 450.0);
                    }
                }
            }
        }
        return maxWatts;
    }

    /**
     * Evaluates live in-vial chemistry for MIXTURE vials (from first principles — ZERO lookup tables):
     *  1) Radical halogenation: ANY alkane + Cl2/Br2 (under UV sunlight or heat) or F2 (spontaneous);
     *  2) Acid-base neutralization: ANY Acid + Base via AcidBaseEngine -> H2O + heat;
     *  3) Active metal + water via PeriodicInorganicEngine -> H2↑ + heat.
     */
    private static void tryReactMixtureInVial(ServerLevel level, Player player, ItemStack stack, MixtureContents mix) {
        var parts = mix.parts();
        if (parts.size() < 2) return;

        // 1. Radical halogenation of any alkane (e.g. C4H10 + Cl2 -(hν)-> C4H9Cl + HCl)
        MixtureContents.MixturePart halogen = null;
        MixtureContents.MixturePart alkane = null;
        MixtureContents.MixturePart acid = null;
        MixtureContents.MixturePart base = null;
        MixtureContents.MixturePart water = null;
        MixtureContents.MixturePart reactiveMetal = null;

        for (var part : parts) {
            Molecule m = part.molecule();
            String f = m.formula();
            if (f.equals("F2") || f.equals("Cl2") || f.equals("Br2")) halogen = part;
            else if (isAlkane(m)) alkane = part;
            if (f.equals("H2O")) water = part;
            else if (PeriodicInorganicEngine.reactWithWater(m, 1.0, 298.15) != null) reactiveMetal = part;

            AcidBaseProfile ab = AcidBaseEngine.classify(m);
            if (ab.getCharacter() == AcidBaseCharacter.STRONG_ACID || ab.getCharacter() == AcidBaseCharacter.WEAK_ACID) {
                acid = part;
            } else if (ab.getCharacter() == AcidBaseCharacter.STRONG_BASE || ab.getCharacter() == AcidBaseCharacter.WEAK_BASE) {
                base = part;
            }
        }

        double tempK = vialTempK(stack);
        double uv = io.github.antonovichkorp.chemmod.integration.SolarIrradianceAdapter.uvTransmissionFraction(level, player.blockPosition().above());

        if (halogen != null && alkane != null && (halogen.molecule().formula().equals("F2") || uv > 0.05 || tempK > 450.0)) {
            long reactedU = Math.min(halogen.micromoles(), alkane.micromoles());
            if (reactedU > 0L) {
                String halSym = halogen.molecule().getGraph().getAtoms().get(0).getElement().getSymbol();
                Molecule haloAlkane;
                try {
                    haloAlkane = Molecule.Companion.fromSMILESlike(alkane.molecule().structuralWitness() + halSym);
                    if (!haloAlkane.validate().isEmpty()) return;
                } catch (Throwable t) {
                    return;
                }
                Molecule hx = Molecule.Companion.fromSMILESlike(halSym);
                java.util.List<io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion> out = new java.util.ArrayList<>();
                for (var p : parts) {
                    long rem = p.micromoles();
                    if (p == halogen || p == alkane) rem -= reactedU;
                    if (rem > 0L) out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(p.molecule(), rem));
                }
                out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(haloAlkane, reactedU));
                out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(hx, reactedU));
                VialContentsState.fromMolecularMixture(new io.github.antonovichkorp.chemmod.core.mixture.MolecularMixture(out)).applyTo(stack);
                setVialTempK(stack, tempK + (halogen.molecule().formula().equals("F2") ? 140.0 : 45.0));
                level.playSound(null, player.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8F, 1.3F);
                player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                    "[Реакция в колбе] %s + %s %s %s + %s",
                    alkane.molecule().formula(), halogen.molecule().formula(),
                    halogen.molecule().formula().equals("F2") ? "->" : "—(hν)->",
                    haloAlkane.formula(), hx.formula()
                )).withStyle(ChatFormatting.AQUA), true);
                return;
            }
        }

        // 2. Acid + Base neutralization in vial -> H2O + exotherm
        if (acid != null && base != null) {
            long reactedU = Math.min(acid.micromoles(), base.micromoles());
            if (reactedU > 0L) {
                Molecule h2o = Molecule.Companion.fromSMILESlike("O");
                java.util.List<io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion> out = new java.util.ArrayList<>();
                for (var p : parts) {
                    long rem = p.micromoles();
                    if (p == acid || p == base) rem -= reactedU;
                    if (rem > 0L) out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(p.molecule(), rem));
                }
                out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(h2o, reactedU));
                VialContentsState.fromMolecularMixture(new io.github.antonovichkorp.chemmod.core.mixture.MolecularMixture(out)).applyTo(stack);
                setVialTempK(stack, tempK + 38.0);
                level.playSound(null, player.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7F, 1.2F);
                player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                    "[Нейтрализация] %s + %s -> H2O + соль (ΔT=+38 K)",
                    acid.molecule().formula(), base.molecule().formula()
                )).withStyle(ChatFormatting.GREEN), true);
                return;
            }
        }

        // 3. Active metal + Water in vial -> live Periodic Law reaction!
        if (reactiveMetal != null && water != null) {
            double moles = Math.min(reactiveMetal.micromoles(), water.micromoles()) / 1_000_000.0;
            LiveInorganicReaction outcome = PeriodicInorganicEngine.reactWithWater(reactiveMetal.molecule(), moles, tempK);
            if (outcome != null) {
                WorldChemistryEvents.executeLiveWaterReaction(level, player.blockPosition(),
                    player.getX(), player.getEyeY() - 0.2, player.getZ(), outcome);
                stack.remove(ChemComponents.MIXTURE.get());
                stack.remove(ChemComponents.SUBSTANCE.get());
                return;
            }
        }

        // 4. Live Aqueous Ionic Exchange (Double Displacement / Metathesis: AB + CD -> AD↓ + CB)
        //    and Coordination Complex Formation (M + k L -> [M(L)k]) between ANY pair in the vial!
        for (int i = 0; i < parts.size(); i++) {
            for (int j = i + 1; j < parts.size(); j++) {
                var p1 = parts.get(i);
                var p2 = parts.get(j);

                // 4a. Coordination complex (e.g. CuSO4 + NH3 -> [Cu(NH3)4]2+, Al(OH)3 + NaOH -> [Al(OH)4]-)
                var complex = io.github.antonovichkorp.chemmod.core.chemistry.IonicMetathesisAndComplexEngine
                    .evaluateComplexFormation(p1.molecule(), p2.molecule());
                if (complex == null) {
                    complex = io.github.antonovichkorp.chemmod.core.chemistry.IonicMetathesisAndComplexEngine
                        .evaluateComplexFormation(p2.molecule(), p1.molecule());
                }
                if (complex != null && complex.getForms()) {
                    PacketDistributor.sendToPlayersNear(
                        level, null, player.getX(), player.getEyeY() - 0.2, player.getZ(), 24.0,
                        new ChemicalReactionEffectPayload(
                            ChemicalReactionEffectPayload.EffectKind.THERMAL_EFFERVESCENCE,
                            player.getX(), player.getEyeY() - 0.2, player.getZ(),
                            0.9F, complex.getSolutionRgb(), complex.getSolutionRgb()
                        )
                    );
                    if (player.tickCount % 80 == 0) {
                        player.displayClientMessage(Component.literal("[Комплекс] " + complex.getEquation())
                            .withStyle(ChatFormatting.AQUA), true);
                    }
                    return;
                }

                // 4b. Ionic metathesis precipitation (e.g. AgNO3 + NaCl -> AgCl↓ + NaNO3)
                var meta = io.github.antonovichkorp.chemmod.core.chemistry.IonicMetathesisAndComplexEngine
                    .evaluateIonicMetathesis(p1.molecule(), p2.molecule());
                if (meta != null && meta.getOccurs()) {
                    long reactedU = Math.min(p1.micromoles(), p2.micromoles());
                    Molecule pptMol;
                    try {
                        pptMol = Molecule.Companion.fromSMILESlike(meta.getPrecipitateSmiles());
                        if (!pptMol.validate().isEmpty()) continue;
                    } catch (Throwable t) {
                        continue;
                    }
                    java.util.List<io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion> out = new java.util.ArrayList<>();
                    for (var p : parts) {
                        long rem = p.micromoles();
                        if (p == p1 || p == p2) rem -= reactedU;
                        if (rem > 0L) out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(p.molecule(), rem));
                    }
                    out.add(new io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion(pptMol, reactedU));
                    VialContentsState.fromMolecularMixture(new io.github.antonovichkorp.chemmod.core.mixture.MolecularMixture(out)).applyTo(stack);
                    PacketDistributor.sendToPlayersNear(
                        level, null, player.getX(), player.getEyeY() - 0.2, player.getZ(), 24.0,
                        new ChemicalReactionEffectPayload(
                            ChemicalReactionEffectPayload.EffectKind.PRECIPITATE_FALLOUT,
                            player.getX(), player.getEyeY() - 0.2, player.getZ(),
                            1.0F, meta.getPrecipitateRgb(), 0xF8FAFC
                        )
                    );
                    level.playSound(null, player.blockPosition(), SoundEvents.BREWING_STAND_BREW, SoundSource.PLAYERS, 0.7F, 1.2F);
                    player.displayClientMessage(Component.literal("[Ионный обмен] " + meta.getEquation())
                        .withStyle(ChatFormatting.GOLD), true);
                    return;
                }
            }
        }
    }

    private static boolean isAlkane(Molecule mol) {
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
}
