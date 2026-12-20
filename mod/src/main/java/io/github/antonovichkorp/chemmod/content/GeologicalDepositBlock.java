package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.mixture.MolecularMixture;
import io.github.antonovichkorp.chemmod.core.periodic.GeologicalVeinProvince;
import io.github.antonovichkorp.chemmod.core.periodic.GeothermalState;
import io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine;
import io.github.antonovichkorp.chemmod.core.periodic.VeinLayerRole;
import io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.world.FundamentalScienceLogger;
import io.github.antonovichkorp.chemmod.world.WorldChemistryEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Natural underground geological deposit block (crude oil seam, pressurized natural gas pocket,
 * or concentrated GregTech-style paragenetic mineral vein bed).
 *
 * - Right-clicking with an empty hand performs a live geological assay (paragenesis, geothermal T/P).
 * - Right-clicking with an empty Substance Vial samples a realistic multi-component natural ore
 *   or hydrocarbon mixture directly into the vial.
 * - Breaking or tapping pressurized oil/gas vents CH4 / C2H6 / H2S scaled by depth pore pressure
 *   into WorldGasField (real underground firedamp hazard near torches/flames).
 */
public final class GeologicalDepositBlock extends Block {
    public enum DepositKind {
        CRUDE_OIL,
        NATURAL_GAS,
        MINERAL_EVAPORITE
    }

    private final DepositKind kind;

    public GeologicalDepositBlock(DepositKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public DepositKind depositKind() {
        return kind;
    }

    @Override
    protected InteractionResult useWithoutItem(
        BlockState state,
        Level level,
        BlockPos pos,
        Player player,
        BlockHitResult hit
    ) {
        if (level instanceof ServerLevel serverLevel) {
            GeothermalState geo = ProceduralMineralogyEngine.geothermalAt(pos.getY(), 288.15);
            double tempC = geo.getRockTemperatureK() - 273.15;
            if (kind == DepositKind.MINERAL_EVAPORITE) {
                GeologicalVeinProvince p = ProceduralMineralogyEngine.veinProvinceAt(
                    pos.getX(), pos.getY(), pos.getZ(), serverLevel.getSeed());
                VeinLayerRole role = ProceduralMineralogyEngine.layerRoleAt(
                    pos.getX(), pos.getY(), pos.getZ(), serverLevel.getSeed());
                player.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                    "[Geology] Жила (%d,%d,%d) | Зона: %s | Слой: %s\n"
                        + "  Парагенезис: Осн. %s (%s) + Втор. %s + Порода %s + Примесь %s\n"
                        + "  Геотермия: %.1f °C (%.0f K) | Литостатич. P: %.1f МПа",
                    p.getProvinceX(), p.getProvinceY(), p.getProvinceZ(), p.getZone().name(), role.name(),
                    p.getPrimary().getMolecule().formula(), p.getPrimary().getMineralFamily(),
                    p.getSecondary().getMolecule().formula(),
                    p.getBetween().getMolecule().formula(),
                    p.getSporadic().getMolecule().formula(),
                    tempC, geo.getRockTemperatureK(), geo.getLithostaticPressureMPa()
                )).withStyle(ChatFormatting.AQUA));
            } else if (kind == DepositKind.CRUDE_OIL) {
                player.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                    "[Geology] Нефтяной пласт (антиклиналь) | T=%.1f °C | P_пор=%.1f МПа | P_лит=%.1f МПа",
                    tempC, geo.getHydrostaticPressureMPa(), geo.getLithostaticPressureMPa()
                )).withStyle(ChatFormatting.GOLD));
            } else {
                player.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                    "[Geology] Газовая шапка под давлением (CH4/C2H6/H2S) | T=%.1f °C | P_пор=%.1f МПа — ОПАСНОСТЬ ВЫБРОСА!",
                    tempC, geo.getHydrostaticPressureMPa()
                )).withStyle(ChatFormatting.YELLOW));
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected ItemInteractionResult useItemOn(
        ItemStack stack,
        BlockState state,
        Level level,
        BlockPos pos,
        Player player,
        InteractionHand hand,
        BlockHitResult hit
    ) {
        if (!stack.is(ChemItems.SUBSTANCE_VIAL.get())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.has(ChemComponents.SUBSTANCE.get()) || stack.has(ChemComponents.MIXTURE.get())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level instanceof ServerLevel serverLevel) {
            ItemStack sampled = sampleForPosition(serverLevel, pos);
            if (stack.getCount() == 1 && !player.getAbilities().instabuild) {
                player.setItemInHand(hand, sampled);
            } else {
                if (!player.getAbilities().instabuild) stack.shrink(1);
                if (!player.getInventory().add(sampled)) player.drop(sampled, false);
            }
            GeothermalState geo = ProceduralMineralogyEngine.geothermalAt(pos.getY(), 288.15);
            double pressureScale = Math.max(1.0, Math.min(4.0, geo.getHydrostaticPressureMPa() / 2.5));
            if (kind == DepositKind.NATURAL_GAS) {
                ventGasPocket(serverLevel, pos, 3.0 * pressureScale);
                player.displayClientMessage(
                    Component.translatable("message.chemmod.geology.gas_vented").withStyle(ChatFormatting.YELLOW),
                    true
                );
            } else if (kind == DepositKind.CRUDE_OIL) {
                ventGasPocket(serverLevel, pos, 0.4 * pressureScale);
                player.displayClientMessage(
                    Component.translatable("message.chemmod.geology.oil_sampled").withStyle(ChatFormatting.GOLD),
                    true
                );
            } else {
                player.displayClientMessage(
                    Component.translatable("message.chemmod.geology.mineral_sampled").withStyle(ChatFormatting.AQUA),
                    true
                );
            }
            serverLevel.playSound(null, pos, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 1.0F, 0.9F);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level instanceof ServerLevel serverLevel) {
            GeothermalState geo = ProceduralMineralogyEngine.geothermalAt(pos.getY(), 288.15);
            double pressureScale = Math.max(1.0, Math.min(4.0, geo.getHydrostaticPressureMPa() / 2.5));
            if (kind == DepositKind.NATURAL_GAS) {
                ventGasPocket(serverLevel, pos, 8.0 * pressureScale);
            } else if (kind == DepositKind.CRUDE_OIL) {
                ventGasPocket(serverLevel, pos, 1.2 * pressureScale);
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    private ItemStack sampleForPosition(ServerLevel level, BlockPos pos) {
        return switch (kind) {
            case CRUDE_OIL -> {
                // Realistic multi-cut crude oil mixture (naphtha + gasoline + kerosene + diesel)
                Map<Molecule, Long> cuts = new LinkedHashMap<>();
                boolean deeper = pos.getY() < -16;
                cuts.put(Molecule.Companion.fromSMILESlike("CCCCCC"), deeper ? 150_000L : 250_000L);
                cuts.put(Molecule.Companion.fromSMILESlike("CCCCCCCC"), deeper ? 250_000L : 350_000L);
                cuts.put(Molecule.Companion.fromSMILESlike("CCCCCCCCCCCC"), deeper ? 300_000L : 250_000L);
                cuts.put(Molecule.Companion.fromSMILESlike("CCCCCCCCCCCCCCCC"), deeper ? 300_000L : 150_000L);
                yield vialFromMergedPortions(cuts);
            }
            case NATURAL_GAS -> {
                Map<Molecule, Long> gasMix = new LinkedHashMap<>();
                gasMix.put(Molecule.Companion.fromSMILESlike("C"), 850_000L);
                gasMix.put(Molecule.Companion.fromSMILESlike("CC"), 120_000L);
                gasMix.put(Molecule.Companion.fromSMILESlike("S"), 30_000L);
                yield vialFromMergedPortions(gasMix);
            }
            case MINERAL_EVAPORITE -> {
                // Realistic paragenetic ore mixture from the regional 3x3-chunk GregTech-style vein province
                GeologicalVeinProvince province = ProceduralMineralogyEngine.veinProvinceAt(
                    pos.getX(), pos.getY(), pos.getZ(), level.getSeed());
                VeinLayerRole role = ProceduralMineralogyEngine.layerRoleAt(
                    pos.getX(), pos.getY(), pos.getZ(), level.getSeed());
                Molecule dominant = switch (role) {
                    case PRIMARY -> province.getPrimary().getMolecule();
                    case SECONDARY -> province.getSecondary().getMolecule();
                    case BETWEEN -> province.getBetween().getMolecule();
                    case SPORADIC -> province.getSporadic().getMolecule();
                };
                Map<Molecule, Long> oreMix = new LinkedHashMap<>();
                addPortion(oreMix, dominant, 620_000L);
                addPortion(oreMix, province.getPrimary().getMolecule(), 160_000L);
                addPortion(oreMix, province.getSecondary().getMolecule(), 120_000L);
                addPortion(oreMix, province.getBetween().getMolecule(), 100_000L);
                yield vialFromMergedPortions(oreMix);
            }
        };
    }

    private static void addPortion(Map<Molecule, Long> target, Molecule mol, long micromoles) {
        for (Map.Entry<Molecule, Long> entry : target.entrySet()) {
            if (entry.getKey().canonicalKey().equals(mol.canonicalKey())) {
                entry.setValue(entry.getValue() + micromoles);
                return;
            }
        }
        target.put(mol, micromoles);
    }

    private static ItemStack vialFromMergedPortions(Map<Molecule, Long> merged) {
        List<MolecularPortion> portions = new ArrayList<>();
        for (Map.Entry<Molecule, Long> entry : merged.entrySet()) {
            if (entry.getValue() > 0L) {
                portions.add(new MolecularPortion(entry.getKey(), entry.getValue()));
            }
        }
        if (portions.size() == 1) {
            MolecularPortion only = portions.get(0);
            return ChemItems.vialFromStructure(only.getMolecule().structuralWitness(), only.getMicromoles(), 1_000_000);
        }
        return ChemItems.vialFromMolecularMixture(new MolecularMixture(portions));
    }

    private void ventGasPocket(ServerLevel level, BlockPos pos, double totalMoles) {
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        Map<Molecule, Double> release = new LinkedHashMap<>();
        release.put(Molecule.Companion.fromSMILESlike("C"), totalMoles * 0.85);   // CH4 (firedamp)
        release.put(Molecule.Companion.fromSMILESlike("CC"), totalMoles * 0.12);  // C2H6
        release.put(Molecule.Companion.fromSMILESlike("S"), totalMoles * 0.03);   // Trace H2S sour gas
        gas.releaseMolecules(pos, release);
        level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.1F, 1.4F);
        FundamentalScienceLogger.log("GEOLOGY_GAS", String.format(Locale.ROOT,
            "kind=%s vented %.2f mol (CH4/C2H6/H2S) at (%d,%d,%d)",
            kind.name(), totalMoles, pos.getX(), pos.getY(), pos.getZ()));
        // If a torch or open flame is nearby in the mine shaft, ignite firedamp immediately!
        if (WorldChemistryEvents.hasIgnitionSourceNearby(level, pos)) {
            WorldChemistryEvents.checkAndExplodeCell(level, gas, pos);
        }
    }
}
