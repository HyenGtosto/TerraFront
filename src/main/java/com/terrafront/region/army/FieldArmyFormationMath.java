package com.terrafront.region.army;

/**
 * Pure geometric helpers for positioning Pillager field army formations on concentric
 * crescent arcs centered on the primary player. Keeps tight lines close-in and widens
 * into a sweeping 90-110 degree advancing arc when approaching from beyond 32 blocks.
 */
public final class FieldArmyFormationMath {

    public static final double WIDE_ARC_START_DIST = 24.0D;
    public static final double WIDE_ARC_FULL_DIST = 32.0D;
    public static final double MIN_HALF_ARC_RAD = Math.toRadians(22.0D);
    public static final double MAX_HALF_ARC_RAD = Math.toRadians(50.0D);
    public static final double FLANK_EXTRA_ANGLE_RAD = Math.toRadians(15.0D);
    public static final double MARCH_LEAD_OFFSET = 12.0D;
    public static final double FIRE_SUPPORT_RING_OFFSET = 7.5D;
    public static final double RESERVE_RING_OFFSET = 14.5D;
    public static final double FLANK_LEAD_OFFSET = 4.0D;
    public static final double FLANK_WIDE_APPROACH_DIST = 18.0D;

    private FieldArmyFormationMath() {
    }

    /**
     * When the army centroid is beyond 32 blocks, anchors the advancing front ahead of the
     * army instead of collapsing straight onto the player.
     */
    public static double computeMarchDistance(double centroidDist, double frontDist) {
        if (centroidDist > WIDE_ARC_FULL_DIST) {
            return Math.max(frontDist, centroidDist - MARCH_LEAD_OFFSET);
        }
        return frontDist;
    }

    /**
     * Smoothly ramps from 0.0 at {@code <= 24m} to 1.0 at {@code >= 32m}.
     */
    public static double computeArcBlend(double centroidDist) {
        if (centroidDist <= WIDE_ARC_START_DIST) {
            return 0.0D;
        }
        if (centroidDist >= WIDE_ARC_FULL_DIST) {
            return 1.0D;
        }
        return (centroidDist - WIDE_ARC_START_DIST) / (WIDE_ARC_FULL_DIST - WIDE_ARC_START_DIST);
    }

    /**
     * Computes the formation half-angle (radians) from the normalized centroid direction.
     * Uses tight spacing at close range and widens smoothly to {@link #MAX_HALF_ARC_RAD} (100 deg total).
     */
    public static double computeHalfArcRadians(double centroidDist, int unitCount, double tightSpacing, double radius) {
        double safeRadius = Math.max(1.0D, radius);
        double tightHalfArc = (unitCount <= 1)
                ? 0.0D
                : Math.min(MIN_HALF_ARC_RAD, ((unitCount - 1) * 0.5D * tightSpacing) / safeRadius);
        double blend = computeArcBlend(centroidDist);
        return tightHalfArc + (MAX_HALF_ARC_RAD - tightHalfArc) * blend;
    }

    /**
     * Places unit {@code index} of {@code count} evenly across the crescent arc centered on
     * {@code (px, pz)} along normalized direction {@code (dirX, dirZ)}.
     */
    public static double[] computeArcSlot(
            double px,
            double pz,
            double dirX,
            double dirZ,
            double radius,
            double halfArcRad,
            int index,
            int count
    ) {
        double theta = (count <= 1)
                ? 0.0D
                : ((index / (double) (count - 1)) * 2.0D - 1.0D) * halfArcRad;
        return polarOffset(px, pz, dirX, dirZ, radius, theta);
    }

    /**
     * Places left/right flank wings on the outer crescent tips ({@code +-(halfArc + 15 deg)})
     * slightly ahead of the main line so wings sweep wide on approach.
     */
    public static double[] computeFlankTipSlot(
            double px,
            double pz,
            double dirX,
            double dirZ,
            double marchDist,
            double halfArcRad,
            boolean rightWing
    ) {
        double angle = (halfArcRad + FLANK_EXTRA_ANGLE_RAD) * (rightWing ? 1.0D : -1.0D);
        double radius = Math.max(6.0D, marchDist - FLANK_LEAD_OFFSET);
        return polarOffset(px, pz, dirX, dirZ, radius, angle);
    }

    private static double[] polarOffset(double px, double pz, double dirX, double dirZ, double radius, double theta) {
        double rightX = -dirZ;
        double rightZ = dirX;
        double cos = Math.cos(theta);
        double sin = Math.sin(theta);
        double x = px + (dirX * cos + rightX * sin) * radius;
        double z = pz + (dirZ * cos + rightZ * sin) * radius;
        return new double[] { x, z };
    }
}
