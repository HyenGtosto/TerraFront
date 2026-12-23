package com.terrafront.ai.strategy;

import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import com.terrafront.spawn.EnemyEncounterSpawner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Computes per-subregion (64x64) geometric frontlines and border spawn positions
 * for Pillager invasion forces attacking a target region.
 *
 * Per unsettled subregion (sx, sz), exposed sides combine external attacking region borders
 * and orthogonally adjacent lost subregions:
 *   - 1 exposed side (Single Front): straight line parallel to the attacking border at the
 *     subregion midpoint (32).
 *   - 2 adjacent exposed sides (Flanked): 45-degree diagonal connecting the two 32-midpoints
 *     on the defending (non-attacked) sides so border spawns march into defending territory.
 *   - 2 opposite exposed sides: straight midline parallel to the attacking borders at midpoint (32).
 *   - 3 exposed sides (3-Flank): inverted 90-degree wedge scaled to 64x64 with apex at (32, 32)
 *     and base along the single remaining friendly side.
 *   - 4 exposed sides (Surrounded): converges onto the subregion midpoint (32, 32).
 */
public final class FrontlineShape {

    public enum BorderSide {
        NORTH, SOUTH, WEST, EAST
    }

    public record SubRegionExposure(boolean north, boolean south, boolean west, boolean east) {
        public int count() {
            return (north ? 1 : 0) + (south ? 1 : 0) + (west ? 1 : 0) + (east ? 1 : 0);
        }
    }

    private record SpawnSegment(
            boolean horizontal,
            int fixedCoord,
            int spanStart,
            int spanEnd,
            BorderSide spawnSide,
            int targetSx,
            int targetSz,
            boolean internal
    ) {}

    public static final int SUB_SIZE = SubRegionPos.SUBREGION_SIZE_BLOCKS;
    private static final int SUB_MAX_OFFSET = SUB_SIZE - 1;
    private static final int SUB_MID = SUB_SIZE / 2;
    private static final int SEGMENT_INSET = 3;
    private static final int GOAL_CLAMP_INSET = 4;

    private final int regionX;
    private final int regionZ;
    private final int minX;
    private final int minZ;
    private final int centerX;
    private final int centerZ;
    private final int lostMask;
    private final int defendedMask;
    private final boolean hasNorth;
    private final boolean hasSouth;
    private final boolean hasWest;
    private final boolean hasEast;
    private final List<BorderSide> attackingBorders;
    private final List<SpawnSegment> spawnSegments;
    private SpawnSegment lastPickedSegment;

    public FrontlineShape(int regionX, int regionZ, List<RegionData.SourcePos> sources) {
        this(regionX, regionZ, sources, 0, 0);
    }

    public FrontlineShape(int regionX, int regionZ, List<RegionData.SourcePos> sources, int lostMask, int defendedMask) {
        this.regionX = regionX;
        this.regionZ = regionZ;
        this.minX = regionX * RegionData.REGION_SIZE_BLOCKS;
        this.minZ = regionZ * RegionData.REGION_SIZE_BLOCKS;
        this.centerX = minX + RegionData.REGION_SIZE_BLOCKS / 2;
        this.centerZ = minZ + RegionData.REGION_SIZE_BLOCKS / 2;
        this.lostMask = lostMask & 0xF;
        this.defendedMask = (defendedMask & 0xF) & ~this.lostMask;

        boolean n = false;
        boolean s = false;
        boolean w = false;
        boolean e = false;

        if (sources != null && !sources.isEmpty()) {
            for (RegionData.SourcePos src : sources) {
                if (src.z() < regionZ) n = true;
                if (src.z() > regionZ) s = true;
                if (src.x() < regionX) w = true;
                if (src.x() > regionX) e = true;
            }
        }

        // Default fallback if no valid sources present: North attack
        if (!n && !s && !w && !e) {
            n = true;
        }

        this.hasNorth = n;
        this.hasSouth = s;
        this.hasWest = w;
        this.hasEast = e;

        List<BorderSide> borders = new ArrayList<>();
        if (n) borders.add(BorderSide.NORTH);
        if (s) borders.add(BorderSide.SOUTH);
        if (w) borders.add(BorderSide.WEST);
        if (e) borders.add(BorderSide.EAST);
        this.attackingBorders = borders;

        this.spawnSegments = buildSpawnSegments();
    }

    private boolean isLost(int sx, int sz) {
        return (lostMask & (1 << (sz * 2 + sx))) != 0;
    }

    private boolean isQuadrantUnsettled(int sx, int sz) {
        int bitMask = 1 << (sz * 2 + sx);
        return ((lostMask | defendedMask) & bitMask) == 0;
    }

    public SubRegionExposure getSubRegionExposure(int sx, int sz) {
        if (!isQuadrantUnsettled(sx, sz)) {
            return new SubRegionExposure(false, false, false, false);
        }
        boolean n = (sz == 0 && hasNorth) || (sz == 1 && isLost(sx, 0));
        boolean s = (sz == 1 && hasSouth) || (sz == 0 && isLost(sx, 1));
        boolean w = (sx == 0 && hasWest) || (sx == 1 && isLost(0, sz));
        boolean e = (sx == 1 && hasEast) || (sx == 0 && isLost(1, sz));
        return new SubRegionExposure(n, s, w, e);
    }

    private List<SpawnSegment> buildSpawnSegments() {
        List<SpawnSegment> list = new ArrayList<>();
        for (int sz = 0; sz <= 1; sz++) {
            for (int sx = 0; sx <= 1; sx++) {
                SubRegionExposure exp = getSubRegionExposure(sx, sz);
                if (exp.count() == 0) {
                    continue;
                }
                int sMinX = minX + sx * SUB_SIZE;
                int sMaxX = sMinX + SUB_MAX_OFFSET;
                int sMinZ = minZ + sz * SUB_SIZE;
                int sMaxZ = sMinZ + SUB_MAX_OFFSET;

                if (exp.north()) {
                    list.add(new SpawnSegment(true, sMinZ + SEGMENT_INSET,
                            sMinX + SEGMENT_INSET, sMaxX - SEGMENT_INSET,
                            BorderSide.NORTH, sx, sz, sz == 1));
                }
                if (exp.south()) {
                    list.add(new SpawnSegment(true, sMaxZ - SEGMENT_INSET,
                            sMinX + SEGMENT_INSET, sMaxX - SEGMENT_INSET,
                            BorderSide.SOUTH, sx, sz, sz == 0));
                }
                if (exp.west()) {
                    list.add(new SpawnSegment(false, sMinX + SEGMENT_INSET,
                            sMinZ + SEGMENT_INSET, sMaxZ - SEGMENT_INSET,
                            BorderSide.WEST, sx, sz, sx == 1));
                }
                if (exp.east()) {
                    list.add(new SpawnSegment(false, sMaxX - SEGMENT_INSET,
                            sMinZ + SEGMENT_INSET, sMaxZ - SEGMENT_INSET,
                            BorderSide.EAST, sx, sz, sx == 0));
                }
            }
        }
        return list;
    }

    /**
     * Pure-math calculation of the frontline goal coordinates {@code {targetX, targetZ}} inside
     * subregion {@code (sx, sz)} for a squad spawned along {@code spawnSide} at {@code (spawnX, spawnZ)}.
     * Always clamped strictly inside {@code [sMin + 4 .. sMax - 4]} of {@code (sx, sz)}.
     */
    public int[] computeSubRegionFrontlineCoords(int sx, int sz, BorderSide spawnSide, int spawnX, int spawnZ) {
        int sMinX = minX + sx * SUB_SIZE;
        int sMaxX = sMinX + SUB_MAX_OFFSET;
        int sMidX = sMinX + SUB_MID;
        int sMinZ = minZ + sz * SUB_SIZE;
        int sMaxZ = sMinZ + SUB_MAX_OFFSET;
        int sMidZ = sMinZ + SUB_MID;

        SubRegionExposure exp = getSubRegionExposure(sx, sz);
        int count = exp.count();
        int targetX = sMidX;
        int targetZ = sMidZ;

        if (count == 1) {
            if (exp.north() || exp.south()) {
                targetX = spawnX;
                targetZ = sMidZ;
            } else {
                targetX = sMidX;
                targetZ = spawnZ;
            }
        } else if (count == 2) {
            if (exp.north() && exp.south()) {
                targetX = spawnX;
                targetZ = sMidZ;
            } else if (exp.west() && exp.east()) {
                targetX = sMidX;
                targetZ = spawnZ;
            } else if (exp.north() && exp.west()) {
                // Defending SE corner: diagonal (32, 63) <-> (63, 32)
                double t = (spawnSide == BorderSide.NORTH)
                        ? clamp01((spawnX - sMinX) / (double) SUB_MAX_OFFSET)
                        : clamp01((spawnZ - sMinZ) / (double) SUB_MAX_OFFSET);
                int u = (spawnSide == BorderSide.NORTH)
                        ? SUB_MID + (int) Math.round(t * 31.0D)
                        : SUB_MAX_OFFSET - (int) Math.round(t * 31.0D);
                int v = (spawnSide == BorderSide.NORTH)
                        ? SUB_MAX_OFFSET - (int) Math.round(t * 31.0D)
                        : SUB_MID + (int) Math.round(t * 31.0D);
                targetX = sMinX + u;
                targetZ = sMinZ + v;
            } else if (exp.north() && exp.east()) {
                // Defending SW corner: diagonal (0, 32) <-> (32, 63)
                double t = (spawnSide == BorderSide.NORTH)
                        ? clamp01((spawnX - sMinX) / (double) SUB_MAX_OFFSET)
                        : clamp01((spawnZ - sMinZ) / (double) SUB_MAX_OFFSET);
                int u = (int) Math.round(t * SUB_MID);
                int v = SUB_MID + (int) Math.round(t * 31.0D);
                targetX = sMinX + u;
                targetZ = sMinZ + v;
            } else if (exp.south() && exp.west()) {
                // Defending NE corner: diagonal (32, 0) <-> (63, 32)
                double t = (spawnSide == BorderSide.SOUTH)
                        ? clamp01((spawnX - sMinX) / (double) SUB_MAX_OFFSET)
                        : clamp01((spawnZ - sMinZ) / (double) SUB_MAX_OFFSET);
                int u = SUB_MID + (int) Math.round(t * 31.0D);
                int v = (int) Math.round(t * SUB_MID);
                targetX = sMinX + u;
                targetZ = sMinZ + v;
            } else if (exp.south() && exp.east()) {
                // Defending NW corner: diagonal (0, 32) <-> (32, 0)
                double t = (spawnSide == BorderSide.SOUTH)
                        ? clamp01((spawnX - sMinX) / (double) SUB_MAX_OFFSET)
                        : clamp01((spawnZ - sMinZ) / (double) SUB_MAX_OFFSET);
                int u = (spawnSide == BorderSide.SOUTH)
                        ? (int) Math.round(t * SUB_MID)
                        : SUB_MID - (int) Math.round(t * SUB_MID);
                int v = (spawnSide == BorderSide.SOUTH)
                        ? SUB_MID - (int) Math.round(t * SUB_MID)
                        : (int) Math.round(t * SUB_MID);
                targetX = sMinX + u;
                targetZ = sMinZ + v;
            }
        } else if (count == 3) {
            if (!exp.south()) {
                // Friendly South edge: legs (32, 32) <-> (0, 63) and (32, 32) <-> (63, 63)
                if (spawnSide == BorderSide.NORTH) {
                    int u = Math.clamp(spawnX - sMinX, 0, SUB_MAX_OFFSET);
                    int v = (u <= SUB_MID) ? (SUB_MAX_OFFSET - u) : u;
                    targetX = sMinX + u;
                    targetZ = sMinZ + Math.max(SUB_MID, v);
                } else if (spawnSide == BorderSide.WEST) {
                    int v = Math.clamp(spawnZ - sMinZ, 0, SUB_MAX_OFFSET);
                    if (v <= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int u = Math.max(16, SUB_MAX_OFFSET - v);
                        targetX = sMinX + u;
                        targetZ = sMinZ + (SUB_MAX_OFFSET - u);
                    }
                } else {
                    int v = Math.clamp(spawnZ - sMinZ, 0, SUB_MAX_OFFSET);
                    if (v <= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int u = Math.min(47, v);
                        targetX = sMinX + u;
                        targetZ = sMinZ + u;
                    }
                }
            } else if (!exp.north()) {
                // Friendly North edge: legs (32, 32) <-> (0, 0) and (32, 32) <-> (63, 0)
                if (spawnSide == BorderSide.SOUTH) {
                    int u = Math.clamp(spawnX - sMinX, 0, SUB_MAX_OFFSET);
                    int v = (u <= SUB_MID) ? u : (SUB_MAX_OFFSET - u);
                    targetX = sMinX + u;
                    targetZ = sMinZ + Math.min(SUB_MID, v);
                } else if (spawnSide == BorderSide.WEST) {
                    int v = Math.clamp(spawnZ - sMinZ, 0, SUB_MAX_OFFSET);
                    if (v >= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int u = Math.max(16, v);
                        targetX = sMinX + u;
                        targetZ = sMinZ + u;
                    }
                } else {
                    int v = Math.clamp(spawnZ - sMinZ, 0, SUB_MAX_OFFSET);
                    if (v >= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int u = Math.min(47, SUB_MAX_OFFSET - v);
                        targetX = sMinX + u;
                        targetZ = sMinZ + (SUB_MAX_OFFSET - u);
                    }
                }
            } else if (!exp.east()) {
                // Friendly East edge: legs (32, 32) <-> (63, 0) and (32, 32) <-> (63, 63)
                if (spawnSide == BorderSide.WEST) {
                    int v = Math.clamp(spawnZ - sMinZ, 0, SUB_MAX_OFFSET);
                    int u = (v <= SUB_MID) ? (SUB_MAX_OFFSET - v) : v;
                    targetX = sMinX + Math.max(SUB_MID, u);
                    targetZ = sMinZ + v;
                } else if (spawnSide == BorderSide.NORTH) {
                    int u = Math.clamp(spawnX - sMinX, 0, SUB_MAX_OFFSET);
                    if (u <= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int v = Math.max(16, SUB_MAX_OFFSET - u);
                        targetX = sMinX + (SUB_MAX_OFFSET - v);
                        targetZ = sMinZ + v;
                    }
                } else {
                    int u = Math.clamp(spawnX - sMinX, 0, SUB_MAX_OFFSET);
                    if (u <= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int v = Math.min(47, u);
                        targetX = sMinX + v;
                        targetZ = sMinZ + v;
                    }
                }
            } else {
                // Friendly West edge: legs (32, 32) <-> (0, 0) and (32, 32) <-> (0, 63)
                if (spawnSide == BorderSide.EAST) {
                    int v = Math.clamp(spawnZ - sMinZ, 0, SUB_MAX_OFFSET);
                    int u = (v <= SUB_MID) ? v : (SUB_MAX_OFFSET - v);
                    targetX = sMinX + Math.min(SUB_MID, u);
                    targetZ = sMinZ + v;
                } else if (spawnSide == BorderSide.NORTH) {
                    int u = Math.clamp(spawnX - sMinX, 0, SUB_MAX_OFFSET);
                    if (u >= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int v = Math.max(16, u);
                        targetX = sMinX + v;
                        targetZ = sMinZ + v;
                    }
                } else {
                    int u = Math.clamp(spawnX - sMinX, 0, SUB_MAX_OFFSET);
                    if (u >= SUB_MID) {
                        targetX = sMidX;
                        targetZ = sMidZ;
                    } else {
                        int v = Math.min(47, SUB_MAX_OFFSET - u);
                        targetX = sMinX + (SUB_MAX_OFFSET - v);
                        targetZ = sMinZ + v;
                    }
                }
            }
        }

        targetX = Math.clamp(targetX, sMinX + GOAL_CLAMP_INSET, sMaxX - GOAL_CLAMP_INSET);
        targetZ = Math.clamp(targetZ, sMinZ + GOAL_CLAMP_INSET, sMaxZ - GOAL_CLAMP_INSET);
        return new int[]{targetX, targetZ};
    }

    /**
     * Calculates the frontline destination for a squad spawned at (spawnX, spawnZ),
     * strictly clamped within its target subregion.
     */
    public BlockPos calculateFrontlineDestination(int spawnX, int spawnZ, ServerLevel level) {
        int sx;
        int sz;
        BorderSide spawnSide;
        if (lastPickedSegment != null) {
            sx = lastPickedSegment.targetSx();
            sz = lastPickedSegment.targetSz();
            spawnSide = lastPickedSegment.spawnSide();
        } else {
            sx = (spawnX >= centerX) ? 1 : 0;
            sz = (spawnZ >= centerZ) ? 1 : 0;
            spawnSide = inferSpawnSide(sx, sz, spawnX, spawnZ);
        }

        int sMinX = minX + sx * SUB_SIZE;
        int sMaxX = sMinX + SUB_MAX_OFFSET;
        int sMinZ = minZ + sz * SUB_SIZE;
        int sMaxZ = sMinZ + SUB_MAX_OFFSET;
        int clampMinX = sMinX + GOAL_CLAMP_INSET;
        int clampMaxX = sMaxX - GOAL_CLAMP_INSET;
        int clampMinZ = sMinZ + GOAL_CLAMP_INSET;
        int clampMaxZ = sMaxZ - GOAL_CLAMP_INSET;

        int[] coords = computeSubRegionFrontlineCoords(sx, sz, spawnSide, spawnX, spawnZ);
        int targetX = coords[0];
        int targetZ = coords[1];

        int dryY = EnemyEncounterSpawner.findDryLandSurfaceY(level, targetX, targetZ);
        if (dryY != Integer.MIN_VALUE) {
            return new BlockPos(targetX, dryY, targetZ);
        }

        for (int r = 1; r <= 5; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int tx = Math.clamp(targetX + dx, clampMinX, clampMaxX);
                    int tz = Math.clamp(targetZ + dz, clampMinZ, clampMaxZ);
                    int dy = EnemyEncounterSpawner.findDryLandSurfaceY(level, tx, tz);
                    if (dy != Integer.MIN_VALUE) {
                        return new BlockPos(tx, dy, tz);
                    }
                }
            }
        }

        int sMidX = sMinX + SUB_MID;
        int sMidZ = sMinZ + SUB_MID;
        int dryMidY = EnemyEncounterSpawner.findDryLandSurfaceY(level, sMidX, sMidZ);
        return new BlockPos(sMidX, dryMidY != Integer.MIN_VALUE ? dryMidY : 64, sMidZ);
    }

    private BorderSide inferSpawnSide(int sx, int sz, int spawnX, int spawnZ) {
        int sMinX = minX + sx * SUB_SIZE;
        int sMaxX = sMinX + SUB_MAX_OFFSET;
        int sMinZ = minZ + sz * SUB_SIZE;
        int sMaxZ = sMinZ + SUB_MAX_OFFSET;

        int dN = Math.abs(spawnZ - sMinZ);
        int dS = Math.abs(sMaxZ - spawnZ);
        int dW = Math.abs(spawnX - sMinX);
        int dE = Math.abs(sMaxX - spawnX);
        int min = Math.min(Math.min(dN, dS), Math.min(dW, dE));
        if (min == dN) return BorderSide.NORTH;
        if (min == dS) return BorderSide.SOUTH;
        if (min == dW) return BorderSide.WEST;
        return BorderSide.EAST;
    }

    private static double clamp01(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    public boolean hasSpawnSegmentsForSubRegion(int sx, int sz) {
        for (SpawnSegment seg : spawnSegments) {
            if (seg.targetSx() == sx && seg.targetSz() == sz) {
                return true;
            }
        }
        return false;
    }

    /**
     * Picks a random valid dry-land spawn position on one of the active frontline spawn segments.
     */
    public BlockPos getRandomBorderSpawnPos(ServerLevel level, RandomSource random) {
        return pickFromSegments(spawnSegments, level, random);
    }

    /**
     * Picks a random valid dry-land spawn position on an exposed border segment targeting subregion {@code (sx, sz)}.
     */
    public BlockPos getRandomBorderSpawnPosForSubRegion(int sx, int sz, ServerLevel level, RandomSource random) {
        List<SpawnSegment> filtered = new ArrayList<>();
        for (SpawnSegment seg : spawnSegments) {
            if (seg.targetSx() == sx && seg.targetSz() == sz) {
                filtered.add(seg);
            }
        }
        return pickFromSegments(filtered, level, random);
    }

    private BlockPos pickFromSegments(List<SpawnSegment> candidates, ServerLevel level, RandomSource random) {
        if (candidates.isEmpty()) {
            return null;
        }
        for (int attempt = 0; attempt < 24; attempt++) {
            SpawnSegment seg = candidates.get(random.nextInt(candidates.size()));
            int span = Math.max(1, seg.spanEnd() - seg.spanStart() + 1);
            int coordAlong = seg.spanStart() + random.nextInt(span);
            int candX = seg.horizontal() ? coordAlong : seg.fixedCoord();
            int candZ = seg.horizontal() ? seg.fixedCoord() : coordAlong;

            int spawnY = EnemyEncounterSpawner.findDryLandSurfaceY(level, candX, candZ);
            if (spawnY != Integer.MIN_VALUE) {
                this.lastPickedSegment = seg;
                return new BlockPos(candX, spawnY, candZ);
            }
        }
        return null;
    }

    public int getLastPickedSubX() {
        return lastPickedSegment != null ? lastPickedSegment.targetSx() : 0;
    }

    public int getLastPickedSubZ() {
        return lastPickedSegment != null ? lastPickedSegment.targetSz() : 0;
    }

    public int getSpawnSegmentCount() {
        return spawnSegments.size();
    }

    public int getSpawnSegmentCountForSubRegion(int sx, int sz) {
        int count = 0;
        for (SpawnSegment seg : spawnSegments) {
            if (seg.targetSx() == sx && seg.targetSz() == sz) {
                count++;
            }
        }
        return count;
    }

    public int regionX() { return regionX; }
    public int regionZ() { return regionZ; }
    public int centerX() { return centerX; }
    public int centerZ() { return centerZ; }
    public List<BorderSide> attackingBorders() { return attackingBorders; }
}
