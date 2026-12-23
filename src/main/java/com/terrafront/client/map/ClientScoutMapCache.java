package com.terrafront.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import com.terrafront.map.MapViewType;
import com.terrafront.network.RegionMapPayload;
import com.terrafront.network.RequestRegionMapPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side cache and square {@link DynamicTexture} backing the live screen of the 3D handheld
 * {@link com.terrafront.item.MapTerminalItem}. Updates lazily only when a {@link MapViewType#SCOUT}
 * snapshot arrives (zero idle per-frame cost).
 */
public final class ClientScoutMapCache {
    private static final long SYNC_RETRY_COOLDOWN_MS = 2500L;
    private static final int RESYNC_DISTANCE_CHUNKS = 4;

    @Nullable
    private static RegionMapState state;
    @Nullable
    private static DynamicTexture screenTexture;
    @Nullable
    private static ResourceLocation screenTextureLocation;
    private static boolean textureDirty = true;
    private static long lastSyncRequestMs = 0L;

    private ClientScoutMapCache() {
    }

    public static void updateFromPayload(RegionMapPayload payload) {
        if (payload == null || payload.viewType() != MapViewType.SCOUT) {
            return;
        }
        if (state == null) {
            state = new RegionMapState(payload);
        } else {
            state.updateMapData(payload);
        }
        textureDirty = true;
    }

    @Nullable
    public static RegionMapState getState() {
        return state;
    }

    public static void requestBackgroundSyncIfNeeded(int playerChunkX, int playerChunkZ) {
        if (state != null) {
            int cachedCenterX = state.getOriginChunkX() + state.mapChunkDiameter() / 2;
            int cachedCenterZ = state.getOriginChunkZ() + state.mapChunkDiameter() / 2;
            if (Math.abs(playerChunkX - cachedCenterX) <= RESYNC_DISTANCE_CHUNKS
                    && Math.abs(playerChunkZ - cachedCenterZ) <= RESYNC_DISTANCE_CHUNKS) {
                return;
            }
        }
        long now = System.currentTimeMillis();
        if (now - lastSyncRequestMs < SYNC_RETRY_COOLDOWN_MS) {
            return;
        }
        lastSyncRequestMs = now;
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new RequestRegionMapPayload(MapViewType.SCOUT, false));
        }
    }

    @Nullable
    public static ResourceLocation getOrUploadTexture() {
        if (state == null || !state.hasIntel()) {
            return null;
        }
        int diameter = state.mapChunkDiameter();
        int texDim = diameter * MapTerrainTextureBuilder.TEXELS_PER_CHUNK;
        if (texDim <= 0) {
            return null;
        }
        if (!textureDirty && screenTextureLocation != null && screenTexture != null
                && screenTexture.getPixels() != null && screenTexture.getPixels().getWidth() == texDim) {
            return screenTextureLocation;
        }
        if (screenTexture == null || screenTexture.getPixels() == null || screenTexture.getPixels().getWidth() != texDim) {
            closeTextureOnly();
            screenTexture = new DynamicTexture(texDim, texDim, false);
            screenTextureLocation = Minecraft.getInstance().getTextureManager()
                    .register("scout_terminal_map_texture", screenTexture);
        }
        NativeImage image = screenTexture.getPixels();
        if (image != null) {
            MapTerrainTextureBuilder.renderTerrainToImage(image, state, false);
            screenTexture.upload();
        }
        textureDirty = false;
        return screenTextureLocation;
    }

    private static void closeTextureOnly() {
        if (screenTexture != null) {
            screenTexture.close();
            screenTexture = null;
        }
        screenTextureLocation = null;
    }

    public static void clear() {
        closeTextureOnly();
        state = null;
        textureDirty = true;
        lastSyncRequestMs = 0L;
    }
}
