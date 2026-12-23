package com.terrafront.client.map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TableScreenProjectorTest {

    @Test
    void projectAndUnprojectRoundTripAcrossAspectRatiosAndTilts() {
        double[][] viewports = {
                {2560, 1080}, // 21:9
                {1920, 1080}, // 16:9
                {1024, 768},  // 4:3
                {800, 800},   // 1:1
                {540, 960}    // 9:16
        };
        float[] tilts = {0.0F, 0.5F, 1.0F};
        double[][] samples = {
                {0.0, 0.0},
                {0.35, -0.25},
                {-0.45, 0.30},
                {0.60, 0.15}
        };

        for (double[] vp : viewports) {
            double aspect = vp[0] / vp[1];
            for (float tilt : tilts) {
                TableScreenProjector.CameraPose pose = TableScreenProjector.computeCameraPose(
                        aspect, TableScreenProjector.BASE_FOV_DEG, tilt);
                for (double[] s : samples) {
                    TableScreenProjector.Vec2d screen = TableScreenProjector.projectTableLocalToScreen(
                            s[0], s[1], vp[0], vp[1], pose);
                    assertNotNull(screen);
                    TableScreenProjector.Vec2d back = TableScreenProjector.unprojectScreenToTableLocal(
                            screen.x(), screen.y(), vp[0], vp[1], pose);
                    assertNotNull(back);
                    assertEquals(s[0], back.x(), 1.0E-5, "x mismatch at aspect=" + aspect + " tilt=" + tilt);
                    assertEquals(s[1], back.y(), 1.0E-5, "z mismatch at aspect=" + aspect + " tilt=" + tilt);
                }
            }
        }
    }

    @Test
    void adaptiveCameraHeightKeepsTableInsideNarrowAndSquareWindows() {
        double[][] viewports = {
                {1920, 1080},
                {1024, 768},
                {800, 800},
                {600, 800}
        };
        for (double[] vp : viewports) {
            double aspect = vp[0] / vp[1];
            TableScreenProjector.CameraPose pose = TableScreenProjector.computeCameraPose(
                    aspect, TableScreenProjector.BASE_FOV_DEG, 0.0F);
            double halfOuterPx = TableScreenProjector.projectedHalfExtentX(
                    TableScreenProjector.OUTER_RADIUS, vp[0], vp[1], pose);
            assertTrue(halfOuterPx < vp[0] * 0.45D,
                    "Outer table rim clipped horizontally at aspect=" + aspect + ": halfOuterPx=" + halfOuterPx + " halfW=" + (vp[0] * 0.5D));
        }
        double hWide = TableScreenProjector.computeNormalCameraHeight(16.0D / 9.0D, TableScreenProjector.BASE_FOV_DEG);
        double hNarrow = TableScreenProjector.computeNormalCameraHeight(1.0D, TableScreenProjector.BASE_FOV_DEG);
        assertTrue(hNarrow > hWide, "Narrow window must pull camera higher than widescreen");
    }

    @Test
    void isInsideDiscMatchesConfiguredRadius() {
        assertTrue(TableScreenProjector.isInsideDisc(0.0D, 0.0D));
        assertTrue(TableScreenProjector.isInsideDisc(TableScreenProjector.DISC_RADIUS * 0.99D, 0.0D));
        assertFalse(TableScreenProjector.isInsideDisc(TableScreenProjector.DISC_RADIUS * 1.01D, 0.0D));
        assertFalse(TableScreenProjector.isInsideDisc(0.6D, 0.6D));
    }
}
