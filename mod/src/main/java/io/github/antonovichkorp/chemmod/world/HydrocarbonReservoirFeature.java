package io.github.antonovichkorp.chemmod.world;

import com.mojang.serialization.Codec;
import io.github.antonovichkorp.chemmod.content.ChemBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Realistic anticlinal hydrocarbon reservoir dome.
 *
 * By fluid buoyancy (ρ_gas << ρ_oil << ρ_brine), a single concentrated petroleum trap contains:
 *  - Upper gas cap: pressurized natural gas (CH4 / C2H6 / H2S) -> chemmod:natural_gas_pocket
 *  - Middle oil leg: thick crude oil seam -> chemmod:oil_shale_deposit
 *  - Lower brine/evaporite seal: mineral salt bed -> chemmod:mineral_evaporite_deposit
 */
public final class HydrocarbonReservoirFeature extends Feature<NoneFeatureConfiguration> {
    public HydrocarbonReservoirFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        RandomSource random = context.random();

        int rx = 8 + random.nextInt(5);  // 8..12 (16..24 blocks diameter)
        int rz = 8 + random.nextInt(5);
        int ry = 4 + random.nextInt(3);  // 4..6  (8..12 blocks dome height)

        BlockState gasState = ChemBlocks.NATURAL_GAS_POCKET.get().defaultBlockState();
        BlockState oilState = ChemBlocks.OIL_SHALE_DEPOSIT.get().defaultBlockState();
        BlockState brineState = ChemBlocks.MINERAL_EVAPORITE_DEPOSIT.get().defaultBlockState();

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int placed = 0;

        for (int dx = -rx; dx <= rx; dx++) {
            double nx = (double) dx / rx;
            for (int dz = -rz; dz <= rz; dz++) {
                double nz = (double) dz / rz;
                double horizDistSq = nx * nx + nz * nz;
                if (horizDistSq > 1.05) continue;

                // Anticlinal dome arch: center rises higher than the flanks
                int domeArch = (int) Math.round((1.0 - Math.min(1.0, horizDistSq)) * 2.0);
                for (int dy = -ry; dy <= ry; dy++) {
                    double ny = (double) dy / ry;
                    double ellip = horizDistSq + ny * ny;
                    if (ellip > 1.0) continue;
                    if (ellip > 0.75 && random.nextFloat() > 0.72F) continue;

                    int wy = origin.getY() + dy + domeArch;
                    if (wy < level.getMinBuildHeight() + 2 || wy >= level.getMaxBuildHeight() - 2) continue;

                    cursor.set(origin.getX() + dx, wy, origin.getZ() + dz);
                    if (!GeologicalVeinFeature.isReplaceableRock(level.getBlockState(cursor))) continue;

                    // Buoyancy stratification: gas cap (top), crude oil leg (middle), brine evaporite (bottom)
                    BlockState target;
                    if (ny >= 0.35) {
                        target = gasState;
                    } else if (ny >= -0.55) {
                        target = oilState;
                    } else {
                        target = brineState;
                    }
                    level.setBlock(cursor, target, 2);
                    placed++;
                }
            }
        }
        return placed > 0;
    }
}
