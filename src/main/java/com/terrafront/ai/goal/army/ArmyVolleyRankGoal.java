package com.terrafront.ai.goal.army;

import com.terrafront.region.army.ArmyCompanyRole;
import com.terrafront.region.army.ArmyUnitOrder;
import com.terrafront.region.army.FieldArmyConfig;
import com.terrafront.region.army.FieldArmyDirectorManager;
import com.terrafront.region.army.FieldArmyTactic;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Keeps Fire Support Marksmen/Riflemen aligned in the backline firing rank behind the frontline wall,
 * yielding MOVE/LOOK cleanly once positioned so normal Aim/Shoot/Reload (volley-gated) runs.
 */
public final class ArmyVolleyRankGoal extends Goal {

    private static final double HOLD_RADIUS_SQ = 4.5D * 4.5D;

    private final Mob mob;

    public ArmyVolleyRankGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.role() != ArmyCompanyRole.FIRE_SUPPORT || order.tactic() == FieldArmyTactic.ROUTING) {
            return false;
        }
        BlockPos slot = order.slotPos();
        if (slot == null) {
            return false;
        }
        double distSq = mob.distanceToSqr(slot.getX() + 0.5D, slot.getY(), slot.getZ() + 0.5D);
        return distSq > HOLD_RADIUS_SQ;
    }

    @Override
    public boolean canContinueToUse() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.role() != ArmyCompanyRole.FIRE_SUPPORT || order.tactic() == FieldArmyTactic.ROUTING) {
            return false;
        }
        BlockPos slot = order.slotPos();
        if (slot == null) {
            return false;
        }
        double distSq = mob.distanceToSqr(slot.getX() + 0.5D, slot.getY(), slot.getZ() + 0.5D);
        return distSq > 2.5D * 2.5D;
    }

    @Override
    public void tick() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.slotPos() == null) {
            return;
        }
        BlockPos slot = order.slotPos();
        double sx = slot.getX() + 0.5D;
        double sy = slot.getY();
        double sz = slot.getZ() + 0.5D;
        double distSq = mob.distanceToSqr(sx, sy, sz);

        if (distSq <= FieldArmyConfig.DIRECT_STEER_DIST * FieldArmyConfig.DIRECT_STEER_DIST) {
            mob.getNavigation().stop();
            mob.getMoveControl().setWantedPosition(sx, sy, sz, order.moveSpeed());
        } else if (((mob.getId() + mob.level().getGameTime()) % FieldArmyConfig.STAGGERED_REPATH_MODULO) == 0L) {
            mob.getNavigation().moveTo(sx, sy, sz, order.moveSpeed());
        }

        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive()) {
            mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        }
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
