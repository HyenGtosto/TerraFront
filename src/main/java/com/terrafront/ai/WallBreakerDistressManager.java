package com.terrafront.ai;

import com.terrafront.Terrafront;
import com.terrafront.ai.goal.combat.AdvanceToLocationGoal;
import com.terrafront.ai.goal.combat.AlchemistCompoundSupportGoal;
import com.terrafront.ai.goal.combat.ArcticSniperHuntGoal;
import com.terrafront.ai.goal.combat.ScoutAmbushGoal;
import com.terrafront.ai.goal.combat.StationaryAmbushScoutGoal;
import com.terrafront.ai.goal.combat.TowerCornerPatrolScoutGoal;
import com.terrafront.ai.goal.mission.MissionPostGuardGoal;
import com.terrafront.ai.goal.patrol.CircularCourtyardLeashGoal;
import com.terrafront.ai.goal.patrol.TrenchGarrisonLeashGoal;
import com.terrafront.entity.ModEntities;
import com.terrafront.entity.pillager.AbstractTerrafrontPillager;
import com.terrafront.entity.pillager.PillagerAlchemistEntity;
import com.terrafront.entity.pillager.PillagerCannoneerEntity;
import com.terrafront.entity.pillager.PillagerMarksmanEntity;
import com.terrafront.entity.pillager.PillagerRapidbowEntity;
import com.terrafront.entity.pillager.PillagerRiflemanEntity;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import com.terrafront.entity.projectile.CannonBombEntity;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.CampaignPresenceTracker;
import com.terrafront.mission.MissionType;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import com.terrafront.spawn.EnemyEncounterSpawner;
import com.terrafront.spawn.MissionEntityTracker;
import com.terrafront.spawn.SubregionPatrolManager;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates surgical Wall-Breaker distress responses for scripted Pillager mission entities.
 *
 * Rules:
 *   - Only melee/advancing scripted mission units (never ambient roamers, HQ patrols, static
 *     garrisons, or ranged units) can trigger distress.
 *   - Requires BOTH unreachable path AND stalled radial progress ({@code !reachable && notClosing})
 *     within {@value #MAX_CALLER_DIST_TO_DEST} blocks.
 *   - Probes A* {@code EndNode} forward for a {@code >= 2}-tall barrier with walkable open space
 *     behind it (rejecting hills/mountains/underground walls and any wall with a horizontal bypass).
 *   - Spawns at most 1 {@link PillagerCannoneerEntity} per mission on demand (with distinct illager
 *     call audio), re-binding on reload and enforcing a 1-minute respawn cooldown after confirmed death.
 *   - After firing its surgical 3x3x3 horizontal breach, the Cannoneer reverts to normal combat AI.
 */
public final class WallBreakerDistressManager {

    public record BlastZone(BlockPos center, double radiusSq, long expiryTick, UUID shooterUuid) {
    }

    public record BreachPlan(BlockPos targetPos, int footY, double dirX, double dirZ, int thickness, boolean playerPlacedWall) {
    }

    private record DistressDestination(BlockPos blockPos, Vec3 chestVec, Vec3 eyeVec, @Nullable ServerPlayer targetPlayer) {
    }

    private record DistressedCaller(AbstractTerrafrontPillager mob, BreachPlan plan) {
    }

    private static final long EVAL_INTERVAL_TICKS = 20L;
    private static final int MULTI_BLOCKED_SECONDS_THRESHOLD = 5;
    private static final int SOLO_BLOCKED_SECONDS_THRESHOLD = 6;
    private static final long POST_SHOT_COOLDOWN_TICKS = 100L;   // 5s before re-assigning existing Wall-Breaker
    public static final long RESPAWN_COOLDOWN_TICKS = 1200L;     // 60s (1 minute) after confirmed death
    private static final long RECENT_AGGRO_MEMORY_TICKS = 200L;  // 10s memory bridging vanilla 3s unseen reset
    public static final double NET_CLOSING_PROGRESS_THRESHOLD = 1.0D;
    private static final double NEAR_BLOCKAGE_RADIUS = 6.0D;
    private static final int MAX_WALL_THICKNESS_PROBE = 10;
    private static final double MAX_CALLER_DIST_TO_DEST = 28.0D;

    private static final Map<UUID, BlastZone> ACTIVE_BLAST_ZONES = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> BLOCKED_SECONDS_BY_MOB = new ConcurrentHashMap<>();
    private static final Map<UUID, Double> BEST_DIST_BY_MOB = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> MISSION_WALL_BREAKER = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> MISSION_WALL_BREAKER_LAST_POS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> MISSION_RESPAWN_COOLDOWN = new ConcurrentHashMap<>();

    private static long lastEvalTick = 0L;

    private WallBreakerDistressManager() {
    }

    public static boolean hasNetClosingProgress(@Nullable Double bestDist, double currentDist, double progressThreshold) {
        return bestDist != null && (bestDist - currentDist) >= progressThreshold;
    }

    public static void clearSessionState() {
        ACTIVE_BLAST_ZONES.clear();
        BLOCKED_SECONDS_BY_MOB.clear();
        BEST_DIST_BY_MOB.clear();
        MISSION_WALL_BREAKER.clear();
        MISSION_WALL_BREAKER_LAST_POS.clear();
        MISSION_RESPAWN_COOLDOWN.clear();
        lastEvalTick = 0L;
    }

    /**
     * Pure geometry helper computing a floor-safe 3-wide x 3-tall x 3-deep horizontal breach
     * starting at {@code hitAnchor} and never emitting any block below {@code minFootY}.
     */
    public static List<BlockPos> computeSurgicalBreachPositions(BlockPos hitAnchor, int minFootY, double dirX, double dirZ) {
        double horiz = Math.sqrt(dirX * dirX + dirZ * dirZ);
        double nx = (horiz > 1.0E-4D) ? (dirX / horiz) : 1.0D;
        double nz = (horiz > 1.0E-4D) ? (dirZ / horiz) : 0.0D;
        double perpX = -nz;
        double perpZ = nx;

        int baseY = Math.max(minFootY, hitAnchor.getY() - 1);
        Set<BlockPos> unique = new java.util.LinkedHashSet<>(27);
        for (int depth = 0; depth <= 2; depth++) {
            for (int lateral = -1; lateral <= 1; lateral++) {
                int bx = (int) Math.round(hitAnchor.getX() + nx * depth + perpX * lateral);
                int bz = (int) Math.round(hitAnchor.getZ() + nz * depth + perpZ * lateral);
                for (int dy = 0; dy <= 2; dy++) {
                    unique.add(new BlockPos(bx, baseY + dy, bz));
                }
            }
        }
        return new ArrayList<>(unique);
    }

    public static void onWallBreakerDeath(Mob mob, ServerLevel level) {
        if (!(mob instanceof PillagerCannoneerEntity c) || !c.isWallBreaker()) {
            return;
        }
        clearBlastZone(c.getUUID());
        CompoundTag data = c.getPersistentData();
        if (data.hasUUID("missionInstanceId")) {
            UUID missionId = data.getUUID("missionInstanceId");
            MISSION_WALL_BREAKER.remove(missionId, c.getUUID());
            MISSION_WALL_BREAKER_LAST_POS.remove(missionId);
            MISSION_RESPAWN_COOLDOWN.put(missionId, level.getGameTime() + RESPAWN_COOLDOWN_TICKS);
        }
    }

    public static void registerBlastZone(UUID shooterUuid, BlockPos center, double radius, long expiryTick) {
        if (shooterUuid == null || center == null) {
            return;
        }
        ACTIVE_BLAST_ZONES.put(shooterUuid, new BlastZone(center.immutable(), radius * radius, expiryTick, shooterUuid));
    }

    public static void clearBlastZone(UUID shooterUuid) {
        if (shooterUuid != null) {
            ACTIVE_BLAST_ZONES.remove(shooterUuid);
        }
    }

    @Nullable
    public static BlastZone findActiveBlastZoneContaining(Level level, Vec3 pos) {
        if (level == null || pos == null || ACTIVE_BLAST_ZONES.isEmpty()) {
            return null;
        }
        long now = level.getGameTime();
        for (BlastZone zone : ACTIVE_BLAST_ZONES.values()) {
            if (zone.expiryTick() <= now) {
                continue;
            }
            double dx = pos.x - (zone.center().getX() + 0.5D);
            double dz = pos.z - (zone.center().getZ() + 0.5D);
            if ((dx * dx + dz * dz) <= zone.radiusSq()
                    && Math.abs(pos.y - (zone.center().getY() + 0.5D)) <= 10.0D) {
                return zone;
            }
        }
        return null;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        if (now - lastEvalTick < EVAL_INTERVAL_TICKS) {
            return;
        }
        lastEvalTick = now;

        ACTIVE_BLAST_ZONES.entrySet().removeIf(entry -> {
            BlastZone z = entry.getValue();
            if (z.expiryTick() <= now) {
                return true;
            }
            Entity shooter = level.getEntity(z.shooterUuid());
            return shooter == null || !shooter.isAlive();
        });

        List<ActiveSubRegionProgress> activeMissions = ActiveCampaignMissionManager.getAllActiveUncompletedMissions();
        if (activeMissions.isEmpty()) {
            BLOCKED_SECONDS_BY_MOB.clear();
            BEST_DIST_BY_MOB.clear();
            return;
        }

        for (ActiveSubRegionProgress progress : activeMissions) {
            if (!isEligibleMissionType(progress)) {
                continue;
            }
            evaluateMissionDistress(level, progress, now);
        }
    }

    private static boolean isEligibleMissionType(ActiveSubRegionProgress progress) {
        if (progress == null
                || progress.targetFaction() != Faction.PILLAGER_CONQUERORS
                || progress.subX() < 0
                || progress.subZ() < 0) {
            return false;
        }
        return switch (progress.missionType()) {
            case TUNDRA_SNIPER_HUNT,
                 WETLAND_SCOUT_AMBUSH,
                 FOREST_UNDERGROUND_BUNKER,
                 FOREST_CANOPY_BLINDS,
                 STILT_REDOUBT,
                 RIVER_FISHING_VESSEL,
                 RIVER_CARGO_BARGE,
                 RIVER_DAM_DESTRUCTION,
                 RIVER_SHIPYARD -> false;
            default -> true;
        };
    }

    private static void evaluateMissionDistress(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            long now) {

        int subMinX = progress.regionX() * RegionData.REGION_SIZE_BLOCKS
                + progress.subX() * SubRegionPos.SUBREGION_SIZE_BLOCKS;
        int subMinZ = progress.regionZ() * RegionData.REGION_SIZE_BLOCKS
                + progress.subZ() * SubRegionPos.SUBREGION_SIZE_BLOCKS;

        AABB rangeBox = new AABB(
                subMinX - SubRegionPos.SUBREGION_SIZE_BLOCKS, level.getMinBuildHeight(), subMinZ - SubRegionPos.SUBREGION_SIZE_BLOCKS,
                subMinX + SubRegionPos.SUBREGION_SIZE_BLOCKS * 2, level.getMaxBuildHeight(), subMinZ + SubRegionPos.SUBREGION_SIZE_BLOCKS * 2);

        UUID missionId = progress.missionInstanceId();
        PillagerCannoneerEntity existingWb = resolveOrRebindExistingWallBreaker(level, rangeBox, missionId, now);

        List<AbstractTerrafrontPillager> candidates = level.getEntitiesOfClass(
                AbstractTerrafrontPillager.class,
                rangeBox,
                mob -> isEligibleMissionCaller(mob, progress));

        RegionData regions = RegionData.get(level);
        RegionData.SiegeCampaign siege = (regions != null) ? regions.getSiege(progress.regionX(), progress.regionZ()) : null;
        UUID participantFactionId = (regions != null && siege != null)
                ? CampaignPresenceTracker.resolveCampaignPlayerFactionId(regions, progress.regionX(), progress.regionZ(), siege)
                : null;
        PlayerFactionData factionData = PlayerFactionData.get(level);

        int eligibleCallerCount = 0;
        List<DistressedCaller> distressed = new ArrayList<>();
        Set<BlockPos> structureSet = new HashSet<>(progress.effectiveStructureBlocks());

        for (AbstractTerrafrontPillager mob : candidates) {
            if (findActiveBlastZoneContaining(level, mob.position()) != null) {
                continue;
            }

            DistressDestination dest = resolveDistressDestination(
                    level, progress, mob, participantFactionId, factionData);
            if (dest == null) {
                clearMobCounters(mob.getUUID());
                continue;
            }

            double horizDx = dest.chestVec().x - mob.getX();
            double horizDz = dest.chestVec().z - mob.getZ();
            double horizDistSq = horizDx * horizDx + horizDz * horizDz;
            if (horizDistSq > (MAX_CALLER_DIST_TO_DEST * MAX_CALLER_DIST_TO_DEST)
                    || !isNearOpenSky(level, mob.blockPosition())
                    || Math.abs(mob.getY() - dest.chestVec().y) > 4.5D) {
                clearMobCounters(mob.getUUID());
                continue;
            }

            eligibleCallerCount++;

            Path path = mob.getNavigation().createPath(dest.blockPos(), 0);
            boolean reachable = isPathPhysicallyReaching(level, mob, path, dest.blockPos(), dest.chestVec());
            if (reachable) {
                clearMobCounters(mob.getUUID());
                continue;
            }

            // Ranged units with clear line of sight can already engage without breaching
            if ((mob instanceof PillagerMarksmanEntity || mob instanceof PillagerRiflemanEntity)
                    && dest.targetPlayer() != null
                    && mob.getSensing().hasLineOfSight(dest.targetPlayer())) {
                clearMobCounters(mob.getUUID());
                continue;
            }

            Node endNode = (path != null) ? path.getEndNode() : null;
            if (endNode != null) {
                boolean nearBlockage = mob.position().distanceToSqr(endNode.x + 0.5D, endNode.y, endNode.z + 0.5D)
                        <= (NEAR_BLOCKAGE_RADIUS * NEAR_BLOCKAGE_RADIUS);
                if (!nearBlockage) {
                    continue;
                }
            } else {
                // No partial path: fall back to monotonic best-distance stall detection
                double currentDist = Math.sqrt(mob.position().distanceToSqr(dest.chestVec()));
                Double bestDist = BEST_DIST_BY_MOB.get(mob.getUUID());
                if (bestDist == null) {
                    BEST_DIST_BY_MOB.put(mob.getUUID(), currentDist);
                    continue;
                }
                if (hasNetClosingProgress(bestDist, currentDist, NET_CLOSING_PROGRESS_THRESHOLD)) {
                    BEST_DIST_BY_MOB.put(mob.getUUID(), currentDist);
                    BLOCKED_SECONDS_BY_MOB.remove(mob.getUUID());
                    continue;
                }
                BEST_DIST_BY_MOB.put(mob.getUUID(), Math.min(bestDist, currentDist));
            }
            BreachPlan plan = findBreachPlan(level, structureSet, mob, endNode, dest);
            if (plan == null) {
                BLOCKED_SECONDS_BY_MOB.remove(mob.getUUID());
                continue;
            }
            BLOCKED_SECONDS_BY_MOB.merge(mob.getUUID(), 1, Integer::sum);
            distressed.add(new DistressedCaller(mob, plan));
        }

        if (distressed.isEmpty()) {
            return;
        }

        int requiredBlockedSeconds = (eligibleCallerCount <= 2)
                ? SOLO_BLOCKED_SECONDS_THRESHOLD
                : MULTI_BLOCKED_SECONDS_THRESHOLD;
        List<DistressedCaller> readyDistressed = new ArrayList<>();
        for (DistressedCaller dc : distressed) {
            if (BLOCKED_SECONDS_BY_MOB.getOrDefault(dc.mob().getUUID(), 0) >= requiredBlockedSeconds) {
                readyDistressed.add(dc);
            }
        }

        boolean thresholdMet = (eligibleCallerCount <= 2)
                ? !readyDistressed.isEmpty()
                : readyDistressed.size() >= 2;
        if (!thresholdMet) {
            return;
        }

        // If a Wall-Breaker exists in an unloaded chunk, never spawn a duplicate
        UUID trackedId = MISSION_WALL_BREAKER.get(missionId);
        if (existingWb == null && trackedId != null) {
            BlockPos lastPos = MISSION_WALL_BREAKER_LAST_POS.get(missionId);
            if (lastPos == null || !level.hasChunkAt(lastPos)) {
                return;
            }
            MISSION_WALL_BREAKER.remove(missionId);
            MISSION_WALL_BREAKER_LAST_POS.remove(missionId);
            MISSION_RESPAWN_COOLDOWN.put(missionId, now + RESPAWN_COOLDOWN_TICKS);
            return;
        }

        if (existingWb != null) {
            MISSION_WALL_BREAKER_LAST_POS.put(missionId, existingWb.blockPosition().immutable());
            if (existingWb.hasActiveBreachOrder()
                    || (now - existingWb.getLastShotGameTime()) < POST_SHOT_COOLDOWN_TICKS) {
                return;
            }
        } else if (now < MISSION_RESPAWN_COOLDOWN.getOrDefault(missionId, 0L)) {
            return;
        }

        DistressedCaller chosen = selectBestCaller(readyDistressed);
        if (existingWb != null) {
            existingWb.assignBreachPlan(chosen.plan());
            playDistressCallSound(level, chosen.mob().blockPosition());
            Terrafront.LOGGER.info(
                    "[WallBreaker] Assigned existing Wall-Breaker in Region ({}, {}) Sub ({}, {}) to breach {} (thickness={}, {} blocked caller(s)).",
                    progress.regionX(), progress.regionZ(), progress.subX(), progress.subZ(),
                    chosen.plan().targetPos().toShortString(), chosen.plan().thickness(), readyDistressed.size());
        } else {
            PillagerCannoneerEntity spawned = spawnWallBreakerForMission(
                    level, progress, chosen.mob(), chosen.plan(), now);
            if (spawned == null) {
                return;
            }
            MISSION_WALL_BREAKER.put(missionId, spawned.getUUID());
            MISSION_WALL_BREAKER_LAST_POS.put(missionId, spawned.blockPosition().immutable());
            spawned.assignBreachPlan(chosen.plan());
            playDistressCallSound(level, chosen.mob().blockPosition());
            Terrafront.LOGGER.info(
                    "[WallBreaker] Deployed Wall-Breaker in Region ({}, {}) Sub ({}, {}) targeting {} (thickness={}, {} blocked caller(s)).",
                    progress.regionX(), progress.regionZ(), progress.subX(), progress.subZ(),
                    chosen.plan().targetPos().toShortString(), chosen.plan().thickness(), readyDistressed.size());
        }

        for (AbstractTerrafrontPillager mob : candidates) {
            clearMobCounters(mob.getUUID());
        }
    }

    private static void clearMobCounters(UUID uuid) {
        BLOCKED_SECONDS_BY_MOB.remove(uuid);
        BEST_DIST_BY_MOB.remove(uuid);
    }

    private static void playDistressCallSound(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.EVOKER_PREPARE_ATTACK, SoundSource.HOSTILE, 2.2F, 0.80F);
        level.playSound(null, pos, SoundEvents.VINDICATOR_CELEBRATE, SoundSource.HOSTILE, 2.4F, 0.78F);
    }

    @Nullable
    private static PillagerCannoneerEntity resolveOrRebindExistingWallBreaker(
            ServerLevel level, AABB rangeBox, UUID missionId, long now) {
        UUID trackedId = MISSION_WALL_BREAKER.get(missionId);
        if (trackedId != null) {
            Entity e = level.getEntity(trackedId);
            if (e instanceof PillagerCannoneerEntity c && c.isAlive() && c.isWallBreaker()) {
                MISSION_WALL_BREAKER_LAST_POS.put(missionId, c.blockPosition().immutable());
                return c;
            }
            if (e != null && !e.isAlive()) {
                MISSION_WALL_BREAKER.remove(missionId);
                MISSION_WALL_BREAKER_LAST_POS.remove(missionId);
                MISSION_RESPAWN_COOLDOWN.put(missionId, now + RESPAWN_COOLDOWN_TICKS);
                return null;
            }
            return null; // Unloaded or temporarily absent; caller checks lastPos chunk loadedness
        }

        // Re-bind after world reload from persistent missionInstanceId
        List<PillagerCannoneerEntity> found = level.getEntitiesOfClass(
                PillagerCannoneerEntity.class,
                rangeBox,
                c -> c.isAlive() && c.isWallBreaker()
                        && c.getPersistentData().hasUUID("missionInstanceId")
                        && missionId.equals(c.getPersistentData().getUUID("missionInstanceId")));
        if (!found.isEmpty()) {
            PillagerCannoneerEntity rebound = found.get(0);
            MISSION_WALL_BREAKER.put(missionId, rebound.getUUID());
            MISSION_WALL_BREAKER_LAST_POS.put(missionId, rebound.blockPosition().immutable());
            return rebound;
        }
        return null;
    }

    private static boolean isNearOpenSky(ServerLevel level, BlockPos pos) {
        BlockPos above = pos.above(2);
        if (level.canSeeSky(above)) {
            return true;
        }
        int[][] offsets = { { 2, 0 }, { -2, 0 }, { 0, 2 }, { 0, -2 } };
        for (int[] off : offsets) {
            BlockPos side = above.offset(off[0], 0, off[1]);
            if (level.hasChunkAt(side) && level.canSeeSky(side)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBetterBreachCandidate(
            BreachPlan cand, int candCluster, int candYDiff,
            BreachPlan best, int bestCluster, int bestYDiff) {
        if (cand.playerPlacedWall() != best.playerPlacedWall()) {
            return cand.playerPlacedWall();
        }
        if (candCluster != bestCluster) {
            return candCluster > bestCluster;
        }
        if (cand.thickness() != best.thickness()) {
            return cand.thickness() < best.thickness();
        }
        return candYDiff < bestYDiff;
    }

    private static DistressedCaller selectBestCaller(List<DistressedCaller> readyDistressed) {
        DistressedCaller best = readyDistressed.get(0);
        int bestClusterCount = -1;
        int bestYDiff = Integer.MAX_VALUE;

        for (DistressedCaller candidate : readyDistressed) {
            BlockPos bp = candidate.plan().targetPos();
            int count = 0;
            for (DistressedCaller other : readyDistressed) {
                if (other.mob().position().distanceToSqr(bp.getX() + 0.5D, bp.getY(), bp.getZ() + 0.5D) <= 36.0D) {
                    count++;
                }
            }
            int yDiff = Math.abs(candidate.plan().footY() - candidate.mob().getBlockY());
            if (bestClusterCount < 0
                    || isBetterBreachCandidate(candidate.plan(), count, yDiff, best.plan(), bestClusterCount, bestYDiff)) {
                best = candidate;
                bestClusterCount = count;
                bestYDiff = yDiff;
            }
        }
        return best;
    }

    /**
     * Strict caller filter: only melee/advancing scripted mission entities owned by {@code progress}
     * (never ambient roamers, HQ patrols, static garrisons, or ranged units).
     */
    private static boolean isEligibleMissionCaller(AbstractTerrafrontPillager mob, ActiveSubRegionProgress progress) {
        if (!mob.isAlive()
                || mob instanceof PillagerAlchemistEntity
                || mob instanceof PillagerRapidbowEntity
                || mob instanceof PillagerCannoneerEntity) {
            return false;
        }
        CompoundTag data = mob.getPersistentData();
        if (data.getBoolean("terrafront_garrison") || mob.getTags().contains("terrafront_garrison")
                || data.getBoolean("isAttackRoamer") || mob.getTags().contains("terrafront_attack_roamer")
                || data.getBoolean("isHQSquadMob") || mob.getTags().contains("terrafront_hq_patrol")
                || data.getBoolean("terrafront_arctic_sniper") || mob.getTags().contains("terrafront_arctic_sniper")
                || data.getBoolean("terrafront_no_wall_breaker") || mob.getTags().contains("terrafront_no_wall_breaker")
                || mob.getTags().contains("terrafront_ambush_scout")
                || data.getBoolean("terrafront_deck_contained")
                || data.getBoolean("terrafront_tower_sniper") || mob.getTags().contains("terrafront_tower_sniper")
                || data.getBoolean("terrafront_stationary_sniper") || mob.getTags().contains("terrafront_stationary_sniper")) {
            return false;
        }
        boolean hasAdvanceGoal = false;
        boolean hasPostGuardGoal = false;
        for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
            var g = wg.getGoal();
            if (g instanceof TrenchGarrisonLeashGoal
                    || g instanceof CircularCourtyardLeashGoal
                    || g instanceof StationaryAmbushScoutGoal
                    || g instanceof TowerCornerPatrolScoutGoal
                    || g instanceof AlchemistCompoundSupportGoal
                    || g instanceof ScoutAmbushGoal
                    || g instanceof ArcticSniperHuntGoal) {
                return false;
            }
            if (g instanceof AdvanceToLocationGoal) {
                hasAdvanceGoal = true;
            } else if (g instanceof MissionPostGuardGoal) {
                hasPostGuardGoal = true;
            }
        }
        boolean isAssaultWave = data.getBoolean("terrafront_assault_wave") || mob.getTags().contains("terrafront_assault_wave");
        if (hasPostGuardGoal && !hasAdvanceGoal && !isAssaultWave) {
            return false;
        }
        if ((data.getBoolean("isScoutMob") || mob instanceof PillagerScoutEntity) && !data.getBoolean("isMissionMob")) {
            return false;
        }
        // Strict ownership binding so overlapping adjacent missions never double-scan the same unit
        boolean matchesInstance = data.hasUUID("missionInstanceId")
                && progress.missionInstanceId().equals(data.getUUID("missionInstanceId"));
        boolean matchesHuntOrigin = progress.missionType().isEliminateHostiles()
                && SubregionPatrolManager.isActiveHuntSquadMob(mob.getUUID())
                && data.getInt("originRegionX") == progress.regionX()
                && data.getInt("originRegionZ") == progress.regionZ()
                && data.getInt("originSubX") == progress.subX()
                && data.getInt("originSubZ") == progress.subZ();
        if (!matchesInstance && !matchesHuntOrigin) {
            return false;
        }
        if (data.getBoolean("isPatrolMob") || mob.getTags().contains("terrafront_patrol")) {
            return matchesHuntOrigin;
        }
        return data.getBoolean("isMissionMob") || mob.getTags().contains("terrafront_mission") || matchesHuntOrigin;
    }

    @Nullable
    private static DistressDestination resolveDistressDestination(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            AbstractTerrafrontPillager mob,
            @Nullable UUID participantFactionId,
            @Nullable PlayerFactionData factionData) {

        if (mob.getTarget() instanceof ServerPlayer tp && tp.isAlive() && !tp.isSpectator()) {
            return new DistressDestination(
                    tp.blockPosition(),
                    tp.position().add(0.0D, 1.0D, 0.0D),
                    tp.getEyePosition(),
                    tp);
        }

        boolean isAssaultWave = mob.getPersistentData().getBoolean("terrafront_assault_wave")
                || mob.getTags().contains("terrafront_assault_wave")
                || mob.getTags().contains("terrafront_defense_invader");
        boolean isPlayerHomingMission = progress.missionType() == MissionType.DEFEAT_INVADING_FORCES
                || isAssaultWave
                || SubregionPatrolManager.isActiveHuntSquadMob(mob.getUUID());

        if (mob.hasRecentDirectPlayerContact(level, RECENT_AGGRO_MEMORY_TICKS)) {
            ServerPlayer recentAggro = mob.getRecentAggroedPlayer(level, RECENT_AGGRO_MEMORY_TICKS);
            if (recentAggro != null) {
                return new DistressDestination(
                        recentAggro.blockPosition(),
                        recentAggro.position().add(0.0D, 1.0D, 0.0D),
                        recentAggro.getEyePosition(),
                        recentAggro);
            }
        }

        if (isPlayerHomingMission) {
            ServerPlayer closest = findClosestParticipatingPlayer(
                    level, progress, mob, participantFactionId, factionData);
            if (closest != null) {
                return new DistressDestination(
                        closest.blockPosition(),
                        closest.position().add(0.0D, 1.0D, 0.0D),
                        closest.getEyePosition(),
                        closest);
            }
            return null;
        }

        for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
            if (wg.getGoal() instanceof AdvanceToLocationGoal advance) {
                int gx = advance.getTargetX();
                int gz = advance.getTargetZ();
                double horizSq = (gx + 0.5D - mob.getX()) * (gx + 0.5D - mob.getX())
                        + (gz + 0.5D - mob.getZ()) * (gz + 0.5D - mob.getZ());
                if (horizSq <= 16.0D) {
                    return null;
                }
                int gy = resolveGoalY(level, progress, advance, gx, gz);
                BlockPos blockPos = new BlockPos(gx, gy, gz);
                return new DistressDestination(
                        blockPos,
                        new Vec3(gx + 0.5D, gy + 1.0D, gz + 0.5D),
                        new Vec3(gx + 0.5D, gy + 1.6D, gz + 0.5D),
                        null);
            }
        }

        return null;
    }

    private static int resolveGoalY(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            AdvanceToLocationGoal advance,
            int gx, int gz) {
        if (advance.getTargetY() != Integer.MIN_VALUE) {
            return advance.getTargetY();
        }
        BlockPos anchor = progress.missionSiteAnchor();
        if (anchor != null) {
            int dx = gx - anchor.getX();
            int dz = gz - anchor.getZ();
            if (dx * dx + dz * dz <= 256) {
                return anchor.getY();
            }
        }
        int dryY = EnemyEncounterSpawner.findDryLandSurfaceY(level, gx, gz);
        if (dryY != Integer.MIN_VALUE) {
            return dryY;
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, gx, gz);
    }

    @Nullable
    private static ServerPlayer findClosestParticipatingPlayer(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            AbstractTerrafrontPillager mob,
            @Nullable UUID participantFactionId,
            @Nullable PlayerFactionData factionData) {
        ServerPlayer closest = null;
        double closestDistSq = Double.MAX_VALUE;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) {
                continue;
            }
            if (!CampaignPresenceTracker.isPlayerIn3x3SubRegionRange(
                    sp, progress.regionX(), progress.regionZ(), progress.subX(), progress.subZ())) {
                int spRX = Math.floorDiv(sp.getBlockX(), RegionData.REGION_SIZE_BLOCKS);
                int spRZ = Math.floorDiv(sp.getBlockZ(), RegionData.REGION_SIZE_BLOCKS);
                if (spRX != progress.regionX() || spRZ != progress.regionZ()) {
                    continue;
                }
            }
            if (participantFactionId != null && factionData != null) {
                PlayerFaction pf = factionData.getFactionByPlayer(sp.getUUID());
                if (pf == null || !participantFactionId.equals(pf.getId())) {
                    continue;
                }
            }
            double distSq = mob.distanceToSqr(sp);
            if (distSq < closestDistSq) {
                closestDistSq = distSq;
                closest = sp;
            }
        }
        return closest;
    }

    /**
     * A* end-node raycast probe: relies on A* {@code !reachable} for true horizontal-path detection,
     * finds the exact struck non-protected barrier block within {@value #NEAR_BLOCKAGE_RADIUS}m,
     * and verifies open space (or destination) within {@value #MAX_WALL_THICKNESS_PROBE} blocks behind it.
     */
    @Nullable
    private static BreachPlan findBreachPlan(
            ServerLevel level,
            Set<BlockPos> structureBlocks,
            AbstractTerrafrontPillager mob,
            @Nullable Node endNode,
            DistressDestination dest) {

        int anchorX = (endNode != null) ? endNode.x : mob.getBlockX();
        int anchorZ = (endNode != null) ? endNode.z : mob.getBlockZ();
        int rawY = (endNode != null) ? endNode.y : mob.getBlockY();
        int footY = Math.clamp(rawY, mob.getBlockY() - 1, mob.getBlockY() + 1);

        double dx = dest.chestVec().x - (anchorX + 0.5D);
        double dz = dest.chestVec().z - (anchorZ + 0.5D);
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz < 0.01D) {
            return null;
        }
        double dirX = dx / horiz;
        double dirZ = dz / horiz;

        Vec3 chestStart = new Vec3(anchorX + 0.5D, footY + 1.0D, anchorZ + 0.5D);
        BlockHitResult hit = level.clip(new ClipContext(
                chestStart, dest.chestVec(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        if (hit.getType() != HitResult.Type.BLOCK) {
            Vec3 eyeStart = new Vec3(anchorX + 0.5D, footY + 1.6D, anchorZ + 0.5D);
            hit = level.clip(new ClipContext(
                    eyeStart, dest.eyeVec(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        }
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }

        BlockPos hitPos = hit.getBlockPos().immutable();
        double hitDx = (hitPos.getX() + 0.5D) - (anchorX + 0.5D);
        double hitDz = (hitPos.getZ() + 0.5D) - (anchorZ + 0.5D);
        if ((hitDx * hitDx + hitDz * hitDz) > (NEAR_BLOCKAGE_RADIUS * NEAR_BLOCKAGE_RADIUS)
                || hitPos.getY() < footY
                || !level.hasChunkAt(hitPos)) {
            return null;
        }

        BlockState hitState = level.getBlockState(hitPos);
        if (CannonBombEntity.isProtectedWallBreakerBlock(level, hitPos, hitState, null)) {
            return null;
        }

        // Confirm walkable open space (or destination arrival) behind the barrier within 1..MAX_WALL_THICKNESS_PROBE blocks
        int thickness = -1;
        for (int ahead = 1; ahead <= MAX_WALL_THICKNESS_PROBE; ahead++) {
            int bx = (int) Math.round(hitPos.getX() + dirX * ahead);
            int bz = (int) Math.round(hitPos.getZ() + dirZ * ahead);
            double destDx = bx - dest.blockPos().getX();
            double destDz = bz - dest.blockPos().getZ();
            if ((destDx * destDx + destDz * destDz) <= 4.0D
                    || hasWalkableAtAnyStep(level, bx, bz, footY)) {
                thickness = ahead;
                break;
            }
        }
        if (thickness < 0) {
            return null; // Solid hill, mountain, or deep underground wall
        }

        // Prefer waist height (footY + 1) unless hitPos is player-placed and preferred is a structure block
        boolean hitIsPlayerPlaced = !structureBlocks.contains(hitPos);
        BlockPos preferred = new BlockPos(hitPos.getX(), Math.max(footY + 1, hitPos.getY()), hitPos.getZ());
        BlockPos targetPos = hitPos;
        if (!preferred.equals(hitPos) && level.hasChunkAt(preferred)) {
            BlockState prefState = level.getBlockState(preferred);
            boolean prefIsPlayerPlaced = !structureBlocks.contains(preferred);
            if (!prefState.isAir()
                    && !CannonBombEntity.isProtectedWallBreakerBlock(level, preferred, prefState, null)
                    && (!hitIsPlayerPlaced || prefIsPlayerPlaced)) {
                targetPos = preferred.immutable();
            }
        }
        boolean playerPlacedWall = !structureBlocks.contains(targetPos);
        return new BreachPlan(targetPos, footY, dirX, dirZ, thickness, playerPlacedWall);
    }

    private static boolean hasWalkableAtAnyStep(ServerLevel level, int x, int z, int refFootY) {
        for (int dy = -2; dy <= 2; dy++) {
            BlockPos feet = new BlockPos(x, refFootY + dy, z);
            if (!level.hasChunkAt(feet)) {
                return false;
            }
            BlockPos floor = feet.below();
            BlockPos head = feet.above();
            if (level.getBlockState(floor).blocksMotion()
                    && level.getFluidState(floor).isEmpty()
                    && !level.getBlockState(feet).blocksMotion()
                    && level.getFluidState(feet).isEmpty()
                    && !level.getBlockState(head).blocksMotion()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPathPhysicallyReaching(
            ServerLevel level,
            AbstractTerrafrontPillager mob,
            @Nullable Path path,
            BlockPos destBlock,
            Vec3 destChestVec) {

        if (path == null || !path.canReach()) {
            return false;
        }
        Node endNode = path.getEndNode();
        if (endNode == null) {
            return false;
        }

        double dx = (endNode.x + 0.5D) - (destBlock.getX() + 0.5D);
        double dz = (endNode.z + 0.5D) - (destBlock.getZ() + 0.5D);
        int dy = Math.abs(endNode.y - destBlock.getY());
        if (dx * dx + dz * dz > 1.5D * 1.5D || dy > 2) {
            return false;
        }

        Vec3 endPos = new Vec3(endNode.x + 0.5D, endNode.y + 1.0D, endNode.z + 0.5D);
        BlockHitResult finalStep = level.clip(new ClipContext(
                endPos, destChestVec, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        return finalStep.getType() != HitResult.Type.BLOCK;
    }

    @Nullable
    private static PillagerCannoneerEntity spawnWallBreakerForMission(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            AbstractTerrafrontPillager caller,
            BreachPlan plan,
            long now) {

        PillagerCannoneerEntity wb = ModEntities.PILLAGER_CANNONEER.get().create(level);
        if (wb == null) {
            return null;
        }

        double nx = -plan.dirX();
        double nz = -plan.dirZ();

        BlockPos spawnPos = null;
        for (int attempt = 0; attempt < 10; attempt++) {
            double dist = 10.0D + level.getRandom().nextDouble() * 4.0D;
            double lateral = (level.getRandom().nextDouble() - 0.5D) * 6.0D;
            int candX = (int) Math.round(caller.getX() + nx * dist - nz * lateral);
            int candZ = (int) Math.round(caller.getZ() + nz * dist + nx * lateral);
            if (!level.hasChunk(candX >> 4, candZ >> 4)) {
                continue;
            }
            int candY = EnemyEncounterSpawner.findDryLandSurfaceY(level, candX, candZ);
            if (candY != Integer.MIN_VALUE) {
                spawnPos = new BlockPos(candX, candY, candZ);
                break;
            }
        }
        if (spawnPos == null) {
            int fallbackX = caller.getBlockX();
            int fallbackZ = caller.getBlockZ();
            int fallbackY = EnemyEncounterSpawner.findDryLandSurfaceY(level, fallbackX, fallbackZ);
            if (fallbackY == Integer.MIN_VALUE) {
                fallbackY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fallbackX, fallbackZ);
            }
            spawnPos = new BlockPos(fallbackX, Math.max(level.getMinBuildHeight() + 1, fallbackY), fallbackZ);
        }

        wb.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D,
                level.getRandom().nextFloat() * 360.0F, 0.0F);
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(
                wb, level, level.getCurrentDifficultyAt(spawnPos), MobSpawnType.EVENT, null);

        wb.setWallBreaker(true);
        wb.addTag("terrafront_mission");
        wb.addTag("terrafront_wall_breaker");
        wb.getPersistentData().putBoolean("isMissionMob", true);
        wb.getPersistentData().putBoolean("preventActiveDespawn", true);
        wb.getPersistentData().putUUID("missionInstanceId", progress.missionInstanceId());
        wb.getPersistentData().putInt("originRegionX", progress.regionX());
        wb.getPersistentData().putInt("originRegionZ", progress.regionZ());
        wb.getPersistentData().putInt("originSubX", progress.subX());
        wb.getPersistentData().putInt("originSubZ", progress.subZ());
        wb.getPersistentData().putInt("faction", Faction.PILLAGER_CONQUERORS.id());
        wb.getPersistentData().putString("targetRoleName", "CANNONEER");
        wb.getPersistentData().putLong("spawnGameTime", now);

        // After finishing its breach order, advance naturally with the mission squad
        for (WrappedGoal wg : caller.goalSelector.getAvailableGoals()) {
            if (wg.getGoal() instanceof AdvanceToLocationGoal adv) {
                wb.goalSelector.addGoal(3, new AdvanceToLocationGoal(wb, adv.getTargetX(), adv.getTargetZ(), 1.0D));
                break;
            }
        }
        if (wb.goalSelector.getAvailableGoals().stream().noneMatch(g -> g.getGoal() instanceof AdvanceToLocationGoal)
                && progress.missionSiteAnchor() != null) {
            BlockPos site = progress.missionSiteAnchor();
            wb.goalSelector.addGoal(3, new AdvanceToLocationGoal(wb, site.getX(), site.getZ(), 1.0D));
        }

        if (!level.addFreshEntity(wb)) {
            return null;
        }

        MissionEntityTracker.registerMissionMob(
                wb, progress.missionInstanceId(),
                progress.regionX(), progress.regionZ(),
                progress.subX(), progress.subZ(),
                Faction.PILLAGER_CONQUERORS);
        progress.trackedEntityUuids().add(wb.getUUID());
        return wb;
    }
}
