package io.github.antonovichkorp.chemmod.world;

import com.mojang.serialization.Codec;
import io.github.antonovichkorp.chemmod.content.ChemBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * GregTech-style concentrated geological ore vein feature.
 *
 * Generates a large, regionally coherent, tilted ore lens (18–28 blocks across, 6–10 blocks thick,
 * hundreds of concentrated mineral blocks in one deposit) rather than scattered vanilla specks.
 * Works seamlessly in both Vanilla stone/deepslate and TerraFirmaCraft rock layers (#c:stones).
 * Also places subtle surface gossan/indicator float blocks directly above the vein center for prospecting.
 */
public final class GeologicalVeinFeature extends Feature<NoneFeatureConfiguration> {
    public static final TagKey<Block> C_STONES =
        TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "stones"));

    public GeologicalVeinFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    public static boolean isReplaceableRock(BlockState state) {
        return state.is(BlockTags.STONE_ORE_REPLACEABLES)
            || state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)
            || state.is(C_STONES);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        RandomSource random = context.random();

        // Keep horizontal radius <= 13 so we stay strictly inside NeoForge's 3x3 worldgen chunk buffer
        int rx = 9 + random.nextInt(5);   // 9..13 (18..26 blocks diameter)
        int rz = 9 + random.nextInt(5);   // 9..13
        int ry = 3 + random.nextInt(3);   // 3..5  (6..10 blocks thick)

        // Realistic geological dip/tilt of the ore seam
        double tiltX = (random.nextDouble() - 0.5) * 0.28;
        double tiltZ = (random.nextDouble() - 0.5) * 0.28;

        BlockState depositState = ChemBlocks.MINERAL_EVAPORITE_DEPOSIT.get().defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int placed = 0;

        for (int dx = -rx; dx <= rx; dx++) {
            double nx = (double) dx / rx;
            for (int dz = -rz; dz <= rz; dz++) {
                double nz = (double) dz / rz;
                double horizDistSq = nx * nx + nz * nz;
                if (horizDistSq > 1.15) continue;

                int dipOffset = (int) Math.round(dx * tiltX + dz * tiltZ);
                for (int dy = -ry; dy <= ry; dy++) {
                    double ny = (double) dy / ry;
                    double ellip = horizDistSq + ny * ny;
                    // Dense concentrated core (ellip <= 0.65) + natural ragged mineralized halo up to 1.05
                    if (ellip > 1.05) continue;
                    if (ellip > 0.65 && random.nextFloat() > (1.10F - (float) ellip) * 1.9F) continue;

                    int wx = origin.getX() + dx;
                    int wy = origin.getY() + dy + dipOffset;
                    int wz = origin.getZ() + dz;
                    if (wy < level.getMinBuildHeight() + 2 || wy >= level.getMaxBuildHeight() - 2) continue;

                    cursor.set(wx, wy, wz);
                    BlockState existing = level.getBlockState(cursor);
                    if (isReplaceableRock(existing)) {
                        level.setBlock(cursor, depositState, 2);
                        placed++;
                    }
                }
            }
        }

        // Place 2–4 subtle surface gossan/float indicator blocks above the vein center for realistic prospecting
        if (placed >= 40) {
            int indicators = 2 + random.nextInt(3);
            for (int i = 0; i < indicators; i++) {
                int ix = origin.getX() + random.nextInt(9) - 4;
                int iz = origin.getZ() + random.nextInt(9) - 4;
                int surfaceY = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, ix, iz) - 1;
                if (surfaceY > origin.getY() + 4 && surfaceY < level.getMaxBuildHeight() - 2) {
                    cursor.set(ix, surfaceY, iz);
                    if (isReplaceableRock(level.getBlockState(cursor))) {
                        level.setBlock(cursor, depositState, 2);
                    }
                }
            }
        }

        return placed > 0;
    }
}
