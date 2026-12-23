package com.terrafront.ai;

import com.terrafront.ai.goal.combat.AlchemistCompoundSupportGoal;
import com.terrafront.ai.goal.patrol.CampPerimeterPatrolGoal;
import com.terrafront.ai.goal.patrol.CircularCourtyardLeashGoal;
import com.terrafront.ai.goal.hq.HQWallSentryGuardGoal;
import com.terrafront.ai.goal.mission.MissionPostGuardGoal;
import com.terrafront.ai.goal.patrol.OutpostMarksmanPatrolGoal;
import com.terrafront.ai.goal.patrol.PaddockScoutLeashGoal;
import com.terrafront.ai.goal.combat.StationaryAmbushScoutGoal;
import com.terrafront.ai.goal.combat.TowerCornerPatrolScoutGoal;
import com.terrafront.ai.goal.patrol.TrenchGarrisonLeashGoal;
import com.terrafront.entity.pillager.AbstractTerrafrontPillager;
import com.terrafront.entity.pillager.PillagerAlchemistEntity;
import com.terrafront.entity.pillager.PillagerCannoneerEntity;
import com.terrafront.entity.pillager.PillagerRapidbowEntity;
import com.terrafront.entity.pillager.PillagerRiflemanEntity;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import com.terrafront.entity.SmokeScreenEntity;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.MissionType;
import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import com.terrafront.region.Faction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Coordinates site-wide Garrison Alerted Status across tactical Pillager missions.
 * When any garrison member spots or is struck by a player, eligible allies at the same site
 * are alerted so they rally and engage instead of sitting passively at far posts.
 * Confined, perched, turret, base, and hidden ambush units are strictly excluded from unsafe movement.
 */
public final class GarrisonAlertManager {

    private static final long EVAL_INTERVAL_TICKS = 10L;
    private static final int ALERT_DURATION_TICKS = 300;
    private static final int HURT_RECENCY_TICKS = 40;
    private static final double ALERT_PROPAGATION_RADIUS = 32.0D;
    private static final double MAX_PLAYER_ALERT_DISTANCE = 44.0D;
    private static final double MAX_PLAYER_MAINTAIN_DISTANCE = 42.0D;
    private static final double MAX_ANCHOR_DISTANCE = 48.0D;
    private static final double TIGHT_POST_THRESHOLD = 8.0D;

    private static long lastEvalTick = 0L;

    private record SpotterSignal(Mob spotter, ServerPlayer player, int campIdx) {
    }

    private GarrisonAlertManager() {
    }

    public static void clearSessionState() {
        lastEvalTick = 0L;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        if (now - lastEvalTick < EVAL_INTERVAL_TICKS) {
            return;
        }
        lastEvalTick = now;

        List<ActiveSubRegionProgress> activeMissions = ActiveCampaignMissionManager.getAllActiveUncompletedMissions();
        if (activeMissions.isEmpty()) {
            return;
        }

        for (ActiveSubRegionProgress progress : activeMissions) {
            if (!isEligibleMission(progress)) {
                continue;
            }
            evaluateMissionGarrisonAlert(level, progress);
        }
    }

    private static boolean isEligibleMission(ActiveSubRegionProgress progress) {
        if (progress == null || progress.targetFaction() != Faction.PILLAGER_CONQUERORS) {
            return false;
        }
        MissionType type = progress.missionType();
        return switch (type) {
            case ELIMINATE_HOSTILES_EASY,
                 ELIMINATE_HOSTILES_HARD,
                 DEFEAT_INVADING_FORCES,
                 HOLD_THE_CHOKEPOINT,
                 FIELD_BATTLE,
                 WETLAND_SCOUT_AMBUSH,
                 TUNDRA_SNIPER_HUNT -> false;
            default -> true;
        };
    }

    private static void evaluateMissionGarrisonAlert(ServerLevel level, ActiveSubRegionProgress progress) {
        if (progress.trackedEntityUuids().isEmpty()) {
            return;
        }

        boolean scopeByCampIdx = progress.missionType() == MissionType.MOUNTAIN_RIDGE_CAMP;
        List<Mob> trackedMobs = new ArrayList<>();
        List<SpotterSignal> spotters = new ArrayList<>();

        for (UUID uuid : progress.trackedEntityUuids()) {
            Entity entity = level.getEntity(uuid);
            if (!(entity instanceof Mob mob) || !mob.isAlive() || mob.level() != level) {
                continue;
            }
            trackedMobs.add(mob);

            ServerPlayer contacted = findDirectSpotterTarget(mob);
            if (contacted != null) {
                if (mob instanceof AbstractTerrafrontPillager pillager) {
                    pillager.recordDirectPlayerContact(contacted);
                }
                int campIdx = readCampIndex(mob);
                spotters.add(new SpotterSignal(mob, contacted, campIdx));
            }
        }

        if (trackedMobs.isEmpty()) {
            return;
        }

        double propRadiusSq = ALERT_PROPAGATION_RADIUS * ALERT_PROPAGATION_RADIUS;
        double maxPlayerAlertSq = MAX_PLAYER_ALERT_DISTANCE * MAX_PLAYER_ALERT_DISTANCE;

        for (SpotterSignal sig : spotters) {
            for (Mob ally : trackedMobs) {
                if (ally == sig.spotter() || isAlertExcluded(ally)) {
                    continue;
                }
                if (scopeByCampIdx && sig.campIdx() >= 0) {
                    int allyCamp = readCampIndex(ally);
                    if (allyCamp >= 0 && allyCamp != sig.campIdx()) {
                        continue;
                    }
                }
                if (ally.distanceToSqr(sig.spotter()) > propRadiusSq) {
                    continue;
                }
                if (ally.distanceToSqr(sig.player()) > maxPlayerAlertSq) {
                    continue;
                }
                if (ally instanceof AbstractTerrafrontPillager pillager) {
                    pillager.applyGarrisonAlert(sig.player(), ALERT_DURATION_TICKS);
                } else if (ally.getTarget() == null || !ally.getTarget().isAlive()) {
                    ally.setTarget(sig.player());
                }
                if (ally instanceof PillagerScoutEntity scout) {
                    if (!scout.areDaggersDrawn()) {
                        scout.setDaggersDrawn(true);
                    }
                    if (scout.getActionState() == PillagerScoutEntity.ACTION_LOOK) {
                        scout.setActionState(PillagerScoutEntity.ACTION_NONE, 0);
                    }
                }
            }
        }

        // Keep alerted units engaged against their player and safely nudge mobile ground defenders into the fight
        BlockPos siteAnchor = progress.missionSiteAnchor();
        double maxMaintainSq = MAX_PLAYER_MAINTAIN_DISTANCE * MAX_PLAYER_MAINTAIN_DISTANCE;
        double maxAnchorSq = MAX_ANCHOR_DISTANCE * MAX_ANCHOR_DISTANCE;

        for (Mob mob : trackedMobs) {
            if (!(mob instanceof AbstractTerrafrontPillager pillager) || !pillager.isGarrisonAlerted()) {
                continue;
            }
            if (isAlertExcluded(mob) || isMobCurrentlyRetreating(mob)) {
                continue;
            }

            UUID alertTargetUuid = pillager.getGarrisonAlertTargetUuid();
            ServerPlayer targetPlayer = (alertTargetUuid != null)
                    ? (level.getPlayerByUUID(alertTargetUuid) instanceof ServerPlayer sp ? sp : null)
                    : null;
            if (!isValidSurvivalPlayer(targetPlayer) || targetPlayer.level() != level) {
                pillager.clearGarrisonAlert();
                continue;
            }
            if (mob.distanceToSqr(targetPlayer) > maxMaintainSq) {
                continue;
            }
            if (siteAnchor != null && mob.distanceToSqr(siteAnchor.getX() + 0.5D, siteAnchor.getY(), siteAnchor.getZ() + 0.5D) > maxAnchorSq) {
                continue;
            }

            LivingEntity currentTarget = mob.getTarget();
            if (currentTarget == null || !currentTarget.isAlive()) {
                pillager.applyGarrisonAlert(targetPlayer, ALERT_DURATION_TICKS);
            }

            if (mob instanceof PillagerScoutEntity scout) {
                if (!scout.areDaggersDrawn()) {
                    scout.setDaggersDrawn(true);
                }
                if (scout.getActionState() == PillagerScoutEntity.ACTION_LOOK) {
                    scout.setActionState(PillagerScoutEntity.ACTION_NONE, 0);
                }
            }

            if (!isPerchedOrConfined(mob)
                    && !mob.hasLineOfSight(targetPlayer)
                    && (mob.getNavigation().isDone() || !mob.getNavigation().isInProgress())) {
                nudgeTowardPlayerWithinFollowRange(level, mob, targetPlayer);
            }
        }
    }

    @Nullable
    private static ServerPlayer findDirectSpotterTarget(Mob spotter) {
        LivingEntity hurtBy = spotter.getLastHurtByMob();
        if (hurtBy instanceof ServerPlayer sp
                && isValidSurvivalPlayer(sp)
                && (spotter.tickCount - spotter.getLastHurtByMobTimestamp()) <= HURT_RECENCY_TICKS) {
            return sp;
        }
        LivingEntity target = spotter.getTarget();
        if (target instanceof ServerPlayer sp
                && isValidSurvivalPlayer(sp)
                && spotter.hasLineOfSight(sp)
                && !SmokeScreenEntity.isObstructedBySmoke(spotter.getEyePosition(), sp.getEyePosition())) {
            return sp;
        }
        return null;
    }

    private static int readCampIndex(Mob mob) {
        CompoundTag tag = mob.getPersistentData();
        return tag.contains("campIdx") ? tag.getInt("campIdx") : -1;
    }

    private static boolean isValidSurvivalPlayer(@Nullable ServerPlayer player) {
        return player != null && player.isAlive() && !player.isCreative() && !player.isSpectator();
    }

    private static boolean isAlertExcluded(Mob mob) {
        CompoundTag data = mob.getPersistentData();
        if (mob.getTags().contains("terrafront_no_garrison_alert")
                || data.getBoolean("terrafront_no_garrison_alert")
                || mob.getTags().contains("terrafront_ambush_scout")
                || data.getBoolean("terrafront_arctic_sniper")
                || mob.getTags().contains("terrafront_arctic_sniper")
                || data.getBoolean("terrafront_garrison")
                || mob.getTags().contains("terrafront_garrison")) {
            return true;
        }
        if (data.getBoolean("terrafront_deck_contained") && (mob.isInWater() || mob.isUnderWater())) {
            return true;
        }
        if (mob instanceof PillagerRapidbowEntity) {
            return true;
        }
        if (mob instanceof PillagerCannoneerEntity cannoneer && cannoneer.hasActiveBreachOrder()) {
            return true;
        }
        if (mob instanceof PillagerScoutEntity scout && scout.getActionState() == PillagerScoutEntity.ACTION_ALERT) {
            return true;
        }
        for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
            var g = wg.getGoal();
            if (g instanceof StationaryAmbushScoutGoal ambush && !ambush.isAmbushSprung()) {
                return true;
            }
            if (g instanceof TowerCornerPatrolScoutGoal || g instanceof AlchemistCompoundSupportGoal) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMobCurrentlyRetreating(Mob mob) {
        for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
            var g = wg.getGoal();
            if (g instanceof MissionPostGuardGoal post && post.isRetreating()) return true;
            if (g instanceof TrenchGarrisonLeashGoal trench && trench.isRetreating()) return true;
            if (g instanceof CircularCourtyardLeashGoal circle && circle.isRetreating()) return true;
            if (g instanceof CampPerimeterPatrolGoal camp && camp.isRetreating()) return true;
            if (g instanceof PaddockScoutLeashGoal paddock && paddock.isRetreating()) return true;
        }
        return false;
    }

    private static boolean isPerchedOrConfined(Mob mob) {
        CompoundTag data = mob.getPersistentData();
        if (mob instanceof PillagerRapidbowEntity
                || mob instanceof PillagerCannoneerEntity
                || data.getBoolean("terrafront_tower_sniper")
                || data.getBoolean("terrafront_stationary_sniper")
                || mob.getTags().contains("terrafront_tower_sniper")
                || mob.getTags().contains("terrafront_stationary_sniper")
                || data.getBoolean("terrafront_garrison")
                || mob.getTags().contains("terrafront_garrison")) {
            return true;
        }
        if (mob instanceof PillagerAlchemistEntity alchemist && alchemist.isIndoorBoundsEnforced()) {
            return true;
        }
        if (mob instanceof PillagerRiflemanEntity rifleman && rifleman.hasArcticSniperGoal()) {
            return true;
        }
        for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
            var g = wg.getGoal();
            if (g instanceof TrenchGarrisonLeashGoal
                    || g instanceof CircularCourtyardLeashGoal
                    || g instanceof TowerCornerPatrolScoutGoal
                    || g instanceof OutpostMarksmanPatrolGoal
                    || g instanceof HQWallSentryGuardGoal
                    || g instanceof StationaryAmbushScoutGoal
                    || g instanceof AlchemistCompoundSupportGoal) {
                return true;
            }
            if (g instanceof MissionPostGuardGoal post && post.getMaxLeashDistance() <= TIGHT_POST_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    private static void nudgeTowardPlayerWithinFollowRange(ServerLevel level, Mob mob, ServerPlayer player) {
        double followRange = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        double maxPathDist = Math.max(8.0D, followRange - 4.0D);
        double dist = Math.sqrt(mob.distanceToSqr(player));
        if (dist <= maxPathDist) {
            mob.getNavigation().moveTo(player, 1.08D);
            return;
        }

        double ratio = maxPathDist / dist;
        int ix = (int) Math.round(mob.getX() + (player.getX() - mob.getX()) * ratio);
        int iz = (int) Math.round(mob.getZ() + (player.getZ() - mob.getZ()) * ratio);
        int iy = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, ix, iz);
        if (iy == Integer.MIN_VALUE) {
            iy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ix, iz);
        }
        mob.getNavigation().moveTo(ix + 0.5D, iy, iz + 0.5D, 1.08D);
    }
}
