package com.warfront.particle;

import com.warfront.Warfront;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registry of custom particle types for Warfront.
 */
public final class WarfrontParticles {

    public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, Warfront.MOD_ID);

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> CRYO_SNOW_CRYSTAL =
            PARTICLE_TYPES.register("cryo_snow_crystal", () -> new SimpleParticleType(false));

    private WarfrontParticles() {
    }
}
