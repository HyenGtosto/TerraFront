package com.terrafront.client.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terrafront.client.faction.FactionPanel;
import com.terrafront.map.MapViewType;
import com.terrafront.network.CloseMapSessionPayload;
import com.terrafront.network.RegionDetailsPayload;
import com.terrafront.network.RegionMapPayload;
import com.terrafront.network.RequestRegionDetailsPayload;
import com.terrafront.network.RequestRegionMapPayload;
import com.terrafront.region.SubRegionPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Interactive strategic map screen coordinating camera navigation, tab views,
 * region selection requests, and delegation to {@link MapActionPanelController}.
 * Command Terminal mode renders transparently over the live 3D circular table
 * with panels placed outside the rim and a 20-degree tactical tilt on attack staging.
 */
public final class RegionMapScreen extends Screen {
    private static final int HEADER_HEIGHT = 24;
    private static final int PANEL_MARGIN = 6;
    private static final int PANEL_GAP = 6;
    private static final double CLICK_DRAG_THRESHOLD_PX = 5.0D;

    private final RegionMapState state;
    private final RegionMapCamera camera;
    private final RegionMapRenderer renderer;
    private final FactionPanel factionPanel;
    private final MapActionPanelController actionPanelController;

    private boolean terminalDragging = false;
    private double dragStartMouseX = 0.0D;
    private double dragStartMouseY = 0.0D;
    private double dragDistancePx = 0.0D;
    private double lastDragLocalX = 0.0D;
    private double lastDragLocalZ = 0.0D;

    private boolean hasHoveredRegion = false;
    private int hoveredRegionX = 0;
    private int hoveredRegionZ = 0;
    private boolean pendingTacticalZoomOnSelect = false;
    private long handheldOpenStartMs = 0L;

    public RegionMapScreen(RegionMapPayload payload) {
        super(Component.translatable("screen.terrafront.strategic_map"));
        this.state = new RegionMapState(payload);
        this.camera = new RegionMapCamera(payload.centerChunkX() + 0.5D, payload.centerChunkZ() + 0.5D);
        this.renderer = new RegionMapRenderer();
        this.factionPanel = new FactionPanel();
        this.actionPanelController = new MapActionPanelController(this.state, this.renderer, this.factionPanel);
        this.actionPanelController.setTacticalViewCallbacks(this::enterTacticalView, this::exitTacticalView);

        if (payload.viewType() == MapViewType.SCOUT) {
            this.handheldOpenStartMs = System.currentTimeMillis();
        }
        this.actionPanelController.updateActionButtons();
    }

    public boolean isTerminalMode() {
        return state.isCommandTerminalMap() && TerminalCameraController.isActive();
    }

    public boolean isHandheldTerminalMode() {
        return state.getViewType() == MapViewType.SCOUT;
    }

    public MapViewType getViewType() {
        return state.getViewType();
    }

    public boolean isCommandTerminalMap() {
        return state.isCommandTerminalMap();
    }

    public boolean isDebugMap() {
        return state.isDebugMap();
    }

    public RegionMapState getState() {
        return state;
    }

    public RegionMapCamera getCamera() {
        return camera;
    }

    public RegionMapRenderer getRenderer() {
        return renderer;
    }

    public MapViewport getViewport() {
        return viewport();
    }

    public boolean hasHoveredRegion() {
        return hasHoveredRegion;
    }

    public int getHoveredRegionX() {
        return hoveredRegionX;
    }

    public int getHoveredRegionZ() {
        return hoveredRegionZ;
    }

    public void enterTacticalView(SelectedRegion sel) {
        if (!isTerminalMode() || sel == null) {
            return;
        }
        MapViewport vp = viewport();
        camera.savePreTacticalView();
        double targetChunkX = sel.regionX() * 8.0D + 4.0D;
        double targetChunkZ = sel.regionZ() * 8.0D + 4.0D;
        double targetTileSize = Math.clamp(vp.mapSize() / 14.0D, camera.minimumChunkTileSize(vp, state.mapChunkDiameter()), RegionMapCamera.MAX_CHUNK_TILE_SIZE);
        camera.animateTo(targetChunkX, targetChunkZ, targetTileSize, 400L);
        TerminalCameraController.setTacticalTilt(true);
    }

    public void exitTacticalView() {
        if (TerminalCameraController.isTacticalTilted()) {
            TerminalCameraController.setTacticalTilt(false);
        }
        if (camera.hasSavedPreTacticalView()) {
            camera.restorePreTacticalView(350L);
        }
    }

    public void updateMapData(RegionMapPayload payload) {
        boolean shouldRefreshDetails = state.updateMapData(payload);
        renderer.markTextureDirty();

        if (shouldRefreshDetails && state.getSelectedRegion() != null) {
            SelectedRegion sel = state.getSelectedRegion();
            PacketDistributor.sendToServer(new RequestRegionDetailsPayload(
                    sel.regionX(), sel.regionZ(),
                    sel.subX(), sel.subZ(), state.getViewType()));
        }

        actionPanelController.updateActionButtons();
    }

    public void selectRegion(RegionDetailsPayload payload) {
        state.selectRegion(payload);
        if (state.consumeVisualStateChanged()) {
            renderer.markTextureDirty();
        }
        actionPanelController.updateActionButtons();
        if (pendingTacticalZoomOnSelect) {
            pendingTacticalZoomOnSelect = false;
            SelectedRegion sel = state.getSelectedRegion();
            if (isTerminalMode() && actionPanelController.isRegionActivatedForMissions(sel)) {
                enterTacticalView(sel);
            }
        }
    }

    @Override
    public void onClose() {
        if (isHandheldTerminalMode()) {
            HandheldTerminalAnimator.beginClose();
        }
        PacketDistributor.sendToServer(new CloseMapSessionPayload());
        TerminalCameraController.beginReturn();
        super.onClose();
    }

    @Override
    protected void init() {
        HandheldTerminalLayout.Layout handheldLayout = isHandheldTerminalMode()
                ? HandheldTerminalLayout.computeLayout(width, height)
                : null;
        MapViewport viewport = handheldLayout != null ? handheldLayout.viewport() : viewport();
        camera.init(viewport, state.mapChunkDiameter());
        camera.clampView(viewport, state.mapChunkDiameter(), state.getOriginChunkX(), state.getOriginChunkZ());

        this.clearWidgets();
        actionPanelController.createActionButtons(viewport, handheldLayout, this::addRenderableWidget);

        if (!state.isCommandTerminalMap()) {
            int panelLeft = isHandheldTerminalMode() ? viewport.frameLeft() + 4 : viewport.leftPanelLeft();
            int panelWidth = isHandheldTerminalMode() ? viewport.frameWidth() - 8 : viewport.frameWidth() - (PANEL_MARGIN * 2);
            int top = isHandheldTerminalMode() ? viewport.frameTop() + 2 : viewport.mapTop();
            int panelHeight = isHandheldTerminalMode() ? viewport.frameHeight() - 4 : viewport.mapSize();
            factionPanel.init(panelLeft, top, panelWidth, panelHeight, font, this::addRenderableWidget);
            factionPanel.setPanelVisible(state.getActiveTab() == RegionMapState.ActiveTab.FACTION);
        } else {
            factionPanel.setPanelVisible(false);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!isTerminalMode() && !isHandheldTerminalMode()) {
            renderer.renderBackground(graphics, width, height, partialTick);
        }
    }

    @Override
    public void tick() {
        super.tick();
        RegionMapState.TickAction tickAction = state.tickOneClientTick();
        if (tickAction == RegionMapState.TickAction.REFRESH_ALL && state.getSelectedRegion() != null) {
            SelectedRegion sel = state.getSelectedRegion();
            PacketDistributor.sendToServer(new RequestRegionMapPayload(state.getViewType()));
            PacketDistributor.sendToServer(new RequestRegionDetailsPayload(
                    sel.regionX(), sel.regionZ(),
                    sel.subX(), sel.subZ(), state.getViewType()));
        } else if (tickAction == RegionMapState.TickAction.SYNC_DETAILS && state.getSelectedRegion() != null) {
            SelectedRegion sel = state.getSelectedRegion();
            PacketDistributor.sendToServer(new RequestRegionDetailsPayload(
                    sel.regionX(), sel.regionZ(),
                    sel.subX(), sel.subZ(), state.getViewType()));
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        camera.tickAnimation();
        MapViewport viewport = viewport();
        camera.clampView(viewport, state.mapChunkDiameter(), state.getOriginChunkX(), state.getOriginChunkZ());

        if (isTerminalMode()) {
            updateTerminalHover(mouseX, mouseY, viewport);
            if (state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
                if (!state.hasIntel()) {
                    Component text = Component.translatable("screen.terrafront.cannot_get_intel");
                    int tw = font.width(text);
                    int tx = (width - tw) / 2;
                    int ty = (height - font.lineHeight) / 2;
                    graphics.fill(tx - 8, ty - 4, tx + tw + 8, ty + font.lineHeight + 4, 0xCC0D1117);
                    graphics.drawString(font, text, tx, ty, 0xFFFF3333, false);
                }
                renderer.renderSelectedRegionInfo(graphics, font, viewport, state, mouseX, mouseY, true);
            } else if (state.getActiveTab() == RegionMapState.ActiveTab.INTELLIGENCE_LOGS) {
                renderer.renderTerminalOverlayTint(graphics, width, height);
                renderer.renderIntelligenceLogFeed(graphics, font, viewport, state, true);
            }

            for (Renderable renderable : this.renderables) {
                renderable.render(graphics, mouseX, mouseY, partialTick);
            }
            actionPanelController.renderSubRegionButtonBorders(graphics);
            return;
        }

        if (isHandheldTerminalMode()) {
            boolean uiReady = HandheldTerminalAnimator.renderOpen(graphics, width, height, handheldOpenStartMs);

            if (uiReady) {
                if (state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
                    renderer.renderMapView(graphics, font, viewport, state, camera, mouseX, mouseY, true);
                } else if (state.getActiveTab() == RegionMapState.ActiveTab.INTELLIGENCE_LOGS) {
                    renderer.renderIntelligenceLogFeed(graphics, font, viewport, state, true);
                } else if (state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
                    graphics.fill(viewport.frameLeft() + 4, viewport.frameTop() + 2,
                            viewport.frameLeft() + viewport.frameWidth() - 4, viewport.frameTop() + viewport.frameHeight() - 2, 0xCC0D1117);
                    factionPanel.render(graphics, font, mouseX, mouseY, partialTick);
                }

                for (Renderable renderable : this.renderables) {
                    renderable.render(graphics, mouseX, mouseY, partialTick);
                }

                if (state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
                    factionPanel.renderPopups(graphics, font, mouseX, mouseY);
                }
            }
            return;
        }

        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        renderer.renderFrame(graphics, viewport);

        graphics.drawCenteredString(font, title, width / 2, viewport.frameTop() + 6, 0xF4E6C3);

        if (state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
            renderer.renderMapView(graphics, font, viewport, state, camera, mouseX, mouseY);
        } else if (state.getActiveTab() == RegionMapState.ActiveTab.INTELLIGENCE_LOGS) {
            renderer.renderIntelligenceLogFeed(graphics, font, viewport, state);
        } else if (state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
            factionPanel.render(graphics, font, mouseX, mouseY, partialTick);
        }

        for (Renderable renderable : this.renderables) {
            renderable.render(graphics, mouseX, mouseY, partialTick);
        }

        if (state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
            factionPanel.renderPopups(graphics, font, mouseX, mouseY);
        }

        actionPanelController.renderSubRegionButtonBorders(graphics);
    }

    private TableScreenProjector.CameraPose currentTerminalPose() {
        double aspect = (double) width / Math.max(1, height);
        return TerminalCameraController.getCurrentCameraPose(aspect);
    }

    private void updateTerminalHover(int mouseX, int mouseY, MapViewport viewport) {
        hasHoveredRegion = false;
        if (!state.hasIntel() || state.getActiveTab() != RegionMapState.ActiveTab.MAP_VIEW) {
            return;
        }
        TableScreenProjector.Vec2d local = TableScreenProjector.unprojectScreenToTableLocal(
                mouseX, mouseY, width, height, currentTerminalPose());
        if (local == null || !TableScreenProjector.isInsideDisc(local.x(), local.y())) {
            return;
        }
        double chunkX = tableLocalToChunkX(local.x(), viewport);
        double chunkZ = tableLocalToChunkZ(local.y(), viewport);
        int icx = (int) Math.floor(chunkX);
        int icz = (int) Math.floor(chunkZ);
        if (!state.hasChunkAt(icx, icz)) {
            return;
        }
        hasHoveredRegion = true;
        hoveredRegionX = Math.floorDiv(icx, 8);
        hoveredRegionZ = Math.floorDiv(icz, 8);
    }

    private double tableLocalToChunkX(double localX, MapViewport viewport) {
        double visibleChunks = viewport.mapSize() / Math.max(0.01D, camera.getChunkTileSize());
        double halfVisible = visibleChunks * 0.5D;
        return camera.getViewCenterX() + (localX / TableScreenProjector.DISC_RADIUS) * halfVisible;
    }

    private double tableLocalToChunkZ(double localZ, MapViewport viewport) {
        double visibleChunks = viewport.mapSize() / Math.max(0.01D, camera.getChunkTileSize());
        double halfVisible = visibleChunks * 0.5D;
        return camera.getViewCenterZ() + (localZ / TableScreenProjector.DISC_RADIUS) * halfVisible;
    }

    private void onRegionChunkClicked(int chunkX, int chunkZ) {
        if (!state.hasIntel() || !state.hasChunkAt(chunkX, chunkZ)) {
            return;
        }
        SubRegionPos subPos = SubRegionPos.fromChunk(chunkX, chunkZ);
        SelectedRegion current = state.getSelectedRegion();
        boolean isSameRegion = current != null
                && current.regionX() == subPos.regionX()
                && current.regionZ() == subPos.regionZ();

        if (!isSameRegion) {
            state.clearStagedRegion();
            state.resetSubRegionToggles();
            state.setCampaignConfirmed(false);
            state.setSelectedRegion(null);
            if (isTerminalMode()) {
                exitTacticalView();
            }
            actionPanelController.updateActionButtons();
        }
        pendingTacticalZoomOnSelect = isTerminalMode();
        PacketDistributor.sendToServer(
                new RequestRegionDetailsPayload(subPos.regionX(), subPos.regionZ(), subPos.subX(), subPos.subZ(), state.getViewType()));
    }

    private void onRegionClicked(double mouseX, double mouseY, MapViewport viewport) {
        if (!state.hasIntel() || !viewport.contains(mouseX, mouseY)) {
            return;
        }
        int chunkX = (int) Math.floor(camera.screenToChunkX(mouseX, viewport));
        int chunkZ = (int) Math.floor(camera.screenToChunkZ(mouseY, viewport));
        onRegionChunkClicked(chunkX, chunkZ);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!state.isCommandTerminalMap() && state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
            if (factionPanel.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT
                && isTerminalMode()
                && state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW
                && TerminalCameraController.isTacticalTilted()) {
            terminalDragging = false;
            pendingTacticalZoomOnSelect = false;
            state.clearStagedRegion();
            state.resetSubRegionToggles();
            state.setCampaignConfirmed(false);
            state.setSelectedRegion(null);
            exitTacticalView();
            actionPanelController.updateActionButtons();
            return true;
        }
        if (state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (isTerminalMode()) {
                TableScreenProjector.Vec2d local = TableScreenProjector.unprojectScreenToTableLocal(
                        mouseX, mouseY, width, height, currentTerminalPose());
                if (local != null && TableScreenProjector.isInsideDisc(local.x(), local.y())) {
                    if (!state.hasIntel()) {
                        return true;
                    }
                    if (TerminalCameraController.isTacticalTilted()) {
                        terminalDragging = false;
                        MapViewport vp = viewport();
                        int chunkX = (int) Math.floor(tableLocalToChunkX(local.x(), vp));
                        int chunkZ = (int) Math.floor(tableLocalToChunkZ(local.y(), vp));
                        onRegionChunkClicked(chunkX, chunkZ);
                        return true;
                    }
                    terminalDragging = true;
                    dragStartMouseX = mouseX;
                    dragStartMouseY = mouseY;
                    dragDistancePx = 0.0D;
                    lastDragLocalX = local.x();
                    lastDragLocalZ = local.y();
                    return true;
                }
                return false;
            }
            if (viewport().contains(mouseX, mouseY)) {
                if (!state.hasIntel()) {
                    return true;
                }
                camera.startPan(mouseX, mouseY);
                onRegionClicked(mouseX, mouseY, viewport());
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (isTerminalMode() && terminalDragging && !TerminalCameraController.isTacticalTilted()
                && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
            if (!state.hasIntel()) {
                return false;
            }
            dragDistancePx = Math.max(dragDistancePx, Math.hypot(mouseX - dragStartMouseX, mouseY - dragStartMouseY));
            TableScreenProjector.Vec2d local = TableScreenProjector.unprojectScreenToTableLocal(
                    mouseX, mouseY, width, height, currentTerminalPose());
            if (local != null) {
                MapViewport vp = viewport();
                double visibleChunks = vp.mapSize() / Math.max(0.01D, camera.getChunkTileSize());
                double chunksPerLocalUnit = (visibleChunks * 0.5D) / TableScreenProjector.DISC_RADIUS;
                double dChunkX = (local.x() - lastDragLocalX) * chunksPerLocalUnit;
                double dChunkZ = (local.y() - lastDragLocalZ) * chunksPerLocalUnit;
                camera.panByChunks(dChunkX, dChunkZ);
                lastDragLocalX = local.x();
                lastDragLocalZ = local.y();
            }
            return true;
        }
        if (state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW && camera.isPanning() && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (!state.hasIntel()) {
                return false;
            }
            return camera.panTo(mouseX, mouseY);
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (isTerminalMode() && terminalDragging) {
                terminalDragging = false;
                if (dragDistancePx < CLICK_DRAG_THRESHOLD_PX && state.hasIntel() && state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
                    TableScreenProjector.Vec2d local = TableScreenProjector.unprojectScreenToTableLocal(
                            mouseX, mouseY, width, height, currentTerminalPose());
                    if (local != null && TableScreenProjector.isInsideDisc(local.x(), local.y())) {
                        MapViewport vp = viewport();
                        int chunkX = (int) Math.floor(tableLocalToChunkX(local.x(), vp));
                        int chunkZ = (int) Math.floor(tableLocalToChunkZ(local.y(), vp));
                        onRegionChunkClicked(chunkX, chunkZ);
                    }
                }
            }
            camera.stopPan();
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!state.isCommandTerminalMap() && state.getActiveTab() == RegionMapState.ActiveTab.FACTION && viewport().contains(mouseX, mouseY)) {
            if (factionPanel.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) {
                return true;
            }
        }
        if (state.getActiveTab() == RegionMapState.ActiveTab.INTELLIGENCE_LOGS) {
            if (isTerminalMode() || viewport().contains(mouseX, mouseY)) {
                if (scrollY > 0) state.setLogScrollOffset(state.getLogScrollOffset() + 1);
                else if (scrollY < 0) state.setLogScrollOffset(state.getLogScrollOffset() - 1);
                return true;
            }
        }
        if (state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
            if (isTerminalMode()) {
                if (!state.hasIntel() || TerminalCameraController.isTacticalTilted()) {
                    return false;
                }
                TableScreenProjector.Vec2d local = TableScreenProjector.unprojectScreenToTableLocal(
                        mouseX, mouseY, width, height, currentTerminalPose());
                if (local != null && TableScreenProjector.isInsideDisc(local.x(), local.y())) {
                    MapViewport vp = viewport();
                    double focusX = tableLocalToChunkX(local.x(), vp);
                    double focusZ = tableLocalToChunkZ(local.y(), vp);
                    return camera.zoomAtChunk(focusX, focusZ, scrollY, vp, state.mapChunkDiameter(), state.getOriginChunkX(), state.getOriginChunkZ());
                }
                return false;
            }
            if (viewport().contains(mouseX, mouseY)) {
                if (!state.hasIntel()) {
                    return false;
                }
                return camera.handleZoom(mouseX, mouseY, scrollY, viewport(), state.mapChunkDiameter(), state.getOriginChunkX(), state.getOriginChunkZ());
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!state.isCommandTerminalMap() && state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
            if (factionPanel.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private MapViewport viewport() {
        if (state.isCommandTerminalMap()) {
            TableScreenProjector.CameraPose pose = currentTerminalPose();
            double outerPx = TableScreenProjector.projectedHalfExtentX(TableScreenProjector.OUTER_RADIUS, width, height, pose);
            double discPx = TableScreenProjector.projectedHalfExtentX(TableScreenProjector.DISC_RADIUS, width, height, pose);

            int sideWidth = Math.clamp((int) Math.floor(width * 0.5D - outerPx - 14.0D), 104, 175);
            int leftPanelLeft = 8;
            int rightPanelLeft = Math.max(leftPanelLeft + sideWidth + 16, width - 8 - sideWidth);
            int mapLeft = (int) Math.round(width * 0.5D - discPx);
            int discDiameter = Math.max(64, (int) Math.round(discPx * 2.0D));

            return new MapViewport(
                    0, 0, width, height,
                    leftPanelLeft, leftPanelLeft, sideWidth,
                    rightPanelLeft, sideWidth,
                    mapLeft, Math.max(30, (int) Math.round(height * 0.5D - discPx)), discDiameter
            );
        }

        if (isHandheldTerminalMode()) {
            return HandheldTerminalLayout.computeLayout(width, height).viewport();
        }

        int frameLeft = (int) (width * 0.03D);
        int frameTop = (int) (height * 0.03D);
        int frameWidth = Math.max(160, (int) (width * 0.94D));
        int frameHeight = Math.max(120, (int) (height * 0.94D));

        int mapAreaLeft = frameLeft + PANEL_MARGIN;
        int mapAreaTop = frameTop + HEADER_HEIGHT + PANEL_MARGIN;
        int mapAreaWidth = frameWidth - (PANEL_MARGIN * 2);
        int mapAreaHeight = frameHeight - HEADER_HEIGHT - (PANEL_MARGIN * 2);

        int sidePanelWidth = Math.max(95, (int) (mapAreaWidth * 0.23D));
        int centerAvailableW = Math.max(64, mapAreaWidth - (sidePanelWidth * 2) - (PANEL_GAP * 2));
        int mapSize = Math.max(64, Math.min(centerAvailableW, mapAreaHeight));

        int mapLeft = mapAreaLeft + sidePanelWidth + PANEL_GAP + (centerAvailableW - mapSize) / 2;
        int mapTop = mapAreaTop + (mapAreaHeight - mapSize) / 2;

        int leftPanelLeft = mapAreaLeft;
        int rightPanelLeft = mapLeft + mapSize + PANEL_GAP;
        int rightPanelWidth = Math.max(60, mapAreaLeft + mapAreaWidth - rightPanelLeft);

        return new MapViewport(frameLeft, frameTop, frameWidth, frameHeight, mapAreaLeft, leftPanelLeft, sidePanelWidth, rightPanelLeft, rightPanelWidth, mapLeft, mapTop, mapSize);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public static class SubRegionMissionButton extends Button {
        public SubRegionMissionButton(int x, int y, int width, int height, Component message, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            Minecraft mc = Minecraft.getInstance();
            guiGraphics.setColor(1.0F, 1.0F, 1.0F, this.alpha);
            RenderSystem.enableBlend();
            RenderSystem.enableDepthTest();
            guiGraphics.blitSprite(SPRITES.get(this.active, this.isHoveredOrFocused()), this.getX(), this.getY(), this.getWidth(), this.getHeight());
            guiGraphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);

            Font font = mc.font;
            int textColor = this.active ? (this.isHoveredOrFocused() ? 0xFFFFA0 : 0xFFFFFF) : 0xA0A0A0;
            List<FormattedCharSequence> lines = font.split(this.getMessage(), this.getWidth() - 4);
            int totalH = lines.size() * font.lineHeight;
            int startY = this.getY() + Math.max(2, (this.getHeight() - totalH) / 2);

            for (int i = 0; i < lines.size(); i++) {
                FormattedCharSequence line = lines.get(i);
                int lw = font.width(line);
                int lx = this.getX() + (this.getWidth() - lw) / 2;
                guiGraphics.drawString(font, line, lx, startY + i * font.lineHeight, textColor, false);
            }
        }
    }
}
