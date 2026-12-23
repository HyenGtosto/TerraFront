package com.terrafront.client.map;

import org.jetbrains.annotations.Nullable;

/**
 * Pure camera pose and table-plane projection math for the 2x2 Command Terminal.
 * Kept free of Minecraft client/GL classes so it is directly testable under JUnit.
 */
public final class TableScreenProjector {
    public static final double DISC_RADIUS = 12.08D / 16.0D;
    public static final double OUTER_RADIUS = 1.0D;
    public static final double SCREEN_Y_OFFSET = 13.06D / 16.0D;
    public static final double BASE_FOV_DEG = 55.0D;
    public static final double BASE_OVERHEAD_HEIGHT = 2.02D;
    public static final double NORMAL_PITCH_DEG = 89.5D;
    public static final double TACTICAL_PITCH_DEG = 70.0D;
    public static final double TACTICAL_ORBIT_SCALE = 0.78D;
    public static final double MIN_HALF_WORLD_X = 1.45D;

    private TableScreenProjector() {
    }

    public record CameraPose(double camOffsetY, double camOffsetZ, double pitchDeg, double fovDeg) {
    }

    public record Vec2d(double x, double y) {
    }

    public static double computeNormalCameraHeight(double aspect, double fovDeg) {
        double tanHalf = Math.tan(Math.toRadians(fovDeg) * 0.5D);
        double safeAspect = Math.max(0.55D, aspect);
        return Math.max(BASE_OVERHEAD_HEIGHT, MIN_HALF_WORLD_X / (tanHalf * safeAspect));
    }

    public static CameraPose computeCameraPose(double aspect, double fovDeg, float tacticalTiltEased) {
        double t = Math.clamp(tacticalTiltEased, 0.0D, 1.0D);
        double hNormal = computeNormalCameraHeight(aspect, fovDeg);
        double pitch = lerp(t, NORMAL_PITCH_DEG, TACTICAL_PITCH_DEG);
        double dist = lerp(t, hNormal, hNormal * TACTICAL_ORBIT_SCALE);
        double pRad = Math.toRadians(pitch);
        return new CameraPose(dist * Math.sin(pRad), dist * Math.cos(pRad), pitch, fovDeg);
    }

    @Nullable
    public static Vec2d projectTableLocalToScreen(
            double localX,
            double localZ,
            double guiW,
            double guiH,
            CameraPose pose
    ) {
        if (guiW <= 0.0D || guiH <= 0.0D || pose == null) {
            return null;
        }
        double pRad = Math.toRadians(pose.pitchDeg());
        double sinP = Math.sin(pRad);
        double cosP = Math.cos(pRad);

        double vx = localX;
        double vy = -pose.camOffsetY();
        double vz = localZ - pose.camOffsetZ();

        double cx = vx;
        double cy = vy * cosP - vz * sinP;
        double cz = -vy * sinP - vz * cosP;
        if (cz <= 1.0E-4D) {
            return null;
        }

        double tanHalf = Math.tan(Math.toRadians(pose.fovDeg()) * 0.5D);
        double aspect = guiW / guiH;
        double ndcX = cx / (cz * tanHalf * aspect);
        double ndcY = cy / (cz * tanHalf);

        return new Vec2d((ndcX + 1.0D) * 0.5D * guiW, (1.0D - ndcY) * 0.5D * guiH);
    }

    @Nullable
    public static Vec2d unprojectScreenToTableLocal(
            double mouseX,
            double mouseY,
            double guiW,
            double guiH,
            CameraPose pose
    ) {
        if (guiW <= 0.0D || guiH <= 0.0D || pose == null) {
            return null;
        }
        double ndcX = (mouseX / guiW) * 2.0D - 1.0D;
        double ndcY = 1.0D - (mouseY / guiH) * 2.0D;

        double pRad = Math.toRadians(pose.pitchDeg());
        double sinP = Math.sin(pRad);
        double cosP = Math.cos(pRad);
        double tanHalf = Math.tan(Math.toRadians(pose.fovDeg()) * 0.5D);
        double aspect = guiW / guiH;

        double dirX = ndcX * tanHalf * aspect;
        double dirY = -sinP + ndcY * tanHalf * cosP;
        double dirZ = -cosP - ndcY * tanHalf * sinP;
        if (dirY >= -1.0E-6D) {
            return null;
        }

        double t = -pose.camOffsetY() / dirY;
        if (t <= 0.0D) {
            return null;
        }
        return new Vec2d(t * dirX, pose.camOffsetZ() + t * dirZ);
    }

    public static boolean isInsideDisc(double localX, double localZ) {
        return localX * localX + localZ * localZ <= DISC_RADIUS * DISC_RADIUS;
    }

    public static double projectedHalfExtentX(double radius, double guiW, double guiH, CameraPose pose) {
        Vec2d pt = projectTableLocalToScreen(radius, 0.0D, guiW, guiH, pose);
        if (pt == null) {
            return guiH * 0.35D;
        }
        return Math.abs(pt.x() - guiW * 0.5D);
    }

    private static double lerp(double t, double a, double b) {
        return a + (b - a) * t;
    }
}
