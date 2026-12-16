package io.github.antonovichkorp.chemmod.network;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.joml.Vector3f;

/**
 * Server-to-client custom optical & acoustic chemical reaction effect packet.
 *
 * Replaces generic Minecraft TNT smoke with distinct, physically motivated visual signatures:
 *  - GAS_DETONATION (H2 + O2): expanding blue-white plasma shockwave sphere + flash + rising steam plume.
 *  - ALKALI_WATER_SPLASH (Li/Na/K/Rb/Cs/Ca/Ba + H2O): spectral flame-test spark fountain
 *    (Na golden-yellow, K lilac, Li crimson, Cs sky-blue, Ba green) + low hugging alkali mist + water splash.
 *  - HALOGEN_CORROSIVE_FLAME (F2 + H2O): pale yellow-green corrosive flame + spreading choking HF haze.
 *  - THERMAL_EFFERVESCENCE (CaO slaking / acid dissolution): dense effervescent bubbles + gentle steam.
 */
public record ChemicalReactionEffectPayload(
    EffectKind kind,
    double x,
    double y,
    double z,
    float intensity,
    int primaryRgb,
    int secondaryRgb
) implements CustomPacketPayload {

    public enum EffectKind {
        GAS_DETONATION,
        CONFINED_GAS_DETONATION,
        ALKALI_WATER_SPLASH,
        HALOGEN_CORROSIVE_FLAME,
        THERMAL_EFFERVESCENCE,
        COLORED_GAS_PLUME,
        PRECIPITATE_FALLOUT,
        VESSEL_CORROSION,
        LUMINESCENCE_GLOW
    }

    public static final Type<ChemicalReactionEffectPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "chemical_reaction_effect")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ChemicalReactionEffectPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeEnum(payload.kind());
            buf.writeDouble(payload.x());
            buf.writeDouble(payload.y());
            buf.writeDouble(payload.z());
            buf.writeFloat(payload.intensity());
            buf.writeInt(payload.primaryRgb());
            buf.writeInt(payload.secondaryRgb());
        },
        buf -> new ChemicalReactionEffectPayload(
            buf.readEnum(EffectKind.class),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readFloat(),
            buf.readInt(),
            buf.readInt()
        )
    );

    @Override
    public Type<ChemicalReactionEffectPayload> type() {
        return TYPE;
    }

    public static void handle(ChemicalReactionEffectPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Level level = context.player().level();
            if (!level.isClientSide) return;
            spawnClientEffect(level, payload);
        });
    }

    private static Vector3f rgbVec(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        return new Vector3f(r, g, b);
    }

    private static void spawnClientEffect(Level level, ChemicalReactionEffectPayload p) {
        RandomSource rng = level.random;
        float scale = Math.max(0.5F, Math.min(3.5F, p.intensity()));
        DustColorTransitionOptions spectralFlame = new DustColorTransitionOptions(
            rgbVec(p.primaryRgb()),
            rgbVec(p.secondaryRgb()),
            1.4F * Math.min(1.8F, scale)
        );
        DustParticleOptions mist = new DustParticleOptions(rgbVec(p.secondaryRgb()), 1.6F);

        switch (p.kind()) {
            case GAS_DETONATION -> {
                // 1. Blinding central flash (no grey TNT cube!)
                level.addAlwaysVisibleParticle(ParticleTypes.FLASH, true, p.x(), p.y(), p.z(), 0.0, 0.0, 0.0);

                // 2. Real custom fullbright expanding shockwave rings (NO redstone/colored dust smoke!)
                int waveCount = (int) (18 * scale);
                for (int i = 0; i < waveCount; i++) {
                    double theta = rng.nextDouble() * Math.PI * 2.0;
                    double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                    double dx = Math.sin(phi) * Math.cos(theta);
                    double dy = Math.cos(phi);
                    double dz = Math.sin(phi) * Math.sin(theta);
                    double speed = (0.28 + rng.nextDouble() * 0.35) * scale;
                    level.addAlwaysVisibleParticle(
                        io.github.antonovichkorp.chemmod.content.ChemParticles.SHOCKWAVE_FLASH.get(), true,
                        p.x() + dx * 0.2, p.y() + dy * 0.2, p.z() + dz * 0.2,
                        dx * speed, dy * speed, dz * speed
                    );
                }

                // 3. Hot white vapor/steam rising cleanly (NO red smoke!)
                int steamCount = (int) (22 * scale);
                for (int i = 0; i < steamCount; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 1.1 * scale;
                    double oz = (rng.nextDouble() - 0.5) * 1.1 * scale;
                    level.addParticle(
                        ParticleTypes.CLOUD,
                        p.x() + ox, p.y() + rng.nextDouble() * 0.6, p.z() + oz,
                        ox * 0.05, 0.14 + rng.nextDouble() * 0.18, oz * 0.05
                    );
                }

                // Sharp supersonic detonation crack + shock thump
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 1.4F, 1.65F, false);
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.BLOCKS, 1.8F, 0.65F, false);
            }

            case CONFINED_GAS_DETONATION -> {
                // Isochoric confined room blast: intense compressed shockwave rings + flying hot embers
                level.addAlwaysVisibleParticle(ParticleTypes.FLASH, true, p.x(), p.y(), p.z(), 0.0, 0.0, 0.0);
                int waveCount = (int) (28 * scale);
                for (int i = 0; i < waveCount; i++) {
                    double theta = rng.nextDouble() * Math.PI * 2.0;
                    double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                    double dx = Math.sin(phi) * Math.cos(theta);
                    double dy = Math.cos(phi);
                    double dz = Math.sin(phi) * Math.sin(theta);
                    double speed = (0.45 + rng.nextDouble() * 0.55) * scale;
                    level.addAlwaysVisibleParticle(
                        io.github.antonovichkorp.chemmod.content.ChemParticles.SHOCKWAVE_FLASH.get(), true,
                        p.x(), p.y(), p.z(),
                        dx * speed, dy * speed, dz * speed
                    );
                    if (i % 2 == 0) {
                        level.addAlwaysVisibleParticle(
                            io.github.antonovichkorp.chemmod.content.ChemParticles.BURNING_FRAGMENT.get(), true,
                            p.x(), p.y(), p.z(),
                            dx * speed * 0.7, Math.abs(dy) * speed * 0.6 + 0.15, dz * speed * 0.7
                        );
                    }
                }
                // Deep reverberating indoor boom + pressure wave crack
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 2.2F, 0.52F, false);
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.BLOCKS, 1.5F, 1.35F, false);
            }

            case COLORED_GAS_PLUME -> {
                // Thick billowing colored gas cloud (e.g. NO2 "fox tail" reddish-brown, Cl2 yellow-green, I2 violet)
                DustParticleOptions thickGas = new DustParticleOptions(rgbVec(p.primaryRgb()), 2.4F * Math.min(1.6F, scale));
                int puffs = (int) (36 * scale);
                for (int i = 0; i < puffs; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 0.7 * scale;
                    double oy = rng.nextDouble() * 0.5 * scale;
                    double oz = (rng.nextDouble() - 0.5) * 0.7 * scale;
                    level.addAlwaysVisibleParticle(
                        thickGas, true,
                        p.x() + ox, p.y() + oy, p.z() + oz,
                        ox * 0.08, 0.05 + rng.nextDouble() * 0.11, oz * 0.08
                    );
                }
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7F, 1.35F, false);
            }

            case PRECIPITATE_FALLOUT -> {
                // Colored solid precipitate flakes swirling & settling down (PbI2 yellow, Cu(OH)2 blue, Fe(OH)3 rust, AgCl white)
                DustParticleOptions flake = new DustParticleOptions(rgbVec(p.primaryRgb()), 1.35F);
                for (int i = 0; i < 34; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 0.65;
                    double oz = (rng.nextDouble() - 0.5) * 0.65;
                    level.addAlwaysVisibleParticle(
                        flake, true,
                        p.x() + ox, p.y() + 0.35 + rng.nextDouble() * 0.3, p.z() + oz,
                        ox * 0.04, -0.06 - rng.nextDouble() * 0.05, oz * 0.04
                    );
                    if (i % 4 == 0) {
                        level.addParticle(ParticleTypes.BUBBLE_POP, p.x() + ox, p.y() + 0.1, p.z() + oz, 0.0, 0.05, 0.0);
                    }
                }
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.85F, 1.25F, false);
            }

            case VESSEL_CORROSION -> {
                // Glass/metal vessel being etched by HF/acid: white SiF4 mist + cracking glass sound
                DustParticleOptions acidMist = new DustParticleOptions(rgbVec(p.primaryRgb()), 1.7F);
                for (int i = 0; i < 24; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 0.5;
                    double oz = (rng.nextDouble() - 0.5) * 0.5;
                    level.addAlwaysVisibleParticle(
                        acidMist, true,
                        p.x() + ox, p.y() + 0.2 + rng.nextDouble() * 0.3, p.z() + oz,
                        ox * 0.06, 0.08 + rng.nextDouble() * 0.07, oz * 0.06
                    );
                }
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.9F, 1.4F, false);
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.LAVA_EXTINGUISH, SoundSource.PLAYERS, 0.85F, 1.7F, false);
            }

            case LUMINESCENCE_GLOW -> {
                // Soft optical glow for fluorescent, phosphorescent, radioluminescent, or incandescent substances
                DustParticleOptions glow = new DustParticleOptions(rgbVec(p.primaryRgb()), 0.9F);
                int count = Math.max(4, (int) (10 * p.intensity()));
                for (int i = 0; i < count; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 0.55;
                    double oy = (rng.nextDouble() - 0.3) * 0.45;
                    double oz = (rng.nextDouble() - 0.5) * 0.55;
                    level.addAlwaysVisibleParticle(glow, true, p.x() + ox, p.y() + oy, p.z() + oz, 0.0, 0.015, 0.0);
                }
            }

            case ALKALI_WATER_SPLASH -> {
                // 1. 40+ ballistic burning molten chunks flying in ALL 360° directions, tinted to the element's spectral flame RGB!
                Vector3f spectralColor = rgbVec(p.primaryRgb());
                var engine = net.minecraft.client.Minecraft.getInstance().particleEngine;
                int chunks = (int) (38 * scale);
                for (int i = 0; i < chunks; i++) {
                    // Distribute evenly across 360° with jitter so chunks spray out in every direction, NOT one bunch!
                    double angle = (Math.PI * 2.0 * i) / chunks + (rng.nextDouble() - 0.5) * 0.35;
                    double radial = (0.28 + rng.nextDouble() * 0.52) * Math.min(1.8, scale);
                    double vy = 0.32 + rng.nextDouble() * 0.52 * Math.min(1.7, scale);
                    var pt = engine.createParticle(
                        io.github.antonovichkorp.chemmod.content.ChemParticles.BURNING_FRAGMENT.get(),
                        p.x() + Math.cos(angle) * 0.18,
                        p.y() + 0.18,
                        p.z() + Math.sin(angle) * 0.18,
                        Math.cos(angle) * radial, vy, Math.sin(angle) * radial
                    );
                    if (pt != null) {
                        pt.setColor(spectralColor.x(), spectralColor.y(), spectralColor.z());
                    }
                }
                // Bright flash at the water reaction point
                level.addAlwaysVisibleParticle(ParticleTypes.FLASH, true, p.x(), p.y() + 0.2, p.z(), 0.0, 0.0, 0.0);

                // 2. Low hugging white steam/alkali mist over the water surface
                int mistRing = 24;
                for (int i = 0; i < mistRing; i++) {
                    double angle = (Math.PI * 2.0 * i) / mistRing;
                    double r = 0.3 + rng.nextDouble() * 0.8 * scale;
                    level.addParticle(
                        ParticleTypes.CLOUD,
                        p.x() + Math.cos(angle) * r,
                        p.y() + 0.12,
                        p.z() + Math.sin(angle) * r,
                        Math.cos(angle) * 0.04, 0.06 + rng.nextDouble() * 0.06, Math.sin(angle) * 0.04
                    );
                }

                // 3. Violent water splash & fizzing H2 bubbles
                for (int i = 0; i < 24; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 1.1;
                    double oz = (rng.nextDouble() - 0.5) * 1.1;
                    level.addParticle(ParticleTypes.SPLASH, p.x() + ox, p.y() + 0.2, p.z() + oz, ox * 0.2, 0.35, oz * 0.2);
                    level.addParticle(ParticleTypes.BUBBLE_POP, p.x() + ox * 0.6, p.y() + 0.05, p.z() + oz * 0.6, 0.0, 0.08, 0.0);
                }

                // Intense chemical hiss + surface pop
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 1.3F, 1.45F, false);
                if (p.intensity() >= 1.2F) {
                    level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, 1.2F, 1.25F, false);
                }
            }

            case HALOGEN_CORROSIVE_FLAME -> {
                // Swirling pale yellow-green corrosive flame & spreading choking HF vapor
                for (int i = 0; i < 44; i++) {
                    double angle = rng.nextDouble() * Math.PI * 2.0;
                    double r = rng.nextDouble() * 1.4 * scale;
                    level.addAlwaysVisibleParticle(
                        spectralFlame, true,
                        p.x() + Math.cos(angle) * r * 0.3,
                        p.y() + 0.1 + rng.nextDouble() * 0.4,
                        p.z() + Math.sin(angle) * r * 0.3,
                        Math.cos(angle) * 0.18, 0.08 + rng.nextDouble() * 0.16, Math.sin(angle) * 0.18
                    );
                    level.addParticle(
                        mist,
                        p.x() + Math.cos(angle) * r,
                        p.y() + 0.2 + rng.nextDouble() * 0.6,
                        p.z() + Math.sin(angle) * r,
                        Math.cos(angle) * 0.03, 0.02, Math.sin(angle) * 0.03
                    );
                }
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.BLAZE_SHOOT, SoundSource.BLOCKS, 1.1F, 1.5F, false);
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.2F, 0.85F, false);
            }

            case THERMAL_EFFERVESCENCE -> {
                for (int i = 0; i < 24; i++) {
                    double ox = (rng.nextDouble() - 0.5) * 0.7;
                    double oz = (rng.nextDouble() - 0.5) * 0.7;
                    level.addParticle(ParticleTypes.BUBBLE_POP, p.x() + ox, p.y() + 0.1, p.z() + oz, 0.0, 0.08, 0.0);
                    level.addParticle(ParticleTypes.CLOUD, p.x() + ox, p.y() + 0.2, p.z() + oz, 0.0, 0.07, 0.0);
                }
                level.playLocalSound(p.x(), p.y(), p.z(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 1.6F, false);
            }
        }
    }
}
