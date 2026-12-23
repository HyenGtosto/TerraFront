package com.terrafront.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TurretControlMathTest {

    @Test
    void ballistaRearSeatOrbitsOppositeFacingDirection() {
        BlockPos pos = new BlockPos(10, 64, 20);
        // yaw = 0 faces North (-Z), so rear seat is South (+Z)
        Vec3 yaw0 = TurretControlMath.computeSeatPosition(pos, 0.0F, false);
        assertEquals(10.5D, yaw0.x, 1.0E-5);
        assertEquals(20.5D + TurretControlMath.BALLISTA_SEAT_RADIUS, yaw0.z, 1.0E-5);

        // yaw = 180 faces South (+Z), so rear seat is North (-Z)
        Vec3 yaw180 = TurretControlMath.computeSeatPosition(pos, 180.0F, false);
        assertEquals(10.5D, yaw180.x, 1.0E-5);
        assertEquals(20.5D - TurretControlMath.BALLISTA_SEAT_RADIUS, yaw180.z, 1.0E-5);

        // yaw = 90 faces East (+X), so rear seat is West (-X)
        Vec3 yaw90 = TurretControlMath.computeSeatPosition(pos, 90.0F, false);
        assertEquals(10.5D - TurretControlMath.BALLISTA_SEAT_RADIUS, yaw90.x, 1.0E-5);
        assertEquals(20.5D, yaw90.z, 1.0E-5);
    }

    @Test
    void mortarLeftSeatOrbitsNinetyDegreesLeftOfFacing() {
        BlockPos pos = new BlockPos(0, 64, 0);
        // yaw = 0 faces North (-Z), so left is West (-X) with slight rear offset (+Z)
        Vec3 yaw0 = TurretControlMath.computeSeatPosition(pos, 0.0F, true);
        assertEquals(0.5D - TurretControlMath.MORTAR_SEAT_RADIUS, yaw0.x, 1.0E-5);
        assertEquals(0.5D + TurretControlMath.MORTAR_SEAT_REAR_OFFSET, yaw0.z, 1.0E-5);

        // yaw = 180 faces South (+Z), so left is East (+X) with slight rear offset (-Z)
        Vec3 yaw180 = TurretControlMath.computeSeatPosition(pos, 180.0F, true);
        assertEquals(0.5D + TurretControlMath.MORTAR_SEAT_RADIUS, yaw180.x, 1.0E-5);
        assertEquals(0.5D - TurretControlMath.MORTAR_SEAT_REAR_OFFSET, yaw180.z, 1.0E-5);

        // yaw = 90 faces East (+X), so left is North (-Z) with slight rear offset (-X)
        Vec3 yaw90 = TurretControlMath.computeSeatPosition(pos, 90.0F, true);
        assertEquals(0.5D - TurretControlMath.MORTAR_SEAT_REAR_OFFSET, yaw90.x, 1.0E-5);
        assertEquals(0.5D - TurretControlMath.MORTAR_SEAT_RADIUS, yaw90.z, 1.0E-5);
    }

    @Test
    void mortarBallisticSolverClassifiesRangeAndSolvesArc() {
        Vec3 muzzle = new Vec3(0.5D, 65.8D, 0.5D);
        Vec3 look = new Vec3(0.0D, 0.0D, -1.0D);

        // Null target -> NO_TARGET
        var noTarget = TurretControlMath.solveMortarArcAim(muzzle, look, null);
        assertEquals(TurretControlMath.MortarRangeStatus.NO_TARGET, noTarget.rangeStatus());

        // 10m away -> TOO_CLOSE, clamped to 87 deg
        var tooClose = TurretControlMath.solveMortarArcAim(muzzle, look, new Vec3(0.5D, 65.8D, -9.5D));
        assertEquals(TurretControlMath.MortarRangeStatus.TOO_CLOSE, tooClose.rangeStatus());
        assertEquals(87.0F, tooClose.targetPitch(), 1.0E-4);
        assertTrue(tooClose.pitchClamped());

        // 100m away North -> IN_RANGE, valid angle in [30, 87], yaw 0
        var inRange = TurretControlMath.solveMortarArcAim(muzzle, look, new Vec3(0.5D, 65.8D, -99.5D));
        assertEquals(TurretControlMath.MortarRangeStatus.IN_RANGE, inRange.rangeStatus());
        assertEquals(0.0F, inRange.targetYaw(), 1.0E-3);
        assertTrue(inRange.targetPitch() >= TurretControlMath.MORTAR_MIN_PITCH && inRange.targetPitch() <= 87.0F);
        assertFalse(inRange.pitchClamped());

        // 250m away -> TOO_FAR, clamped to 30 deg
        var tooFar = TurretControlMath.solveMortarArcAim(muzzle, look, new Vec3(0.5D, 65.8D, -249.5D));
        assertEquals(TurretControlMath.MortarRangeStatus.TOO_FAR, tooFar.rangeStatus());
        assertEquals(30.0F, tooFar.targetPitch(), 1.0E-4);
        assertTrue(tooFar.pitchClamped());
    }

    @Test
    void ballistaDirectSolverConvergesAndClampsPitch() {
        Vec3 muzzle = new Vec3(0.5D, 65.5625D, 0.5D);
        Vec3 lookEast = new Vec3(1.0D, 0.0D, 0.0D);

        // Close hit < 6m falls back to raw look direction
        var close = TurretControlMath.solveBallistaDirectAim(muzzle, lookEast, new Vec3(0.5D, 65.5625D, -2.0D));
        assertEquals(90.0F, close.targetYaw(), 1.0E-3);
        assertEquals(0.0F, close.targetPitch(), 1.0E-3);

        // Extreme upward target clamps to MAX_PITCH (35 deg)
        var high = TurretControlMath.solveBallistaDirectAim(muzzle, lookEast, new Vec3(20.5D, 120.0D, 0.5D));
        assertEquals(FriendlyBallistaBlockEntity.MAX_PITCH, high.targetPitch(), 1.0E-3);
        assertTrue(high.pitchClamped());

        // Extreme downward target clamps to MIN_PITCH (-25 deg)
        var low = TurretControlMath.solveBallistaDirectAim(muzzle, lookEast, new Vec3(20.5D, 10.0D, 0.5D));
        assertEquals(FriendlyBallistaBlockEntity.MIN_PITCH, low.targetPitch(), 1.0E-3);
        assertTrue(low.pitchClamped());

        assertEquals(120, TurretControlMath.MANUAL_COOLDOWN_TICKS);
    }
}
