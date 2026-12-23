package com.terrafront.ai.goal.army;

import com.terrafront.region.army.ArmyUnitOrder;
import com.terrafront.region.army.FieldArmyConfig;
import com.terrafront.region.army.FieldArmyDirectorManager;
import com.terrafront.region.army.FieldArmyTactic;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

import java.util.EnumSet;

/**
 * Priority override active once a Field Army crosses the 85% Broken Morale rout threshold:
 * remaining troops lose formation discipline and flee away from the nearest player, fighting only if cornered.
 */
public final class ArmyRoutGoal extends Goal {

    private final Mob mob;

    public ArmyRoutGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        ArmyUnitOrder order = FieldArmyDirectorManager.getUnitOrder(mob.getUUID());
        if (order == null || order.tactic() != FieldArmyTactic.ROUTING) {
            return false;
        }
        Player nearest = mob.level().getNearestPlayer(mob, 48.0D);
        // If cornered within 5m, yield so unit fights desperately in self-defense.
        return nearest != null && mob.distanceToSqr(nearest) > 5.0D * 5.0D;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void tick() {
        if (((mob.getId() + mob.level().getGameTime()) % FieldArmyConfig.STAGGERED_REPATH_MODULO) != 0L) {
            return;
        }
        Player nearest = mob.level().getNearestPlayer(mob, 48.0D);
        if (nearest == null) {
            return;
        }
        double dx = mob.getX() - nearest.getX();
        double dz = mob.getZ() - nearest.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.01D) {
            dx = 1.0D;
            dz = 0.0D;
            len = 1.0D;
        }
        double destX = mob.getX() + (dx / len) * 20.0D;
        double destZ = mob.getZ() + (dz / len) * 20.0D;
        mob.setSprinting(true);
        mob.getNavigation().moveTo(destX, mob.getY(), destZ, 1.25D);
    }

    @Override
    public void stop() {
        mob.setSprinting(false);
        mob.getNavigation().stop();
    }
}
