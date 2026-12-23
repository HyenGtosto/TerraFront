package com.terrafront.effect;

import com.terrafront.ai.goal.combat.CryoFreezeGoal;
import com.terrafront.entity.projectile.ArtilleryShellEntity;
import com.terrafront.entity.projectile.FriendlyArtilleryShellEntity;
import com.terrafront.particle.TerrafrontParticles;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages the two-stage Cryo Artillery Shell crowd-control lifecycle:
 * <ul>
 *     <li>Stage 1 ({@code terrafront:cryo_frozen}): 3s solid freeze using attribute modifiers,
 *     a non-destructive priority {@code -1000} {@link CryoFreezeGoal}, velocity/rotation/action locks,
 *     and capped visual frost ({@code ticksFrozen = 120}, below vanilla's {@code 140} damage threshold).</li>
 *     <li>Stage 2 ({@code terrafront:cryo_chilled}): 5s chill applied on natural expiry with an exact
 *     {@code -0.80} speed multiplier (20% movement/flying speed).</li>
 * </ul>
 */
public final class CryoFreezeHandler {

    public static final double BLAST_DIAMETER = 9.0D;
    public static final double BLAST_RADIUS = BLAST_DIAMETER * 0.5D; // 4.5 blocks
    public static final int FREEZE_DURATION_TICKS = 60;              // 3 seconds
    public static final int CHILL_DURATION_TICKS = 100;              // 5 seconds
    public static final double CHILL_SPEED_MODIFIER = -0.80D;        // exact 20% speed
    public static final int VISUAL_FROST_TICKS = 120;                // strictly below vanilla 140 damage threshold
    public static final int FREEZE_GOAL_PRIORITY = -1000;

    private record FrozenOrientation(float yRot, float xRot, float yHeadRot, float yBodyRot) {
    }

    private static final Map<UUID, FrozenOrientation> FROZEN_ORIENTATIONS = new ConcurrentHashMap<>();

    private CryoFreezeHandler() {
    }

    public static void clearAll() {
        FROZEN_ORIENTATIONS.clear();
    }

    public static boolean canFreeze(LivingEntity target) {
        if (target == null || !target.isAlive()) {
            return false;
        }
        return !(target instanceof Player player && (player.isCreative() || player.isSpectator()));
    }

    public static void applyCryoFreeze(LivingEntity target) {
        if (!canFreeze(target)) {
            return;
        }

        if (target.hasEffect(TerrafrontMobEffects.CRYO_CHILLED)) {
            target.removeEffect(TerrafrontMobEffects.CRYO_CHILLED);
        }

        target.addEffect(new MobEffectInstance(
                TerrafrontMobEffects.CRYO_FROZEN,
                FREEZE_DURATION_TICKS,
                0,
                false,
                true,
                true
        ));

        Vec3 vel = target.getDeltaMovement();
        target.setDeltaMovement(0.0D, Math.min(vel.y, 0.0D), 0.0D);
        target.setSprinting(false);
        target.hurtMarked = true;

        if (target.getTicksFrozen() < VISUAL_FROST_TICKS) {
            target.setTicksFrozen(VISUAL_FROST_TICKS);
        }

        if (!(target instanceof Player)) {
            FROZEN_ORIENTATIONS.put(
                    target.getUUID(),
                    new FrozenOrientation(target.getYRot(), target.getXRot(), target.yHeadRot, target.yBodyRot)
            );
        }

        if (target instanceof Mob mob) {
            ensureFreezeGoal(mob);
            mob.getNavigation().stop();
            mob.setJumping(false);
        }
    }

    private static void ensureFreezeGoal(Mob mob) {
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof CryoFreezeGoal) {
                return;
            }
        }
        mob.goalSelector.addGoal(FREEZE_GOAL_PRIORITY, new CryoFreezeGoal(mob));
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide() || !(entity instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }

        boolean isFrozen = living.hasEffect(TerrafrontMobEffects.CRYO_FROZEN);
        if (!isFrozen) {
            if (living.hasEffect(TerrafrontMobEffects.CRYO_CHILLED)) {
                if ((living.tickCount + living.getId()) % 12 == 0 && living.level() instanceof ServerLevel serverLevel) {
                    spawnSubtleCrystalParticle(serverLevel, living, 0.35D);
                }
            }
            return;
        }

        if (!canFreeze(living)) {
            return;
        }

        Vec3 vel = living.getDeltaMovement();
        if (vel.x != 0.0D || vel.z != 0.0D || vel.y > 0.0D) {
            living.setDeltaMovement(0.0D, Math.min(vel.y, 0.0D), 0.0D);
            living.hurtMarked = true;
        }
        living.setSprinting(false);

        if (living.getTicksFrozen() < VISUAL_FROST_TICKS) {
            living.setTicksFrozen(VISUAL_FROST_TICKS);
        } else if (living.getTicksFrozen() > VISUAL_FROST_TICKS + 10 && !living.isInPowderSnow) {
            living.setTicksFrozen(VISUAL_FROST_TICKS);
        }

        if (living instanceof Mob mob) {
            ensureFreezeGoal(mob);
            mob.getNavigation().stop();
            mob.setJumping(false);

            FrozenOrientation snap = FROZEN_ORIENTATIONS.computeIfAbsent(
                    mob.getUUID(),
                    id -> new FrozenOrientation(mob.getYRot(), mob.getXRot(), mob.yHeadRot, mob.yBodyRot)
            );
            mob.setYRot(snap.yRot());
            mob.setXRot(snap.xRot());
            mob.yRotO = snap.yRot();
            mob.xRotO = snap.xRot();
            mob.setYHeadRot(snap.yHeadRot());
            mob.yHeadRotO = snap.yHeadRot();
            mob.yBodyRot = snap.yBodyRot();
            mob.yBodyRotO = snap.yBodyRot();
        }

        if ((living.tickCount + living.getId()) % 6 == 0 && living.level() instanceof ServerLevel serverLevel) {
            spawnSubtleCrystalParticle(serverLevel, living, 0.45D);
        }
    }

    private static void spawnSubtleCrystalParticle(ServerLevel serverLevel, LivingEntity target, double spread) {
        double y = target.getY() + target.getBbHeight() * (0.25D + serverLevel.random.nextDouble() * 0.65D);
        double ox = (serverLevel.random.nextDouble() - 0.5D) * target.getBbWidth() * (1.0D + spread);
        double oz = (serverLevel.random.nextDouble() - 0.5D) * target.getBbWidth() * (1.0D + spread);
        serverLevel.sendParticles(
                TerrafrontParticles.CRYO_SNOW_CRYSTAL.get(),
                target.getX() + ox,
                y,
                target.getZ() + oz,
                1,
                0.0D,
                0.0D,
                0.0D,
                0.01D
        );
    }

    public static void onMobEffectExpired(MobEffectEvent.Expired event) {
        LivingEntity living = event.getEntity();
        if (living.level().isClientSide()) {
            return;
        }
        MobEffectInstance instance = event.getEffectInstance();
        if (instance == null || !instance.is(TerrafrontMobEffects.CRYO_FROZEN)) {
            return;
        }
        FROZEN_ORIENTATIONS.remove(living.getUUID());
        if (canFreeze(living)) {
            living.addEffect(new MobEffectInstance(
                    TerrafrontMobEffects.CRYO_CHILLED,
                    CHILL_DURATION_TICKS,
                    0,
                    false,
                    true,
                    true
            ));
        }
    }

    public static void onMobEffectRemoved(MobEffectEvent.Remove event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (event.getEffect().value() == TerrafrontMobEffects.CRYO_FROZEN.get()) {
            FROZEN_ORIENTATIONS.remove(event.getEntity().getUUID());
        }
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        FROZEN_ORIENTATIONS.remove(event.getEntity().getUUID());
    }

    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof LivingEntity attacker
                && attacker.hasEffect(TerrafrontMobEffects.CRYO_FROZEN)
                && canFreeze(attacker)) {
            event.setCanceled(true);
        }
    }

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity instanceof Projectile projectile)
                || projectile instanceof FriendlyArtilleryShellEntity
                || projectile instanceof ArtilleryShellEntity) {
            return;
        }
        if (projectile.getOwner() instanceof LivingEntity owner
                && owner.hasEffect(TerrafrontMobEffects.CRYO_FROZEN)
                && canFreeze(owner)) {
            event.setCanceled(true);
        }
    }

    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.hasEffect(TerrafrontMobEffects.CRYO_FROZEN) && canFreeze(entity)) {
            event.setCanceled(true);
        }
    }
}
