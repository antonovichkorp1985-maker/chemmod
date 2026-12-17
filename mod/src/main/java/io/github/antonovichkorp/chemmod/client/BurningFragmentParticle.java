package io.github.antonovichkorp.chemmod.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Custom ballistic molten metal chunk particle (e.g. burning sodium/potassium droplets skittering
 * and bouncing across water while throwing off incandescent sparks and white steam).
 *
 * Uses fullbright emissive rendering and real gravity + water-surface ricochet physics.
 */
public final class BurningFragmentParticle extends TextureSheetParticle {
    private final SpriteSet sprites;

    private BurningFragmentParticle(
        ClientLevel level,
        double x, double y, double z,
        double vx, double vy, double vz,
        SpriteSet sprites
    ) {
        super(level, x, y, z, vx, vy, vz);
        this.sprites = sprites;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.gravity = 1.15F;
        this.friction = 0.96F;
        this.quadSize = 0.14F + level.random.nextFloat() * 0.10F;
        this.lifetime = 22 + level.random.nextInt(24);
        // Default blazing sodium golden-yellow; callers may recolor via setColor()
        this.rCol = 1.0F;
        this.gCol = 0.85F;
        this.bCol = 0.18F;
        this.alpha = 1.0F;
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

        // Gravity & air drag; first 4 ticks clear any water bank/rim cleanly so fragments always spray 360°
        this.yd -= 0.042;
        if (this.age <= 4) {
            this.setPos(this.x + this.xd, this.y + this.yd, this.z + this.zd);
        } else {
            this.move(this.xd, this.yd, this.zd);
        }
        this.xd *= this.friction;
        this.zd *= this.friction;

        // Water-surface skittering & ricochet (molten Na/K bounces off water on a cushion of H2 steam!)
        BlockPos pos = BlockPos.containing(this.x, this.y, this.z);
        if (this.age > 5 && !this.level.getFluidState(pos).isEmpty() && this.yd < 0.0) {
            this.yd = Math.max(0.18, -this.yd * 0.65);
            this.xd += (this.random.nextDouble() - 0.5) * 0.16;
            this.zd += (this.random.nextDouble() - 0.5) * 0.16;
            this.level.addParticle(ParticleTypes.CLOUD, this.x, this.y + 0.1, this.z, 0.0, 0.08, 0.0);
            this.level.addParticle(ParticleTypes.SPLASH, this.x, this.y + 0.1, this.z, 0.0, 0.12, 0.0);
        } else if (this.onGround) {
            this.yd = Math.abs(this.yd) * 0.45 + 0.08;
            this.xd *= 0.8;
            this.zd *= 0.8;
        }

        // Leave a hot glowing trail + faint white steam behind flying molten chunks
        if (this.age % 2 == 0) {
            this.level.addParticle(ParticleTypes.SMALL_FLAME, this.x, this.y, this.z, 0.0, 0.02, 0.0);
        }
        if (this.age % 4 == 0) {
            this.level.addParticle(ParticleTypes.CLOUD, this.x, this.y, this.z, 0.0, 0.05, 0.0);
        }

        // Smooth shrink near end of burn
        float lifeFrac = (float) this.age / (float) this.lifetime;
        if (lifeFrac > 0.7F) {
            this.alpha = Math.max(0.0F, 1.0F - (lifeFrac - 0.7F) / 0.3F);
        }
        this.setSpriteFromAge(this.sprites);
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
            return new BurningFragmentParticle(level, x, y, z, vx, vy, vz, sprites);
        }
    }
}
