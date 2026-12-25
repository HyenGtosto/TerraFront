package com.terrafront.entity;

import com.terrafront.block.entity.AbstractPlayerFortificationBlockEntity;
import com.terrafront.block.entity.TurretControlMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityMountEvent;

/**
 * Invisible, non-saved seat entity anchored at a Friendly Mortar or Friendly Ballista block center.
 * Its own {@code yRot}/{@code xRot} remain permanently locked at {@code 0.0F} so vanilla riding
 * never rotates the player's camera ("zero carrot-on-a-stick"), while {@link #positionRider}
 * orbits the passenger around the emplacement based on the turret's current yaw.
 */
public class EmplacementSeatEntity extends Entity {

    private static final int INITIAL_SHIFT_GRACE_TICKS = 6;

    private static final EntityDataAccessor<BlockPos> TURRET_POS =
            SynchedEntityData.defineId(EmplacementSeatEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Boolean> IS_MORTAR =
            SynchedEntityData.defineId(EmplacementSeatEntity.class, EntityDataSerializers.BOOLEAN);

    private boolean forceEjecting = false;
    private int mountAgeTicks = 0;
    private boolean observedShiftReleased = false;

    public EmplacementSeatEntity(EntityType<? extends EmplacementSeatEntity> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.setInvisible(true);
    }

    public EmplacementSeatEntity(Level level, BlockPos turretPos, boolean isMortar) {
        this(ModEntities.EMPLACEMENT_SEAT.get(), level);
        this.entityData.set(TURRET_POS, turretPos.immutable());
        this.entityData.set(IS_MORTAR, isMortar);
        this.setPos(turretPos.getX() + 0.5D, turretPos.getY(), turretPos.getZ() + 0.5D);
        lockAnchorRotation();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TURRET_POS, BlockPos.ZERO);
        builder.define(IS_MORTAR, false);
    }

    public BlockPos getTurretPos() {
        return this.entityData.get(TURRET_POS);
    }

    public boolean isMortar() {
        return this.entityData.get(IS_MORTAR);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    @Override
    public LivingEntity getControllingPassenger() {
        return null;
    }

    @Override
    public void onPassengerTurned(Entity entityToUpdate) {
        // Intentionally empty: preserve player camera rotation completely while turret rotates independently.
    }

    @Override
    public void tick() {
        super.tick();
        lockAnchorRotation();

        BlockPos turretPos = getTurretPos();
        double anchorX = turretPos.getX() + 0.5D;
        double anchorY = turretPos.getY();
        double anchorZ = turretPos.getZ() + 0.5D;
        if (Math.abs(getX() - anchorX) > 1.0E-4D
                || Math.abs(getY() - anchorY) > 1.0E-4D
                || Math.abs(getZ() - anchorZ) > 1.0E-4D) {
            setPos(anchorX, anchorY, anchorZ);
        }

        if (!level().isClientSide() && level() instanceof ServerLevel serverLevel) {
            this.mountAgeTicks++;
            if (this.getFirstPassenger() instanceof Player player && !player.isShiftKeyDown()) {
                this.observedShiftReleased = true;
            }
            if (!isSeatValid(serverLevel, turretPos)) {
                ejectAndDiscard(serverLevel, turretPos);
            }
        }
    }

    private void lockAnchorRotation() {
        this.setYRot(0.0F);
        this.yRotO = 0.0F;
        this.setXRot(0.0F);
        this.xRotO = 0.0F;
    }

    private boolean isSeatValid(ServerLevel serverLevel, BlockPos turretPos) {
        if (this.getPassengers().isEmpty()) {
            return false;
        }
        Entity first = this.getFirstPassenger();
        if (!(first instanceof Player player) || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        if (!serverLevel.isLoaded(turretPos)) {
            return false;
        }
        BlockEntity be = serverLevel.getBlockEntity(turretPos);
        if (!(be instanceof AbstractPlayerFortificationBlockEntity turret)) {
            return false;
        }
        return turret.isMortarEmplacement() == isMortar() && !turret.isDeactivated();
    }

    public boolean shouldSuppressInitialShiftDismount(ServerPlayer player) {
        return !this.forceEjecting
                && player.isAlive()
                && !player.isSpectator()
                && !this.observedShiftReleased
                && this.mountAgeTicks <= INITIAL_SHIFT_GRACE_TICKS;
    }

    public void forceEjectAndDiscard() {
        this.forceEjecting = true;
        if (!this.getPassengers().isEmpty()) {
            this.ejectPassengers();
        }
        this.discard();
    }

    public static void onEntityMount(EntityMountEvent event) {
        if (event.getLevel().isClientSide() || !event.isDismounting()) {
            return;
        }
        if (event.getEntityBeingMounted() instanceof EmplacementSeatEntity seat
                && event.getEntityMounting() instanceof ServerPlayer player
                && seat.shouldSuppressInitialShiftDismount(player)) {
            event.setCanceled(true);
            player.setShiftKeyDown(false);
        }
    }

    private void ejectAndDiscard(ServerLevel serverLevel, BlockPos turretPos) {
        this.forceEjecting = true;
        if (!this.getPassengers().isEmpty()) {
            this.ejectPassengers();
        }
        if (serverLevel.isLoaded(turretPos)
                && serverLevel.getBlockEntity(turretPos) instanceof AbstractPlayerFortificationBlockEntity turret) {
            turret.onSeatDiscarded(this.getUUID(), serverLevel);
        }
        this.discard();
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction callback) {
        if (!this.hasPassenger(passenger)) {
            return;
        }
        BlockPos turretPos = getTurretPos();
        float yaw = 0.0F;
        float pitch = 0.0F;
        if (level().isLoaded(turretPos)
                && level().getBlockEntity(turretPos) instanceof AbstractPlayerFortificationBlockEntity turret) {
            yaw = turret.getCurrentYaw();
            pitch = turret.getCurrentPitch();
        }
        Vec3 seatPos = TurretControlMath.computeWallSafeSeatPosition(level(), turretPos, yaw, pitch, isMortar());
        callback.accept(passenger, seatPos.x, seatPos.y, seatPos.z);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        BlockPos turretPos = getTurretPos();
        float yaw = 0.0F;
        float pitch = 0.0F;
        if (level().isLoaded(turretPos)
                && level().getBlockEntity(turretPos) instanceof AbstractPlayerFortificationBlockEntity turret) {
            yaw = turret.getCurrentYaw();
            pitch = turret.getCurrentPitch();
        }
        Vec3 seatPos = TurretControlMath.computeWallSafeSeatPosition(level(), turretPos, yaw, pitch, isMortar());
        BlockPos base = BlockPos.containing(seatPos.x, Math.floor(seatPos.y), seatPos.z);

        Vec3 direct = DismountHelper.findSafeDismountLocation(passenger.getType(), level(), base, false);
        if (direct != null) {
            return direct;
        }
        Vec3 directAbove = DismountHelper.findSafeDismountLocation(passenger.getType(), level(), base.above(), false);
        if (directAbove != null) {
            return directAbove;
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = base.relative(dir);
            if (!neighbor.equals(turretPos)) {
                Vec3 candidate = DismountHelper.findSafeDismountLocation(passenger.getType(), level(), neighbor, false);
                if (candidate != null) {
                    return candidate;
                }
            }
        }
        return new Vec3(seatPos.x, seatPos.y + 0.1D, seatPos.z);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide() && level() instanceof ServerLevel serverLevel && this.getPassengers().isEmpty()) {
            BlockPos turretPos = getTurretPos();
            if (serverLevel.isLoaded(turretPos)
                    && serverLevel.getBlockEntity(turretPos) instanceof AbstractPlayerFortificationBlockEntity turret) {
                turret.onSeatDiscarded(this.getUUID(), serverLevel);
            }
            this.discard();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        // Non-saved transient entity
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        // Non-saved transient entity
    }
}
