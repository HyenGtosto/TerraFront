package com.terrafront.region.base.garrison;

import com.terrafront.Terrafront;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.base.PersistentBaseProtectionManager;
import com.terrafront.spawn.MissionEntityTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Authoritative manager governing persistent base garrisons.
 * Coordinates:
 * - Base placement initialization & slot tracking.
 * - 3-minute passive respawns outside of active missions.
 * - Mission start missing-only instant respawns with living mob healing (zero double-spawns).
 * - Complete conquest cleanup & dispersal (zero ghost respawns in Humanity territory).
 */
public final class BaseGarrisonManager {

    public static final long RESPAWN_DELAY_TICKS = 3600L; // 3 minutes = 180 seconds = 3600 ticks
    private static final int TICK_INTERVAL = 40; // Evaluate every 2 seconds

    private BaseGarrisonManager() {
    }

    /**
     * Initializes and spawns the full garrison for a newly placed base.
     */
    public static void ensureGarrisonSpawned(ServerLevel level, int rx, int rz, BaseTier baseTier, Faction faction, BlockPos anchor) {
        if (level == null || baseTier == BaseTier.BASE_TIER_0 || faction == Faction.HUMANITY || anchor == null) {
            return;
        }

        com.terrafront.region.RegionData regions = com.terrafront.region.RegionData.get(level);
        if (regions == null || !regions.isBasePlaced(rx, rz)) {
            return;
        }

        BaseGarrisonData data = BaseGarrisonData.get(level);
        if (data.hasGarrison(rx, rz)) {
            return;
        }

        BaseGarrisonDefinition def = BaseGarrisonRegistry.getDefinition(faction, baseTier);
        if (def == null) {
            return;
        }

        BaseGarrisonState state = new BaseGarrisonState(rx, rz, baseTier, faction, anchor);
        int slotCount = def.getSlotCount();
        data.putGarrison(state);

        for (int i = 0; i < slotCount; i++) {
            if (!def.isSlotApplicable(level, anchor, i)) {
                continue;
            }
            String roleId = def.getSlotRoleId(i);
            Mob mob = def.spawnSlot(level, anchor, i);
            if (mob != null) {
                tagGarrisonMob(mob, rx, rz, i, roleId, faction);
                if (level.addFreshEntity(mob)) {
                    state.addSlot(new GarrisonSlot(i, roleId, mob.getUUID(), -1L));
                } else {
                    state.addSlot(new GarrisonSlot(i, roleId, null, level.getGameTime() + RESPAWN_DELAY_TICKS));
                }
            } else {
                state.addSlot(new GarrisonSlot(i, roleId, null, level.getGameTime() + RESPAWN_DELAY_TICKS));
            }
        }

        data.setDirty();
        Terrafront.LOGGER.info("[Terrafront] Initialized and spawned {} persistent garrison slots for {} ({}) in Region ({}, {}) at {}",
                state.getSlots().size(), baseTier, faction.displayName().getString(), rx, rz, anchor);
    }

    /**
     * Periodic ticking loop evaluating passive respawns outside of missions.
     */
    public static void onServerTick(ServerLevel level) {
        if (level == null || level.getGameTime() % TICK_INTERVAL != 0) {
            return;
        }

        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        final double proximitySq = 192.0D * 192.0D;

        BaseGarrisonData data = BaseGarrisonData.get(level);
        RegionData regions = RegionData.get(level);
        // 1. Proactively ensure placed bases near players with loaded chunks have their persistent garrisons spawned
        if (regions != null) {
            for (RegionData.Region placed : regions.getAllPlacedBaseRegions()) {
                if (placed.owner().isAI() && placed.baseTier() != BaseTier.BASE_TIER_0) {
                    if (!data.hasGarrison(placed.x(), placed.z())) {
                        BlockPos anchor = placed.baseAnchor();
                        if (anchor != null && isAnyPlayerNear(players, anchor, proximitySq) && level.hasChunkAt(anchor)) {
                            ensureGarrisonSpawned(level, placed.x(), placed.z(), placed.baseTier(), placed.owner(), anchor);
                        }
                    }
                }
            }
        }

        long now = level.getGameTime();

        for (BaseGarrisonState state : new ArrayList<>(data.getAllGarrisons())) {
            int rx = state.regionX();
            int rz = state.regionZ();

            // Conquest guard: if territory is now owned by Humanity, purge garrison immediately
            if (regions != null && regions.regionAt(rx, rz).owner() == Faction.HUMANITY) {
                cleanupGarrisonOnConquest(level, rx, rz);
                continue;
            }

            if (!isAnyPlayerNear(players, state.baseAnchor(), proximitySq)) {
                continue;
            }

            // Skip passive respawn evaluation while the base is actively at war / mission active
            if (PersistentBaseProtectionManager.isBaseAtWar(level, rx, rz, state.baseAnchor(), regions)) {
                continue;
            }

            BaseGarrisonDefinition def = BaseGarrisonRegistry.getDefinition(state.faction(), state.baseTier());
            if (def == null) {
                continue;
            }

            // Determine if the base currently has zero living garrison entities
            int livingCount = 0;
            for (GarrisonSlot s : state.getSlots()) {
                if (s.getEntityUuid() != null) {
                    Entity e = level.getEntity(s.getEntityUuid());
                    if (e instanceof Mob m && m.isAlive()) {
                        livingCount++;
                    }
                }
            }
            boolean baseCompletelyEmpty = (livingCount == 0);

            PillagerHQGarrisonDefinition hqDef = (def instanceof PillagerHQGarrisonDefinition h) ? h : null;
            PillagerHQGarrisonDefinition.HQWingSlotCache wingCache = (hqDef != null)
                    ? PillagerHQGarrisonDefinition.HQWingSlotCache.resolve(level, state.baseAnchor())
                    : null;
            if (ensureMissingApplicableSlots(level, state, def, hqDef, wingCache)) {
                data.setDirty();
            }

            RegionData.SiegeCampaign siege = (regions != null) ? regions.getSiege(rx, rz) : null;
            int completedSubMask = (siege != null) ? ((~siege.activeSubRegionsMask()) & 0xF) : 0;

            for (GarrisonSlot slot : state.getSlots()) {
                boolean applicable = (hqDef != null)
                        ? hqDef.isSlotApplicableWithCache(slot.slotIndex(), wingCache)
                        : def.isSlotApplicable(level, state.baseAnchor(), slot.slotIndex());
                if (!applicable) {
                    continue;
                }
                if (hqDef != null && wingCache != null) {
                    Boolean wingIsSlotA = wingCache.isSlotAForWing(slot.slotIndex());
                    if (wingIsSlotA != null) {
                        int wingBit = com.terrafront.region.base.HQLayoutGeometry.resolveWingSubBit(state.baseAnchor(), wingIsSlotA);
                        int wingSubX = wingBit & 1;
                        int wingSubZ = (wingBit >> 1) & 1;
                        if ((completedSubMask & (1 << wingBit)) != 0
                                || ActiveCampaignMissionManager.hasActiveMission(rx, rz, wingSubX, wingSubZ)) {
                            continue;
                        }
                    }
                }
                UUID uuid = slot.getEntityUuid();
                BlockPos spawnPos = (hqDef != null)
                        ? hqDef.getSlotSpawnPos(level, state.baseAnchor(), slot.slotIndex(), wingCache)
                        : def.getSlotSpawnPos(level, state.baseAnchor(), slot.slotIndex());

                if (uuid != null) {
                    Entity entity = level.getEntity(uuid);
                    boolean confirmedDead = (entity != null && !entity.isAlive());
                    // Only treat null as missing/dead when the 3x3 chunk neighborhood around spawnPos is loaded
                    // so mobile HQ guards patrolling across a chunk border are not duplicated.
                    if (confirmedDead || (entity == null && isChunkAreaLoaded(level, spawnPos, 1))) {
                        slot.setEntityUuid(null);
                        slot.setRespawnGameTime(baseCompletelyEmpty ? now : (now + RESPAWN_DELAY_TICKS));
                        data.setDirty();
                    }
                } else {
                    // Check if passive respawn timer has elapsed
                    long respawnTime = slot.getRespawnGameTime();
                    if (respawnTime <= 0) {
                        slot.setRespawnGameTime(now + RESPAWN_DELAY_TICKS);
                        data.setDirty();
                    } else if (now >= respawnTime) {
                        if (level.hasChunkAt(spawnPos)) {
                            Mob freshMob = def.spawnSlot(level, state.baseAnchor(), slot.slotIndex());
                            if (freshMob != null) {
                                tagGarrisonMob(freshMob, rx, rz, slot.slotIndex(), slot.roleId(), state.faction());
                                if (level.addFreshEntity(freshMob)) {
                                    slot.setEntityUuid(freshMob.getUUID());
                                    slot.setRespawnGameTime(-1L);
                                    data.setDirty();
                                    Terrafront.LOGGER.info("[Terrafront] Passive respawned garrison guard for slot {} ({}) in Region ({}, {})",
                                            slot.slotIndex(), slot.roleId(), rx, rz);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Prepares garrison mobs for an active mission:
     * - Surviving living mobs are fully healed and enlisted into mission tracking (ZERO DOUBLE SPAWN).
     * - Dead or missing mobs are instantly respawned, tagged, and enlisted.
     */
    public static void prepareAndEnlistMissionGarrison(
            ServerLevel level,
            int rx, int rz, int sx, int sz,
            BlockPos anchor,
            UUID instanceId,
            ActiveSubRegionProgress progress
    ) {
        if (level == null || anchor == null || progress == null) {
            return;
        }

        BaseGarrisonData data = BaseGarrisonData.get(level);
        BaseGarrisonState state = data.getGarrison(rx, rz);

        if (state == null) {
            // Lazy initialization if base was placed before garrison tracking
            RegionData regions = RegionData.get(level);
            BaseTier baseTier = BaseTier.BASE_TIER_1;
            if (regions != null) {
                RegionData.RegionState regState = regions.getSavedRegionState(rx, rz);
                if (regState != null && regState.baseTier() != BaseTier.BASE_TIER_0) {
                    baseTier = regState.baseTier();
                }
            }
            ensureGarrisonSpawned(level, rx, rz, baseTier, progress.targetFaction(), anchor);
            state = data.getGarrison(rx, rz);
        }

        if (state == null) {
            return;
        }

        BaseGarrisonDefinition def = BaseGarrisonRegistry.getDefinition(state.faction(), state.baseTier());
        if (def == null) {
            return;
        }

        com.terrafront.mission.MissionType mType = progress.missionType();
        boolean isKeepMission = mType == com.terrafront.mission.MissionType.BASE_KILL_COMMANDER;
        boolean isIntelMission = mType == com.terrafront.mission.MissionType.BASE_DESTROY_INTEL;
        boolean isSupplyMission = mType == com.terrafront.mission.MissionType.BASE_DESTROY_SUPPLIES;

        int livingEnlisted = 0;
        int instantRespawned = 0;

        PillagerHQGarrisonDefinition hqDef = (def instanceof PillagerHQGarrisonDefinition h) ? h : null;
        PillagerHQGarrisonDefinition.HQWingSlotCache wingCache = (hqDef != null)
                ? PillagerHQGarrisonDefinition.HQWingSlotCache.resolve(level, anchor)
                : null;
        if (ensureMissingApplicableSlots(level, state, def, hqDef, wingCache)) {
            data.setDirty();
        }

        for (GarrisonSlot slot : state.getSlots()) {
            boolean applicable = (hqDef != null)
                    ? hqDef.isSlotApplicableWithCache(slot.slotIndex(), wingCache)
                    : def.isSlotApplicable(level, anchor, slot.slotIndex());
            if (!applicable) {
                continue;
            }
            String roleId = slot.roleId();
            // Per-wing HQ Filtering: only activate fortress shell walls + the targeted wing
            if (isKeepMission && !roleId.startsWith("WING_A_") && !roleId.startsWith("WALL_")) {
                continue;
            }
            if (isIntelMission && !roleId.startsWith("WING_INTEL_") && !roleId.startsWith("WALL_")) {
                continue;
            }
            if (isSupplyMission && !roleId.startsWith("WING_SUPPLY_") && !roleId.startsWith("WALL_")) {
                continue;
            }

            boolean enlistInProgress = isIntelMission
                    ? roleId.startsWith("WING_INTEL_")
                    : (!isKeepMission && !isSupplyMission);
            BlockPos spawnPos = (hqDef != null)
                    ? hqDef.getSlotSpawnPos(level, anchor, slot.slotIndex(), wingCache)
                    : def.getSlotSpawnPos(level, anchor, slot.slotIndex());
            UUID uuid = slot.getEntityUuid();
            Entity existing = (uuid != null) ? level.getEntity(uuid) : null;

            if (existing instanceof Mob living && living.isAlive()) {
                // Living mob: heal to full HP and enlist without re-spawning
                living.setHealth(living.getMaxHealth());
                enlistMobIntoMission(living, instanceId, rx, rz, sx, sz, progress, enlistInProgress);
                slot.setRespawnGameTime(-1L);
                livingEnlisted++;
            } else if (uuid != null && (spawnPos == null || !level.hasChunkAt(spawnPos))) {
                // Unloaded chunk: preserve existing UUID so EntityJoinLevelEvent rehydrates it when loaded
                slot.setRespawnGameTime(-1L);
                if (enlistInProgress) {
                    progress.trackedEntityUuids().add(uuid);
                }
            } else if (spawnPos == null || level.hasChunkAt(spawnPos)) {
                // Dead or missing mob: instant respawn on mission start
                Mob freshMob = def.spawnSlot(level, anchor, slot.slotIndex());
                if (freshMob != null) {
                    tagGarrisonMob(freshMob, rx, rz, slot.slotIndex(), slot.roleId(), state.faction());
                    if (level.addFreshEntity(freshMob)) {
                        enlistMobIntoMission(freshMob, instanceId, rx, rz, sx, sz, progress, enlistInProgress);
                        slot.setEntityUuid(freshMob.getUUID());
                        slot.setRespawnGameTime(-1L);
                        instantRespawned++;
                    }
                }
            }
        }

        data.setDirty();
        Terrafront.LOGGER.info("[Terrafront] Mission garrison prepared for Region ({}, {}): {} living mobs enlisted, {} missing mobs instantly respawned (Total: {}).",
                rx, rz, livingEnlisted, instantRespawned, state.getSlots().size());
    }

    /**
     * Handles mob death for tracked garrison entities.
     * Sets 3-minute passive respawn timer if killed outside of an active mission.
     */
    public static void handleMobDeath(Mob mob, ServerLevel level) {
        if (mob == null || level == null) {
            return;
        }

        CompoundTag nbt = mob.getPersistentData();
        if (!nbt.getBoolean("terrafront_garrison") && !mob.getTags().contains("terrafront_garrison")) {
            return;
        }

        int rx = nbt.getInt("garrisonRegionX");
        int rz = nbt.getInt("garrisonRegionZ");
        int slotIndex = nbt.getInt("garrisonSlotIndex");

        BaseGarrisonData data = BaseGarrisonData.get(level);
        BaseGarrisonState state = data.getGarrison(rx, rz);
        if (state == null) {
            return;
        }

        GarrisonSlot slot = state.getSlot(slotIndex);
        if (slot == null) {
            return;
        }

        RegionData regions = RegionData.get(level);
        boolean atWar = PersistentBaseProtectionManager.isBaseAtWar(level, rx, rz, state.baseAnchor(), regions);

        if (!atWar) {
            // Killed outside active mission: schedule 3-minute passive respawn
            slot.setEntityUuid(null);
            slot.setRespawnGameTime(level.getGameTime() + RESPAWN_DELAY_TICKS);
            data.setDirty();
            Terrafront.LOGGER.info("[Terrafront] Garrison guard slot {} ({}) died outside mission in Region ({}, {}). Scheduled respawn in 3 minutes.",
                    slotIndex, slot.roleId(), rx, rz);
        } else {
            // Killed during active mission: mark slot empty, wait for next mission or peace resolution
            slot.setEntityUuid(null);
            slot.setRespawnGameTime(-1L);
            data.setDirty();
        }
    }

    /**
     * Cleans up garrison data and disperses surviving mobs upon conquest by Humanity.
     */
    public static void cleanupGarrisonOnConquest(ServerLevel level, int rx, int rz) {
        if (level == null) {
            return;
        }

        BaseGarrisonData data = BaseGarrisonData.get(level);
        BaseGarrisonState state = data.getGarrison(rx, rz);
        if (state == null) {
            return;
        }

        // Disperse surviving garrison mobs with POOF cloud particles
        for (GarrisonSlot slot : state.getSlots()) {
            UUID uuid = slot.getEntityUuid();
            if (uuid != null) {
                Entity entity = level.getEntity(uuid);
                if (entity instanceof Mob mob && mob.isAlive()) {
                    level.sendParticles(
                            ParticleTypes.POOF,
                            mob.getX(), mob.getY() + 0.5D, mob.getZ(),
                            15, 0.3D, 0.5D, 0.3D, 0.05D
                    );
                    mob.discard();
                }
            }
        }

        // Permanently purge garrison data for this region
        data.removeGarrison(rx, rz);
        data.setDirty();
        Terrafront.LOGGER.info("[Terrafront] Garrison cleared and purged for conquered Region ({}, {}).", rx, rz);
    }

    /**
     * Disperses surviving garrison mobs belonging to a specific HQ wing role prefix
     * and clears their slot UUIDs so defeated wing defenders do not respawn during the siege.
     */
    public static void disperseWingSlotsOnVictory(ServerLevel level, int rx, int rz, String rolePrefix) {
        if (level == null || rolePrefix == null || rolePrefix.isEmpty()) {
            return;
        }
        BaseGarrisonData gData = BaseGarrisonData.get(level);
        if (gData == null) {
            return;
        }
        BaseGarrisonState gState = gData.getGarrison(rx, rz);
        if (gState == null) {
            return;
        }
        boolean modified = false;
        for (GarrisonSlot slot : gState.getSlots()) {
            if (slot.roleId().startsWith(rolePrefix)) {
                UUID gUuid = slot.getEntityUuid();
                if (gUuid != null) {
                    Entity gEntity = level.getEntity(gUuid);
                    if (gEntity instanceof Mob gMob && gMob.isAlive()) {
                        level.sendParticles(ParticleTypes.POOF, gMob.getX(), gMob.getY() + 0.5D, gMob.getZ(), 12, 0.3D, 0.5D, 0.3D, 0.05D);
                        gMob.discard();
                    }
                    MissionEntityTracker.unregisterMissionMob(gUuid);
                    slot.setEntityUuid(null);
                    slot.setRespawnGameTime(-1L);
                    modified = true;
                }
            }
        }
        if (modified) {
            gData.setDirty();
        }
    }

    private static boolean ensureMissingApplicableSlots(
            ServerLevel level,
            BaseGarrisonState state,
            BaseGarrisonDefinition def,
            PillagerHQGarrisonDefinition hqDef,
            PillagerHQGarrisonDefinition.HQWingSlotCache wingCache
    ) {
        boolean added = false;
        int slotCount = def.getSlotCount();
        for (int i = 0; i < slotCount; i++) {
            if (state.getSlot(i) != null) {
                continue;
            }
            boolean applicable = (hqDef != null)
                    ? hqDef.isSlotApplicableWithCache(i, wingCache)
                    : def.isSlotApplicable(level, state.baseAnchor(), i);
            if (!applicable) {
                continue;
            }
            state.addSlot(new GarrisonSlot(i, def.getSlotRoleId(i), null, 0L));
            added = true;
        }
        return added;
    }

    /**
     * Intercepts entity join events for previously saved garrison mobs.
     * Silently discards any garrison mob loading into conquered Humanity territory.
     *
     * @return true if the mob was discarded and event should be cancelled.
     */
    public static boolean onGarrisonMobJoin(Mob mob, Level level) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return false;
        }

        CompoundTag data = mob.getPersistentData();
        int rx = data.getInt("garrisonRegionX");
        int rz = data.getInt("garrisonRegionZ");

        RegionData regions = RegionData.get(serverLevel);
        if (regions != null && regions.regionAt(rx, rz).owner() == Faction.HUMANITY) {
            mob.discard();
            return true;
        }

        BaseGarrisonData garrisonData = BaseGarrisonData.get(serverLevel);
        if (!garrisonData.hasGarrison(rx, rz)) {
            if (regions != null) {
                RegionData.Region reg = regions.regionAt(rx, rz);
                if (reg.owner() == Faction.HUMANITY || reg.baseTier() == BaseTier.BASE_TIER_0) {
                    mob.discard();
                    return true;
                }
            }
        }

        // Rehydrate AI guard/patrol goals for any garrison mob returning from chunk unload
        int slotIndex = data.getInt("garrisonSlotIndex");
        BaseGarrisonState state = garrisonData.getGarrison(rx, rz);
        if (state != null) {
            if (regions != null && regions.regionAt(rx, rz).owner() != state.faction()) {
                mob.discard();
                return true;
            }
            GarrisonSlot slot = state.getSlot(slotIndex);
            if (slot != null && slot.getEntityUuid() != null && !slot.getEntityUuid().equals(mob.getUUID())) {
                Entity existing = serverLevel.getEntity(slot.getEntityUuid());
                if (existing instanceof Mob living && living.isAlive()) {
                    mob.discard();
                    return true;
                }
            }
            BaseGarrisonDefinition def = BaseGarrisonRegistry.getDefinition(state.faction(), state.baseTier());
            if (def != null) {
                if (!def.isSlotApplicable(serverLevel, state.baseAnchor(), slotIndex)) {
                    mob.discard();
                    return true;
                }
                def.rehydrateGoals(serverLevel, mob, state.baseAnchor(), slotIndex);
            }
        }

        return false;
    }

    private static boolean isAnyPlayerNear(List<ServerPlayer> players, BlockPos pos, double maxDistSq) {
        if (pos == null) return false;
        double cx = pos.getX() + 0.5D;
        double cz = pos.getZ() + 0.5D;
        for (ServerPlayer player : players) {
            double dx = player.getX() - cx;
            double dz = player.getZ() - cz;
            if (dx * dx + dz * dz <= maxDistSq) {
                return true;
            }
        }
        return false;
    }

    private static boolean isChunkAreaLoaded(ServerLevel level, BlockPos center, int chunkRadius) {
        int ccx = center.getX() >> 4;
        int ccz = center.getZ() >> 4;
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                if (!level.hasChunk(ccx + dx, ccz + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void tagGarrisonMob(Mob mob, int rx, int rz, int slotIndex, String roleId, Faction faction) {
        mob.addTag("terrafront_garrison");
        mob.setPersistenceRequired();

        CompoundTag data = mob.getPersistentData();
        data.putBoolean("terrafront_garrison", true);
        data.putBoolean("preventActiveDespawn", true);
        data.putInt("garrisonRegionX", rx);
        data.putInt("garrisonRegionZ", rz);
        data.putInt("garrisonSlotIndex", slotIndex);
        data.putString("garrisonRoleId", roleId);
        data.putInt("faction", faction.id());
    }

    private static void enlistMobIntoMission(
            Mob mob,
            UUID instanceId,
            int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress,
            boolean trackInMissionProgress
    ) {
        mob.addTag("terrafront_mission");
        CompoundTag data = mob.getPersistentData();
        data.putBoolean("isMissionMob", true);
        data.putBoolean("preventActiveDespawn", true);
        data.putUUID("missionInstanceId", instanceId);
        data.putInt("originRegionX", rx);
        data.putInt("originRegionZ", rz);
        data.putInt("originSubX", sx);
        data.putInt("originSubZ", sz);
        data.putInt("faction", progress.targetFaction().id());

        // Persistent base garrison entities are governed by BaseGarrisonManager, never wave-culling MissionEntityTracker
        if (trackInMissionProgress) {
            progress.trackedEntityUuids().add(mob.getUUID());
        }
    }

    /**
     * Strips mission-enlistment tags from surviving garrison mobs when a base mission ends
     * so future deaths are not misrouted by {@code MissionDeathEventHandler}.
     */
    public static void clearMissionTags(
            ServerLevel level,
            int rx, int rz,
            @javax.annotation.Nullable UUID missionInstanceId
    ) {
        if (level == null) {
            return;
        }
        BaseGarrisonData data = BaseGarrisonData.get(level);
        if (data == null) {
            return;
        }
        BaseGarrisonState state = data.getGarrison(rx, rz);
        if (state == null) {
            return;
        }
        for (GarrisonSlot slot : state.getSlots()) {
            UUID uuid = slot.getEntityUuid();
            if (uuid == null) {
                continue;
            }
            Entity entity = level.getEntity(uuid);
            if (!(entity instanceof Mob mob) || !mob.isAlive()) {
                continue;
            }
            CompoundTag tag = mob.getPersistentData();
            if (missionInstanceId != null && tag.hasUUID("missionInstanceId")
                    && !missionInstanceId.equals(tag.getUUID("missionInstanceId"))) {
                continue;
            }
            mob.removeTag("terrafront_mission");
            tag.remove("isMissionMob");
            tag.remove("missionInstanceId");
            tag.remove("originRegionX");
            tag.remove("originRegionZ");
            tag.remove("originSubX");
            tag.remove("originSubZ");
        }
    }
}
