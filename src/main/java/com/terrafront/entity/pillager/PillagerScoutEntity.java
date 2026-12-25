package com.terrafront.entity.pillager;

import com.terrafront.entity.AlliedFactionHelper;
import com.terrafront.entity.ScoutBowStateMath;
import com.terrafront.entity.SmokeScreenEntity;

import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Pillager Scout — fast, evasive skirmisher dual-wielding daggers.
 */
public class PillagerScoutEntity extends AbstractTerrafrontPillager {

    private static final EntityDataAccessor<Boolean> DAGGERS_DRAWN =
            SynchedEntityData.defineId(PillagerScoutEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BOW_DRAWN =
            SynchedEntityData.defineId(PillagerScoutEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Byte> ARROW_VISIBILITY_MASK =
            SynchedEntityData.defineId(PillagerScoutEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> ACTION_STATE =
            SynchedEntityData.defineId(PillagerScoutEntity.class, EntityDataSerializers.BYTE);

    public static final byte ACTION_NONE = 0;
    public static final byte ACTION_UNSHEATHE = 1;
    public static final byte ACTION_SHEATHE = 2;
    public static final byte ACTION_ATTACK1 = 3;
    public static final byte ACTION_ATTACK2 = 4;
    public static final byte ACTION_LOOK = 5;
    public static final byte ACTION_ALERT = 6;
    public static final byte ACTION_SMOKE_BOMB = 7;
    public static final byte ACTION_PICK_UP_BOW = 8;
    public static final byte ACTION_PUT_BACK_BOW = 9;
    public static final byte ACTION_HOLDING_BOW = 10;
    public static final byte ACTION_PICK_ARROWS = 11;
    public static final byte ACTION_SHOOT_SEQUENTIAL = 12;
    public static final byte ACTION_SHOOT_VOLLEY = 13;

    public static final byte ARROW_MASK_NONE = ScoutBowStateMath.ARROW_MASK_NONE;
    public static final byte ARROW_MASK_ALL = ScoutBowStateMath.ARROW_MASK_ALL;

    public static final int PICK_UP_BOW_TICKS = ScoutBowStateMath.PICK_UP_BOW_TICKS;
    public static final int PICK_UP_BOW_GRAB_TICK = ScoutBowStateMath.PICK_UP_BOW_GRAB_TICK;
    public static final int PUT_BACK_BOW_TICKS = ScoutBowStateMath.PUT_BACK_BOW_TICKS;
    public static final int PUT_BACK_BOW_STOW_TICK = ScoutBowStateMath.PUT_BACK_BOW_STOW_TICK;
    public static final int PUT_BACK_BOW_FAST_TICKS = ScoutBowStateMath.PUT_BACK_BOW_FAST_TICKS;
    public static final int PUT_BACK_BOW_FAST_STOW_TICK = ScoutBowStateMath.PUT_BACK_BOW_FAST_STOW_TICK;
    public static final int PICK_ARROWS_TICKS = ScoutBowStateMath.PICK_ARROWS_TICKS;
    public static final int PICK_ARROWS_SHOW_TICK = ScoutBowStateMath.PICK_ARROWS_SHOW_TICK;
    public static final int SHOOT_SEQUENTIAL_TICKS = ScoutBowStateMath.SHOOT_SEQUENTIAL_TICKS;
    public static final int SEQ_SHOT_1_TICK = ScoutBowStateMath.SEQ_SHOT_1_TICK;
    public static final int SEQ_SHOT_2_TICK = ScoutBowStateMath.SEQ_SHOT_2_TICK;
    public static final int SEQ_SHOT_3_TICK = ScoutBowStateMath.SEQ_SHOT_3_TICK;
    public static final int SHOOT_VOLLEY_TICKS = ScoutBowStateMath.SHOOT_VOLLEY_TICKS;
    public static final int VOLLEY_SHOT_TICK = ScoutBowStateMath.VOLLEY_SHOT_TICK;
    public static final float SEQUENTIAL_CHANCE = ScoutBowStateMath.SEQUENTIAL_CHANCE;
    public static final int BOW_CYCLE_COOLDOWN_TICKS = 12;

    public static final double MELEE_ENTER_RANGE = ScoutBowStateMath.MELEE_ENTER_RANGE;
    public static final double BOW_REENTER_RANGE = ScoutBowStateMath.BOW_REENTER_RANGE;
    public static final double BOW_MAX_RANGE = ScoutBowStateMath.BOW_MAX_RANGE;
    public static final float[] SCOUT_VOLLEY_PITCH_OFFSETS_DEG = ScoutBowStateMath.SCOUT_VOLLEY_PITCH_OFFSETS_DEG;

    public static final int SMOKE_BOMB_ACTION_TICKS = 20;
    public static final int SMOKE_BOMB_IMPACT_TICKS = 13;
    public static final int SMOKE_BOMB_COOLDOWN_TICKS = 240;
    public static final float SMOKE_BOMB_RADIUS = 4.2F;
    public static final int SMOKE_BOMB_DURATION_TICKS = 90;

    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("run");
    private static final RawAnimation UNSHEATHE = RawAnimation.begin().thenPlay("unsheathe");
    private static final RawAnimation SHEATHE = RawAnimation.begin().thenPlay("sheathe");
    private static final RawAnimation ATTACK1 = RawAnimation.begin().thenPlay("attack1");
    private static final RawAnimation ATTACK2 = RawAnimation.begin().thenPlay("attack2");
    private static final RawAnimation LOOK = RawAnimation.begin().thenPlay("look");
    private static final RawAnimation ALERT = RawAnimation.begin().thenPlay("alert");
    private static final RawAnimation SMOKE_BOMB = RawAnimation.begin().thenPlay("smoke_bomb");
    private static final RawAnimation PICK_UP_BOW = RawAnimation.begin().thenPlay("pick_up_bow");
    private static final RawAnimation PUT_BACK_BOW = RawAnimation.begin().thenPlay("put_back_bow");
    private static final RawAnimation HOLDING_BOW = RawAnimation.begin().thenLoop("holding_bow");
    private static final RawAnimation PICK_ARROWS = RawAnimation.begin().thenPlay("pick_arrows");
    private static final RawAnimation SHOOT_SEQUENTIAL = RawAnimation.begin().thenPlay("shoot_sequential");
    private static final RawAnimation SHOOT_VOLLEY = RawAnimation.begin().thenPlay("shoot_volley");

    private boolean alternateAttack = false;
    private int actionTicks = 0;
    private LivingEntity pendingAttackTarget = null;
    private int attackImpactTicks = -1;
    private int leapCooldownTicks = 0;
    private int smokeBombCooldownTicks = 0;
    private int smokeBombImpactTicks = -1;
    private int smokeRetreatTicks = 0;
    private boolean tacticalSprint = false;
    private boolean fastStowActive = false;
    private byte lastActionState = ACTION_NONE;

    public PillagerScoutEntity(EntityType<? extends AbstractIllager> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 6;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 16.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.ATTACK_DAMAGE, 5.0D)
                .add(Attributes.ARMOR, 2.0D)
                .add(Attributes.FOLLOW_RANGE, 48.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DAGGERS_DRAWN, false);
        builder.define(BOW_DRAWN, false);
        builder.define(ARROW_VISIBILITY_MASK, ARROW_MASK_NONE);
        builder.define(ACTION_STATE, ACTION_NONE);
    }

    public boolean areDaggersDrawn() {
        return this.entityData.get(DAGGERS_DRAWN);
    }

    public void setDaggersDrawn(boolean drawn) {
        this.entityData.set(DAGGERS_DRAWN, drawn);
    }

    public boolean isBowDrawn() {
        return this.entityData.get(BOW_DRAWN);
    }

    public void setBowDrawn(boolean drawn) {
        this.entityData.set(BOW_DRAWN, drawn);
    }

    public byte getArrowVisibilityMask() {
        return this.entityData.get(ARROW_VISIBILITY_MASK);
    }

    public void setArrowVisibilityMask(byte mask) {
        this.entityData.set(ARROW_VISIBILITY_MASK, mask);
    }

    public byte getActionState() {
        return this.entityData.get(ACTION_STATE);
    }

    public void setActionState(byte state, int durationTicks) {
        this.entityData.set(ACTION_STATE, state);
        this.actionTicks = durationTicks;
    }

    public void setFastStowActive(boolean fast) {
        this.fastStowActive = fast;
    }

    public static boolean isBowAction(byte action) {
        return action >= ACTION_PICK_UP_BOW && action <= ACTION_SHOOT_VOLLEY;
    }

    public static byte arrowMaskAfterSequentialTick(int elapsedTick) {
        return ScoutBowStateMath.arrowMaskAfterSequentialTick(elapsedTick);
    }

    public static boolean shouldPreferBow(double distance, boolean currentlyUsingBow) {
        return ScoutBowStateMath.shouldPreferBow(distance, currentlyUsingBow);
    }

    public static Vec3 rotateDirectionPitch(Vec3 dir, float pitchOffsetDeg) {
        return ScoutBowStateMath.rotateDirectionPitch(dir, pitchOffsetDeg);
    }

    public void setTacticalSprint(boolean tacticalSprint) {
        this.tacticalSprint = tacticalSprint;
    }

    public boolean isAmbushScout() {
        return this.getTags().contains("terrafront_ambush_scout");
    }

    public boolean isUsingSmokeBomb() {
        return getActionState() == ACTION_SMOKE_BOMB || this.smokeBombImpactTicks >= 0;
    }

    public boolean isSmokeBombImpactPending() {
        return this.smokeBombImpactTicks > 0;
    }

    public boolean isSmokeRetreating() {
        return this.smokeRetreatTicks > 0;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, damageSource, recentlyHit);
        if (getPersistentData().getBoolean("isScoutMob") && !getPersistentData().getBoolean("isMissionMob")) {
            this.spawnAtLocation(com.terrafront.item.TerrafrontItems.SCOUT_SPYGLASS.get());
        }
    }

    public boolean hasPendingAttack() {
        return this.attackImpactTicks > 0;
    }

    public boolean canUseSmokeBomb() {
        return this.smokeBombCooldownTicks <= 0
                && this.smokeBombImpactTicks < 0
                && getActionState() != ACTION_SMOKE_BOMB;
    }

    public boolean triggerSmokeBomb() {
        if (!canUseSmokeBomb()) {
            return false;
        }
        setActionState(ACTION_SMOKE_BOMB, SMOKE_BOMB_ACTION_TICKS);
        this.smokeBombImpactTicks = SMOKE_BOMB_IMPACT_TICKS;
        this.smokeBombCooldownTicks = SMOKE_BOMB_COOLDOWN_TICKS;
        this.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.9F, 1.4F);
        return true;
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new com.terrafront.ai.goal.combat.ScoutReconGoal(this));
        this.goalSelector.addGoal(1, new ScoutSmokeRetreatGoal(this));
        this.goalSelector.addGoal(2, new ScoutBowCombatGoal(this));
        this.goalSelector.addGoal(2, new Raider.HoldGroundAttackGoal(this, 10.0F) {
            @Override
            public boolean canUse() {
                return !PillagerScoutEntity.this.isBowDrawn() && super.canUse();
            }
        });
        this.goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.20D, false) {
            @Override
            public boolean canUse() {
                return !PillagerScoutEntity.this.isBowDrawn()
                        && !PillagerScoutEntity.isBowAction(PillagerScoutEntity.this.getActionState())
                        && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !PillagerScoutEntity.this.isBowDrawn()
                        && !PillagerScoutEntity.isBowAction(PillagerScoutEntity.this.getActionState())
                        && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, 1.0D) {
            @Override
            public boolean canUse() {
                return PillagerScoutEntity.this.getTarget() == null
                        && !PillagerScoutEntity.this.isBowDrawn()
                        && super.canUse();
            }
        });
        this.goalSelector.addGoal(9, new LookAtPlayerGoal(this, Player.class, 8.0F) {
            @Override
            public boolean canUse() {
                return PillagerScoutEntity.this.getTarget() == null
                        && !PillagerScoutEntity.this.isBowDrawn()
                        && super.canUse();
            }
        });
        this.goalSelector.addGoal(10, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return PillagerScoutEntity.this.getTarget() == null
                        && !PillagerScoutEntity.this.isBowDrawn()
                        && super.canUse();
            }
        });

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this, Raider.class).setAlertOthers());
        // Condition player targeting so random passive sightings don't bypass the spyglass look mechanic and ambush scouts obey ScoutAmbushGoal
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                living -> !this.isAmbushScout()
                        && living instanceof Player player
                        && !player.isCreative()
                        && !player.isSpectator()
                        && (this.areDaggersDrawn() || this.isBowDrawn() || this.getTarget() != null)));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, AbstractVillager.class, true));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, IronGolem.class, true));
        this.targetSelector.addGoal(4, new NearestAttackableTargetGoal<>(this, Monster.class, 10, true, false,
                target -> !AlliedFactionHelper.isAllied(this, target)));
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!this.level().isClientSide) {
            byte currentAction = getActionState();
            if (currentAction == ACTION_LOOK || currentAction == ACTION_ALERT) {
                // Interrupted by player attack: cancel scan/horn, draw daggers if close or let bow goal engage at range
                setActionState(ACTION_NONE, 0);
                setArrowVisibilityMask(ARROW_MASK_NONE);
                if (source.getEntity() instanceof LivingEntity attacker) {
                    this.setTarget(attacker);
                    if (this.isAmbushScout() || this.distanceToSqr(attacker) <= MELEE_ENTER_RANGE * MELEE_ENTER_RANGE) {
                        setDaggersDrawn(true);
                        setActionState(ACTION_UNSHEATHE, 18);
                    }
                } else {
                    setDaggersDrawn(true);
                    setActionState(ACTION_UNSHEATHE, 18);
                }
            }
        }
        return super.hurt(source, amount);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.level().isClientSide) {
            LivingEntity target = this.getTarget();
            boolean hasTarget = target != null && target.isAlive();
            this.setAggressive(hasTarget);
            this.setSprinting((hasTarget || this.tacticalSprint) && (this.getDeltaMovement().horizontalDistanceSqr() > 0.005D));

            if (this.actionTicks > 0) {
                this.actionTicks--;
                if (this.actionTicks <= 0 && getActionState() != ACTION_HOLDING_BOW) {
                    this.entityData.set(ACTION_STATE, ACTION_NONE);
                }
            }

            if (this.leapCooldownTicks > 0) {
                this.leapCooldownTicks--;
            }

            if (this.smokeBombCooldownTicks > 0) {
                this.smokeBombCooldownTicks--;
            }

            if (this.smokeRetreatTicks > 0) {
                this.smokeRetreatTicks--;
            }

            if (this.smokeBombImpactTicks > 0) {
                this.smokeBombImpactTicks--;
                if (this.smokeBombImpactTicks == 0) {
                    this.smokeBombImpactTicks = -1;
                    if (this.level() instanceof ServerLevel serverLevel) {
                        SmokeScreenEntity smoke = new SmokeScreenEntity(
                                serverLevel,
                                this.getX(),
                                this.getY() + 0.1D,
                                this.getZ(),
                                SMOKE_BOMB_RADIUS,
                                SMOKE_BOMB_DURATION_TICKS
                        );
                        smoke.setOwnerUuid(this.getUUID());
                        serverLevel.addFreshEntity(smoke);
                        serverLevel.playSound(null, this.blockPosition(), SoundEvents.SPLASH_POTION_BREAK, SoundSource.HOSTILE, 1.0F, 0.85F);
                        serverLevel.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, this.getX(), this.getY() + 0.25D, this.getZ(), 18, 0.45D, 0.2D, 0.45D, 0.02D);
                        serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 0.25D, this.getZ(), 14, 0.4D, 0.2D, 0.4D, 0.04D);
                    }
                }
            }

            // Evasive retreat leap & defensive smoke bomb when wounded below 50% HP (regional patrol Scouts)
            if (!isAmbushScout() && hasTarget && this.getHealth() <= 10.0F && canUseSmokeBomb()) {
                if (triggerSmokeBomb()) {
                    this.smokeRetreatTicks = SMOKE_BOMB_IMPACT_TICKS + 80;
                }
            }
            if (!isAmbushScout() && !isSmokeBombImpactPending() && hasTarget && this.getHealth() <= 11.0F && this.leapCooldownTicks <= 0) {
                double distSq = this.distanceToSqr(target);
                if (distSq < 12.25D) { // Within 3.5 blocks
                    Vec3 jumpVec = this.position().subtract(target.position()).normalize().scale(0.75D).add(0.0D, 0.35D, 0.0D);
                    this.setDeltaMovement(jumpVec);
                    this.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0F, 1.8F);
                    this.leapCooldownTicks = 140; // 7 seconds cooldown
                }
            }

            // Damage impact frame calculation (contact frame at 5 ticks)
            if (this.attackImpactTicks > 0) {
                this.attackImpactTicks--;
                if (this.pendingAttackTarget != null && this.pendingAttackTarget.isAlive()) {
                    this.getLookControl().setLookAt(this.pendingAttackTarget, 30.0F, 30.0F);
                }
                if (this.attackImpactTicks == 0) {
                    this.attackImpactTicks = -1;
                    if (this.pendingAttackTarget != null && this.pendingAttackTarget.isAlive()) {
                        double reach = this.getBbWidth() * 2.0F + this.pendingAttackTarget.getBbWidth() + 1.0D;
                        if (this.distanceToSqr(this.pendingAttackTarget) <= reach * reach) {
                            super.doHurtTarget(this.pendingAttackTarget);
                            this.playSound(SoundEvents.PLAYER_ATTACK_CRIT, 1.0F, 1.2F);
                        }
                    }
                    this.pendingAttackTarget = null;
                }
            }

            // Stance management: ambush scouts always use daggers; regular scouts let ScoutBowCombatGoal handle bow/dagger switching
            if (!isUsingSmokeBomb() && this.actionTicks <= 0 && !isBowDrawn() && !isBowAction(getActionState())) {
                if (hasTarget && !areDaggersDrawn()
                        && (isAmbushScout() || this.distanceToSqr(target) <= MELEE_ENTER_RANGE * MELEE_ENTER_RANGE)) {
                    setDaggersDrawn(true);
                    setActionState(ACTION_UNSHEATHE, 18);
                } else if (!hasTarget && areDaggersDrawn() && this.tickCount % 40 == 0) {
                    setDaggersDrawn(false);
                    setActionState(ACTION_SHEATHE, 18);
                }
            }
        }
    }

    @Override
    public void die(DamageSource damageSource) {
        super.die(damageSource);
        this.attackImpactTicks = -1;
        this.smokeBombImpactTicks = -1;
        this.smokeRetreatTicks = 0;
        this.pendingAttackTarget = null;
        setArrowVisibilityMask(ARROW_MASK_NONE);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (!(target instanceof LivingEntity livingTarget)) return false;
        if (this.attackImpactTicks > 0) return false;

        if (!this.level().isClientSide) {
            this.pendingAttackTarget = livingTarget;
            this.attackImpactTicks = 5; // Contact frame at 5 ticks (~0.25s)
            byte attackType = alternateAttack ? ACTION_ATTACK2 : ACTION_ATTACK1;
            alternateAttack = !alternateAttack;
            setActionState(attackType, 10);
            this.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0F, 1.3F);
        }
        return true;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, CONTROLLER_MOVEMENT, 4, this::movementPredicate));
        controllers.add(new AnimationController<>(this, CONTROLLER_COMBAT, 2, this::actionPredicate));
    }

    private PlayState movementPredicate(AnimationState<PillagerScoutEntity> state) {
        byte action = getActionState();
        if (action == ACTION_LOOK
                || action == ACTION_ALERT
                || action == ACTION_SMOKE_BOMB
                || action == ACTION_PICK_UP_BOW
                || action == ACTION_PUT_BACK_BOW
                || action == ACTION_PICK_ARROWS
                || action == ACTION_SHOOT_SEQUENTIAL
                || action == ACTION_SHOOT_VOLLEY) {
            return PlayState.STOP;
        }
        boolean isMoving = state.isMoving()
                || this.walkAnimation.isMoving()
                || this.walkAnimation.speed() > 0.001F
                || state.getLimbSwingAmount() > 0.001F
                || (this.getDeltaMovement().horizontalDistanceSqr() > 0.00005D)
                || (this.getX() != this.xo || this.getZ() != this.zo);
        if (isMoving) {
            if (this.isSprinting() || this.isAggressive() || (this.getTarget() != null && this.getTarget().isAlive())) {
                return state.setAndContinue(RUN);
            }
            return state.setAndContinue(WALK);
        }
        return PlayState.STOP;
    }

    private PlayState actionPredicate(AnimationState<PillagerScoutEntity> state) {
        byte action = getActionState();
        if (action != this.lastActionState) {
            boolean bowChain = isBowAction(action) && isBowAction(this.lastActionState);
            state.getController().transitionLength(bowChain ? 0 : 2);
            state.getController().forceAnimationReset();
            this.lastActionState = action;
        }

        double speed = (action == ACTION_PUT_BACK_BOW && this.fastStowActive) ? 1.5D : 1.0D;
        state.getController().setAnimationSpeed(speed);

        return switch (action) {
            case ACTION_LOOK -> state.setAndContinue(LOOK);
            case ACTION_ALERT -> state.setAndContinue(ALERT);
            case ACTION_SMOKE_BOMB -> state.setAndContinue(SMOKE_BOMB);
            case ACTION_UNSHEATHE -> state.setAndContinue(UNSHEATHE);
            case ACTION_SHEATHE -> state.setAndContinue(SHEATHE);
            case ACTION_ATTACK1 -> state.setAndContinue(ATTACK1);
            case ACTION_ATTACK2 -> state.setAndContinue(ATTACK2);
            case ACTION_PICK_UP_BOW -> state.setAndContinue(PICK_UP_BOW);
            case ACTION_PUT_BACK_BOW -> state.setAndContinue(PUT_BACK_BOW);
            case ACTION_HOLDING_BOW -> state.setAndContinue(HOLDING_BOW);
            case ACTION_PICK_ARROWS -> state.setAndContinue(PICK_ARROWS);
            case ACTION_SHOOT_SEQUENTIAL -> state.setAndContinue(SHOOT_SEQUENTIAL);
            case ACTION_SHOOT_VOLLEY -> state.setAndContinue(SHOOT_VOLLEY);
            default -> {
                if (this.swinging && state.getController().getAnimationState() == AnimationController.State.STOPPED) {
                    state.getController().forceAnimationReset();
                    yield state.setAndContinue(alternateAttack ? ATTACK2 : ATTACK1);
                }
                yield PlayState.STOP;
            }
        };
    }

    private void fireScoutArrow(LivingEntity target, float pitchOffsetDeg) {
        if (this.level().isClientSide || target == null || !target.isAlive()) {
            return;
        }
        ItemStack arrowItem = new ItemStack(Items.ARROW);
        Arrow arrow = new Arrow(this.level(), this, arrowItem, null) {
            @Override
            protected boolean canHitEntity(Entity targetEntity) {
                if (targetEntity instanceof PillagerIroncladEntity && AlliedFactionHelper.isAllied(this.getOwner(), targetEntity)) {
                    return false;
                }
                return super.canHitEntity(targetEntity);
            }

            @Override
            protected void onHitBlock(BlockHitResult result) {
                super.onHitBlock(result);
                if (!this.level().isClientSide()) {
                    this.discard();
                }
            }
        };
        double spawnY = this.getEyeY() - 0.15D;
        arrow.setPos(this.getX(), spawnY, this.getZ());
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        double dy = target.getY(0.5D) - spawnY + horiz * 0.08D;
        Vec3 dir = rotateDirectionPitch(new Vec3(dx, dy, dz), pitchOffsetDeg);
        arrow.setBaseDamage(3.5D);
        arrow.shoot(dir.x, dir.y, dir.z, 2.2F, 1.5F);
        this.level().addFreshEntity(arrow);
        this.playSound(SoundEvents.ARROW_SHOOT, 1.0F, 1.0F / (this.getRandom().nextFloat() * 0.4F + 0.8F));
    }

    /**
     * Bow-arrow combat goal for non-ambush Pillager Scouts.
     * No magazine/reload, no retreat between shots.
     * Melee hysteresis: bow -> daggers at <= 5.0m, daggers -> bow at >= 8.0m.
     * Shot cycle: pick_up_bow -> holding_bow -> pick_arrows -> 75% shoot_sequential (ticks 5/19/33) / 25% shoot_volley (tick 10) -> holding_bow.
     */
    private static final class ScoutBowCombatGoal extends Goal {
        private enum Phase {
            IDLE,
            SHEATHING_FOR_BOW,
            PICK_UP_BOW,
            HOLDING_BOW,
            PICK_ARROWS,
            SHOOT_SEQUENTIAL,
            SHOOT_VOLLEY,
            PUT_BACK_BOW
        }

        private final PillagerScoutEntity scout;
        private Phase phase = Phase.IDLE;
        private int phaseTicks = 0;
        private int cycleCooldown = 0;
        private boolean switchingToMelee = false;
        private boolean fastStow = false;

        ScoutBowCombatGoal(PillagerScoutEntity scout) {
            this.scout = scout;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canUse() {
            if (!this.scout.isAlive() || this.scout.isAmbushScout()) return false;
            if (this.scout.isUsingSmokeBomb() || this.scout.isSmokeRetreating()) return false;
            byte action = this.scout.getActionState();
            if (action == ACTION_LOOK || action == ACTION_ALERT) return false;
            if (this.scout.isBowDrawn() || this.phase != Phase.IDLE) return true;

            LivingEntity target = this.scout.getTarget();
            if (target == null || !target.isAlive()) return false;
            double dist = Math.sqrt(this.scout.distanceToSqr(target));
            return shouldPreferBow(dist, false);
        }

        @Override
        public boolean canContinueToUse() {
            if (!this.scout.isAlive() || this.scout.isAmbushScout()) return false;
            if (this.scout.isUsingSmokeBomb() || this.scout.isSmokeRetreating()) return false;
            if (this.scout.isBowDrawn() || this.phase != Phase.IDLE) return true;
            LivingEntity target = this.scout.getTarget();
            if (target == null || !target.isAlive()) return false;
            double dist = Math.sqrt(this.scout.distanceToSqr(target));
            return shouldPreferBow(dist, this.scout.isBowDrawn());
        }

        @Override
        public void stop() {
            this.scout.setArrowVisibilityMask(ARROW_MASK_NONE);
            this.scout.setFastStowActive(false);
            if (!this.scout.isUsingSmokeBomb() && isBowAction(this.scout.getActionState())) {
                this.scout.setActionState(ACTION_NONE, 0);
            }
            this.phase = Phase.IDLE;
            this.phaseTicks = 0;
            this.cycleCooldown = 0;
            this.switchingToMelee = false;
            this.fastStow = false;
        }

        private void lockFacing(LivingEntity target) {
            double dx = target.getX() - this.scout.getX();
            double dz = target.getZ() - this.scout.getZ();
            float yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            this.scout.setYRot(yaw);
            this.scout.yBodyRot = yaw;
            this.scout.yHeadRot = yaw;
            this.scout.getLookControl().setLookAt(target, 45.0F, 45.0F);
        }

        private void startPutBackBow(boolean forMelee, boolean fast) {
            this.switchingToMelee = forMelee;
            this.fastStow = fast;
            this.scout.setArrowVisibilityMask(ARROW_MASK_NONE);
            this.scout.setFastStowActive(fast);
            this.phase = Phase.PUT_BACK_BOW;
            this.phaseTicks = 0;
            int dur = fast ? PUT_BACK_BOW_FAST_TICKS : PUT_BACK_BOW_TICKS;
            this.scout.setActionState(ACTION_PUT_BACK_BOW, dur + 2);
            this.scout.getNavigation().stop();
        }

        @Override
        public void tick() {
            LivingEntity target = this.scout.getTarget();
            boolean hasTarget = target != null && target.isAlive();
            double dist = hasTarget ? Math.sqrt(this.scout.distanceToSqr(target)) : Double.MAX_VALUE;
            boolean inMelee = hasTarget && dist <= MELEE_ENTER_RANGE;

            // Initial entry decision from IDLE
            if (this.phase == Phase.IDLE) {
                if (!hasTarget) {
                    if (this.scout.isBowDrawn()) {
                        startPutBackBow(false, false);
                    }
                    return;
                }
                if (this.scout.areDaggersDrawn()) {
                    if (dist >= BOW_REENTER_RANGE) {
                        this.phase = Phase.SHEATHING_FOR_BOW;
                        this.phaseTicks = 0;
                        this.scout.setDaggersDrawn(false);
                        this.scout.setActionState(ACTION_SHEATHE, 18);
                        this.scout.getNavigation().stop();
                    }
                    return;
                }
                if (!this.scout.isBowDrawn()) {
                    this.phase = Phase.PICK_UP_BOW;
                    this.phaseTicks = 0;
                    this.cycleCooldown = 0;
                    this.scout.setActionState(ACTION_PICK_UP_BOW, PICK_UP_BOW_TICKS + 2);
                    this.scout.getNavigation().stop();
                } else {
                    this.phase = Phase.HOLDING_BOW;
                    this.phaseTicks = 0;
                    this.scout.setActionState(ACTION_HOLDING_BOW, 200);
                }
                return;
            }

            this.phaseTicks++;

            switch (this.phase) {
                case SHEATHING_FOR_BOW -> {
                    this.scout.getNavigation().stop();
                    if (hasTarget) lockFacing(target);
                    if (this.phaseTicks >= 18) {
                        if (hasTarget && dist > MELEE_ENTER_RANGE) {
                            this.phase = Phase.PICK_UP_BOW;
                            this.phaseTicks = 0;
                            this.cycleCooldown = 0;
                            this.scout.setActionState(ACTION_PICK_UP_BOW, PICK_UP_BOW_TICKS + 2);
                        } else {
                            this.phase = Phase.IDLE;
                        }
                    }
                }
                case PICK_UP_BOW -> {
                    this.scout.getNavigation().stop();
                    if (hasTarget) lockFacing(target);
                    if (this.phaseTicks == PICK_UP_BOW_GRAB_TICK) {
                        this.scout.setBowDrawn(true);
                    }
                    if (this.phaseTicks >= PICK_UP_BOW_TICKS) {
                        if (!hasTarget) {
                            startPutBackBow(false, false);
                        } else if (inMelee) {
                            startPutBackBow(true, true);
                        } else {
                            this.phase = Phase.HOLDING_BOW;
                            this.phaseTicks = 0;
                            this.cycleCooldown = 0;
                            this.scout.setActionState(ACTION_HOLDING_BOW, 200);
                        }
                    }
                }
                case HOLDING_BOW -> {
                    if (!hasTarget) {
                        startPutBackBow(false, false);
                        return;
                    }
                    if (inMelee) {
                        startPutBackBow(true, true);
                        return;
                    }
                    if (this.cycleCooldown > 0) this.cycleCooldown--;

                    boolean hasLos = this.scout.getSensing().hasLineOfSight(target);
                    if (dist > BOW_MAX_RANGE || !hasLos) {
                        // Advance toward target (holding bow, NO retreat between shots!)
                        this.scout.getNavigation().moveTo(target, 1.15D);
                        this.scout.getLookControl().setLookAt(target, 30.0F, 30.0F);
                        return;
                    }

                    this.scout.getNavigation().stop();
                    lockFacing(target);
                    if (this.cycleCooldown <= 0) {
                        this.phase = Phase.PICK_ARROWS;
                        this.phaseTicks = 0;
                        this.scout.setActionState(ACTION_PICK_ARROWS, PICK_ARROWS_TICKS + 2);
                    }
                }
                case PICK_ARROWS -> {
                    if (!hasTarget) {
                        startPutBackBow(false, false);
                        return;
                    }
                    if (inMelee) {
                        startPutBackBow(true, true);
                        return;
                    }
                    this.scout.getNavigation().stop();
                    lockFacing(target);
                    if (this.phaseTicks == PICK_ARROWS_SHOW_TICK) {
                        this.scout.setArrowVisibilityMask(ARROW_MASK_ALL);
                    }
                    if (this.phaseTicks >= PICK_ARROWS_TICKS) {
                        // Instantly transition into shooting animation (NO aiming state!)
                        if (this.scout.getRandom().nextFloat() < SEQUENTIAL_CHANCE) {
                            this.phase = Phase.SHOOT_SEQUENTIAL;
                            this.phaseTicks = 0;
                            this.scout.setActionState(ACTION_SHOOT_SEQUENTIAL, SHOOT_SEQUENTIAL_TICKS + 2);
                        } else {
                            this.phase = Phase.SHOOT_VOLLEY;
                            this.phaseTicks = 0;
                            this.scout.setActionState(ACTION_SHOOT_VOLLEY, SHOOT_VOLLEY_TICKS + 2);
                        }
                    }
                }
                case SHOOT_SEQUENTIAL -> {
                    if (inMelee) {
                        startPutBackBow(true, true);
                        return;
                    }
                    this.scout.getNavigation().stop();
                    if (hasTarget) lockFacing(target);

                    if (this.phaseTicks == SEQ_SHOT_1_TICK) {
                        if (hasTarget) this.scout.fireScoutArrow(target, 0.0F);
                        this.scout.setArrowVisibilityMask(arrowMaskAfterSequentialTick(SEQ_SHOT_1_TICK));
                    } else if (this.phaseTicks == SEQ_SHOT_2_TICK) {
                        if (hasTarget) this.scout.fireScoutArrow(target, 0.0F);
                        this.scout.setArrowVisibilityMask(arrowMaskAfterSequentialTick(SEQ_SHOT_2_TICK));
                    } else if (this.phaseTicks == SEQ_SHOT_3_TICK) {
                        if (hasTarget) this.scout.fireScoutArrow(target, 0.0F);
                        this.scout.setArrowVisibilityMask(arrowMaskAfterSequentialTick(SEQ_SHOT_3_TICK));
                    }

                    if (this.phaseTicks >= SHOOT_SEQUENTIAL_TICKS) {
                        this.scout.setArrowVisibilityMask(ARROW_MASK_NONE);
                        if (!hasTarget) {
                            startPutBackBow(false, false);
                        } else {
                            this.phase = Phase.HOLDING_BOW;
                            this.phaseTicks = 0;
                            this.cycleCooldown = BOW_CYCLE_COOLDOWN_TICKS;
                            this.scout.setActionState(ACTION_HOLDING_BOW, 200);
                        }
                    }
                }
                case SHOOT_VOLLEY -> {
                    if (inMelee) {
                        startPutBackBow(true, true);
                        return;
                    }
                    this.scout.getNavigation().stop();
                    if (hasTarget) lockFacing(target);

                    if (this.phaseTicks == VOLLEY_SHOT_TICK) {
                        if (hasTarget) {
                            for (float pitchOffset : SCOUT_VOLLEY_PITCH_OFFSETS_DEG) {
                                this.scout.fireScoutArrow(target, pitchOffset);
                            }
                        }
                        this.scout.setArrowVisibilityMask(ARROW_MASK_NONE);
                    }

                    if (this.phaseTicks >= SHOOT_VOLLEY_TICKS) {
                        this.scout.setArrowVisibilityMask(ARROW_MASK_NONE);
                        if (!hasTarget) {
                            startPutBackBow(false, false);
                        } else {
                            this.phase = Phase.HOLDING_BOW;
                            this.phaseTicks = 0;
                            this.cycleCooldown = BOW_CYCLE_COOLDOWN_TICKS;
                            this.scout.setActionState(ACTION_HOLDING_BOW, 200);
                        }
                    }
                }
                case PUT_BACK_BOW -> {
                    this.scout.getNavigation().stop();
                    int stowTick = this.fastStow ? PUT_BACK_BOW_FAST_STOW_TICK : PUT_BACK_BOW_STOW_TICK;
                    int endTick = this.fastStow ? PUT_BACK_BOW_FAST_TICKS : PUT_BACK_BOW_TICKS;
                    if (this.phaseTicks == stowTick) {
                        this.scout.setBowDrawn(false);
                    }
                    if (this.phaseTicks >= endTick) {
                        this.scout.setBowDrawn(false);
                        this.scout.setFastStowActive(false);
                        this.scout.setArrowVisibilityMask(ARROW_MASK_NONE);
                        boolean drawMelee = this.switchingToMelee && hasTarget;
                        this.phase = Phase.IDLE;
                        this.phaseTicks = 0;
                        this.switchingToMelee = false;
                        this.fastStow = false;
                        if (drawMelee) {
                            this.scout.setDaggersDrawn(true);
                            this.scout.setActionState(ACTION_UNSHEATHE, 18);
                        } else {
                            this.scout.setActionState(ACTION_NONE, 0);
                        }
                    }
                }
            }
        }
    }

    @Override
    public AbstractIllager.IllagerArmPose getArmPose() {
        if (this.isAggressive()) {
            return AbstractIllager.IllagerArmPose.ATTACKING;
        }
        return AbstractIllager.IllagerArmPose.NEUTRAL;
    }

    /**
     * Post-smoke-bomb tactical retreat sprint for regional field Scouts while retaining target aggro.
     */
    private static final class ScoutSmokeRetreatGoal extends Goal {
        private static final double RETREAT_SPEED = 1.32D;

        private final PillagerScoutEntity scout;
        private BlockPos escapePos = null;
        private int repathTicks = 0;

        ScoutSmokeRetreatGoal(PillagerScoutEntity scout) {
            this.scout = scout;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canUse() {
            return this.scout.isAlive() && !this.scout.isAmbushScout() && this.scout.isSmokeRetreating();
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }

        @Override
        public void start() {
            this.escapePos = null;
            this.repathTicks = 0;
        }

        @Override
        public void stop() {
            this.scout.setTacticalSprint(false);
            this.scout.getNavigation().stop();
            this.escapePos = null;
        }

        @Override
        public void tick() {
            if (!(this.scout.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            LivingEntity threat = this.scout.getTarget();
            if (threat == null || !threat.isAlive()) {
                threat = this.scout.getLastHurtByMob();
            }

            if (this.scout.isSmokeBombImpactPending() || this.scout.getActionState() == ACTION_SMOKE_BOMB) {
                this.scout.setTacticalSprint(false);
                this.scout.getNavigation().stop();
                if (threat != null) {
                    this.scout.getLookControl().setLookAt(threat, 30.0F, 30.0F);
                }
                return;
            }

            this.scout.setTacticalSprint(true);
            if (this.repathTicks > 0) {
                this.repathTicks--;
            }

            boolean needWaypoint = this.escapePos == null
                    || this.scout.blockPosition().closerThan(this.escapePos, 2.5D)
                    || (this.repathTicks <= 0 && this.scout.getNavigation().isDone());
            if (needWaypoint) {
                this.escapePos = pickRetreatWaypoint(serverLevel, threat);
                this.repathTicks = 15;
            }
            if (this.escapePos != null && (this.scout.getNavigation().isDone() || this.scout.tickCount % 10 == 0)) {
                this.scout.getNavigation().moveTo(
                        this.escapePos.getX() + 0.5D,
                        this.escapePos.getY(),
                        this.escapePos.getZ() + 0.5D,
                        RETREAT_SPEED
                );
            }
        }

        private BlockPos pickRetreatWaypoint(ServerLevel level, LivingEntity threat) {
            Vec3 away = null;
            if (threat != null) {
                Vec3 delta = this.scout.position().subtract(threat.position());
                Vec3 horiz = new Vec3(delta.x, 0.0D, delta.z);
                if (horiz.lengthSqr() > 1.0E-4D) {
                    away = horiz.normalize();
                }
            }
            double baseAngle = away != null
                    ? Math.atan2(away.z, away.x)
                    : this.scout.getRandom().nextDouble() * Math.PI * 2.0D;

            BlockPos best = null;
            double bestDistSq = -1.0D;
            for (int attempt = 0; attempt < 16; attempt++) {
                double spread = (this.scout.getRandom().nextDouble() - 0.5D) * Math.PI * 0.9D;
                double angle = baseAngle + spread;
                double dist = 14.0D + this.scout.getRandom().nextDouble() * 6.0D;
                int tx = (int) Math.round(this.scout.getX() + Math.cos(angle) * dist);
                int tz = (int) Math.round(this.scout.getZ() + Math.sin(angle) * dist);

                int y = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, tx, tz);
                if (y == Integer.MIN_VALUE) {
                    continue;
                }
                BlockPos cand = new BlockPos(tx, y, tz);
                if (!level.getFluidState(cand).isEmpty() || !level.getFluidState(cand.below()).isEmpty()) {
                    continue;
                }
                BlockState below = level.getBlockState(cand.below());
                if (!below.blocksMotion() || level.getBlockState(cand).blocksMotion() || level.getBlockState(cand.above()).blocksMotion()) {
                    continue;
                }
                double score = threat != null ? cand.distToCenterSqr(threat.getX(), cand.getY(), threat.getZ()) : cand.distSqr(this.scout.blockPosition());
                if (score > bestDistSq) {
                    bestDistSq = score;
                    best = cand;
                }
            }
            if (best == null) {
                double angle = baseAngle;
                int tx = (int) Math.round(this.scout.getX() + Math.cos(angle) * 14.0D);
                int tz = (int) Math.round(this.scout.getZ() + Math.sin(angle) * 14.0D);
                best = new BlockPos(tx, this.scout.getBlockY(), tz);
            }
            return best;
        }
    }
}
