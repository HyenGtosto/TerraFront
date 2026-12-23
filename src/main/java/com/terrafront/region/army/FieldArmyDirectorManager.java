package com.terrafront.region.army;

import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.MissionType;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry and 10-tick server loop owning all active Pillager {@link FieldArmyDirector} instances
 * and exposing O(1) {@link #getUnitOrder(UUID)} lookups for army AI goals.
 */
public final class FieldArmyDirectorManager {

    private static final Map<Long, FieldArmyDirector> DIRECTORS_BY_REGION = new ConcurrentHashMap<>();
    private static final Map<UUID, ArmyUnitOrder> ORDERS_BY_MOB = new ConcurrentHashMap<>();

    private FieldArmyDirectorManager() {
    }

    public static ArmyUnitOrder getUnitOrder(UUID mobUuid) {
        return mobUuid != null ? ORDERS_BY_MOB.get(mobUuid) : null;
    }

    public static void onPlayerEngaged(ServerLevel level, int rx, int rz, ActiveSubRegionProgress progress) {
        if (level == null || progress == null || progress.targetFaction() != Faction.PILLAGER_CONQUERORS) {
            return;
        }
        long key = ChunkPos.asLong(rx, rz);
        DIRECTORS_BY_REGION.computeIfAbsent(key, k -> {
            RegionData regions = RegionData.get(level);
            ClusterArmy army = (regions != null) ? regions.getArmyAt(rx, rz) : null;
            boolean hqDestroyed = army != null && army.hqDestroyed();
            return new FieldArmyDirector(progress.missionInstanceId(), rx, rz, hqDestroyed);
        });
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        if (DIRECTORS_BY_REGION.isEmpty()) {
            return;
        }
        if (level.getGameTime() % FieldArmyConfig.DIRECTOR_TICK_INTERVAL != 0L) {
            return;
        }

        Iterator<Map.Entry<Long, FieldArmyDirector>> it = DIRECTORS_BY_REGION.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, FieldArmyDirector> entry = it.next();
            FieldArmyDirector director = entry.getValue();
            ActiveSubRegionProgress progress = ActiveCampaignMissionManager.getActiveProgress(
                    director.regionX(), director.regionZ(), 0, 0);
            if (progress == null || progress.isCompleted() || progress.missionType() != MissionType.FIELD_BATTLE) {
                clearOrdersForDirector(director);
                director.cleanup();
                it.remove();
                continue;
            }
            director.tick(level, progress);
            clearOrdersForDirector(director);
            ORDERS_BY_MOB.putAll(director.unitOrders());
        }
    }

    public static void onEntityKilled(ServerLevel level, int rx, int rz, Mob mob) {
        if (level == null || mob == null) {
            return;
        }
        FieldArmyDirector director = DIRECTORS_BY_REGION.get(ChunkPos.asLong(rx, rz));
        if (director == null) {
            return;
        }
        UUID killerId = null;
        if (mob.getKillCredit() instanceof ServerPlayer sp) {
            killerId = sp.getUUID();
        } else if (mob.getLastHurtByMob() instanceof ServerPlayer sp) {
            killerId = sp.getUUID();
        }
        if (killerId != null) {
            director.recordKillThreat(killerId, level.getGameTime());
        }
        ORDERS_BY_MOB.remove(mob.getUUID());
    }

    public static void onPlayerSiteDamage(int rx, int rz, ServerPlayer player, long gameTime) {
        if (player == null) return;
        FieldArmyDirector director = DIRECTORS_BY_REGION.get(ChunkPos.asLong(rx, rz));
        if (director != null) {
            director.recordSiteDamageThreat(player.getUUID(), gameTime);
        }
    }

    public static void onMobDespawn(net.neoforged.neoforge.event.entity.living.MobDespawnEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Mob mob = event.getEntity();
        if (mob.getPersistentData().getBoolean("terrafront_field_army")) {
            com.terrafront.spawn.ManagedSquadLifecycle.denyDespawnWithinRadius(event, level, mob, true);
        }
    }

    public static void onBattleCleanup(ServerLevel level, int rx, int rz) {
        FieldArmyDirector removed = DIRECTORS_BY_REGION.remove(ChunkPos.asLong(rx, rz));
        if (removed != null) {
            clearOrdersForDirector(removed);
            removed.cleanup();
        }
    }

    public static void clearAll() {
        for (FieldArmyDirector director : DIRECTORS_BY_REGION.values()) {
            director.cleanup();
        }
        DIRECTORS_BY_REGION.clear();
        ORDERS_BY_MOB.clear();
        ArmyVolleyBudget.clearAll();
    }

    private static void clearOrdersForDirector(FieldArmyDirector director) {
        UUID battleId = director.battleId();
        ORDERS_BY_MOB.entrySet().removeIf(e -> battleId.equals(e.getValue().battleId()));
    }
}
