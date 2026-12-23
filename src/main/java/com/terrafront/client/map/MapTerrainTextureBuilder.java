package com.terrafront.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import com.terrafront.client.faction.FactionClientState;
import com.terrafront.network.RegionMapPayload;
import com.terrafront.region.Faction;
import com.terrafront.region.terrain.RegionBiomeCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Manages dynamic NativeImage terrain texture generation at full 4x4 quart resolution
 * (16 texels per chunk), smooth bilinear sub-chunk hillshading relief, shoreline rims,
 * faction/province border tinting, siege highlighting, and tile blitting for the strategic map.
 */
public final class MapTerrainTextureBuilder {
    public static final int TEXELS_PER_CHUNK = 4;

    private static DynamicTexture mapTexture;
    private static ResourceLocation mapTextureLocation;
    private boolean textureNeedsUpdate = true;

    public void markTextureDirty() {
        this.textureNeedsUpdate = true;
    }

    public static boolean isChunkSieged(RegionMapState state, int chunkX, int chunkZ) {
        if (!state.hasChunkAt(chunkX, chunkZ)) return false;
        if (state.getSelectedRegion() != null) {
            SelectedRegion sel = state.getSelectedRegion();
            int rx = Math.floorDiv(chunkX, 8);
            int rz = Math.floorDiv(chunkZ, 8);
            if (sel.regionX() == rx && sel.regionZ() == rz) {
                if (!sel.underSiege()) {
                    return false;
                }
                int subX = Math.floorMod(chunkX, 8) >= 4 ? 1 : 0;
                int subZ = Math.floorMod(chunkZ, 8) >= 4 ? 1 : 0;
                int bit = subZ * 2 + subX;
                return (state.isChunkUnderSiege(chunkX, chunkZ) || state.isSubRegionConfirmed(rx, rz, bit))
                        && ((sel.conqueredMask() | sel.lostMask()) & (1 << bit)) == 0;
            }
        }
        return state.isChunkUnderSiege(chunkX, chunkZ);
    }

    public void renderChunks(GuiGraphics graphics, MapViewport viewport, RegionMapState state, RegionMapCamera camera) {
        if (textureNeedsUpdate || mapTextureLocation == null) {
            updateDynamicTexture(state);
        }

        int diameter = state.mapChunkDiameter();
        int texDim = diameter * TEXELS_PER_CHUNK;
        double visibleChunks = viewport.mapSize() / camera.getChunkTileSize();

        double srcXTexels = (camera.getViewCenterX() - state.getOriginChunkX() - visibleChunks / 2.0D) * TEXELS_PER_CHUNK;
        double srcYTexels = (camera.getViewCenterZ() - state.getOriginChunkZ() - visibleChunks / 2.0D) * TEXELS_PER_CHUNK;
        double visibleTexels = visibleChunks * TEXELS_PER_CHUNK;
        double texelSize = camera.getChunkTileSize() / TEXELS_PER_CHUNK;

        float uOffset = (float) Math.floor(srcXTexels);
        float vOffset = (float) Math.floor(srcYTexels);

        double subPixelX = srcXTexels - uOffset;
        double subPixelY = srcYTexels - vOffset;

        int srcW = (int) Math.ceil(visibleTexels + subPixelX);
        int srcH = (int) Math.ceil(visibleTexels + subPixelY);

        int destX = (int) Math.round(viewport.mapLeft() - subPixelX * texelSize);
        int destY = (int) Math.round(viewport.mapTop() - subPixelY * texelSize);
        int destW = (int) Math.round(srcW * texelSize);
        int destH = (int) Math.round(srcH * texelSize);

        graphics.blit(mapTextureLocation,
                destX, destY,
                destW, destH,
                uOffset, vOffset,
                srcW, srcH,
                texDim, texDim);
    }

    private void updateDynamicTexture(RegionMapState state) {
        int diameter = state.mapChunkDiameter();
        int texDim = diameter * TEXELS_PER_CHUNK;
        if (texDim <= 0) {
            textureNeedsUpdate = false;
            return;
        }
        if (mapTexture == null || mapTexture.getPixels() == null || mapTexture.getPixels().getWidth() != texDim) {
            closeTexture();
            mapTexture = new DynamicTexture(texDim, texDim, false);
            mapTextureLocation = Minecraft.getInstance().getTextureManager().register("region_map_texture", mapTexture);
        }

        NativeImage image = mapTexture.getPixels();
        if (image != null) {
            renderTerrainToImage(image, state, false);
            mapTexture.upload();
        }
        textureNeedsUpdate = false;
    }

    /**
     * Renders full quart-resolution terrain, hillshading, shoreline rims, faction/province borders,
     * and siege overlays into {@code image}. When {@code circularMask} is true, pixels outside the
     * table display radius are transparent with a crisp dark bezel rim.
     */
    public static void renderTerrainToImage(NativeImage image, RegionMapState state, boolean circularMask) {
        if (image == null || state == null) {
            return;
        }
        int diameter = state.mapChunkDiameter();
        int texDim = diameter * TEXELS_PER_CHUNK;
        if (texDim <= 0) {
            return;
        }
        int originCX = state.getOriginChunkX();
        int originCZ = state.getOriginChunkZ();
        int stride = diameter + 2;
        float[] elevGrid = new float[stride * stride];
        for (int gz = 0; gz < stride; gz++) {
            int chunkZ = originCZ + gz - 1;
            int row = gz * stride;
            for (int gx = 0; gx < stride; gx++) {
                int elev = state.getChunkElevation(originCX + gx - 1, chunkZ);
                elevGrid[row + gx] = elev > 0 ? elev : -1.0f;
            }
        }

        boolean playerInFaction = FactionClientState.get().isInFaction();
        int playerFactionColor = playerInFaction ? FactionClientState.get().getColor() : 0;
        float halfDim = texDim * 0.5f;

        for (int cz = 0; cz < diameter; cz++) {
            int chunkZ = originCZ + cz;
            int rz = Math.floorDiv(chunkZ, 8);
            int localCZ = Math.floorMod(chunkZ, 8);
            int qzBase = localCZ << 2;

            for (int cx = 0; cx < diameter; cx++) {
                int chunkX = originCX + cx;
                int txBase = cx << 2;
                int tzBase = cz << 2;

                if (!state.hasChunkAt(chunkX, chunkZ)) {
                    fillChunkTexels(image, txBase, tzBase, circularMask ? 0x00000000 : 0xFF000000);
                    continue;
                }
                if (!state.isChunkVisited(chunkX, chunkZ)) {
                    fillChunkTexelsMasked(image, txBase, tzBase, 0xFF181A1D, circularMask, halfDim, texDim);
                    continue;
                }

                int rx = Math.floorDiv(chunkX, 8);
                int localCX = Math.floorMod(chunkX, 8);
                int qxBase = localCX << 2;
                RegionMapPayload.RegionTerrainPacketData tile = state.getRegionTerrainTile(rx, rz);

                int chunkFactionId = state.getChunkFactionId(chunkX, chunkZ);
                long chunkClusterId = state.getChunkClusterId(chunkX, chunkZ);
                boolean isClaimed = chunkFactionId != Faction.UNCLAIMED.id();
                boolean isSemiOwned = isClaimed
                        && chunkFactionId == Faction.HUMANITY.id()
                        && state.getChunkClaimStageId(chunkX, chunkZ) == com.terrafront.claim.ClaimStage.SEMI_OWNED.id();

                int fr = 0;
                int fg = 0;
                int fb = 0;
                boolean borderN = false;
                boolean borderS = false;
                boolean borderW = false;
                boolean borderE = false;
                boolean clusterBorderN = false;
                boolean clusterBorderS = false;
                boolean clusterBorderW = false;
                boolean clusterBorderE = false;

                if (isClaimed) {
                    Faction faction = Faction.byId(chunkFactionId);
                    int fColor = (faction == Faction.HUMANITY && playerInFaction) ? playerFactionColor : faction.color();
                    fr = (fColor >> 16) & 0xFF;
                    fg = (fColor >> 8) & 0xFF;
                    fb = fColor & 0xFF;

                    borderN = !state.isChunkVisited(chunkX, chunkZ - 1) || state.getChunkFactionId(chunkX, chunkZ - 1) != chunkFactionId;
                    borderS = !state.isChunkVisited(chunkX, chunkZ + 1) || state.getChunkFactionId(chunkX, chunkZ + 1) != chunkFactionId;
                    borderW = !state.isChunkVisited(chunkX - 1, chunkZ) || state.getChunkFactionId(chunkX - 1, chunkZ) != chunkFactionId;
                    borderE = !state.isChunkVisited(chunkX + 1, chunkZ) || state.getChunkFactionId(chunkX + 1, chunkZ) != chunkFactionId;

                    if (chunkFactionId != Faction.HUMANITY.id()) {
                        clusterBorderN = !borderN && state.hasChunkAt(chunkX, chunkZ - 1) && state.getChunkClusterId(chunkX, chunkZ - 1) != chunkClusterId;
                        clusterBorderS = !borderS && state.hasChunkAt(chunkX, chunkZ + 1) && state.getChunkClusterId(chunkX, chunkZ + 1) != chunkClusterId;
                        clusterBorderW = !borderW && state.hasChunkAt(chunkX - 1, chunkZ) && state.getChunkClusterId(chunkX - 1, chunkZ) != chunkClusterId;
                        clusterBorderE = !borderE && state.hasChunkAt(chunkX + 1, chunkZ) && state.getChunkClusterId(chunkX + 1, chunkZ) != chunkClusterId;
                    }
                }

                boolean isSiege = isChunkSieged(state, chunkX, chunkZ);
                boolean siegeBorderN = isSiege && !isChunkSieged(state, chunkX, chunkZ - 1);
                boolean siegeBorderS = isSiege && !isChunkSieged(state, chunkX, chunkZ + 1);
                boolean siegeBorderW = isSiege && !isChunkSieged(state, chunkX - 1, chunkZ);
                boolean siegeBorderE = isSiege && !isChunkSieged(state, chunkX + 1, chunkZ);

                float hCenter = elevGrid[(cz + 1) * stride + (cx + 1)];

                for (int subQZ = 0; subQZ < TEXELS_PER_CHUNK; subQZ++) {
                    int localQZ = qzBase | subQZ;
                    int worldQZ = (chunkZ << 2) | subQZ;
                    int py = tzBase | subQZ;
                    for (int subQX = 0; subQX < TEXELS_PER_CHUNK; subQX++) {
                        int px = txBase | subQX;
                        if (circularMask) {
                            float dx = (px + 0.5f - halfDim) / texDim;
                            float dy = (py + 0.5f - halfDim) / texDim;
                            float rSq = dx * dx + dy * dy;
                            if (rSq > 0.495f * 0.495f) {
                                image.setPixelRGBA(px, py, 0x00000000);
                                continue;
                            }
                            if (rSq > 0.475f * 0.475f) {
                                image.setPixelRGBA(px, py, 0xFF1F2A33);
                                continue;
                            }
                        }

                        int localQX = qxBase | subQX;
                        int worldQX = (chunkX << 2) | subQX;

                        int entry = state.getQuartPaletteEntry(tile, localQX, localQZ);
                        int br = (entry >> 16) & 0xFF;
                        int bg = (entry >> 8) & 0xFF;
                        int bb = entry & 0xFF;
                        boolean isWater = (entry & RegionBiomeCache.WATER_COLOR_FLAG) != 0;

                        int nEntry = getNeighborQuartEntry(state, tile, localQX, localQZ - 1, worldQX, worldQZ - 1);
                        int sEntry = getNeighborQuartEntry(state, tile, localQX, localQZ + 1, worldQX, worldQZ + 1);
                        int wEntry = getNeighborQuartEntry(state, tile, localQX - 1, localQZ, worldQX - 1, worldQZ);
                        int eEntry = getNeighborQuartEntry(state, tile, localQX + 1, localQZ, worldQX + 1, worldQZ);
                        if (isWater) {
                            if (isVisitedLand(nEntry) || isVisitedLand(sEntry) || isVisitedLand(wEntry) || isVisitedLand(eEntry)) {
                                br = Math.min(255, br + 10);
                                bg = Math.min(255, bg + 10);
                                bb = Math.min(255, bb + 10);
                            }
                        } else {
                            if (isVisitedWater(nEntry) || isVisitedWater(sEntry) || isVisitedWater(wEntry) || isVisitedWater(eEntry)) {
                                br = Math.max(0, br - 8);
                                bg = Math.max(0, bg - 8);
                                bb = Math.max(0, bb - 8);
                            }
                        }

                        if (isClaimed) {
                            if (isSemiOwned) {
                                boolean hatchStripe = ((px + py) & 3) < 2;
                                if (hatchStripe) {
                                    br = (br * 2 + fr) / 3;
                                    bg = (bg * 2 + fg) / 3;
                                    bb = (bb * 2 + fb) / 3;
                                }
                            } else {
                                br = (br + fr) / 2;
                                bg = (bg + fg) / 2;
                                bb = (bb + fb) / 2;
                            }

                            boolean isTexelBorder = (borderN && subQZ <= 1)
                                    || (borderS && subQZ >= 2)
                                    || (borderW && subQX <= 1)
                                    || (borderE && subQX >= 2);
                            boolean isTexelClusterBorder = !isTexelBorder && (
                                       (clusterBorderN && subQZ == 0)
                                    || (clusterBorderS && subQZ == 3)
                                    || (clusterBorderW && subQX == 0)
                                    || (clusterBorderE && subQX == 3));

                            if (isTexelBorder) {
                                if (isSemiOwned) {
                                    if (((px + py) & 3) < 2) {
                                        br = (br + fr) / 2;
                                        bg = (bg + fg) / 2;
                                        bb = (bb + fb) / 2;
                                    }
                                } else {
                                    br = (br + fr * 2) / 3;
                                    bg = (bg + fg * 2) / 3;
                                    bb = (bb + fb * 2) / 3;
                                }
                            } else if (isTexelClusterBorder) {
                                br /= 3;
                                bg /= 3;
                                bb /= 3;
                            }
                        }

                        if (isSiege) {
                            br = Math.min(255, br + 80);
                            bg /= 2;
                            bb /= 2;

                            boolean isTexelSiegeBorder = (siegeBorderN && subQZ <= 1)
                                    || (siegeBorderS && subQZ >= 2)
                                    || (siegeBorderW && subQX <= 1)
                                    || (siegeBorderE && subQX >= 2);
                            if (isTexelSiegeBorder) {
                                br = (br + 255 * 2) / 3;
                                bg = (bg + 34 * 2) / 3;
                                bb = (bb + 34 * 2) / 3;
                            }
                        }

                        if (hCenter > 0.0f) {
                            float pCx = cx + (subQX + 0.5f) / 4.0f;
                            float pCz = cz + (subQZ + 0.5f) / 4.0f;
                            float hE = evalBilinearElev(elevGrid, stride, pCx + 0.25f, pCz, hCenter);
                            float hW = evalBilinearElev(elevGrid, stride, pCx - 0.25f, pCz, hCenter);
                            float hS = evalBilinearElev(elevGrid, stride, pCx, pCz + 0.25f, hCenter);
                            float hN = evalBilinearElev(elevGrid, stride, pCx, pCz - 0.25f, hCenter);

                            int relief = Math.clamp(Math.round((-(hE - hW) - (hS - hN)) * 3.0f), -24, 24);
                            br = Math.clamp(br + relief, 0, 255);
                            bg = Math.clamp(bg + relief, 0, 255);
                            bb = Math.clamp(bb + relief, 0, 255);
                        }

                        int colorABGR = 0xFF000000 | (bb << 16) | (bg << 8) | br;
                        image.setPixelRGBA(px, py, colorABGR);
                    }
                }
            }
        }
    }

    private static void fillChunkTexelsMasked(NativeImage image, int txBase, int tzBase, int colorABGR, boolean circularMask, float halfDim, int texDim) {
        if (!circularMask) {
            fillChunkTexels(image, txBase, tzBase, colorABGR);
            return;
        }
        for (int dz = 0; dz < TEXELS_PER_CHUNK; dz++) {
            int py = tzBase | dz;
            for (int dx = 0; dx < TEXELS_PER_CHUNK; dx++) {
                int px = txBase | dx;
                float rdx = (px + 0.5f - halfDim) / texDim;
                float rdy = (py + 0.5f - halfDim) / texDim;
                float rSq = rdx * rdx + rdy * rdy;
                if (rSq > 0.495f * 0.495f) {
                    image.setPixelRGBA(px, py, 0x00000000);
                } else if (rSq > 0.475f * 0.475f) {
                    image.setPixelRGBA(px, py, 0xFF1F2A33);
                } else {
                    image.setPixelRGBA(px, py, colorABGR);
                }
            }
        }
    }

    private static void fillChunkTexels(NativeImage image, int txBase, int tzBase, int colorABGR) {
        for (int dz = 0; dz < TEXELS_PER_CHUNK; dz++) {
            for (int dx = 0; dx < TEXELS_PER_CHUNK; dx++) {
                image.setPixelRGBA(txBase | dx, tzBase | dz, colorABGR);
            }
        }
    }

    private static int getNeighborQuartEntry(
            RegionMapState state,
            RegionMapPayload.RegionTerrainPacketData localTile,
            int nLocalQX, int nLocalQZ,
            int worldQX, int worldQZ
    ) {
        if (nLocalQX >= 0 && nLocalQX < 32 && nLocalQZ >= 0 && nLocalQZ < 32) {
            return state.getQuartPaletteEntry(localTile, nLocalQX, nLocalQZ);
        }
        return state.getQuartPaletteEntryWorld(worldQX, worldQZ);
    }

    private static boolean isVisitedLand(int entry) {
        return entry != -1 && (entry & RegionBiomeCache.WATER_COLOR_FLAG) == 0;
    }

    private static boolean isVisitedWater(int entry) {
        return entry != -1 && (entry & RegionBiomeCache.WATER_COLOR_FLAG) != 0;
    }

    private static float evalBilinearElev(float[] elevGrid, int stride, float sampleCX, float sampleCZ, float fallbackH) {
        float u = sampleCX + 0.5f;
        float v = sampleCZ + 0.5f;
        int x0 = Math.clamp((int) Math.floor(u), 0, stride - 2);
        int z0 = Math.clamp((int) Math.floor(v), 0, stride - 2);
        float tx = Math.clamp(u - x0, 0.0f, 1.0f);
        float tz = Math.clamp(v - z0, 0.0f, 1.0f);

        int idx = z0 * stride + x0;
        float h00 = elevGrid[idx];
        float h10 = elevGrid[idx + 1];
        float h01 = elevGrid[idx + stride];
        float h11 = elevGrid[idx + stride + 1];

        if (h00 < 0.0f) h00 = fallbackH;
        if (h10 < 0.0f) h10 = fallbackH;
        if (h01 < 0.0f) h01 = fallbackH;
        if (h11 < 0.0f) h11 = fallbackH;

        float h0 = h00 + (h10 - h00) * tx;
        float h1 = h01 + (h11 - h01) * tx;
        return h0 + (h1 - h0) * tz;
    }

    public static void closeTexture() {
        if (mapTexture != null) {
            mapTexture.close();
            mapTexture = null;
        }
        mapTextureLocation = null;
    }
}
