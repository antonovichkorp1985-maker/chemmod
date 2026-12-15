package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.CommonSubstance;
import io.github.antonovichkorp.chemmod.core.CommonSubstances;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseCharacter;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseProfile;
import io.github.antonovichkorp.chemmod.core.chemistry.LewisAndSuperacidEngine;
import io.github.antonovichkorp.chemmod.core.chemistry.LewisProfile;
import io.github.antonovichkorp.chemmod.core.chemistry.LewisRole;
import io.github.antonovichkorp.chemmod.core.chemistry.ReferenceMoleculeCatalog;
import io.github.antonovichkorp.chemmod.core.chemistry.SuperStrengthClass;
import io.github.antonovichkorp.chemmod.core.gas.Atmosphere;
import io.github.antonovichkorp.chemmod.core.model.Element;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.core.phase.AtmosphericPhaseEstimateModel;
import io.github.antonovichkorp.chemmod.core.phase.Phase;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityAssessment;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityModel;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.integration.WaterFluidAdapters;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;
import java.util.Locale;

public final class SubstanceVialItem extends Item {
    public SubstanceVialItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        InteractionResultHolder<ItemStack> mixing = tryMixWithOppositeHand(level, player, hand, held);
        if (mixing != null) return mixing;
        if (held.has(ChemComponents.SUBSTANCE.get())) {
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

        // 2. Check venting a gas into WorldGasField (phase derived from graph, never a substance table)
        if (isAmbientGas(level, player, molecule)) {
            if (level instanceof ServerLevel serverLevel) {
                WorldGasField gas = serverLevel.getData(ChemAttachments.GAS_FIELD.get());
                BlockPos pos = player.blockPosition();
                gas.releaseMolecules(pos, java.util.Map.of(molecule, moles));
                serverLevel.sendParticles(
                    ParticleTypes.CLOUD,
                    player.getX(), player.getEyeY() - 0.2, player.getZ(),
                    10, 0.25, 0.2, 0.25, 0.04
                );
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
                WorldChemistryEvents.checkAndExplodeCell(serverLevel, gas, pos);
                consumeOrEmptyVial(player, hand, held);
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }
        return null;
    }

    private static boolean isAmbientGas(Level level, Player player, Molecule molecule) {
        try {
            double alt = Math.max(0.0, player.getY() - level.getSeaLevel());
            var estimate = AtmosphericPhaseEstimateModel.INSTANCE.at(molecule, Atmosphere.EARTH, alt, "Earth ISA");
            if (estimate.getVerdict().getPhase() == Phase.GAS) return true;
        } catch (IllegalArgumentException ignored) {
            // Fall through to periodic/boiling check for elements without a full Antoine curve
        }
        var props = molecule.properties();
        if (props.getBoilingPointC() != null && props.getBoilingPointC() < 25.0) {
            return true;
        }
        // Monatomic noble gases (Group 18) and light diatomics (H2, N2, O2, F2, Cl2) are gases at STP
        var atoms = molecule.getGraph().getAtoms();
        if (atoms.size() == 1) {
            return PeriodicLaw.family(atoms.get(0).getElement()) == io.github.antonovichkorp.chemmod.core.periodic.ElementFamily.NOBLE_GAS;
        }
        if (atoms.size() == 2 && atoms.get(0).getElement().getAtomicNumber() == atoms.get(1).getElement().getAtomicNumber()) {
            int z = atoms.get(0).getElement().getAtomicNumber();
            return z == 1 || z == 7 || z == 8 || z == 9 || z == 17;
        }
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
        if (!player.isShiftKeyDown()) return null;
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
            player.displayClientMessage(Component.translatable("message.chemmod.mixture.mixed"), true);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 0.8F, 1.0F);
        }
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide);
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
}
