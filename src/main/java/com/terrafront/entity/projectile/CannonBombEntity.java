package com.terrafront.entity.projectile;

import com.terrafront.ai.WallBreakerDistressManager;
import com.terrafront.block.SalvageMachineryBlock;
import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.entity.AlliedFactionHelper;
import com.terrafront.entity.ModEntities;
import com.terrafront.entity.pillager.PillagerIroncladEntity;
import com.terrafront.mission.ActiveCampaignMissionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Ballistic explosive cannon bomb fired by the Pillager Cannoneer.
 * Standard shots are non-destructive concussive blasts; Wall-Breaker shots perform a surgical,
 * floor-safe 3x3x3 horizontal doorway breach without cratering underground.
 */
public class CannonBombEntity extends Projectile implements GeoEntity {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int ticksInAir = 0;
    private boolean surgicalBreach = false;
    private int breachFootY = 0;
    private double breachDirX = 1.0D;
    private double breachDirZ = 0.0D;

    public static boolean isProtectedWallBreakerBlock(BlockGetter reader, BlockPos pos, BlockState state, Explosion explosion) {
        if (state == null || state.isAir()) {
            return true;
        }
        float resistance = (explosion != null)
                ? state.getExplosionResistance(reader, pos, explosion)
                : state.getBlock().getExplosionResistance();
        if (resistance >= 1200.0F) {
            return true;
        }
        if (state.is(TerrafrontBlocks.CLAIM_CORE.get())
                || state.is(TerrafrontBlocks.COMMAND_TERMINAL.get())
                || state.is(Blocks.CHEST)
                || state.is(Blocks.TRAPPED_CHEST)
                || state.is(Blocks.BARREL)
                || state.getBlock() instanceof SalvageMachineryBlock) {
            return true;
        }
        return ActiveCampaignMissionManager.isTrackedObjectiveBlock(pos);
    }

    /**
     * Pure geometry helper delegated to {@link WallBreakerDistressManager#computeSurgicalBreachPositions}.
     */
    public static List<BlockPos> computeSurgicalBreachPositions(BlockPos hitAnchor, int minFootY, double dirX, double dirZ) {
        return WallBreakerDistressManager.computeSurgicalBreachPositions(hitAnchor, minFootY, dirX, dirZ);
    }

    public void configureSurgicalBreach(BlockPos targetPos, int footY, double dirX, double dirZ) {
        this.surgicalBreach = true;
        this.breachFootY = footY;
        double horiz = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (horiz > 1.0E-4D) {
            this.breachDirX = dirX / horiz;
            this.breachDirZ = dirZ / horiz;
        } else {
            this.breachDirX = 1.0D;
            this.breachDirZ = 0.0D;
        }
    }

    public boolean isDestructive() {
        return surgicalBreach;
    }

    public CannonBombEntity(EntityType<? extends CannonBombEntity> entityType, Level level) {
        super(entityType, level);
    }

    public CannonBombEntity(Level level, LivingEntity shooter) {
        this(ModEntities.CANNON_BOMB.get(), level);
        setOwner(shooter);
        setPos(shooter.getX(), shooter.getEyeY() - 0.1D, shooter.getZ());
    }

    public CannonBombEntity(Level level, double x, double y, double z) {
        this(ModEntities.CANNON_BOMB.get(), level);
        setPos(x, y, z);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    public void tick() {
        super.tick();
        ticksInAir++;

        Vec3 movement = getDeltaMovement();
        HitResult hitResult = ProjectileUtil.getHitResultOnMoveVector(this, this::canHitEntity);
        if (hitResult.getType() != HitResult.Type.MISS) {
            onHit(hitResult);
            return;
        }

        double nextX = getX() + movement.x;
        double nextY = getY() + movement.y;
        double nextZ = getZ() + movement.z;

        // Weighted ballistic gravity arc (0.085 blocks/tick^2)
        setDeltaMovement(movement.x, movement.y - 0.085D, movement.z);

        // Orient rotation facing trajectory
        double horizDist = Math.sqrt(movement.x * movement.x + movement.z * movement.z);
        setYRot((float) (Mth.atan2(movement.x, movement.z) * (180.0D / Math.PI)));
        setXRot((float) (Mth.atan2(movement.y, horizDist) * (180.0D / Math.PI)));
        this.yRotO = getYRot();
        this.xRotO = getXRot();

        setPos(nextX, nextY, nextZ);

        if (level().isClientSide) {
            level().addParticle(ParticleTypes.SMOKE, getX(), getY(), getZ(), 0.0D, 0.01D, 0.0D);
            level().addParticle(ParticleTypes.SMALL_FLAME, getX(), getY(), getZ(), 0.0D, 0.005D, 0.0D);
        } else {
            if (ticksInAir > 200 || getY() < level().getMinBuildHeight() - 10) {
                discard();
            }
        }
    }

    @Override
    protected void onHit(HitResult hitResult) {
        super.onHit(hitResult);
        if (!level().isClientSide) {
            explode(hitResult);
            discard();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult hitResult) {
        super.onHitEntity(hitResult);
        if (!level().isClientSide && hitResult.getEntity() instanceof LivingEntity living) {
            if (living != getOwner()) {
                living.hurt(level().damageSources().thrown(this, getOwner()), 8.0F);
            }
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putBoolean("surgicalBreach", this.surgicalBreach);
        compound.putInt("breachFootY", this.breachFootY);
        compound.putDouble("breachDirX", this.breachDirX);
        compound.putDouble("breachDirZ", this.breachDirZ);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        this.surgicalBreach = compound.getBoolean("surgicalBreach");
        if (compound.contains("breachFootY")) {
            this.breachFootY = compound.getInt("breachFootY");
        }
        if (compound.contains("breachDirX")) {
            this.breachDirX = compound.getDouble("breachDirX");
        }
        if (compound.contains("breachDirZ")) {
            this.breachDirZ = compound.getDouble("breachDirZ");
        }
    }

    private void explode(HitResult hitResult) {
        if (level() instanceof ServerLevel serverLevel) {
            if (this.surgicalBreach) {
                BlockPos anchorPos = (hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr)
                        ? bhr.getBlockPos()
                        : blockPosition();
                List<BlockPos> breachPositions = computeSurgicalBreachPositions(
                        anchorPos, this.breachFootY, this.breachDirX, this.breachDirZ);
                for (BlockPos pos : breachPositions) {
                    if (!serverLevel.hasChunkAt(pos)) {
                        continue;
                    }
                    BlockState state = serverLevel.getBlockState(pos);
                    if (state.isAir()
                            || isProtectedWallBreakerBlock(serverLevel, pos, state, null)) {
                        continue;
                    }
                    serverLevel.destroyBlock(pos, true);
                }

                serverLevel.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY(), getZ(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
                serverLevel.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY(), getZ(), 12, 0.6D, 0.6D, 0.6D, 0.05D);
                serverLevel.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2.2F, 1.05F);

                final double breachSplashRadius = 5.0D;
                AABB area = getBoundingBox().inflate(breachSplashRadius);
                List<LivingEntity> targets = serverLevel.getEntitiesOfClass(LivingEntity.class, area, this::canHitEntity);
                for (LivingEntity target : targets) {
                    if (target == getOwner()) continue;
                    double dist = distanceTo(target);
                    if (dist <= breachSplashRadius) {
                        target.hurt(serverLevel.damageSources().explosion(this, getOwner()), 10.0F);
                        Vec3 diff = target.position().subtract(position());
                        Vec3 knockVec = diff.lengthSqr() > 1.0E-4D ? diff.normalize().scale(0.9D) : new Vec3(0.0D, 0.0D, 0.0D);
                        target.push(knockVec.x, 0.35D, knockVec.z);
                        target.hurtMarked = true;
                    }
                }
                return;
            }

            // Standard shot: guaranteed non-destructive (no block breaking)
            serverLevel.sendParticles(ParticleTypes.EXPLOSION, getX(), getY(), getZ(), 1, 0.0D, 0.0D, 0.0D, 0.0D);
            serverLevel.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY(), getZ(), 8, 0.3D, 0.3D, 0.3D, 0.05D);
            serverLevel.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2.5F, 1.3F);

            final double splashRadius = 4.0D;
            AABB area = getBoundingBox().inflate(splashRadius);
            List<LivingEntity> targets = serverLevel.getEntitiesOfClass(LivingEntity.class, area, this::canHitEntity);
            for (LivingEntity target : targets) {
                if (target == getOwner()) continue;

                double dist = distanceTo(target);
                if (dist <= splashRadius) {
                    target.hurt(serverLevel.damageSources().explosion(this, getOwner()), 12.0F);

                    Vec3 diff = target.position().subtract(position());
                    Vec3 knockVec = diff.lengthSqr() > 1.0E-4D ? diff.normalize().scale(1.1D) : new Vec3(0.0D, 0.0D, 0.0D);
                    target.push(knockVec.x, 0.40D, knockVec.z);
                    target.hurtMarked = true;
                }
            }
        }
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (!super.canHitEntity(target)) {
            return false;
        }
        // Allied Pillager Ironclad allows allied ballistics to pass through safely per bodyguard design
        if (target instanceof PillagerIroncladEntity && this.getOwner() != null && AlliedFactionHelper.isAllied(this.getOwner(), target)) {
            return false;
        }
        return true;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
