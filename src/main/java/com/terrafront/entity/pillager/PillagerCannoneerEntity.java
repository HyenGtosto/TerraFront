package com.terrafront.entity.pillager;

import com.terrafront.entity.projectile.CannonBombEntity;
import com.terrafront.entity.AlliedFactionHelper;

import java.util.List;

import com.terrafront.ai.WallBreakerDistressManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import javax.annotation.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;

/**
 * Pillager Cannoneer — heavy base-defense sentry wielding a handheld heavy culverin / bombard.
 * Stationed on parapets and wall bastions; fires weighted ballistic cannon bombs with a seamless
 * chained combat loop: Aim (30t / 1.5s) -> Shoot (17t / 0.833s, fires at tick 3) -> Reload (55t / 2.75s) -> Idle Cooldown (60t / 3.0s).
 */
public class PillagerCannoneerEntity extends AbstractTerrafrontPillager {

    public static final byte STATE_IDLE = 0;
    public static final byte STATE_AIMING = 1;
    public static final byte STATE_SHOOTING = 2;
    public static final byte STATE_RELOADING = 3;
    public static final byte STATE_COOLDOWN = 4;

    private static final EntityDataAccessor<Byte> COMBAT_STATE =
            SynchedEntityData.defineId(PillagerCannoneerEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> WALL_BREAKER_MODE =
            SynchedEntityData.defineId(PillagerCannoneerEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("run");
    private static final RawAnimation AIMING = RawAnimation.begin().thenPlay("aiming");
    private static final RawAnimation SHOOTING = RawAnimation.begin().thenPlay("shooting");
    private static final RawAnimation RELOADING = RawAnimation.begin().thenPlay("reloading");

    private byte lastCombatState = STATE_IDLE;
    @Nullable
    private WallBreakerDistressManager.BreachPlan breachPlan = null;
    private long lastShotGameTime = 0L;

    public boolean isAllyNearTargetBlast(LivingEntity target) {
        if (target == null) return false;
        List<LivingEntity> allies = this.level().getEntitiesOfClass(
                LivingEntity.class,
                target.getBoundingBox().inflate(2.5D),
                e -> e != this && e.isAlive() && AlliedFactionHelper.isAllied(this, e)
        );
        return !allies.isEmpty();
    }

    public PillagerCannoneerEntity(EntityType<? extends AbstractIllager> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.20D)
                .add(Attributes.ARMOR, 4.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.50D)
                .add(Attributes.FOLLOW_RANGE, 36.0D);
    }

    @Override
    protected BodyRotationControl createBodyControl() {
        return new BodyRotationControl(this) {
            @Override
            public void clientTick() {
                if (getCombatState() != STATE_IDLE && getCombatState() != STATE_COOLDOWN) {
                    yBodyRot = getYRot();
                    yHeadRot = getYRot();
                } else {
                    super.clientTick();
                }
            }
        };
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COMBAT_STATE, STATE_IDLE);
        builder.define(WALL_BREAKER_MODE, false);
    }

    public boolean isWallBreaker() {
        return this.entityData.get(WALL_BREAKER_MODE);
    }

    public void setWallBreaker(boolean wallBreaker) {
        this.entityData.set(WALL_BREAKER_MODE, wallBreaker);
    }

    public boolean hasActiveBreachOrder() {
        return this.breachPlan != null;
    }

    @Nullable
    public BlockPos getBreachTargetPos() {
        return (this.breachPlan != null) ? this.breachPlan.targetPos() : null;
    }

    @Nullable
    public WallBreakerDistressManager.BreachPlan getBreachPlan() {
        return this.breachPlan;
    }

    public void assignBreachPlan(@Nullable WallBreakerDistressManager.BreachPlan plan) {
        this.breachPlan = plan;
        if (plan != null) {
            this.setTarget(null);
        }
    }

    public void clearBreachTarget() {
        this.breachPlan = null;
    }

    public long getLastShotGameTime() {
        return this.lastShotGameTime;
    }

    public void setLastShotGameTime(long gameTime) {
        this.lastShotGameTime = gameTime;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putBoolean("wallBreakerMode", this.isWallBreaker());
        compound.putLong("lastShotGameTime", this.lastShotGameTime);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.getBoolean("wallBreakerMode")) {
            this.setWallBreaker(true);
        }
        this.lastShotGameTime = compound.getLong("lastShotGameTime");
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (this.hasActiveBreachOrder()) {
            return false;
        }
        return super.canAttack(target);
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (this.hasActiveBreachOrder()) {
            super.setTarget(null);
            return;
        }
        super.setTarget(target);
    }

    public byte getCombatState() {
        return this.entityData.get(COMBAT_STATE);
    }

    public void setCombatState(byte state) {
        this.entityData.set(COMBAT_STATE, state);
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new WallBreakerBreachGoal(this));
        this.goalSelector.addGoal(2, new CannoneerAttackGoal(this, 36.0F));
        this.goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, 0.8D) {
            @Override
            public boolean canUse() {
                return !PillagerCannoneerEntity.this.isPassenger() && super.canUse();
            }
        });
        this.goalSelector.addGoal(9, new LookAtPlayerGoal(this, Player.class, 12.0F));
        this.goalSelector.addGoal(10, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this, Raider.class).setAlertOthers());
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, AbstractVillager.class, true));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, IronGolem.class, true));
        this.targetSelector.addGoal(4, new NearestAttackableTargetGoal<>(this, Monster.class, 10, true, false,
                target -> !AlliedFactionHelper.isAllied(this, target)));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, CONTROLLER_MOVEMENT, 4, this::movementPredicate));
        controllers.add(new AnimationController<>(this, CONTROLLER_COMBAT, 2, this::combatPredicate));
    }

    private PlayState movementPredicate(AnimationState<PillagerCannoneerEntity> state) {
        // Cede bone control completely during action combat animations (Aiming, Shooting, Reloading)
        if (getCombatState() != STATE_IDLE && getCombatState() != STATE_COOLDOWN) {
            return PlayState.STOP;
        }
        if (this.isPassenger()) {
            return state.setAndContinue(IDLE);
        }

        boolean isMoving = state.isMoving()
                || this.walkAnimation.isMoving()
                || this.walkAnimation.speed() > 0.001F
                || state.getLimbSwingAmount() > 0.001F
                || (this.getDeltaMovement().horizontalDistanceSqr() > 0.00005D)
                || (this.getX() != this.xo || this.getZ() != this.zo);

        if (isMoving) {
            if (this.isSprinting() || this.walkAnimation.speed() > 0.35F) {
                return state.setAndContinue(RUN);
            }
            return state.setAndContinue(WALK);
        }
        return state.setAndContinue(IDLE);
    }

    private PlayState combatPredicate(AnimationState<PillagerCannoneerEntity> state) {
        byte s = getCombatState();
        if (s != this.lastCombatState) {
            state.getController().forceAnimationReset();
            this.lastCombatState = s;
        }
        state.getController().setAnimationSpeed((s == STATE_RELOADING && isUnderOffensiveOrder()) ? (55.0D / 41.0D) : 1.0D);

        return switch (s) {
            case STATE_AIMING -> state.setAndContinue(AIMING);
            case STATE_SHOOTING -> state.setAndContinue(SHOOTING);
            case STATE_RELOADING -> state.setAndContinue(RELOADING);
            default -> {
                state.getController().forceAnimationReset();
                yield PlayState.STOP;
            }
        };
    }

    /**
     * AI Goal coordinating chained stationary parapet aiming, firing weighted cannon bombs, reloading, and post-shot idle cooldown.
     */
    static class CannoneerAttackGoal extends Goal {
        private final PillagerCannoneerEntity cannoneer;
        private final float maxAttackDist;
        private int phaseTicks = 0;
        private int currentPhase = STATE_IDLE;
        private int reloadSoundStage = 0;

        public CannoneerAttackGoal(PillagerCannoneerEntity cannoneer, float maxAttackDist) {
            this.cannoneer = cannoneer;
            this.maxAttackDist = maxAttackDist;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canUse() {
            if (this.cannoneer.hasActiveBreachOrder()) {
                return false;
            }
            LivingEntity target = this.cannoneer.getTarget();
            return target != null && target.isAlive();
        }

        @Override
        public boolean canContinueToUse() {
            if (this.cannoneer.hasActiveBreachOrder()) {
                return false;
            }
            LivingEntity target = this.cannoneer.getTarget();
            return (target != null && target.isAlive()) || this.currentPhase != STATE_IDLE;
        }

        @Override
        public void start() {
            super.start();
            this.currentPhase = STATE_AIMING;
            this.phaseTicks = 0;
            this.cannoneer.setCombatState(STATE_AIMING);
            this.cannoneer.getNavigation().stop();
        }

        @Override
        public void stop() {
            super.stop();
            this.currentPhase = STATE_IDLE;
            this.cannoneer.setCombatState(STATE_IDLE);
            this.phaseTicks = 0;
        }

        @Override
        public void tick() {
            LivingEntity target = this.cannoneer.getTarget();
            if ((target == null || !target.isAlive()) && (this.currentPhase == STATE_IDLE || this.currentPhase == STATE_COOLDOWN)) {
                stop();
                return;
            }

            boolean canSee = target != null && this.cannoneer.getSensing().hasLineOfSight(target);
            double distSq = target != null ? this.cannoneer.distanceToSqr(target) : Double.MAX_VALUE;
            double maxDistSq = this.maxAttackDist * this.maxAttackDist;

            // Orient directly toward target during active tracking
            if (target != null && this.currentPhase != STATE_COOLDOWN) {
                double dX = target.getX() - this.cannoneer.getX();
                double dZ = target.getZ() - this.cannoneer.getZ();
                float targetYaw = (float) (Mth.atan2(dZ, dX) * (180.0D / Math.PI)) - 90.0F;
                this.cannoneer.setYRot(targetYaw);
                this.cannoneer.yBodyRot = targetYaw;
                this.cannoneer.yHeadRot = targetYaw;
                this.cannoneer.getLookControl().setLookAt(target, 30.0F, 30.0F);
            }

            this.phaseTicks++;

            switch (this.currentPhase) {
                case STATE_AIMING -> {
                    this.cannoneer.getNavigation().stop();

                    // Fuse sizzle telegraph particles and sound at the cannon vent
                    if (this.phaseTicks % 5 == 0 && this.cannoneer.level() instanceof ServerLevel sl) {
                        sl.sendParticles(ParticleTypes.SMALL_FLAME, this.cannoneer.getX(), this.cannoneer.getEyeY() - 0.1D, this.cannoneer.getZ(), 2, 0.1D, 0.1D, 0.1D, 0.01D);
                        sl.sendParticles(ParticleTypes.SMOKE, this.cannoneer.getX(), this.cannoneer.getEyeY() - 0.1D, this.cannoneer.getZ(), 2, 0.1D, 0.1D, 0.1D, 0.01D);
                        this.cannoneer.playSound(SoundEvents.FIRECHARGE_USE, 0.8F, 1.6F);
                    }

                    // 30 ticks (1.5s) full aiming sequence, ending at braced aim pose
                    if (this.phaseTicks >= 30) {
                        if (this.cannoneer.isUnderDefensiveOrder() && this.cannoneer.isAllyNearTargetBlast(target)) {
                            // Hold fire under Defensive Formation: allied melee troops are in splash blast zone!
                            this.phaseTicks = 30;
                        } else {
                            this.currentPhase = STATE_SHOOTING;
                            this.phaseTicks = 0;
                            this.cannoneer.setCombatState(STATE_SHOOTING);
                        }
                    }
                }
                case STATE_SHOOTING -> {
                    this.cannoneer.getNavigation().stop();

                    // Firing cannon bomb on tick 3 synchronized with explosive blast frame (t = 0.125s) in animation
                    if (this.phaseTicks == 3 && target != null && !this.cannoneer.level().isClientSide) {
                        if (this.cannoneer.isUnderDefensiveOrder() && this.cannoneer.isAllyNearTargetBlast(target)) {
                            // Last-second hold fire: ally rushed into blast radius! Revert to braced aim
                            this.currentPhase = STATE_AIMING;
                            this.phaseTicks = 30;
                            this.cannoneer.setCombatState(STATE_AIMING);
                            return;
                        }
                        CannonBombEntity bomb = new CannonBombEntity(this.cannoneer.level(), this.cannoneer);
                        double dX = target.getX() - this.cannoneer.getX();
                        double dY = target.getY(0.5D) - bomb.getY();
                        double dZ = target.getZ() - this.cannoneer.getZ();
                        double horizDist = Math.sqrt(dX * dX + dZ * dZ);

                        // Distance-adaptive high-gravity ballistic lob preserving 1.722 blocks/tick horizontal speed
                        double flightTicks = Math.max(1.0D, horizDist / 1.722D);
                        double aimY = dY + 0.5D * 0.085D * flightTicks * flightTicks;
                        float launchSpeed = (float) (Math.sqrt(horizDist * horizDist + aimY * aimY) / flightTicks);
                        bomb.shoot(dX, aimY, dZ, launchSpeed, 1.2F);
                        this.cannoneer.level().addFreshEntity(bomb);

                        // Recoil knockback impulse on cannoneer (disabled while seated in a boat)
                        if (!this.cannoneer.isPassenger()) {
                            Vec3 recoil = this.cannoneer.getLookAngle().reverse().scale(0.20D);
                            this.cannoneer.push(recoil.x, 0.05D, recoil.z);
                            this.cannoneer.hurtMarked = true;
                        }

                        this.cannoneer.playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 1.4F);
                    }

                    // 17 ticks (0.833s) full recoil recovery, returning to rest pose
                    if (this.phaseTicks >= 17) {
                        this.currentPhase = STATE_RELOADING;
                        this.phaseTicks = 0;
                        this.reloadSoundStage = 0;
                        this.cannoneer.setCombatState(STATE_RELOADING);
                    }
                }
                case STATE_RELOADING -> {
                    this.cannoneer.getNavigation().stop();
                    boolean fastReload = this.cannoneer.isUnderOffensiveOrder();
                    int pouchTick = fastReload ? 20 : 27;
                    int muzzleTick = fastReload ? 30 : 40;
                    int seatTick = fastReload ? 32 : 43;
                    int riseTick = fastReload ? 38 : 50;
                    int reloadDuration = fastReload ? 41 : 55;

                    if (this.reloadSoundStage == 0 && this.phaseTicks >= pouchTick) {
                        this.cannoneer.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.8F, 1.0F);
                        this.reloadSoundStage = 1;
                    }
                    if (this.reloadSoundStage == 1 && this.phaseTicks >= muzzleTick) {
                        this.cannoneer.playSound(SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), 0.9F, 0.9F);
                        this.reloadSoundStage = 2;
                    }
                    if (this.reloadSoundStage == 2 && this.phaseTicks >= seatTick) {
                        this.cannoneer.playSound(SoundEvents.PISTON_CONTRACT, 0.7F, 1.2F);
                        this.reloadSoundStage = 3;
                    }
                    if (this.reloadSoundStage == 3 && this.phaseTicks >= riseTick) {
                        this.cannoneer.playSound(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.7F, 1.1F);
                        this.reloadSoundStage = 4;
                    }

                    if (this.phaseTicks >= reloadDuration) {
                        this.currentPhase = STATE_COOLDOWN;
                        this.phaseTicks = 0;
                        this.reloadSoundStage = 0;
                        this.cannoneer.setCombatState(STATE_COOLDOWN);
                    }
                }
                case STATE_COOLDOWN -> {
                    // Entity is in idle state for 3 seconds (60 ticks) after shooting/reloading
                    if (this.phaseTicks >= 40) {
                        if (target != null && target.isAlive() && distSq <= maxDistSq && canSee) {
                            this.currentPhase = STATE_AIMING;
                            this.phaseTicks = 0;
                            this.cannoneer.setCombatState(STATE_AIMING);
                        } else {
                            stop();
                        }
                    }
                }
            }
        }
    }

    /**
     * AI Goal for Wall-Breaker Cannoneer mode: prioritizes executing an assigned surgical 3x3x3
     * horizontal doorway breach after warning allies out of an 8m blast zone, then returns
     * seamlessly to standard Cannoneer combat behavior once the breach finishes.
     */
    static class WallBreakerBreachGoal extends Goal {
        private static final double MIN_FIRE_RANGE = 7.0D;
        private static final double MAX_FIRE_RANGE = 16.0D;
        private static final double BLAST_EVAC_RADIUS = 8.0D;
        private static final int MAX_APPROACH_TICKS = 180;
        private static final int MAX_EVAC_HOLD_TICKS = 110;

        private final PillagerCannoneerEntity cannoneer;
        private byte currentPhase = STATE_IDLE;
        private int phaseTicks = 0;
        private int approachTicks = 0;
        private int reloadSoundStage = 0;
        @Nullable
        private WallBreakerDistressManager.BreachPlan activeShotPlan = null;

        WallBreakerBreachGoal(PillagerCannoneerEntity cannoneer) {
            this.cannoneer = cannoneer;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canUse() {
            return this.cannoneer.isWallBreaker()
                    && this.cannoneer.isAlive()
                    && this.cannoneer.hasActiveBreachOrder();
        }

        @Override
        public boolean canContinueToUse() {
            return this.cannoneer.isWallBreaker()
                    && this.cannoneer.isAlive()
                    && (this.cannoneer.hasActiveBreachOrder() || this.currentPhase != STATE_IDLE);
        }

        @Override
        public void start() {
            this.currentPhase = STATE_IDLE;
            this.phaseTicks = 0;
            this.approachTicks = 0;
            this.reloadSoundStage = 0;
            this.activeShotPlan = this.cannoneer.getBreachPlan();
            this.cannoneer.setCombatState(STATE_IDLE);
        }

        @Override
        public void stop() {
            this.currentPhase = STATE_IDLE;
            this.phaseTicks = 0;
            this.approachTicks = 0;
            this.activeShotPlan = null;
            this.cannoneer.setCombatState(STATE_IDLE);
            this.cannoneer.getNavigation().stop();
        }

        @Override
        public void tick() {
            WallBreakerDistressManager.BreachPlan plan = this.cannoneer.getBreachPlan();
            if (plan == null) {
                plan = this.activeShotPlan;
            }
            BlockPos targetPos = (plan != null) ? plan.targetPos() : null;
            Level level = this.cannoneer.level();
            if (!(level instanceof ServerLevel serverLevel)) {
                return;
            }

            if (this.currentPhase == STATE_IDLE) {
                if (plan == null || targetPos == null
                        || !serverLevel.hasChunkAt(targetPos)
                        || serverLevel.getBlockState(targetPos).isAir()
                        || CannonBombEntity.isProtectedWallBreakerBlock(serverLevel, targetPos, serverLevel.getBlockState(targetPos), null)) {
                    this.cannoneer.clearBreachTarget();
                    stop();
                    return;
                }

                Vec3 targetCenter = Vec3.atCenterOf(targetPos);
                double distSq = this.cannoneer.position().distanceToSqr(targetCenter);
                boolean inRange = distSq >= (MIN_FIRE_RANGE * MIN_FIRE_RANGE) && distSq <= (MAX_FIRE_RANGE * MAX_FIRE_RANGE);

                Vec3 eye = this.cannoneer.getEyePosition();
                BlockHitResult los = serverLevel.clip(new ClipContext(
                        eye,
                        targetCenter,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        this.cannoneer));
                boolean clearLine = (los.getType() == HitResult.Type.MISS)
                        || los.getBlockPos().distSqr(targetPos) <= 9.0D;

                double horizDist = Math.sqrt(
                        (targetCenter.x - eye.x) * (targetCenter.x - eye.x)
                        + (targetCenter.z - eye.z) * (targetCenter.z - eye.z));
                double flightTicks = Math.max(1.0D, horizDist / 1.722D);
                double midY = (eye.y + targetCenter.y) * 0.5D + 0.125D * 0.085D * flightTicks * flightTicks;
                Vec3 arcMid = new Vec3((eye.x + targetCenter.x) * 0.5D, midY, (eye.z + targetCenter.z) * 0.5D);
                BlockHitResult arcFirst = serverLevel.clip(new ClipContext(
                        eye, arcMid, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this.cannoneer));
                BlockHitResult arcSecond = serverLevel.clip(new ClipContext(
                        arcMid, targetCenter, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this.cannoneer));
                boolean clearArc = ((arcFirst.getType() == HitResult.Type.MISS) || arcFirst.getBlockPos().distSqr(targetPos) <= 9.0D)
                        && ((arcSecond.getType() == HitResult.Type.MISS) || arcSecond.getBlockPos().distSqr(targetPos) <= 9.0D);

                if (inRange && clearLine && clearArc) {
                    this.activeShotPlan = plan;
                    this.currentPhase = STATE_AIMING;
                    this.phaseTicks = 0;
                    this.cannoneer.setCombatState(STATE_AIMING);
                    this.cannoneer.getNavigation().stop();
                    WallBreakerDistressManager.registerBlastZone(
                            this.cannoneer.getUUID(), targetPos, BLAST_EVAC_RADIUS, serverLevel.getGameTime() + 140L);
                    serverLevel.playSound(null, targetPos, SoundEvents.TNT_PRIMED, net.minecraft.sounds.SoundSource.HOSTILE, 1.8F, 1.0F);
                    return;
                }

                this.approachTicks++;
                if (this.approachTicks > MAX_APPROACH_TICKS) {
                    this.cannoneer.clearBreachTarget();
                    stop();
                    return;
                }

                double standOff = 11.0D;
                Vec3 away = this.cannoneer.position().subtract(targetCenter);
                double horiz = Math.sqrt(away.x * away.x + away.z * away.z);
                double nx = (horiz > 0.01D) ? (away.x / horiz) : -plan.dirX();
                double nz = (horiz > 0.01D) ? (away.z / horiz) : -plan.dirZ();
                double latOffset = (!clearLine || !clearArc)
                        ? (((this.approachTicks / 30) % 2 == 0 ? 1.0D : -1.0D) * 4.0D)
                        : 0.0D;
                this.cannoneer.getNavigation().moveTo(
                        targetCenter.x + nx * standOff - nz * latOffset,
                        targetCenter.y,
                        targetCenter.z + nz * standOff + nx * latOffset,
                        1.1D);
                return;
            }

            if (targetPos != null && this.currentPhase != STATE_RELOADING) {
                Vec3 tc = Vec3.atCenterOf(targetPos);
                double dX = tc.x - this.cannoneer.getX();
                double dZ = tc.z - this.cannoneer.getZ();
                float yaw = (float) (Mth.atan2(dZ, dX) * (180.0D / Math.PI)) - 90.0F;
                this.cannoneer.setYRot(yaw);
                this.cannoneer.yBodyRot = yaw;
                this.cannoneer.yHeadRot = yaw;
                this.cannoneer.getLookControl().setLookAt(tc.x, tc.y, tc.z, 30.0F, 30.0F);
            }

            this.phaseTicks++;

            switch (this.currentPhase) {
                case STATE_AIMING -> {
                    this.cannoneer.getNavigation().stop();
                    if (targetPos == null || plan == null) {
                        stop();
                        return;
                    }
                    WallBreakerDistressManager.registerBlastZone(
                            this.cannoneer.getUUID(), targetPos, BLAST_EVAC_RADIUS, serverLevel.getGameTime() + 80L);

                    if (this.phaseTicks % 5 == 0) {
                        serverLevel.sendParticles(ParticleTypes.SMALL_FLAME,
                                this.cannoneer.getX(), this.cannoneer.getEyeY() - 0.1D, this.cannoneer.getZ(),
                                2, 0.1D, 0.1D, 0.1D, 0.01D);
                        serverLevel.sendParticles(ParticleTypes.SMOKE,
                                this.cannoneer.getX(), this.cannoneer.getEyeY() - 0.1D, this.cannoneer.getZ(),
                                2, 0.1D, 0.1D, 0.1D, 0.01D);
                        this.cannoneer.playSound(SoundEvents.FIRECHARGE_USE, 0.8F, 1.6F);
                    }
                    if (this.phaseTicks % 10 == 0) {
                        serverLevel.sendParticles(ParticleTypes.FLAME,
                                targetPos.getX() + 0.5D, targetPos.getY() + 0.5D, targetPos.getZ() + 0.5D,
                                6, 0.7D, 0.7D, 0.7D, 0.02D);
                        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE,
                                targetPos.getX() + 0.5D, targetPos.getY() + 0.5D, targetPos.getZ() + 0.5D,
                                4, 0.6D, 0.6D, 0.6D, 0.02D);
                    }

                    if (this.phaseTicks >= 30) {
                        boolean allyInDanger = this.phaseTicks < MAX_EVAC_HOLD_TICKS && hasAllyNearBlast(serverLevel, targetPos);
                        if (!allyInDanger) {
                            this.currentPhase = STATE_SHOOTING;
                            this.phaseTicks = 0;
                            this.cannoneer.setCombatState(STATE_SHOOTING);
                        }
                    }
                }
                case STATE_SHOOTING -> {
                    this.cannoneer.getNavigation().stop();
                    if (this.phaseTicks == 3 && targetPos != null && plan != null) {
                        CannonBombEntity bomb = new CannonBombEntity(serverLevel, this.cannoneer);
                        bomb.configureSurgicalBreach(plan.targetPos(), plan.footY(), plan.dirX(), plan.dirZ());
                        Vec3 tc = Vec3.atCenterOf(targetPos);
                        double dX = tc.x - this.cannoneer.getX();
                        double dY = tc.y - bomb.getY();
                        double dZ = tc.z - this.cannoneer.getZ();
                        double horizDist = Math.sqrt(dX * dX + dZ * dZ);

                        double flightTicks = Math.max(1.0D, horizDist / 1.722D);
                        double aimY = dY + 0.5D * 0.085D * flightTicks * flightTicks;
                        float launchSpeed = (float) (Math.sqrt(horizDist * horizDist + aimY * aimY) / flightTicks);
                        bomb.shoot(dX, aimY, dZ, launchSpeed, 0.15F);
                        serverLevel.addFreshEntity(bomb);

                        this.cannoneer.setLastShotGameTime(serverLevel.getGameTime());
                        WallBreakerDistressManager.registerBlastZone(
                                this.cannoneer.getUUID(), targetPos, BLAST_EVAC_RADIUS, serverLevel.getGameTime() + 40L);
                        this.cannoneer.clearBreachTarget();

                        Vec3 recoil = this.cannoneer.getLookAngle().reverse().scale(0.20D);
                        this.cannoneer.push(recoil.x, 0.05D, recoil.z);
                        this.cannoneer.hurtMarked = true;
                        this.cannoneer.playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 1.4F);
                    }

                    if (this.phaseTicks >= 17) {
                        this.currentPhase = STATE_RELOADING;
                        this.phaseTicks = 0;
                        this.reloadSoundStage = 0;
                        this.cannoneer.setCombatState(STATE_RELOADING);
                    }
                }
                case STATE_RELOADING -> {
                    this.cannoneer.getNavigation().stop();
                    if (this.reloadSoundStage == 0 && this.phaseTicks >= 27) {
                        this.cannoneer.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.8F, 1.0F);
                        this.reloadSoundStage = 1;
                    }
                    if (this.reloadSoundStage == 1 && this.phaseTicks >= 40) {
                        this.cannoneer.playSound(SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), 0.9F, 0.9F);
                        this.reloadSoundStage = 2;
                    }
                    if (this.reloadSoundStage == 2 && this.phaseTicks >= 43) {
                        this.cannoneer.playSound(SoundEvents.PISTON_CONTRACT, 0.7F, 1.2F);
                        this.reloadSoundStage = 3;
                    }
                    if (this.reloadSoundStage == 3 && this.phaseTicks >= 50) {
                        this.cannoneer.playSound(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.7F, 1.1F);
                        this.reloadSoundStage = 4;
                    }
                    if (this.phaseTicks >= 55) {
                        stop();
                    }
                }
            }
        }

        private boolean hasAllyNearBlast(ServerLevel level, BlockPos targetPos) {
            Vec3 center = Vec3.atCenterOf(targetPos);
            List<AbstractTerrafrontPillager> allies = level.getEntitiesOfClass(
                    AbstractTerrafrontPillager.class,
                    new net.minecraft.world.phys.AABB(
                            center.x - BLAST_EVAC_RADIUS, center.y - 10.0D, center.z - BLAST_EVAC_RADIUS,
                            center.x + BLAST_EVAC_RADIUS, center.y + 10.0D, center.z + BLAST_EVAC_RADIUS),
                    ally -> ally != this.cannoneer && ally.isAlive()
            );
            for (AbstractTerrafrontPillager ally : allies) {
                double dx = ally.getX() - center.x;
                double dz = ally.getZ() - center.z;
                if (dx * dx + dz * dz <= BLAST_EVAC_RADIUS * BLAST_EVAC_RADIUS) {
                    return true;
                }
            }
            return false;
        }
    }
}
