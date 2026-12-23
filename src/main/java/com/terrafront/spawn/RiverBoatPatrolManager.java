package com.terrafront.spawn;

import com.terrafront.Terrafront;
import com.terrafront.entity.vehicle.AbstractPillagerBoatEntity;
import com.terrafront.entity.ModEntities;
import com.terrafront.entity.vehicle.PillagerAssaultBoatEntity;
import com.terrafront.entity.pillager.PillagerCannoneerEntity;
import com.terrafront.entity.pillager.PillagerMarksmanEntity;
import com.terrafront.entity.vehicle.PillagerPatrolBoatEntity;
import com.terrafront.entity.pillager.PillagerRapidbowEntity;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.site.water.SubregionWaterMap;
import com.terrafront.mission.site.water.WaterSurfacePathfinder;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import com.terrafront.core.TerrafrontDifficultyHelper;
import com.terrafront.region.terrain.TerrainClassifier;
import com.terrafront.region.terrain.TerrainType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Spawns and maintains scripted waterborne patrol and assault boats along River subregions.
 * Works alongside SubregionPatrolManager so land patrols remain active only where river channels
 * cannot support boats or sufficient dry ground (>= 500 core dry cells) exists.
 */
public final class RiverBoatPatrolManager {

    public static final int MIN_AMPLE_DRY_LAND_CELLS = 500;
    public static final long BOAT_PATROL_COOLDOWN_TICKS = 120L * 20L;
    private static final long WATER_CACHE_TTL_TICKS = 600L;
    private static final double RETIRE_DISTANCE_SQ = 160.0D * 160.0D;

    private static final Map<Long, RiverWaterAssessment> SUBREGION_WATER_CACHE = new ConcurrentHashMap<>();
    private static final Map<Long, BoatPatrolEntry> ACTIVE_BOATS = new ConcurrentHashMap<>();
    private static final Map<UUID, BoatPatrolEntry> ENTRY_BY_ID = new ConcurrentHashMap<>();
    private static final Map<Long, Long> LAST_BOAT_SPAWN_TIME = new ConcurrentHashMap<>();

    private RiverBoatPatrolManager() {
    }

    public static void resetSessionState() {
        SUBREGION_WATER_CACHE.clear();
        ACTIVE_BOATS.clear();
        ENTRY_BY_ID.clear();
        LAST_BOAT_SPAWN_TIME.clear();
    }

    public static void clearOnPeaceful(ServerLevel level) {
        if (level != null) {
            for (BoatPatrolEntry entry : List.copyOf(ACTIVE_BOATS.values())) {
                entry.discardAll(level);
            }
        }
        ACTIVE_BOATS.clear();
        ENTRY_BY_ID.clear();
    }

    public static void tickActiveBoats(ServerLevel level, long gameTime) {
        if (level == null) {
            return;
        }
        if (!SUBREGION_WATER_CACHE.isEmpty() && gameTime % 200L == 0L) {
            SUBREGION_WATER_CACHE.entrySet().removeIf(e -> gameTime - e.getValue().capturedAtTick > WATER_CACHE_TTL_TICKS);
        }
        if (ACTIVE_BOATS.isEmpty()) {
            return;
        }
        for (BoatPatrolEntry entry : List.copyOf(ACTIVE_BOATS.values())) {
            validateOrRetireActiveBoat(level, entry, gameTime);
        }
    }

    public static void onSubregionCaptured(ServerLevel level, int rx, int rz, int sx, int sz) {
        long subKey = SubregionPatrolManager.makeSubKey(rx, rz, sx, sz);
        SUBREGION_WATER_CACHE.remove(subKey);
        LAST_BOAT_SPAWN_TIME.remove(subKey);
        BoatPatrolEntry entry = ACTIVE_BOATS.remove(subKey);
        if (entry != null) {
            ENTRY_BY_ID.remove(entry.entryId);
            entry.discardAll(level);
        }
    }

    public static boolean onBoatPatrolMobJoin(Mob mob, ServerLevel level) {
        CompoundTag data = mob.getPersistentData();
        if (!ManagedSquadLifecycle.isSessionMobEligible(mob, level, SubregionPatrolManager.getSessionId())) {
            return true;
        }
        if (!data.hasUUID("boatPatrolId")) {
            return true;
        }
        BoatPatrolEntry entry = ENTRY_BY_ID.get(data.getUUID("boatPatrolId"));
        if (entry == null || entry.retired || !entry.containsMember(mob.getUUID())) {
            return true;
        }
        return false;
    }

    public static void onBoatDestroyed(ServerLevel level, AbstractPillagerBoatEntity boat, List<Mob> survivors) {
        if (level == null || boat == null || survivors == null || survivors.isEmpty()) {
            return;
        }
        BoatPatrolEntry entry = null;
        CompoundTag boatData = boat.getPersistentData();
        if (boatData.hasUUID("boatPatrolId")) {
            entry = ENTRY_BY_ID.get(boatData.getUUID("boatPatrolId"));
        }
        if (entry == null) {
            UUID boatUuid = boat.getUUID();
            for (BoatPatrolEntry candidate : ENTRY_BY_ID.values()) {
                if (candidate.boatId.equals(boatUuid)) {
                    entry = candidate;
                    break;
                }
            }
        }
        if (entry != null) {
            // Clear crewIds before retiring so subsequent onEntityRemoved events do not treat transferred survivors as boat crew
            entry.crewIds.clear();
            retireEntry(level, entry, false);
        }

        CompoundTag originSource = boatData.contains("originRegionX") ? boatData : survivors.get(0).getPersistentData();
        BlockPos pos = boat.blockPosition();
        int rx = originSource.contains("originRegionX")
                ? originSource.getInt("originRegionX")
                : Math.floorDiv(pos.getX(), RegionData.REGION_SIZE_BLOCKS);
        int rz = originSource.contains("originRegionZ")
                ? originSource.getInt("originRegionZ")
                : Math.floorDiv(pos.getZ(), RegionData.REGION_SIZE_BLOCKS);
        int sx = originSource.contains("originSubX")
                ? originSource.getInt("originSubX")
                : Math.floorMod(pos.getX(), RegionData.REGION_SIZE_BLOCKS) / SubRegionPos.SUBREGION_SIZE_BLOCKS;
        int sz = originSource.contains("originSubZ")
                ? originSource.getInt("originSubZ")
                : Math.floorMod(pos.getZ(), RegionData.REGION_SIZE_BLOCKS) / SubRegionPos.SUBREGION_SIZE_BLOCKS;

        Faction faction = originSource.contains("faction")
                ? Faction.byId(originSource.getInt("faction"))
                : Faction.PILLAGER_CONQUERORS;
        if (!faction.isAI()) {
            faction = Faction.PILLAGER_CONQUERORS;
        }

        SubregionPatrolManager.adoptDisembarkedCrewAsLandPatrol(level, survivors, rx, rz, sx, sz, faction, pos);
    }

    public static void onEntityRemoved(ServerLevel level, UUID mobId) {
        if (ENTRY_BY_ID.isEmpty()) {
            return;
        }
        for (BoatPatrolEntry entry : ENTRY_BY_ID.values()) {
            if (entry.boatId.equals(mobId)) {
                retireEntry(level, entry, false);
                break;
            }
            if (entry.crewIds.remove(mobId) && entry.crewIds.isEmpty()) {
                Entity boatEntity = level.getEntity(entry.boatId);
                if (boatEntity instanceof AbstractPillagerBoatEntity boat && boat.isAlive()) {
                    boat.markAbandonedEmpty();
                }
                retireEntry(level, entry, false);
                break;
            }
        }
    }

    /**
     * Ticks river waterboat patrols for one nearby subregion and returns whether land patrol
     * spawning should remain enabled for this subregion.
     */
    public static boolean tickSubregionAndEvaluateLandPatrol(
            ServerLevel level,
            RegionData regions,
            int rx,
            int rz,
            int sx,
            int sz,
            Faction targetFaction,
            long gameTime,
            @Nullable ActiveSubRegionProgress progress
    ) {
        if (!isRiverSubregion(level, rx, rz, sx, sz, progress)) {
            return true;
        }

        long subKey = SubregionPatrolManager.makeSubKey(rx, rz, sx, sz);
        RiverWaterAssessment assessment = getOrCaptureAssessment(level, rx, rz, sx, sz, subKey, gameTime);
        if (assessment == null) {
            // Wait until subregion chunks are loaded before spawning land patrols into potential open water
            return false;
        }

        BoatPatrolEntry active = ACTIVE_BOATS.get(subKey);
        if (active != null) {
            if (!validateOrRetireActiveBoat(level, active, gameTime)) {
                active = null;
            }
        }

        if (active == null
                && assessment.hasNavigableWater()
                && level.getDifficulty() != Difficulty.PEACEFUL) {
            long scaledCooldown = TerrafrontDifficultyHelper.scalePatrolCooldownTicks(level, BOAT_PATROL_COOLDOWN_TICKS);
            Long lastSpawn = LAST_BOAT_SPAWN_TIME.get(subKey);
            if (lastSpawn == null || (gameTime - lastSpawn) >= scaledCooldown) {
                BoatPatrolEntry spawned = spawnBoatPatrol(level, regions, rx, rz, sx, sz, subKey, targetFaction, assessment);
                if (spawned != null) {
                    LAST_BOAT_SPAWN_TIME.put(subKey, gameTime);
                } else {
                    LAST_BOAT_SPAWN_TIME.put(subKey, gameTime - scaledCooldown + 200L);
                }
            }
        }

        return !assessment.hasNavigableWater() || assessment.hasAmpleDryLand();
    }

    private static boolean isRiverSubregion(
            ServerLevel level, int rx, int rz, int sx, int sz, @Nullable ActiveSubRegionProgress progress
    ) {
        if (progress != null && progress.missionType().isRiver()) {
            return true;
        }
        TerrainClassifier.SubRegionMissionProfile profile = TerrainClassifier.getSubRegionMissionProfile(level, rx, rz, sx, sz);
        return profile != null && profile.primary() == TerrainType.RIVER;
    }

    @Nullable
    private static RiverWaterAssessment getOrCaptureAssessment(
            ServerLevel level, int rx, int rz, int sx, int sz, long subKey, long gameTime
    ) {
        RiverWaterAssessment cached = SUBREGION_WATER_CACHE.get(subKey);
        if (cached != null && (gameTime - cached.capturedAtTick) < WATER_CACHE_TTL_TICKS) {
            return cached;
        }
        if (!SubregionWaterMap.areAllSubregionChunksLoaded(level, rx, rz, sx, sz)) {
            return cached;
        }

        SubregionWaterMap map = SubregionWaterMap.capture(level, rx, rz, sx, sz);
        List<BlockPos> checkpoints = WaterSurfacePathfinder.selectPatrolCheckpoints(map, gameTime ^ subKey);
        int waterY = map.dominantCompId() >= 0 ? map.compWaterY(map.dominantCompId()) : map.canonicalWaterY();
        int dryCells = map.countWalkableDryLandCellsInCore();
        RiverWaterAssessment fresh = new RiverWaterAssessment(
                gameTime,
                checkpoints,
                waterY,
                dryCells >= MIN_AMPLE_DRY_LAND_CELLS
        );
        SUBREGION_WATER_CACHE.put(subKey, fresh);
        return fresh;
    }

    private static boolean validateOrRetireActiveBoat(ServerLevel level, BoatPatrolEntry entry, long gameTime) {
        Entity boatEntity = level.getEntity(entry.boatId);
        if (!(boatEntity instanceof AbstractPillagerBoatEntity boat)) {
            if (entry.unloadedSinceTick < 0L) {
                entry.unloadedSinceTick = gameTime;
            } else if (ManagedSquadLifecycle.isUnloadExpired(entry.unloadedSinceTick, gameTime)) {
                retireEntry(level, entry, !entry.engagedInCombat);
                return false;
            }
            return true;
        }
        if (!boat.isAlive()) {
            retireEntry(level, entry, false);
            return false;
        }
        entry.unloadedSinceTick = -1L;
        if (boat.getTarget() != null) {
            entry.engagedInCombat = true;
        }

        boolean anyPlayerNear = false;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && player.distanceToSqr(boat) <= RETIRE_DISTANCE_SQ) {
                anyPlayerNear = true;
                break;
            }
        }
        if (!anyPlayerNear) {
            entry.discardAll(level);
            retireEntry(level, entry, true);
            return false;
        }

        boolean anyCrewAlive = false;
        for (UUID cid : entry.crewIds) {
            Entity ce = level.getEntity(cid);
            if (ce != null && ce.isAlive()) {
                anyCrewAlive = true;
                break;
            }
        }
        if (!anyCrewAlive && (gameTime - entry.spawnTick) > 20L) {
            boat.markAbandonedEmpty();
            retireEntry(level, entry, false);
            return false;
        }
        return true;
    }

    private static void retireEntry(ServerLevel level, BoatPatrolEntry entry, boolean refundCooldown) {
        if (entry == null || entry.retired) {
            return;
        }
        entry.retired = true;
        ACTIVE_BOATS.remove(entry.subKey, entry);
        ENTRY_BY_ID.remove(entry.entryId, entry);
        if (refundCooldown && level.getDifficulty() != Difficulty.PEACEFUL) {
            LAST_BOAT_SPAWN_TIME.remove(entry.subKey);
        }
    }

    @Nullable
    private static BoatPatrolEntry spawnBoatPatrol(
            ServerLevel level,
            RegionData regions,
            int rx,
            int rz,
            int sx,
            int sz,
            long subKey,
            Faction faction,
            RiverWaterAssessment assessment
    ) {
        List<BlockPos> checkpoints = assessment.checkpoints;
        if (checkpoints.size() < 2) {
            return null;
        }
        int spawnIdx = checkpoints.size() >= 3 ? 1 : 0;
        int nextIdx = (spawnIdx + 1) % checkpoints.size();
        BlockPos startCp = checkpoints.get(spawnIdx);
        BlockPos nextCp = checkpoints.get(nextIdx);
        int waterY = assessment.waterY;

        if (!WaterSurfacePathfinder.isNavigableWaterColumn(level, startCp.getX(), waterY, startCp.getZ(), 0)) {
            startCp = checkpoints.get(0);
            nextCp = checkpoints.get(1);
            nextIdx = 1;
            if (!WaterSurfacePathfinder.isNavigableWaterColumn(level, startCp.getX(), waterY, startCp.getZ(), 0)) {
                return null;
            }
        }

        float resistance = regions.calculateEffectiveResistance(rx, rz);
        boolean assaultBoat = resistance >= 50.0F;

        AbstractPillagerBoatEntity boat = assaultBoat
                ? ModEntities.PILLAGER_ASSAULT_BOAT.get().create(level)
                : ModEntities.PILLAGER_PATROL_BOAT.get().create(level);
        if (boat == null) {
            return null;
        }

        double dx = nextCp.getX() - startCp.getX();
        double dz = nextCp.getZ() - startCp.getZ();
        float initialYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;

        boat.moveTo(startCp.getX() + 0.5D, waterY + 0.35D, startCp.getZ() + 0.5D, initialYaw, 0.0F);
        boat.yBodyRot = initialYaw;
        boat.yHeadRot = initialYaw;
        boat.setPatrolCheckpoints(checkpoints, waterY);
        boat.setInitialCheckpointIndex(nextIdx);

        UUID entryId = UUID.randomUUID();
        List<UUID> crewIds = new ArrayList<>();
        List<Mob> spawnedCrew = new ArrayList<>();

        BoatPatrolEntry entry = new BoatPatrolEntry(
                entryId, subKey, boat.getUUID(), crewIds, level.getGameTime()
        );
        // Pre-register before addFreshEntity so synchronous EntityJoinLevelEvent keeps all boat patrol members
        ACTIVE_BOATS.put(subKey, entry);
        ENTRY_BY_ID.put(entryId, entry);

        applyBoatPatrolTags(boat, entryId, faction, rx, rz, sx, sz);

        if (!level.addFreshEntity(boat)) {
            retireEntry(level, entry, true);
            return null;
        }

        if (assaultBoat) {
            // Slot 0 (Bow): permanently deployed Rapidbow; Slots 1-4: Marksmen; Slot 5 (Stern): Cannoneer
            PillagerRapidbowEntity rapidbow = ModEntities.PILLAGER_RAPIDBOW.get().create(level);
            if (rapidbow != null) {
                prepareCrewMob(level, rapidbow, entryId, crewIds, spawnedCrew, faction, rx, rz, sx, sz, startCp, initialYaw);
                rapidbow.setBoatMountedDeployed(true);
                rapidbow.setDeployedYaw(initialYaw);
                rapidbow.setCombatState(PillagerRapidbowEntity.STATE_AIMING);
                if (level.addFreshEntity(rapidbow)) {
                    boat.embarkPassenger(rapidbow, 0);
                }
            }
            for (int slot = 1; slot <= 4; slot++) {
                spawnMarksmanIntoSlot(level, boat, slot, entryId, crewIds, spawnedCrew, faction, rx, rz, sx, sz, startCp, initialYaw);
            }
            PillagerCannoneerEntity cannoneer = ModEntities.PILLAGER_CANNONEER.get().create(level);
            if (cannoneer != null) {
                prepareCrewMob(level, cannoneer, entryId, crewIds, spawnedCrew, faction, rx, rz, sx, sz, startCp, initialYaw);
                if (level.addFreshEntity(cannoneer)) {
                    boat.embarkPassenger(cannoneer, 5);
                }
            }
        } else {
            // Patrol Boat: 4 Marksmen across benches 0..3
            for (int slot = 0; slot < 4; slot++) {
                spawnMarksmanIntoSlot(level, boat, slot, entryId, crewIds, spawnedCrew, faction, rx, rz, sx, sz, startCp, initialYaw);
            }
        }

        if (boat.getPassengers().isEmpty()) {
            boat.discard();
            for (Mob m : spawnedCrew) {
                m.discard();
            }
            retireEntry(level, entry, true);
            return null;
        }

        Terrafront.LOGGER.info("[BOAT PATROL] Spawned {} (res={}) in Subregion ({}, {} - {}, {}) with {} crew and {} water checkpoints",
                assaultBoat ? "PillagerAssaultBoat" : "PillagerPatrolBoat",
                Math.round(resistance), rx, rz, sx, sz, boat.getPassengers().size(), checkpoints.size());
        return entry;
    }

    private static void spawnMarksmanIntoSlot(
            ServerLevel level,
            AbstractPillagerBoatEntity boat,
            int slot,
            UUID entryId,
            List<UUID> crewIds,
            List<Mob> spawnedCrew,
            Faction faction,
            int rx,
            int rz,
            int sx,
            int sz,
            BlockPos startCp,
            float initialYaw
    ) {
        PillagerMarksmanEntity marksman = ModEntities.PILLAGER_MARKSMAN.get().create(level);
        if (marksman == null) {
            return;
        }
        prepareCrewMob(level, marksman, entryId, crewIds, spawnedCrew, faction, rx, rz, sx, sz, startCp, initialYaw);
        if (level.addFreshEntity(marksman)) {
            boat.embarkPassenger(marksman, slot);
        }
    }

    private static void prepareCrewMob(
            ServerLevel level,
            Mob mob,
            UUID entryId,
            List<UUID> crewIds,
            List<Mob> spawnedCrew,
            Faction faction,
            int rx,
            int rz,
            int sx,
            int sz,
            BlockPos startCp,
            float initialYaw
    ) {
        mob.moveTo(startCp.getX() + 0.5D, startCp.getY() + 1.2D, startCp.getZ() + 0.5D, initialYaw, 0.0F);
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(startCp), MobSpawnType.EVENT, null);
        applyBoatPatrolTags(mob, entryId, faction, rx, rz, sx, sz);
        crewIds.add(mob.getUUID());
        spawnedCrew.add(mob);
    }

    private static void applyBoatPatrolTags(
            Mob entity, UUID entryId, Faction faction, int rx, int rz, int sx, int sz
    ) {
        entity.addTag("terrafront_boat_patrol");
        // Controlled 160m MobDespawnEvent protection instead of permanent setPersistenceRequired()
        CompoundTag data = entity.getPersistentData();
        data.putBoolean("terrafront_roaming", true);
        data.putBoolean("isMissionMob", false);
        data.putBoolean("isBoatPatrol", true);
        data.putUUID("boatPatrolId", entryId);
        data.putUUID("terrafrontSession", SubregionPatrolManager.getSessionId());
        data.putInt("faction", faction.id());
        data.putInt("originRegionX", rx);
        data.putInt("originRegionZ", rz);
        data.putInt("originSubX", sx);
        data.putInt("originSubZ", sz);
    }

    private record RiverWaterAssessment(
            long capturedAtTick,
            List<BlockPos> checkpoints,
            int waterY,
            boolean hasAmpleDryLand
    ) {
        boolean hasNavigableWater() {
            return checkpoints != null && checkpoints.size() >= 2;
        }
    }

    private static final class BoatPatrolEntry {
        final UUID entryId;
        final long subKey;
        final UUID boatId;
        final List<UUID> crewIds;
        final long spawnTick;
        long unloadedSinceTick = -1L;
        boolean engagedInCombat = false;
        boolean retired = false;

        BoatPatrolEntry(UUID entryId, long subKey, UUID boatId, List<UUID> crewIds, long spawnTick) {
            this.entryId = entryId;
            this.subKey = subKey;
            this.boatId = boatId;
            this.crewIds = crewIds;
            this.spawnTick = spawnTick;
        }

        boolean containsMember(UUID id) {
            return this.boatId.equals(id) || this.crewIds.contains(id);
        }

        void discardAll(ServerLevel level) {
            Entity boat = level.getEntity(this.boatId);
            if (boat != null) {
                boat.discard();
            }
            for (UUID cid : List.copyOf(this.crewIds)) {
                Entity crew = level.getEntity(cid);
                if (crew != null) {
                    crew.discard();
                }
            }
        }
    }
}
