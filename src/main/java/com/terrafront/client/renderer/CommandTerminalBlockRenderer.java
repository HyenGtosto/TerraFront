package com.terrafront.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.terrafront.block.entity.CommandTerminalBlockEntity;
import com.terrafront.client.map.ClientCommandMapCache;
import com.terrafront.client.map.MapOverlayRenderer;
import com.terrafront.client.map.MapViewport;
import com.terrafront.client.map.RegionMapCamera;
import com.terrafront.client.map.RegionMapScreen;
import com.terrafront.client.map.RegionMapState;
import com.terrafront.client.map.SelectedRegion;
import com.terrafront.client.map.TableScreenProjector;
import com.terrafront.client.map.TerminalCameraController;
import com.terrafront.client.model.CommandTerminalModel;
import com.terrafront.mission.SubRegionMission;
import com.terrafront.network.RegionMapPayload;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import org.joml.Matrix4f;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

/**
 * Renders the formed 2x2 circular Command Terminal table centered over its 2x2 footprint
 * (master block is NW corner) with a live circular terrain disc synced to pan/zoom and
 * crisp 3D holographic war/selection/mission overlays that elevate with the 20-degree tactical tilt.
 */
public class CommandTerminalBlockRenderer extends GeoBlockRenderer<CommandTerminalBlockEntity> {
    private static final float SCREEN_Y = (float) TableScreenProjector.SCREEN_Y_OFFSET;
    private static final float DISC_RADIUS = (float) TableScreenProjector.DISC_RADIUS;
    private static final float BORDER_Y = SCREEN_Y + 0.004F;
    private static final float OVERLAY_Y = SCREEN_Y + 0.008F;
    private static final float ICON_BASE_Y = SCREEN_Y + 0.012F;
    private static final float TACTICAL_ICON_LIFT = 0.065F;
    private static final int DISC_SEGMENTS = 32;
    private static final double SYNC_REQUEST_DIST_SQ = 48.0D * 48.0D;

    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final ResourceLocation WAR_ATTACK_TEX = mapTex("war_attack");
    private static final ResourceLocation WAR_DEFENSE_TEX = mapTex("war_defense");
    private static final ResourceLocation PILLAGER_NOBASE = mapTex("pillager_nobase");
    private static final ResourceLocation PILLAGER_BASE1 = mapTex("pillager_base1");
    private static final ResourceLocation PILLAGER_BASE2 = mapTex("pillager_base2");
    private static final ResourceLocation PILLAGER_BASE3 = mapTex("pillager_base3");
    private static final ResourceLocation PILLAGER_ARMY = mapTex("pillager_army");
    private static final ResourceLocation ZOMBIE_NOBASE = mapTex("zombie_nobase");
    private static final ResourceLocation ZOMBIE_BASE1 = mapTex("zombie_base1");
    private static final ResourceLocation ZOMBIE_BASE2 = mapTex("zombie_base2");
    private static final ResourceLocation ZOMBIE_BASE3 = mapTex("zombie_base3");
    private static final ResourceLocation ZOMBIE_ARMY = mapTex("zombie_army");
    private static final ResourceLocation MISSION_FALLBACK_TEX = mapTex("mission_kill_count");
    private static final MapDecoration PLAYER_MAP_DECORATION =
            new MapDecoration(MapDecorationTypes.PLAYER, (byte) 0, (byte) 0, (byte) 0, Optional.empty());

    private static ResourceLocation mapTex(String name) {
        return ResourceLocation.fromNamespaceAndPath("terrafront", "textures/gui/map/" + name + ".png");
    }

    public CommandTerminalBlockRenderer() {
        super(new CommandTerminalModel());
    }

    @Override
    public boolean shouldRenderOffScreen(CommandTerminalBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public void render(
            CommandTerminalBlockEntity animatable,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay
    ) {
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        super.render(animatable, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();

        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            double cx = animatable.getBlockPos().getX() + 1.0D;
            double cy = animatable.getBlockPos().getY() + 0.5D;
            double cz = animatable.getBlockPos().getZ() + 1.0D;
            if (mc.player.distanceToSqr(cx, cy, cz) <= SYNC_REQUEST_DIST_SQ) {
                ClientCommandMapCache.requestBackgroundSyncIfNeeded(
                        mc.player.chunkPosition().x, mc.player.chunkPosition().z);
            }
        }

        ResourceLocation mapTex = ClientCommandMapCache.getOrUploadTexture();
        RegionMapState state = ClientCommandMapCache.getState();
        if (mapTex == null || state == null || !state.hasIntel()) {
            return;
        }

        float diameter = Math.max(1, state.mapChunkDiameter());
        float viewCenterX = state.getOriginChunkX() + diameter * 0.5F;
        float viewCenterZ = state.getOriginChunkZ() + diameter * 0.5F;
        float halfVisibleChunks = diameter * 0.5F;
        RegionMapScreen activeScreen = null;
        float tiltEased = 0.0F;

        if (mc.screen instanceof RegionMapScreen screen
                && screen.isCommandTerminalMap()
                && TerminalCameraController.isViewingTerminal(animatable.getBlockPos())) {
            activeScreen = screen;
            RegionMapCamera cam = screen.getCamera();
            cam.tickAnimation();
            MapViewport vp = screen.getViewport();
            double tileSize = Math.max(0.01D, cam.getChunkTileSize());
            double visibleChunks = vp.mapSize() / tileSize;
            halfVisibleChunks = Mth.clamp((float) (visibleChunks * 0.5D), 4.0F, diameter * 0.5F);
            viewCenterX = (float) cam.getViewCenterX();
            viewCenterZ = (float) cam.getViewCenterZ();
            tiltEased = TerminalCameraController.getTacticalTiltEased();
        }

        float uCenter = (viewCenterX - state.getOriginChunkX()) / diameter;
        float vCenter = (viewCenterZ - state.getOriginChunkZ()) / diameter;
        float halfUv = halfVisibleChunks / diameter;

        long gameTime = mc.level != null ? mc.level.getGameTime() : 0L;

        poseStack.pushPose();
        poseStack.translate(1.0D, 0.0D, 1.0D);
        Matrix4f mat = poseStack.last().pose();

        // Draw opaque terrain disc first (cutout writes depth before translucent overlays blend on top).
        renderCircularMapDisc(bufferSource.getBuffer(RenderType.entityCutoutNoCull(mapTex)), mat, uCenter, vCenter, halfUv);

        ViewTransform vt = new ViewTransform(viewCenterX, viewCenterZ, halfVisibleChunks);
        SelectedRegion selectedForIcons = (activeScreen != null && activeScreen.getState().getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW)
                ? activeScreen.getState().getSelectedRegion()
                : null;
        renderSiegeArrows(bufferSource, mat, state, vt);
        renderRegionMarkers(bufferSource, mat, state, vt);
        renderActiveWarMarkers(bufferSource, mat, state, selectedForIcons, vt, gameTime, partialTick);
        renderPlayerMarker(bufferSource, mat, state, vt);

        if (activeScreen != null && activeScreen.getState().getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW) {
            if (activeScreen.hasHoveredRegion()) {
                renderRegionOutline(bufferSource, mat, vt, activeScreen.getHoveredRegionX(), activeScreen.getHoveredRegionZ(),
                        BORDER_Y, 0.010F, 220, 240, 255, 190);
            }
            if (selectedForIcons != null) {
                renderSelectedTacticalOverlay(bufferSource, mat, activeScreen.getState(), selectedForIcons, vt, tiltEased, gameTime, partialTick);
            }
        }

        poseStack.popPose();
    }

    private record ViewTransform(float centerX, float centerZ, float halfVisibleChunks) {
        float toLocalX(float chunkX) {
            return ((chunkX - centerX) / halfVisibleChunks) * DISC_RADIUS;
        }

        float toLocalZ(float chunkZ) {
            return ((chunkZ - centerZ) / halfVisibleChunks) * DISC_RADIUS;
        }

        boolean insideDisc(float lx, float lz, float margin) {
            float limit = Math.max(0.05F, DISC_RADIUS - margin);
            return lx * lx + lz * lz <= limit * limit;
        }
    }

    private static void renderCircularMapDisc(
            VertexConsumer consumer,
            Matrix4f mat,
            float uCenter,
            float vCenter,
            float halfUv
    ) {
        for (int i = 0; i < DISC_SEGMENTS; i++) {
            float a0 = (float) (i * (Math.PI * 2.0D) / DISC_SEGMENTS);
            float a1 = (float) ((i + 1) * (Math.PI * 2.0D) / DISC_SEGMENTS);

            float cos0 = Mth.cos(a0);
            float sin0 = Mth.sin(a0);
            float cos1 = Mth.cos(a1);
            float sin1 = Mth.sin(a1);

            float x0 = cos0 * DISC_RADIUS;
            float z0 = sin0 * DISC_RADIUS;
            float x1 = cos1 * DISC_RADIUS;
            float z1 = sin1 * DISC_RADIUS;

            float u0 = Mth.clamp(uCenter + cos0 * halfUv, 0.0F, 1.0F);
            float v0 = Mth.clamp(vCenter + sin0 * halfUv, 0.0F, 1.0F);
            float u1 = Mth.clamp(uCenter + cos1 * halfUv, 0.0F, 1.0F);
            float v1 = Mth.clamp(vCenter + sin1 * halfUv, 0.0F, 1.0F);

            emitVertex(consumer, mat, 0.0F, SCREEN_Y, 0.0F, uCenter, vCenter, 255, 255, 255, 255);
            emitVertex(consumer, mat, x1, SCREEN_Y, z1, u1, v1, 255, 255, 255, 255);
            emitVertex(consumer, mat, x0, SCREEN_Y, z0, u0, v0, 255, 255, 255, 255);
            emitVertex(consumer, mat, 0.0F, SCREEN_Y, 0.0F, uCenter, vCenter, 255, 255, 255, 255);
        }
    }

    private static void renderSiegeArrows(MultiBufferSource bufferSource, Matrix4f mat, RegionMapState state, ViewTransform vt) {
        if (state.getSiegeArrows().isEmpty()) {
            return;
        }
        VertexConsumer solid = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEX));
        float halfW = 0.011F;
        for (RegionMapPayload.SiegeArrowData arrow : state.getSiegeArrows()) {
            float sx = vt.toLocalX(arrow.sourceRegionX() * 8.0F + 4.0F);
            float sz = vt.toLocalZ(arrow.sourceRegionZ() * 8.0F + 4.0F);
            float tx = vt.toLocalX(arrow.targetRegionX() * 8.0F + 4.0F);
            float tz = vt.toLocalZ(arrow.targetRegionZ() * 8.0F + 4.0F);
            if (!vt.insideDisc(sx, sz, 0.04F) && !vt.insideDisc(tx, tz, 0.04F)) {
                continue;
            }
            float dx = tx - sx;
            float dz = tz - sz;
            float len = Mth.sqrt(dx * dx + dz * dz);
            if (len < 0.01F) {
                continue;
            }
            float px = -dz / len * halfW;
            float pz = dx / len * halfW;
            float midX = sx + dx * 0.72F;
            float midZ = sz + dz * 0.72F;
            if (!vt.insideDisc(midX, midZ, 0.02F)) {
                continue;
            }
            emitQuadRaw(solid, mat, sx + px, BORDER_Y, sz + pz, sx - px, BORDER_Y, sz - pz,
                    midX - px, BORDER_Y, midZ - pz, midX + px, BORDER_Y, midZ + pz, 255, 70, 70, 200);
        }
    }

    private static void renderRegionMarkers(MultiBufferSource bufferSource, Matrix4f mat, RegionMapState state, ViewTransform vt) {
        if (state.getMarkers().isEmpty()) {
            return;
        }
        float scale = Mth.clamp(48.0F / Math.max(8.0F, vt.halfVisibleChunks() * 2.0F), 0.75F, 1.45F);
        float halfSize = 0.036F * scale;
        for (RegionMapPayload.RegionMarkerData marker : state.getMarkers()) {
            Faction owner = Faction.byId(marker.factionId());
            if (!owner.isAI()) {
                continue;
            }
            float lx = vt.toLocalX(marker.regionX() * 8.0F + 4.0F);
            float lz = vt.toLocalZ(marker.regionZ() * 8.0F + 4.0F);
            if (!vt.insideDisc(lx, lz, halfSize)) {
                continue;
            }
            ResourceLocation tex = baseTexture(owner, BaseTier.byId(marker.baseTierId()), marker.hasArmy());
            emitFlatIcon(bufferSource.getBuffer(RenderType.entityTranslucent(tex)), mat, lx, lz, OVERLAY_Y, halfSize, 255, 255, 255, 235);
        }
    }

    private static void renderActiveWarMarkers(
            MultiBufferSource bufferSource,
            Matrix4f mat,
            RegionMapState state,
            SelectedRegion selectedRegion,
            ViewTransform vt,
            long gameTime,
            float partialTick
    ) {
        if (state.getActiveWars().isEmpty()) {
            return;
        }
        float pulse = 0.65F + 0.35F * Mth.sin((gameTime + partialTick) * 0.25F);
        float halfSize = 0.048F * (0.9F + 0.15F * pulse);
        int alpha = Math.clamp(Math.round(pulse * 255.0F), 95, 255);

        for (RegionMapPayload.ActiveWarData war : state.getActiveWars()) {
            // Match MapOverlayRenderer: hide centered war icon while inspecting subregions of that region.
            if (selectedRegion != null
                    && selectedRegion.regionX() == war.regionX()
                    && selectedRegion.regionZ() == war.regionZ()
                    && (state.isRegionLocallyStaged(selectedRegion.regionX(), selectedRegion.regionZ()) || selectedRegion.underSiege())) {
                continue;
            }
            float lx = vt.toLocalX(war.regionX() * 8.0F + 4.0F);
            float lz = vt.toLocalZ(war.regionZ() * 8.0F + 4.0F);
            if (!vt.insideDisc(lx, lz, halfSize)) {
                continue;
            }
            ResourceLocation iconTex = war.isDefense() ? WAR_DEFENSE_TEX : WAR_ATTACK_TEX;
            emitFlatIcon(bufferSource.getBuffer(RenderType.entityTranslucent(iconTex)), mat, lx, lz, ICON_BASE_Y, halfSize, 255, 255, 255, alpha);
        }
    }

    private static void renderPlayerMarker(MultiBufferSource bufferSource, Matrix4f mat, RegionMapState state, ViewTransform vt) {
        Minecraft mc = Minecraft.getInstance();
        float chunkX = mc.player != null ? (float) (mc.player.getX() / 16.0D) : state.getPlayerChunkX() + 0.5F;
        float chunkZ = mc.player != null ? (float) (mc.player.getZ() / 16.0D) : state.getPlayerChunkZ() + 0.5F;
        float yaw = mc.player != null ? mc.player.getYRot() : state.getPlayerYawOnOpen();

        float lx = vt.toLocalX(chunkX);
        float lz = vt.toLocalZ(chunkZ);
        if (!vt.insideDisc(lx, lz, 0.03F)) {
            return;
        }

        TextureAtlasSprite sprite = mc.getMapDecorationTextures().get(PLAYER_MAP_DECORATION);
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(sprite.atlasLocation()));
        float halfSize = 0.030F;
        float y = ICON_BASE_Y + 0.002F;
        float rad = (yaw + 180.0F) * Mth.DEG_TO_RAD;
        float cos = Mth.cos(rad);
        float sin = Mth.sin(rad);

        float u0 = sprite.getU0();
        float v0 = sprite.getV0();
        float u1 = sprite.getU1();
        float v1 = sprite.getV1();

        emitVertex(consumer, mat, lx + (-halfSize * cos - -halfSize * sin), y, lz + (-halfSize * sin + -halfSize * cos), u0, v0, 255, 255, 255, 255);
        emitVertex(consumer, mat, lx + (-halfSize * cos - halfSize * sin), y, lz + (-halfSize * sin + halfSize * cos), u0, v1, 255, 255, 255, 255);
        emitVertex(consumer, mat, lx + (halfSize * cos - halfSize * sin), y, lz + (halfSize * sin + halfSize * cos), u1, v1, 255, 255, 255, 255);
        emitVertex(consumer, mat, lx + (halfSize * cos - -halfSize * sin), y, lz + (halfSize * sin + -halfSize * cos), u1, v0, 255, 255, 255, 255);
    }

    private static void renderSelectedTacticalOverlay(
            MultiBufferSource bufferSource,
            Matrix4f mat,
            RegionMapState state,
            SelectedRegion sel,
            ViewTransform vt,
            float tiltEased,
            long gameTime,
            float partialTick
    ) {
        // Match MapOverlayRenderer: white outer region border + gold clicked subregion border.
        renderRegionOutline(bufferSource, mat, vt, sel.regionX(), sel.regionZ(),
                BORDER_Y + 0.002F, 0.011F, 255, 255, 255, 235);
        renderSubRegionOutline(bufferSource, mat, vt, sel.regionX(), sel.regionZ(), sel.subX(), sel.subZ(),
                BORDER_Y + 0.003F, 0.013F, 255, 215, 0, 255);

        boolean activated = state.isRegionLocallyStaged(sel.regionX(), sel.regionZ()) || sel.underSiege();
        if (!activated) {
            return;
        }

        SubRegionMission[] missions = state.getCachedMissions(sel.regionX(), sel.regionZ());
        boolean isArmy = sel.hasArmy() && sel.baseTier() == BaseTier.BASE_TIER_0;
        float bob = 0.006F * Mth.sin((gameTime + partialTick) * 0.14F) * tiltEased;
        float iconY = ICON_BASE_Y + TACTICAL_ICON_LIFT * tiltEased + bob;
        VertexConsumer solid = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEX));

        if (isArmy) {
            float x0 = vt.toLocalX(sel.regionX() * 8.0F);
            float z0 = vt.toLocalZ(sel.regionZ() * 8.0F);
            float x1 = vt.toLocalX(sel.regionX() * 8.0F + 8.0F);
            float z1 = vt.toLocalZ(sel.regionZ() * 8.0F + 8.0F);
            float cx = (x0 + x1) * 0.5F;
            float cz = (z0 + z1) * 0.5F;
            if (!vt.insideDisc(cx, cz, 0.04F)) {
                return;
            }
            boolean isSelectedOrActive = state.isSubRegionMissionToggled(0)
                    || state.isSubRegionConfirmed(sel.regionX(), sel.regionZ(), 0)
                    || sel.underSiege();
            if (isSelectedOrActive) {
                emitQuadRaw(solid, mat, x0, OVERLAY_Y, z0, x0, OVERLAY_Y, z1, x1, OVERLAY_Y, z1, x1, OVERLAY_Y, z0, 0, 0, 0, 80);
            }
            if (tiltEased > 0.05F) {
                float pinW = 0.004F;
                emitQuadRaw(solid, mat, cx - pinW, OVERLAY_Y, cz, cx + pinW, OVERLAY_Y, cz,
                        cx + pinW, iconY, cz, cx - pinW, iconY, cz, 244, 214, 118, Math.round(170 * tiltEased));
            }
            ResourceLocation armyTex = baseTexture(sel.owner(), BaseTier.BASE_TIER_0, true);
            emitFlatIcon(bufferSource.getBuffer(RenderType.entityTranslucent(armyTex)), mat, cx, cz, iconY, 0.095F, 255, 255, 255, 245);
            return;
        }

        for (int i = 0; i < 4; i++) {
            int sx = i % 2;
            int sz = i / 2;
            int bit = sz * 2 + sx;
            if (((sel.conqueredMask() | sel.lostMask()) & (1 << bit)) != 0) {
                continue;
            }

            float x0 = vt.toLocalX(sel.regionX() * 8.0F + sx * 4.0F);
            float z0 = vt.toLocalZ(sel.regionZ() * 8.0F + sz * 4.0F);
            float x1 = vt.toLocalX(sel.regionX() * 8.0F + sx * 4.0F + 4.0F);
            float z1 = vt.toLocalZ(sel.regionZ() * 8.0F + sz * 4.0F + 4.0F);
            float cx = (x0 + x1) * 0.5F;
            float cz = (z0 + z1) * 0.5F;

            if (!vt.insideDisc(cx, cz, 0.04F)) {
                continue;
            }

            boolean isSelectedOrActive = state.isSubRegionMissionToggled(i)
                    || state.isSubRegionConfirmed(sel.regionX(), sel.regionZ(), i);
            if (isSelectedOrActive) {
                // Match MapOverlayRenderer: subtle dark dim only so terrain attack/siege masks remain accurate.
                emitQuadRaw(solid, mat, x0, OVERLAY_Y, z0, x0, OVERLAY_Y, z1, x1, OVERLAY_Y, z1, x1, OVERLAY_Y, z0, 0, 0, 0, 80);
            }

            if (tiltEased > 0.05F) {
                float pinW = 0.004F;
                emitQuadRaw(solid, mat, cx - pinW, OVERLAY_Y, cz, cx + pinW, OVERLAY_Y, cz,
                        cx + pinW, iconY, cz, cx - pinW, iconY, cz, 244, 214, 118, Math.round(170 * tiltEased));
            }

            ResourceLocation mTex = MISSION_FALLBACK_TEX;
            if (missions != null && i < missions.length && missions[i] != null && missions[i].type() != null) {
                mTex = MapOverlayRenderer.getMissionTexture(missions[i].type());
            }
            emitFlatIcon(bufferSource.getBuffer(RenderType.entityTranslucent(mTex)), mat, cx, cz, iconY, 0.062F, 255, 255, 255, 245);
        }
    }

    private static void renderSubRegionOutline(
            MultiBufferSource bufferSource,
            Matrix4f mat,
            ViewTransform vt,
            int rx, int rz, int subX, int subZ,
            float y, float thickness,
            int r, int g, int b, int a
    ) {
        float x0 = vt.toLocalX(rx * 8.0F + subX * 4.0F);
        float z0 = vt.toLocalZ(rz * 8.0F + subZ * 4.0F);
        float x1 = vt.toLocalX(rx * 8.0F + subX * 4.0F + 4.0F);
        float z1 = vt.toLocalZ(rz * 8.0F + subZ * 4.0F + 4.0F);
        if (!vt.insideDisc((x0 + x1) * 0.5F, (z0 + z1) * 0.5F, 0.02F)) {
            return;
        }
        VertexConsumer solid = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEX));
        float h = thickness * 0.5F;
        emitQuadRaw(solid, mat, x0, y, z0 - h, x0, y, z0 + h, x1, y, z0 + h, x1, y, z0 - h, r, g, b, a);
        emitQuadRaw(solid, mat, x0, y, z1 - h, x0, y, z1 + h, x1, y, z1 + h, x1, y, z1 - h, r, g, b, a);
        emitQuadRaw(solid, mat, x0 - h, y, z0, x0 - h, y, z1, x0 + h, y, z1, x0 + h, y, z0, r, g, b, a);
        emitQuadRaw(solid, mat, x1 - h, y, z0, x1 - h, y, z1, x1 + h, y, z1, x1 + h, y, z0, r, g, b, a);
    }

    private static void renderRegionOutline(
            MultiBufferSource bufferSource,
            Matrix4f mat,
            ViewTransform vt,
            int rx, int rz,
            float y, float thickness,
            int r, int g, int b, int a
    ) {
        float x0 = vt.toLocalX(rx * 8.0F);
        float z0 = vt.toLocalZ(rz * 8.0F);
        float x1 = vt.toLocalX(rx * 8.0F + 8.0F);
        float z1 = vt.toLocalZ(rz * 8.0F + 8.0F);
        if (!vt.insideDisc((x0 + x1) * 0.5F, (z0 + z1) * 0.5F, 0.02F)) {
            return;
        }
        VertexConsumer solid = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEX));
        float h = thickness * 0.5F;
        emitQuadRaw(solid, mat, x0, y, z0 - h, x0, y, z0 + h, x1, y, z0 + h, x1, y, z0 - h, r, g, b, a);
        emitQuadRaw(solid, mat, x0, y, z1 - h, x0, y, z1 + h, x1, y, z1 + h, x1, y, z1 - h, r, g, b, a);
        emitQuadRaw(solid, mat, x0 - h, y, z0, x0 - h, y, z1, x0 + h, y, z1, x0 + h, y, z0, r, g, b, a);
        emitQuadRaw(solid, mat, x1 - h, y, z0, x1 - h, y, z1, x1 + h, y, z1, x1 + h, y, z0, r, g, b, a);
    }

    private static ResourceLocation baseTexture(Faction owner, BaseTier tier, boolean hasArmy) {
        boolean zombie = owner == Faction.UNDEAD_HORDE;
        if (hasArmy && tier == BaseTier.BASE_TIER_0) {
            return zombie ? ZOMBIE_ARMY : PILLAGER_ARMY;
        }
        if (zombie) {
            return switch (tier) {
                case BASE_TIER_1 -> ZOMBIE_BASE1;
                case BASE_TIER_2 -> ZOMBIE_BASE2;
                case BASE_TIER_3 -> ZOMBIE_BASE3;
                default -> ZOMBIE_NOBASE;
            };
        }
        return switch (tier) {
            case BASE_TIER_1 -> PILLAGER_BASE1;
            case BASE_TIER_2 -> PILLAGER_BASE2;
            case BASE_TIER_3 -> PILLAGER_BASE3;
            default -> PILLAGER_NOBASE;
        };
    }

    private static void emitFlatIcon(
            VertexConsumer consumer, Matrix4f mat,
            float cx, float cz, float y, float halfSize,
            int r, int g, int b, int a
    ) {
        emitVertex(consumer, mat, cx - halfSize, y, cz - halfSize, 0.0F, 0.0F, r, g, b, a);
        emitVertex(consumer, mat, cx - halfSize, y, cz + halfSize, 0.0F, 1.0F, r, g, b, a);
        emitVertex(consumer, mat, cx + halfSize, y, cz + halfSize, 1.0F, 1.0F, r, g, b, a);
        emitVertex(consumer, mat, cx + halfSize, y, cz - halfSize, 1.0F, 0.0F, r, g, b, a);
    }

    private static void emitQuadRaw(
            VertexConsumer consumer, Matrix4f mat,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            int r, int g, int b, int a
    ) {
        emitVertex(consumer, mat, x0, y0, z0, 0.0F, 0.0F, r, g, b, a);
        emitVertex(consumer, mat, x1, y1, z1, 0.0F, 1.0F, r, g, b, a);
        emitVertex(consumer, mat, x2, y2, z2, 1.0F, 1.0F, r, g, b, a);
        emitVertex(consumer, mat, x3, y3, z3, 1.0F, 0.0F, r, g, b, a);
    }

    private static void emitVertex(
            VertexConsumer consumer, Matrix4f mat,
            float x, float y, float z, float u, float v,
            int r, int g, int b, int a
    ) {
        consumer.addVertex(mat, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }
}
