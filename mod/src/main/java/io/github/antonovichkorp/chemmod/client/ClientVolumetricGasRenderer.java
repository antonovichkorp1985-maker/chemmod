package io.github.antonovichkorp.chemmod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.network.ClientGasCloudCache;
import io.github.antonovichkorp.chemmod.network.GasCloudSyncPayload;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Custom translucent volumetric gas cloud renderer (replaces blocky Minecraft square dust particles
 * with soft, billowing, multi-layered atmospheric plumes tinted by exact molecular GasAppearance).
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID, value = Dist.CLIENT)
public final class ClientVolumetricGasRenderer {
    private static final ResourceLocation PUFF_TEXTURE =
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "textures/environment/volumetric_gas_puff.png");

    // 3 organic volumetric sub-lobe offsets per gas cell (keeps GPU fill-rate butter-smooth!)
    private static final float[][] LOBE_OFFSETS = {
        {  0.00F,  0.00F,  0.00F, 1.05F },
        {  0.80F,  0.22F,  0.55F, 0.82F },
        { -0.75F, -0.18F, -0.55F, 0.84F }
    };

    private ClientVolumetricGasRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        List<GasCloudSyncPayload.GasCloudEntry> cells = ClientGasCloudCache.cells();
        if (cells.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        Vector3f look = camera.getLookVector();

        // Frustum-cull cells behind the camera & sort back-to-front
        List<GasCloudSyncPayload.GasCloudEntry> sorted = new ArrayList<>(cells.size());
        for (GasCloudSyncPayload.GasCloudEntry e : cells) {
            double dx = e.x() - camPos.x;
            double dy = e.y() - camPos.y;
            double dz = e.z() - camPos.z;
            double forwardDot = dx * look.x + dy * look.y + dz * look.z;
            if (forwardDot < -(e.radius() * 2.2)) continue;
            sorted.add(e);
        }
        if (sorted.isEmpty()) return;

        sorted.sort(Comparator.comparingDouble((GasCloudSyncPayload.GasCloudEntry e) -> {
            double dx = e.x() - camPos.x;
            double dy = e.y() - camPos.y;
            double dz = e.z() - camPos.z;
            return -(dx * dx + dy * dy + dz * dz);
        }));

        float timeSec = (mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false)) * 0.05F;
        float windX = ClientGasCloudCache.windX();
        float windZ = ClientGasCloudCache.windZ();

        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        Matrix4f matrix = poseStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, PUFF_TEXTURE);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buf = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        for (GasCloudSyncPayload.GasCloudEntry cell : sorted) {
            int argb = cell.argb();
            float baseAlpha = Math.max(0.16F, Math.min(0.62F, ((argb >>> 24) & 0xFF) / 255.0F * 0.62F));
            float r = ((argb >> 16) & 0xFF) / 255.0F;
            float g = ((argb >> 8) & 0xFF) / 255.0F;
            float b = (argb & 0xFF) / 255.0F;

            double distSq = (cell.x() - camPos.x) * (cell.x() - camPos.x)
                + (cell.y() - camPos.y) * (cell.y() - camPos.y)
                + (cell.z() - camPos.z) * (cell.z() - camPos.z);
            float nearFade = distSq < 2.25 ? (float) Math.max(0.35, Math.sqrt(distSq) / 1.5) : 1.0F;

            for (int i = 0; i < LOBE_OFFSETS.length; i++) {
                float[] lobe = LOBE_OFFSETS[i];
                float phase = timeSec * 0.55F + i * 1.9F + cell.x() * 0.13F + cell.z() * 0.17F;
                float drift = (float) Math.sin(phase) * 0.38F;
                float swell = 1.0F + 0.10F * (float) Math.cos(phase * 0.8F);

                float px = (float) (cell.x() - camPos.x) + lobe[0] + windX * drift;
                float py = (float) (cell.y() - camPos.y) + lobe[1] + (float) Math.cos(phase * 0.7F) * 0.20F;
                float pz = (float) (cell.z() - camPos.z) + lobe[2] + windZ * drift;
                float half = Math.min(2.6F, cell.radius() * lobe[3] * swell);

                float rx = left.x * half;
                float ry = left.y * half;
                float rz = left.z * half;
                float ux = up.x * half;
                float uy = up.y * half;
                float uz = up.z * half;

                float lobeAlpha = baseAlpha * nearFade * (i == 0 ? 1.0F : 0.70F);
                buf.addVertex(matrix, px - rx - ux, py - ry - uy, pz - rz - uz).setUv(0.0F, 1.0F).setColor(r, g, b, lobeAlpha);
                buf.addVertex(matrix, px - rx + ux, py - ry + uy, pz - rz + uz).setUv(0.0F, 0.0F).setColor(r, g, b, lobeAlpha);
                buf.addVertex(matrix, px + rx + ux, py + ry + uy, pz + rz + uz).setUv(1.0F, 0.0F).setColor(r, g, b, lobeAlpha);
                buf.addVertex(matrix, px + rx - ux, py + ry - uy, pz + rz - uz).setUv(1.0F, 1.0F).setColor(r, g, b, lobeAlpha);
            }
        }

        var mesh = buf.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        poseStack.popPose();
    }
}
