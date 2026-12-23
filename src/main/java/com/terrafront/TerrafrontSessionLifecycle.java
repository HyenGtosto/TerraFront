package com.terrafront;

import com.terrafront.ai.AIAttackManager;
import com.terrafront.ai.GarrisonAlertManager;
import com.terrafront.ai.MeleeEngagementManager;
import com.terrafront.ai.WallBreakerDistressManager;
import com.terrafront.entity.AlliedFactionHelper;
import com.terrafront.entity.SmokeScreenEntity;
import com.terrafront.event.RegionTriggerEvents;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.FieldBattleManager;
import com.terrafront.mission.QuickRespawnManager;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshotManager;
import com.terrafront.mission.site.snapshot.PendingSalvageManager;
import com.terrafront.network.RequestRegionMapPayload;
import com.terrafront.region.RegionData;
import com.terrafront.core.TerrafrontWorldLogger;
import com.terrafront.region.base.PersistentBaseProtectionManager;
import com.terrafront.region.base.hq.HQGatePortcullisController;
import com.terrafront.region.base.hq.HQSquadPatrolManager;
import com.terrafront.region.generator.ProceduralRegionGenerator;
import com.terrafront.region.terrain.BiomeElevation;
import com.terrafront.region.terrain.RegionBiomeCache;
import com.terrafront.region.terrain.TerrainClassifier;
import com.terrafront.spawn.AttackRoamerManager;
import com.terrafront.spawn.MissionEntityTracker;
import com.terrafront.spawn.RoamingEntityTracker;
import com.terrafront.spawn.SubregionPatrolManager;
import net.minecraft.server.level.ServerPlayer;

/**
 * Central lifecycle reset coordinator preventing stale world-scoped caches,
 * timers, and per-player tracking maps from leaking across singleplayer worlds
 * or player disconnects.
 */
public final class TerrafrontSessionLifecycle {

    private TerrafrontSessionLifecycle() {
    }

    /**
     * Clears purely transient session caches and runtime entity/map trackers.
     * Preserves NBT-persisted campaign and salvage collections loaded with RegionData.
     */
    public static void resetTransientSessionCaches() {
        RequestRegionMapPayload.clearSessionsAndRateLimits();
        com.terrafront.block.CommandTerminalRegistry.clearAll();
        ProceduralRegionGenerator.getInstance().clearAllCaches();
        RegionBiomeCache.clearAll();
        BiomeElevation.clearCache();
        TerrainClassifier.clearCaches();
        RegionData.clearSessionCaches();
        PersistentBaseProtectionManager.clearCache();
        AIAttackManager.resetSessionState();
        com.terrafront.region.army.ArmyEncampmentManager.resetSessionState();
        com.terrafront.region.army.FieldArmyDirectorManager.clearAll();
        HQGatePortcullisController.cleanup();
        HQSquadPatrolManager.cleanup();
        AttackRoamerManager.resetSessionState();
        SubregionPatrolManager.resetSessionState();
        RoamingEntityTracker.clearAll();
        MissionEntityTracker.clearAll();
        MeleeEngagementManager.clearAll();
        SmokeScreenEntity.clearAll();
        AlliedFactionHelper.clearPendingKnockback();
        com.terrafront.effect.CryoFreezeHandler.clearAll();
        com.terrafront.network.TurretManualAimPayload.clearRateLimits();
        RegionTriggerEvents.clearAll();
        FieldBattleManager.clearAll();
        QuickRespawnManager.clearSessionState();
        GarrisonAlertManager.clearSessionState();
        WallBreakerDistressManager.clearSessionState();
        com.terrafront.claim.PlayerClaimActivityTracker.clearAll();
        com.terrafront.claim.PlayerClaimManager.clearSessionState();
        com.terrafront.region.bridge.SubregionBridge.clearPathfindableCache();
    }

    public static void onOverworldLoad() {
        resetTransientSessionCaches();
    }

    public static void onServerStarted() {
        resetTransientSessionCaches();
    }

    public static void onServerStoppingOrUnload() {
        MissionSiteSnapshotManager.clearAll();
        ActiveCampaignMissionManager.clearAll();
        PendingSalvageManager.clearAll();
        com.terrafront.claim.PlayerConstructionTracker.getInstance().clear();
        TerrafrontWorldLogger.flushAndShutdown();
        resetTransientSessionCaches();
    }

    public static void onPlayerLoggedOut(ServerPlayer player) {
        if (player == null) {
            return;
        }
        com.terrafront.network.TurretManualAimPayload.clearPlayer(player.getUUID());
        RequestRegionMapPayload.clearActiveSession(player);
        RequestRegionMapPayload.clearPlayerTerrainCache(player.getUUID());
        RegionTriggerEvents.removePlayer(player.getUUID());
        FieldBattleManager.removePlayer(player.getUUID());
        QuickRespawnManager.removePlayer(player.getUUID());
        MeleeEngagementManager.removePlayer(player.getUUID());
        com.terrafront.claim.PlayerClaimActivityTracker.removePlayer(player.getUUID());
    }
}
