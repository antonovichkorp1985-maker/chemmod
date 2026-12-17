package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-world physical optical reflection & mirror ray-tracing engine.
 *
 * No "magic mirror item": ANY smooth metallic, glass, ice, or water surface in the world has a
 * physical Fresnel reflectance R0 derived from its material class, and reflects light/laser beams
 * strictly by the 3D Law of Reflection r = d - 2(d·n)n and Schlick-Fresnel R(θ).
 */
public final class WorldOpticsEngine {
    public record BounceRecord(
        BlockPos blockPos,
        String blockName,
        double incidenceAngleDeg,
        double reflectancePercent,
        double remainingIntensity
    ) {}

    private WorldOpticsEngine() {}

    /** Derives normal-incidence Fresnel reflectance R0 (0..0.97) from a block's physical surface class. */
    public static double baseReflectanceOf(BlockState state) {
        if (state.isAir()) return 0.0;
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().toLowerCase(Locale.ROOT);
        if (id.contains("silver") || id.contains("aluminum") || id.contains("aluminium") || id.contains("chrome") || id.contains("mirror")) {
            return 0.95; // Polished silver/aluminum/chrome mirror
        }
        if (id.contains("iron_block") || id.contains("gold_block") || id.contains("copper_block")
            || id.contains("steel_block") || id.contains("platinum") || id.contains("tin_block")
            || id.contains("nickel") || id.contains("zinc") || id.contains("brass") || id.contains("bronze")) {
            return 0.82; // Polished metallic surface
        }
        if (id.contains("glass") || id.contains("pane") || id.contains("quartz") || id.contains("crystal")) {
            return 0.08; // Dielectric glass (strong reflection at grazing angles via Fresnel!)
        }
        if (id.contains("ice") || id.contains("water")) {
            return 0.04; // Water/ice specular surface
        }
        return 0.0; // Diffuse/matte surface
    }

    /**
     * Traces a physical optical ray through [level], bouncing off reflective surfaces using
     * WaveOpticsAndLaserEngine.evaluateSpecularReflection, and visualizes the beam with particles.
     */
    public static List<BounceRecord> traceOpticalBeam(
        ServerLevel level,
        Vec3 start,
        Vec3 initialDir,
        int maxBounces,
        double maxSegmentLength
    ) {
        List<BounceRecord> bounces = new ArrayList<>();
        Vec3 origin = start;
        Vec3 dir = initialDir.normalize();
        double intensity = 1.0;

        for (int b = 0; b < maxBounces && intensity > 0.03; b++) {
            Vec3 end = origin.add(dir.scale(maxSegmentLength));
            BlockHitResult hit = level.clip(new ClipContext(
                origin, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, net.minecraft.world.phys.shapes.CollisionContext.empty()
            ));
            Vec3 hitPos = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;
            spawnBeamParticles(level, origin, hitPos, intensity, b == 0);

            if (hit.getType() != HitResult.Type.BLOCK) break;

            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            double r0 = baseReflectanceOf(state);
            if (r0 <= 0.001) break;

            Direction face = hit.getDirection();
            var refl = WaveOpticsAndLaserEngine.evaluateSpecularReflection(
                dir.x, dir.y, dir.z,
                face.getStepX(), face.getStepY(), face.getStepZ(),
                r0, intensity
            );
            bounces.add(new BounceRecord(
                pos,
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(),
                refl.getIncidenceAngleDeg(),
                refl.getFresnelReflectance() * 100.0,
                refl.getReflectedIntensity()
            ));
            dir = new Vec3(refl.getReflectedX(), refl.getReflectedY(), refl.getReflectedZ()).normalize();
            origin = hitPos.add(dir.scale(0.05));
            intensity = refl.getReflectedIntensity();
        }
        return bounces;
    }

    private static void spawnBeamParticles(ServerLevel level, Vec3 from, Vec3 to, double intensity, boolean primary) {
        double dist = from.distanceTo(to);
        int steps = Math.min(60, Math.max(4, (int) (dist * 3.0)));
        Vector3f color = primary ? new Vector3f(1.0F, 0.95F, 0.45F) : new Vector3f(0.35F, 0.95F, 1.0F);
        DustParticleOptions dust = new DustParticleOptions(color, (float) Math.max(0.35, Math.min(1.0, intensity)));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            double x = from.x + (to.x - from.x) * t;
            double y = from.y + (to.y - from.y) * t;
            double z = from.z + (to.z - from.z) * t;
            level.sendParticles(dust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }
}
