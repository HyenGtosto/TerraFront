package com.terrafront.client.map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HandheldTerminalLayoutTest {

    @Test
    void layoutKeepsSquareMapAndNonOverlappingWingsAcrossWindowSizes() {
        int[][] sizes = {
                {640, 360},   // 16:9 GUI scale 2
                {960, 540},   // 16:9 GUI scale 2 (1080p)
                {427, 240},   // 16:9 small window
                {480, 360},   // 4:3
                {1280, 360},  // ultrawide
                {320, 480}    // narrow portrait
        };

        for (int[] sz : sizes) {
            int w = sz[0];
            int h = sz[1];
            HandheldTerminalLayout.Layout layout = HandheldTerminalLayout.computeLayout(w, h);
            MapViewport vp = layout.viewport();

            assertTrue(layout.scalePxPerUnit() >= 4.0D, "scale must stay positive for " + w + "x" + h);
            assertTrue(vp.mapSize() >= 64, "mapSize too small for " + w + "x" + h);

            // Left panel must stay strictly inside frame and left of center map without overlap
            assertTrue(vp.leftPanelLeft() >= vp.frameLeft(),
                    "left panel escapes frame left at " + w + "x" + h);
            assertTrue(vp.leftPanelLeft() + vp.leftPanelWidth() <= vp.mapLeft(),
                    "left panel overlaps center screen at " + w + "x" + h);

            // Right panel must stay strictly inside frame and right of center map without overlap
            assertTrue(vp.rightPanelLeft() >= vp.mapLeft() + vp.mapSize(),
                    "right panel overlaps center screen at " + w + "x" + h);
            assertTrue(vp.rightPanelLeft() + vp.rightPanelWidth() <= vp.frameLeft() + vp.frameWidth(),
                    "right panel escapes frame right at " + w + "x" + h);

            // Center square map must remain strictly centered horizontally and inside full screen height
            double mapCenterX = vp.mapLeft() + vp.mapSize() * 0.5D;
            assertEquals(w * 0.5D, mapCenterX, 1.5D, "map must stay centered at " + w + "x" + h);
            assertTrue(vp.mapTop() >= vp.frameTop(),
                    "map escapes frame top at " + w + "x" + h);
            assertTrue(vp.mapTop() + vp.mapSize() <= vp.frameTop() + vp.frameHeight(),
                    "map escapes frame bottom at " + w + "x" + h);

            // Physical top-bezel buttons must sit strictly above the screen, inside window, non-overlapping
            HandheldTerminalLayout.ButtonRect mapBtn = layout.mapButton();
            HandheldTerminalLayout.ButtonRect intelBtn = layout.intelButton();
            HandheldTerminalLayout.ButtonRect factionBtn = layout.factionButton();
            for (HandheldTerminalLayout.ButtonRect btn : new HandheldTerminalLayout.ButtonRect[]{mapBtn, intelBtn, factionBtn}) {
                assertTrue(btn.y() >= 0 && btn.y() + btn.height() <= vp.frameTop(),
                        "button not strictly above screen at " + w + "x" + h + ": " + btn);
                assertTrue(btn.x() >= 0 && btn.x() + btn.width() <= w,
                        "button clipped horizontally at " + w + "x" + h + ": " + btn);
            }
            assertTrue(mapBtn.x() + mapBtn.width() <= intelBtn.x(),
                    "map and intel buttons overlap at " + w + "x" + h);
            assertTrue(intelBtn.x() + intelBtn.width() <= factionBtn.x(),
                    "intel and faction buttons overlap at " + w + "x" + h);

            // Extended 16:9 frame stays strictly inside the viewport
            assertTrue(vp.frameLeft() >= 0 && vp.frameLeft() + vp.frameWidth() <= w,
                    "frame clipped horizontally at " + w + "x" + h);
            assertTrue(vp.frameTop() >= 0 && vp.frameTop() + vp.frameHeight() <= h,
                    "frame clipped vertically at " + w + "x" + h);
        }
    }
}
