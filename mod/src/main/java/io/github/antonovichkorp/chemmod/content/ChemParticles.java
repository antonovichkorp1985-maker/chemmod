package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Custom Fundamental Science particle types (real ballistic molten fragments & expanding shockwaves). */
public final class ChemParticles {
    private static final DeferredRegister<ParticleType<?>> PARTICLES =
        DeferredRegister.create(Registries.PARTICLE_TYPE, ChemMod.MOD_ID);

    /** Incandescent molten metal fragment that arcs with gravity, bounces on water, and leaves spectral sparks. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BURNING_FRAGMENT =
        PARTICLES.register("burning_fragment", () -> new SimpleParticleType(true));

    /** Fullbright expanding luminous blast flash / shockwave ring (replaces vanilla TNT smoke & colored dust). */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> SHOCKWAVE_FLASH =
        PARTICLES.register("shockwave_flash", () -> new SimpleParticleType(true));

    private ChemParticles() {}

    public static void register(IEventBus eventBus) {
        PARTICLES.register(eventBus);
    }
}
