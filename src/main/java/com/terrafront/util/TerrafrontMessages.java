package com.terrafront.util;

import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Centralized server-safe dispatcher for Terrafront player-facing chat and action bar notifications.
 * Enforces strict prefix-to-channel mapping and relevant-faction scoping with no whole-server fallback.
 */
public final class TerrafrontMessages {

    public static final String CHAT_PREFIX = "chat.terrafront.";
    public static final String ACTIONBAR_PREFIX = "actionbar.terrafront.";

    private TerrafrontMessages() {
    }

    public static void requireChatKey(String key) {
        if (key == null || !key.startsWith(CHAT_PREFIX)) {
            throw new IllegalArgumentException("Expected '" + CHAT_PREFIX + "*' key for chat message, got: " + key);
        }
    }

    public static void requireActionBarKey(String key) {
        if (key == null || !key.startsWith(ACTIONBAR_PREFIX)) {
            throw new IllegalArgumentException("Expected '" + ACTIONBAR_PREFIX + "*' key for action bar message, got: " + key);
        }
    }

    public static void sendChat(ServerPlayer player, String key, Object... args) {
        requireChatKey(key);
        if (player == null) {
            return;
        }
        player.sendSystemMessage(Component.translatable(key, args), false);
    }

    public static void sendActionBar(Player player, String key, Object... args) {
        requireActionBarKey(key);
        if (player == null) {
            return;
        }
        player.displayClientMessage(Component.translatable(key, args), true);
    }

    public static void sendChatToFactions(ServerLevel level, Collection<UUID> factionIds, String key, Object... args) {
        requireChatKey(key);
        List<ServerPlayer> recipients = resolveFactionPlayers(level, factionIds, true);
        if (recipients.isEmpty()) {
            return;
        }
        Component msg = Component.translatable(key, args);
        for (ServerPlayer player : recipients) {
            player.sendSystemMessage(msg, false);
        }
    }

    public static void sendActionBarToFactions(ServerLevel level, Collection<UUID> factionIds, String key, Object... args) {
        requireActionBarKey(key);
        List<ServerPlayer> recipients = resolveFactionPlayersInLevel(level, factionIds);
        if (recipients.isEmpty()) {
            return;
        }
        Component msg = Component.translatable(key, args);
        for (ServerPlayer player : recipients) {
            player.displayClientMessage(msg, true);
        }
    }

    public static List<ServerPlayer> resolveFactionPlayersInLevel(ServerLevel level, Collection<UUID> factionIds) {
        return resolveFactionPlayers(level, factionIds, false);
    }

    public static Set<UUID> collectNonNullIds(UUID... ids) {
        Set<UUID> result = new LinkedHashSet<>();
        if (ids != null) {
            for (UUID id : ids) {
                if (id != null) {
                    result.add(id);
                }
            }
        }
        return result;
    }

    private static List<ServerPlayer> resolveFactionPlayers(
            ServerLevel level, Collection<UUID> factionIds, boolean allDimensions
    ) {
        if (level == null || level.getServer() == null || factionIds == null || factionIds.isEmpty()) {
            return List.of();
        }
        Set<UUID> validIds = new LinkedHashSet<>();
        for (UUID id : factionIds) {
            if (id != null) {
                validIds.add(id);
            }
        }
        if (validIds.isEmpty()) {
            return List.of();
        }
        ServerLevel overworld = level.getServer().overworld();
        PlayerFactionData factionData = PlayerFactionData.get(overworld != null ? overworld : level);
        if (factionData == null) {
            return List.of();
        }
        List<ServerPlayer> candidates = allDimensions
                ? level.getServer().getPlayerList().getPlayers()
                : level.players();
        List<ServerPlayer> recipients = new ArrayList<>();
        for (ServerPlayer player : candidates) {
            PlayerFaction pf = factionData.getFactionByPlayer(player.getUUID());
            if (pf != null && validIds.contains(pf.getId())) {
                recipients.add(player);
            }
        }
        return recipients;
    }
}
