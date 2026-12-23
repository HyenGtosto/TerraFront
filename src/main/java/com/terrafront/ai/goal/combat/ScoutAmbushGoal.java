package com.terrafront.ai.goal.combat;

import com.terrafront.entity.pillager.PillagerScoutEntity;
import com.terrafront.entity.SmokeScreenEntity;
import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Predator ambush AI for WETLAND_SCOUT_AMBUSH Scouts:
 * - Always tracks the nearest survival player within 80 blocks (full subregion + margin).
 * - Stalks into the player's blind spot behind/flanking their gaze cone and avoids eye contact
 *   by silently slipping sideways behind foliage/terrain cover (no smoke waste).
 * - Approaches silently from behind into a 2-hit dagger strike, then disengages with smoke.
 * - Pops smoke bombs strictly when disengaging after an ambush strike, taking close-range hits,
 *   or when actively chased/cornered at close range.
 */
public class ScoutAmbushGoal extends Goal {

    private static final double MISSION_AWARENESS_RANGE = 80.0D;
    private static final double PROWL_SPEED = 0.95D;
    private static final double STALK_SPEED = 1.12D;
    private static final double APPROACH_SPEED = 1.18D;
    private static final double SLIP_SPEED = 1.24D;
    private static final double STRIKE_SPEED = 1.30D;
    private static final double EVADE_SPEED = 1.32D;

    private static final double EYE_CONTACT_RANGE = 26.0D;
    private static final double EYE_CONTACT_COS = 0.70D; // ~45 deg player forward cone
    private static final double APPROACH_RANGE = 22.0D;
    private static final double DRAW_DAGGERS_RANGE = 8.0D;
    private static final double FLANK_STRIKE_TRIGGER_RANGE = 7.5D;
    private static final double PROXIMITY_STRIKE_TRIGGER_RANGE = 5.5D;
    private static final double APPROACH_ABORT_EYE_RANGE = 8.0D;
    private static final double STRIKE_ABORT_RANGE = 26.0D;

    private static final double CHASE_SMOKE_RANGE = 10.0D;
    private static final double CORNER_SMOKE_RANGE = 6.5D;
    private static final double HURT_SMOKE_RANGE = 18.0D;
    private static final double DISENGAGE_SMOKE_RANGE = 10.0D;

    private static final int MAX_SLIP_TICKS = 65;
    private static final int SAFE_SLIP_BREAK_TICKS = 20;
    private static final int MAX_STRIKE_TICKS = 110;
    private static final int MAX_EVADE_TICKS = 100;
    private static final int SAFE_BREAK_LOS_TICKS = 35;
    private static final int STRIKE_COOLDOWN_TICKS = 100;

    private enum AmbushState {
        PROWLING,
        STALK_FLANK,
        AMBUSH_APPROACH,
        COVER_SLIP,
        AMBUSH_STRIKE,
        SMOKE_EVADE
    }

    private final PillagerScoutEntity scout;
    private final int subMinX;
    private final int subMaxX;
    private final int subMinZ;
    private final int subMaxZ;

    private AmbushState state = AmbushState.PROWLING;
    @Nullable
    private BlockPos currentWaypoint = null;
    @Nullable
    private Player activePlayerTarget = null;
    @Nullable
    private LivingEntity evadeThreat = null;

    private int stateTicks = 0;
    private int safeTicks = 0;
    private int strikeHitsLanded = 0;
    private int strikeAttackCooldown = 0;
    private int strikeCooldownTicks = 0;
    private int repathCooldown = 0;

    private double lastTrackedPlayerDist = Double.MAX_VALUE;
    private double prevSamplePlayerDist = Double.MAX_VALUE;
    private int chaseSampleCooldown = 0;
    private boolean playerClosingIn = false;

    public ScoutAmbushGoal(PillagerScoutEntity scout, int regionX, int regionZ, int subX, int subZ) {
        this.scout = scout;
        this.subMinX = regionX * RegionData.REGION_SIZE_BLOCKS + subX * SubRegionPos.SUBREGION_SIZE_BLOCKS;
        this.subMinZ = regionZ * RegionData.REGION_SIZE_BLOCKS + subZ * SubRegionPos.SUBREGION_SIZE_BLOCKS;
        this.subMaxX = this.subMinX + SubRegionPos.SUBREGION_SIZE_BLOCKS - 1;
        this.subMaxZ = this.subMinZ + SubRegionPos.SUBREGION_SIZE_BLOCKS - 1;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        return this.scout.isAlive() && this.scout.isAmbushScout();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        enterProwling();
    }

    @Override
    public void stop() {
        this.scout.setTacticalSprint(false);
        this.scout.setTarget(null);
        this.scout.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (!(this.scout.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        this.stateTicks++;
        if (this.strikeCooldownTicks > 0) this.strikeCooldownTicks--;
        if (this.strikeAttackCooldown > 0) this.strikeAttackCooldown--;
        if (this.repathCooldown > 0) this.repathCooldown--;

        Player knownPlayer = findNearestSurvivalPlayer(MISSION_AWARENESS_RANGE);
        updateChaseTracker(knownPlayer);

        // Enforce subregion containment cleanly without allowing the active state tick to overwrite it
        if (!this.scout.isSmokeBombImpactPending() && isOutsideSubregionLeash()) {
            BlockPos returnPos = findDryProwlWaypoint(serverLevel, knownPlayer);
            if (returnPos != null) {
                this.currentWaypoint = returnPos;
                this.scout.getNavigation().moveTo(returnPos.getX() + 0.5D, returnPos.getY(), returnPos.getZ() + 0.5D, EVADE_SPEED);
                return;
            }
        }

        switch (this.state) {
            case PROWLING -> tickProwling(serverLevel, knownPlayer);
            case STALK_FLANK -> tickStalkFlank(serverLevel, knownPlayer);
            case AMBUSH_APPROACH -> tickAmbushApproach(serverLevel);
            case COVER_SLIP -> tickCoverSlip(serverLevel, knownPlayer);
            case AMBUSH_STRIKE -> tickAmbushStrike(serverLevel);
            case SMOKE_EVADE -> tickSmokeEvade(serverLevel, knownPlayer);
        }
    }

    private void updateChaseTracker(@Nullable Player knownPlayer) {
        if (knownPlayer == null) {
            this.lastTrackedPlayerDist = Double.MAX_VALUE;
            this.prevSamplePlayerDist = Double.MAX_VALUE;
            this.playerClosingIn = false;
            this.chaseSampleCooldown = 0;
            return;
        }
        this.lastTrackedPlayerDist = Math.sqrt(this.scout.distanceToSqr(knownPlayer));
        if (this.chaseSampleCooldown > 0) {
            this.chaseSampleCooldown--;
            return;
        }
        this.chaseSampleCooldown = 10;
        if (this.prevSamplePlayerDist < Double.MAX_VALUE) {
            this.playerClosingIn = (this.prevSamplePlayerDist - this.lastTrackedPlayerDist) >= 1.0D;
        } else {
            this.playerClosingIn = false;
        }
        this.prevSamplePlayerDist = this.lastTrackedPlayerDist;
    }

    private void tickProwling(ServerLevel level, @Nullable Player knownPlayer) {
        this.scout.setTacticalSprint(false);
        this.scout.setTarget(null);

        LivingEntity attacker = getRecentAttacker();
        if (attacker != null) {
            handleDamageReaction(level, attacker);
            return;
        }

        if (knownPlayer != null) {
            enterStalkFlank();
            return;
        }

        boolean needNewWaypoint = this.currentWaypoint == null
                || this.scout.blockPosition().closerThan(this.currentWaypoint, 2.5D)
                || (this.repathCooldown <= 0 && this.scout.getNavigation().isDone());
        if (needNewWaypoint) {
            this.currentWaypoint = findDryProwlWaypoint(level, null);
            this.repathCooldown = 20;
        }
        if (this.currentWaypoint != null && (this.scout.getNavigation().isDone() || this.stateTicks % 20 == 0)) {
            this.scout.getNavigation().moveTo(
                    this.currentWaypoint.getX() + 0.5D,
                    this.currentWaypoint.getY(),
                    this.currentWaypoint.getZ() + 0.5D,
                    PROWL_SPEED
            );
        }
    }

    private void tickStalkFlank(ServerLevel level, @Nullable Player knownPlayer) {
        this.scout.setTarget(null);

        LivingEntity attacker = getRecentAttacker();
        if (attacker != null) {
            handleDamageReaction(level, attacker);
            return;
        }

        if (knownPlayer == null) {
            enterProwling();
            return;
        }

        if (isPlayerChasing(knownPlayer)) {
            enterSmokeEvade(level, knownPlayer, true);
            return;
        }

        if (isPlayerLookingAtScout(knownPlayer)) {
            enterCoverSlip(level, knownPlayer);
            return;
        }

        double distSq = this.scout.distanceToSqr(knownPlayer);
        if (this.strikeCooldownTicks <= 0) {
            boolean closeSurprise = distSq <= PROXIMITY_STRIKE_TRIGGER_RANGE * PROXIMITY_STRIKE_TRIGGER_RANGE;
            boolean behindAngle = distSq <= APPROACH_RANGE * APPROACH_RANGE && isBehindOrFlanking(knownPlayer, 0.10D);
            if (closeSurprise) {
                enterAmbushStrike(knownPlayer);
                return;
            }
            if (behindAngle) {
                enterAmbushApproach(knownPlayer);
                return;
            }
        }

        boolean farApproach = distSq > 26.0D * 26.0D;
        this.scout.setTacticalSprint(farApproach);
        this.scout.setDaggersDrawn(false);

        boolean needWaypoint = this.currentWaypoint == null
                || this.scout.blockPosition().closerThan(this.currentWaypoint, 2.5D)
                || this.repathCooldown <= 0;
        if (needWaypoint) {
            this.currentWaypoint = findBlindSpotWaypoint(level, knownPlayer);
            this.repathCooldown = farApproach ? 18 : 12;
        }

        if (this.currentWaypoint != null) {
            double moveSpeed = farApproach ? SLIP_SPEED : STALK_SPEED;
            if (this.scout.getNavigation().isDone() || this.stateTicks % 12 == 0) {
                this.scout.getNavigation().moveTo(
                        this.currentWaypoint.getX() + 0.5D,
                        this.currentWaypoint.getY(),
                        this.currentWaypoint.getZ() + 0.5D,
                        moveSpeed
                );
            }
        }
    }

    private void tickAmbushApproach(ServerLevel level) {
        LivingEntity attacker = getRecentAttacker();
        if (attacker != null) {
            handleDamageReaction(level, attacker);
            return;
        }

        if (!isValidSurvivalPlayer(this.activePlayerTarget)) {
            enterStalkFlank();
            return;
        }

        if (isPlayerChasing(this.activePlayerTarget)) {
            enterSmokeEvade(level, this.activePlayerTarget, true);
            return;
        }

        double distSq = this.scout.distanceToSqr(this.activePlayerTarget);
        if (distSq > 25.0D * 25.0D) {
            this.scout.setDaggersDrawn(false);
            enterStalkFlank();
            return;
        }

        // Player spun around while scout is still outside immediate pounce distance -> silent slip behind cover
        if (isPlayerLookingAtScout(this.activePlayerTarget) && distSq > APPROACH_ABORT_EYE_RANGE * APPROACH_ABORT_EYE_RANGE) {
            this.scout.setDaggersDrawn(false);
            enterCoverSlip(level, this.activePlayerTarget);
            return;
        }

        boolean drawReady = distSq <= DRAW_DAGGERS_RANGE * DRAW_DAGGERS_RANGE;
        this.scout.setDaggersDrawn(drawReady);
        this.scout.setTacticalSprint(false);

        if (distSq <= FLANK_STRIKE_TRIGGER_RANGE * FLANK_STRIKE_TRIGGER_RANGE
                && (isBehindOrFlanking(this.activePlayerTarget, 0.25D) || distSq <= PROXIMITY_STRIKE_TRIGGER_RANGE * PROXIMITY_STRIKE_TRIGGER_RANGE)) {
            enterAmbushStrike(this.activePlayerTarget);
            return;
        }

        // Aim 2 blocks behind the player's facing so the scout slips squarely behind their shoulder
        Vec3 look = this.activePlayerTarget.getLookAngle();
        Vec3 behindPos = this.activePlayerTarget.position().subtract(look.x * 2.0D, 0.0D, look.z * 2.0D);
        int tx = Mth.clamp((int) Math.floor(behindPos.x), this.subMinX + 3, this.subMaxX - 3);
        int tz = Mth.clamp((int) Math.floor(behindPos.z), this.subMinZ + 3, this.subMaxZ - 3);
        int ty = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, tx, tz);
        if (ty == Integer.MIN_VALUE) {
            ty = this.activePlayerTarget.getBlockY();
        }

        if (this.repathCooldown <= 0 || this.scout.getNavigation().isDone()) {
            this.scout.getNavigation().moveTo(tx + 0.5D, ty, tz + 0.5D, APPROACH_SPEED);
            this.repathCooldown = 6;
        }
    }

    private void tickCoverSlip(ServerLevel level, @Nullable Player knownPlayer) {
        this.scout.setTarget(null);
        this.scout.setDaggersDrawn(false);
        this.scout.setTacticalSprint(true);

        LivingEntity attacker = getRecentAttacker();
        if (attacker != null) {
            handleDamageReaction(level, attacker);
            return;
        }

        LivingEntity threat = resolveActiveThreat(knownPlayer);
        if (threat instanceof Player p && isPlayerChasing(p)) {
            enterSmokeEvade(level, p, true);
            return;
        }

        boolean contactBroken = threat == null || !threat.isAlive() || !hasClearVisualContact(threat)
                || (threat instanceof Player p && !isPlayerLookingAtScout(p));
        if (contactBroken) {
            this.safeTicks++;
        } else {
            this.safeTicks = 0;
        }

        if (this.safeTicks >= SAFE_SLIP_BREAK_TICKS || this.stateTicks >= MAX_SLIP_TICKS) {
            if (knownPlayer != null) {
                enterStalkFlank();
            } else {
                enterProwling();
            }
            return;
        }

        boolean needSlip = this.currentWaypoint == null
                || this.scout.blockPosition().closerThan(this.currentWaypoint, 2.5D)
                || (this.repathCooldown <= 0 && this.scout.getNavigation().isDone());
        if (needSlip) {
            this.currentWaypoint = findSilentSlipWaypoint(level, threat);
            this.repathCooldown = 12;
        }
        if (this.currentWaypoint != null && (this.scout.getNavigation().isDone() || this.stateTicks % 10 == 0)) {
            this.scout.getNavigation().moveTo(
                    this.currentWaypoint.getX() + 0.5D,
                    this.currentWaypoint.getY(),
                    this.currentWaypoint.getZ() + 0.5D,
                    SLIP_SPEED
            );
        }
    }

    private void tickAmbushStrike(ServerLevel level) {
        if (!isValidSurvivalPlayer(this.activePlayerTarget)) {
            enterStalkFlank();
            return;
        }

        double distSq = this.scout.distanceToSqr(this.activePlayerTarget);
        boolean burstFinished = this.strikeHitsLanded >= 2 && !this.scout.hasPendingAttack();
        if (burstFinished
                || this.stateTicks >= MAX_STRIKE_TICKS
                || this.scout.hurtTime > 0
                || distSq > STRIKE_ABORT_RANGE * STRIKE_ABORT_RANGE) {
            this.strikeCooldownTicks = STRIKE_COOLDOWN_TICKS;
            boolean allowSmoke = distSq <= DISENGAGE_SMOKE_RANGE * DISENGAGE_SMOKE_RANGE;
            enterSmokeEvade(level, this.activePlayerTarget, allowSmoke);
            return;
        }

        this.scout.setTacticalSprint(true);
        this.scout.setDaggersDrawn(true);
        this.scout.setTarget(this.activePlayerTarget);
        this.scout.getLookControl().setLookAt(this.activePlayerTarget, 30.0F, 30.0F);

        if (this.repathCooldown <= 0) {
            this.scout.getNavigation().moveTo(this.activePlayerTarget, STRIKE_SPEED);
            this.repathCooldown = 5;
        }

        double reachSq = 2.6D * 2.6D;
        if (distSq <= reachSq && this.strikeAttackCooldown <= 0 && this.strikeHitsLanded < 2) {
            if (this.scout.doHurtTarget(this.activePlayerTarget)) {
                this.strikeHitsLanded++;
                this.strikeAttackCooldown = 10;
            }
        }
    }

    private void tickSmokeEvade(ServerLevel level, @Nullable Player knownPlayer) {
        this.scout.setTarget(null);
        this.scout.setLastHurtByMob(null);

        LivingEntity threat = resolveActiveThreat(knownPlayer);
        if (this.scout.isSmokeBombImpactPending()) {
            this.scout.setTacticalSprint(false);
            this.scout.getNavigation().stop();
            if (threat != null) {
                this.scout.getLookControl().setLookAt(threat, 30.0F, 30.0F);
            }
            return;
        }

        this.scout.setTacticalSprint(true);

        boolean threatSafe = threat == null
                || !threat.isAlive()
                || (this.scout.distanceToSqr(threat) >= 16.0D * 16.0D && !hasClearVisualContact(threat));
        if (threatSafe) {
            this.safeTicks++;
        } else {
            this.safeTicks = 0;
        }

        if (this.safeTicks >= SAFE_BREAK_LOS_TICKS || this.stateTicks >= MAX_EVADE_TICKS) {
            if (knownPlayer != null) {
                enterStalkFlank();
            } else {
                enterProwling();
            }
            return;
        }

        boolean needNewEscape = this.currentWaypoint == null
                || this.scout.blockPosition().closerThan(this.currentWaypoint, 2.5D)
                || (this.repathCooldown <= 0 && this.scout.getNavigation().isDone());
        if (needNewEscape) {
            this.currentWaypoint = findDryEscapeWaypoint(level, threat);
            this.repathCooldown = 12;
        }
        if (this.currentWaypoint != null && (this.scout.getNavigation().isDone() || this.stateTicks % 10 == 0)) {
            this.scout.getNavigation().moveTo(
                    this.currentWaypoint.getX() + 0.5D,
                    this.currentWaypoint.getY(),
                    this.currentWaypoint.getZ() + 0.5D,
                    EVADE_SPEED
            );
        }
    }

    private void handleDamageReaction(ServerLevel level, LivingEntity attacker) {
        this.scout.setLastHurtByMob(null);
        if (this.scout.distanceToSqr(attacker) <= HURT_SMOKE_RANGE * HURT_SMOKE_RANGE) {
            enterSmokeEvade(level, attacker, true);
        } else {
            // Bow/crossbow snipe from afar: silently break contact behind cover without wasting smoke
            enterCoverSlip(level, attacker);
        }
    }

    @Nullable
    private LivingEntity getRecentAttacker() {
        LivingEntity attacker = this.scout.getLastHurtByMob();
        if (attacker != null && attacker.isAlive() && this.scout.tickCount - this.scout.getLastHurtByMobTimestamp() <= 20) {
            return attacker;
        }
        return null;
    }

    private void enterProwling() {
        this.state = AmbushState.PROWLING;
        this.stateTicks = 0;
        this.safeTicks = 0;
        this.activePlayerTarget = null;
        this.evadeThreat = null;
        this.currentWaypoint = null;
        this.scout.setDaggersDrawn(false);
        this.scout.setTacticalSprint(false);
        this.scout.setTarget(null);
    }

    private void enterStalkFlank() {
        this.state = AmbushState.STALK_FLANK;
        this.stateTicks = 0;
        this.safeTicks = 0;
        this.repathCooldown = 0;
        this.activePlayerTarget = null;
        this.evadeThreat = null;
        this.currentWaypoint = null;
        this.scout.setDaggersDrawn(false);
        this.scout.setTacticalSprint(false);
        this.scout.setTarget(null);
    }

    private void enterAmbushApproach(Player player) {
        this.state = AmbushState.AMBUSH_APPROACH;
        this.stateTicks = 0;
        this.safeTicks = 0;
        this.repathCooldown = 0;
        this.activePlayerTarget = player;
        this.evadeThreat = null;
        this.currentWaypoint = null;
        this.scout.setTacticalSprint(false);
        this.scout.setTarget(null);
    }

    private void enterCoverSlip(ServerLevel level, @Nullable LivingEntity threat) {
        this.state = AmbushState.COVER_SLIP;
        this.stateTicks = 0;
        this.safeTicks = 0;
        this.repathCooldown = 0;
        this.activePlayerTarget = null;
        this.evadeThreat = threat;
        this.scout.setTarget(null);
        this.scout.setDaggersDrawn(false);
        this.scout.setTacticalSprint(true);
        this.currentWaypoint = findSilentSlipWaypoint(level, threat);
        if (this.currentWaypoint != null) {
            this.scout.getNavigation().moveTo(
                    this.currentWaypoint.getX() + 0.5D,
                    this.currentWaypoint.getY(),
                    this.currentWaypoint.getZ() + 0.5D,
                    SLIP_SPEED
            );
        }
    }

    private void enterAmbushStrike(Player player) {
        this.state = AmbushState.AMBUSH_STRIKE;
        this.stateTicks = 0;
        this.strikeHitsLanded = 0;
        this.strikeAttackCooldown = 0;
        this.repathCooldown = 0;
        this.activePlayerTarget = player;
        this.scout.setDaggersDrawn(true);
        this.scout.setTacticalSprint(true);
        this.scout.setTarget(player);
    }

    private void enterSmokeEvade(ServerLevel level, @Nullable LivingEntity threat, boolean allowSmoke) {
        this.state = AmbushState.SMOKE_EVADE;
        this.stateTicks = 0;
        this.safeTicks = 0;
        this.repathCooldown = 0;
        this.activePlayerTarget = null;
        this.evadeThreat = threat;
        this.scout.setTarget(null);
        this.scout.setLastHurtByMob(null);

        if (allowSmoke && this.scout.canUseSmokeBomb()) {
            this.scout.triggerSmokeBomb();
        }
        this.currentWaypoint = findDryEscapeWaypoint(level, threat);
        if (!this.scout.isSmokeBombImpactPending() && this.currentWaypoint != null) {
            this.scout.setTacticalSprint(true);
            this.scout.getNavigation().moveTo(
                    this.currentWaypoint.getX() + 0.5D,
                    this.currentWaypoint.getY(),
                    this.currentWaypoint.getZ() + 0.5D,
                    EVADE_SPEED
            );
        }
    }

    @Nullable
    private LivingEntity resolveActiveThreat(@Nullable Player knownPlayer) {
        if (this.evadeThreat != null && this.evadeThreat.isAlive()) {
            if (!(this.evadeThreat instanceof Player p) || isValidSurvivalPlayer(p)) {
                return this.evadeThreat;
            }
        }
        return knownPlayer != null ? knownPlayer : findNearestSurvivalPlayer(MISSION_AWARENESS_RANGE);
    }

    @Nullable
    private Player findNearestSurvivalPlayer(double range) {
        double rangeSq = range * range;
        Player best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Player player : this.scout.level().players()) {
            if (!isValidSurvivalPlayer(player)) {
                continue;
            }
            double distSq = this.scout.distanceToSqr(player);
            if (distSq <= rangeSq && distSq < bestDistSq) {
                bestDistSq = distSq;
                best = player;
            }
        }
        return best;
    }

    private static boolean isValidSurvivalPlayer(@Nullable Player player) {
        return player != null && player.isAlive() && !player.isCreative() && !player.isSpectator();
    }

    private boolean hasClearVisualContact(LivingEntity target) {
        if (!this.scout.hasLineOfSight(target)) {
            return false;
        }
        return !SmokeScreenEntity.isObstructedBySmoke(this.scout.getEyePosition(), target.getEyePosition());
    }

    private boolean isPlayerLookingAtScout(Player player) {
        double distSq = this.scout.distanceToSqr(player);
        if (distSq > EYE_CONTACT_RANGE * EYE_CONTACT_RANGE) {
            return false;
        }
        if (!hasClearVisualContact(player)) {
            return false;
        }
        Vec3 toScout = this.scout.getEyePosition().subtract(player.getEyePosition());
        if (toScout.lengthSqr() < 1.0E-4D) {
            return true;
        }
        return player.getLookAngle().normalize().dot(toScout.normalize()) > EYE_CONTACT_COS;
    }

    private boolean isPlayerChasing(Player player) {
        double distSq = this.scout.distanceToSqr(player);
        if (distSq > CHASE_SMOKE_RANGE * CHASE_SMOKE_RANGE) {
            return false;
        }
        return isPlayerLookingAtScout(player)
                && (distSq <= CORNER_SMOKE_RANGE * CORNER_SMOKE_RANGE || this.playerClosingIn);
    }

    private boolean isBehindOrFlanking(Player player, double maxForwardDot) {
        Vec3 toScout = this.scout.position().subtract(player.position());
        Vec3 horizToScout = new Vec3(toScout.x, 0.0D, toScout.z);
        if (horizToScout.lengthSqr() < 1.0E-4D) {
            return false;
        }
        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0D, look.z);
        if (horizLook.lengthSqr() < 1.0E-4D) {
            return false;
        }
        return horizLook.normalize().dot(horizToScout.normalize()) < maxForwardDot;
    }

    private boolean isOutsideSubregionLeash() {
        int x = this.scout.getBlockX();
        int z = this.scout.getBlockZ();
        return x < this.subMinX + 2 || x > this.subMaxX - 2 || z < this.subMinZ + 2 || z > this.subMaxZ - 2;
    }

    @Nullable
    private BlockPos findBlindSpotWaypoint(ServerLevel level, Player player) {
        int minX = this.subMinX + 4;
        int maxX = this.subMaxX - 4;
        int minZ = this.subMinZ + 4;
        int maxZ = this.subMaxZ - 4;

        Vec3 look = player.getLookAngle();
        Vec3 horizLook = new Vec3(look.x, 0.0D, look.z);
        if (horizLook.lengthSqr() < 1.0E-4D) {
            horizLook = new Vec3(0.0D, 0.0D, 1.0D);
        } else {
            horizLook = horizLook.normalize();
        }
        double distToPlayer = Math.sqrt(this.scout.distanceToSqr(player));

        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int attempt = 0; attempt < 22; attempt++) {
            int tx;
            int tz;
            if (distToPlayer > 28.0D) {
                // Keep A* step inside FOLLOW_RANGE (48m) while curving toward the player's flank/blind spot
                Vec3 dirToPlayer = new Vec3(player.getX() - this.scout.getX(), 0.0D, player.getZ() - this.scout.getZ()).normalize();
                double baseAngle = Math.atan2(dirToPlayer.z, dirToPlayer.x);
                double flankSide = (attempt % 2 == 0) ? 1.0D : -1.0D;
                double angle = baseAngle + flankSide * (0.30D + this.scout.getRandom().nextDouble() * 0.45D);
                double stepDist = 14.0D + this.scout.getRandom().nextDouble() * 10.0D;
                tx = Mth.clamp((int) Math.round(this.scout.getX() + Math.cos(angle) * stepDist), minX, maxX);
                tz = Mth.clamp((int) Math.round(this.scout.getZ() + Math.sin(angle) * stepDist), minZ, maxZ);
            } else {
                // Sample a staging point behind/flanking the player's blind spot (10..18m)
                double behindAngle = Math.atan2(-horizLook.z, -horizLook.x);
                double angle = behindAngle + (this.scout.getRandom().nextDouble() - 0.5D) * Math.PI * 0.95D;
                double dist = 10.0D + this.scout.getRandom().nextDouble() * 8.0D;
                tx = Mth.clamp((int) Math.round(player.getX() + Math.cos(angle) * dist), minX, maxX);
                tz = Mth.clamp((int) Math.round(player.getZ() + Math.sin(angle) * dist), minZ, maxZ);
            }

            if (this.scout.distanceToSqr(tx + 0.5D, this.scout.getY(), tz + 0.5D) > 40.0D * 40.0D) {
                continue;
            }
            int groundY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, tx, tz);
            if (groundY == Integer.MIN_VALUE) {
                continue;
            }
            BlockPos candidate = new BlockPos(tx, groundY, tz);
            if (!isPassableStandSpot(level, candidate)) {
                continue;
            }

            double score = countNearbyFoliageCover(level, candidate) * 3.0D;
            if (isLosBlockedBetween(level, candidate, player)) {
                score += 12.0D;
            }
            Vec3 playerToCand = new Vec3(candidate.getX() + 0.5D - player.getX(), 0.0D, candidate.getZ() + 0.5D - player.getZ());
            if (playerToCand.lengthSqr() > 1.0E-4D) {
                double dot = horizLook.dot(playerToCand.normalize());
                score -= dot * 16.0D; // strongly rewards candidates behind the player (dot < -0.25)
            }
            double candDist = Math.sqrt(candidate.distToCenterSqr(player.getX(), candidate.getY(), player.getZ()));
            if (candDist >= 10.0D && candDist <= 18.0D) {
                score += 10.0D;
            }

            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best != null ? best : findDryProwlWaypoint(level, player);
    }

    @Nullable
    private BlockPos findSilentSlipWaypoint(ServerLevel level, @Nullable LivingEntity threat) {
        int minX = this.subMinX + 4;
        int maxX = this.subMaxX - 4;
        int minZ = this.subMinZ + 4;
        int maxZ = this.subMaxZ - 4;

        Vec3 awayDir = null;
        Vec3 threatLook = null;
        if (threat != null) {
            Vec3 delta = this.scout.position().subtract(threat.position());
            Vec3 horiz = new Vec3(delta.x, 0.0D, delta.z);
            if (horiz.lengthSqr() > 1.0E-4D) {
                awayDir = horiz.normalize();
            }
            Vec3 lk = threat.getLookAngle();
            Vec3 hLk = new Vec3(lk.x, 0.0D, lk.z);
            if (hLk.lengthSqr() > 1.0E-4D) {
                threatLook = hLk.normalize();
            }
        }

        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int attempt = 0; attempt < 22; attempt++) {
            double baseAngle = awayDir != null
                    ? Math.atan2(awayDir.z, awayDir.x)
                    : this.scout.getRandom().nextDouble() * Math.PI * 2.0D;
            double side = (attempt % 2 == 0) ? 1.0D : -1.0D;
            double offset = side * (Math.PI * 0.30D + this.scout.getRandom().nextDouble() * Math.PI * 0.35D);
            double angle = baseAngle + offset;
            double dist = 12.0D + this.scout.getRandom().nextDouble() * 8.0D;

            int tx = Mth.clamp((int) Math.round(this.scout.getX() + Math.cos(angle) * dist), minX, maxX);
            int tz = Mth.clamp((int) Math.round(this.scout.getZ() + Math.sin(angle) * dist), minZ, maxZ);

            int groundY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, tx, tz);
            if (groundY == Integer.MIN_VALUE) continue;
            BlockPos candidate = new BlockPos(tx, groundY, tz);
            if (!isPassableStandSpot(level, candidate)) continue;

            double score = countNearbyFoliageCover(level, candidate) * 3.0D;
            if (threat != null) {
                if (isLosBlockedBetween(level, candidate, threat)) {
                    score += 18.0D;
                }
                if (threatLook != null) {
                    Vec3 tc = new Vec3(candidate.getX() + 0.5D - threat.getX(), 0.0D, candidate.getZ() + 0.5D - threat.getZ());
                    if (tc.lengthSqr() > 1.0E-4D) {
                        score -= threatLook.dot(tc.normalize()) * 14.0D;
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best != null ? best : findDryProwlWaypoint(level, threat instanceof Player p ? p : null);
    }

    @Nullable
    private BlockPos findDryProwlWaypoint(ServerLevel level, @Nullable Player biasToward) {
        int minX = this.subMinX + 4;
        int maxX = this.subMaxX - 4;
        int minZ = this.subMinZ + 4;
        int maxZ = this.subMaxZ - 4;

        BlockPos origin = this.scout.blockPosition();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int attempt = 0; attempt < 18; attempt++) {
            double angle = this.scout.getRandom().nextDouble() * Math.PI * 2.0D;
            double dist = 8.0D + this.scout.getRandom().nextDouble() * 10.0D;
            int tx = Mth.clamp((int) Math.round(origin.getX() + Math.cos(angle) * dist), minX, maxX);
            int tz = Mth.clamp((int) Math.round(origin.getZ() + Math.sin(angle) * dist), minZ, maxZ);

            int groundY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, tx, tz);
            if (groundY == Integer.MIN_VALUE) continue;
            BlockPos candidate = new BlockPos(tx, groundY, tz);
            if (!isPassableStandSpot(level, candidate)) continue;

            double score = countNearbyFoliageCover(level, candidate) * 3.0D + this.scout.getRandom().nextDouble();
            if (biasToward != null) {
                double candDist = candidate.distToCenterSqr(biasToward.getX(), candidate.getY(), biasToward.getZ());
                score -= Math.sqrt(candDist) * 0.25D;
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    @Nullable
    private BlockPos findDryEscapeWaypoint(ServerLevel level, @Nullable LivingEntity threat) {
        int minX = this.subMinX + 4;
        int maxX = this.subMaxX - 4;
        int minZ = this.subMinZ + 4;
        int maxZ = this.subMaxZ - 4;

        Vec3 awayDir = null;
        if (threat != null) {
            Vec3 delta = this.scout.position().subtract(threat.position());
            Vec3 horiz = new Vec3(delta.x, 0.0D, delta.z);
            if (horiz.lengthSqr() > 1.0E-4D) {
                awayDir = horiz.normalize();
            }
        }

        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int attempt = 0; attempt < 24; attempt++) {
            double baseAngle = awayDir != null
                    ? Math.atan2(awayDir.z, awayDir.x)
                    : this.scout.getRandom().nextDouble() * Math.PI * 2.0D;
            double spread = (this.scout.getRandom().nextDouble() - 0.5D) * Math.PI * 1.1D;
            double angle = baseAngle + spread;
            double dist = 16.0D + this.scout.getRandom().nextDouble() * 8.0D;

            int tx = Mth.clamp((int) Math.round(this.scout.getX() + Math.cos(angle) * dist), minX, maxX);
            int tz = Mth.clamp((int) Math.round(this.scout.getZ() + Math.sin(angle) * dist), minZ, maxZ);

            int groundY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, tx, tz);
            if (groundY == Integer.MIN_VALUE) continue;
            BlockPos candidate = new BlockPos(tx, groundY, tz);
            if (!isPassableStandSpot(level, candidate)) continue;

            double score = 0.0D;
            if (threat != null) {
                double threatDist = Math.sqrt(candidate.distToCenterSqr(threat.getX(), candidate.getY(), threat.getZ()));
                score += threatDist;
                if (isLosBlockedBetween(level, candidate, threat)) {
                    score += 14.0D;
                }
            } else {
                score += Math.sqrt(candidate.distSqr(this.scout.blockPosition()));
            }
            score += countNearbyFoliageCover(level, candidate) * 2.5D;

            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best != null ? best : findDryProwlWaypoint(level, threat instanceof Player p ? p : null);
    }

    private boolean isPassableStandSpot(ServerLevel level, BlockPos standPos) {
        if (!level.hasChunkAt(standPos)
                || !level.getFluidState(standPos).isEmpty()
                || !level.getFluidState(standPos.below()).isEmpty()) {
            return false;
        }
        BlockState below = level.getBlockState(standPos.below());
        if (!below.blocksMotion()) {
            return false;
        }
        return !level.getBlockState(standPos).blocksMotion()
                && !level.getBlockState(standPos.above()).blocksMotion();
    }

    private int countNearbyFoliageCover(ServerLevel level, BlockPos pos) {
        int cover = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockState s = level.getBlockState(pos.offset(dx, 1, dz));
                if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) {
                    cover++;
                }
            }
        }
        return cover;
    }

    private boolean isLosBlockedBetween(ServerLevel level, BlockPos standPos, LivingEntity threat) {
        Vec3 from = new Vec3(standPos.getX() + 0.5D, standPos.getY() + 1.5D, standPos.getZ() + 0.5D);
        Vec3 to = threat.getEyePosition();
        HitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, this.scout));
        return hit.getType() != HitResult.Type.MISS;
    }
}
