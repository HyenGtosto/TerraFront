package com.terrafront.region.army;

import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;
import java.util.Random;

/**
 * Deterministic semi-random pad resolver for reserving and placing modular army tents,
 * facing-pair sites, training yards, and mortar pits across a 128x128 region without
 * overlapping or floating.
 */
public final class ArmySiteLayoutResolver {

    private static final int REGION_SIZE = RegionData.REGION_SIZE_BLOCKS; // 128
    private static final int SUB_SIZE = 64;
    private static final int BORDER_MARGIN = 4;
    private static final int PAD_SEPARATION = 4;
    private static final int MAX_SLOPE_VARIANCE = 2;
    private static final int FALLBACK_SLOPE_VARIANCE = 4;
    private static final int SAMPLES_PER_SUBREGION = 56;
    private static final int SAMPLES_FALLBACK_REGION = 112;
    private static final int SAMPLES_ADJACENT = 64;

    private static final Rotation[] ROTATIONS = Rotation.values();

    public record PadCandidate(
            BlockPos minCorner,
            int groundY,
            Rotation rotation,
            int footX,
            int footZ
    ) {
        public BoundingBox toBoundingBox(int sizeY) {
            return new BoundingBox(
                    minCorner.getX(), minCorner.getY(), minCorner.getZ(),
                    minCorner.getX() + footX - 1, minCorner.getY() + sizeY - 1, minCorner.getZ() + footZ - 1
            );
        }
    }

    public record FacingPairCandidate(
            PadCandidate padA,
            PadCandidate padB,
            BoundingBox combinedBounds
    ) {
    }

    private ArmySiteLayoutResolver() {
    }

    public static long computeEncampmentSeed(long worldSeed, long parentHqKey, int rx, int rz) {
        return splitMix64(worldSeed ^ parentHqKey ^ (rx * 73856093L) ^ (rz * 19349663L) ^ 0xD1B54A32D192ED03L);
    }

    /**
     * Returns a subregion index packed as {subX, subZ} in [0..1].
     */
    public static int[] pickClusterSubregion(Random rng) {
        int idx = rng.nextInt(4);
        return new int[] { idx % 2, idx / 2 };
    }

    /**
     * Finds a facing pair of equal-sized tents (doorways at local +Z) separated by {@code laneWidth}.
     * Falls back to two nearby dry pads with opposite rotations if no single flat compound fits.
     */
    public static FacingPairCandidate findFacingPairPad(
            ServerLevel level,
            int rx,
            int rz,
            int preferredSubX,
            int preferredSubZ,
            int sizeX,
            int sizeY,
            int sizeZ,
            int laneWidth,
            List<BoundingBox> existingPads,
            Random rng
    ) {
        if (level == null || sizeX <= 0 || sizeZ <= 0 || laneWidth < 2) {
            return null;
        }
        int baseX = rx * REGION_SIZE;
        int baseZ = rz * REGION_SIZE;

        if (preferredSubX >= 0 && preferredSubX <= 1 && preferredSubZ >= 0 && preferredSubZ <= 1) {
            int subMinX = baseX + preferredSubX * SUB_SIZE + BORDER_MARGIN;
            int subMaxX = baseX + (preferredSubX + 1) * SUB_SIZE - BORDER_MARGIN;
            int subMinZ = baseZ + preferredSubZ * SUB_SIZE + BORDER_MARGIN;
            int subMaxZ = baseZ + (preferredSubZ + 1) * SUB_SIZE - BORDER_MARGIN;
            FacingPairCandidate preferred = searchPairBox(
                    level, subMinX, subMinZ, subMaxX, subMaxZ,
                    sizeX, sizeY, sizeZ, laneWidth, existingPads, rng, SAMPLES_PER_SUBREGION, MAX_SLOPE_VARIANCE);
            if (preferred != null) {
                return preferred;
            }
        }

        FacingPairCandidate tight = searchPairBox(
                level,
                baseX + BORDER_MARGIN, baseZ + BORDER_MARGIN,
                baseX + REGION_SIZE - BORDER_MARGIN, baseZ + REGION_SIZE - BORDER_MARGIN,
                sizeX, sizeY, sizeZ, laneWidth, existingPads, rng, SAMPLES_FALLBACK_REGION, MAX_SLOPE_VARIANCE);
        if (tight != null) {
            return tight;
        }

        FacingPairCandidate relaxed = searchPairBox(
                level,
                baseX + BORDER_MARGIN, baseZ + BORDER_MARGIN,
                baseX + REGION_SIZE - BORDER_MARGIN, baseZ + REGION_SIZE - BORDER_MARGIN,
                sizeX, sizeY, sizeZ, laneWidth, existingPads, rng, SAMPLES_FALLBACK_REGION, FALLBACK_SLOPE_VARIANCE);
        if (relaxed != null) {
            return relaxed;
        }

        // Last-resort fallback: pick two nearby dry pads with opposite rotations.
        PadCandidate padA = findDryPad(level, rx, rz, preferredSubX, preferredSubZ, sizeX, sizeZ, existingPads, rng);
        if (padA == null) {
            return null;
        }
        BoundingBox boxA = padA.toBoundingBox(sizeY);
        PadCandidate padB = findAdjacentPad(level, rx, rz, boxA, sizeX, sizeZ, 4, 14, existingPads, rng);
        if (padB == null) {
            return new FacingPairCandidate(padA, null, boxA);
        }
        Rotation opp = padA.rotation().getRotated(Rotation.CLOCKWISE_180);
        int footXB = (opp == Rotation.CLOCKWISE_90 || opp == Rotation.COUNTERCLOCKWISE_90) ? sizeZ : sizeX;
        int footZB = (opp == Rotation.CLOCKWISE_90 || opp == Rotation.COUNTERCLOCKWISE_90) ? sizeX : sizeZ;
        PadCandidate oppPadB = new PadCandidate(padB.minCorner(), padB.groundY(), opp, footXB, footZB);
        BoundingBox boxB = oppPadB.toBoundingBox(sizeY);
        return new FacingPairCandidate(padA, oppPadB, BoundingBox.encapsulatingBoxes(List.of(boxA, boxB)).orElse(boxA));
    }

    /**
     * Finds a dry, flat pad {@code minDist..maxDist} blocks beside {@code anchorBox} (used for training yards).
     */
    public static PadCandidate findAdjacentPad(
            ServerLevel level,
            int rx,
            int rz,
            BoundingBox anchorBox,
            int sizeX,
            int sizeZ,
            int minDist,
            int maxDist,
            List<BoundingBox> existingPads,
            Random rng
    ) {
        if (level == null || anchorBox == null || sizeX <= 0 || sizeZ <= 0) {
            return null;
        }
        int baseX = rx * REGION_SIZE;
        int baseZ = rz * REGION_SIZE;
        int regMinX = baseX + BORDER_MARGIN;
        int regMinZ = baseZ + BORDER_MARGIN;
        int regMaxX = baseX + REGION_SIZE - BORDER_MARGIN;
        int regMaxZ = baseZ + REGION_SIZE - BORDER_MARGIN;

        PadCandidate best = null;
        int bestVariance = Integer.MAX_VALUE;
        for (int i = 0; i < SAMPLES_ADJACENT; i++) {
            Rotation rot = ROTATIONS[rng.nextInt(ROTATIONS.length)];
            int footX = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? sizeZ : sizeX;
            int footZ = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? sizeX : sizeZ;
            int side = rng.nextInt(4);
            int dist = minDist + rng.nextInt(Math.max(1, maxDist - minDist + 1));
            int x;
            int z;
            switch (side) {
                case 0 -> { // East
                    x = anchorBox.maxX() + dist;
                    z = anchorBox.minZ() + rng.nextInt(Math.max(1, anchorBox.getZSpan())) - footZ / 2;
                }
                case 1 -> { // West
                    x = anchorBox.minX() - dist - footX;
                    z = anchorBox.minZ() + rng.nextInt(Math.max(1, anchorBox.getZSpan())) - footZ / 2;
                }
                case 2 -> { // South
                    x = anchorBox.minX() + rng.nextInt(Math.max(1, anchorBox.getXSpan())) - footX / 2;
                    z = anchorBox.maxZ() + dist;
                }
                default -> { // North
                    x = anchorBox.minX() + rng.nextInt(Math.max(1, anchorBox.getXSpan())) - footX / 2;
                    z = anchorBox.minZ() - dist - footZ;
                }
            }
            if (x < regMinX || z < regMinZ || (x + footX - 1) > regMaxX || (z + footZ - 1) > regMaxZ) {
                continue;
            }
            if (!areCornersLoaded(level, x, z, x + footX - 1, z + footZ - 1)) {
                continue;
            }
            BoundingBox candidateBox = new BoundingBox(x, level.getMinBuildHeight(), z, x + footX - 1, level.getMaxBuildHeight(), z + footZ - 1);
            if (overlapsAny(candidateBox, existingPads, 2)) {
                continue;
            }
            int[] stats = evaluateFlatness(level, x, z, footX, footZ);
            if (stats == null) {
                continue;
            }
            if (stats[1] <= FALLBACK_SLOPE_VARIANCE && stats[1] < bestVariance) {
                bestVariance = stats[1];
                best = new PadCandidate(new BlockPos(x, stats[0] - 1, z), stats[0], rot, footX, footZ);
                if (bestVariance == 0) {
                    return best;
                }
            }
        }
        return best;
    }

    /**
     * Finds a dry, reasonably flat pad for a structure footprint inside the preferred subregion
     * first, falling back to the full 128x128 region if the preferred quadrant is unsuitable.
     */
    public static PadCandidate findDryPad(
            ServerLevel level,
            int rx,
            int rz,
            int preferredSubX,
            int preferredSubZ,
            int sizeX,
            int sizeZ,
            List<BoundingBox> existingPads,
            Random rng
    ) {
        if (level == null || sizeX <= 0 || sizeZ <= 0) {
            return null;
        }
        int baseX = rx * REGION_SIZE;
        int baseZ = rz * REGION_SIZE;

        if (preferredSubX >= 0 && preferredSubX <= 1 && preferredSubZ >= 0 && preferredSubZ <= 1) {
            int subMinX = baseX + preferredSubX * SUB_SIZE + BORDER_MARGIN;
            int subMaxX = baseX + (preferredSubX + 1) * SUB_SIZE - BORDER_MARGIN;
            int subMinZ = baseZ + preferredSubZ * SUB_SIZE + BORDER_MARGIN;
            int subMaxZ = baseZ + (preferredSubZ + 1) * SUB_SIZE - BORDER_MARGIN;
            PadCandidate preferred = searchBox(
                    level, subMinX, subMinZ, subMaxX, subMaxZ, sizeX, sizeZ, existingPads, rng, SAMPLES_PER_SUBREGION, MAX_SLOPE_VARIANCE);
            if (preferred != null) {
                return preferred;
            }
        }

        PadCandidate tight = searchBox(
                level,
                baseX + BORDER_MARGIN, baseZ + BORDER_MARGIN,
                baseX + REGION_SIZE - BORDER_MARGIN, baseZ + REGION_SIZE - BORDER_MARGIN,
                sizeX, sizeZ, existingPads, rng, SAMPLES_FALLBACK_REGION, MAX_SLOPE_VARIANCE);
        if (tight != null) {
            return tight;
        }

        return searchBox(
                level,
                baseX + BORDER_MARGIN, baseZ + BORDER_MARGIN,
                baseX + REGION_SIZE - BORDER_MARGIN, baseZ + REGION_SIZE - BORDER_MARGIN,
                sizeX, sizeZ, existingPads, rng, SAMPLES_FALLBACK_REGION, FALLBACK_SLOPE_VARIANCE);
    }

    private static FacingPairCandidate searchPairBox(
            ServerLevel level,
            int minX, int minZ,
            int maxX, int maxZ,
            int sizeX, int sizeY, int sizeZ,
            int laneWidth,
            List<BoundingBox> existingPads,
            Random rng,
            int attempts,
            int maxVariance
    ) {
        FacingPairCandidate best = null;
        int bestScore = Integer.MAX_VALUE;

        for (int i = 0; i < attempts; i++) {
            boolean northSouthLane = rng.nextBoolean();
            int footX = northSouthLane ? sizeX : sizeZ;
            int footZ = northSouthLane ? sizeZ : sizeX;
            int totalX = northSouthLane ? footX : (footX * 2 + laneWidth);
            int totalZ = northSouthLane ? (footZ * 2 + laneWidth) : footZ;

            int rangeX = (maxX - totalX) - minX;
            int rangeZ = (maxZ - totalZ) - minZ;
            if (rangeX <= 0 || rangeZ <= 0) {
                continue;
            }

            int x = minX + rng.nextInt(rangeX + 1);
            int z = minZ + rng.nextInt(rangeZ + 1);
            if (!areCornersLoaded(level, x, z, x + totalX - 1, z + totalZ - 1)) {
                continue;
            }

            BoundingBox checkBox = new BoundingBox(x, level.getMinBuildHeight(), z, x + totalX - 1, level.getMaxBuildHeight(), z + totalZ - 1);
            if (overlapsAny(checkBox, existingPads, PAD_SEPARATION)) {
                continue;
            }

            int ax;
            int az;
            int bx;
            int bz;
            Rotation rotA;
            Rotation rotB;
            if (northSouthLane) {
                // Building A (North) faces South (+Z); Building B (South) faces North (-Z)
                ax = x;
                az = z;
                rotA = Rotation.NONE;
                bx = x;
                bz = z + footZ + laneWidth;
                rotB = Rotation.CLOCKWISE_180;
            } else {
                // Building A (East) faces West (-X); Building B (West) faces East (+X)
                bx = x;
                bz = z;
                rotB = Rotation.COUNTERCLOCKWISE_90;
                ax = x + footX + laneWidth;
                az = z;
                rotA = Rotation.CLOCKWISE_90;
            }

            int[] statsA = evaluateFlatness(level, ax, az, footX, footZ);
            if (statsA == null || statsA[1] > maxVariance) {
                continue;
            }
            int[] statsB = evaluateFlatness(level, bx, bz, footX, footZ);
            if (statsB == null || statsB[1] > maxVariance) {
                continue;
            }
            int heightDiff = Math.abs(statsA[0] - statsB[0]);
            if (heightDiff > maxVariance + 1) {
                continue;
            }

            int score = statsA[1] + statsB[1] + heightDiff;
            if (score < bestScore) {
                bestScore = score;
                PadCandidate padA = new PadCandidate(new BlockPos(ax, statsA[0] - 1, az), statsA[0], rotA, footX, footZ);
                PadCandidate padB = new PadCandidate(new BlockPos(bx, statsB[0] - 1, bz), statsB[0], rotB, footX, footZ);
                BoundingBox boxA = padA.toBoundingBox(sizeY);
                BoundingBox boxB = padB.toBoundingBox(sizeY);
                BoundingBox combined = BoundingBox.encapsulatingBoxes(List.of(boxA, boxB)).orElse(boxA);
                best = new FacingPairCandidate(padA, padB, combined);
                if (score == 0) {
                    return best;
                }
            }
        }
        return best;
    }

    private static PadCandidate searchBox(
            ServerLevel level,
            int minX, int minZ,
            int maxX, int maxZ,
            int sizeX, int sizeZ,
            List<BoundingBox> existingPads,
            Random rng,
            int attempts,
            int maxVariance
    ) {
        PadCandidate best = null;
        int bestVariance = Integer.MAX_VALUE;

        for (int i = 0; i < attempts; i++) {
            Rotation rot = ROTATIONS[rng.nextInt(ROTATIONS.length)];
            int footX = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? sizeZ : sizeX;
            int footZ = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? sizeX : sizeZ;

            int rangeX = (maxX - footX) - minX;
            int rangeZ = (maxZ - footZ) - minZ;
            if (rangeX <= 0 || rangeZ <= 0) {
                continue;
            }

            int x = minX + rng.nextInt(rangeX + 1);
            int z = minZ + rng.nextInt(rangeZ + 1);

            if (!areCornersLoaded(level, x, z, x + footX - 1, z + footZ - 1)) {
                continue;
            }

            BoundingBox candidateBox = new BoundingBox(x, level.getMinBuildHeight(), z, x + footX - 1, level.getMaxBuildHeight(), z + footZ - 1);
            if (overlapsAny(candidateBox, existingPads, PAD_SEPARATION)) {
                continue;
            }

            int[] stats = evaluateFlatness(level, x, z, footX, footZ);
            if (stats == null) {
                continue;
            }
            int medianY = stats[0];
            int variance = stats[1];
            if (variance <= maxVariance && variance < bestVariance) {
                bestVariance = variance;
                best = new PadCandidate(new BlockPos(x, medianY - 1, z), medianY, rot, footX, footZ);
                if (variance == 0) {
                    return best;
                }
            }
        }

        return best;
    }

    private static boolean areCornersLoaded(ServerLevel level, int x1, int z1, int x2, int z2) {
        return level.hasChunk(x1 >> 4, z1 >> 4)
                && level.hasChunk(x2 >> 4, z1 >> 4)
                && level.hasChunk(x1 >> 4, z2 >> 4)
                && level.hasChunk(x2 >> 4, z2 >> 4);
    }

    private static boolean overlapsAny(BoundingBox candidate, List<BoundingBox> existingPads, int padding) {
        if (existingPads == null || existingPads.isEmpty()) {
            return false;
        }
        int cMinX = candidate.minX() - padding;
        int cMinZ = candidate.minZ() - padding;
        int cMaxX = candidate.maxX() + padding;
        int cMaxZ = candidate.maxZ() + padding;
        for (BoundingBox box : existingPads) {
            if (box == null) continue;
            if (cMinX <= box.maxX() && cMaxX >= box.minX()
                    && cMinZ <= box.maxZ() && cMaxZ >= box.minZ()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Evaluates a 9-point grid over the footprint using bare-terrain surface checks.
     * @return {medianStandY, maxMinusMin} or null if any point hits water, ice, powder snow, or unloaded chunk.
     */
    private static int[] evaluateFlatness(ServerLevel level, int x, int z, int footX, int footZ) {
        int[] samples = new int[9];
        int idx = 0;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;

        for (int ix = 0; ix < 3; ix++) {
            int sx = x + ((footX - 1) * ix) / 2;
            for (int iz = 0; iz < 3; iz++) {
                int sz = z + ((footZ - 1) * iz) / 2;
                int surfaceY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, sx, sz);
                if (surfaceY == Integer.MIN_VALUE) {
                    return null;
                }
                samples[idx++] = surfaceY;
                if (surfaceY < minY) minY = surfaceY;
                if (surfaceY > maxY) maxY = surfaceY;
            }
        }

        java.util.Arrays.sort(samples);
        return new int[] { samples[4], maxY - minY };
    }

    private static long splitMix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
