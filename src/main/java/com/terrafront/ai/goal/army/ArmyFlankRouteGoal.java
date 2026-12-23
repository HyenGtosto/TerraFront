package com.terrafront.ai.goal.army;

import com.terrafront.ai.MeleeEngagementManager;
import com.terrafront.region.army.ArmyCompanyRole;
import com.terrafront.region.army.ArmyUnitOrder;
import com.terrafront.region.army.FieldArmyConfig;
import com.terrafront.region.army.FieldArmyDirectorManager;
import com.terrafront.region.army.FieldArmyFormationMath;
import com.terrafront.region.army.FieldArmyTactic;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Executes lateral arc routing for Left/Right Flank Wings during {@link FieldArmyTactic#PINCER_FLANK}
 * and on wide approaches beyond 18 blocks so wings sweep around the main advancing arc.
 */
public final class ArmyFlankRouteGoal extends Goal {

    private static final double WAYPOINT_ARRIVE_SQ = 5.0D * 5.0D;
    private static final double WAYPOINT_SHIFT_RESET_SQ = 8.0D * 8.0D;
    private static final double WIDE_APPROACH_DIST_SQ =
            FieldArmyFormationMath.FLANK_WIDE_APPROACH_DIST * FieldArmyFormationMath.FLANK_WIDE_APPROACH_DIST;
    private static final int MAX_STAGE_TICKS = 120;

    private final Mob mob;
    private boolean flankReached = false;
    private int elapsedTicks = 0;
    private FieldArmyTactic lastTactic = null;
    private BlockPos lastWaypoint = null;

    public ArmyFlankRouteGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.tactic() == FieldArmyTactic.ROUTING) {
            flankReached = false;
            lastTactic = null;
            lastWaypoint = null;
            return false;
        }
        if (order.role() != ArmyCompanyRole.FLANK_LEFT && order.role() != ArmyCompanyRole.FLANK_RIGHT) {
            return false;
        }
        BlockPos wp = order.flankWaypointPos();
        if (wp == null) {
            return false;
        }
        if (order.tactic() != lastTactic) {
            lastTactic = order.tactic();
            flankReached = false;
            elapsedTicks = 0;
            lastWaypoint = wp;
        } else if (lastWaypoint == null || lastWaypoint.distSqr(wp) > WAYPOINT_SHIFT_RESET_SQ) {
            lastWaypoint = wp;
            flankReached = false;
            elapsedTicks = 0;
        }
        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive()) {
            if (MeleeEngagementManager.isEngaged(target, mob)) {
                return false;
            }
            if (target.equals(mob.getLastHurtByMob()) && (mob.tickCount - mob.getLastHurtByMobTimestamp()) <= 60) {
                return false;
            }
        }
        boolean isWideApproach = target == null || mob.distanceToSqr(target) > WIDE_APPROACH_DIST_SQ;
        if (order.tactic() != FieldArmyTactic.PINCER_FLANK && !isWideApproach) {
            return false;
        }
        if (flankReached) {
            return false;
        }
        return target == null || mob.distanceToSqr(target) > 4.5D * 4.5D;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse() && elapsedTicks < MAX_STAGE_TICKS;
    }

    @Override
    public void tick() {
        elapsedTicks++;
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.flankWaypointPos() == null) {
            return;
        }
        BlockPos wp = order.flankWaypointPos();
        double wx = wp.getX() + 0.5D;
        double wy = wp.getY();
        double wz = wp.getZ() + 0.5D;

        if (mob.distanceToSqr(wx, wy, wz) <= WAYPOINT_ARRIVE_SQ || elapsedTicks >= MAX_STAGE_TICKS) {
            flankReached = true;
            mob.getNavigation().stop();
            return;
        }

        if (((mob.getId() + mob.level().getGameTime()) % FieldArmyConfig.STAGGERED_REPATH_MODULO) == 0L) {
            mob.getNavigation().moveTo(wx, wy, wz, order.moveSpeed());
        }
        mob.setSprinting(true);
        mob.getLookControl().setLookAt(wx, wy + 1.0D, wz, 35.0F, 35.0F);
    }

    @Override
    public void stop() {
        mob.setSprinting(false);
        mob.getNavigation().stop();
    }
}
