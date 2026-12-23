package com.terrafront.region.army;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldArmyFormationMathTest {

    @Test
    void tightLineStaysCloseAndNarrowUnder24Blocks() {
        double marchDist = FieldArmyFormationMath.computeMarchDistance(18.0D, 8.5D);
        assertEquals(8.5D, marchDist, 1e-6);

        double blend = FieldArmyFormationMath.computeArcBlend(18.0D);
        assertEquals(0.0D, blend, 1e-6);

        double halfArc = FieldArmyFormationMath.computeHalfArcRadians(18.0D, 6, 1.3D, marchDist);
        assertTrue(halfArc <= FieldArmyFormationMath.MIN_HALF_ARC_RAD + 1e-6);
        assertTrue(halfArc < Math.toRadians(25.0D));

        double[] left = FieldArmyFormationMath.computeArcSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, 0, 6);
        double[] right = FieldArmyFormationMath.computeArcSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, 5, 6);
        double span = Math.hypot(right[0] - left[0], right[1] - left[1]);
        assertTrue(span < 10.0D, "Close-range line should remain tight, got span=" + span);
    }

    @Test
    void wideAdvancingArcSpreadsBeyond32Blocks() {
        double marchDist = FieldArmyFormationMath.computeMarchDistance(48.0D, 11.0D);
        assertEquals(36.0D, marchDist, 1e-6);

        double blend = FieldArmyFormationMath.computeArcBlend(48.0D);
        assertEquals(1.0D, blend, 1e-6);

        double halfArc = FieldArmyFormationMath.computeHalfArcRadians(48.0D, 12, 1.65D, marchDist);
        assertEquals(Math.toRadians(50.0D), halfArc, 1e-6);

        double[] left = FieldArmyFormationMath.computeArcSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, 0, 12);
        double[] mid = FieldArmyFormationMath.computeArcSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, 1, 3);
        double[] right = FieldArmyFormationMath.computeArcSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, 11, 12);

        double span = Math.hypot(right[0] - left[0], right[1] - left[1]);
        assertTrue(span > 50.0D, "Wide arc at 48m should span >50 blocks across, got span=" + span);
        assertEquals(0.0D, mid[0], 1e-6);
        assertEquals(marchDist, mid[1], 1e-6);
        // Symmetric across X axis
        assertEquals(-left[0], right[0], 1e-6);
        assertEquals(left[1], right[1], 1e-6);
    }

    @Test
    void flankTipsSweepOutsideMainCrescentArc() {
        double marchDist = FieldArmyFormationMath.computeMarchDistance(48.0D, 11.0D);
        double halfArc = FieldArmyFormationMath.computeHalfArcRadians(48.0D, 10, 1.65D, marchDist);
        double[] mainRight = FieldArmyFormationMath.computeArcSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, 9, 10);
        double[] flankLeft = FieldArmyFormationMath.computeFlankTipSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, false);
        double[] flankRight = FieldArmyFormationMath.computeFlankTipSlot(0.0D, 0.0D, 0.0D, 1.0D, marchDist, halfArc, true);

        double mainAngle = Math.abs(Math.atan2(mainRight[0], mainRight[1]));
        double flankAngle = Math.abs(Math.atan2(flankRight[0], flankRight[1]));
        assertTrue(flankAngle > mainAngle + Math.toRadians(14.0D), "Flank tips must sweep wider than main arc");
        assertEquals(-flankLeft[0], flankRight[0], 1e-6);
        assertEquals(flankLeft[1], flankRight[1], 1e-6);
    }

    @Test
    void arcBlendsSmoothlyBetween24And32Blocks() {
        assertEquals(0.5D, FieldArmyFormationMath.computeArcBlend(28.0D), 1e-6);
        double narrow = FieldArmyFormationMath.computeHalfArcRadians(24.0D, 8, 1.65D, 11.0D);
        double mid = FieldArmyFormationMath.computeHalfArcRadians(28.0D, 8, 1.65D, 11.0D);
        double wide = FieldArmyFormationMath.computeHalfArcRadians(32.0D, 8, 1.65D, 11.0D);
        assertTrue(narrow < mid && mid < wide);
    }
}
