package com.terrafront.mission.defense;

import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.MissionObjectiveHandler;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import com.terrafront.spawn.AttackRoamerManager;
import com.terrafront.spawn.EnemyEncounterSpawner;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Objective handler for {@link com.terrafront.mission.MissionType#HOLD_THE_CHOKEPOINT} ("Hold the Ground").
 *
 * Uses active {@link AttackRoamerManager} squads targeting the defended subregion directly
 * (no separate mission-only mobs):
 *   - 5 resistance-scaled kill waves with a 15-second grace period between waves that temporarily
 *     pauses new Attack Roamer spawns.
 *   - Defense Integrity decays at 0.5%/s per living Attack Roamer within 10 blocks of its own
 *     squad frontline goal (capped at 5%/s) and recovers at 0.5%/s when clear with a defender
 *     inside the subregion.
 *   - Plays a directional Pillager warhorn at a living attacker when a squad spawns and every 8s
 *     while a wave is active.
 *
 * STRICT INVARIANT: ZERO STRUCTURE GENERATION. No blocks placed or templates pasted.
 */
public final class HoldTheChokepointMissionHandler implements MissionObjectiveHandler {

    private static final HoldTheChokepointMissionHandler INSTANCE = new HoldTheChokepointMissionHandler();

    private static final int TOTAL_WAVES = 5;
    private static final long GRACE_TICKS = 300L; // 15 seconds
    private static final double GOAL_REACH_RADIUS_SQ = 10.0D * 10.0D;
    private static final long HORN_INTERVAL_TICKS = 160L; // 8 seconds
    private static final float HORN_VOLUME = 4.5F;
    private static final float DECAY_PER_ENEMY_PER_SEC = 0.5F;
    private static final float MAX_DECAY_PER_SEC = 5.0F;
    private static final float PASSIVE_RECOVERY_PER_SEC = 0.5F;

    public static class HoldGroundData {
        final int regionX;
        final int regionZ;
        final int subX;
        final int subZ;
        final BlockPos siteAnchor;
        float defenseIntegrity = 100.0F;
        int currentWave = 0;
        boolean inGrace = false;
        long graceEndTick = 0L;
        int waveKillTarget = 1;
        int waveKills = 0;
        long lastDecayTick = 0L;
        long lastHornTick = 0L;

        HoldGroundData(int regionX, int regionZ, int subX, int subZ, BlockPos siteAnchor) {
            this.regionX = regionX;
            this.regionZ = regionZ;
            this.subX = subX;
            this.subZ = subZ;
            this.siteAnchor = siteAnchor;
        }
    }

    private final ConcurrentHashMap<UUID, HoldGroundData> dataMap = new ConcurrentHashMap<>();

    private HoldTheChokepointMissionHandler() {
    }

    public static HoldTheChokepointMissionHandler getInstance() {
        return INSTANCE;
    }

    public boolean isHoldGroundActiveInSubRegion(int rx, int rz, int sx, int sz) {
        for (HoldGroundData data : dataMap.values()) {
            if (data.regionX == rx && data.regionZ == rz && data.subX == sx && data.subZ == sz) {
                return true;
            }
        }
        return false;
    }

    public boolean isInGracePeriod(int rx, int rz, int sx, int sz) {
        for (HoldGroundData data : dataMap.values()) {
            if (data.regionX == rx && data.regionZ == rz && data.subX == sx && data.subZ == sz) {
                return data.inGrace;
            }
        }
        return false;
    }

    /**
     * Called by {@link AttackRoamerManager} whenever a new Pillager Attack Roamer squad spawns
     * for an active Hold the Ground subregion.
     */
    public void onRoamerSquadSpawned(
            ServerLevel level,
            int rx, int rz,
            int sx, int sz,
            AttackRoamerManager.ActiveSquad squad) {
        if (level == null || squad == null) {
            return;
        }
        long now = level.getGameTime();
        HoldGroundData matching = findData(rx, rz, sx, sz);
        if (matching == null || matching.inGrace) {
            return;
        }
        if (playHornFromSquad(level, squad)) {
            matching.lastHornTick = now;
        }
    }

    private HoldGroundData findData(int rx, int rz, int sx, int sz) {
        for (HoldGroundData data : dataMap.values()) {
            if (data.regionX == rx && data.regionZ == rz && data.subX == sx && data.subZ == sz) {
                return data;
            }
        }
        return null;
    }

    @Override
    public void onPlayerInSubregion(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted()) {
            return;
        }

        UUID instanceId = progress.missionInstanceId();
        long now = level.getGameTime();

        int subMinX = regionX * RegionData.REGION_SIZE_BLOCKS + subX * SubRegionPos.SUBREGION_SIZE_BLOCKS;
        int subMaxX = subMinX + SubRegionPos.SUBREGION_SIZE_BLOCKS - 1;
        int subMinZ = regionZ * RegionData.REGION_SIZE_BLOCKS + subZ * SubRegionPos.SUBREGION_SIZE_BLOCKS;
        int subMaxZ = subMinZ + SubRegionPos.SUBREGION_SIZE_BLOCKS - 1;
        int centerX = (subMinX + subMaxX) / 2;
        int centerZ = (subMinZ + subMaxZ) / 2;

        HoldGroundData data = dataMap.computeIfAbsent(instanceId, id -> {
            int surfaceY = EnemyEncounterSpawner.findDryLandSurfaceY(level, centerX, centerZ);
            if (surfaceY == Integer.MIN_VALUE) {
                surfaceY = player.getBlockY();
            }
            BlockPos centerPos = new BlockPos(centerX, surfaceY, centerZ);
            HoldGroundData hg = new HoldGroundData(regionX, regionZ, subX, subZ, centerPos);
            boolean hasSavedProgress = (progress.currentProgress() > 0 || progress.phaseIndex() > 0);
            hg.defenseIntegrity = hasSavedProgress ? Math.max(1.0F, Math.min(100.0F, progress.currentProgress())) : 100.0F;
            if (progress.phaseIndex() > 10) {
                hg.inGrace = true;
                hg.currentWave = Math.max(1, Math.min(TOTAL_WAVES - 1, progress.phaseIndex() - 11));
                int secsLeft = Math.max(1, Math.min(15, progress.secondaryCurrentProgress()));
                hg.graceEndTick = now + secsLeft * 20L;
            } else if (progress.phaseIndex() >= 1) {
                hg.currentWave = Math.min(TOTAL_WAVES, progress.phaseIndex());
                hg.waveKillTarget = Math.max(1, progress.secondaryTargetProgress());
                hg.waveKills = Math.max(0, Math.min(hg.waveKillTarget, progress.secondaryCurrentProgress()));
            }
            progress.setTargetProgress(100);
            progress.setCurrentProgress(Math.round(hg.defenseIntegrity));
            progress.setMissionSiteAnchor(centerPos);
            return hg;
        });

        // 1. Wave & Grace Period Lifecycle
        if (data.currentWave == 0 && !data.inGrace) {
            startNextWave(level, regionX, regionZ, subX, subZ, progress, data, now);
        } else if (!data.inGrace && data.waveKills >= data.waveKillTarget) {
            if (handleWaveCleared(level, regionX, regionZ, subX, subZ, progress, data, now)) {
                return;
            }
        } else if (data.inGrace && now >= data.graceEndTick) {
            data.inGrace = false;
            startNextWave(level, regionX, regionZ, subX, subZ, progress, data, now);
        }

        // 2. Repeating directional warhorn every 8 seconds during active wave
        if (!data.inGrace && now - data.lastHornTick >= HORN_INTERVAL_TICKS) {
            List<AttackRoamerManager.ActiveSquad> squads =
                    AttackRoamerManager.getActiveSquadsForSubRegion(regionX, regionZ, subX, subZ);
            if (playHornFromSquads(level, squads)) {
                data.lastHornTick = now;
            }
        }

        // 3. Integrity Decay / Passive Recovery Evaluation (every 20 ticks = 1s)
        if (now - data.lastDecayTick >= 20L) {
            data.lastDecayTick = now;

            List<AttackRoamerManager.ActiveSquad> activeSquads =
                    AttackRoamerManager.getActiveSquadsForSubRegion(regionX, regionZ, subX, subZ);
            int invadersAtGoal = countAttackersNearGoals(level, activeSquads);

            boolean playerInSubregion = false;
            for (ServerPlayer sp : level.players()) {
                if (sp.isAlive() && !sp.isSpectator()) {
                    int px = sp.getBlockX();
                    int pz = sp.getBlockZ();
                    if (px >= subMinX && px <= subMaxX && pz >= subMinZ && pz <= subMaxZ) {
                        playerInSubregion = true;
                        break;
                    }
                }
            }

            if (invadersAtGoal > 0) {
                float decay = Math.min(MAX_DECAY_PER_SEC, invadersAtGoal * DECAY_PER_ENEMY_PER_SEC);
                data.defenseIntegrity = Math.max(0.0F, data.defenseIntegrity - decay);
            } else if (playerInSubregion && data.defenseIntegrity < 100.0F) {
                data.defenseIntegrity = Math.min(100.0F, data.defenseIntegrity + PASSIVE_RECOVERY_PER_SEC);
            }

            syncHudProgress(progress, data, now);
            RegionData regions = RegionData.get(level);
            if (regions != null) {
                regions.setDirty();
            }

            if (data.defenseIntegrity <= 0.0F) {
                ActiveCampaignMissionManager.failMission(level, regionX, regionZ, subX, subZ, progress,
                        Component.translatable("log.terrafront.mission.chokepoint_overrun_reason"));
                dataMap.remove(instanceId);
                return;
            }

            ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        }
    }

    private void startNextWave(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            HoldGroundData data,
            long now) {
        data.currentWave++;
        data.inGrace = false;
        data.waveKills = 0;

        float attackerRes = DefeatInvadingForcesMissionHandler.resolveAttackerResistance(level, regionX, regionZ);
        data.waveKillTarget = Math.max(1, EnemyEncounterSpawner.getExpectedDefenseSquadSize(level, attackerRes));

        List<AttackRoamerManager.ActiveSquad> existing =
                AttackRoamerManager.getActiveSquadsForSubRegion(regionX, regionZ, subX, subZ);
        boolean hasLivingAttacker = false;
        for (AttackRoamerManager.ActiveSquad squad : existing) {
            if (squad.countLiving(level) > 0) {
                hasLivingAttacker = true;
                break;
            }
        }

        RegionData regions = RegionData.get(level);
        if (!hasLivingAttacker && regions != null) {
            RegionData.SiegeCampaign siege = regions.getSiege(regionX, regionZ);
            if (siege != null && siege.attacker() == Faction.PILLAGER_CONQUERORS) {
                AttackRoamerManager.ActiveSquad spawned =
                        AttackRoamerManager.spawnSquadForSubRegion(level, regions, regionX, regionZ, subX, subZ, siege);
                if (spawned != null) {
                    existing = List.of(spawned);
                }
            }
        }

        if (playHornFromSquads(level, existing)) {
            data.lastHornTick = now;
        }

        syncHudProgress(progress, data, now);
        if (regions != null) {
            regions.setDirty();
        }
        ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
    }

    private static int countAttackersNearGoals(ServerLevel level, List<AttackRoamerManager.ActiveSquad> squads) {
        if (squads.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (AttackRoamerManager.ActiveSquad squad : squads) {
            double gx = squad.goalX() + 0.5D;
            double gz = squad.goalZ() + 0.5D;
            for (UUID mobUuid : squad.memberUuids()) {
                Entity e = level.getEntity(mobUuid);
                if (e != null && e.isAlive()) {
                    double dx = e.getX() - gx;
                    double dz = e.getZ() - gz;
                    if (dx * dx + dz * dz <= GOAL_REACH_RADIUS_SQ) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static boolean playHornFromSquads(ServerLevel level, List<AttackRoamerManager.ActiveSquad> squads) {
        for (AttackRoamerManager.ActiveSquad squad : squads) {
            if (playHornFromSquad(level, squad)) {
                return true;
            }
        }
        return false;
    }

    private static boolean playHornFromSquad(ServerLevel level, AttackRoamerManager.ActiveSquad squad) {
        for (UUID mobUuid : squad.memberUuids()) {
            Entity e = level.getEntity(mobUuid);
            if (e != null && e.isAlive()) {
                level.playSound(null, e.getX(), e.getY(), e.getZ(),
                        SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, HORN_VOLUME, 1.0F);
                return true;
            }
        }
        return false;
    }

    private boolean handleWaveCleared(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            HoldGroundData data,
            long now) {
        if (data.currentWave >= TOTAL_WAVES) {
            if (data.defenseIntegrity > 0.0F) {
                AttackRoamerManager.disperseSubRegionSquads(level, regionX, regionZ, subX, subZ);
                ActiveCampaignMissionManager.completeMission(level, regionX, regionZ, subX, subZ, progress);
                dataMap.remove(progress.missionInstanceId());
                return true;
            }
            return false;
        }
        data.inGrace = true;
        data.graceEndTick = now + GRACE_TICKS;
        syncHudProgress(progress, data, now);
        ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        return false;
    }

    private static void syncHudProgress(ActiveSubRegionProgress progress, HoldGroundData data, long now) {
        progress.setTargetProgress(100);
        int integrityDisplay = (data.defenseIntegrity <= 0.0F) ? 0 : Math.max(1, Math.round(data.defenseIntegrity));
        progress.setCurrentProgress(integrityDisplay);

        if (data.inGrace) {
            int nextWave = Math.min(TOTAL_WAVES, data.currentWave + 1);
            int secsLeft = (int) Math.max(0L, (data.graceEndTick - now + 19L) / 20L);
            progress.setPhaseIndex(10 + nextWave);
            progress.setSecondaryCurrentProgress(secsLeft);
            progress.setSecondaryTargetProgress(15);
        } else {
            int wave = Math.max(1, Math.min(TOTAL_WAVES, data.currentWave));
            int total = Math.max(1, data.waveKillTarget);
            int defeated = Math.max(0, Math.min(total, data.waveKills));
            progress.setPhaseIndex(wave);
            progress.setSecondaryCurrentProgress(defeated);
            progress.setSecondaryTargetProgress(total);
        }
    }

    @Override
    public boolean onEntityKilled(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            Faction mobFaction,
            String mobRoleName,
            Mob mob
    ) {
        if (progress == null || progress.isCompleted() || mob == null || mobFaction != Faction.PILLAGER_CONQUERORS) {
            return false;
        }

        UUID instanceId = progress.missionInstanceId();
        HoldGroundData data = dataMap.get(instanceId);
        if (data == null || data.inGrace || data.currentWave == 0) {
            return false;
        }

        AttackRoamerManager.ActiveSquad squad = AttackRoamerManager.getSquadForMob(mob.getUUID());
        boolean belongsToSubRegionSquad = (squad != null
                && squad.targetSubX() == subX
                && squad.targetSubZ() == subZ);
        boolean isAttackRoamerTag = mob.getPersistentData().getBoolean("isAttackRoamer")
                || mob.getTags().contains("terrafront_attack_roamer");
        if (!belongsToSubRegionSquad && !isAttackRoamerTag) {
            return false;
        }

        data.waveKills++;
        long now = level.getGameTime();
        syncHudProgress(progress, data, now);

        RegionData regions = RegionData.get(level);
        if (regions != null) {
            regions.setDirty();
        }

        if (data.waveKills >= data.waveKillTarget) {
            handleWaveCleared(level, regionX, regionZ, subX, subZ, progress, data, now);
        } else {
            ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        }
        return true;
    }

    @Override
    public boolean onBlockBroken(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            BlockPos pos,
            BlockState state,
            ServerPlayer player
    ) {
        return false;
    }

    @Override
    public void onCleanup(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress
    ) {
        if (progress != null) {
            dataMap.remove(progress.missionInstanceId());
            AttackRoamerManager.disperseSubRegionSquads(level, regionX, regionZ, subX, subZ);
        }
    }
}
