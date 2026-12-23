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
 * Client-side cache and circular {@link DynamicTexture} backing placed 2x2 Command Terminal screens.
 * Updates lazily only when a {@link MapViewType#COMMAND} snapshot arrives (zero idle per-frame cost).
 */
public final class ClientCommandMapCache {
    private static final long SYNC_RETRY_COOLDOWN_MS = 3000L;
    private static final int RESYNC_DISTANCE_CHUNKS = 16;

    @Nullable
    private static RegionMapState state;
    @Nullable
    private static DynamicTexture tableTexture;
    @Nullable
    private static ResourceLocation tableTextureLocation;
    private static boolean textureDirty = true;
    private static long lastSyncRequestMs = 0L;

    private ClientCommandMapCache() {
    }

    public static void updateFromPayload(RegionMapPayload payload) {
        if (payload == null || payload.viewType() != MapViewType.COMMAND) {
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
            PacketDistributor.sendToServer(new RequestRegionMapPayload(MapViewType.COMMAND, false));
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
        if (!textureDirty && tableTextureLocation != null && tableTexture != null
                && tableTexture.getPixels() != null && tableTexture.getPixels().getWidth() == texDim) {
            return tableTextureLocation;
        }
        if (tableTexture == null || tableTexture.getPixels() == null || tableTexture.getPixels().getWidth() != texDim) {
            closeTextureOnly();
            tableTexture = new DynamicTexture(texDim, texDim, false);
            tableTextureLocation = Minecraft.getInstance().getTextureManager()
                    .register("command_terminal_map_texture", tableTexture);
        }
        NativeImage image = tableTexture.getPixels();
        if (image != null) {
            // Unmasked so panning/zooming never clips against a baked vignette; the 24-segment disc geometry clips cleanly.
            MapTerrainTextureBuilder.renderTerrainToImage(image, state, false);
            tableTexture.upload();
        }
        textureDirty = false;
        return tableTextureLocation;
    }

    private static void closeTextureOnly() {
        if (tableTexture != null) {
            tableTexture.close();
            tableTexture = null;
        }
        tableTextureLocation = null;
    }

    public static void clear() {
        closeTextureOnly();
        state = null;
        textureDirty = true;
        lastSyncRequestMs = 0L;
    }
}
