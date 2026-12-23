package com.terrafront.ai.goal.army;

import com.terrafront.ai.MeleeEngagementManager;
import com.terrafront.region.army.ArmyCompanyRole;
import com.terrafront.region.army.ArmyUnitOrder;
import com.terrafront.region.army.FieldArmyConfig;
import com.terrafront.region.army.FieldArmyDirectorManager;
import com.terrafront.region.army.FieldArmyTactic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Guides Command/Reserve units trailing behind the frontline wall and Suppression detachments
 * peeled off to contest secondary players raiding tactical structures.
 */
public final class ArmyReserveScreenGoal extends Goal {

    private final Mob mob;
    private final boolean rangedUnit;

    public ArmyReserveScreenGoal(Mob mob, boolean rangedUnit) {
        this.mob = mob;
        this.rangedUnit = rangedUnit;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.tactic() == FieldArmyTactic.ROUTING) {
            return false;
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
        if (order.role() == ArmyCompanyRole.COMMAND_RESERVE) {
            if (target != null && target.isAlive() && mob.distanceToSqr(target) <= 8.0D * 8.0D) {
                return false;
            }
            BlockPos slot = order.slotPos();
            return slot != null && mob.distanceToSqr(slot.getX() + 0.5D, slot.getY(), slot.getZ() + 0.5D) > 4.5D * 4.5D;
        }
        if (order.role() == ArmyCompanyRole.SUPPRESSION && order.assignedPlayerId() != null) {
            if (!(mob.level() instanceof ServerLevel sl)) return false;
            ServerPlayer supTarget = sl.getServer().getPlayerList().getPlayer(order.assignedPlayerId());
            if (supTarget == null || !supTarget.isAlive() || supTarget.isSpectator()) return false;
            double engageDist = rangedUnit ? 22.0D : 12.0D;
            return mob.distanceToSqr(supTarget) > engageDist * engageDist;
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void tick() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null) return;

        double tx;
        double ty;
        double tz;
        if (order.role() == ArmyCompanyRole.SUPPRESSION && order.assignedPlayerId() != null
                && mob.level() instanceof ServerLevel sl) {
            ServerPlayer p = sl.getServer().getPlayerList().getPlayer(order.assignedPlayerId());
            if (p == null) return;
            mob.setTarget(p);
            tx = p.getX();
            ty = p.getY();
            tz = p.getZ();
        } else if (order.slotPos() != null) {
            tx = order.slotPos().getX() + 0.5D;
            ty = order.slotPos().getY();
            tz = order.slotPos().getZ() + 0.5D;
        } else {
            return;
        }

        double distSq = mob.distanceToSqr(tx, ty, tz);
        if (distSq <= FieldArmyConfig.DIRECT_STEER_DIST * FieldArmyConfig.DIRECT_STEER_DIST) {
            mob.getNavigation().stop();
            mob.getMoveControl().setWantedPosition(tx, ty, tz, order.moveSpeed());
        } else if (((mob.getId() + mob.level().getGameTime()) % FieldArmyConfig.STAGGERED_REPATH_MODULO) == 0L) {
            mob.getNavigation().moveTo(tx, ty, tz, order.moveSpeed());
        }
        mob.getLookControl().setLookAt(tx, ty + 1.0D, tz, 30.0F, 30.0F);
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
