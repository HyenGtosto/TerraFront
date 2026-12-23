package com.terrafront.mission.site.anchor;

import com.terrafront.mission.site.water.SubregionWaterMap;

import com.terrafront.mission.WeightedMissionSelector;
import com.terrafront.region.SubRegionPos;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * Pure deterministic hydrographic & mixed land-water anchor solver for River missions.
 * Reads only immutable {@link SubregionWaterMap} grids (never touches live world / chunk loaders),
 * locks uniform water elevation components, ignores UNKNOWN unloaded apron cells in BFS/perimeter,
 * and scores bordered vs open-lake candidates cleanly.
 */
public final class WaterSiteAnchorResolver {

    private static final int SUB = SubRegionPos.SUBREGION_SIZE_BLOCKS;

    public record HullFootprintSpec(
            int length,
            int width,
            int height,
            int draftDepth,
            boolean[][] hullMask
    ) {
        public static HullFootprintSpec compactSkiff() {
            int len = 8, wid = 5;
            int[] hw = { 0, 1, 2, 2, 2, 2, 2, 1 };
            return new HullFootprintSpec(len, wid, 3, 1, buildTaperedMask(len, wid, 2, hw));
        }

        public static HullFootprintSpec fishingVessel() {
            int len = 17, wid = 7;
            int[] hw = { 0, 1, 2, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 2 };
            return new HullFootprintSpec(len, wid, 10, 2, buildTaperedMask(len, wid, 3, hw));
        }

        public static HullFootprintSpec cargoBarge() {
            int len = 25, wid = 11;
            int[] hw = {
                    0, 0, 0, 0, 1, 2, 3, 4,
                    5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5,
                    4, 4, 3, 3, 0
            };
            return new HullFootprintSpec(len, wid, 18, 2, buildTaperedMask(len, wid, 5, hw));
        }

        private static boolean[][] buildTaperedMask(int len, int wid, int centerZ, int[] hw) {
            boolean[][] mask = new boolean[len][wid];
            for (int x = 0; x < len; x++) {
                int z0 = Math.max(0, centerZ - hw[x]);
                int z1 = Math.min(wid - 1, centerZ + hw[x]);
                for (int z = z0; z <= z1; z++) {
                    mask[x][z] = true;
                }
            }
            return mask;
        }
    }

    public record BargePlacement(
            BlockPos minCorner,
            Rotation rotation,
            int waterY,
            int tier,
            int score,
            List<int[]> auxOffsets
    ) {
        public BargePlacement {
            auxOffsets = (auxOffsets == null) ? List.of() : List.copyOf(auxOffsets);
        }
    }

    public record ShipyardPlacement(
            BlockPos minCorner,
            Rotation rotation,
            int waterY,
            boolean shoreMode,
            boolean supplyBoatFree,
            BoundingBox dryLandBox,
            int score
    ) {}

    public record DamPlacement(
            BlockPos minCorner,
            Rotation rotation,
            int waterY,
            int middleCount,
            BoundingBox dryLandBox,
            int score
    ) {}

    private record RotatedOffset(int lx, int lz, boolean edgeCell, byte endZone) {}

    private record EvalResult(int tier, int score, int compId, int waterY) {}

    private WaterSiteAnchorResolver() {
    }

    /**
     * Resolves an optimal floating placement inside [1..62]x[1..62] across all 4 rotations
     * and 3 progressive relaxation tiers on any contiguous uniform-elevation water component.
     */
    public static Optional<BargePlacement> resolveBargePlacement(
            SubregionWaterMap map,
            long siteSeed,
            HullFootprintSpec spec,
            int auxLen,
            int auxWid,
            int auxGap
    ) {
        int defaultMaxAux = (auxLen > 0 && auxWid > 0) ? 2 : 0;
        return resolveBargePlacement(map, siteSeed, spec, auxLen, auxWid, auxGap, defaultMaxAux, 10);
    }

    /**
     * Resolves an optimal river-aligned floating placement plus up to {@code maxAuxCount}
     * randomly positioned, non-overlapping escort boats within {@code maxAuxDist} blocks.
     */
    public static Optional<BargePlacement> resolveBargePlacement(
            SubregionWaterMap map,
            long siteSeed,
            HullFootprintSpec spec,
            int auxLen,
            int auxWid,
            int auxGap,
            int maxAuxCount,
            int maxAuxDist
    ) {
        if (map == null || spec == null) return Optional.empty();

        Map<Integer, Integer> compPreferAxis = computeComponentPreferAxis(map);

        Rotation[] rotations = Rotation.values();
        int bestTier = Integer.MAX_VALUE;
        int bestScore = Integer.MIN_VALUE;
        long bestTieHash = Long.MIN_VALUE;
        EvalResult bestEval = null;
        Rotation bestRot = null;
        int bestMinLX = 0;
        int bestMinLZ = 0;

        for (Rotation rot : rotations) {
            int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? spec.width() : spec.length();
            int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? spec.length() : spec.width();

            int maxMinX = (SUB - 1) - rotW;
            int maxMinZ = (SUB - 1) - rotD;
            if (maxMinX < 1 || maxMinZ < 1) {
                continue;
            }

            boolean rotAlongX = (rot == Rotation.NONE || rot == Rotation.CLOCKWISE_180);
            List<RotatedOffset> hullOffsets = buildRotatedHullOffsets(spec, rot);
            List<RotatedOffset> perimOffsets = buildRotatedPerimeterOffsets(spec, rot);
            List<int[]> refinedSeeds = new ArrayList<>();

            // Coarse pass (step 2)
            for (int minLX = 1; minLX <= maxMinX; minLX += 2) {
                for (int minLZ = 1; minLZ <= maxMinZ; minLZ += 2) {
                    EvalResult eval = evaluateHullCandidate(
                            map, spec, minLX, minLZ, rotW, rotD, rotAlongX, compPreferAxis, hullOffsets, perimOffsets);
                    if (eval == null) continue;
                    if (eval.tier < bestTier || (eval.tier == bestTier && eval.score >= bestScore - 150)) {
                        refinedSeeds.add(new int[] { minLX, minLZ });
                    }
                    long tie = WeightedMissionSelector.mix64(siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rot.ordinal() * 31L));
                    if (isBetter(eval.tier, eval.score, tie, bestTier, bestScore, bestTieHash)) {
                        bestTier = eval.tier;
                        bestScore = eval.score;
                        bestTieHash = tie;
                        bestEval = eval;
                        bestRot = rot;
                        bestMinLX = minLX;
                        bestMinLZ = minLZ;
                    }
                }
            }

            // Local step-1 refinement around promising seeds
            for (int[] seedPos : refinedSeeds) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        int minLX = seedPos[0] + dx;
                        int minLZ = seedPos[1] + dz;
                        if (minLX < 1 || minLX > maxMinX || minLZ < 1 || minLZ > maxMinZ) continue;
                        EvalResult eval = evaluateHullCandidate(
                                map, spec, minLX, minLZ, rotW, rotD, rotAlongX, compPreferAxis, hullOffsets, perimOffsets);
                        if (eval == null) continue;
                        long tie = WeightedMissionSelector.mix64(siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rot.ordinal() * 31L));
                        if (isBetter(eval.tier, eval.score, tie, bestTier, bestScore, bestTieHash)) {
                            bestTier = eval.tier;
                            bestScore = eval.score;
                            bestTieHash = tie;
                            bestEval = eval;
                            bestRot = rot;
                            bestMinLX = minLX;
                            bestMinLZ = minLZ;
                        }
                    }
                }
            }
        }

        if (bestEval == null || bestRot == null) {
            return resolveForcedBargePlacement(
                    map, siteSeed, spec, compPreferAxis,
                    auxLen, auxWid, auxGap, maxAuxCount, maxAuxDist);
        }
        return Optional.of(buildBargeResult(
                map, spec, bestRot, bestEval, bestMinLX, bestMinLZ,
                auxLen, auxWid, auxGap, maxAuxCount, maxAuxDist, siteSeed));
    }

    private static Optional<BargePlacement> resolveForcedBargePlacement(
            SubregionWaterMap map,
            long siteSeed,
            HullFootprintSpec spec,
            Map<Integer, Integer> compPreferAxis,
            int auxLen,
            int auxWid,
            int auxGap,
            int maxAuxCount,
            int maxAuxDist
    ) {
        int domComp = map.dominantCompId();
        int domWaterY = (domComp >= 0) ? map.compWaterY(domComp) : map.canonicalWaterY();

        for (boolean allowBlocked : new boolean[] { false, true }) {
            int bestScore = Integer.MIN_VALUE;
            long bestTie = Long.MIN_VALUE;
            EvalResult bestEval = null;
            Rotation bestRot = null;
            int bestMinLX = 0;
            int bestMinLZ = 0;

            for (Rotation rot : Rotation.values()) {
                int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? spec.width() : spec.length();
                int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? spec.length() : spec.width();
                int maxMinX = (SUB - 1) - rotW;
                int maxMinZ = (SUB - 1) - rotD;
                if (maxMinX < 1 || maxMinZ < 1) continue;

                boolean rotAlongX = (rot == Rotation.NONE || rot == Rotation.CLOCKWISE_180);
                List<RotatedOffset> hullOffsets = buildRotatedHullOffsets(spec, rot);
                List<RotatedOffset> perimOffsets = buildRotatedPerimeterOffsets(spec, rot);
                int seedX = 0, seedZ = 0, seedScore = Integer.MIN_VALUE;
                long seedTie = Long.MIN_VALUE;

                for (int minLX = 1; minLX <= maxMinX; minLX += 2) {
                    for (int minLZ = 1; minLZ <= maxMinZ; minLZ += 2) {
                        EvalResult eval = evaluateForcedHullCandidate(
                                map, domComp, domWaterY, rotW, rotD, minLX, minLZ, rotAlongX,
                                compPreferAxis, hullOffsets, perimOffsets, allowBlocked);
                        if (eval == null) continue;
                        long tie = WeightedMissionSelector.mix64(
                                siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rot.ordinal() * 31L));
                        if (eval.score > seedScore || (eval.score == seedScore && tie > seedTie)) {
                            seedScore = eval.score;
                            seedTie = tie;
                            seedX = minLX;
                            seedZ = minLZ;
                        }
                    }
                }
                if (seedScore == Integer.MIN_VALUE) continue;

                for (int dx = -2; dx <= 2; dx++) {
                    int minLX = seedX + dx;
                    if (minLX < 1 || minLX > maxMinX) continue;
                    for (int dz = -2; dz <= 2; dz++) {
                        int minLZ = seedZ + dz;
                        if (minLZ < 1 || minLZ > maxMinZ) continue;
                        EvalResult eval = evaluateForcedHullCandidate(
                                map, domComp, domWaterY, rotW, rotD, minLX, minLZ, rotAlongX,
                                compPreferAxis, hullOffsets, perimOffsets, allowBlocked);
                        if (eval == null) continue;
                        long tie = WeightedMissionSelector.mix64(
                                siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rot.ordinal() * 31L));
                        if (eval.score > bestScore || (eval.score == bestScore && tie > bestTie)) {
                            bestScore = eval.score;
                            bestTie = tie;
                            bestEval = eval;
                            bestRot = rot;
                            bestMinLX = minLX;
                            bestMinLZ = minLZ;
                        }
                    }
                }
            }

            if (bestEval != null && bestRot != null) {
                return Optional.of(buildBargeResult(
                        map, spec, bestRot, bestEval, bestMinLX, bestMinLZ,
                        auxLen, auxWid, auxGap, maxAuxCount, maxAuxDist, siteSeed));
            }
        }
        return Optional.empty();
    }

    private static EvalResult evaluateForcedHullCandidate(
            SubregionWaterMap map,
            int domComp,
            int domWaterY,
            int rotW,
            int rotD,
            int minLX,
            int minLZ,
            boolean rotAlongX,
            Map<Integer, Integer> compPreferAxis,
            List<RotatedOffset> hullOffsets,
            List<RotatedOffset> perimOffsets,
            boolean allowBlocked
    ) {
        int waterCells = 0;
        int otherCompWater = 0;
        int blockedCount = 0;
        int dryOverHeight = 0;

        for (RotatedOffset off : hullOffsets) {
            int lx = minLX + off.lx;
            int lz = minLZ + off.lz;
            if (!map.inCore(lx, lz)) return null;
            SubregionWaterMap.CellType ct = map.cellType(lx, lz);
            if (ct == SubregionWaterMap.CellType.UNKNOWN) return null;
            if (ct == SubregionWaterMap.CellType.BLOCKED) {
                if (!allowBlocked) return null;
                blockedCount++;
                continue;
            }
            if (ct == SubregionWaterMap.CellType.WATER) {
                int cid = map.compId(lx, lz);
                if (domComp < 0 || cid == domComp) {
                    waterCells++;
                } else {
                    otherCompWater++;
                }
            } else {
                dryOverHeight += Math.max(1, map.surfaceY(lx, lz) - domWaterY);
            }
        }

        int perimWater = 0;
        for (RotatedOffset pOff : perimOffsets) {
            int px = minLX + pOff.lx;
            int pz = minLZ + pOff.lz;
            if (map.cellType(px, pz) == SubregionWaterMap.CellType.WATER
                    && (domComp < 0 || map.compId(px, pz) == domComp)) {
                perimWater++;
            }
        }

        int preferAxis = (domComp >= 0) ? compPreferAxis.getOrDefault(domComp, 0) : 0;
        int alignBonus = ((preferAxis == 1 && rotAlongX) || (preferAxis == 2 && !rotAlongX)) ? 250 : 0;
        int distCenter = Math.abs((minLX + rotW / 2) - 32) + Math.abs((minLZ + rotD / 2) - 32);
        int centerNorm = Math.clamp(100 - (distCenter * 100) / 48, 0, 100);

        int score = waterCells * 100 + perimWater * 10 + alignBonus + centerNorm
                - dryOverHeight * 25 - otherCompWater * 15 - blockedCount * 100_000;
        return new EvalResult(4, score, Math.max(0, domComp), domWaterY);
    }

    /**
     * Computes each shore-bounded water component's dominant longitudinal axis:
     * 1 = East-West (X), 2 = North-South (Z), 0 = isotropic / open lake.
     */
    private static Map<Integer, Integer> computeComponentPreferAxis(SubregionWaterMap map) {
        Map<Integer, long[]> stats = new HashMap<>(); // [count, sumX, sumZ, sumXX, sumZZ]
        for (int lx = 0; lx < SUB; lx++) {
            for (int lz = 0; lz < SUB; lz++) {
                if (map.cellType(lx, lz) != SubregionWaterMap.CellType.WATER) continue;
                int cid = map.compId(lx, lz);
                if (cid < 0) continue;
                long[] s = stats.computeIfAbsent(cid, k -> new long[5]);
                s[0]++;
                s[1] += lx;
                s[2] += lz;
                s[3] += (long) lx * lx;
                s[4] += (long) lz * lz;
            }
        }
        Map<Integer, Integer> pref = new HashMap<>();
        for (Map.Entry<Integer, long[]> e : stats.entrySet()) {
            int cid = e.getKey();
            long[] s = e.getValue();
            if (s[0] < 16 || !map.compHasShore(cid)) {
                pref.put(cid, 0);
                continue;
            }
            double n = s[0];
            double meanX = s[1] / n;
            double meanZ = s[2] / n;
            double varX = (s[3] / n) - meanX * meanX;
            double varZ = (s[4] / n) - meanZ * meanZ;
            if (varX > varZ * 1.25D) {
                pref.put(cid, 1);
            } else if (varZ > varX * 1.25D) {
                pref.put(cid, 2);
            } else {
                pref.put(cid, 0);
            }
        }
        return pref;
    }

    private static boolean isBetter(int tier, int score, long tie, int bestTier, int bestScore, long bestTie) {
        if (tier != bestTier) return tier < bestTier;
        if (score != bestScore) return score > bestScore;
        return tie > bestTie;
    }

    private static EvalResult evaluateHullCandidate(
            SubregionWaterMap map,
            HullFootprintSpec spec,
            int minLX,
            int minLZ,
            int rotW,
            int rotD,
            boolean rotAlongX,
            Map<Integer, Integer> compPreferAxis,
            List<RotatedOffset> hullOffsets,
            List<RotatedOffset> perimOffsets
    ) {
        int totalHull = hullOffsets.size();
        int targetCompId = -1;
        int targetWaterY = 0;
        int waterCells = 0;
        int shallowCells = 0;
        int depthSum = 0;
        int minShore = Integer.MAX_VALUE;
        int shoreSum = 0;
        int dryClipCount = 0;
        int maxDrySurfaceY = Integer.MIN_VALUE;
        int minSkyClear = Integer.MAX_VALUE;
        int bowSum = 0, sternSum = 0;
        int bowCount = 0, sternCount = 0;

        for (RotatedOffset off : hullOffsets) {
            int lx = minLX + off.lx;
            int lz = minLZ + off.lz;
            if (!map.inCore(lx, lz)) return null;

            SubregionWaterMap.CellType ct = map.cellType(lx, lz);
            if (ct == SubregionWaterMap.CellType.BLOCKED || ct == SubregionWaterMap.CellType.UNKNOWN) {
                return null;
            }
            int sky = map.skyClearHeight(lx, lz);
            if (sky < spec.height()) {
                return null;
            }
            if (sky < minSkyClear) minSkyClear = sky;

            if (ct == SubregionWaterMap.CellType.WATER) {
                int cid = map.compId(lx, lz);
                if (cid < 0) return null;
                if (targetCompId == -1) {
                    targetCompId = cid;
                    targetWaterY = map.compWaterY(cid);
                } else if (cid != targetCompId) {
                    return null;
                }
                waterCells++;
                int d = map.waterDepth(lx, lz);
                depthSum += d;
                if (d < 2) shallowCells++;
                int sd = map.shoreDist(lx, lz);
                if (sd < minShore) minShore = sd;
                shoreSum += sd;
                if (off.endZone < 0) { bowSum += sd; bowCount++; }
                else if (off.endZone > 0) { sternSum += sd; sternCount++; }
            } else {
                if (!off.edgeCell) {
                    return null;
                }
                int sy = map.surfaceY(lx, lz);
                if (sy > maxDrySurfaceY) maxDrySurfaceY = sy;
                dryClipCount++;
                minShore = 0;
            }
        }

        if (waterCells == 0 || targetCompId < 0) return null;
        if (dryClipCount > 0 && maxDrySurfaceY > targetWaterY + 1) {
            return null;
        }

        int applicablePerim = 0;
        int perimWater = 0;
        for (RotatedOffset pOff : perimOffsets) {
            int px = minLX + pOff.lx;
            int pz = minLZ + pOff.lz;
            SubregionWaterMap.CellType pt = map.cellType(px, pz);
            if (pt == SubregionWaterMap.CellType.UNKNOWN) {
                continue;
            }
            applicablePerim++;
            if (pt == SubregionWaterMap.CellType.WATER && map.compId(px, pz) == targetCompId) {
                perimWater++;
            }
        }
        int perimPct = (applicablePerim == 0) ? 100 : (perimWater * 100) / applicablePerim;
        int hullWaterPct = (waterCells * 100) / totalHull;

        int tier;
        if (dryClipCount == 0 && perimPct >= 85) {
            tier = 1;
        } else if (dryClipCount == 0 && perimPct >= 65) {
            tier = 2;
        } else if (hullWaterPct >= 92) {
            tier = 3;
        } else {
            return null;
        }

        int depthNorm = Math.clamp((depthSum * 100L) / Math.max(1, waterCells * 4), 0, 100);
        int centerX = minLX + rotW / 2;
        int centerZ = minLZ + rotD / 2;
        int distCenter = Math.abs(centerX - 32) + Math.abs(centerZ - 32);
        int centerNorm = Math.clamp(100 - (distCenter * 100) / 48, 0, 100);
        int skyNorm = Math.clamp(((minSkyClear - spec.height()) * 100) / 8, 0, 100);

        int alignBonus = 0;
        int preferAxis = compPreferAxis.getOrDefault(targetCompId, 0);
        if ((preferAxis == 1 && rotAlongX) || (preferAxis == 2 && !rotAlongX)) {
            alignBonus = 250;
        }

        int score;
        if (!map.compHasShore(targetCompId)) {
            score = (45 * depthNorm + 25 * perimPct + 20 * centerNorm + 10 * skyNorm) / 10
                    - dryClipCount * 200;
        } else {
            int meanShore = shoreSum / Math.max(1, waterCells);
            int minShoreNorm = Math.clamp((minShore * 100) / 16, 0, 100);
            int meanShoreNorm = Math.clamp((meanShore * 100) / 16, 0, 100);
            int bowBias = (bowCount > 0 && sternCount > 0) ? ((bowSum / bowCount) - (sternSum / sternCount)) : 0;
            int bowBiasNorm = Math.clamp(50 + bowBias * 6, 0, 100);
            score = (35 * minShoreNorm + 20 * meanShoreNorm + 20 * perimPct
                    + 10 * depthNorm + 10 * centerNorm + 5 * bowBiasNorm) / 10
                    + alignBonus
                    - dryClipCount * 200;
        }

        return new EvalResult(tier, score, targetCompId, targetWaterY);
    }

    private static BargePlacement buildBargeResult(
            SubregionWaterMap map,
            HullFootprintSpec spec,
            Rotation rot,
            EvalResult eval,
            int minLX,
            int minLZ,
            int auxLen,
            int auxWid,
            int auxGap,
            int maxAuxCount,
            int maxAuxDist,
            long siteSeed
    ) {
        List<int[]> auxOffsets = List.of();
        if (auxLen > 0 && auxWid > 0 && maxAuxCount > 0) {
            auxOffsets = findRandomAuxOffsets(
                    map, minLX, minLZ, spec, rot, eval.compId,
                    auxLen, auxWid, Math.max(2, auxGap), Math.max(2, maxAuxDist), maxAuxCount, siteSeed);
        }
        BlockPos corner = new BlockPos(map.subMinX() + minLX, eval.waterY - (spec.draftDepth() - 1), map.subMinZ() + minLZ);
        return new BargePlacement(corner, rot, eval.waterY, eval.tier, eval.score, auxOffsets);
    }

    private static List<int[]> findRandomAuxOffsets(
            SubregionWaterMap map,
            int minLX,
            int minLZ,
            HullFootprintSpec spec,
            Rotation rot,
            int targetCompId,
            int auxLen,
            int auxWid,
            int minGap,
            int maxDist,
            int maxCount,
            long siteSeed
    ) {
        List<int[]> candidates = new ArrayList<>();
        int dxMin = -maxDist - auxLen;
        int dxMax = spec.length() + maxDist;
        int dzMin = -maxDist - auxWid;
        int dzMax = spec.width() + maxDist;

        for (int dx = dxMin; dx <= dxMax; dx++) {
            for (int dz = dzMin; dz <= dzMax; dz++) {
                int gap = boxChebyshevGap(
                        dx, dz, dx + auxLen - 1, dz + auxWid - 1,
                        0, 0, spec.length() - 1, spec.width() - 1);
                if (gap < minGap || gap > maxDist) continue;
                if (isAuxRegionWaterFree(map, minLX, minLZ, spec, rot, dx, dz, auxLen, auxWid, targetCompId)) {
                    candidates.add(new int[] { dx, dz });
                }
            }
        }
        if (candidates.isEmpty()) return List.of();

        long shuffleSeed = WeightedMissionSelector.mix64(
                siteSeed ^ (minLX * 31337L) ^ (minLZ * 99991L) ^ (rot.ordinal() * 131L));
        Collections.shuffle(candidates, new Random(shuffleSeed));

        List<int[]> chosen = new ArrayList<>(maxCount);
        for (int[] cand : candidates) {
            boolean separated = true;
            for (int[] prev : chosen) {
                int pairGap = boxChebyshevGap(
                        cand[0], cand[1], cand[0] + auxLen - 1, cand[1] + auxWid - 1,
                        prev[0], prev[1], prev[0] + auxLen - 1, prev[1] + auxWid - 1);
                if (pairGap < minGap) {
                    separated = false;
                    break;
                }
            }
            if (separated) {
                chosen.add(cand);
                if (chosen.size() >= maxCount) break;
            }
        }
        return chosen;
    }

    private static int boxChebyshevGap(
            int aMinX, int aMinZ, int aMaxX, int aMaxZ,
            int bMinX, int bMinZ, int bMaxX, int bMaxZ
    ) {
        int gapX = Math.max(0, Math.max(aMinX - bMaxX - 1, bMinX - aMaxX - 1));
        int gapZ = Math.max(0, Math.max(aMinZ - bMaxZ - 1, bMinZ - aMaxZ - 1));
        return Math.max(gapX, gapZ);
    }

    private static boolean isAuxRegionWaterFree(
            SubregionWaterMap map,
            int baseMinLX,
            int baseMinLZ,
            HullFootprintSpec spec,
            Rotation rot,
            int localX0,
            int localZ0,
            int auxLen,
            int auxWid,
            int targetCompId
    ) {
        for (int ax = 0; ax < auxLen; ax++) {
            for (int az = 0; az < auxWid; az++) {
                int[] rotCoord = rotateLocal(spec.length(), spec.width(), localX0 + ax, localZ0 + az, rot);
                int lx = baseMinLX + rotCoord[0];
                int lz = baseMinLZ + rotCoord[1];
                if (lx < 1 || lx > SUB - 2 || lz < 1 || lz > SUB - 2) return false;
                if (map.cellType(lx, lz) != SubregionWaterMap.CellType.WATER) return false;
                if (map.compId(lx, lz) != targetCompId) return false;
                if (map.skyClearHeight(lx, lz) < 4) return false;
            }
        }
        return true;
    }

    /**
     * Resolves composite 26x35 U-shaped Shipyard placement by force-fitting on the current dominant water body:
     * - No hard cutoffs on water depth, water %, quay dry %, bank height, sky clearance, or apron %.
     * - Any water depth >= 1 counts equally; continuous shore-crossing score ranks real shore anchors highest.
     * - Two passes (Pass 1 avoids BLOCKED player structures/bridges; Pass 2 minimizes BLOCKED overlap if needed).
     */
    public static Optional<ShipyardPlacement> resolveShipyardPlacement(SubregionWaterMap map, long siteSeed) {
        if (map == null) return Optional.empty();

        // Composite canonical spans (Rotation.NONE, 26x35 core):
        //   Quay (0..5, z=0..34)             Crane Pier (6..25, z=0..12)
        //   Hull Bay (6..23, z=13..21)       Storage Pier (6..25, z=22..34)
        //   Optional Supply Boat dock: (17..24, z=-6..-2)
        final int coreLen = 26;
        final int coreWid = 35;
        int domComp = map.dominantCompId();
        int waterY = (domComp >= 0) ? map.compWaterY(domComp) : map.canonicalWaterY();

        for (boolean allowBlocked : new boolean[] { false, true }) {
            ShipyardPlacement[] rotBest = new ShipyardPlacement[Rotation.values().length];
            int[] rotBestMinX = new int[Rotation.values().length];
            int[] rotBestMinZ = new int[Rotation.values().length];
            long[] rotBestTie = new long[Rotation.values().length];

            // Coarse scan (step 2) across all 4 rotations
            for (Rotation rot : Rotation.values()) {
                int rIdx = rot.ordinal();
                int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? coreWid : coreLen;
                int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? coreLen : coreWid;
                int maxMinX = (SUB - 1) - rotW;
                int maxMinZ = (SUB - 1) - rotD;
                if (maxMinX < 1 || maxMinZ < 1) continue;

                for (int minLX = 1; minLX <= maxMinX; minLX += 2) {
                    for (int minLZ = 1; minLZ <= maxMinZ; minLZ += 2) {
                        ShipyardPlacement cand = evaluateShipyardForceFit(
                                map, domComp, waterY, coreLen, coreWid, minLX, minLZ, rot, allowBlocked);
                        if (cand == null) continue;

                        long tie = WeightedMissionSelector.mix64(
                                siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rIdx * 97L));
                        if (rotBest[rIdx] == null
                                || cand.score() > rotBest[rIdx].score()
                                || (cand.score() == rotBest[rIdx].score() && tie > rotBestTie[rIdx])) {
                            rotBest[rIdx] = cand;
                            rotBestMinX[rIdx] = minLX;
                            rotBestMinZ[rIdx] = minLZ;
                            rotBestTie[rIdx] = tie;
                        }
                    }
                }
            }

            // Step-1 local refinement around each rotation's best seed
            ShipyardPlacement overallBest = null;
            long overallTie = Long.MIN_VALUE;
            for (Rotation rot : Rotation.values()) {
                int rIdx = rot.ordinal();
                if (rotBest[rIdx] == null) continue;

                int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? coreWid : coreLen;
                int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? coreLen : coreWid;
                int maxMinX = (SUB - 1) - rotW;
                int maxMinZ = (SUB - 1) - rotD;
                int baseX = rotBestMinX[rIdx];
                int baseZ = rotBestMinZ[rIdx];

                for (int dx = -2; dx <= 2; dx++) {
                    int minLX = baseX + dx;
                    if (minLX < 1 || minLX > maxMinX) continue;
                    for (int dz = -2; dz <= 2; dz++) {
                        int minLZ = baseZ + dz;
                        if (minLZ < 1 || minLZ > maxMinZ) continue;
                        ShipyardPlacement cand = evaluateShipyardForceFit(
                                map, domComp, waterY, coreLen, coreWid, minLX, minLZ, rot, allowBlocked);
                        if (cand == null) continue;

                        long tie = WeightedMissionSelector.mix64(
                                siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rIdx * 97L));
                        if (overallBest == null
                                || cand.score() > overallBest.score()
                                || (cand.score() == overallBest.score() && tie > overallTie)) {
                            overallBest = cand;
                            overallTie = tie;
                        }
                    }
                }
            }

            if (overallBest != null) {
                return Optional.of(overallBest);
            }
        }
        return Optional.empty();
    }

    private static ShipyardPlacement evaluateShipyardForceFit(
            SubregionWaterMap map,
            int domComp,
            int waterY,
            int coreLen,
            int coreWid,
            int minLX,
            int minLZ,
            Rotation rot,
            boolean allowBlocked
    ) {
        int blockedCount = 0;
        int otherCompWater = 0;
        int quayDry = 0;
        int backEdgeDry = 0;
        int quayOverHeight = 0;
        int bayWater = 0;
        int craneWater = 0;
        int storageWater = 0;
        int seaDryPenalty = 0;

        for (int lx = 0; lx <= 25; lx++) {
            for (int lz = 0; lz <= 34; lz++) {
                int[] rc = rotateLocal(coreLen, coreWid, lx, lz, rot);
                int cx = minLX + rc[0];
                int cz = minLZ + rc[1];
                if (cx < 1 || cx > SUB - 2 || cz < 1 || cz > SUB - 2) return null;

                SubregionWaterMap.CellType ct = map.cellType(cx, cz);
                if (ct == SubregionWaterMap.CellType.UNKNOWN) return null;
                if (ct == SubregionWaterMap.CellType.BLOCKED) {
                    if (!allowBlocked) return null;
                    blockedCount++;
                    continue;
                }

                boolean isDomWater = (ct == SubregionWaterMap.CellType.WATER)
                        && (domComp < 0 || map.compId(cx, cz) == domComp);
                if (ct == SubregionWaterMap.CellType.WATER && !isDomWater) {
                    otherCompWater++;
                }
                boolean isDry = (ct == SubregionWaterMap.CellType.DRY_LAND);
                int sy = isDry ? map.surfaceY(cx, cz) : waterY;

                if (lx <= 5) {
                    if (isDry) {
                        quayDry++;
                        if (lx <= 1) backEdgeDry++;
                        quayOverHeight += Math.max(0, sy - (waterY + 2));
                    }
                } else if (lx <= 23 && lz >= 13 && lz <= 21) {
                    if (isDomWater) bayWater++;
                    else if (isDry) seaDryPenalty += Math.max(1, sy - waterY);
                } else if (lz <= 12) {
                    if (isDomWater) craneWater++;
                    else if (isDry) seaDryPenalty += Math.max(0, sy - (waterY + 2));
                } else if (lz >= 22) {
                    if (isDomWater) storageWater++;
                    else if (isDry) seaDryPenalty += Math.max(0, sy - (waterY + 2));
                }
            }
        }

        int apronKnown = 0;
        int apronDry = 0;
        int apronBlocked = 0;
        for (int lx = -3; lx <= -1; lx++) {
            for (int lz = 4; lz <= 30; lz++) {
                int[] rc = rotateLocal(coreLen, coreWid, lx, lz, rot);
                int cx = minLX + rc[0];
                int cz = minLZ + rc[1];
                SubregionWaterMap.CellType ct = map.cellType(cx, cz);
                if (ct == SubregionWaterMap.CellType.UNKNOWN) continue;
                if (ct == SubregionWaterMap.CellType.BLOCKED) {
                    apronBlocked++;
                    continue;
                }
                apronKnown++;
                if (ct == SubregionWaterMap.CellType.DRY_LAND
                        && map.surfaceY(cx, cz) <= waterY + 5
                        && map.skyClearHeight(cx, cz) >= 3) {
                    apronDry++;
                }
            }
        }

        int quayDryPct = (quayDry * 100) / 210;
        int backDryPct = (backEdgeDry * 100) / 70;
        int bayWaterPct = (bayWater * 100) / 162;
        int craneWaterPct = (craneWater * 100) / 260;
        int storageWaterPct = (storageWater * 100) / 260;
        int seaWaterPct = (bayWaterPct * 2 + craneWaterPct + storageWaterPct) / 4;
        int apronDryPct = (apronKnown > 0) ? (apronDry * 100) / apronKnown : 0;

        int shoreCross = Math.min(quayDryPct, bayWaterPct);
        int backCross = Math.min(backDryPct, seaWaterPct);
        int avgOverHeight = (quayDry > 0) ? (quayOverHeight * 10) / quayDry : 0;
        boolean boatFree = (domComp >= 0) && isCompositeSupplyBoatFree(map, domComp, coreLen, coreWid, minLX, minLZ, rot);

        int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? coreWid : coreLen;
        int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? coreLen : coreWid;
        int distC = Math.abs((minLX + rotW / 2) - 32) + Math.abs((minLZ + rotD / 2) - 32);
        int centerNorm = Math.clamp(100 - (distC * 100) / 48, 0, 100);

        int score = shoreCross * 45
                + backCross * 35
                + bayWaterPct * 20
                + seaWaterPct * 12
                + backDryPct * 10
                + apronDryPct * 8
                + centerNorm * 2
                + (boatFree ? 50 : 0)
                - avgOverHeight * 15
                - (seaDryPenalty / 3)
                - apronBlocked * 30
                - otherCompWater * 15
                - blockedCount * 100_000;

        BoundingBox dryBox = computeWorldDryBox(map, coreLen, coreWid, minLX, minLZ, rot, 0, 5, 0, 34, waterY);
        return new ShipyardPlacement(
                new BlockPos(map.subMinX() + minLX, waterY - 1, map.subMinZ() + minLZ),
                rot, waterY, quayDry > 0, boatFree, dryBox, score);
    }

    private static boolean isCompositeSupplyBoatFree(
            SubregionWaterMap map, int compId, int coreLen, int coreWid, int minLX, int minLZ, Rotation rot
    ) {
        for (int lx = 17; lx <= 24; lx++) {
            for (int lz = -6; lz <= -2; lz++) {
                int[] rc = rotateLocal(coreLen, coreWid, lx, lz, rot);
                int cx = minLX + rc[0];
                int cz = minLZ + rc[1];
                if (cx < 1 || cx > SUB - 2 || cz < 1 || cz > SUB - 2) return false;
                if (map.cellType(cx, cz) != SubregionWaterMap.CellType.WATER) return false;
                if (map.compId(cx, cz) != compId) return false;
                if (map.skyClearHeight(cx, cz) < 4) return false;
            }
        }
        return true;
    }

    /**
     * Resolves a bank-to-bank River Dam placement on the dominant water body:
     * - Tests odd middle segment counts (1, 3, 5, 7, 9; total length = 14 + 5 * middleCount, width = 13).
     * - Scores candidates so both 7x7 end bridgeheads sit on dry land while the middle span and cantilevered
     *   control room cross water, picking the tightest odd span that bridges the river cleanly.
     * - Force-fits via Pass 1 (avoid BLOCKED) and Pass 2 (minimize BLOCKED overlap) with zero fallback rejection.
     */
    public static Optional<DamPlacement> resolveDamPlacement(SubregionWaterMap map, long siteSeed) {
        if (map == null) return Optional.empty();

        int domComp = map.dominantCompId();
        int waterY = (domComp >= 0) ? map.compWaterY(domComp) : map.canonicalWaterY();
        int[] oddCounts = { 1, 3, 5, 7, 9 };
        final int totalWid = 13;

        for (boolean allowBlocked : new boolean[] { false, true }) {
            DamPlacement overallBest = null;
            long overallTie = Long.MIN_VALUE;

            for (int middleCount : oddCounts) {
                int totalLen = 14 + 5 * middleCount;

                for (Rotation rot : Rotation.values()) {
                    int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? totalWid : totalLen;
                    int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? totalLen : totalWid;
                    int maxMinX = (SUB - 1) - rotW;
                    int maxMinZ = (SUB - 1) - rotD;
                    if (maxMinX < 1 || maxMinZ < 1) continue;

                    int seedX = -1, seedZ = -1, seedScore = Integer.MIN_VALUE;
                    long seedTie = Long.MIN_VALUE;
                    for (int minLX = 1; minLX <= maxMinX; minLX += 2) {
                        for (int minLZ = 1; minLZ <= maxMinZ; minLZ += 2) {
                            DamPlacement cand = evaluateDamCandidate(
                                    map, domComp, waterY, totalLen, totalWid, middleCount,
                                    minLX, minLZ, rot, allowBlocked);
                            if (cand == null) continue;
                            long tie = WeightedMissionSelector.mix64(
                                    siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rot.ordinal() * 97L) ^ (middleCount * 17L));
                            if (seedX < 0 || cand.score() > seedScore || (cand.score() == seedScore && tie > seedTie)) {
                                seedScore = cand.score();
                                seedTie = tie;
                                seedX = minLX;
                                seedZ = minLZ;
                            }
                        }
                    }
                    if (seedX < 0) continue;

                    for (int dx = -2; dx <= 2; dx++) {
                        int minLX = seedX + dx;
                        if (minLX < 1 || minLX > maxMinX) continue;
                        for (int dz = -2; dz <= 2; dz++) {
                            int minLZ = seedZ + dz;
                            if (minLZ < 1 || minLZ > maxMinZ) continue;
                            DamPlacement cand = evaluateDamCandidate(
                                    map, domComp, waterY, totalLen, totalWid, middleCount,
                                    minLX, minLZ, rot, allowBlocked);
                            if (cand == null) continue;
                            long tie = WeightedMissionSelector.mix64(
                                    siteSeed ^ (minLX * 7919L) ^ (minLZ * 104729L) ^ (rot.ordinal() * 97L) ^ (middleCount * 17L));
                            if (overallBest == null
                                    || cand.score() > overallBest.score()
                                    || (cand.score() == overallBest.score() && tie > overallTie)) {
                                overallBest = cand;
                                overallTie = tie;
                            }
                        }
                    }
                }
            }

            if (overallBest != null) {
                return Optional.of(overallBest);
            }
        }
        return Optional.empty();
    }

    private static DamPlacement evaluateDamCandidate(
            SubregionWaterMap map,
            int domComp,
            int waterY,
            int totalLen,
            int totalWid,
            int middleCount,
            int minLX,
            int minLZ,
            Rotation rot,
            boolean allowBlocked
    ) {
        int ctrlX = 7 + (middleCount / 2) * 5;
        int endBX = 7 + middleCount * 5;
        int blockedCount = 0;
        int otherCompWater = 0;
        int endADry = 0;
        int endBDry = 0;
        int endOverHeight = 0;
        int spanWater = 0;
        int ctrlWater = 0;

        // Main dam corridor (0..totalLen-1, z=0..6)
        for (int lx = 0; lx < totalLen; lx++) {
            for (int lz = 0; lz <= 6; lz++) {
                int[] rc = rotateLocal(totalLen, totalWid, lx, lz, rot);
                int cx = minLX + rc[0];
                int cz = minLZ + rc[1];
                if (cx < 1 || cx > SUB - 2 || cz < 1 || cz > SUB - 2) return null;

                SubregionWaterMap.CellType ct = map.cellType(cx, cz);
                if (ct == SubregionWaterMap.CellType.UNKNOWN) return null;
                if (ct == SubregionWaterMap.CellType.BLOCKED) {
                    if (!allowBlocked) return null;
                    blockedCount++;
                    continue;
                }

                boolean isDomWater = (ct == SubregionWaterMap.CellType.WATER)
                        && (domComp < 0 || map.compId(cx, cz) == domComp);
                if (ct == SubregionWaterMap.CellType.WATER && !isDomWater) {
                    otherCompWater++;
                }

                if (lx < 7) {
                    if (ct == SubregionWaterMap.CellType.DRY_LAND) {
                        endADry++;
                        endOverHeight += Math.abs(map.surfaceY(cx, cz) - (waterY + 2));
                    }
                } else if (lx >= endBX) {
                    if (ct == SubregionWaterMap.CellType.DRY_LAND) {
                        endBDry++;
                        endOverHeight += Math.abs(map.surfaceY(cx, cz) - (waterY + 2));
                    }
                } else if (isDomWater) {
                    spanWater++;
                }
            }
        }

        // Cantilevered Control Room (ctrlX..ctrlX+4, z=7..12)
        for (int lx = ctrlX; lx <= ctrlX + 4; lx++) {
            for (int lz = 7; lz <= 12; lz++) {
                int[] rc = rotateLocal(totalLen, totalWid, lx, lz, rot);
                int cx = minLX + rc[0];
                int cz = minLZ + rc[1];
                if (cx < 1 || cx > SUB - 2 || cz < 1 || cz > SUB - 2) return null;

                SubregionWaterMap.CellType ct = map.cellType(cx, cz);
                if (ct == SubregionWaterMap.CellType.UNKNOWN) return null;
                if (ct == SubregionWaterMap.CellType.BLOCKED) {
                    if (!allowBlocked) return null;
                    blockedCount++;
                    continue;
                }

                boolean isDomWater = (ct == SubregionWaterMap.CellType.WATER)
                        && (domComp < 0 || map.compId(cx, cz) == domComp);
                if (ct == SubregionWaterMap.CellType.WATER && !isDomWater) {
                    otherCompWater++;
                } else if (isDomWater) {
                    ctrlWater++;
                }
            }
        }

        int endAPct = (endADry * 100) / 49;
        int endBPct = (endBDry * 100) / 49;
        int spanWaterPct = (spanWater * 100) / Math.max(1, 35 * middleCount);
        int ctrlWaterPct = (ctrlWater * 100) / 30;
        int bothEndsDry = Math.min(endAPct, endBPct);
        int fullCross = Math.min(bothEndsDry, spanWaterPct);
        int avgEndErr = (endADry + endBDry > 0) ? (endOverHeight * 10) / (endADry + endBDry) : 0;

        int rotW = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? totalWid : totalLen;
        int rotD = (rot == Rotation.CLOCKWISE_90 || rot == Rotation.COUNTERCLOCKWISE_90) ? totalLen : totalWid;
        int distC = Math.abs((minLX + rotW / 2) - 32) + Math.abs((minLZ + rotD / 2) - 32);
        int centerNorm = Math.clamp(100 - (distC * 100) / 48, 0, 100);

        int lengthBonus = 0;
        if (middleCount >= 5 && spanWaterPct >= 60) {
            lengthBonus = 750;
        } else if (middleCount >= 3) {
            lengthBonus = 600;
        }

        int score = fullCross * 55
                + bothEndsDry * 35
                + spanWaterPct * 20
                + ctrlWaterPct * 18
                + centerNorm * 2
                + lengthBonus
                - middleCount * 15
                - avgEndErr * 12
                - otherCompWater * 15
                - blockedCount * 100_000;

        BoundingBox dryBox = computeWorldDryBox(map, totalLen, totalWid, minLX, minLZ, rot, 0, 6, 0, 6, waterY);
        return new DamPlacement(
                new BlockPos(map.subMinX() + minLX, waterY - 1, map.subMinZ() + minLZ),
                rot, waterY, middleCount, dryBox, score);
    }

    private static BoundingBox computeWorldDryBox(
            SubregionWaterMap map, int coreLen, int coreWid, int minLX, int minLZ, Rotation rot,
            int x0, int x1, int z0, int z1, int waterY
    ) {
        int[] a = rotateLocal(coreLen, coreWid, x0, z0, rot);
        int[] b = rotateLocal(coreLen, coreWid, x1, z1, rot);
        int wx0 = map.subMinX() + minLX + Math.min(a[0], b[0]);
        int wx1 = map.subMinX() + minLX + Math.max(a[0], b[0]);
        int wz0 = map.subMinZ() + minLZ + Math.min(a[1], b[1]);
        int wz1 = map.subMinZ() + minLZ + Math.max(a[1], b[1]);
        return new BoundingBox(wx0, waterY - 12, wz0, wx1, waterY + 20, wz1);
    }

    public static int[] rotateLocal(int sizeX, int sizeZ, int lx, int lz, Rotation rot) {
        return switch (rot) {
            case NONE -> new int[] { lx, lz };
            case CLOCKWISE_90 -> new int[] { (sizeZ - 1) - lz, lx };
            case CLOCKWISE_180 -> new int[] { (sizeX - 1) - lx, (sizeZ - 1) - lz };
            case COUNTERCLOCKWISE_90 -> new int[] { lz, (sizeX - 1) - lx };
        };
    }

    private static List<RotatedOffset> buildRotatedHullOffsets(HullFootprintSpec spec, Rotation rot) {
        boolean[][] mask = spec.hullMask();
        int len = spec.length();
        int wid = spec.width();
        int bowLimit = len / 3;
        int sternLimit = (2 * len) / 3;
        List<RotatedOffset> list = new ArrayList<>();
        for (int x = 0; x < len; x++) {
            byte zone = (x < bowLimit) ? (byte) -1 : (x > sternLimit ? (byte) 1 : (byte) 0);
            for (int z = 0; z < wid; z++) {
                if (!mask[x][z]) continue;
                boolean edge = (x == 0 || x == len - 1 || z == 0 || z == wid - 1
                        || !mask[x - 1][z] || !mask[x + 1][z] || !mask[x][z - 1] || !mask[x][z + 1]);
                int[] rc = rotateLocal(len, wid, x, z, rot);
                list.add(new RotatedOffset(rc[0], rc[1], edge, zone));
            }
        }
        return list;
    }

    private static List<RotatedOffset> buildRotatedPerimeterOffsets(HullFootprintSpec spec, Rotation rot) {
        boolean[][] mask = spec.hullMask();
        int len = spec.length();
        int wid = spec.width();
        List<RotatedOffset> perim = new ArrayList<>();
        for (int x = -1; x <= len; x++) {
            for (int z = -1; z <= wid; z++) {
                boolean inside = (x >= 0 && x < len && z >= 0 && z < wid && mask[x][z]);
                if (inside) continue;
                boolean adjHull = false;
                for (int dx = -1; dx <= 1 && !adjHull; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int nx = x + dx, nz = z + dz;
                        if (nx >= 0 && nx < len && nz >= 0 && nz < wid && mask[nx][nz]) {
                            adjHull = true;
                            break;
                        }
                    }
                }
                if (adjHull) {
                    int[] rc = rotateLocal(len, wid, x, z, rot);
                    perim.add(new RotatedOffset(rc[0], rc[1], true, (byte) 0));
                }
            }
        }
        return perim;
    }
}
