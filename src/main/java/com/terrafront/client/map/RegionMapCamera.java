package com.terrafront.client.map;

public final class RegionMapCamera {
    public static final double MAX_CHUNK_TILE_SIZE = 48.0D;

    private double viewCenterX;
    private double viewCenterZ;
    private double chunkTileSize;
    private boolean panning;
    private boolean dragged;
    private double lastPanX;
    private double lastPanY;

    private boolean animating;
    private long animStartNanos;
    private long animDurationNanos;
    private double animStartX;
    private double animStartZ;
    private double animStartTileSize;
    private double animTargetX;
    private double animTargetZ;
    private double animTargetTileSize;

    private boolean hasSavedView;
    private double savedViewX;
    private double savedViewZ;
    private double savedTileSize;

    public RegionMapCamera(double initialCenterX, double initialCenterZ) {
        this.viewCenterX = initialCenterX;
        this.viewCenterZ = initialCenterZ;
    }

    public void init(MapViewport viewport, int mapDiameter) {
        this.chunkTileSize = minimumChunkTileSize(viewport, mapDiameter);
    }

    public double getViewCenterX() {
        return viewCenterX;
    }

    public double getViewCenterZ() {
        return viewCenterZ;
    }

    public double getChunkTileSize() {
        return chunkTileSize;
    }

    public boolean isPanning() {
        return panning;
    }

    public boolean isDragged() {
        return dragged;
    }

    public double leftChunk(MapViewport viewport) {
        return viewCenterX - viewport.mapSize() / (2.0D * chunkTileSize);
    }

    public double topChunk(MapViewport viewport) {
        return viewCenterZ - viewport.mapSize() / (2.0D * chunkTileSize);
    }

    public double screenToChunkX(double screenX, MapViewport viewport) {
        return leftChunk(viewport) + (screenX - viewport.mapLeft()) / chunkTileSize;
    }

    public double screenToChunkZ(double screenY, MapViewport viewport) {
        return topChunk(viewport) + (screenY - viewport.mapTop()) / chunkTileSize;
    }

    public double minimumChunkTileSize(MapViewport viewport, int mapDiameter) {
        return viewport.mapSize() / (double) mapDiameter;
    }

    public void clampView(MapViewport viewport, int mapDiameter, int originChunkX, int originChunkZ) {
        double visibleChunks = viewport.mapSize() / chunkTileSize;
        double minimumCenterX = originChunkX + visibleChunks / 2.0D;
        double maximumCenterX = originChunkX + mapDiameter - visibleChunks / 2.0D;
        double minimumCenterZ = originChunkZ + visibleChunks / 2.0D;
        double maximumCenterZ = originChunkZ + mapDiameter - visibleChunks / 2.0D;
        viewCenterX = minimumCenterX > maximumCenterX ? (minimumCenterX + maximumCenterX) / 2.0D
                : Math.clamp(viewCenterX, minimumCenterX, maximumCenterX);
        viewCenterZ = minimumCenterZ > maximumCenterZ ? (minimumCenterZ + maximumCenterZ) / 2.0D
                : Math.clamp(viewCenterZ, minimumCenterZ, maximumCenterZ);
    }

    public void startPan(double mouseX, double mouseY) {
        this.animating = false;
        this.panning = true;
        this.dragged = false;
        this.lastPanX = mouseX;
        this.lastPanY = mouseY;
    }

    public void panByChunks(double deltaChunkX, double deltaChunkZ) {
        this.animating = false;
        if (deltaChunkX != 0.0D || deltaChunkZ != 0.0D) {
            this.dragged = true;
        }
        this.viewCenterX -= deltaChunkX;
        this.viewCenterZ -= deltaChunkZ;
    }

    public boolean zoomAtChunk(
            double focusChunkX,
            double focusChunkZ,
            double scrollY,
            MapViewport viewport,
            int mapDiameter,
            int originChunkX,
            int originChunkZ
    ) {
        this.animating = false;
        double oldTileSize = this.chunkTileSize;
        double factor = (scrollY > 0) ? 1.15D : 0.87D;
        double newTileSize = Math.clamp(oldTileSize * factor, minimumChunkTileSize(viewport, mapDiameter), MAX_CHUNK_TILE_SIZE);
        if (newTileSize == oldTileSize) {
            return false;
        }
        double offsetX = focusChunkX - this.viewCenterX;
        double offsetZ = focusChunkZ - this.viewCenterZ;
        double scale = oldTileSize / newTileSize;
        this.chunkTileSize = newTileSize;
        this.viewCenterX = focusChunkX - offsetX * scale;
        this.viewCenterZ = focusChunkZ - offsetZ * scale;
        clampView(viewport, mapDiameter, originChunkX, originChunkZ);
        return true;
    }

    public boolean panTo(double mouseX, double mouseY) {
        if (!panning) {
            return false;
        }
        double deltaX = mouseX - lastPanX;
        double deltaY = mouseY - lastPanY;
        if (deltaX != 0.0D || deltaY != 0.0D) {
            dragged = true;
        }
        viewCenterX -= deltaX / chunkTileSize;
        viewCenterZ -= deltaY / chunkTileSize;
        lastPanX = mouseX;
        lastPanY = mouseY;
        return true;
    }

    public void stopPan() {
        this.panning = false;
    }

    public boolean handleZoom(double mouseX, double mouseY, double scrollY, MapViewport viewport, int mapDiameter, int originChunkX, int originChunkZ) {
        this.animating = false;
        double mouseChunkX = screenToChunkX(mouseX, viewport);
        double mouseChunkZ = screenToChunkZ(mouseY, viewport);
        double factor = (scrollY > 0) ? 1.15D : 0.87D;
        double newTileSize = Math.clamp(chunkTileSize * factor, minimumChunkTileSize(viewport, mapDiameter), MAX_CHUNK_TILE_SIZE);
        if (newTileSize != chunkTileSize) {
            chunkTileSize = newTileSize;
            viewCenterX = mouseChunkX - (mouseX - viewport.mapLeft()) / chunkTileSize + viewport.mapSize() / (2.0D * chunkTileSize);
            viewCenterZ = mouseChunkZ - (mouseY - viewport.mapTop()) / chunkTileSize + viewport.mapSize() / (2.0D * chunkTileSize);
            clampView(viewport, mapDiameter, originChunkX, originChunkZ);
            return true;
        }
        return false;
    }

    public void moveTo(double chunkX, double chunkZ) {
        this.viewCenterX = chunkX;
        this.viewCenterZ = chunkZ;
    }

    public void savePreTacticalView() {
        if (!hasSavedView) {
            this.savedViewX = this.viewCenterX;
            this.savedViewZ = this.viewCenterZ;
            this.savedTileSize = this.chunkTileSize;
            this.hasSavedView = true;
        }
    }

    public boolean hasSavedPreTacticalView() {
        return this.hasSavedView;
    }

    public void restorePreTacticalView(long durationMs) {
        if (!this.hasSavedView) {
            return;
        }
        animateTo(this.savedViewX, this.savedViewZ, this.savedTileSize, durationMs);
        this.hasSavedView = false;
    }

    public void clearSavedPreTacticalView() {
        this.hasSavedView = false;
    }

    public void tickAnimation() {
        if (!animating) {
            return;
        }
        long elapsed = System.nanoTime() - animStartNanos;
        if (elapsed >= animDurationNanos || animDurationNanos <= 0L) {
            this.viewCenterX = animTargetX;
            this.viewCenterZ = animTargetZ;
            this.chunkTileSize = animTargetTileSize;
            this.animating = false;
            return;
        }
        double t = Math.clamp((double) elapsed / (double) animDurationNanos, 0.0D, 1.0D);
        double eased = t < 0.5D
                ? 4.0D * t * t * t
                : 1.0D - Math.pow(-2.0D * t + 2.0D, 3.0D) / 2.0D;
        this.viewCenterX = animStartX + (animTargetX - animStartX) * eased;
        this.viewCenterZ = animStartZ + (animTargetZ - animStartZ) * eased;
        this.chunkTileSize = animStartTileSize + (animTargetTileSize - animStartTileSize) * eased;
    }

    public void animateTo(double targetX, double targetZ, double targetTileSize, long durationMs) {
        this.animating = true;
        this.animStartNanos = System.nanoTime();
        this.animDurationNanos = Math.max(1L, durationMs) * 1_000_000L;
        this.animStartX = this.viewCenterX;
        this.animStartZ = this.viewCenterZ;
        this.animStartTileSize = this.chunkTileSize;
        this.animTargetX = targetX;
        this.animTargetZ = targetZ;
        this.animTargetTileSize = Math.max(0.1D, targetTileSize);
    }
}
