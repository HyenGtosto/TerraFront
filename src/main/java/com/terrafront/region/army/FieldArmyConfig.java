package com.terrafront.region.army;

/**
 * Centralized playtest-tunable constants for Pillager Mobile Field Army combat coordination.
 */
public final class FieldArmyConfig {

    public static final int INTACT_CONCURRENT_CAP = 46;
    public static final int DECAPITATED_CONCURRENT_CAP = 30;
    public static final int MIN_CONCURRENT_CAP = 16;

    public static final int INITIAL_VANGUARD_INTACT = 38;
    public static final int INITIAL_VANGUARD_DECAPITATED = 26;
    public static final int PLATOON_SIZE = 7;

    public static final long BASE_REINFORCE_INTERVAL_TICKS = 160L;
    public static final long BARRACKS_REINFORCE_DELAY_TICKS = 40L;

    public static final double ROUT_KILL_FRACTION = 0.85D;

    public static final long DIRECTOR_TICK_INTERVAL = 10L;
    public static final long THREAT_EVAL_INTERVAL = 20L;

    public static final long BASE_TACTIC_DURATION_TICKS = 360L;
    public static final long BASE_TACTIC_COOLDOWN_TICKS = 120L;

    public static final int VOLLEY_MAX_SHOOTERS = 6;
    public static final int STAGGERED_MAX_SHOOTERS = 5;
    public static final int VOLLEY_TELEGRAPH_TICKS = 20;
    public static final int VOLLEY_WINDOW_TICKS = 30;
    public static final int VOLLEY_RELOAD_TICKS = 80;
    public static final int STAGGERED_ROTATE_TICKS = 25;

    public static final double DIRECT_STEER_DIST = 3.2D;
    public static final int STAGGERED_REPATH_MODULO = 10;
    public static final double LONG_RANGE_RECYCLE_DIST = 64.0D;
    public static final long LONG_RANGE_RECYCLE_TICKS = 80L;

    private FieldArmyConfig() {
    }

    /**
     * Returns true once the battalion reaches the 85% Broken Morale rout threshold,
     * regardless of surviving tactical structures.
     */
    public static boolean isRoutThresholdReached(int currentKills, int requiredKills) {
        if (requiredKills <= 0) {
            return false;
        }
        int threshold = (int) Math.ceil(requiredKills * ROUT_KILL_FRACTION);
        return currentKills >= threshold;
    }

    /**
     * Returns true when a Field Battle is currently active or the army region is already fully conquered.
     * Post-abandon states keep {@code underSiege == true} with {@code existingSiegeMask == 0}, allowing relaunch.
     */
    public static boolean isArmyBattleActiveOrConquered(boolean underSiege, int existingSiegeMask, int conqueredMask) {
        return (conqueredMask & 0xF) == 0xF || (underSiege && (existingSiegeMask & 0xF) != 0);
    }

    /**
     * Determines whether the unified Field Battle button should be clickable.
     * Uses region-level reachability so bordering from South/East works even when NW bit 0 is unset.
     */
    public static boolean isArmyMissionButtonEnabled(
            boolean inFaction,
            boolean regionReachable,
            boolean underSiege,
            int existingSiegeMask,
            int conqueredMask
    ) {
        return inFaction && regionReachable && !isArmyBattleActiveOrConquered(underSiege, existingSiegeMask, conqueredMask);
    }

    public static int computeArmyLaunchableMask(boolean underSiege, int existingSiegeMask, int conqueredMask) {
        return isArmyBattleActiveOrConquered(underSiege, existingSiegeMask, conqueredMask) ? 0 : 0xF;
    }
}
