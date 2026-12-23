package com.terrafront.region.army;

import net.minecraft.world.entity.Mob;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-battle ranged firing token budget preventing large Pillager fire-support ranks
 * from instakilling players simultaneously, while driving synchronized VOLLEY_FIRE bursts.
 */
public final class ArmyVolleyBudget {

    public enum VolleyPhase {
        TELEGRAPH,
        FIRING,
        RELOAD_WINDOW
    }

    private static final Map<UUID, ArmyVolleyBudget> BUDGETS_BY_BATTLE = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> MOB_TO_BATTLE = new ConcurrentHashMap<>();

    private final UUID battleId;
    private final Set<UUID> activeTokens = ConcurrentHashMap.newKeySet();
    private VolleyPhase phase = VolleyPhase.TELEGRAPH;
    private long phaseStartTick = Long.MIN_VALUE;
    private long lastRotateTick = Long.MIN_VALUE;
    private int rotationCursor = 0;
    private boolean lastVolleyActive = false;

    public ArmyVolleyBudget(UUID battleId) {
        this.battleId = battleId;
    }

    public VolleyPhase phase() {
        return phase;
    }

    public Set<UUID> activeTokens() {
        return Set.copyOf(activeTokens);
    }

    public static void registerBudget(ArmyVolleyBudget budget) {
        if (budget != null && budget.battleId != null) {
            BUDGETS_BY_BATTLE.put(budget.battleId, budget);
        }
    }

    public static void registerMob(UUID mobId, UUID battleId) {
        if (mobId != null && battleId != null) {
            MOB_TO_BATTLE.put(mobId, battleId);
        }
    }

    public static void unregisterBattle(UUID battleId) {
        if (battleId == null) return;
        BUDGETS_BY_BATTLE.remove(battleId);
        MOB_TO_BATTLE.entrySet().removeIf(e -> battleId.equals(e.getValue()));
    }

    public static void unregisterMob(UUID mobId) {
        if (mobId != null) {
            MOB_TO_BATTLE.remove(mobId);
        }
    }

    /**
     * Global O(1) gate called from Marksman/Rifleman aiming goals.
     * Non-army mobs immediately return {@code true}.
     */
    public static boolean canFireNow(Mob mob, long gameTime) {
        if (mob == null) {
            return true;
        }
        UUID battleId = MOB_TO_BATTLE.get(mob.getUUID());
        if (battleId == null) {
            return true;
        }
        ArmyVolleyBudget budget = BUDGETS_BY_BATTLE.get(battleId);
        if (budget == null) {
            return true;
        }
        return budget.canUnitFire(mob.getUUID(), gameTime);
    }

    public static void clearAll() {
        BUDGETS_BY_BATTLE.clear();
        MOB_TO_BATTLE.clear();
    }

    public void tick(long gameTime, boolean volleyTacticActive, List<UUID> rankedFireSupportIds) {
        if (rankedFireSupportIds == null || rankedFireSupportIds.isEmpty()) {
            activeTokens.clear();
            return;
        }

        if (volleyTacticActive) {
            if (!lastVolleyActive || phaseStartTick == Long.MIN_VALUE) {
                phase = VolleyPhase.TELEGRAPH;
                phaseStartTick = gameTime;
                activeTokens.clear();
            }
            long elapsed = gameTime - phaseStartTick;
            switch (phase) {
                case TELEGRAPH -> {
                    activeTokens.clear();
                    if (elapsed >= FieldArmyConfig.VOLLEY_TELEGRAPH_TICKS) {
                        phase = VolleyPhase.FIRING;
                        phaseStartTick = gameTime;
                        grantRotatingTokens(rankedFireSupportIds, FieldArmyConfig.VOLLEY_MAX_SHOOTERS);
                    }
                }
                case FIRING -> {
                    if (elapsed >= FieldArmyConfig.VOLLEY_WINDOW_TICKS) {
                        phase = VolleyPhase.RELOAD_WINDOW;
                        phaseStartTick = gameTime;
                        activeTokens.clear();
                    } else if (activeTokens.isEmpty()) {
                        grantRotatingTokens(rankedFireSupportIds, FieldArmyConfig.VOLLEY_MAX_SHOOTERS);
                    }
                }
                case RELOAD_WINDOW -> {
                    activeTokens.clear();
                    if (elapsed >= FieldArmyConfig.VOLLEY_RELOAD_TICKS) {
                        phase = VolleyPhase.TELEGRAPH;
                        phaseStartTick = gameTime;
                    }
                }
            }
        } else {
            phase = VolleyPhase.FIRING;
            if (lastVolleyActive || lastRotateTick == Long.MIN_VALUE
                    || (gameTime - lastRotateTick) >= FieldArmyConfig.STAGGERED_ROTATE_TICKS
                    || activeTokens.isEmpty()) {
                lastRotateTick = gameTime;
                grantRotatingTokens(rankedFireSupportIds, FieldArmyConfig.STAGGERED_MAX_SHOOTERS);
            }
        }
        lastVolleyActive = volleyTacticActive;
    }

    private void grantRotatingTokens(List<UUID> shooters, int cap) {
        Set<UUID> next = new HashSet<>();
        int count = Math.min(cap, shooters.size());
        for (int i = 0; i < count; i++) {
            int idx = Math.floorMod(rotationCursor + i, shooters.size());
            UUID id = shooters.get(idx);
            if (id != null) {
                next.add(id);
            }
        }
        rotationCursor = Math.floorMod(rotationCursor + count, shooters.size());
        activeTokens.clear();
        activeTokens.addAll(next);
    }

    public boolean canUnitFire(UUID mobId, long gameTime) {
        return mobId != null && activeTokens.contains(mobId);
    }
}
