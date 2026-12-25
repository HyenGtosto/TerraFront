package com.terrafront.entity.humanity;

import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;

/**
 * Patrol Barracks squad AI:
 * P1: Defend home region when under siege.
 * P2: March into cardinally adjacent enemy region ONLY when an active mission launched by owning faction is running there.
 * P3: Corner-to-corner patrol along the home region border (8-block margin inside 128x128 region).
 */
public class BarracksSquadGoal extends Goal {

    private static final int BORDER_MARGIN = 8;
    private static final int[][] CARDINAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final AbstractHumanityGuardEntity guard;
    private int cornerIndex = 0;
    private int repathCooldown = 0;
    private BlockPos currentDest = null;

    public BarracksSquadGoal(AbstractHumanityGuardEntity guard) {
        this.guard = guard;
        this.setFlags(EnumSet.of(Flag.MOVE));
        this.cornerIndex = Math.floorMod(guard.getUUID().hashCode(), 4);
    }

    @Override
    public boolean canUse() {
        return guard.getTarget() == null && guard.level() instanceof ServerLevel;
    }

    @Override
    public boolean canContinueToUse() {
        return guard.getTarget() == null && guard.level() instanceof ServerLevel;
    }

    @Override
    public void tick() {
        if (!(guard.level() instanceof ServerLevel level)) {
            return;
        }
        if (repathCooldown > 0) {
            repathCooldown--;
            return;
        }
        repathCooldown = 30;

        RegionData regions = RegionData.get(level);
        int homeRX = guard.getHomeRegionX();
        int homeRZ = guard.getHomeRegionZ();
        UUID ownerFaction = guard.getOwnerFactionId();

        // Priority 1: Defend home region when under siege
        RegionData.SiegeCampaign homeSiege = regions.getSiege(homeRX, homeRZ);
        if (homeSiege != null) {
            BlockPos defenseCenter = guard.getPostPos() != null
                    ? guard.getPostPos()
                    : regionCenterSurface(level, homeRX, homeRZ);
            moveToward(defenseCenter, 1.15D);
            return;
        }

        // Priority 2: March into cardinally adjacent enemy region ONLY when an active mission is running for our faction
        BlockPos missionTarget = findAdjacentActiveMissionAnchor(level, regions, homeRX, homeRZ, ownerFaction);
        if (missionTarget != null) {
            moveToward(missionTarget, 1.10D);
            return;
        }

        // Priority 3: Corner-to-corner border patrol inside home region
        BlockPos corner = getCornerPos(level, homeRX, homeRZ, cornerIndex);
        if (currentDest == null || !currentDest.equals(corner)) {
            currentDest = corner;
        }
        double dx = guard.getX() - (corner.getX() + 0.5D);
        double dz = guard.getZ() - (corner.getZ() + 0.5D);
        if (dx * dx + dz * dz < 8.0D * 8.0D) {
            cornerIndex = (cornerIndex + 1) % 4;
            currentDest = getCornerPos(level, homeRX, homeRZ, cornerIndex);
        }
        moveToward(currentDest, 0.95D);
    }

    private void moveToward(BlockPos dest, double speed) {
        if (dest == null) {
            return;
        }
        double dx = dest.getX() + 0.5D - guard.getX();
        double dz = dest.getZ() + 0.5D - guard.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist <= 3.0D) {
            return;
        }
        if (dist > 48.0D && guard.level() instanceof ServerLevel level) {
            double step = 36.0D / dist;
            int wx = (int) Math.floor(guard.getX() + dx * step);
            int wz = (int) Math.floor(guard.getZ() + dz * step);
            int wy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
            guard.getNavigation().moveTo(wx + 0.5D, wy, wz + 0.5D, speed);
        } else {
            guard.getNavigation().moveTo(dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D, speed);
        }
    }

    private static BlockPos findAdjacentActiveMissionAnchor(ServerLevel level, RegionData regions,
                                                            int homeRX, int homeRZ, UUID ownerFactionId) {
        Map<Long, Map<Integer, ActiveSubRegionProgress>> all = ActiveCampaignMissionManager.getAllActiveMissions();
        for (int[] off : CARDINAL) {
            int nx = homeRX + off[0];
            int nz = homeRZ + off[1];
            RegionData.Region neighbor = regions.regionAt(nx, nz);
            if (!neighbor.owner().isAI()) {
                continue;
            }
            RegionData.SiegeCampaign siege = regions.getSiege(nx, nz);
            if (siege == null || siege.attacker() != Faction.HUMANITY) {
                continue;
            }
            if (ownerFactionId != null && siege.attackerPlayerFactionId() != null
                    && !ownerFactionId.equals(siege.attackerPlayerFactionId())) {
                continue;
            }
            Map<Integer, ActiveSubRegionProgress> subs = all.get(ChunkPos.asLong(nx, nz));
            if (subs == null || subs.isEmpty()) {
                continue;
            }
            for (ActiveSubRegionProgress p : subs.values()) {
                if (p != null && !p.isCompleted()) {
                    return p.missionSiteAnchor() != null
                            ? p.missionSiteAnchor()
                            : regionCenterSurface(level, nx, nz);
                }
            }
        }
        return null;
    }

    private static BlockPos getCornerPos(ServerLevel level, int rx, int rz, int idx) {
        int minX = rx * RegionData.REGION_SIZE_BLOCKS + BORDER_MARGIN;
        int maxX = (rx + 1) * RegionData.REGION_SIZE_BLOCKS - BORDER_MARGIN;
        int minZ = rz * RegionData.REGION_SIZE_BLOCKS + BORDER_MARGIN;
        int maxZ = (rz + 1) * RegionData.REGION_SIZE_BLOCKS - BORDER_MARGIN;
        int wx = (idx == 0 || idx == 3) ? minX : maxX;
        int wz = (idx == 0 || idx == 1) ? minZ : maxZ;
        int wy = level.hasChunkAt(new BlockPos(wx, 64, wz))
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz)
                : 64;
        return new BlockPos(wx, wy, wz);
    }

    private static BlockPos regionCenterSurface(ServerLevel level, int rx, int rz) {
        int cx = rx * RegionData.REGION_SIZE_BLOCKS + RegionData.REGION_SIZE_BLOCKS / 2;
        int cz = rz * RegionData.REGION_SIZE_BLOCKS + RegionData.REGION_SIZE_BLOCKS / 2;
        int cy = level.hasChunkAt(new BlockPos(cx, 64, cz))
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz)
                : 64;
        return new BlockPos(cx, cy, cz);
    }
}
