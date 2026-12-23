package com.terrafront.block;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Transient server-side registry of loaded formed 2x2 Command Terminal master (NW) positions.
 * Enables live war-state payload pushes to nearby terminals without scanning chunks.
 */
public final class CommandTerminalRegistry {
    private static final Map<ResourceKey<Level>, Set<BlockPos>> FORMED_TERMINALS = new ConcurrentHashMap<>();

    private CommandTerminalRegistry() {
    }

    public static void register(ServerLevel level, BlockPos masterPos) {
        if (level == null || masterPos == null) {
            return;
        }
        FORMED_TERMINALS.computeIfAbsent(level.dimension(), k -> ConcurrentHashMap.newKeySet())
                .add(masterPos.immutable());
    }

    public static void unregister(ServerLevel level, BlockPos masterPos) {
        if (level == null || masterPos == null) {
            return;
        }
        Set<BlockPos> positions = FORMED_TERMINALS.get(level.dimension());
        if (positions != null) {
            positions.remove(masterPos);
            if (positions.isEmpty()) {
                FORMED_TERMINALS.remove(level.dimension());
            }
        }
    }

    public static boolean hasNearbyTerminal(ServerPlayer player, double maxDistSq) {
        if (player == null) {
            return false;
        }
        Set<BlockPos> positions = FORMED_TERMINALS.get(player.serverLevel().dimension());
        if (positions == null || positions.isEmpty()) {
            return false;
        }
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        for (BlockPos master : positions) {
            double cx = master.getX() + 1.0D;
            double cy = master.getY() + 0.5D;
            double cz = master.getZ() + 1.0D;
            double dx = px - cx;
            double dy = py - cy;
            double dz = pz - cz;
            if ((dx * dx + dy * dy + dz * dz) <= maxDistSq) {
                return true;
            }
        }
        return false;
    }

    public static void clearAll() {
        FORMED_TERMINALS.clear();
    }
}
