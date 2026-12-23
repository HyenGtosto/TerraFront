package com.terrafront.particle;

import com.terrafront.Terrafront;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registry of custom particle types for Terrafront.
 */
public final class TerrafrontParticles {

    public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, Terrafront.MOD_ID);

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> CRYO_SNOW_CRYSTAL =
            PARTICLE_TYPES.register("cryo_snow_crystal", () -> new SimpleParticleType(false));

    private TerrafrontParticles() {
    }
}
