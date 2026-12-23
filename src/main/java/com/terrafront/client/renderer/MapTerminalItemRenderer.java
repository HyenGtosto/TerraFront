package com.terrafront.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.terrafront.client.map.ClientScoutMapCache;
import com.terrafront.client.map.RegionMapState;
import com.terrafront.client.model.MapTerminalItemModel;
import com.terrafront.item.MapTerminalItem;
import com.terrafront.network.RegionMapPayload;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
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
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;

import java.util.Optional;

/**
 * Renders {@link MapTerminalItem} in 3D with a live fullbright square scout map embedded in its
 * recessed front ({@code -Z}) screen face, synced via {@link ClientScoutMapCache}.
 */
public class MapTerminalItemRenderer extends GeoItemRenderer<MapTerminalItem> {
    private static final float SCREEN_MIN_X = -6.0F / 16.0F;
    private static final float SCREEN_MAX_X = 6.0F / 16.0F;
    private static final float SCREEN_MIN_Y = 6.0F / 16.0F;
    private static final float SCREEN_MAX_Y = 18.0F / 16.0F;
    private static final float SCREEN_HALF = 6.0F / 16.0F;
    private static final float SCREEN_CENTER_Y = 12.0F / 16.0F;
    private static final float SCREEN_Z = -0.02F / 16.0F;
    private static final float ARROW_Z = -0.035F / 16.0F;
    private static final float MARKER_Z = -0.045F / 16.0F;
    private static final float ICON_Z = -0.055F / 16.0F;
    private static final float PLAYER_Z = -0.065F / 16.0F;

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

    private static final MapDecoration PLAYER_MAP_DECORATION =
            new MapDecoration(MapDecorationTypes.PLAYER, (byte) 0, (byte) 0, (byte) 0, Optional.empty());

    private static boolean suppressEmbeddedScreen = false;

    private static ResourceLocation mapTex(String name) {
        return ResourceLocation.fromNamespaceAndPath("terrafront", "textures/gui/map/" + name + ".png");
    }

    public MapTerminalItemRenderer() {
        super(new MapTerminalItemModel());
        this.useAlternateGuiLighting();
    }

    public static void setSuppressEmbeddedScreen(boolean suppress) {
        suppressEmbeddedScreen = suppress;
    }

    @Override
    public void preRender(
            PoseStack poseStack,
            MapTerminalItem animatable,
            BakedGeoModel model,
            MultiBufferSource bufferSource,
            VertexConsumer buffer,
            boolean isReRender,
            float partialTick,
            int packedLight,
            int packedOverlay,
            int colour
    ) {
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
        if (!isReRender) {
            // Center the model's screen midpoint (Y=12) on GeoItemRenderer's [0..1] item cube pivot.
            poseStack.translate(0.0F, -12.0F / 16.0F, 0.0F);
        }
    }

    @Override
    public void postRender(
            PoseStack poseStack,
            MapTerminalItem animatable,
            BakedGeoModel model,
            MultiBufferSource bufferSource,
            VertexConsumer buffer,
            boolean isReRender,
            float partialTick,
            int packedLight,
            int packedOverlay,
            int colour
    ) {
        super.postRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
        if (isReRender || suppressEmbeddedScreen) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null) {
            ClientScoutMapCache.requestBackgroundSyncIfNeeded(
                    mc.player.chunkPosition().x, mc.player.chunkPosition().z);
        }

        ResourceLocation mapTex = ClientScoutMapCache.getOrUploadTexture();
        RegionMapState state = ClientScoutMapCache.getState();
        if (mapTex == null || state == null || !state.hasIntel()) {
            return;
        }

        float diameter = Math.max(1, state.mapChunkDiameter());
        float originX = state.getOriginChunkX();
        float originZ = state.getOriginChunkZ();
        float centerChunkX = originX + diameter * 0.5F;
        float centerChunkZ = originZ + diameter * 0.5F;
        float halfChunks = diameter * 0.5F;
        long gameTime = mc.level != null ? mc.level.getGameTime() : 0L;

        Matrix4f mat = poseStack.last().pose();

        // Embedded square terrain quad facing -Z (West=+X u=0, East=-X u=1, North=+Y v=0, South=-Y v=1)
        VertexConsumer disc = bufferSource.getBuffer(RenderType.entityCutoutNoCull(mapTex));
        emitVertex(disc, mat, SCREEN_MAX_X, SCREEN_MAX_Y, SCREEN_Z, 0.0F, 0.0F, 255, 255, 255, 255);
        emitVertex(disc, mat, SCREEN_MAX_X, SCREEN_MIN_Y, SCREEN_Z, 0.0F, 1.0F, 255, 255, 255, 255);
        emitVertex(disc, mat, SCREEN_MIN_X, SCREEN_MIN_Y, SCREEN_Z, 1.0F, 1.0F, 255, 255, 255, 255);
        emitVertex(disc, mat, SCREEN_MIN_X, SCREEN_MAX_Y, SCREEN_Z, 1.0F, 0.0F, 255, 255, 255, 255);

        ScreenTransform st = new ScreenTransform(centerChunkX, centerChunkZ, halfChunks);
        renderSiegeArrows(bufferSource, mat, state, st);
        renderRegionMarkers(bufferSource, mat, state, st);
        renderActiveWarMarkers(bufferSource, mat, state, st, gameTime, partialTick);
        renderPlayerMarker(bufferSource, mat, state, st);
    }

    private record ScreenTransform(float centerChunkX, float centerChunkZ, float halfChunks) {
        float toX(float chunkX) {
            // West (-chunkX) maps to +X (viewer's left when looking at -Z face)
            return -((chunkX - centerChunkX) / halfChunks) * SCREEN_HALF;
        }

        float toY(float chunkZ) {
            // North (-chunkZ) maps to +Y (top of handheld screen)
            return SCREEN_CENTER_Y - ((chunkZ - centerChunkZ) / halfChunks) * SCREEN_HALF;
        }

        boolean inside(float sx, float sy, float margin) {
            float lim = Math.max(0.02F, SCREEN_HALF - margin);
            return Math.abs(sx) <= lim && Math.abs(sy - SCREEN_CENTER_Y) <= lim;
        }
    }

    private static void renderSiegeArrows(MultiBufferSource bufferSource, Matrix4f mat, RegionMapState state, ScreenTransform st) {
        if (state.getSiegeArrows().isEmpty()) {
            return;
        }
        VertexConsumer solid = bufferSource.getBuffer(RenderType.entityTranslucent(WHITE_TEX));
        float halfW = 0.008F;
        for (RegionMapPayload.SiegeArrowData arrow : state.getSiegeArrows()) {
            float x0 = st.toX(arrow.sourceRegionX() * 8.0F + 4.0F);
            float y0 = st.toY(arrow.sourceRegionZ() * 8.0F + 4.0F);
            float x1 = st.toX(arrow.targetRegionX() * 8.0F + 4.0F);
            float y1 = st.toY(arrow.targetRegionZ() * 8.0F + 4.0F);
            if (!st.inside(x0, y0, 0.01F) && !st.inside(x1, y1, 0.01F)) {
                continue;
            }
            float dx = x1 - x0;
            float dy = y1 - y0;
            float len = Mth.sqrt(dx * dx + dy * dy);
            if (len < 0.005F) {
                continue;
            }
            float px = -dy / len * halfW;
            float py = dx / len * halfW;
            float mx = Mth.clamp(x0 + dx * 0.72F, SCREEN_MIN_X + 0.01F, SCREEN_MAX_X - 0.01F);
            float my = Mth.clamp(y0 + dy * 0.72F, SCREEN_MIN_Y + 0.01F, SCREEN_MAX_Y - 0.01F);
            float cx0 = Mth.clamp(x0, SCREEN_MIN_X + 0.01F, SCREEN_MAX_X - 0.01F);
            float cy0 = Mth.clamp(y0, SCREEN_MIN_Y + 0.01F, SCREEN_MAX_Y - 0.01F);

            emitVertex(solid, mat, cx0 + px, cy0 + py, ARROW_Z, 0.0F, 0.0F, 255, 70, 70, 210);
            emitVertex(solid, mat, cx0 - px, cy0 - py, ARROW_Z, 0.0F, 1.0F, 255, 70, 70, 210);
            emitVertex(solid, mat, mx - px, my - py, ARROW_Z, 1.0F, 1.0F, 255, 70, 70, 210);
            emitVertex(solid, mat, mx + px, my + py, ARROW_Z, 1.0F, 0.0F, 255, 70, 70, 210);
        }
    }

    private static void renderRegionMarkers(MultiBufferSource bufferSource, Matrix4f mat, RegionMapState state, ScreenTransform st) {
        if (state.getMarkers().isEmpty()) {
            return;
        }
        float halfSize = 0.032F;
        for (RegionMapPayload.RegionMarkerData marker : state.getMarkers()) {
            Faction owner = Faction.byId(marker.factionId());
            if (!owner.isAI()) {
                continue;
            }
            float sx = st.toX(marker.regionX() * 8.0F + 4.0F);
            float sy = st.toY(marker.regionZ() * 8.0F + 4.0F);
            if (!st.inside(sx, sy, halfSize)) {
                continue;
            }
            ResourceLocation tex = baseTexture(owner, BaseTier.byId(marker.baseTierId()), marker.hasArmy());
            emitFlatIcon(bufferSource.getBuffer(RenderType.entityTranslucent(tex)), mat, sx, sy, MARKER_Z, halfSize, 255, 255, 255, 240);
        }
    }

    private static void renderActiveWarMarkers(
            MultiBufferSource bufferSource,
            Matrix4f mat,
            RegionMapState state,
            ScreenTransform st,
            long gameTime,
            float partialTick
    ) {
        if (state.getActiveWars().isEmpty()) {
            return;
        }
        float pulse = 0.65F + 0.35F * Mth.sin((gameTime + partialTick) * 0.25F);
        float halfSize = 0.042F * (0.9F + 0.15F * pulse);
        int alpha = Math.clamp(Math.round(pulse * 255.0F), 95, 255);
        for (RegionMapPayload.ActiveWarData war : state.getActiveWars()) {
            float sx = st.toX(war.regionX() * 8.0F + 4.0F);
            float sy = st.toY(war.regionZ() * 8.0F + 4.0F);
            if (!st.inside(sx, sy, halfSize)) {
                continue;
            }
            ResourceLocation tex = war.isDefense() ? WAR_DEFENSE_TEX : WAR_ATTACK_TEX;
            emitFlatIcon(bufferSource.getBuffer(RenderType.entityTranslucent(tex)), mat, sx, sy, ICON_Z, halfSize, 255, 255, 255, alpha);
        }
    }

    private static void renderPlayerMarker(MultiBufferSource bufferSource, Matrix4f mat, RegionMapState state, ScreenTransform st) {
        Minecraft mc = Minecraft.getInstance();
        float chunkX = mc.player != null ? (float) (mc.player.getX() / 16.0D) : state.getPlayerChunkX() + 0.5F;
        float chunkZ = mc.player != null ? (float) (mc.player.getZ() / 16.0D) : state.getPlayerChunkZ() + 0.5F;
        float yaw = mc.player != null ? mc.player.getYRot() : state.getPlayerYawOnOpen();

        float sx = st.toX(chunkX);
        float sy = st.toY(chunkZ);
        if (!st.inside(sx, sy, 0.025F)) {
            return;
        }

        TextureAtlasSprite sprite = mc.getMapDecorationTextures().get(PLAYER_MAP_DECORATION);
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(sprite.atlasLocation()));
        float h = 0.028F;
        float rad = (yaw + 180.0F) * Mth.DEG_TO_RAD;
        float cos = Mth.cos(rad);
        float sin = Mth.sin(rad);

        float u0 = sprite.getU0();
        float v0 = sprite.getV0();
        float u1 = sprite.getU1();
        float v1 = sprite.getV1();

        // Unrotated sprite: top (v=0) is +h (North), left (u=0) is +h (West)
        emitVertex(consumer, mat, sx + (h * cos - h * sin), sy + (h * sin + h * cos), PLAYER_Z, u0, v0, 255, 255, 255, 255);
        emitVertex(consumer, mat, sx + (h * cos - -h * sin), sy + (h * sin + -h * cos), PLAYER_Z, u0, v1, 255, 255, 255, 255);
        emitVertex(consumer, mat, sx + (-h * cos - -h * sin), sy + (-h * sin + -h * cos), PLAYER_Z, u1, v1, 255, 255, 255, 255);
        emitVertex(consumer, mat, sx + (-h * cos - h * sin), sy + (-h * sin + h * cos), PLAYER_Z, u1, v0, 255, 255, 255, 255);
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
            float cx, float cy, float z, float halfSize,
            int r, int g, int b, int a
    ) {
        emitVertex(consumer, mat, cx + halfSize, cy + halfSize, z, 0.0F, 0.0F, r, g, b, a);
        emitVertex(consumer, mat, cx + halfSize, cy - halfSize, z, 0.0F, 1.0F, r, g, b, a);
        emitVertex(consumer, mat, cx - halfSize, cy - halfSize, z, 1.0F, 1.0F, r, g, b, a);
        emitVertex(consumer, mat, cx - halfSize, cy + halfSize, z, 1.0F, 0.0F, r, g, b, a);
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
                .setNormal(0.0F, 0.0F, -1.0F);
    }
}
