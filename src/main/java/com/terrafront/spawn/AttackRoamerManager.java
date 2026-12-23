package com.terrafront.spawn;

import com.terrafront.Terrafront;
import com.terrafront.ai.goal.combat.AdvanceToLocationGoal;
import com.terrafront.ai.goal.combat.HoldGroundGoal;
import com.terrafront.ai.strategy.FrontlineShape;
import com.terrafront.entity.AlliedFactionHelper;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages Attack Roamer squads for active Pillager siege campaigns.
 *
 * Directs squads to spawn at random points along attacking borders and advance in formation
 * toward the closest point on the dynamically calculated frontline shape, spreading out to hold an 8x8 area.
 *
 * Features:
 *   - Continuous timer-based squad spawning (every 12 seconds) up to a concurrent squad cap of 6.
 *   - Each spawn adds 1 squad to the active total.
 *   - When >= 75% of a squad is eliminated (<= 25% alive), the squad is marked as wiped and removed,
 *     deducting 1 from the active total to open capacity for future wave spawns.
 *   - On defense conclusion (siege expired, defended, or conquered), all leftover squad mobs enter a terminal
 *     dispersal state (distant mobs > 64 blocks despawn immediately; nearby mobs <= 64 blocks disperse one-by-one with POOF particles).
 */
public final class AttackRoamerManager {

    /** How often (in server ticks) squad lifecycle evaluation runs (30 ticks = 1.5s). */
    private static final int EVAL_INTERVAL_TICKS = 30;

    /** Interval in ticks between squad spawns during an active siege (240 ticks = 12.0s). */
    public static final long SQUAD_SPAWN_INTERVAL_TICKS = 240L;

    /** Maximum concurrent active squads allowed in a single besieged region. */
    public static final int MAX_CONCURRENT_SQUADS = 6;

    /** Distance threshold in blocks beyond which terminal squad mobs despawn immediately. */
    public static final double TERMINAL_DESPAWN_RADIUS_SQ = 64.0D * 64.0D;

    /** Holding box half-extent around selected frontline goal spot (8x8 holding area). */
    private static final double GOAL_BOX_HALF_EXTENT = 4.0D;

    /** Minimum horizontal separation between concurrent active squad frontline goals in the same region. */
    public static final double MIN_GOAL_SEPARATION_BLOCKS = 24.0D;
    private static final double MIN_GOAL_SEPARATION_SQ = MIN_GOAL_SEPARATION_BLOCKS * MIN_GOAL_SEPARATION_BLOCKS;

    private static volatile UUID SESSION_ID = UUID.randomUUID();

    public static UUID getSessionId() {
        return SESSION_ID;
    }

    public static final class ActiveSquad {
        private final UUID squadId;
        private int initialSize;
        private final List<UUID> memberUuids;
        private final long spawnGameTime;
        private final int goalX;
        private final int goalZ;
        private final int targetSubX;
        private final int targetSubZ;
        private final ManagedSquadLifecycle.ChaseLeashState chaseLeash = new ManagedSquadLifecycle.ChaseLeashState();
        private volatile boolean retired = false;

        public ActiveSquad(UUID squadId, int initialSize, List<UUID> memberUuids, long spawnGameTime, int goalX, int goalZ) {
            this(squadId, initialSize, memberUuids, spawnGameTime, goalX, goalZ,
                    Math.floorMod(Math.floorDiv(goalX, com.terrafront.region.SubRegionPos.SUBREGION_SIZE_BLOCKS), 2),
                    Math.floorMod(Math.floorDiv(goalZ, com.terrafront.region.SubRegionPos.SUBREGION_SIZE_BLOCKS), 2));
        }

        public ActiveSquad(UUID squadId, int initialSize, List<UUID> memberUuids, long spawnGameTime,
                           int goalX, int goalZ, int targetSubX, int targetSubZ) {
            this.squadId = squadId;
            this.initialSize = initialSize;
            this.memberUuids = new CopyOnWriteArrayList<>(memberUuids);
            this.spawnGameTime = spawnGameTime;
            this.goalX = goalX;
            this.goalZ = goalZ;
            this.targetSubX = targetSubX;
            this.targetSubZ = targetSubZ;
        }

        public UUID squadId() { return squadId; }
        public int initialSize() { return initialSize; }
        public void setInitialSize(int initialSize) { this.initialSize = initialSize; }
        public List<UUID> memberUuids() { return memberUuids; }
        public int goalX() { return goalX; }
        public int goalZ() { return goalZ; }
        public int targetSubX() { return targetSubX; }
        public int targetSubZ() { return targetSubZ; }
        public long spawnGameTime() { return spawnGameTime; }
        public boolean isRetired() { return retired; }
        public void markRetired() { this.retired = true; }

        public boolean isWithinSoftLeash(LivingEntity target) {
            if (target == null) return true;
            return ManagedSquadLifecycle.isWithinBoxLeash(
                    target.getX(), target.getZ(),
                    goalX - GOAL_BOX_HALF_EXTENT, goalX + GOAL_BOX_HALF_EXTENT,
                    goalZ - GOAL_BOX_HALF_EXTENT, goalZ + GOAL_BOX_HALF_EXTENT,
                    ManagedSquadLifecycle.BORDER_SOFT_LEASH_BLOCKS);
        }

        public boolean isWithinHardLeash(LivingEntity target) {
            if (target == null) return true;
            return ManagedSquadLifecycle.isWithinBoxLeash(
                    target.getX(), target.getZ(),
                    goalX - GOAL_BOX_HALF_EXTENT, goalX + GOAL_BOX_HALF_EXTENT,
                    goalZ - GOAL_BOX_HALF_EXTENT, goalZ + GOAL_BOX_HALF_EXTENT,
                    ManagedSquadLifecycle.BORDER_HARD_LEASH_BLOCKS);
        }

        public boolean shouldSuppressTargetAcquisition(Level level, LivingEntity mob, LivingEntity newTarget) {
            if (level == null || newTarget == null) return false;
            return chaseLeash.shouldSuppressTargetAcquisition(
                    mob, newTarget, level.getGameTime(),
                    isWithinSoftLeash(newTarget), isWithinHardLeash(newTarget));
        }

        public synchronized void enforceChaseLeash(ServerLevel level, long gameTime) {
            boolean disengaged = chaseLeash.enforceChaseLeash(
                    getLivingMobs(level),
                    null,
                    gameTime,
                    EVAL_INTERVAL_TICKS,
                    this::isWithinSoftLeash,
                    this::isWithinHardLeash,
                    null);
            if (disengaged) {
                Terrafront.LOGGER.debug("[ATTACK ROAMER] Squad {} exceeded goal-spot leash; returning to ({}, {}).", squadId, goalX, goalZ);
            }
        }

        public int countLiving(ServerLevel level) {
            int living = 0;
            for (UUID id : memberUuids) {
                Entity entity = level.getEntity(id);
                if (entity instanceof Mob mob && mob.isAlive()) {
                    living++;
                }
            }
            return living;
        }

        public boolean isWiped(ServerLevel level) {
            boolean anyChunkLoaded = false;
            int living = 0;
            for (UUID id : memberUuids) {
                Entity entity = level.getEntity(id);
                if (entity instanceof Mob mob) {
                    anyChunkLoaded = true;
                    if (mob.isAlive()) {
                        living++;
                    }
                }
            }
            if (!anyChunkLoaded) {
                return false;
            }
            int threshold = Math.max(1, (int) Math.floor(initialSize * 0.25D));
            return living <= threshold;
        }

        public List<Mob> getLivingMobs(ServerLevel level) {
            List<Mob> living = new ArrayList<>();
            for (UUID id : memberUuids) {
                Entity entity = level.getEntity(id);
                if (entity instanceof Mob mob && mob.isAlive()) {
                    living.add(mob);
                }
            }
            return living;
        }
    }

    /** Active squads per siege region: RegionKey -> List of ActiveSquads */
    private static final Map<Long, List<ActiveSquad>> ACTIVE_SQUADS_BY_REGION = new ConcurrentHashMap<>();

    /** Fast lookup by squad ID */
    private static final Map<UUID, ActiveSquad> SQUAD_BY_ID = new ConcurrentHashMap<>();

    /** Reverse index from living Attack Roamer mob UUID to owning ActiveSquad */
    private static final Map<UUID, ActiveSquad> MOB_TO_SQUAD = new ConcurrentHashMap<>();

    /** Terminal squads from concluded sieges awaiting staggered dispersal: RegionKey -> List of ActiveSquads */
    private static final Map<Long, List<ActiveSquad>> TERMINAL_SQUADS_BY_REGION = new ConcurrentHashMap<>();

    /** Last spawn game time per siege region: RegionKey -> gameTime */
    private static final Map<Long, Long> LAST_SPAWN_TIME_BY_REGION = new ConcurrentHashMap<>();

    private AttackRoamerManager() {
    }

    public static void resetSessionState() {
        ACTIVE_SQUADS_BY_REGION.clear();
        SQUAD_BY_ID.clear();
        MOB_TO_SQUAD.clear();
        TERMINAL_SQUADS_BY_REGION.clear();
        LAST_SPAWN_TIME_BY_REGION.clear();
        lastTerminalDispersalTick = 0L;
        SESSION_ID = UUID.randomUUID();
    }

    public static ActiveSquad getSquadForMob(UUID mobUuid) {
        return mobUuid != null ? MOB_TO_SQUAD.get(mobUuid) : null;
    }

    public static List<ActiveSquad> getActiveSquadsForSubRegion(int rx, int rz, int sx, int sz) {
        List<ActiveSquad> squads = ACTIVE_SQUADS_BY_REGION.get(ChunkPos.asLong(rx, rz));
        if (squads == null || squads.isEmpty()) {
            return List.of();
        }
        List<ActiveSquad> matching = new ArrayList<>();
        for (ActiveSquad squad : squads) {
            if (squad != null && !squad.isRetired() && squad.targetSubX() == sx && squad.targetSubZ() == sz) {
                matching.add(squad);
            }
        }
        return matching;
    }

    /**
     * Spawns a new Attack Roamer squad targeting {@code (rx, rz, sx, sz)}, registers it as active,
     * and returns the squad (or {@code null} if no valid dry-land border/goal was found).
     */
    public static ActiveSquad spawnSquadForSubRegion(
            ServerLevel level,
            RegionData regions,
            int rx, int rz,
            int sx, int sz,
            RegionData.SiegeCampaign campaign) {
        if (level == null || regions == null || campaign == null) {
            return null;
        }
        if (campaign.attacker() != Faction.PILLAGER_CONQUERORS) {
            return null;
        }
        long regionKey = ChunkPos.asLong(rx, rz);
        List<ActiveSquad> squads = ACTIVE_SQUADS_BY_REGION.computeIfAbsent(regionKey, k -> new CopyOnWriteArrayList<>());
        ActiveSquad newSquad = spawnNewSquadForSiege(level, regions, rx, rz, sx, sz, campaign, squads);
        if (newSquad != null) {
            squads.add(newSquad);
            LAST_SPAWN_TIME_BY_REGION.put(regionKey, level.getGameTime());
        }
        return newSquad;
    }

    /**
     * Retires all active Attack Roamer squads targeting {@code (rx, rz, sx, sz)} and moves them
     * into staggered terminal dispersal.
     */
    public static void disperseSubRegionSquads(ServerLevel level, int rx, int rz, int sx, int sz) {
        long regionKey = ChunkPos.asLong(rx, rz);
        List<ActiveSquad> squads = ACTIVE_SQUADS_BY_REGION.get(regionKey);
        if (squads == null || squads.isEmpty()) {
            return;
        }
        List<ActiveSquad> toRetire = new ArrayList<>();
        for (ActiveSquad squad : squads) {
            if (squad != null && squad.targetSubX() == sx && squad.targetSubZ() == sz) {
                squad.markRetired();
                SQUAD_BY_ID.remove(squad.squadId(), squad);
                for (UUID id : squad.memberUuids()) {
                    MOB_TO_SQUAD.remove(id, squad);
                }
                toRetire.add(squad);
            }
        }
        if (!toRetire.isEmpty()) {
            squads.removeAll(toRetire);
            TERMINAL_SQUADS_BY_REGION.computeIfAbsent(regionKey, k -> new CopyOnWriteArrayList<>()).addAll(toRetire);
            if (squads.isEmpty()) {
                ACTIVE_SQUADS_BY_REGION.remove(regionKey, squads);
            }
        }
    }

    public static void attachOrRehydrateGoals(Mob mob, int destX, int destZ) {
        ManagedSquadLifecycle.stripRandomStrollGoals(mob);

        boolean hasAdvance = mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.getGoal() instanceof AdvanceToLocationGoal);
        if (!hasAdvance) {
            mob.goalSelector.addGoal(2, new AdvanceToLocationGoal(mob, destX, destZ, 0.7D));
        }

        boolean hasHold = mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.getGoal() instanceof HoldGroundGoal);
        if (!hasHold) {
            mob.goalSelector.addGoal(3, new HoldGroundGoal(mob, destX, destZ));
        }

        boolean hasTarget = mob.targetSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.getGoal() instanceof NearestAttackableTargetGoal<?>);
        if (!hasTarget) {
            mob.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(mob, Player.class, true));
        }
    }

    public static boolean onManagedMobJoin(Mob mob, ServerLevel level) {
        CompoundTag data = mob.getPersistentData();
        if (!data.getBoolean("isAttackRoamer") && !mob.getTags().contains("terrafront_attack_roamer")) {
            return false;
        }
        if (!ManagedSquadLifecycle.isSessionMobEligible(mob, level, SESSION_ID) || !data.hasUUID("squadId")) {
            return true;
        }
        ActiveSquad squad = SQUAD_BY_ID.get(data.getUUID("squadId"));
        if (squad == null || squad.isRetired()) {
            return true;
        }
        int destX = data.getInt("destPosX");
        int destZ = data.getInt("destPosZ");
        attachOrRehydrateGoals(mob, destX, destZ);
        MOB_TO_SQUAD.put(mob.getUUID(), squad);
        return false;
    }

    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity entity = event.getEntity();
        LivingEntity newTarget = event.getNewAboutToBeSetTarget();
        if (entity == null || newTarget == null || entity.level().isClientSide()) {
            return;
        }
        ActiveSquad squad = MOB_TO_SQUAD.get(entity.getUUID());
        if (squad != null && squad.shouldSuppressTargetAcquisition(entity.level(), entity, newTarget)) {
            event.setNewAboutToBeSetTarget(null);
            event.setCanceled(true);
        }
    }

    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob)) return;
        if (!ManagedSquadLifecycle.shouldDestroyRemoval(mob)) return;
        UUID removedId = mob.getUUID();
        ActiveSquad squad = MOB_TO_SQUAD.remove(removedId);
        if (squad != null) {
            squad.memberUuids().remove(removedId);
        }
    }

    public static void onMobDespawn(MobDespawnEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Mob mob = event.getEntity();
        if (!mob.getPersistentData().getBoolean("isAttackRoamer")) return;
        ManagedSquadLifecycle.denyDespawnWithinRadius(event, level, mob, false);
    }

    private static long lastTerminalDispersalTick = 0L;

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null) {
            return;
        }

        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            ACTIVE_SQUADS_BY_REGION.clear();
            TERMINAL_SQUADS_BY_REGION.clear();
            SQUAD_BY_ID.clear();
            MOB_TO_SQUAD.clear();
            LAST_SPAWN_TIME_BY_REGION.clear();
            return;
        }

        long gameTime = level.getGameTime();
        if (gameTime % EVAL_INTERVAL_TICKS != 0) {
            return;
        }

        RegionData regions = RegionData.get(level);
        Map<Long, RegionData.SiegeCampaign> activeSieges = regions.getActiveSieges();

        List<ServerPlayer> players = level.players();

        // 1. Detect concluded sieges and transfer active squads to terminal dispersal
        Set<Long> concludedRegions = new HashSet<>();
        for (Long regionKey : ACTIVE_SQUADS_BY_REGION.keySet()) {
            if (!activeSieges.containsKey(regionKey)) {
                concludedRegions.add(regionKey);
            }
        }
        for (Long regionKey : concludedRegions) {
            List<ActiveSquad> squads = ACTIVE_SQUADS_BY_REGION.remove(regionKey);
            LAST_SPAWN_TIME_BY_REGION.remove(regionKey);
            if (squads != null && !squads.isEmpty()) {
                for (ActiveSquad s : squads) {
                    s.markRetired();
                    SQUAD_BY_ID.remove(s.squadId(), s);
                    for (UUID id : s.memberUuids()) {
                        MOB_TO_SQUAD.remove(id, s);
                    }
                }
                TERMINAL_SQUADS_BY_REGION.computeIfAbsent(regionKey, k -> new CopyOnWriteArrayList<>()).addAll(squads);
                Terrafront.LOGGER.info("Siege concluded for region key {}. {} Attack Roamer squad(s) entered terminal dispersal.",
                        regionKey, squads.size());
            }
        }

        // 2. Process terminal dispersal for concluded sieges (2.5s per mob)
        if (!TERMINAL_SQUADS_BY_REGION.isEmpty() && !players.isEmpty() && (gameTime - lastTerminalDispersalTick >= 50L)) {
            lastTerminalDispersalTick = gameTime;
            List<Long> emptyTerminalRegions = new ArrayList<>();

            for (Map.Entry<Long, List<ActiveSquad>> entry : TERMINAL_SQUADS_BY_REGION.entrySet()) {
                Long regionKey = entry.getKey();
                List<ActiveSquad> terminalSquads = entry.getValue();

                List<Mob> allLivingMobs = new ArrayList<>();
                for (ActiveSquad squad : terminalSquads) {
                    allLivingMobs.addAll(squad.getLivingMobs(level));
                }

                if (allLivingMobs.isEmpty()) {
                    emptyTerminalRegions.add(regionKey);
                    continue;
                }

                List<Mob> nearbyLeftovers = new ArrayList<>();
                for (Mob mob : allLivingMobs) {
                    double minDistSq = getMinDistanceSqToPlayers(mob, players, level);
                    if (minDistSq > TERMINAL_DESPAWN_RADIUS_SQ) {
                        // Despawn distant leftover mob immediately
                        mob.discard();
                    } else {
                        nearbyLeftovers.add(mob);
                    }
                }

                // Staggered Dispersal: Disperse 1 nearby leftover mob per interval with POOF particles
                if (!nearbyLeftovers.isEmpty()) {
                    Mob chosenToDisperse = nearbyLeftovers.get(0);
                    level.sendParticles(
                            ParticleTypes.POOF,
                            chosenToDisperse.getX(),
                            chosenToDisperse.getY() + 1.0D,
                            chosenToDisperse.getZ(),
                            10,
                            0.3D, 0.5D, 0.3D, 0.05D
                    );
                    chosenToDisperse.discard();
                }
            }

            for (Long emptyKey : emptyTerminalRegions) {
                TERMINAL_SQUADS_BY_REGION.remove(emptyKey);
            }
        }

        if (activeSieges.isEmpty() || players.isEmpty()) {
            return;
        }

        // 3. Evaluate active Pillager sieges
        for (RegionData.SiegeCampaign campaign : activeSieges.values()) {
            if (campaign.attacker() != Faction.PILLAGER_CONQUERORS) {
                continue; // Exclusive to Pillagers (Zombies deferred)
            }

            int rx = campaign.targetRegionX();
            int rz = campaign.targetRegionZ();
            long regionKey = ChunkPos.asLong(rx, rz);

            // Verify a player is in or near the attacked region (within 2 regions = 256 blocks)
            if (!isPlayerNearRegion(rx, rz, players)) {
                continue;
            }

            List<ActiveSquad> squads = ACTIVE_SQUADS_BY_REGION.computeIfAbsent(regionKey, k -> new CopyOnWriteArrayList<>());

            // Clean up squads where >= 75% are killed (wiped trigger removes squad and deducts 1 from active count).
            // During active Hold the Ground missions, keep squads tracked until 0 members remain so every kill counts.
            List<ActiveSquad> wipedSquads = new ArrayList<>();
            for (ActiveSquad squad : squads) {
                boolean inHoldGround = com.terrafront.mission.defense.HoldTheChokepointMissionHandler.getInstance()
                        .isHoldGroundActiveInSubRegion(rx, rz, squad.targetSubX(), squad.targetSubZ());
                boolean shouldRetire = inHoldGround ? (squad.countLiving(level) == 0) : squad.isWiped(level);
                if (shouldRetire) {
                    squad.markRetired();
                    SQUAD_BY_ID.remove(squad.squadId(), squad);
                    for (UUID id : squad.memberUuids()) {
                        MOB_TO_SQUAD.remove(id, squad);
                    }
                    wipedSquads.add(squad);
                } else {
                    squad.enforceChaseLeash(level, gameTime);
                }
            }
            int maxSquads = com.terrafront.core.TerrafrontDifficultyHelper.getRoamerMaxSquads(level, MAX_CONCURRENT_SQUADS);
            long spawnInterval = com.terrafront.core.TerrafrontDifficultyHelper.getRoamerSpawnIntervalTicks(level, SQUAD_SPAWN_INTERVAL_TICKS);

            if (!wipedSquads.isEmpty()) {
                squads.removeAll(wipedSquads);
                // Move surviving <= 25% members to terminal dispersal so they don't become unprotected orphans
                TERMINAL_SQUADS_BY_REGION.computeIfAbsent(regionKey, k -> new CopyOnWriteArrayList<>()).addAll(wipedSquads);
                if (squads.isEmpty()) {
                    ACTIVE_SQUADS_BY_REGION.remove(regionKey, squads);
                }
                Terrafront.LOGGER.debug("Region ({}, {}) eliminated {} Attack Roamer squad(s). Active squads now: {}/{}",
                        rx, rz, wipedSquads.size(), squads.size(), maxSquads);
            }

            // Defense mission spawn gating:
            // - Any non-Hold-Ground active mission pauses roamer spawns (leaving existing roamers alive).
            // - Hold the Ground missions drive their attacks via Attack Roamers; pause only during the
            //   between-wave grace period, and target non-grace Hold Ground subregions while waves are active.
            int activeMissionMask = com.terrafront.mission.ActiveCampaignMissionManager.getActiveSubRegionsMask(rx, rz);
            List<int[]> holdGroundTargets = null;
            if (activeMissionMask != 0) {
                boolean hasNonHoldGround = false;
                holdGroundTargets = new ArrayList<>();
                for (int bit = 0; bit < 4; bit++) {
                    if ((activeMissionMask & (1 << bit)) == 0) {
                        continue;
                    }
                    int sx = bit & 1;
                    int sz = (bit >> 1) & 1;
                    com.terrafront.mission.ActiveSubRegionProgress prog =
                            com.terrafront.mission.ActiveCampaignMissionManager.getActiveProgress(rx, rz, sx, sz);
                    if (prog == null || prog.isCompleted()) {
                        continue;
                    }
                    if (prog.missionType() != com.terrafront.mission.MissionType.HOLD_THE_CHOKEPOINT) {
                        hasNonHoldGround = true;
                        break;
                    }
                    if (!com.terrafront.mission.defense.HoldTheChokepointMissionHandler.getInstance()
                            .isInGracePeriod(rx, rz, sx, sz)) {
                        holdGroundTargets.add(new int[]{sx, sz});
                    }
                }
                if (hasNonHoldGround || holdGroundTargets.isEmpty()) {
                    continue;
                }
            }

            // Check if we can spawn a new squad (below cap and timer ready)
            if (squads.size() < maxSquads) {
                Long lastSpawn = LAST_SPAWN_TIME_BY_REGION.get(regionKey);
                boolean timerReady = (lastSpawn == null) || ((gameTime - lastSpawn) >= spawnInterval);

                if (timerReady) {
                    int preferredSx = -1;
                    int preferredSz = -1;
                    if (holdGroundTargets != null) {
                        int bestCount = Integer.MAX_VALUE;
                        for (int[] candidate : holdGroundTargets) {
                            int count = getActiveSquadsForSubRegion(rx, rz, candidate[0], candidate[1]).size();
                            if (count < bestCount) {
                                bestCount = count;
                                preferredSx = candidate[0];
                                preferredSz = candidate[1];
                            }
                        }
                    }
                    ActiveSquad newSquad = spawnNewSquadForSiege(level, regions, rx, rz, preferredSx, preferredSz, campaign, squads);
                    if (newSquad != null) {
                        squads.add(newSquad);
                        LAST_SPAWN_TIME_BY_REGION.put(regionKey, gameTime);
                        if (holdGroundTargets != null) {
                            com.terrafront.mission.defense.HoldTheChokepointMissionHandler.getInstance()
                                    .onRoamerSquadSpawned(level, rx, rz, newSquad.targetSubX(), newSquad.targetSubZ(), newSquad);
                        }
                        Terrafront.LOGGER.info("Attack Roamer squad spawned for Region ({}, {}) sub ({}, {}). Active squads: {}/{}",
                                rx, rz, newSquad.targetSubX(), newSquad.targetSubZ(), squads.size(), maxSquads);
                    }
                }
            }
        }
    }

    private static ActiveSquad spawnNewSquadForSiege(
            ServerLevel level,
            RegionData regions,
            int rx, int rz,
            int requiredSubX, int requiredSubZ,
            RegionData.SiegeCampaign campaign,
            List<ActiveSquad> existingSquads) {

        FrontlineShape shape = new FrontlineShape(
                rx, rz, campaign.sources(),
                campaign.lostSubRegionsMask(), campaign.defendedSubRegionsMask());

        boolean filterSub = (requiredSubX >= 0 && requiredSubZ >= 0);
        BlockPos borderSpawnPos = null;
        BlockPos destPos = null;
        int pickedSubX = filterSub ? requiredSubX : 0;
        int pickedSubZ = filterSub ? requiredSubZ : 0;
        double bestMinDistSq = -1.0D;

        for (int candidate = 0; candidate < 12; candidate++) {
            BlockPos candSpawn = filterSub
                    ? shape.getRandomBorderSpawnPosForSubRegion(requiredSubX, requiredSubZ, level, level.getRandom())
                    : shape.getRandomBorderSpawnPos(level, level.getRandom());
            if (candSpawn == null) {
                continue;
            }
            int candSx = shape.getLastPickedSubX();
            int candSz = shape.getLastPickedSubZ();
            BlockPos candDest = shape.calculateFrontlineDestination(candSpawn.getX(), candSpawn.getZ(), level);

            double minDistSq = Double.MAX_VALUE;
            if (existingSquads != null) {
                for (ActiveSquad existing : existingSquads) {
                    if (existing == null || existing.isRetired()) {
                        continue;
                    }
                    double dx = candDest.getX() - existing.goalX();
                    double dz = candDest.getZ() - existing.goalZ();
                    double dSq = dx * dx + dz * dz;
                    if (dSq < minDistSq) {
                        minDistSq = dSq;
                    }
                }
            }

            if (minDistSq > bestMinDistSq) {
                bestMinDistSq = minDistSq;
                borderSpawnPos = candSpawn;
                destPos = candDest;
                pickedSubX = candSx;
                pickedSubZ = candSz;
            }
            if (minDistSq >= MIN_GOAL_SEPARATION_SQ) {
                break;
            }
        }

        if (borderSpawnPos == null || destPos == null) {
            return null;
        }

        // Determine attacking source resistance from an external edge source if adjacent, otherwise max of campaign sources
        int minX = rx * RegionData.REGION_SIZE_BLOCKS;
        int maxX = minX + RegionData.REGION_SIZE_BLOCKS - 1;
        int minZ = rz * RegionData.REGION_SIZE_BLOCKS;
        int maxZ = minZ + RegionData.REGION_SIZE_BLOCKS - 1;

        int distNorth = Math.abs(borderSpawnPos.getZ() - minZ);
        int distSouth = Math.abs(borderSpawnPos.getZ() - maxZ);
        int distWest = Math.abs(borderSpawnPos.getX() - minX);
        int distEast = Math.abs(borderSpawnPos.getX() - maxX);

        int srcX = rx;
        int srcZ = rz;
        int minDist = Math.min(Math.min(distNorth, distSouth), Math.min(distWest, distEast));
        float attackerResistance = 0.0F;

        if (minDist <= 8) {
            if (minDist == distNorth) {
                srcZ = rz - 1;
            } else if (minDist == distSouth) {
                srcZ = rz + 1;
            } else if (minDist == distWest) {
                srcX = rx - 1;
            } else {
                srcX = rx + 1;
            }
            if (campaign.sources() != null) {
                for (RegionData.SourcePos declared : campaign.sources()) {
                    if (declared.x() == srcX && declared.z() == srcZ) {
                        attackerResistance = regions.calculateEffectiveResistance(srcX, srcZ);
                        break;
                    }
                }
            }
        }

        // Fallback: If spawn is from an internal lost-subregion breach or source has non-positive resistance, use max declared source resistance
        if (attackerResistance <= 0.0F && campaign.sources() != null && !campaign.sources().isEmpty()) {
            for (RegionData.SourcePos src : campaign.sources()) {
                float r = regions.calculateEffectiveResistance(src.x(), src.z());
                if (r > attackerResistance) {
                    attackerResistance = r;
                    srcX = src.x();
                    srcZ = src.z();
                }
            }
        }

        // Baseline fallback: Ensure at least LOW resistance (35.0F) so attack forces can field melee combatants
        if (attackerResistance <= 0.0F) {
            attackerResistance = 35.0F;
        }

        UUID newSquadId = UUID.randomUUID();
        ActiveSquad activeSquad = new ActiveSquad(
                newSquadId, 0, List.of(), level.getGameTime(),
                destPos.getX(), destPos.getZ(), pickedSubX, pickedSubZ);
        // Pre-register BEFORE addFreshEntity so synchronous EntityJoinLevelEvent sees an active squad
        SQUAD_BY_ID.put(newSquadId, activeSquad);

        List<Mob> spawned = EnemyEncounterSpawner.spawnPillagerAttackRoamerSquad(
                level,
                rx, rz,
                pickedSubX, pickedSubZ,
                attackerResistance,
                borderSpawnPos.getX(), borderSpawnPos.getZ(),
                destPos.getX(), destPos.getZ(),
                newSquadId
        );

        if (spawned.isEmpty()) {
            activeSquad.markRetired();
            SQUAD_BY_ID.remove(newSquadId, activeSquad);
            return null;
        }

        EnemyResistanceTier tier = EnemyResistanceTier.fromResistance(attackerResistance);
        Terrafront.LOGGER.info("[ATTACK ROAMER] Spawned squad {} (size {}) for Siege at Region ({}, {}) from Source Region ({}, {}) [Attacker Res: {} -> Tier: {}]",
                newSquadId, spawned.size(), rx, rz, srcX, srcZ, String.format("%.1f", attackerResistance), tier.name());

        activeSquad.setInitialSize(spawned.size());
        for (Mob mob : spawned) {
            activeSquad.memberUuids().add(mob.getUUID());
            MOB_TO_SQUAD.put(mob.getUUID(), activeSquad);
        }
        return activeSquad;
    }

    private static double getMinDistanceSqToPlayers(Mob mob, List<ServerPlayer> players, ServerLevel level) {
        double minDistSq = Double.MAX_VALUE;
        for (ServerPlayer player : players) {
            if (player.level() != level) continue;
            double dSq = mob.distanceToSqr(player);
            if (dSq < minDistSq) {
                minDistSq = dSq;
            }
        }
        return minDistSq;
    }

    private static boolean isPlayerNearRegion(int rx, int rz, List<ServerPlayer> players) {
        int regionMinX = rx * RegionData.REGION_SIZE_BLOCKS;
        int regionMaxX = regionMinX + RegionData.REGION_SIZE_BLOCKS;
        int regionMinZ = rz * RegionData.REGION_SIZE_BLOCKS;
        int regionMaxZ = regionMinZ + RegionData.REGION_SIZE_BLOCKS;

        for (ServerPlayer player : players) {
            int px = player.getBlockX();
            int pz = player.getBlockZ();
            int dx = Math.max(0, Math.max(regionMinX - px, px - regionMaxX));
            int dz = Math.max(0, Math.max(regionMinZ - pz, pz - regionMaxZ));
            if (Math.hypot(dx, dz) <= 256.0D) {
                return true;
            }
        }
        return false;
    }
}
