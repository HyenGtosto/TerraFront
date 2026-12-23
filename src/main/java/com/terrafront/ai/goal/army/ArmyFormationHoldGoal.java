package com.terrafront.ai.goal.army;

import com.terrafront.ai.MeleeEngagementManager;
import com.terrafront.entity.pillager.PillagerLegionnaireEntity;
import com.terrafront.entity.pillager.PillagerWarriorEntity;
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
 * Coordinates Frontline Wall units (Warriors, Legionnaires, Ironclads) along a curved arc,
 * raising shields in Phalanx / Volley stances and yielding seamlessly to active melee slots.
 */
public final class ArmyFormationHoldGoal extends Goal {

    private final Mob mob;

    public ArmyFormationHoldGoal(Mob mob) {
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
        if (order == null || order.role() != ArmyCompanyRole.FRONTLINE_WALL || order.tactic() == FieldArmyTactic.ROUTING) {
            return false;
        }
        if (order.slotPos() == null) {
            return false;
        }
        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive()) {
            // Always yield to melee engagement when granted a slot, inside personal space, or directly hit
            if (mob.distanceToSqr(target) <= 3.5D * 3.5D) {
                return false;
            }
            if (MeleeEngagementManager.isEngaged(target, mob)) {
                return false;
            }
            if (target.equals(mob.getLastHurtByMob()) && (mob.tickCount - mob.getLastHurtByMobTimestamp()) <= 60) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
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
            if (distSq > 0.65D * 0.65D) {
                mob.getNavigation().stop();
                mob.getMoveControl().setWantedPosition(sx, sy, sz, order.moveSpeed());
            } else {
                mob.getNavigation().stop();
            }
        } else if (((mob.getId() + mob.level().getGameTime()) % FieldArmyConfig.STAGGERED_REPATH_MODULO) == 0L) {
            mob.getNavigation().moveTo(sx, sy, sz, order.moveSpeed());
        }

        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive()) {
            mob.getLookControl().setLookAt(target, 45.0F, 45.0F);
        }

        if (order.shieldWallLocked()) {
            if (mob instanceof PillagerWarriorEntity warrior) {
                warrior.raiseShield(25);
            } else if (mob instanceof PillagerLegionnaireEntity legionnaire && !legionnaire.isShieldBroken()) {
                if (legionnaire.getStance() != PillagerLegionnaireEntity.STANCE_SHIELDED) {
                    legionnaire.setStance(PillagerLegionnaireEntity.STANCE_SHIELDED);
                }
            }
        }
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
