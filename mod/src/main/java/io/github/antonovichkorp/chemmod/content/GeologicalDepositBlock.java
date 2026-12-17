package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.PetroleumRefiningEngine;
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
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Natural underground geological deposit block (crude oil seam, pressurized natural gas pocket,
 * or chemical mineral evaporite/vein bed).
 *
 * - Right-clicking with an empty Substance Vial samples the deposit directly into a vial.
 * - Breaking or tapping a NATURAL_GAS pocket vents real pressurized CH4 / C2H6 / H2S into
 *   WorldGasField (real underground firedamp hazard near torches/flames!).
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
            ItemStack sampled = sampleForPosition(pos);
            if (stack.getCount() == 1 && !player.getAbilities().instabuild) {
                player.setItemInHand(hand, sampled);
            } else {
                if (!player.getAbilities().instabuild) stack.shrink(1);
                if (!player.getInventory().add(sampled)) player.drop(sampled, false);
            }
            if (kind == DepositKind.NATURAL_GAS) {
                ventGasPocket(serverLevel, pos, 3.0);
                player.displayClientMessage(
                    Component.translatable("message.chemmod.geology.gas_vented").withStyle(ChatFormatting.YELLOW),
                    true
                );
            } else if (kind == DepositKind.CRUDE_OIL) {
                ventGasPocket(serverLevel, pos, 0.4);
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
            if (kind == DepositKind.NATURAL_GAS) {
                ventGasPocket(serverLevel, pos, 8.0);
            } else if (kind == DepositKind.CRUDE_OIL) {
                ventGasPocket(serverLevel, pos, 1.2);
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    private ItemStack sampleForPosition(BlockPos pos) {
        return switch (kind) {
            case CRUDE_OIL -> {
                // Realistic crude oil hydrocarbon fraction selected by stratum depth
                int hash = Math.floorMod(pos.getX() * 31 + pos.getY() * 17 + pos.getZ() * 13, 4);
                String smiles = switch (hash) {
                    case 0 -> "CCCCCC";             // Light naphtha (hexane)
                    case 1 -> "CCCCCCCC";           // Gasoline cut (octane)
                    case 2 -> "CCCCCCCCCCCC";       // Kerosene cut (dodecane)
                    default -> "CCCCCCCCCCCCCCCC";  // Diesel cut (hexadecane)
                };
                yield ChemItems.vialFromStructure(smiles, 1_000_000L, 950_000);
            }
            case NATURAL_GAS -> ChemItems.vialFromStructure("C", 1_000_000L, 920_000); // Methane-rich natural gas
            case MINERAL_EVAPORITE -> {
                // Depth-stratified chemical minerals: shallow evaporites (NaCl/KCl/CaCO3) -> deeper sulfur/MnO2/SiO2
                int idx = Math.floorMod(pos.getX() * 19 + pos.getY() * 7 + pos.getZ() * 23, 6);
                String smiles = switch (idx) {
                    case 0 -> "[Na+].[Cl-]";                  // Halite (rock salt)
                    case 1 -> "[K+].[Cl-]";                   // Sylvite
                    case 2 -> "[Ca+2].[O-]C(=O)[O-]";         // Calcite / limestone
                    case 3 -> "[S]";                          // Native sulfur
                    case 4 -> "O=[Mn]=O";                     // Pyrolusite (MnO2)
                    default -> "O=[Si]=O";                    // Quartz (SiO2)
                };
                yield ChemItems.vialFromStructure(smiles, 1_000_000L, 980_000);
            }
        };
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
