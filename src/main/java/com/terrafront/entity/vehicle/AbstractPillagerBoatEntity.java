package com.terrafront.entity.vehicle;

import com.terrafront.entity.AlliedFactionHelper;

import com.terrafront.mission.site.water.WaterSurfacePathfinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Base entity for scripted multi-seat Pillager watercraft used in river patrols
 * and mission-controlled tactical water approaches.
 *
 * Crew do not self-mount or drive this entity; missions/managers embark crew into explicit
 * seat slots and drive AI via {@link BoatChasePlayerGoal} and {@link BoatPatrolGoal}.
 */
public abstract class AbstractPillagerBoatEntity extends PathfinderMob implements GeoEntity {

    public enum BoatAiState {
        PATROL,
        CHASE
    }

    protected static final EntityDataAccessor<Boolean> IS_MOVING =
            SynchedEntityData.defineId(AbstractPillagerBoatEntity.class, EntityDataSerializers.BOOLEAN);
    protected static final EntityDataAccessor<String> SEAT_ENTITY_IDS =
            SynchedEntityData.defineId(AbstractPillagerBoatEntity.class, EntityDataSerializers.STRING);

    private static final RawAnimation ANIM_MOVING = RawAnimation.begin().thenLoop("moving");
    private static final float MAX_TURN_DEG_PER_TICK = 6.0F;
    private static final double WATERLINE_OFFSET_Y = 0.35D;
    private static final int EMPTY_BOAT_SINK_TICKS = 100;
    private static final double PATROL_CHASE_DETECT_RANGE = 36.0D;
    private static final double PATROL_CHASE_LOSE_RANGE = 48.0D;
    private static final double MISSION_CHASE_DETECT_RANGE = 64.0D;
    private static final double MISSION_CHASE_LOSE_RANGE = 72.0D;
    private static final double CHASE_WATER_STANDOFF_BLOCKS = 10.0D;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private final UUID[] seatOccupants;
    private final int[] syncedSeatEntityIds;
    private final List<BlockPos> patrolCheckpoints = new ArrayList<>();
    private int targetWaterY = 62;
    private int currentCheckpointIndex = 0;
    private int checkpointDirection = 1;
    private boolean autoStartCruising = true;
    private boolean hasEverHadPassenger = false;
    private boolean abandonedEmpty = false;
    private int emptyTicks = 0;
    private BoatAiState aiState = BoatAiState.PATROL;
    private boolean missionChaseMode = false;
    @Nullable
    private UUID forcedChaseTargetUuid = null;

    protected AbstractPillagerBoatEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.seatOccupants = new UUID[getMaxPassengers()];
        this.syncedSeatEntityIds = new int[getMaxPassengers()];
        Arrays.fill(this.syncedSeatEntityIds, -1);
        this.xpReward = 8;
    }

    public abstract int getMaxPassengers();

    /**
     * Bench seat offsets in entity-local space where +Z is bow forward and +X is left/port.
     */
    protected abstract Vec3[] getSeatOffsets();

    protected abstract double getCruiseSpeed();

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        // Prevent Mob.updateControlFlags() from locking Goal.Flag.MOVE/LOOK when Pillagers sit on board
        return null;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    protected BodyRotationControl createBodyControl() {
        return new BodyRotationControl(this) {
            @Override
            public void clientTick() {
                yBodyRot = getYRot();
                yHeadRot = getYRot();
            }
        };
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(IS_MOVING, false);
        builder.define(SEAT_ENTITY_IDS, "");
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (SEAT_ENTITY_IDS.equals(key)) {
            parseSyncedSeatEntityIds(this.entityData.get(SEAT_ENTITY_IDS));
        }
    }

    private void parseSyncedSeatEntityIds(String raw) {
        Arrays.fill(this.syncedSeatEntityIds, -1);
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String[] parts = raw.split(",", -1);
        int limit = Math.min(parts.length, this.syncedSeatEntityIds.length);
        for (int i = 0; i < limit; i++) {
            try {
                this.syncedSeatEntityIds[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ex) {
                com.terrafront.Terrafront.LOGGER.debug("Invalid synced boat seat entity id '{}': {}", parts[i], ex.getMessage());
                this.syncedSeatEntityIds[i] = -1;
            }
        }
    }

    private void syncSeatEntityIds() {
        if (this.level().isClientSide) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        List<Entity> passengers = this.getPassengers();
        for (int i = 0; i < this.seatOccupants.length; i++) {
            int entityId = -1;
            UUID occupantUuid = this.seatOccupants[i];
            if (occupantUuid != null) {
                for (Entity p : passengers) {
                    if (occupantUuid.equals(p.getUUID())) {
                        entityId = p.getId();
                        break;
                    }
                }
            }
            this.syncedSeatEntityIds[i] = entityId;
            if (i > 0) {
                sb.append(',');
            }
            sb.append(entityId);
        }
        String encoded = sb.toString();
        if (!encoded.equals(this.entityData.get(SEAT_ENTITY_IDS))) {
            this.entityData.set(SEAT_ENTITY_IDS, encoded);
        }
    }

    public void markAbandonedEmpty() {
        this.abandonedEmpty = true;
        this.autoStartCruising = false;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new BoatChasePlayerGoal(this));
        this.goalSelector.addGoal(2, new BoatPatrolGoal(this));
    }

    public boolean isBoatMoving() {
        return this.entityData.get(IS_MOVING);
    }

    public void setBoatMoving(boolean moving) {
        this.entityData.set(IS_MOVING, moving);
    }

    public BoatAiState getAiState() {
        return aiState;
    }

    public boolean isMissionChaseMode() {
        return missionChaseMode;
    }

    public void setMissionChaseMode(boolean enabled) {
        this.missionChaseMode = enabled;
        if (enabled) {
            this.aiState = BoatAiState.CHASE;
        }
    }

    public void setForcedChaseTarget(@Nullable LivingEntity target) {
        this.forcedChaseTargetUuid = target != null ? target.getUUID() : null;
        if (target != null) {
            this.missionChaseMode = true;
            this.aiState = BoatAiState.CHASE;
        }
    }

    public int getTargetWaterY() {
        return targetWaterY;
    }

    public void setTargetWaterY(int waterY) {
        this.targetWaterY = waterY;
    }

    public List<BlockPos> getPatrolCheckpoints() {
        return patrolCheckpoints;
    }

    public void setPatrolCheckpoints(List<BlockPos> checkpoints, int waterY) {
        this.patrolCheckpoints.clear();
        if (checkpoints != null) {
            this.patrolCheckpoints.addAll(checkpoints);
        }
        this.targetWaterY = waterY;
        this.currentCheckpointIndex = this.patrolCheckpoints.size() > 1 ? 1 : 0;
        this.checkpointDirection = 1;
        this.autoStartCruising = true;
    }

    public void setInitialCheckpointIndex(int index) {
        if (this.patrolCheckpoints.isEmpty()) {
            this.currentCheckpointIndex = 0;
            return;
        }
        this.currentCheckpointIndex = Mth.clamp(index, 0, this.patrolCheckpoints.size() - 1);
    }

    /**
     * Scripted embarkation into an explicit bench slot without allowing vanilla passenger stacking.
     */
    public boolean embarkPassenger(Mob passenger, int slot) {
        if (passenger == null || !passenger.isAlive() || slot < 0 || slot >= this.seatOccupants.length) {
            return false;
        }
        if (this.seatOccupants[slot] != null && !this.seatOccupants[slot].equals(passenger.getUUID())) {
            for (Entity existing : this.getPassengers()) {
                if (existing.getUUID().equals(this.seatOccupants[slot]) && existing.isAlive()) {
                    return false;
                }
            }
        }
        this.seatOccupants[slot] = passenger.getUUID();
        boolean mounted = passenger.startRiding(this, true);
        if (mounted) {
            this.hasEverHadPassenger = true;
            this.emptyTicks = 0;
            passenger.setYRot(this.getYRot());
            passenger.yBodyRot = this.getYRot();
            passenger.yHeadRot = this.getYRot();
            syncSeatEntityIds();
            positionRider(passenger, Entity::setPos);
        } else {
            this.seatOccupants[slot] = null;
            syncSeatEntityIds();
        }
        return mounted;
    }

    /**
     * Scripted disembarkation helper for future shoreline landing sequences.
     */
    public void disembarkAll() {
        this.autoStartCruising = false;
        this.missionChaseMode = false;
        this.setBoatMoving(false);
        this.setDeltaMovement(Vec3.ZERO);
        this.ejectPassengers();
        Arrays.fill(this.seatOccupants, null);
        syncSeatEntityIds();
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return this.getPassengers().size() < getMaxPassengers();
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (!this.level().isClientSide) {
            this.hasEverHadPassenger = true;
            this.emptyTicks = 0;
            if (findServerSeatSlot(passenger.getUUID()) < 0) {
                for (int i = 0; i < this.seatOccupants.length; i++) {
                    if (this.seatOccupants[i] == null) {
                        this.seatOccupants[i] = passenger.getUUID();
                        break;
                    }
                }
            }
            syncSeatEntityIds();
        }
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (this.level().isClientSide) {
            return;
        }
        UUID id = passenger.getUUID();
        for (int i = 0; i < this.seatOccupants.length; i++) {
            if (id.equals(this.seatOccupants[i])) {
                this.seatOccupants[i] = null;
            }
        }
        syncSeatEntityIds();
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction callback) {
        if (!this.hasPassenger(passenger)) {
            return;
        }
        Vec3[] offsets = getSeatOffsets();
        int slot = findSeatSlot(passenger);
        if (slot < 0 || slot >= offsets.length) {
            slot = Math.clamp(this.getPassengers().indexOf(passenger), 0, offsets.length - 1);
        }
        Vec3 rotated = offsets[slot].yRot(-this.getYRot() * Mth.DEG_TO_RAD);
        callback.accept(passenger, this.getX() + rotated.x, this.getY() + rotated.y, this.getZ() + rotated.z);
    }

    private int findServerSeatSlot(UUID id) {
        for (int i = 0; i < this.seatOccupants.length; i++) {
            if (id.equals(this.seatOccupants[i])) {
                return i;
            }
        }
        return -1;
    }

    private int findSeatSlot(Entity passenger) {
        if (!this.level().isClientSide) {
            int serverSlot = findServerSeatSlot(passenger.getUUID());
            if (serverSlot >= 0) {
                return serverSlot;
            }
        }
        int entityId = passenger.getId();
        for (int i = 0; i < this.syncedSeatEntityIds.length; i++) {
            if (this.syncedSeatEntityIds[i] == entityId) {
                return i;
            }
        }
        return -1;
    }

    protected void steerTowardPoint(double tx, double tz) {
        double dx = tx - this.getX();
        double dz = tz - this.getZ();
        float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float yawDiff = Mth.wrapDegrees(targetYaw - this.getYRot());
        float turn = Mth.clamp(yawDiff, -MAX_TURN_DEG_PER_TICK, MAX_TURN_DEG_PER_TICK);
        float newYaw = this.getYRot() + turn;
        this.setYRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;

        Vec3 dm = this.getDeltaMovement();
        if (Math.abs(yawDiff) < 75.0F) {
            double speed = getCruiseSpeed();
            float rad = newYaw * Mth.DEG_TO_RAD;
            double forwardX = -Mth.sin(rad) * speed;
            double forwardZ = Mth.cos(rad) * speed;
            this.setDeltaMovement(
                    Mth.lerp(0.5D, dm.x, forwardX),
                    dm.y,
                    Mth.lerp(0.5D, dm.z, forwardZ)
            );
            setBoatMoving(true);
        } else {
            this.setDeltaMovement(dm.x * 0.7D, dm.y, dm.z * 0.7D);
            setBoatMoving(true);
        }
    }

    protected void turnTowardPoint(double tx, double tz) {
        double dx = tx - this.getX();
        double dz = tz - this.getZ();
        float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float yawDiff = Mth.wrapDegrees(targetYaw - this.getYRot());
        float turn = Mth.clamp(yawDiff, -MAX_TURN_DEG_PER_TICK, MAX_TURN_DEG_PER_TICK);
        float newYaw = this.getYRot() + turn;
        this.setYRot(newYaw);
        this.yBodyRot = newYaw;
        this.yHeadRot = newYaw;
        Vec3 dm = this.getDeltaMovement();
        this.setDeltaMovement(dm.x * 0.65D, dm.y, dm.z * 0.65D);
        setBoatMoving(false);
    }

    @Override
    public boolean canBeCollidedWith() {
        return this.isAlive();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
        // Boats hold station against swimming mobs and mounted crew
    }

    @Override
    protected int decreaseAirSupply(int currentAir) {
        return currentAir;
    }

    @Override
    public boolean canBeRiddenUnderFluidType(net.neoforged.neoforge.fluids.FluidType type, Entity rider) {
        return true;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean isInWall() {
        return false;
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        return super.isAlliedTo(entity) || AlliedFactionHelper.isPillager(entity);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker != null && (this.hasPassenger(attacker) || AlliedFactionHelper.isPillager(attacker))) {
            return false;
        }
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource damageSource) {
        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            List<Mob> survivors = new ArrayList<>();
            for (Entity p : List.copyOf(this.getPassengers())) {
                if (p instanceof Mob mob && mob.isAlive()) {
                    survivors.add(mob);
                }
            }
            this.ejectPassengers();
            Arrays.fill(this.seatOccupants, null);
            syncSeatEntityIds();
            if (!survivors.isEmpty()) {
                com.terrafront.spawn.RiverBoatPatrolManager.onBoatDestroyed(serverLevel, this, survivors);
            }
        }
        super.die(damageSource);
    }

    @Override
    public void travel(Vec3 travelVector) {
        if (!this.level().isClientSide && (this.isInWater() || isNearSurfaceWater())) {
            this.move(MoverType.SELF, this.getDeltaMovement());
            double drag = isBoatMoving() ? 0.90D : 0.75D;
            this.setDeltaMovement(this.getDeltaMovement().multiply(drag, 0.5D, drag));
            this.calculateEntityAnimation(false);
            return;
        }
        super.travel(travelVector);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        applyWaterSurfaceBuoyancy();
        this.yBodyRot = this.getYRot();
        this.yHeadRot = this.getYRot();

        // Keep dead/missing seat UUIDs tidy
        boolean seatDirty = false;
        for (int i = 0; i < this.seatOccupants.length; i++) {
            UUID id = this.seatOccupants[i];
            if (id != null && !hasLivingPassenger(id)) {
                boolean present = false;
                for (Entity p : this.getPassengers()) {
                    if (p.getUUID().equals(id)) {
                        present = true;
                        break;
                    }
                }
                if (!present) {
                    this.seatOccupants[i] = null;
                    seatDirty = true;
                }
            }
        }
        if (seatDirty) {
            syncSeatEntityIds();
        }

        if (hasAnyLivingPassenger()) {
            this.hasEverHadPassenger = true;
            this.emptyTicks = 0;
        } else if (this.hasEverHadPassenger || this.abandonedEmpty) {
            this.emptyTicks++;
            this.setBoatMoving(false);
            if (this.emptyTicks >= EMPTY_BOAT_SINK_TICKS) {
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.WOOD_BREAK, this.getSoundSource(), 1.0F, 0.85F);
                if (this.level() instanceof ServerLevel sl) {
                    sl.sendParticles(ParticleTypes.SPLASH,
                            this.getX(), this.getY() + 0.4D, this.getZ(),
                            18, 0.8D, 0.3D, 0.8D, 0.1D);
                    sl.sendParticles(ParticleTypes.POOF,
                            this.getX(), this.getY() + 0.4D, this.getZ(),
                            10, 0.6D, 0.25D, 0.6D, 0.03D);
                }
                this.discard();
            }
        }
    }

    private boolean hasAnyLivingPassenger() {
        for (Entity p : this.getPassengers()) {
            if (p.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private boolean hasLivingPassenger(UUID id) {
        for (Entity p : this.getPassengers()) {
            if (p.getUUID().equals(id) && p.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private boolean isNearSurfaceWater() {
        BlockPos pos = BlockPos.containing(this.getX(), this.targetWaterY, this.getZ());
        for (int dy = -1; dy <= 1; dy++) {
            BlockState st = this.level().getBlockState(pos.offset(0, dy, 0));
            if (st.getFluidState().is(FluidTags.WATER) || st.is(Blocks.WATER) || st.is(Blocks.ICE) || st.is(Blocks.FROSTED_ICE)) {
                return true;
            }
        }
        return false;
    }

    private void applyWaterSurfaceBuoyancy() {
        int bx = Mth.floor(this.getX());
        int bz = Mth.floor(this.getZ());
        int surfaceY = Integer.MIN_VALUE;
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos check = new BlockPos(bx, this.targetWaterY + dy, bz);
            BlockState st = this.level().getBlockState(check);
            if (st.getFluidState().is(FluidTags.WATER) || st.is(Blocks.WATER) || st.is(Blocks.ICE) || st.is(Blocks.FROSTED_ICE)) {
                surfaceY = check.getY();
                break;
            }
        }
        if (surfaceY != Integer.MIN_VALUE) {
            double desiredY = surfaceY + WATERLINE_OFFSET_Y;
            double vy = Mth.clamp((desiredY - this.getY()) * 0.35D, -0.15D, 0.15D);
            Vec3 dm = this.getDeltaMovement();
            this.setDeltaMovement(dm.x, vy, dm.z);
        }
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.WOOD_HIT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.WOOD_BREAK;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putInt("TargetWaterY", this.targetWaterY);
        compound.putInt("CurrentCheckpointIndex", this.currentCheckpointIndex);
        compound.putInt("CheckpointDirection", this.checkpointDirection);
        compound.putBoolean("AutoStartCruising", this.autoStartCruising);
        compound.putBoolean("HasEverHadPassenger", this.hasEverHadPassenger);
        compound.putBoolean("AbandonedEmpty", this.abandonedEmpty);
        compound.putBoolean("MissionChaseMode", this.missionChaseMode);
        if (this.forcedChaseTargetUuid != null) {
            compound.putUUID("ForcedChaseTarget", this.forcedChaseTargetUuid);
        }

        ListTag cpList = new ListTag();
        for (BlockPos cp : this.patrolCheckpoints) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("X", cp.getX());
            tag.putInt("Y", cp.getY());
            tag.putInt("Z", cp.getZ());
            cpList.add(tag);
        }
        compound.put("PatrolCheckpoints", cpList);

        ListTag seatList = new ListTag();
        for (int i = 0; i < this.seatOccupants.length; i++) {
            if (this.seatOccupants[i] != null) {
                CompoundTag st = new CompoundTag();
                st.putInt("Slot", i);
                st.putUUID("Uuid", this.seatOccupants[i]);
                seatList.add(st);
            }
        }
        compound.put("SeatOccupants", seatList);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains("TargetWaterY")) {
            this.targetWaterY = compound.getInt("TargetWaterY");
        }
        this.currentCheckpointIndex = compound.getInt("CurrentCheckpointIndex");
        this.checkpointDirection = compound.contains("CheckpointDirection") ? compound.getInt("CheckpointDirection") : 1;
        if (this.checkpointDirection == 0) {
            this.checkpointDirection = 1;
        }
        this.autoStartCruising = !compound.contains("AutoStartCruising") || compound.getBoolean("AutoStartCruising");
        this.hasEverHadPassenger = compound.getBoolean("HasEverHadPassenger");
        this.abandonedEmpty = compound.getBoolean("AbandonedEmpty");
        this.missionChaseMode = compound.getBoolean("MissionChaseMode");
        this.aiState = this.missionChaseMode ? BoatAiState.CHASE : BoatAiState.PATROL;
        this.forcedChaseTargetUuid = compound.hasUUID("ForcedChaseTarget") ? compound.getUUID("ForcedChaseTarget") : null;

        this.patrolCheckpoints.clear();
        if (compound.contains("PatrolCheckpoints", Tag.TAG_LIST)) {
            ListTag cpList = compound.getList("PatrolCheckpoints", Tag.TAG_COMPOUND);
            for (int i = 0; i < cpList.size(); i++) {
                CompoundTag tag = cpList.getCompound(i);
                this.patrolCheckpoints.add(new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z")));
            }
        }

        Arrays.fill(this.seatOccupants, null);
        if (compound.contains("SeatOccupants", Tag.TAG_LIST)) {
            ListTag seatList = compound.getList("SeatOccupants", Tag.TAG_COMPOUND);
            for (int i = 0; i < seatList.size(); i++) {
                CompoundTag st = seatList.getCompound(i);
                int slot = st.getInt("Slot");
                if (slot >= 0 && slot < this.seatOccupants.length && st.hasUUID("Uuid")) {
                    this.seatOccupants[slot] = st.getUUID("Uuid");
                }
            }
        }
        syncSeatEntityIds();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "controller", 3, state ->
                isBoatMoving() ? state.setAndContinue(ANIM_MOVING) : PlayState.STOP));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    private static boolean isValidChaseTarget(@Nullable LivingEntity entity) {
        if (entity == null || !entity.isAlive()) {
            return false;
        }
        if (entity instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        return true;
    }

    private boolean canBoatOrCrewSee(LivingEntity target) {
        if (this.hasLineOfSight(target)) {
            return true;
        }
        for (Entity p : this.getPassengers()) {
            if (p instanceof Mob mob && mob.isAlive() && mob.getSensing().hasLineOfSight(target)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private LivingEntity resolveActiveChaseTarget(ServerLevel level) {
        if (this.forcedChaseTargetUuid != null) {
            Entity e = level.getEntity(this.forcedChaseTargetUuid);
            if (e instanceof LivingEntity forced && isValidChaseTarget(forced)) {
                return forced;
            }
        }

        double maxCrewRange = this.missionChaseMode ? MISSION_CHASE_LOSE_RANGE : PATROL_CHASE_LOSE_RANGE;
        double maxCrewRangeSq = maxCrewRange * maxCrewRange;
        for (Entity p : this.getPassengers()) {
            if (p instanceof Mob mob && mob.isAlive()) {
                LivingEntity t = mob.getTarget();
                if (t instanceof Player && isValidChaseTarget(t) && this.distanceToSqr(t) <= maxCrewRangeSq) {
                    return t;
                }
            }
        }

        double detectRange = this.missionChaseMode ? MISSION_CHASE_DETECT_RANGE : PATROL_CHASE_DETECT_RANGE;
        double bestDistSq = detectRange * detectRange;
        ServerPlayer bestPlayer = null;
        for (ServerPlayer player : level.players()) {
            if (!isValidChaseTarget(player)) {
                continue;
            }
            double distSq = this.distanceToSqr(player);
            if (distSq > bestDistSq) {
                continue;
            }
            if (!this.missionChaseMode && !canBoatOrCrewSee(player)) {
                continue;
            }
            bestDistSq = distSq;
            bestPlayer = player;
        }
        return bestPlayer;
    }

    /**
     * Priority 1 chase behavior: positions the boat on a water tile ~10 blocks from the player
     * (or the closest shoreline water tile when the player is inland) and faces the target.
     */
    private static final class BoatChasePlayerGoal extends Goal {
        private final AbstractPillagerBoatEntity boat;
        @Nullable
        private LivingEntity chaseTarget = null;
        @Nullable
        private BlockPos goalWaterTile = null;
        @Nullable
        private BlockPos lastTargetPos = null;
        private List<BlockPos> currentPath = List.of();
        private int pathIndex = 0;
        private int repathTicks = 0;
        private int lostTargetTicks = 0;
        private int stuckTicks = 0;
        private double lastCheckX = 0.0D;
        private double lastCheckZ = 0.0D;

        private BoatChasePlayerGoal(AbstractPillagerBoatEntity boat) {
            this.boat = boat;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canUse() {
            if (!(this.boat.level() instanceof ServerLevel serverLevel) || !this.boat.hasAnyLivingPassenger()) {
                return false;
            }
            LivingEntity candidate = this.boat.resolveActiveChaseTarget(serverLevel);
            if (candidate == null) {
                return false;
            }
            this.chaseTarget = candidate;
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            if (!(this.boat.level() instanceof ServerLevel) || !this.boat.hasAnyLivingPassenger()) {
                return false;
            }
            if (!isValidChaseTarget(this.chaseTarget)) {
                return false;
            }
            return this.lostTargetTicks < 100;
        }

        @Override
        public void start() {
            this.boat.aiState = BoatAiState.CHASE;
            this.goalWaterTile = null;
            this.lastTargetPos = null;
            this.currentPath = List.of();
            this.pathIndex = 0;
            this.repathTicks = 0;
            this.lostTargetTicks = 0;
            this.stuckTicks = 0;
            this.lastCheckX = this.boat.getX();
            this.lastCheckZ = this.boat.getZ();
        }

        @Override
        public void stop() {
            this.chaseTarget = null;
            this.goalWaterTile = null;
            this.currentPath = List.of();
            this.boat.setBoatMoving(false);
            Vec3 dm = this.boat.getDeltaMovement();
            this.boat.setDeltaMovement(0.0D, dm.y, 0.0D);
            if (!this.boat.missionChaseMode) {
                this.boat.aiState = BoatAiState.PATROL;
            }
        }

        @Override
        public void tick() {
            if (!(this.boat.level() instanceof ServerLevel serverLevel)) {
                return;
            }

            if (!isValidChaseTarget(this.chaseTarget)) {
                this.chaseTarget = this.boat.resolveActiveChaseTarget(serverLevel);
                if (!isValidChaseTarget(this.chaseTarget)) {
                    stop();
                    return;
                }
            }

            double loseRange = this.boat.missionChaseMode ? MISSION_CHASE_LOSE_RANGE : PATROL_CHASE_LOSE_RANGE;
            boolean inRange = this.boat.distanceToSqr(this.chaseTarget) <= loseRange * loseRange;
            boolean visible = this.boat.missionChaseMode || this.boat.canBoatOrCrewSee(this.chaseTarget);
            if (inRange && visible) {
                this.lostTargetTicks = 0;
            } else {
                this.lostTargetTicks++;
            }

            // Alert embarked crew so they focus the chased target cleanly
            for (Entity p : this.boat.getPassengers()) {
                if (p instanceof Mob mob && mob.isAlive() && mob.getTarget() == null) {
                    mob.setTarget(this.chaseTarget);
                }
            }

            if (this.repathTicks > 0) {
                this.repathTicks--;
            }

            BlockPos targetPos = this.chaseTarget.blockPosition();
            boolean targetMoved = this.lastTargetPos == null
                    || targetPos.distSqr(this.lastTargetPos) >= 9.0D;

            if (this.goalWaterTile == null || targetMoved || this.repathTicks == 0) {
                this.lastTargetPos = targetPos;
                this.repathTicks = 15;
                BlockPos resolved = WaterSurfacePathfinder.findChaseWaterTile(
                        serverLevel,
                        this.boat.blockPosition(),
                        targetPos,
                        this.boat.targetWaterY,
                        CHASE_WATER_STANDOFF_BLOCKS
                );
                if (resolved != null) {
                    boolean changedGoal = !resolved.equals(this.goalWaterTile);
                    this.goalWaterTile = resolved;
                    if (changedGoal || this.currentPath.isEmpty() || this.pathIndex >= this.currentPath.size()) {
                        this.currentPath = WaterSurfacePathfinder.findWaterPath(
                                serverLevel,
                                this.boat.blockPosition(),
                                this.goalWaterTile,
                                this.boat.targetWaterY
                        );
                        this.pathIndex = 0;
                        this.stuckTicks = 0;
                    }
                }
            }

            if (this.goalWaterTile != null) {
                double gdx = (this.goalWaterTile.getX() + 0.5D) - this.boat.getX();
                double gdz = (this.goalWaterTile.getZ() + 0.5D) - this.boat.getZ();
                if (gdx * gdx + gdz * gdz <= 2.2D * 2.2D) {
                    // Holding firing standoff on station: face player so bow Rapidbow and gunners keep clear LOS
                    this.boat.turnTowardPoint(this.chaseTarget.getX(), this.chaseTarget.getZ());
                    return;
                }
            }

            if (this.currentPath.isEmpty() || this.pathIndex >= this.currentPath.size()) {
                // Path unavailable or completed: stay facing target while waiting for next repath window
                this.boat.turnTowardPoint(this.chaseTarget.getX(), this.chaseTarget.getZ());
                return;
            }

            BlockPos wp = this.currentPath.get(this.pathIndex);
            double wx = wp.getX() + 0.5D;
            double wz = wp.getZ() + 0.5D;
            double dx = wx - this.boat.getX();
            double dz = wz - this.boat.getZ();
            if (dx * dx + dz * dz <= 2.0D * 2.0D) {
                this.pathIndex++;
                this.stuckTicks = 0;
                if (this.pathIndex >= this.currentPath.size()) {
                    this.boat.turnTowardPoint(this.chaseTarget.getX(), this.chaseTarget.getZ());
                }
                return;
            }

            this.boat.steerTowardPoint(wx, wz);

            if (this.boat.tickCount % 10 == 0) {
                double movedSq = (this.boat.getX() - this.lastCheckX) * (this.boat.getX() - this.lastCheckX)
                        + (this.boat.getZ() - this.lastCheckZ) * (this.boat.getZ() - this.lastCheckZ);
                this.lastCheckX = this.boat.getX();
                this.lastCheckZ = this.boat.getZ();
                if (movedSq < 0.08D || this.boat.horizontalCollision) {
                    this.stuckTicks += 10;
                    if (this.stuckTicks >= 30) {
                        this.stuckTicks = 0;
                        this.repathTicks = 0;
                        this.currentPath = List.of();
                    }
                } else {
                    this.stuckTicks = 0;
                }
            }
        }
    }

    /**
     * Priority 2 river patrol behavior: cruises continuously between water checkpoints
     * when not actively chasing a player or placed in mission-controller chase mode.
     */
    private static final class BoatPatrolGoal extends Goal {
        private final AbstractPillagerBoatEntity boat;
        private List<BlockPos> currentPath = List.of();
        private int pathIndex = 0;
        private int pauseTicks = 0;
        private int stuckTicks = 0;
        private int repathCooldown = 0;
        private double lastCheckX = 0.0D;
        private double lastCheckZ = 0.0D;

        private BoatPatrolGoal(AbstractPillagerBoatEntity boat) {
            this.boat = boat;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canUse() {
            return !this.boat.missionChaseMode
                    && this.boat.autoStartCruising
                    && !this.boat.patrolCheckpoints.isEmpty()
                    && this.boat.hasAnyLivingPassenger();
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }

        @Override
        public void start() {
            this.boat.aiState = BoatAiState.PATROL;
            this.currentPath = List.of();
            this.pathIndex = 0;
            this.pauseTicks = 0;
            this.stuckTicks = 0;
            this.repathCooldown = 0;
            this.lastCheckX = this.boat.getX();
            this.lastCheckZ = this.boat.getZ();
        }

        @Override
        public void stop() {
            this.boat.setBoatMoving(false);
            Vec3 dm = this.boat.getDeltaMovement();
            this.boat.setDeltaMovement(0.0D, dm.y, 0.0D);
        }

        @Override
        public void tick() {
            if (!(this.boat.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            if (this.repathCooldown > 0) {
                this.repathCooldown--;
            }

            if (this.pauseTicks > 0) {
                this.pauseTicks--;
                this.boat.setBoatMoving(false);
                Vec3 dm = this.boat.getDeltaMovement();
                this.boat.setDeltaMovement(dm.x * 0.7D, dm.y, dm.z * 0.7D);
                if (this.pauseTicks == 0) {
                    advanceNextCheckpoint();
                    computePathToCurrentCheckpoint(serverLevel);
                }
                return;
            }

            if (this.currentPath.isEmpty() || this.pathIndex >= this.currentPath.size()) {
                if (this.repathCooldown <= 0) {
                    computePathToCurrentCheckpoint(serverLevel);
                    if (this.currentPath.isEmpty()) {
                        advanceNextCheckpoint();
                        this.boat.setBoatMoving(false);
                        this.repathCooldown = 25;
                        return;
                    }
                } else {
                    this.boat.setBoatMoving(false);
                    return;
                }
            }

            BlockPos wp = this.currentPath.get(this.pathIndex);
            double tx = wp.getX() + 0.5D;
            double tz = wp.getZ() + 0.5D;
            double dx = tx - this.boat.getX();
            double dz = tz - this.boat.getZ();
            double distSq = dx * dx + dz * dz;

            if (distSq <= 2.0D * 2.0D) {
                this.pathIndex++;
                this.stuckTicks = 0;
                if (this.pathIndex >= this.currentPath.size()) {
                    this.currentPath = List.of();
                    this.pauseTicks = 40;
                    this.boat.setBoatMoving(false);
                }
                return;
            }

            this.boat.steerTowardPoint(tx, tz);

            // Detect bank/obstacle stalling and trigger water repath
            double movedSq = (this.boat.getX() - this.lastCheckX) * (this.boat.getX() - this.lastCheckX)
                    + (this.boat.getZ() - this.lastCheckZ) * (this.boat.getZ() - this.lastCheckZ);
            if (this.boat.tickCount % 10 == 0) {
                this.lastCheckX = this.boat.getX();
                this.lastCheckZ = this.boat.getZ();
                if (movedSq < 0.08D || this.boat.horizontalCollision) {
                    this.stuckTicks += 10;
                    if (this.stuckTicks >= 30 && this.repathCooldown <= 0) {
                        this.stuckTicks = 0;
                        advanceNextCheckpoint();
                        computePathToCurrentCheckpoint(serverLevel);
                        this.repathCooldown = 25;
                    }
                } else {
                    this.stuckTicks = 0;
                }
            }
        }

        private void computePathToCurrentCheckpoint(ServerLevel level) {
            if (this.boat.patrolCheckpoints.isEmpty()) {
                this.currentPath = List.of();
                return;
            }
            this.boat.currentCheckpointIndex = Mth.clamp(this.boat.currentCheckpointIndex, 0, this.boat.patrolCheckpoints.size() - 1);
            BlockPos targetCp = this.boat.patrolCheckpoints.get(this.boat.currentCheckpointIndex);
            this.currentPath = WaterSurfacePathfinder.findWaterPath(
                    level,
                    this.boat.blockPosition(),
                    targetCp,
                    this.boat.targetWaterY
            );
            this.pathIndex = 0;
        }

        private void advanceNextCheckpoint() {
            int size = this.boat.patrolCheckpoints.size();
            if (size <= 1) {
                this.boat.currentCheckpointIndex = 0;
                return;
            }
            int next = this.boat.currentCheckpointIndex + this.boat.checkpointDirection;
            if (next >= size) {
                this.boat.checkpointDirection = -1;
                next = size - 2;
            } else if (next < 0) {
                this.boat.checkpointDirection = 1;
                next = 1;
            }
            this.boat.currentCheckpointIndex = Mth.clamp(next, 0, size - 1);
        }
    }
}
