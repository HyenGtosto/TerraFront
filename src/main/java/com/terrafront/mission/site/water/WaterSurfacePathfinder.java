package com.terrafront.mission.site.water;

import com.terrafront.mission.site.water.SubregionWaterMap.CellType;
import com.terrafront.mission.WeightedMissionSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Water-surface checkpoint planner and bounded 2D channel pathfinder for river boats.
 */
public final class WaterSurfacePathfinder {

    public static final int MIN_NAVIGABLE_CORE_WATER_CELLS = 180;
    public static final int MIN_CHECKPOINT_SEPARATION = 14;
    private static final int PATH_MARGIN = 32;
    private static final int MAX_ASTAR_VISITS = 4096;

    private static final int[][] DIRS_8 = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private WaterSurfacePathfinder() {
    }

    /**
     * Selects 2 to 3 well-separated checkpoints on the dominant navigable water component
     * of a captured subregion water map. Returns an empty list if water area or span is insufficient.
     */
    public static List<BlockPos> selectPatrolCheckpoints(SubregionWaterMap map, long seed) {
        if (map == null) {
            return List.of();
        }
        int domComp = map.dominantCompId();
        if (domComp < 0) {
            return List.of();
        }

        int coreWaterCount = 0;
        List<int[]> preferred = new ArrayList<>();
        List<int[]> fallback = new ArrayList<>();

        for (int lx = 0; lx < SubregionWaterMap.SUBREGION_SIZE; lx++) {
            for (int lz = 0; lz < SubregionWaterMap.SUBREGION_SIZE; lz++) {
                if (map.cellType(lx, lz) != CellType.WATER || map.compId(lx, lz) != domComp) {
                    continue;
                }
                if (map.skyClearHeight(lx, lz) < 3) {
                    continue;
                }
                coreWaterCount++;
                int sd = map.shoreDist(lx, lz);
                if (sd >= 3) {
                    preferred.add(new int[]{lx, lz});
                } else if (sd >= 2) {
                    fallback.add(new int[]{lx, lz});
                }
            }
        }

        if (coreWaterCount < MIN_NAVIGABLE_CORE_WATER_CELLS) {
            return List.of();
        }

        List<int[]> pool = preferred.size() >= 12 ? preferred : fallback;
        if (pool.size() < 2) {
            pool = preferred.isEmpty() ? fallback : preferred;
        }
        if (pool.size() < 2) {
            return List.of();
        }

        long mixedSeed = WeightedMissionSelector.mix64(seed ^ ((long) map.subMinX() << 32) ^ (map.subMinZ() & 0xffffffffL));
        int[] seedCell = pool.get(Math.floorMod(mixedSeed, pool.size()));

        // Double-BFS on preferred river channel finds the two farthest water-connected extremes
        BfsResult fromSeed = runMapWaterBfs(map, domComp, seedCell[0], seedCell[1], pool);
        int[] endA = fromSeed.farthestCell != null ? fromSeed.farthestCell : seedCell;

        BfsResult fromA = runMapWaterBfs(map, domComp, endA[0], endA[1], pool);
        int[] endB = fromA.farthestCell;
        if (endB == null) {
            return List.of();
        }

        double sepSq = distSq2D(endA[0], endA[1], endB[0], endB[1]);
        if (sepSq < (double) (MIN_CHECKPOINT_SEPARATION * MIN_CHECKPOINT_SEPARATION)) {
            return List.of();
        }

        int waterY = map.compWaterY(domComp);
        int subMinX = map.subMinX();
        int subMinZ = map.subMinZ();

        BlockPos posA = new BlockPos(subMinX + endA[0], waterY, subMinZ + endA[1]);
        BlockPos posB = new BlockPos(subMinX + endB[0], waterY, subMinZ + endB[1]);

        if (sepSq >= 28.0D * 28.0D && fromA.midCell != null) {
            int[] mid = fromA.midCell;
            if (distSq2D(endA[0], endA[1], mid[0], mid[1]) >= MIN_CHECKPOINT_SEPARATION * MIN_CHECKPOINT_SEPARATION
                    && distSq2D(endB[0], endB[1], mid[0], mid[1]) >= MIN_CHECKPOINT_SEPARATION * MIN_CHECKPOINT_SEPARATION) {
                BlockPos posMid = new BlockPos(subMinX + mid[0], waterY, subMinZ + mid[1]);
                return List.of(posA, posMid, posB);
            }
        }

        return List.of(posA, posB);
    }

    /**
     * Computes a smoothed sequence of water-surface waypoints between start and goal at {@code waterY}.
     * Prefers 1-block lateral clearance first, falling back to single-column clearance on tight narrows.
     */
    public static List<BlockPos> findWaterPath(ServerLevel level, BlockPos start, BlockPos goal, int waterY) {
        if (level == null || start == null || goal == null) {
            return List.of();
        }
        List<BlockPos> widePath = findWaterPathWithRadius(level, start, goal, waterY, 1);
        if (!widePath.isEmpty()) {
            return widePath;
        }
        return findWaterPathWithRadius(level, start, goal, waterY, 0);
    }

    private static List<BlockPos> findWaterPathWithRadius(
            ServerLevel level, BlockPos start, BlockPos goal, int waterY, int radius
    ) {
        int sx = start.getX();
        int sz = start.getZ();
        int gx = goal.getX();
        int gz = goal.getZ();

        if (!isNavigableWaterColumn(level, gx, waterY, gz, radius)) {
            return List.of();
        }
        if (hasWaterLineOfSight(level, sx, sz, gx, gz, waterY, radius)) {
            return List.of(new BlockPos(gx, waterY, gz));
        }

        int minX = Math.min(sx, gx) - PATH_MARGIN;
        int maxX = Math.max(sx, gx) + PATH_MARGIN;
        int minZ = Math.min(sz, gz) - PATH_MARGIN;
        int maxZ = Math.max(sz, gz) + PATH_MARGIN;

        long startKey = packXZ(sx, sz);
        long goalKey = packXZ(gx, gz);

        PriorityQueue<AStarNode> open = new PriorityQueue<>(Comparator.comparingInt(AStarNode::f));
        Map<Long, Integer> gScore = new HashMap<>();
        Map<Long, Long> parent = new HashMap<>();
        Set<Long> closed = new HashSet<>();

        int startH = octileHeuristic(sx, sz, gx, gz);
        gScore.put(startKey, 0);
        parent.put(startKey, startKey);
        open.add(new AStarNode(startKey, 0, startH));

        boolean found = false;
        int visits = 0;

        while (!open.isEmpty() && visits < MAX_ASTAR_VISITS) {
            AStarNode current = open.poll();
            long cur = current.key;
            if (!closed.add(cur)) {
                continue;
            }
            visits++;
            if (cur == goalKey) {
                found = true;
                break;
            }
            int cx = unpackX(cur);
            int cz = unpackZ(cur);
            int curG = current.g;

            for (int[] d : DIRS_8) {
                int nx = cx + d[0];
                int nz = cz + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) {
                    continue;
                }
                long nKey = packXZ(nx, nz);
                if (closed.contains(nKey)) {
                    continue;
                }
                // Prevent corner-cutting through solid banks on diagonal steps
                boolean diagonal = d[0] != 0 && d[1] != 0;
                if (diagonal) {
                    if (!isNavigableWaterColumn(level, cx + d[0], waterY, cz, 0)
                            || !isNavigableWaterColumn(level, cx, waterY, cz + d[1], 0)) {
                        continue;
                    }
                }
                if (!isNavigableWaterColumn(level, nx, waterY, nz, radius) && nKey != startKey) {
                    continue;
                }
                int tentativeG = curG + (diagonal ? 14 : 10);
                Integer prevBest = gScore.get(nKey);
                if (prevBest == null || tentativeG < prevBest) {
                    gScore.put(nKey, tentativeG);
                    parent.put(nKey, cur);
                    int f = tentativeG + octileHeuristic(nx, nz, gx, gz);
                    open.add(new AStarNode(nKey, tentativeG, f));
                }
            }
        }

        if (!found) {
            return List.of();
        }

        List<BlockPos> raw = new ArrayList<>();
        long step = goalKey;
        while (step != startKey) {
            raw.add(new BlockPos(unpackX(step), waterY, unpackZ(step)));
            Long prev = parent.get(step);
            if (prev == null || prev == step) {
                break;
            }
            step = prev;
        }
        Collections.reverse(raw);
        if (raw.size() <= 2) {
            return raw;
        }

        // Greedy LOS smoothing so boats follow smooth river reaches instead of grid zig-zags
        List<BlockPos> smoothed = new ArrayList<>();
        int curX = sx;
        int curZ = sz;
        int idx = 0;
        while (idx < raw.size()) {
            int furthest = idx;
            for (int probe = raw.size() - 1; probe > idx; probe--) {
                BlockPos cand = raw.get(probe);
                if (hasWaterLineOfSight(level, curX, curZ, cand.getX(), cand.getZ(), waterY, radius)) {
                    furthest = probe;
                    break;
                }
            }
            BlockPos chosen = raw.get(furthest);
            smoothed.add(chosen);
            curX = chosen.getX();
            curZ = chosen.getZ();
            idx = furthest + 1;
        }
        return smoothed;
    }

    public static boolean hasWaterLineOfSight(
            ServerLevel level, int x0, int z0, int x1, int z1, int waterY, int radius
    ) {
        double dx = x1 - x0;
        double dz = z1 - z0;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.5D) {
            return true;
        }
        int steps = Math.max(1, (int) Math.ceil(len));
        int prevX = Integer.MIN_VALUE;
        int prevZ = Integer.MIN_VALUE;
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / (double) steps;
            int px = (int) Math.round(x0 + dx * t);
            int pz = (int) Math.round(z0 + dz * t);
            if (px == prevX && pz == prevZ) {
                continue;
            }
            prevX = px;
            prevZ = pz;
            if (!isNavigableWaterColumn(level, px, waterY, pz, radius)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Resolves the best water tile to occupy while chasing a player:
     * - Player on/over water: picks a navigable water tile ~{@code desiredStandoff} blocks away on the boat's side.
     * - Player on land: picks the closest navigable water tile to the player (holding at ~{@code desiredStandoff}
     *   if shoreline water lies closer than {@code desiredStandoff}).
     */
    @Nullable
    public static BlockPos findChaseWaterTile(
            ServerLevel level, BlockPos boatPos, BlockPos playerPos, int waterY, double desiredStandoff
    ) {
        if (level == null || boatPos == null || playerPos == null) {
            return null;
        }
        int px = playerPos.getX();
        int pz = playerPos.getZ();
        boolean playerOnWater = level.hasChunk(px >> 4, pz >> 4)
                && isWaterOrIceSurface(level.getBlockState(new BlockPos(px, waterY, pz)));

        BlockPos wide = findChaseWaterTileWithRadius(level, boatPos, px, pz, waterY, desiredStandoff, playerOnWater, 1);
        if (wide != null) {
            return wide;
        }
        return findChaseWaterTileWithRadius(level, boatPos, px, pz, waterY, desiredStandoff, playerOnWater, 0);
    }

    @Nullable
    private static BlockPos findChaseWaterTileWithRadius(
            ServerLevel level,
            BlockPos boatPos,
            int px,
            int pz,
            int waterY,
            double desiredStandoff,
            boolean playerOnWater,
            int radius
    ) {
        int bx = boatPos.getX();
        int bz = boatPos.getZ();

        if (playerOnWater) {
            BlockPos best = null;
            double bestScore = Double.MAX_VALUE;
            int ringRange = 14;
            for (int dx = -ringRange; dx <= ringRange; dx++) {
                for (int dz = -ringRange; dz <= ringRange; dz++) {
                    double distPlayer = Math.sqrt(dx * dx + dz * dz);
                    if (distPlayer < 7.5D || distPlayer > 13.0D) {
                        continue;
                    }
                    int wx = px + dx;
                    int wz = pz + dz;
                    if (!isNavigableWaterColumn(level, wx, waterY, wz, radius)) {
                        continue;
                    }
                    double distBoat = Math.sqrt((wx - bx) * (double) (wx - bx) + (wz - bz) * (double) (wz - bz));
                    double score = Math.abs(distPlayer - desiredStandoff) * 3.0D + distBoat * 0.25D;
                    if (score < bestScore) {
                        bestScore = score;
                        best = new BlockPos(wx, waterY, wz);
                    }
                }
            }
            return best;
        }

        // Player on land: find closest water tile, or standoff (~10 blocks) if shoreline water is closer than standoff
        BlockPos bestStandoff = null;
        double bestStandoffScore = Double.MAX_VALUE;
        BlockPos closestAny = null;
        double closestAnyPlayerDist = Double.MAX_VALUE;
        double closestAnyScore = Double.MAX_VALUE;

        int maxRange = 36;
        for (int dx = -maxRange; dx <= maxRange; dx++) {
            for (int dz = -maxRange; dz <= maxRange; dz++) {
                if ((Math.abs(dx) > 16 || Math.abs(dz) > 16) && (((dx | dz) & 1) != 0)) {
                    continue;
                }
                double distPlayer = Math.sqrt(dx * dx + dz * dz);
                if (distPlayer > maxRange) {
                    continue;
                }
                int wx = px + dx;
                int wz = pz + dz;
                if (!isNavigableWaterColumn(level, wx, waterY, wz, radius)) {
                    continue;
                }
                double distBoat = Math.sqrt((wx - bx) * (double) (wx - bx) + (wz - bz) * (double) (wz - bz));

                double closestScore = distPlayer + distBoat * 0.1D;
                if (closestScore < closestAnyScore) {
                    closestAnyScore = closestScore;
                    closestAnyPlayerDist = distPlayer;
                    closestAny = new BlockPos(wx, waterY, wz);
                }

                if (distPlayer >= 8.0D && distPlayer <= 13.0D) {
                    double standoffScore = Math.abs(distPlayer - desiredStandoff) * 3.0D + distBoat * 0.2D;
                    if (standoffScore < bestStandoffScore) {
                        bestStandoffScore = standoffScore;
                        bestStandoff = new BlockPos(wx, waterY, wz);
                    }
                }
            }
        }

        if (closestAny == null) {
            return null;
        }
        if (closestAnyPlayerDist < desiredStandoff && bestStandoff != null) {
            return bestStandoff;
        }
        return closestAny;
    }

    /**
     * Checks whether a vertical column (and optional square clearance radius) is loaded water/ice
     * with open headroom at {@code waterY + 1} and {@code waterY + 2} (ignoring overhanging leaves at +2).
     */
    public static boolean isNavigableWaterColumn(ServerLevel level, int wx, int waterY, int wz, int radius) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int cx = wx + dx;
                int cz = wz + dz;
                if (!level.hasChunk(cx >> 4, cz >> 4)) {
                    return false;
                }
                pos.set(cx, waterY, cz);
                BlockState surface = level.getBlockState(pos);
                if (!isWaterOrIceSurface(surface)) {
                    return false;
                }
                pos.set(cx, waterY + 1, cz);
                if (level.getBlockState(pos).blocksMotion()) {
                    return false;
                }
                pos.set(cx, waterY + 2, cz);
                BlockState high = level.getBlockState(pos);
                if (high.blocksMotion() && !high.is(BlockTags.LEAVES)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int octileHeuristic(int x0, int z0, int x1, int z1) {
        int dx = Math.abs(x0 - x1);
        int dz = Math.abs(z0 - z1);
        int min = Math.min(dx, dz);
        return 10 * (dx + dz) - 6 * min;
    }

    private record AStarNode(long key, int g, int f) {
    }

    private static boolean isWaterOrIceSurface(BlockState state) {
        return state.getFluidState().is(FluidTags.WATER)
                || state.is(Blocks.WATER)
                || state.is(Blocks.ICE)
                || state.is(Blocks.FROSTED_ICE)
                || state.is(Blocks.PACKED_ICE);
    }

    private static BfsResult runMapWaterBfs(
            SubregionWaterMap map, int domComp, int startLX, int startLZ, List<int[]> targetPool
    ) {
        int size = SubregionWaterMap.SUBREGION_SIZE;
        int[][] dist = new int[size][size];
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                dist[x][z] = -1;
            }
        }

        boolean[][] inPool = new boolean[size][size];
        for (int[] cell : targetPool) {
            if (map.inCore(cell[0], cell[1])) {
                inPool[cell[0]][cell[1]] = true;
            }
        }

        ArrayDeque<Integer> q = new ArrayDeque<>();
        dist[startLX][startLZ] = 0;
        q.addLast((startLX << 6) | startLZ);

        int[] farthest = null;
        int maxDist = -1;

        while (!q.isEmpty()) {
            int code = q.removeFirst();
            int cx = code >>> 6;
            int cz = code & 63;
            int cd = dist[cx][cz];

            if (inPool[cx][cz] && cd > maxDist) {
                maxDist = cd;
                farthest = new int[]{cx, cz};
            }

            for (int[] d : DIRS_8) {
                int nx = cx + d[0];
                int nz = cz + d[1];
                if (!map.inCore(nx, nz) || dist[nx][nz] != -1) {
                    continue;
                }
                if (map.cellType(nx, nz) != CellType.WATER || map.compId(nx, nz) != domComp) {
                    continue;
                }
                if (map.skyClearHeight(nx, nz) < 3) {
                    continue;
                }
                dist[nx][nz] = cd + 1;
                q.addLast((nx << 6) | nz);
            }
        }

        int[] midCell = null;
        if (maxDist >= 8) {
            int targetMidDist = maxDist / 2;
            int bestMidErr = Integer.MAX_VALUE;
            for (int[] cell : targetPool) {
                int d = dist[cell[0]][cell[1]];
                if (d <= 0) {
                    continue;
                }
                int err = Math.abs(d - targetMidDist);
                if (err < bestMidErr) {
                    bestMidErr = err;
                    midCell = cell;
                }
            }
        }

        return new BfsResult(farthest, midCell);
    }

    private static double distSq2D(int x0, int z0, int x1, int z1) {
        double dx = x1 - x0;
        double dz = z1 - z0;
        return dx * dx + dz * dz;
    }

    private static long packXZ(int x, int z) {
        return (((long) x) << 32) | (z & 0xffffffffL);
    }

    private static int unpackX(long packed) {
        return (int) (packed >> 32);
    }

    private static int unpackZ(long packed) {
        return (int) packed;
    }

    private record BfsResult(int[] farthestCell, int[] midCell) {
    }
}
