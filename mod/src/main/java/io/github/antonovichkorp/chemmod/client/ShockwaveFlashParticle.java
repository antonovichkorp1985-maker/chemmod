package io.github.antonovichkorp.chemmod.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Custom fullbright rapidly expanding shockwave flash particle for gas detonations.
 * Renders a crisp luminous expanding blast wave rather than vanilla grey TNT cubes or redstone dust.
 */
public final class ShockwaveFlashParticle extends TextureSheetParticle {
    private final float maxScale;

    private ShockwaveFlashParticle(
        ClientLevel level,
        double x, double y, double z,
        double vx, double vy, double vz,
        SpriteSet sprites
    ) {
        super(level, x, y, z, vx, vy, vz);
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.gravity = 0.0F;
        this.friction = 0.88F;
        this.lifetime = 10 + level.random.nextInt(5);
        this.quadSize = 0.45F;
        this.maxScale = 2.6F + level.random.nextFloat() * 1.4F;
        this.rCol = 0.95F;
        this.gCol = 0.98F;
        this.bCol = 1.0F;
        this.alpha = 0.95F;
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }
        this.move(this.xd, this.yd, this.zd);
        this.xd *= this.friction;
        this.yd *= this.friction;
        this.zd *= this.friction;

        float t = (float) this.age / (float) this.lifetime;
        // Rapid initial expansion, smooth fade-out
        this.quadSize = 0.45F + (this.maxScale - 0.45F) * (1.0F - (1.0F - t) * (1.0F - t));
        this.alpha = Math.max(0.0F, (1.0F - t) * 0.95F);
    }

    @Override
    public int getLightColor(float partialTick) {
        return LightTexture.FULL_BRIGHT;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static final class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(
            SimpleParticleType type,
            ClientLevel level,
            double x, double y, double z,
            double vx, double vy, double vz
        ) {
            return new ShockwaveFlashParticle(level, x, y, z, vx, vy, vz, sprites);
        }
    }
}
