package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.physics.ConductorScale;
import io.github.antonovichkorp.chemmod.core.physics.NanoscaleWireAssessment;
import io.github.antonovichkorp.chemmod.integration.TfcClimateAdapter;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;

/**
 * Thin sub-block / pixel-level conductive wire & nanoscale chip interconnect surface.
 *
 * - Right-click toggles individual 1/16-block pixels (16x16 grid) where the player aimed.
 * - Shift + Right-click cycles physical fabrication scale (62.5 mm pixel -> 1 mm PCB -> 10 um ->
 *   1 um -> 100 nm -> 14 nm -> 7 nm -> 3 nm) and displays real Fuchs-Sondheimer + Landauer physics.
 */
public final class WireTraceBlock extends Block implements EntityBlock {
    private static final VoxelShape FLAT_TRACE_SHAPE = Block.box(0.0, 0.0, 0.0, 16.0, 1.0, 16.0);

    public WireTraceBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WireTraceBlockEntity(pos, state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return FLAT_TRACE_SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof WireTraceBlockEntity be)) return InteractionResult.PASS;

        double tempK = level instanceof ServerLevel sl
            ? TfcClimateAdapter.ambientTemperatureKelvin(sl, pos)
            : 293.15;

        if (player.isShiftKeyDown()) {
            ConductorScale next = be.cycleManualScale();
            NanoscaleWireAssessment a = be.evaluate(tempK);
            player.displayClientMessage(
                Component.translatable(
                    "message.chemmod.wire_trace.scale",
                    a.getElementSymbol(),
                    next.getDisplayLabelRu(),
                    formatResistance(a.getResistanceOhms()),
                    formatCurrent(a.getMaxSafeCurrentAmps()),
                    a.getRegime().name()
                ).withStyle(ChatFormatting.AQUA),
                true
            );
            return InteractionResult.CONSUME;
        }

        Vec3 rel = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        int u = (int) Math.floor(Math.max(0.0, Math.min(0.9999, rel.x)) * 16.0);
        int v = (int) Math.floor(Math.max(0.0, Math.min(0.9999, rel.z)) * 16.0);
        boolean added = be.togglePixel(u, v);
        NanoscaleWireAssessment a = be.evaluate(tempK);
        player.displayClientMessage(
            Component.translatable(
                "message.chemmod.wire_trace.pixel",
                u, v,
                added ? "+" : "-",
                be.activePixelCount(),
                formatResistance(a.getResistanceOhms()),
                String.format(Locale.ROOT, "%.2f", a.getEffectiveResistivityOhmM() / Math.max(1e-30, a.getBulkResistivityOhmM()))
            ).withStyle(added ? ChatFormatting.GOLD : ChatFormatting.GRAY),
            true
        );
        return InteractionResult.CONSUME;
    }

    private static String formatResistance(double ohms) {
        if (ohms >= 1.0e6) return String.format(Locale.ROOT, "%.2f MΩ", ohms / 1.0e6);
        if (ohms >= 1.0e3) return String.format(Locale.ROOT, "%.2f kΩ", ohms / 1.0e3);
        if (ohms >= 1.0) return String.format(Locale.ROOT, "%.2f Ω", ohms);
        if (ohms >= 1.0e-3) return String.format(Locale.ROOT, "%.2f mΩ", ohms * 1.0e3);
        return String.format(Locale.ROOT, "%.2e Ω", ohms);
    }

    private static String formatCurrent(double amps) {
        if (amps >= 1.0) return String.format(Locale.ROOT, "%.2f A", amps);
        if (amps >= 1.0e-3) return String.format(Locale.ROOT, "%.2f mA", amps * 1.0e3);
        if (amps >= 1.0e-6) return String.format(Locale.ROOT, "%.2f µA", amps * 1.0e6);
        return String.format(Locale.ROOT, "%.2f nA", amps * 1.0e9);
    }
}
