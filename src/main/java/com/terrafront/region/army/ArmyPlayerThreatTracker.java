package com.terrafront.region.army;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure-logic rolling threat evaluator allocating the main army front toward the highest-threat
 * player while peeling proportional suppression detachments onto secondary combatants.
 */
public final class ArmyPlayerThreatTracker {

    public static final double BASE_THREAT = 10.0D;
    public static final double KILL_WEIGHT = 12.0D;
    public static final long KILL_WINDOW_TICKS = 1200L; // 60s
    public static final double SITE_DAMAGE_WEIGHT = 8.0D;
    public static final long SITE_DAMAGE_WINDOW_TICKS = 600L; // 30s
    public static final double PROXIMITY_RADIUS = 36.0D;
    public static final double PROXIMITY_WEIGHT = 1.25D;
    public static final double SWITCH_HYSTERESIS_FACTOR = 1.20D;
    public static final long MIN_PRIMARY_HOLD_TICKS = 100L;
    public static final double MIN_PRIMARY_FORCE_SHARE = 0.65D;

    public record PlayerSample(UUID playerId, double x, double z) {}

    public record ThreatAllocation(UUID primaryPlayerId, Map<UUID, Double> secondaryShares) {}

    private record TimedEvent(long gameTime, double weight) {}

    private final Map<UUID, Deque<TimedEvent>> recentKills = new HashMap<>();
    private final Map<UUID, Deque<TimedEvent>> recentSiteDamage = new HashMap<>();

    private UUID currentPrimaryId = null;
    private long primaryAssignedTick = Long.MIN_VALUE / 4;

    public void recordKill(UUID playerId, long gameTime) {
        if (playerId == null) return;
        recentKills.computeIfAbsent(playerId, k -> new ArrayDeque<>()).addLast(new TimedEvent(gameTime, KILL_WEIGHT));
    }

    public void recordSiteDamage(UUID playerId, long gameTime, double multiplier) {
        if (playerId == null) return;
        double weight = SITE_DAMAGE_WEIGHT * Math.max(0.1D, multiplier);
        recentSiteDamage.computeIfAbsent(playerId, k -> new ArrayDeque<>()).addLast(new TimedEvent(gameTime, weight));
    }

    public void reset() {
        recentKills.clear();
        recentSiteDamage.clear();
        currentPrimaryId = null;
        primaryAssignedTick = Long.MIN_VALUE / 4;
    }

    public ThreatAllocation evaluate(
            List<PlayerSample> players,
            List<BlockPos> intactTargetAnchors,
            long gameTime
    ) {
        if (players == null || players.isEmpty()) {
            currentPrimaryId = null;
            return new ThreatAllocation(null, Map.of());
        }

        Map<UUID, Double> scores = new HashMap<>(players.size());
        Set<UUID> presentIds = new HashSet<>(players.size());
        UUID bestCandidate = null;
        double bestScore = -1.0D;

        for (PlayerSample sample : players) {
            if (sample == null || sample.playerId() == null) continue;
            UUID id = sample.playerId();
            presentIds.add(id);

            double killScore = pruneAndSum(recentKills.get(id), gameTime, KILL_WINDOW_TICKS);
            double siteScore = pruneAndSum(recentSiteDamage.get(id), gameTime, SITE_DAMAGE_WINDOW_TICKS);
            double proxScore = computeProximityScore(sample, intactTargetAnchors);

            double total = BASE_THREAT + killScore + siteScore + proxScore;
            scores.put(id, total);
            if (total > bestScore) {
                bestScore = total;
                bestCandidate = id;
            }
        }

        if (bestCandidate == null) {
            currentPrimaryId = null;
            return new ThreatAllocation(null, Map.of());
        }

        if (currentPrimaryId == null || !presentIds.contains(currentPrimaryId)) {
            currentPrimaryId = bestCandidate;
            primaryAssignedTick = gameTime;
        } else if (!bestCandidate.equals(currentPrimaryId)) {
            double currentScore = scores.getOrDefault(currentPrimaryId, BASE_THREAT);
            boolean holdExpired = (gameTime - primaryAssignedTick) >= MIN_PRIMARY_HOLD_TICKS;
            if (holdExpired && bestScore >= currentScore * SWITCH_HYSTERESIS_FACTOR) {
                currentPrimaryId = bestCandidate;
                primaryAssignedTick = gameTime;
            }
        }

        Map<UUID, Double> secondaryShares = new HashMap<>();
        if (scores.size() > 1) {
            double totalAll = 0.0D;
            for (double v : scores.values()) totalAll += v;
            double primaryScore = scores.getOrDefault(currentPrimaryId, BASE_THREAT);
            double secondaryBudget = Math.min(1.0D - MIN_PRIMARY_FORCE_SHARE,
                    Math.max(0.0D, (totalAll - primaryScore) / Math.max(1.0D, totalAll)));
            double secondarySum = Math.max(1.0E-6D, totalAll - primaryScore);

            for (Map.Entry<UUID, Double> entry : scores.entrySet()) {
                if (entry.getKey().equals(currentPrimaryId)) continue;
                double share = secondaryBudget * (entry.getValue() / secondarySum);
                secondaryShares.put(entry.getKey(), share);
            }
        }

        return new ThreatAllocation(currentPrimaryId, secondaryShares);
    }

    private static double computeProximityScore(PlayerSample sample, List<BlockPos> anchors) {
        if (anchors == null || anchors.isEmpty()) {
            return 0.0D;
        }
        double minDist = Double.MAX_VALUE;
        for (BlockPos anchor : anchors) {
            if (anchor == null) continue;
            double dx = sample.x() - (anchor.getX() + 0.5D);
            double dz = sample.z() - (anchor.getZ() + 0.5D);
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < minDist) {
                minDist = dist;
            }
        }
        return Math.max(0.0D, (PROXIMITY_RADIUS - minDist) * PROXIMITY_WEIGHT);
    }

    private static double pruneAndSum(Deque<TimedEvent> queue, long gameTime, long windowTicks) {
        if (queue == null || queue.isEmpty()) {
            return 0.0D;
        }
        while (!queue.isEmpty() && (gameTime - queue.peekFirst().gameTime()) > windowTicks) {
            queue.pollFirst();
        }
        double sum = 0.0D;
        for (TimedEvent evt : queue) {
            sum += evt.weight();
        }
        return sum;
    }
}
