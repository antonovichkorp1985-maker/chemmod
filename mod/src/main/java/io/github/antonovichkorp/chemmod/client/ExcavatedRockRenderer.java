package io.github.antonovichkorp.chemmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.antonovichkorp.chemmod.content.ExcavatedRockBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.phys.AABB;

/**
 * Renders the exact carved 8x8x8 sub-voxel geometry of an ExcavatedRockBlockEntity using the host
 * rock block's own TextureAtlasSprite (works identically for vanilla stone AND TerraFirmaCraft rocks!).
 */
public final class ExcavatedRockRenderer implements BlockEntityRenderer<ExcavatedRockBlockEntity> {
    public ExcavatedRockRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(
        ExcavatedRockBlockEntity be,
        float partialTick,
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        int packedLight,
        int packedOverlay
    ) {
        var aabbs = be.carvedShape().toAabbs();
        if (aabbs.isEmpty()) return;

        TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer()
            .getBlockModel(be.hostState()).getParticleIcon();
        VertexConsumer vc = bufferSource.getBuffer(RenderType.solid());
        PoseStack.Pose pose = poseStack.last();

        for (AABB box : aabbs) {
            drawBox(vc, pose, sprite,
                (float) box.minX, (float) box.minY, (float) box.minZ,
                (float) box.maxX, (float) box.maxY, (float) box.maxZ,
                packedLight, packedOverlay);
        }
    }

    private static void drawBox(
        VertexConsumer vc, PoseStack.Pose pose, TextureAtlasSprite sp,
        float x0, float y0, float z0, float x1, float y1, float z1,
        int light, int overlay
    ) {
        // +Y (top)
        quad(vc, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0,
            sp.getU(x0), sp.getV(z0), sp.getU(x1), sp.getV(z1), 0, 1, 0, 1.0F, light, overlay);
        // -Y (bottom)
        quad(vc, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1,
            sp.getU(x0), sp.getV(z0), sp.getU(x1), sp.getV(z1), 0, -1, 0, 0.55F, light, overlay);
        // -Z (north)
        quad(vc, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0,
            sp.getU(x0), sp.getV(1.0F - y1), sp.getU(x1), sp.getV(1.0F - y0), 0, 0, -1, 0.80F, light, overlay);
        // +Z (south)
        quad(vc, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,
            sp.getU(x0), sp.getV(1.0F - y1), sp.getU(x1), sp.getV(1.0F - y0), 0, 0, 1, 0.80F, light, overlay);
        // -X (west)
        quad(vc, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0,
            sp.getU(z0), sp.getV(1.0F - y1), sp.getU(z1), sp.getV(1.0F - y0), -1, 0, 0, 0.68F, light, overlay);
        // +X (east)
        quad(vc, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1,
            sp.getU(z0), sp.getV(1.0F - y1), sp.getU(z1), sp.getV(1.0F - y0), 1, 0, 0, 0.68F, light, overlay);
    }

    private static void quad(
        VertexConsumer vc, PoseStack.Pose pose,
        float ax, float ay, float az,
        float bx, float by, float bz,
        float cx, float cy, float cz,
        float dx, float dy, float dz,
        float u0, float v0, float u1, float v1,
        float nx, float ny, float nz, float shade, int light, int overlay
    ) {
        vc.addVertex(pose, ax, ay, az).setColor(shade, shade, shade, 1.0F).setUv(u0, v1).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, bx, by, bz).setColor(shade, shade, shade, 1.0F).setUv(u1, v1).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, cx, cy, cz).setColor(shade, shade, shade, 1.0F).setUv(u1, v0).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, dx, dy, dz).setColor(shade, shade, shade, 1.0F).setUv(u0, v0).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
