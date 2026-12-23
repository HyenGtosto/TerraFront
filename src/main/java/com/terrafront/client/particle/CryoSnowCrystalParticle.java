package com.terrafront.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Delicate translucent snow-crystal particle used by Cryo Artillery Shells.
 * Stays small with soft alpha fade so affected zones remain readable without obstructing vision.
 */
public class CryoSnowCrystalParticle extends TextureSheetParticle {

    private static final float BASE_ALPHA = 0.72F;
    private final float spinSpeed;

    protected CryoSnowCrystalParticle(
            ClientLevel level,
            double x,
            double y,
            double z,
            double xSpeed,
            double ySpeed,
            double zSpeed,
            SpriteSet sprites) {
        super(level, x, y, z, xSpeed, ySpeed, zSpeed);
        this.pickSprite(sprites);
        this.quadSize = 0.09F + this.random.nextFloat() * 0.05F;
        this.lifetime = 28 + this.random.nextInt(18);
        this.gravity = 0.015F;
        this.friction = 0.96F;
        this.xd = xSpeed;
        this.yd = ySpeed;
        this.zd = zSpeed;
        this.alpha = BASE_ALPHA;
        this.roll = this.random.nextFloat() * (float) (Math.PI * 2.0D);
        this.oRoll = this.roll;
        this.spinSpeed = (this.random.nextFloat() - 0.5F) * 0.08F;
    }

    @Override
    public void tick() {
        super.tick();
        this.oRoll = this.roll;
        this.roll += this.spinSpeed;

        float lifeFraction = (float) this.age / (float) Math.max(1, this.lifetime);
        if (lifeFraction > 0.6F) {
            float fade = 1.0F - (lifeFraction - 0.6F) / 0.4F;
            this.alpha = Math.max(0.0F, BASE_ALPHA * fade);
        } else {
            this.alpha = BASE_ALPHA;
        }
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
                double x,
                double y,
                double z,
                double xSpeed,
                double ySpeed,
                double zSpeed) {
            return new CryoSnowCrystalParticle(level, x, y, z, xSpeed, ySpeed, zSpeed, this.sprites);
        }
    }
}
