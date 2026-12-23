package com.terrafront.ai.strategy;

import com.terrafront.region.RegionData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontlineShapeTest {

    private static final int REGION_X = 2;
    private static final int REGION_Z = -1;
    private static final int MIN_X = REGION_X * 128;
    private static final int MIN_Z = REGION_Z * 128;

    private static void assertInsideSubRegion(int[] target, int sx, int sz) {
        int sMinX = MIN_X + sx * 64 + 4;
        int sMaxX = MIN_X + sx * 64 + 59;
        int sMinZ = MIN_Z + sz * 64 + 4;
        int sMaxZ = MIN_Z + sz * 64 + 59;
        assertTrue(target[0] >= sMinX && target[0] <= sMaxX,
                "targetX=" + target[0] + " outside [" + sMinX + ", " + sMaxX + "]");
        assertTrue(target[1] >= sMinZ && target[1] <= sMaxZ,
                "targetZ=" + target[1] + " outside [" + sMinZ + ", " + sMaxZ + "]");
    }

    private static double dist(int x0, int z0, int x1, int z1) {
        return Math.hypot(x1 - x0, z1 - z0);
    }

    @Test
    void singleFrontMarchesStraightToSubRegionMidpoint() {
        FrontlineShape shape = new FrontlineShape(
                REGION_X, REGION_Z,
                List.of(new RegionData.SourcePos(REGION_X, REGION_Z - 1)));

        // North row exposed on NORTH only; south row is backline
        assertEquals(new FrontlineShape.SubRegionExposure(true, false, false, false), shape.getSubRegionExposure(0, 0));
        assertEquals(new FrontlineShape.SubRegionExposure(true, false, false, false), shape.getSubRegionExposure(1, 0));
        assertEquals(0, shape.getSubRegionExposure(0, 1).count());
        assertEquals(0, shape.getSubRegionExposure(1, 1).count());
        assertEquals(0, shape.getSpawnSegmentCountForSubRegion(0, 1));
        assertEquals(2, shape.getSpawnSegmentCount());

        int spawnX = MIN_X + 20;
        int spawnZ = MIN_Z + 3;
        int[] target = shape.computeSubRegionFrontlineCoords(0, 0, FrontlineShape.BorderSide.NORTH, spawnX, spawnZ);
        assertEquals(spawnX, target[0]);
        assertEquals(MIN_Z + 32, target[1]);
        assertInsideSubRegion(target, 0, 0);

        // Single WEST front
        FrontlineShape westShape = new FrontlineShape(
                REGION_X, REGION_Z,
                List.of(new RegionData.SourcePos(REGION_X - 1, REGION_Z)));
        int[] wt = westShape.computeSubRegionFrontlineCoords(0, 1, FrontlineShape.BorderSide.WEST, MIN_X + 3, MIN_Z + 64 + 18);
        assertEquals(MIN_X + 32, wt[0]);
        assertEquals(MIN_Z + 64 + 18, wt[1]);
        assertInsideSubRegion(wt, 0, 1);
    }

    @Test
    void flankedSubRegionUsesDefendingSideMidpointDiagonalWithFairMarchDistance() {
        // Matches user's diagram: North + West enemy regions, NW quadrant (bit 0) lost
        FrontlineShape shape = new FrontlineShape(
                REGION_X, REGION_Z,
                List.of(
                        new RegionData.SourcePos(REGION_X, REGION_Z - 1),
                        new RegionData.SourcePos(REGION_X - 1, REGION_Z)),
                0b0001, 0);

        // NE (1,0): flanked by external NORTH and lost NW on WEST
        assertEquals(new FrontlineShape.SubRegionExposure(true, false, true, false), shape.getSubRegionExposure(1, 0));
        // SW (0,1): flanked by lost NW on NORTH and external WEST
        assertEquals(new FrontlineShape.SubRegionExposure(true, false, true, false), shape.getSubRegionExposure(0, 1));
        // SE (1,1): backline
        assertEquals(0, shape.getSubRegionExposure(1, 1).count());
        assertEquals(0, shape.getSpawnSegmentCountForSubRegion(1, 1));

        // Verify ALL 4 adjacent L-flank orientations have >= 25 block march from every border spawn
        int[][] configs = {
                {0, -1, -1, 0}, // N+W
                {0, -1, 1, 0},  // N+E
                {0, 1, -1, 0},  // S+W
                {0, 1, 1, 0}    // S+E
        };
        for (int[] c : configs) {
            int sx = c[2] < 0 ? 0 : 1;
            int sz = c[1] < 0 ? 0 : 1;
            FrontlineShape s = new FrontlineShape(
                    REGION_X, REGION_Z,
                    List.of(
                            new RegionData.SourcePos(REGION_X + c[0], REGION_Z + c[1]),
                            new RegionData.SourcePos(REGION_X + c[2], REGION_Z + c[3])));
            int sMinX = MIN_X + sx * 64;
            int sMinZ = MIN_Z + sz * 64;
            FrontlineShape.BorderSide vertSide = c[1] < 0 ? FrontlineShape.BorderSide.NORTH : FrontlineShape.BorderSide.SOUTH;
            FrontlineShape.BorderSide horizSide = c[2] < 0 ? FrontlineShape.BorderSide.WEST : FrontlineShape.BorderSide.EAST;
            int vertZ = sMinZ + (c[1] < 0 ? 3 : 60);
            int horizX = sMinX + (c[2] < 0 ? 3 : 60);

            for (int off = 3; off <= 60; off += 3) {
                int[] tV = s.computeSubRegionFrontlineCoords(sx, sz, vertSide, sMinX + off, vertZ);
                assertInsideSubRegion(tV, sx, sz);
                assertTrue(dist(sMinX + off, vertZ, tV[0], tV[1]) >= 25.0D,
                        "Vert flank spawn too close to goal: " + dist(sMinX + off, vertZ, tV[0], tV[1]));

                int[] tH = s.computeSubRegionFrontlineCoords(sx, sz, horizSide, horizX, sMinZ + off);
                assertInsideSubRegion(tH, sx, sz);
                assertTrue(dist(horizX, sMinZ + off, tH[0], tH[1]) >= 25.0D,
                        "Horiz flank spawn too close to goal: " + dist(horizX, sMinZ + off, tH[0], tH[1]));
            }
        }
    }

    @Test
    void threeFlankSubRegionUsesScaledTriangleInsideSubRegion() {
        // N, W, E attacking -> NE (1,0) and NW (0,0) each have 3 exposed sides (friendly South)
        FrontlineShape nwe = new FrontlineShape(
                REGION_X, REGION_Z,
                List.of(
                        new RegionData.SourcePos(REGION_X, REGION_Z - 1),
                        new RegionData.SourcePos(REGION_X - 1, REGION_Z),
                        new RegionData.SourcePos(REGION_X + 1, REGION_Z)));

        assertEquals(new FrontlineShape.SubRegionExposure(true, false, true, false), nwe.getSubRegionExposure(0, 0));
        // Add NE lost so NW (0,0) is exposed on N, W, E (3 flanks, friendly South)
        FrontlineShape threeFlank = new FrontlineShape(
                REGION_X, REGION_Z,
                List.of(
                        new RegionData.SourcePos(REGION_X, REGION_Z - 1),
                        new RegionData.SourcePos(REGION_X - 1, REGION_Z)),
                0b0010, 0);
        assertEquals(new FrontlineShape.SubRegionExposure(true, false, true, true), threeFlank.getSubRegionExposure(0, 0));

        // Center of NORTH edge converges to subregion midpoint (32, 32)
        int[] mid = threeFlank.computeSubRegionFrontlineCoords(0, 0, FrontlineShape.BorderSide.NORTH, MIN_X + 32, MIN_Z + 3);
        assertEquals(MIN_X + 32, mid[0]);
        assertEquals(MIN_Z + 32, mid[1]);

        for (int off = 3; off <= 60; off += 5) {
            int[] tN = threeFlank.computeSubRegionFrontlineCoords(0, 0, FrontlineShape.BorderSide.NORTH, MIN_X + off, MIN_Z + 3);
            int[] tW = threeFlank.computeSubRegionFrontlineCoords(0, 0, FrontlineShape.BorderSide.WEST, MIN_X + 3, MIN_Z + off);
            int[] tE = threeFlank.computeSubRegionFrontlineCoords(0, 0, FrontlineShape.BorderSide.EAST, MIN_X + 60, MIN_Z + off);
            assertInsideSubRegion(tN, 0, 0);
            assertInsideSubRegion(tW, 0, 0);
            assertInsideSubRegion(tE, 0, 0);
            assertTrue(dist(MIN_X + off, MIN_Z + 3, tN[0], tN[1]) >= 25.0D);
            assertTrue(dist(MIN_X + 3, MIN_Z + off, tW[0], tW[1]) >= 12.0D);
            assertTrue(dist(MIN_X + 60, MIN_Z + off, tE[0], tE[1]) >= 12.0D);
        }
    }

    @Test
    void surroundedSubRegionConvergesToCenterAndLostQuadrantExcluded() {
        FrontlineShape surrounded = new FrontlineShape(
                REGION_X, REGION_Z,
                List.of(
                        new RegionData.SourcePos(REGION_X, REGION_Z - 1),
                        new RegionData.SourcePos(REGION_X - 1, REGION_Z)),
                0b0110, 0); // NE and SW lost -> NW (0,0) exposed on all 4 sides
        assertEquals(4, surrounded.getSubRegionExposure(0, 0).count());
        assertEquals(0, surrounded.getSubRegionExposure(1, 0).count());
        assertEquals(0, surrounded.getSubRegionExposure(0, 1).count());

        int[] center = surrounded.computeSubRegionFrontlineCoords(0, 0, FrontlineShape.BorderSide.NORTH, MIN_X + 10, MIN_Z + 3);
        assertEquals(MIN_X + 32, center[0]);
        assertEquals(MIN_Z + 32, center[1]);
    }
}
