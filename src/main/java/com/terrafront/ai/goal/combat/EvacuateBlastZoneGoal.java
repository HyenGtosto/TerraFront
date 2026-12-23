package com.terrafront.ai.goal.combat;

import com.terrafront.ai.WallBreakerDistressManager;
import com.terrafront.entity.pillager.AbstractTerrafrontPillager;
import com.terrafront.entity.pillager.PillagerCannoneerEntity;
import com.terrafront.spawn.EnemyEncounterSpawner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Priority-0 survival goal forcing Pillager units inside a Wall-Breaker's targeted
 * blast zone to immediately vacate to a surface-validated point outside the radius.
 */
public class EvacuateBlastZoneGoal extends Goal {

    private static final double[] ESCAPE_ANGLE_DEGREES = {
            0.0D, 25.0D, -25.0D, 50.0D, -50.0D, 75.0D, -75.0D, 105.0D, -105.0D, 140.0D, -140.0D, 180.0D
    };
    private static final double ESCAPE_MARGIN_BLOCKS = 3.5D;
    private static final int REPATH_INTERVAL_TICKS = 5;

    private final AbstractTerrafrontPillager mob;
    private WallBreakerDistressManager.BlastZone activeZone = null;
    private Vec3 fleeTarget = null;
    private int repathTicks = 0;

    public EvacuateBlastZoneGoal(AbstractTerrafrontPillager mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (!mob.isAlive() || (mob instanceof PillagerCannoneerEntity c && c.isWallBreaker() && c.hasActiveBreachOrder())) {
            return false;
        }
        WallBreakerDistressManager.BlastZone zone =
                WallBreakerDistressManager.findActiveBlastZoneContaining(mob.level(), mob.position());
        if (zone != null) {
            this.activeZone = zone;
            return true;
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        if (!mob.isAlive() || (mob instanceof PillagerCannoneerEntity c && c.isWallBreaker() && c.hasActiveBreachOrder())) {
            return false;
        }
        WallBreakerDistressManager.BlastZone zone =
                WallBreakerDistressManager.findActiveBlastZoneContaining(mob.level(), mob.position());
        this.activeZone = zone;
        return zone != null;
    }

    @Override
    public void start() {
        this.repathTicks = 0;
        this.fleeTarget = null;
        mob.setSprinting(true);
        computeAndNavigate();
    }

    @Override
    public void tick() {
        if (--repathTicks <= 0 || !mob.getNavigation().isInProgress() || mob.getNavigation().isDone()) {
            repathTicks = REPATH_INTERVAL_TICKS;
            computeAndNavigate();
        }
    }

    @Override
    public void stop() {
        this.activeZone = null;
        this.fleeTarget = null;
        mob.setSprinting(false);
    }

    private void computeAndNavigate() {
        if (activeZone == null) {
            return;
        }
        Level level = mob.level();
        Vec3 blastCenter = Vec3.atCenterOf(activeZone.center());
        double awayX = mob.getX() - blastCenter.x;
        double awayZ = mob.getZ() - blastCenter.z;
        double lenSq = awayX * awayX + awayZ * awayZ;
        if (lenSq < 0.01D) {
            double angle = mob.getRandom().nextDouble() * Math.PI * 2.0D;
            awayX = Math.cos(angle);
            awayZ = Math.sin(angle);
        } else {
            double len = Math.sqrt(lenSq);
            awayX /= len;
            awayZ /= len;
        }

        double baseAngle = Math.atan2(awayZ, awayX);
        double targetDist = Math.sqrt(activeZone.radiusSq()) + ESCAPE_MARGIN_BLOCKS;
        double minSafeDistSq = activeZone.radiusSq() + 1.0D;

        BlockPos bestFallbackPos = null;
        double bestFallbackDistSq = -1.0D;

        for (double deg : ESCAPE_ANGLE_DEGREES) {
            double rad = baseAngle + Math.toRadians(deg);
            int cx = (int) Math.floor(blastCenter.x + Math.cos(rad) * targetDist);
            int cz = (int) Math.floor(blastCenter.z + Math.sin(rad) * targetDist);

            BlockPos surface = findWalkableEscapeY(level, cx, cz, mob.getBlockY());
            if (surface == null) {
                continue;
            }
            double sdx = (surface.getX() + 0.5D) - blastCenter.x;
            double sdz = (surface.getZ() + 0.5D) - blastCenter.z;
            double safeDistSq = sdx * sdx + sdz * sdz;
            if (safeDistSq < minSafeDistSq) {
                continue;
            }

            Path path = mob.getNavigation().createPath(surface, 1);
            if (path != null) {
                this.fleeTarget = Vec3.atBottomCenterOf(surface);
                mob.getLookControl().setLookAt(this.fleeTarget.x, this.fleeTarget.y + mob.getEyeHeight(), this.fleeTarget.z);
                mob.getNavigation().moveTo(path, 1.35D);
                return;
            }

            if (safeDistSq > bestFallbackDistSq) {
                bestFallbackDistSq = safeDistSq;
                bestFallbackPos = surface;
            }
        }

        if (bestFallbackPos != null) {
            this.fleeTarget = Vec3.atBottomCenterOf(bestFallbackPos);
            mob.getLookControl().setLookAt(this.fleeTarget.x, this.fleeTarget.y + mob.getEyeHeight(), this.fleeTarget.z);
            mob.getNavigation().moveTo(this.fleeTarget.x, this.fleeTarget.y, this.fleeTarget.z, 1.35D);
        }
    }

    private static BlockPos findWalkableEscapeY(Level level, int x, int z, int refY) {
        BlockPos check = new BlockPos(x, refY, z);
        if (!level.hasChunkAt(check)) {
            return null;
        }
        for (int dy = 0; dy <= 3; dy++) {
            int[] offsets = (dy == 0) ? new int[] { 0 } : new int[] { dy, -dy };
            for (int off : offsets) {
                int y = refY + off;
                BlockPos feet = new BlockPos(x, y, z);
                BlockPos floor = feet.below();
                BlockPos head = feet.above();
                if (level.getBlockState(floor).blocksMotion()
                        && level.getFluidState(floor).isEmpty()
                        && !level.getBlockState(feet).blocksMotion()
                        && level.getFluidState(feet).isEmpty()
                        && !level.getBlockState(head).blocksMotion()) {
                    return feet;
                }
            }
        }
        if (level instanceof ServerLevel sl && sl.hasChunk(x >> 4, z >> 4)) {
            int dryY = EnemyEncounterSpawner.findDryLandSurfaceY(sl, x, z);
            if (dryY != Integer.MIN_VALUE) {
                return new BlockPos(x, dryY, z);
            }
        }
        return null;
    }
}
