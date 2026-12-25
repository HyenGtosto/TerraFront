package com.terrafront.entity.humanity;

import com.terrafront.ai.goal.combat.ScoutReconGoal;
import com.terrafront.entity.ScoutBowStateMath;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import com.terrafront.entity.projectile.SpotterSpectralArrowEntity;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Villager Spotter entity serving two tower roles:
 * - Watcher Tower (default): repositions across the tower deck for arrow-clear LOS and fires
 *   high-speed zero-gravity spectral arrows using the Scout-parity bow/arrow-picking cycle.
 * - Warhorn Tower (warhornSentry = true): scans actual cardinal border directions with the
 *   spyglass every 30s (ACTION_LOOK) and blows the horn (ACTION_ALERT) on siege triggers.
 */
public class VillagerSpotterEntity extends AbstractHumanityGuardEntity {

    private static final double SCAN_RANGE = 56.0D;
    private static final double SENTRY_LEASH_DIST_SQ = 2.0D * 2.0D;
    private static final int DECK_RADIUS = 3;
    private static final int HOLD_CYCLE_COOLDOWN_TICKS = 20;
    private static final int BORDER_LOOK_INTERVAL_TICKS = 600; // 30 seconds
    private static final int NO_LOS_PATIENCE_TICKS = 40;
    private static final int[][] CARDINAL_OFFSETS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    public static final float[] SPOTTER_VOLLEY_PITCH_OFFSETS_DEG = ScoutBowStateMath.SPOTTER_VOLLEY_PITCH_OFFSETS_DEG;

    private static final EntityDataAccessor<Boolean> WARHORN_SENTRY =
            SynchedEntityData.defineId(VillagerSpotterEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BOW_DRAWN =
            SynchedEntityData.defineId(VillagerSpotterEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Byte> ARROW_VISIBILITY_MASK =
            SynchedEntityData.defineId(VillagerSpotterEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> ACTION_STATE =
            SynchedEntityData.defineId(VillagerSpotterEntity.class, EntityDataSerializers.BYTE);

    public static final byte ACTION_NONE = PillagerScoutEntity.ACTION_NONE;
    public static final byte ACTION_LOOK = PillagerScoutEntity.ACTION_LOOK;
    public static final byte ACTION_ALERT = PillagerScoutEntity.ACTION_ALERT;
    public static final byte ACTION_PICK_UP_BOW = PillagerScoutEntity.ACTION_PICK_UP_BOW;
    public static final byte ACTION_PUT_BACK_BOW = PillagerScoutEntity.ACTION_PUT_BACK_BOW;
    public static final byte ACTION_HOLDING_BOW = PillagerScoutEntity.ACTION_HOLDING_BOW;
    public static final byte ACTION_PICK_ARROWS = PillagerScoutEntity.ACTION_PICK_ARROWS;
    public static final byte ACTION_SHOOT_SEQUENTIAL = PillagerScoutEntity.ACTION_SHOOT_SEQUENTIAL;
    public static final byte ACTION_SHOOT_VOLLEY = PillagerScoutEntity.ACTION_SHOOT_VOLLEY;

    private static final RawAnimation ANIM_LOOK_ONCE = RawAnimation.begin().thenPlay("look");
    private static final RawAnimation ANIM_ALERT = RawAnimation.begin().thenPlay("alert");
    private static final RawAnimation ANIM_WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation ANIM_PICK_UP_BOW = RawAnimation.begin().thenPlay("pick_up_bow");
    private static final RawAnimation ANIM_PUT_BACK_BOW = RawAnimation.begin().thenPlay("put_back_bow");
    private static final RawAnimation ANIM_HOLDING_BOW = RawAnimation.begin().thenLoop("holding_bow");
    private static final RawAnimation ANIM_PICK_ARROWS = RawAnimation.begin().thenPlay("pick_arrows");
    private static final RawAnimation ANIM_SHOOT_SEQUENTIAL = RawAnimation.begin().thenPlay("shoot_sequential");
    private static final RawAnimation ANIM_SHOOT_VOLLEY = RawAnimation.begin().thenPlay("shoot_volley");

    private int scanCooldown = 0;
    private int phaseTicks = 0;
    private int cycleCooldown = 0;
    private int noLosTicks = 0;
    private int vantageRepathTicks = 0;
    private byte lastActionState = ACTION_NONE;

    // Warhorn sentry state
    private int borderLookCooldown = 100;
    private int borderCycleIndex = 0;
    private int timedActionTicks = 0;
    private float lockedYaw = 0.0F;

    public VillagerSpotterEntity(EntityType<? extends VillagerSpotterEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return net.minecraft.world.entity.Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.24D)
                .add(Attributes.ARMOR, 2.0D)
                .add(Attributes.FOLLOW_RANGE, SCAN_RANGE);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(WARHORN_SENTRY, false);
        builder.define(BOW_DRAWN, false);
        builder.define(ARROW_VISIBILITY_MASK, PillagerScoutEntity.ARROW_MASK_NONE);
        builder.define(ACTION_STATE, ACTION_NONE);
    }

    public boolean isWarhornSentry() {
        return this.entityData.get(WARHORN_SENTRY);
    }

    public void setWarhornSentry(boolean sentry) {
        this.entityData.set(WARHORN_SENTRY, sentry);
        if (sentry) {
            setBowDrawn(false);
            setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
            setTarget(null);
        }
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

    public void setActionState(byte state) {
        this.entityData.set(ACTION_STATE, state);
    }

    public void triggerWarhornBlow(@Nullable Vec3 faceTowardPos) {
        if (this.level().isClientSide()) {
            return;
        }
        setBowDrawn(false);
        setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
        setTarget(null);
        if (faceTowardPos != null) {
            this.lockedYaw = yawToward(faceTowardPos.x - this.getX(), faceTowardPos.z - this.getZ());
        } else if (this.level() instanceof ServerLevel sl) {
            this.lockedYaw = pickNextBorderDirectionYaw(sl);
        } else {
            this.lockedYaw = this.getYRot();
        }
        applyLockedYaw(this.lockedYaw);
        setActionState(ACTION_ALERT);
        this.timedActionTicks = ScoutReconGoal.ALERT_HORN_DURATION_TICKS;
        this.getNavigation().stop();
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, LivingEntity.class, 24.0F) {
            @Override
            public boolean canUse() {
                return !VillagerSpotterEntity.this.isWarhornSentry()
                        && VillagerSpotterEntity.this.getTarget() == null
                        && !VillagerSpotterEntity.this.isBowDrawn()
                        && super.canUse();
            }
        });
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return !VillagerSpotterEntity.this.isWarhornSentry()
                        && VillagerSpotterEntity.this.getTarget() == null
                        && !VillagerSpotterEntity.this.isBowDrawn()
                        && super.canUse();
            }
        });
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (this.level().isClientSide()) {
            return;
        }

        if (isWarhornSentry()) {
            tickWarhornSentry();
            return;
        }

        tickWatcherDeckLeash();

        if (this.scanCooldown-- <= 0) {
            this.scanCooldown = 10;
            LivingEntity best = findBestSpotTarget();
            this.setTarget(best);
        }

        LivingEntity target = this.getTarget();
        if (target != null && (!target.isAlive() || this.distanceToSqr(target) > SCAN_RANGE * SCAN_RANGE || !isHostileTarget(target))) {
            this.setTarget(null);
            target = null;
        }

        tickBowStateMachine(target);
    }

    private void tickWarhornSentry() {
        setTarget(null);
        setBowDrawn(false);
        setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);

        BlockPos perch = this.getPostPos();
        if (perch != null) {
            double distSq = this.distanceToSqr(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D);
            if (distSq > SENTRY_LEASH_DIST_SQ) {
                if (distSq > 36.0D) {
                    this.teleportTo(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D);
                } else {
                    this.getNavigation().moveTo(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D, 1.0D);
                }
            }
        }

        if (this.timedActionTicks > 0) {
            this.timedActionTicks--;
            this.getNavigation().stop();
            applyLockedYaw(this.lockedYaw);
            if (this.timedActionTicks == 0) {
                setActionState(ACTION_NONE);
            }
            return;
        }

        if (this.borderLookCooldown > 0) {
            this.borderLookCooldown--;
        } else if (this.level() instanceof ServerLevel sl) {
            this.borderLookCooldown = BORDER_LOOK_INTERVAL_TICKS;
            this.lockedYaw = pickNextBorderDirectionYaw(sl);
            applyLockedYaw(this.lockedYaw);
            setActionState(ACTION_LOOK);
            this.timedActionTicks = ScoutReconGoal.LOOK_DURATION_TICKS;
            this.getNavigation().stop();
        }
    }

    private float pickNextBorderDirectionYaw(ServerLevel level) {
        RegionData regions = RegionData.get(level);
        int homeRX = this.getHomeRegionX();
        int homeRZ = this.getHomeRegionZ();
        List<int[]> aiBorders = new ArrayList<>();
        List<int[]> otherBorders = new ArrayList<>();

        for (int[] off : CARDINAL_OFFSETS) {
            RegionData.Region neighbor = regions.regionAt(homeRX + off[0], homeRZ + off[1]);
            if (neighbor.owner().isAI()) {
                aiBorders.add(off);
            } else if (neighbor.owner() != Faction.HUMANITY
                    || !Objects.equals(this.getOwnerFactionId(), neighbor.playerFactionId())) {
                otherBorders.add(off);
            }
        }

        List<int[]> pool = !aiBorders.isEmpty() ? aiBorders : (!otherBorders.isEmpty() ? otherBorders : List.of(CARDINAL_OFFSETS));
        int[] chosen = pool.get(Math.floorMod(this.borderCycleIndex++, pool.size()));
        return yawToward(chosen[0], chosen[1]);
    }

    private static float yawToward(double dx, double dz) {
        return (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
    }

    private void applyLockedYaw(float yaw) {
        this.setYRot(yaw);
        this.yBodyRot = yaw;
        this.yHeadRot = yaw;
    }

    private void tickWatcherDeckLeash() {
        BlockPos perch = this.getPostPos();
        if (perch == null) {
            return;
        }
        double dx = Math.abs(this.getX() - (perch.getX() + 0.5D));
        double dz = Math.abs(this.getZ() - (perch.getZ() + 0.5D));
        double dy = this.getY() - perch.getY();
        if (dx > 6.0D || dz > 6.0D || dy < -2.0D || dy > 3.5D) {
            this.teleportTo(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D);
            this.getNavigation().stop();
        } else if (dx > DECK_RADIUS + 0.5D || dz > DECK_RADIUS + 0.5D) {
            this.getNavigation().moveTo(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D, 1.05D);
        }
    }

    private void lockFacing(LivingEntity target) {
        float yaw = yawToward(target.getX() - this.getX(), target.getZ() - this.getZ());
        applyLockedYaw(yaw);
        this.getLookControl().setLookAt(target, 45.0F, 45.0F);
    }

    private void startPutBackBow() {
        setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
        setActionState(ACTION_PUT_BACK_BOW);
        this.phaseTicks = 0;
        this.noLosTicks = 0;
    }

    private void tickBowStateMachine(LivingEntity target) {
        boolean hasTarget = target != null && target.isAlive();
        byte state = getActionState();

        if (state == ACTION_NONE) {
            if (hasTarget) {
                setActionState(ACTION_PICK_UP_BOW);
                this.phaseTicks = 0;
                this.cycleCooldown = 0;
                this.noLosTicks = 0;
                this.getNavigation().stop();
            } else if (isBowDrawn()) {
                startPutBackBow();
            }
            return;
        }

        this.phaseTicks++;

        switch (state) {
            case ACTION_PICK_UP_BOW -> {
                this.getNavigation().stop();
                if (hasTarget) lockFacing(target);
                if (this.phaseTicks == PillagerScoutEntity.PICK_UP_BOW_GRAB_TICK) {
                    setBowDrawn(true);
                }
                if (this.phaseTicks >= PillagerScoutEntity.PICK_UP_BOW_TICKS) {
                    if (!hasTarget) {
                        startPutBackBow();
                    } else {
                        setActionState(ACTION_HOLDING_BOW);
                        this.phaseTicks = 0;
                        this.cycleCooldown = 0;
                        this.noLosTicks = 0;
                    }
                }
            }
            case ACTION_HOLDING_BOW -> {
                if (!hasTarget) {
                    startPutBackBow();
                    return;
                }
                if (this.cycleCooldown > 0) {
                    this.cycleCooldown--;
                }
                if (!hasClearShotFrom(this.position(), target)) {
                    this.noLosTicks++;
                    if (this.vantageRepathTicks-- <= 0 || this.getNavigation().isDone()) {
                        this.vantageRepathTicks = 12;
                        BlockPos vantage = findBestDeckVantage(target);
                        if (vantage != null) {
                            this.getNavigation().moveTo(vantage.getX() + 0.5D, vantage.getY(), vantage.getZ() + 0.5D, 1.05D);
                            this.noLosTicks = Math.min(this.noLosTicks, NO_LOS_PATIENCE_TICKS - 10);
                        }
                    }
                    this.getLookControl().setLookAt(target, 30.0F, 30.0F);
                    if (this.noLosTicks >= NO_LOS_PATIENCE_TICKS) {
                        this.setTarget(null);
                        this.noLosTicks = 0;
                    }
                    return;
                }

                this.noLosTicks = 0;
                this.getNavigation().stop();
                lockFacing(target);
                if (this.cycleCooldown <= 0) {
                    setActionState(ACTION_PICK_ARROWS);
                    this.phaseTicks = 0;
                }
            }
            case ACTION_PICK_ARROWS -> {
                if (!hasTarget) {
                    startPutBackBow();
                    return;
                }
                this.getNavigation().stop();
                lockFacing(target);
                if (this.phaseTicks == PillagerScoutEntity.PICK_ARROWS_SHOW_TICK) {
                    setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_ALL);
                }
                if (this.phaseTicks >= PillagerScoutEntity.PICK_ARROWS_TICKS) {
                    if (!hasClearShotFrom(this.position(), target)) {
                        setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
                        setActionState(ACTION_HOLDING_BOW);
                        this.phaseTicks = 0;
                        return;
                    }
                    if (this.getRandom().nextFloat() < PillagerScoutEntity.SEQUENTIAL_CHANCE) {
                        setActionState(ACTION_SHOOT_SEQUENTIAL);
                    } else {
                        setActionState(ACTION_SHOOT_VOLLEY);
                    }
                    this.phaseTicks = 0;
                }
            }
            case ACTION_SHOOT_SEQUENTIAL -> {
                this.getNavigation().stop();
                LivingEntity shotTarget = ensureBurstTarget(target);
                if (shotTarget != null) lockFacing(shotTarget);

                if (this.phaseTicks == PillagerScoutEntity.SEQ_SHOT_1_TICK) {
                    if (shotTarget != null && hasClearShotFrom(this.position(), shotTarget)) fireSpectralArrow(shotTarget, 0.0F);
                    setArrowVisibilityMask(PillagerScoutEntity.arrowMaskAfterSequentialTick(PillagerScoutEntity.SEQ_SHOT_1_TICK));
                } else if (this.phaseTicks == PillagerScoutEntity.SEQ_SHOT_2_TICK) {
                    if (shotTarget != null && hasClearShotFrom(this.position(), shotTarget)) fireSpectralArrow(shotTarget, 0.0F);
                    setArrowVisibilityMask(PillagerScoutEntity.arrowMaskAfterSequentialTick(PillagerScoutEntity.SEQ_SHOT_2_TICK));
                } else if (this.phaseTicks == PillagerScoutEntity.SEQ_SHOT_3_TICK) {
                    if (shotTarget != null && hasClearShotFrom(this.position(), shotTarget)) fireSpectralArrow(shotTarget, 0.0F);
                    setArrowVisibilityMask(PillagerScoutEntity.arrowMaskAfterSequentialTick(PillagerScoutEntity.SEQ_SHOT_3_TICK));
                }

                if (this.phaseTicks >= PillagerScoutEntity.SHOOT_SEQUENTIAL_TICKS) {
                    setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
                    if (shotTarget == null) {
                        startPutBackBow();
                    } else {
                        setActionState(ACTION_HOLDING_BOW);
                        this.phaseTicks = 0;
                        this.cycleCooldown = HOLD_CYCLE_COOLDOWN_TICKS;
                    }
                }
            }
            case ACTION_SHOOT_VOLLEY -> {
                this.getNavigation().stop();
                LivingEntity shotTarget = ensureBurstTarget(target);
                if (shotTarget != null) lockFacing(shotTarget);

                if (this.phaseTicks == PillagerScoutEntity.VOLLEY_SHOT_TICK) {
                    if (shotTarget != null && hasClearShotFrom(this.position(), shotTarget)) {
                        for (float pitchOffset : SPOTTER_VOLLEY_PITCH_OFFSETS_DEG) {
                            fireSpectralArrow(shotTarget, pitchOffset);
                        }
                    }
                    setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
                }

                if (this.phaseTicks >= PillagerScoutEntity.SHOOT_VOLLEY_TICKS) {
                    setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
                    if (shotTarget == null) {
                        startPutBackBow();
                    } else {
                        setActionState(ACTION_HOLDING_BOW);
                        this.phaseTicks = 0;
                        this.cycleCooldown = HOLD_CYCLE_COOLDOWN_TICKS;
                    }
                }
            }
            case ACTION_PUT_BACK_BOW -> {
                this.getNavigation().stop();
                if (this.phaseTicks == PillagerScoutEntity.PUT_BACK_BOW_STOW_TICK) {
                    setBowDrawn(false);
                }
                if (this.phaseTicks >= PillagerScoutEntity.PUT_BACK_BOW_TICKS) {
                    setBowDrawn(false);
                    setArrowVisibilityMask(PillagerScoutEntity.ARROW_MASK_NONE);
                    setActionState(ACTION_NONE);
                    this.phaseTicks = 0;
                }
            }
            default -> {
                setActionState(ACTION_NONE);
                this.phaseTicks = 0;
            }
        }
    }

    private LivingEntity ensureBurstTarget(LivingEntity current) {
        if (current != null && current.isAlive() && isHostileTarget(current)) {
            return current;
        }
        LivingEntity next = findBestSpotTarget();
        this.setTarget(next);
        return next;
    }

    private LivingEntity findBestSpotTarget() {
        AABB box = this.getBoundingBox().inflate(SCAN_RANGE, 32.0D, SCAN_RANGE);
        List<LivingEntity> list = this.level().getEntitiesOfClass(LivingEntity.class, box, this::isHostileTarget);
        LivingEntity bestNonGlowing = null;
        double bestNonGlowDist = Double.MAX_VALUE;
        LivingEntity bestAny = null;
        double bestAnyDist = Double.MAX_VALUE;

        for (LivingEntity e : list) {
            double d = this.distanceToSqr(e);
            if (d > SCAN_RANGE * SCAN_RANGE) {
                continue;
            }
            boolean hasShot = hasClearShotFrom(this.position(), e) || findBestDeckVantage(e) != null;
            if (!hasShot) {
                continue;
            }
            if (!e.hasEffect(MobEffects.GLOWING) && d < bestNonGlowDist) {
                bestNonGlowDist = d;
                bestNonGlowing = e;
            }
            if (d < bestAnyDist) {
                bestAnyDist = d;
                bestAny = e;
            }
        }
        return bestNonGlowing != null ? bestNonGlowing : bestAny;
    }

    private List<BlockPos> collectWalkableDeckTiles(BlockPos deckCenter) {
        List<BlockPos> tiles = new ArrayList<>();
        Level lvl = this.level();
        int baseY = deckCenter.getY();
        for (int dx = -DECK_RADIUS; dx <= DECK_RADIUS; dx++) {
            for (int dz = -DECK_RADIUS; dz <= DECK_RADIUS; dz++) {
                BlockPos p = new BlockPos(deckCenter.getX() + dx, baseY, deckCenter.getZ() + dz);
                if (!lvl.hasChunkAt(p)) {
                    continue;
                }
                BlockState floor = lvl.getBlockState(p.below());
                if (!floor.blocksMotion() || floor.getBlock() instanceof TrapDoorBlock || floor.getBlock() instanceof LadderBlock) {
                    continue;
                }
                if (lvl.getBlockState(p).blocksMotion() || lvl.getBlockState(p.above()).blocksMotion()) {
                    continue;
                }
                tiles.add(p);
            }
        }
        return tiles;
    }

    @Nullable
    private BlockPos findBestDeckVantage(LivingEntity target) {
        BlockPos perch = this.getPostPos();
        if (perch == null) {
            return null;
        }
        BlockPos best = null;
        double bestTargetDistSq = Double.MAX_VALUE;
        for (BlockPos tile : collectWalkableDeckTiles(perch)) {
            Vec3 standPos = Vec3.atBottomCenterOf(tile);
            if (!hasClearShotFrom(standPos, target)) {
                continue;
            }
            double dx = standPos.x - target.getX();
            double dz = standPos.z - target.getZ();
            double dSq = dx * dx + dz * dz;
            if (dSq < bestTargetDistSq) {
                bestTargetDistSq = dSq;
                best = tile;
            }
        }
        return best;
    }

    private boolean hasClearShotFrom(Vec3 standFeetPos, LivingEntity target) {
        Vec3 arrowSpawn = new Vec3(standFeetPos.x, standFeetPos.y + this.getEyeHeight() - 0.15D, standFeetPos.z);
        Vec3 targetAim = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.65D, target.getZ());
        Level lvl = this.level();
        HitResult primary = lvl.clip(new ClipContext(arrowSpawn, targetAim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (primary.getType() != HitResult.Type.MISS) {
            return false;
        }
        // Check slight downward clearance so steep tower shots never clip the deck lip
        Vec3 lowerOrigin = arrowSpawn.add(0.0D, -0.25D, 0.0D);
        HitResult clearance = lvl.clip(new ClipContext(lowerOrigin, targetAim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return clearance.getType() == HitResult.Type.MISS;
    }

    private void fireSpectralArrow(LivingEntity target, float pitchOffsetDeg) {
        SpotterSpectralArrowEntity arrow = new SpotterSpectralArrowEntity(this.level(), this);
        double spawnY = this.getEyeY() - 0.15D;
        arrow.setPos(this.getX(), spawnY, this.getZ());
        double dx = target.getX() - this.getX();
        double dy = (target.getY() + target.getBbHeight() * 0.65D) - spawnY;
        double dz = target.getZ() - this.getZ();
        Vec3 dir = PillagerScoutEntity.rotateDirectionPitch(new Vec3(dx, dy, dz), pitchOffsetDeg);
        arrow.shoot(dir.x, dir.y, dir.z, SpotterSpectralArrowEntity.SPEED_BLOCKS_PER_TICK, 0.25F);
        this.level().addFreshEntity(arrow);
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.SKELETON_SHOOT, SoundSource.NEUTRAL, 1.0F, 1.25F);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("warhorn_sentry", isWarhornSentry());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setWarhornSentry(tag.getBoolean("warhorn_sentry"));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 4, this::movementPredicate));
        controllers.add(new AnimationController<>(this, "action", 2, this::actionPredicate));
    }

    private PlayState movementPredicate(AnimationState<VillagerSpotterEntity> state) {
        byte action = getActionState();
        if (action == ACTION_LOOK
                || action == ACTION_ALERT
                || action == ACTION_PICK_UP_BOW
                || action == ACTION_PUT_BACK_BOW
                || action == ACTION_PICK_ARROWS
                || action == ACTION_SHOOT_SEQUENTIAL
                || action == ACTION_SHOOT_VOLLEY) {
            return PlayState.STOP;
        }
        boolean moving = state.isMoving()
                || this.walkAnimation.isMoving()
                || this.walkAnimation.speed() > 0.001F
                || state.getLimbSwingAmount() > 0.001F
                || this.getDeltaMovement().horizontalDistanceSqr() > 0.00005D
                || (this.getX() != this.xo || this.getZ() != this.zo);
        if (moving) {
            return state.setAndContinue(ANIM_WALK);
        }
        return PlayState.STOP;
    }

    private PlayState actionPredicate(AnimationState<VillagerSpotterEntity> state) {
        byte action = getActionState();
        if (action != this.lastActionState) {
            boolean bowChain = PillagerScoutEntity.isBowAction(action) && PillagerScoutEntity.isBowAction(this.lastActionState);
            state.getController().transitionLength(bowChain ? 0 : 2);
            state.getController().forceAnimationReset();
            this.lastActionState = action;
        }

        return switch (action) {
            case ACTION_LOOK -> state.setAndContinue(ANIM_LOOK_ONCE);
            case ACTION_ALERT -> state.setAndContinue(ANIM_ALERT);
            case ACTION_PICK_UP_BOW -> state.setAndContinue(ANIM_PICK_UP_BOW);
            case ACTION_PUT_BACK_BOW -> state.setAndContinue(ANIM_PUT_BACK_BOW);
            case ACTION_HOLDING_BOW -> state.setAndContinue(ANIM_HOLDING_BOW);
            case ACTION_PICK_ARROWS -> state.setAndContinue(ANIM_PICK_ARROWS);
            case ACTION_SHOOT_SEQUENTIAL -> state.setAndContinue(ANIM_SHOOT_SEQUENTIAL);
            case ACTION_SHOOT_VOLLEY -> state.setAndContinue(ANIM_SHOOT_VOLLEY);
            default -> PlayState.STOP;
        };
    }
}
