package com.terrafront.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Pure geometry, wall-safe seat orbiting, and manual ballistic/direct aiming math
 * shared by Friendly Mortar and Friendly Ballista emplacements.
 */
public final class TurretControlMath {

    public static final double BALLISTA_SEAT_RADIUS = 1.55D;
    public static final double BALLISTA_SEAT_Y_OFFSET = 1.25D;
    public static final double BALLISTA_TRUNNION_Y = 1.5625D;                 // 25/16 blocks ("Ballista" bone pivot)
    public static final double BALLISTA_RAIL_HEIGHT_ABOVE_TRUNNION = 0.640625D; // (35.25 - 25.0)/16 ("Bolt" channel)
    public static final double BALLISTA_EYE_ABOVE_RAIL = 0.50D;               // clears bolt fletching above firing line
    public static final double BALLISTA_PLAYER_EYE_HEIGHT = 1.62D;

    public static final double MORTAR_SEAT_RADIUS = 1.55D;
    public static final double MORTAR_SEAT_REAR_OFFSET = 0.25D;
    public static final double MORTAR_SEAT_Y_OFFSET = 0.25D;

    public static final double SEAT_WALL_CLEARANCE = 0.35D;
    public static final double SEAT_MIN_CENTER_RADIUS = 0.65D;

    public static final double BALLISTA_MIN_CONVERGE_DIST = 6.0D;
    public static final double BALLISTA_MAX_RAYCAST_DIST = 160.0D;
    public static final double MORTAR_MAX_RAYCAST_DIST = 192.0D;

    public static final float MORTAR_MIN_PITCH = 30.0F;
    public static final float MORTAR_MAX_PITCH = 87.0F;

    public static final int MANUAL_COOLDOWN_TICKS = 120; // 6 seconds

    public enum MortarRangeStatus {
        IN_RANGE,
        TOO_CLOSE,
        TOO_FAR,
        NO_TARGET
    }

    public record AimSolution(
            float targetYaw,
            float targetPitch,
            float targetGroundY,
            MortarRangeStatus rangeStatus,
            double horizontalDistance,
            boolean pitchClamped
    ) {
    }

    private TurretControlMath() {
    }

    /**
     * Computes the world-space origin of the Ballista's physical bolt rail rotated around its trunnion pivot.
     */
    public static Vec3 computeBallistaMuzzleOrigin(BlockPos turretPos, float turretYawDeg, float turretPitchDeg) {
        double yawRad = Math.toRadians(turretYawDeg);
        double pitchRad = Math.toRadians(turretPitchDeg);

        double upX = -Math.sin(yawRad) * Math.sin(pitchRad);
        double upY = Math.cos(pitchRad);
        double upZ = Math.cos(yawRad) * Math.sin(pitchRad);

        return new Vec3(
                turretPos.getX() + 0.5D + upX * BALLISTA_RAIL_HEIGHT_ABOVE_TRUNNION,
                turretPos.getY() + BALLISTA_TRUNNION_Y + upY * BALLISTA_RAIL_HEIGHT_ABOVE_TRUNNION,
                turretPos.getZ() + 0.5D + upZ * BALLISTA_RAIL_HEIGHT_ABOVE_TRUNNION
        );
    }

    /**
     * Computes the ideal world-space rider seat position orbiting the turret center at level pitch.
     * Forward vector at yaw = 0 is North (0, 0, -1), rotating clockwise toward East (+1, 0, 0) at yaw = 90.
     * Ballista seats sit on the rear side; Mortar seats sit on the left side beside the breech.
     */
    public static Vec3 computeSeatPosition(BlockPos turretPos, float turretYawDeg, boolean isMortar) {
        return computeSeatPosition(turretPos, turretYawDeg, 0.0F, isMortar);
    }

    /**
     * Computes the ideal world-space rider seat position orbiting the turret center.
     * Ballista seats track turret pitch around the trunnion pivot so the player rises when looking down
     * and lowers when looking up, keeping eyes aligned slightly above the physical bolt firing line.
     * Mortar seats orbit in yaw only on the left side beside the breech.
     */
    public static Vec3 computeSeatPosition(BlockPos turretPos, float turretYawDeg, float turretPitchDeg, boolean isMortar) {
        double cx = turretPos.getX() + 0.5D;
        double cz = turretPos.getZ() + 0.5D;
        double yawRad = Math.toRadians(turretYawDeg);

        if (isMortar) {
            double rearX = -Math.sin(yawRad);
            double rearZ = Math.cos(yawRad);
            double leftX = -Math.cos(yawRad);
            double leftZ = -Math.sin(yawRad);
            return new Vec3(
                    cx + leftX * MORTAR_SEAT_RADIUS + rearX * MORTAR_SEAT_REAR_OFFSET,
                    turretPos.getY() + MORTAR_SEAT_Y_OFFSET,
                    cz + leftZ * MORTAR_SEAT_RADIUS + rearZ * MORTAR_SEAT_REAR_OFFSET
            );
        }

        double pitchRad = Math.toRadians(Mth.clamp(
                turretPitchDeg, FriendlyBallistaBlockEntity.MIN_PITCH, FriendlyBallistaBlockEntity.MAX_PITCH));
        double fwdX = Math.sin(yawRad) * Math.cos(pitchRad);
        double fwdY = Math.sin(pitchRad);
        double fwdZ = -Math.cos(yawRad) * Math.cos(pitchRad);

        double upX = -Math.sin(yawRad) * Math.sin(pitchRad);
        double upY = Math.cos(pitchRad);
        double upZ = Math.cos(yawRad) * Math.sin(pitchRad);

        double eyeHeightAboveTrunnion = BALLISTA_RAIL_HEIGHT_ABOVE_TRUNNION + BALLISTA_EYE_ABOVE_RAIL;
        double eyeX = cx - fwdX * BALLISTA_SEAT_RADIUS + upX * eyeHeightAboveTrunnion;
        double eyeY = (turretPos.getY() + BALLISTA_TRUNNION_Y) - fwdY * BALLISTA_SEAT_RADIUS + upY * eyeHeightAboveTrunnion;
        double eyeZ = cz - fwdZ * BALLISTA_SEAT_RADIUS + upZ * eyeHeightAboveTrunnion;
        double seatY = Math.max(turretPos.getY(), eyeY - BALLISTA_PLAYER_EYE_HEIGHT);

        return new Vec3(eyeX, seatY, eyeZ);
    }

    /**
     * Computes a wall-safe seat position at level pitch by pulling the orbiting seat inward if a solid
     * outer block obstructs the radial path from the turret center.
     */
    public static Vec3 computeWallSafeSeatPosition(Level level, BlockPos turretPos, float turretYawDeg, boolean isMortar) {
        return computeWallSafeSeatPosition(level, turretPos, turretYawDeg, 0.0F, isMortar);
    }

    /**
     * Computes a wall-safe seat position by pulling the orbiting seat inward if a solid
     * outer block obstructs the radial path from the turret center.
     */
    public static Vec3 computeWallSafeSeatPosition(Level level, BlockPos turretPos, float turretYawDeg, float turretPitchDeg, boolean isMortar) {
        Vec3 ideal = computeSeatPosition(turretPos, turretYawDeg, turretPitchDeg, isMortar);
        if (level == null) {
            return ideal;
        }

        double cx = turretPos.getX() + 0.5D;
        double cz = turretPos.getZ() + 0.5D;
        double probeY = ideal.y + 0.6D;
        Vec3 start = new Vec3(cx, probeY, cz);
        Vec3 end = new Vec3(ideal.x, probeY, ideal.z);

        Vec3 delta = end.subtract(start);
        double fullRadius = delta.length();
        if (fullRadius < 1.0E-4D) {
            return ideal;
        }

        BlockHitResult hit = level.clip(new IgnoringTurretClipContext(start, end, turretPos));
        if (hit.getType() == HitResult.Type.MISS) {
            return ideal;
        }

        double hitDist = hit.getLocation().distanceTo(start);
        double safeRadius = Mth.clamp(hitDist - SEAT_WALL_CLEARANCE, SEAT_MIN_CENTER_RADIUS, fullRadius);
        double scale = safeRadius / fullRadius;
        return new Vec3(cx + delta.x * scale, ideal.y, cz + delta.z * scale);
    }

    /**
     * Solves direct-fire Ballista aim toward a crosshair hit point with parallax compensation
     * for hits at least {@link #BALLISTA_MIN_CONVERGE_DIST} away, falling back to raw look vector otherwise.
     */
    public static AimSolution solveBallistaDirectAim(Vec3 muzzlePos, Vec3 lookDir, @Nullable Vec3 hitPoint) {
        Vec3 aimDir;
        double horizDist = 0.0D;
        if (hitPoint != null && hitPoint.distanceTo(muzzlePos) >= BALLISTA_MIN_CONVERGE_DIST) {
            aimDir = hitPoint.subtract(muzzlePos);
            horizDist = Math.hypot(aimDir.x, aimDir.z);
        } else {
            aimDir = lookDir;
            horizDist = Math.hypot(aimDir.x, aimDir.z);
        }

        float rawYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(aimDir.x, -aimDir.z)));
        float rawPitch = (float) Math.toDegrees(Math.atan2(aimDir.y, Math.max(1.0E-4D, horizDist)));
        float clampedPitch = Mth.clamp(rawPitch, FriendlyBallistaBlockEntity.MIN_PITCH, FriendlyBallistaBlockEntity.MAX_PITCH);
        boolean clamped = Math.abs(rawPitch - clampedPitch) > 1.0E-3F;

        return new AimSolution(rawYaw, clampedPitch, (float) muzzlePos.y, MortarRangeStatus.IN_RANGE, horizDist, clamped);
    }

    /**
     * Solves high-angle Mortar ballistic arc to land on {@code hitPoint}, matching the turret's
     * existing muzzle velocity and gravity constants.
     */
    public static AimSolution solveMortarArcAim(Vec3 muzzlePos, Vec3 lookDir, @Nullable Vec3 hitPoint) {
        if (hitPoint == null) {
            float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(lookDir.x, -lookDir.z)));
            return new AimSolution(yaw, MORTAR_MIN_PITCH, (float) muzzlePos.y, MortarRangeStatus.NO_TARGET, 0.0D, false);
        }

        double dx = hitPoint.x - muzzlePos.x;
        double dy = hitPoint.y - muzzlePos.y;
        double dz = hitPoint.z - muzzlePos.z;
        double distHoriz = Math.hypot(dx, dz);
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dx, -dz)));

        if (distHoriz < 1.0D) {
            return new AimSolution(yaw, MORTAR_MAX_PITCH, (float) hitPoint.y, MortarRangeStatus.TOO_CLOSE, distHoriz, true);
        }

        double v0 = FriendlyMortarBlockEntity.MUZZLE_VELOCITY;
        double g = FriendlyMortarBlockEntity.GRAVITY;
        double v0Sq = v0 * v0;
        double term = v0Sq * v0Sq - g * (g * distHoriz * distHoriz + 2.0D * dy * v0Sq);

        if (term < 0.0D) {
            return new AimSolution(yaw, MORTAR_MIN_PITCH, (float) hitPoint.y, MortarRangeStatus.TOO_FAR, distHoriz, true);
        }

        double tanTheta = (v0Sq + Math.sqrt(term)) / (g * distHoriz);
        float rawPitch = (float) Math.toDegrees(Math.atan(tanTheta));

        if (rawPitch > MORTAR_MAX_PITCH) {
            return new AimSolution(yaw, MORTAR_MAX_PITCH, (float) hitPoint.y, MortarRangeStatus.TOO_CLOSE, distHoriz, true);
        }
        if (rawPitch < MORTAR_MIN_PITCH) {
            return new AimSolution(yaw, MORTAR_MIN_PITCH, (float) hitPoint.y, MortarRangeStatus.TOO_FAR, distHoriz, true);
        }

        return new AimSolution(yaw, rawPitch, (float) hitPoint.y, MortarRangeStatus.IN_RANGE, distHoriz, false);
    }

    /**
     * ClipContext that ignores the turret's own block (and the space directly above it)
     * plus non-blocking foliage so neither seat collision nor crosshair raycasts snag on them.
     */
    public static final class IgnoringTurretClipContext extends ClipContext {
        private final BlockPos turretPos;
        private final boolean ignoreFoliage;

        public IgnoringTurretClipContext(Vec3 from, Vec3 to, BlockPos turretPos) {
            this(from, to, turretPos, true);
        }

        public IgnoringTurretClipContext(Vec3 from, Vec3 to, BlockPos turretPos, boolean ignoreFoliage) {
            super(from, to, Block.COLLIDER, Fluid.NONE, CollisionContext.empty());
            this.turretPos = turretPos;
            this.ignoreFoliage = ignoreFoliage;
        }

        @Override
        public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
            if (pos.equals(this.turretPos)) {
                return Shapes.empty();
            }
            if (this.ignoreFoliage && (state.isAir()
                    || !state.blocksMotion()
                    || state.canBeReplaced()
                    || state.is(BlockTags.LEAVES)
                    || state.is(BlockTags.REPLACEABLE)
                    || state.is(BlockTags.FLOWERS)
                    || state.is(BlockTags.SMALL_FLOWERS)
                    || state.is(BlockTags.TALL_FLOWERS)
                    || state.is(BlockTags.CROPS))) {
                return Shapes.empty();
            }
            return super.getBlockShape(state, level, pos);
        }
    }
}
