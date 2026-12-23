package com.terrafront.client.map;

/**
 * Pure-math viewport layout mapping the 2D {@link RegionMapScreen} UI strictly onto the
 * extended 16:9 {@code map_terminal_handheld} screen face and its 3 physical top-bezel buttons.
 *
 * Extended model coordinates (viewer looking at front {@code -Z} face, after {@code 180°} Y rotation
 * and {@code (scale, -scale, scale)} transform):
 *   - Outer extended bezel: {@code X ∈ [-12.62, +12.62]} ({@code 25.24}), {@code Y ∈ [4.5, 19.5]} ({@code 15.0})
 *   - Inner extended 16:9 screen: {@code X ∈ [-10.42, +10.42]} ({@code 20.84}), {@code Y ∈ [6.10, 17.90]} ({@code 11.80})
 *   - Physical top-bezel buttons ({@code Y ∈ [18.20, 18.95]}):
 *       - {@code map_button}: {@code X ∈ [7.42, 10.42]} (viewer left)
 *       - {@code intel_button}: {@code X ∈ [3.92, 6.92]}
 *       - {@code faction_button}: {@code X ∈ [-10.32, -7.32]} (viewer right)
 */
public final class HandheldTerminalLayout {
    public static final double TOTAL_OPEN_WIDTH = 25.24D;
    public static final double TOTAL_HEIGHT = 15.0D;
    public static final double MODEL_CENTER_Y = 12.0D;
    public static final double INNER_SCREEN_HALF_W = 10.42D;
    public static final double INNER_SCREEN_MIN_Y = 6.10D;
    public static final double INNER_SCREEN_MAX_Y = 17.90D;

    public static final double BUTTON_MIN_Y = 18.20D;
    public static final double BUTTON_MAX_Y = 18.95D;
    public static final double MAP_BUTTON_MIN_X = 7.42D;
    public static final double MAP_BUTTON_MAX_X = 10.42D;
    public static final double INTEL_BUTTON_MIN_X = 3.92D;
    public static final double INTEL_BUTTON_MAX_X = 6.92D;
    public static final double FACTION_BUTTON_MIN_X = -10.32D;
    public static final double FACTION_BUTTON_MAX_X = -7.32D;

    public record ButtonRect(int x, int y, int width, int height) {
    }

    public record Layout(
            double scalePxPerUnit,
            double centerX,
            double originBottomY,
            MapViewport viewport,
            ButtonRect mapButton,
            ButtonRect intelButton,
            ButtonRect factionButton
    ) {
    }

    private HandheldTerminalLayout() {
    }

    public static Layout computeLayout(int screenW, int screenH) {
        double safeW = Math.max(160, screenW);
        double safeH = Math.max(120, screenH);
        double scaleX = (safeW * 0.90D) / TOTAL_OPEN_WIDTH;
        double scaleY = (safeH * 0.86D) / TOTAL_HEIGHT;
        double scale = Math.max(4.0D, Math.min(scaleX, scaleY));

        double centerX = safeW * 0.5D;
        double originBottomY = safeH * 0.5D + MODEL_CENTER_Y * scale;

        int frameLeft = (int) Math.round(centerX - INNER_SCREEN_HALF_W * scale);
        int frameWidth = Math.max(160, (int) Math.round(INNER_SCREEN_HALF_W * 2.0D * scale));
        int frameTop = (int) Math.round(originBottomY - INNER_SCREEN_MAX_Y * scale);
        int frameHeight = Math.max(100, (int) Math.round((INNER_SCREEN_MAX_Y - INNER_SCREEN_MIN_Y) * scale));

        int maxMapForPanels = Math.max(64, frameWidth - 96);
        int mapSize = Math.min(frameHeight, Math.min(maxMapForPanels, Math.max(64, (int) Math.round(frameWidth * 0.58D))));

        int mapLeft = (int) Math.round(centerX - mapSize * 0.5D);
        int mapTop = frameTop + (frameHeight - mapSize) / 2;

        int leftPanelLeft = frameLeft + 4;
        int leftPanelWidth = Math.max(40, mapLeft - leftPanelLeft - 4);
        int rightPanelLeft = mapLeft + mapSize + 4;
        int rightPanelWidth = Math.max(40, (frameLeft + frameWidth - 4) - rightPanelLeft);

        MapViewport viewport = new MapViewport(
                frameLeft, frameTop, frameWidth, frameHeight,
                leftPanelLeft,
                leftPanelLeft, leftPanelWidth,
                rightPanelLeft, rightPanelWidth,
                mapLeft, mapTop, mapSize
        );

        ButtonRect mapButton = projectButton(centerX, originBottomY, scale, MAP_BUTTON_MIN_X, MAP_BUTTON_MAX_X);
        ButtonRect intelButton = projectButton(centerX, originBottomY, scale, INTEL_BUTTON_MIN_X, INTEL_BUTTON_MAX_X);
        ButtonRect factionButton = projectButton(centerX, originBottomY, scale, FACTION_BUTTON_MIN_X, FACTION_BUTTON_MAX_X);

        return new Layout(scale, centerX, originBottomY, viewport, mapButton, intelButton, factionButton);
    }

    private static ButtonRect projectButton(
            double centerX,
            double originBottomY,
            double scale,
            double minModelX,
            double maxModelX
    ) {
        // After 180° Y rotation, +modelX sits on viewer's LEFT and -modelX sits on viewer's RIGHT.
        int x0 = (int) Math.round(centerX - maxModelX * scale);
        int x1 = (int) Math.round(centerX - minModelX * scale);
        int y0 = (int) Math.round(originBottomY - BUTTON_MAX_Y * scale);
        int y1 = (int) Math.round(originBottomY - BUTTON_MIN_Y * scale);
        return new ButtonRect(x0, y0, Math.max(24, x1 - x0), Math.max(10, y1 - y0));
    }
}
