package com.terrafront.entity.projectile;

import com.terrafront.entity.AlliedFactionHelper;
import com.terrafront.entity.ModEntities;
import com.terrafront.entity.humanity.AbstractHumanityGuardEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

/**
 * High-speed, zero-gravity spectral arrow fired by Watcher Tower Villager Spotters.
 */
public class SpotterSpectralArrowEntity extends SpectralArrow {

    public static final float SPEED_BLOCKS_PER_TICK = 4.5F;
    public static final int MAX_LIFETIME_TICKS = 60;
    public static final double BASE_DAMAGE = 4.0D;
    public static final int GLOW_DURATION_TICKS = 300; // 15 seconds

    private int ageTicks = 0;

    public SpotterSpectralArrowEntity(EntityType<? extends SpectralArrow> entityType, Level level) {
        super(entityType, level);
        this.setNoGravity(true);
        this.setBaseDamage(BASE_DAMAGE);
        this.pickup = Pickup.DISALLOWED;
    }

    public SpotterSpectralArrowEntity(Level level, LivingEntity shooter) {
        super(ModEntities.SPOTTER_SPECTRAL_ARROW.get(), level);
        this.setOwner(shooter);
        this.setPos(shooter.getX(), shooter.getEyeY() - 0.1D, shooter.getZ());
        this.setNoGravity(true);
        this.setBaseDamage(BASE_DAMAGE);
        this.pickup = Pickup.DISALLOWED;
    }

    @Override
    public void tick() {
        super.tick();
        this.ageTicks++;
        if (this.inGround || this.ageTicks >= MAX_LIFETIME_TICKS) {
            if (!this.level().isClientSide()) {
                this.discard();
            }
            return;
        }
        if (this.level().isClientSide()) {
            this.level().addParticle(ParticleTypes.GLOW,
                    this.getX(), this.getY(), this.getZ(), 0.0D, 0.0D, 0.0D);
        } else if (this.level() instanceof ServerLevel serverLevel && (this.ageTicks % 2 == 0)) {
            serverLevel.sendParticles(ParticleTypes.WAX_ON,
                    this.getX(), this.getY(), this.getZ(), 1, 0.02D, 0.02D, 0.02D, 0.0D);
        }
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (target == null || !super.canHitEntity(target)) {
            return false;
        }
        Entity owner = this.getOwner();
        if (owner != null && AlliedFactionHelper.isAllied(owner, target)) {
            return false;
        }
        if (target instanceof AbstractHumanityGuardEntity) {
            return false;
        }
        return true;
    }

    @Override
    protected void doPostHurtEffects(LivingEntity target) {
        super.doPostHurtEffects(target);
        target.addEffect(new MobEffectInstance(MobEffects.GLOWING, GLOW_DURATION_TICKS, 0));
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (result.getEntity() instanceof LivingEntity living && this.getOwner() != null
                && AlliedFactionHelper.isAllied(this.getOwner(), living)) {
            return;
        }
        super.onHitEntity(result);
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (!this.level().isClientSide()) {
            this.discard();
        }
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(Items.SPECTRAL_ARROW);
    }
}
