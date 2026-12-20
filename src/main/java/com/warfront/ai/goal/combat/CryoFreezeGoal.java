package com.warfront.ai.goal.combat;

import com.warfront.effect.WarfrontMobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Non-destructive priority override goal that pauses all flag-based AI goals while
 * a mob has {@link WarfrontMobEffects#CRYO_FROZEN}, without removing or mutating
 * any existing goals in {@code goalSelector} or {@code targetSelector}.
 */
public class CryoFreezeGoal extends Goal {

    private final Mob mob;

    public CryoFreezeGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.allOf(Goal.Flag.class));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        return this.mob.isAlive() && this.mob.hasEffect(WarfrontMobEffects.CRYO_FROZEN);
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public boolean isInterruptable() {
        return false;
    }

    @Override
    public void start() {
        haltMob();
    }

    @Override
    public void tick() {
        haltMob();
    }

    private void haltMob() {
        this.mob.getNavigation().stop();
        this.mob.setJumping(false);
        this.mob.setSprinting(false);
    }
}
