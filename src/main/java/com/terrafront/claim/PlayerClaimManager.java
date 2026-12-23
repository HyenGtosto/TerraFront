package com.terrafront.claim;

import com.terrafront.ai.AIAttackManager;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.util.TerrafrontMessages;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles periodic decay of abandoned coreless {@link ClaimStage#SEMI_OWNED} regions
 * and live synchronization of per-faction War-Ready state transitions.
 */
public final class PlayerClaimManager {
    public static final long SEMI_OWNED_DECAY_TICKS = 72_000L;      // 60 minutes
    public static final long TURBO_SEMI_OWNED_DECAY_TICKS = 1_200L; // 60 seconds in turbo cooldown

    private static final Map<UUID, Boolean> LAST_WAR_READY = new ConcurrentHashMap<>();

    private PlayerClaimManager() {
    }

    public static void clearSessionState() {
        LAST_WAR_READY.clear();
    }

    public static long effectiveDecayTicks() {
        return AIAttackManager.isTurboCooldown() ? TURBO_SEMI_OWNED_DECAY_TICKS : SEMI_OWNED_DECAY_TICKS;
    }

    public static boolean shouldDecaySemiOwned(
            ClaimStage stage,
            boolean claimCoreInstalled,
            boolean underSiege,
            long lastVisitTick,
            long gameTime,
            long decayDurationTicks
    ) {
        if (stage != ClaimStage.SEMI_OWNED || claimCoreInstalled || underSiege) {
            return false;
        }
        return gameTime >= lastVisitTick && (gameTime - lastVisitTick) >= decayDurationTicks;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null || level.getGameTime() % 20L != 0L) {
            return;
        }
        RegionData regions = RegionData.get(level);
        PlayerFactionData factionData = PlayerFactionData.get(level);
        long gameTime = level.getGameTime();
        long decayTicks = effectiveDecayTicks();
        List<ServerPlayer> onlinePlayers = level.players();

        for (long key : regions.getSavedRegionKeysSnapshot()) {
            int rx = ChunkPos.getX(key);
            int rz = ChunkPos.getZ(key);
            RegionData.RegionState state = regions.getSavedRegionState(rx, rz);
            if (state == null
                    || state.owner() != Faction.HUMANITY
                    || state.claimStage() != ClaimStage.SEMI_OWNED
                    || state.claimCoreInstalled()) {
                continue;
            }
            if (regions.getSiege(rx, rz) != null) {
                regions.refreshLastFactionVisitTick(rx, rz, gameTime);
                continue;
            }
            UUID ownerPfId = state.playerFactionId();
            if (ownerPfId != null && isAnyFactionMemberInRegion(onlinePlayers, factionData, ownerPfId, rx, rz)) {
                regions.refreshLastFactionVisitTick(rx, rz, gameTime);
                continue;
            }
            if (shouldDecaySemiOwned(state.claimStage(), state.claimCoreInstalled(), false, state.lastFactionVisitTick(), gameTime, decayTicks)) {
                regions.expireSemiOwnedRegion(level, rx, rz);
            }
        }
    }

    private static boolean isAnyFactionMemberInRegion(
            List<ServerPlayer> players,
            PlayerFactionData factionData,
            UUID targetPfId,
            int rx,
            int rz
    ) {
        for (ServerPlayer player : players) {
            if (player.isSpectator() || !player.isAlive()) {
                continue;
            }
            int prx = Math.floorDiv(player.getBlockX(), RegionData.REGION_SIZE_BLOCKS);
            int prz = Math.floorDiv(player.getBlockZ(), RegionData.REGION_SIZE_BLOCKS);
            if (prx != rx || prz != rz) {
                continue;
            }
            PlayerFaction pf = factionData.getFactionByPlayer(player.getUUID());
            if (pf != null && targetPfId.equals(pf.getId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether a faction's live War-Ready status transitioned and notifies/syncs clients if so.
     */
    public static void syncWarReadyIfChanged(ServerLevel level, UUID playerFactionId) {
        if (level == null || playerFactionId == null || level.getServer() == null) {
            return;
        }
        boolean nowReady = RegionData.get(level).isFactionWarReady(playerFactionId);
        Boolean previous = LAST_WAR_READY.put(playerFactionId, nowReady);
        if (previous != null && previous.booleanValue() == nowReady) {
            return;
        }

        PlayerFaction faction = PlayerFactionData.get(level).getFactionById(playerFactionId);
        if (faction == null) {
            return;
        }

        if (previous != null) {
            String chatKey = nowReady ? "chat.terrafront.faction.war_ready_entered" : "chat.terrafront.faction.war_ready_lost";
            String logKey = nowReady ? "log.terrafront.faction.war_ready_entered" : "log.terrafront.faction.war_ready_lost";
            RegionData.get(level).addFactionLog(level, Component.translatable(logKey, faction.getName()), Set.of(playerFactionId));
            TerrafrontMessages.sendChatToFactions(level, List.of(playerFactionId), chatKey, faction.getName());
        }
        PlayerFactionData.get(level).syncToFaction(faction, level.getServer());
    }
}
