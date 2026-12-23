package com.terrafront.mission.biome;

import com.terrafront.Terrafront;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshot;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshotManager;
import com.terrafront.mission.site.snapshot.PendingSalvageManager;
import com.terrafront.mission.site.builder.RiverMissionStructures;
import com.terrafront.mission.site.builder.RiverMissionStructures.GarrisonSpawn;
import com.terrafront.mission.site.water.SubregionWaterMap;
import com.terrafront.mission.site.anchor.WaterSiteAnchorResolver;
import com.terrafront.mission.site.anchor.WaterSiteAnchorResolver.DamPlacement;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Objective handler for RIVER_DAM_DESTRUCTION (River Hard #1).
 * Dual concurrent objectives:
 * 1) Eliminate all defenders across the bridgeheads, open watchtowers, bridge span, and control room.
 * 2) Destroy >= 35% of the water-blocking dam masonry across the upper 3 masonry layers of the dam wall.
 */
public final class RiverDamDestructionMissionHandler extends AbstractRiverMissionHandler {

    private static final RiverDamDestructionMissionHandler INSTANCE = new RiverDamDestructionMissionHandler();
    public static final double DAM_BREACH_RATIO = 0.35D;

    private final ConcurrentHashMap<UUID, SiteData> siteMap = new ConcurrentHashMap<>();

    private static final class SiteData {
        final List<BlockPos> chestPositions;
        final List<BoundingBox> walkableBoxes;
        final Map<BlockPos, List<ItemStack>> cachedLoot = new LinkedHashMap<>();
        final Set<BlockPos> droppedChests = new LinkedHashSet<>();
        boolean victorious = false;

        SiteData(List<BlockPos> chestPositions, List<BoundingBox> walkableBoxes) {
            this.chestPositions = new ArrayList<>(chestPositions);
            this.walkableBoxes = new ArrayList<>(walkableBoxes);
        }
    }

    private RiverDamDestructionMissionHandler() {}

    public static RiverDamDestructionMissionHandler getInstance() { return INSTANCE; }

    @Override
    public void clearAll() { siteMap.clear(); }

    @Override
    public void onPlayerInSubregion(
            ServerLevel level, int rx, int rz, int sx, int sz, ActiveSubRegionProgress progress, ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted()) return;

        UUID id = progress.missionInstanceId();
        SiteData data = siteMap.get(id);
        long seed = computeSiteSeed(level.getSeed(), rx, rz, sx, sz);

        if (!progress.temporaryStructuresBuilt()) {
            if (!SubregionWaterMap.areAllSubregionChunksLoaded(level, rx, rz, sx, sz)) return;
            SubregionWaterMap map = SubregionWaterMap.capture(level, rx, rz, sx, sz);
            Optional<DamPlacement> opt = WaterSiteAnchorResolver.resolveDamPlacement(map, seed);
            if (opt.isEmpty()) {
                Terrafront.LOGGER.warn("[Terrafront] River dam could not fit at ({},{}) Sub ({},{}).", rx, rz, sx, sz);
                return;
            }
            buildWithPlacement(level, rx, rz, sx, sz, progress, opt.get(), false, player);
            return;
        }

        if (data == null) {
            CompoundTag layoutTag = progress.siteLayoutData();
            if (progress.phaseIndex() == 0 && layoutTag != null && layoutTag.contains("dam_min_x")) {
                DamPlacement saved = readSavedPlacement(layoutTag, progress);
                buildWithPlacement(level, rx, rz, sx, sz, progress, saved, true, player);
                return;
            }
            List<BoundingBox> walkable = readWalkableBoxes(progress);
            rehydrateDamLeashes(level, progress, walkable);
            siteMap.put(id, new SiteData(readRewardChests(progress), walkable));
            return;
        }

        if (level.getGameTime() % 10L != 0L) return;

        protectRewardChests(level, data.chestPositions, data.cachedLoot, data.droppedChests);
        boolean changed = false;

        int beforeKills = progress.currentProgress();
        syncGarrisonKills(level, progress);
        if (progress.currentProgress() != beforeKills) changed = true;

        List<BlockPos> brokenDam = new ArrayList<>();
        for (BlockPos pos : progress.trackedBlockPositions()) {
            if (!level.hasChunkAt(pos)) continue;
            BlockState bs = level.getBlockState(pos);
            if (bs.isAir() || bs.is(Blocks.WATER) || bs.is(Blocks.FIRE) || bs.is(Blocks.SOUL_FIRE)) {
                brokenDam.add(pos);
            }
        }
        if (!brokenDam.isEmpty()) {
            progress.trackedBlockPositions().removeAll(brokenDam);
            progress.addSecondaryProgress(brokenDam.size());
            changed = true;
        }

        if (changed) {
            RegionData regions = RegionData.get(level);
            if (regions != null) regions.setDirty();
            if (!checkCompletion(level, rx, rz, sx, sz, progress)) {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, rx, rz, sx, sz, progress);
            }
        }
    }

    private void buildWithPlacement(
            ServerLevel level, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, DamPlacement placement,
            boolean isRetryRepair, ServerPlayer player
    ) {
        UUID id = progress.missionInstanceId();
        if (isRetryRepair) {
            ActiveCampaignMissionManager.disperseTrackedEntitiesOnCleanup(level, progress);
        }
        MissionSiteSnapshot snapshot = MissionSiteSnapshotManager.getOrCreate(level, id, rx, rz, sx, sz);

        RiverMissionStructures.DamResult res =
                RiverMissionStructures.buildDam(level, placement, snapshot);
        if (res.allStructureBlocks().isEmpty()) {
            Terrafront.LOGGER.error(
                    "[Terrafront] Aborting RIVER_DAM_DESTRUCTION placement at ({},{}) Sub ({},{}) due to template load failure.",
                    rx, rz, sx, sz);
            return;
        }
        MissionSiteSnapshotManager.persist(level, snapshot);

        progress.setMissionSiteAnchor(res.anchor());
        progress.trackedBlockPositions().clear();
        progress.trackedBlockPositions().addAll(res.damWaterBlocks());
        progress.structureBlockPositions().clear();
        progress.structureBlockPositions().addAll(res.allStructureBlocks());
        progress.setTemporaryStructuresBuilt(true);
        progress.setPhaseIndex(1);

        saveBaseLayoutData(progress, res.anchor(), placement.rotation(), placement.waterY(),
                res.dryLandBox(), res.walkableBoxes(), res.chestPositions());
        CompoundTag layoutTag = progress.siteLayoutData();
        layoutTag.putInt("dam_min_x", placement.minCorner().getX());
        layoutTag.putInt("dam_min_y", placement.minCorner().getY());
        layoutTag.putInt("dam_min_z", placement.minCorner().getZ());
        layoutTag.putInt("dam_mid_count", placement.middleCount());
        progress.setSiteLayoutData(layoutTag);

        progress.trackedEntityUuids().clear();
        spawnDamGarrison(level, id, rx, rz, sx, sz, progress, res.garrisonSpawns(), res.walkableBoxes(), res.anchor().getY() + 7);
        progress.setTargetProgress(Math.max(1, progress.trackedEntityUuids().size()));
        progress.setCurrentProgress(0);
        int reqBreach = Math.max(1, (int) Math.ceil(res.damWaterBlocks().size() * DAM_BREACH_RATIO));
        progress.setSecondaryTargetProgress(reqBreach);
        progress.setSecondaryCurrentProgress(0);

        siteMap.put(id, new SiteData(res.chestPositions(), res.walkableBoxes()));
        if (isRetryRepair) {
            ActiveCampaignMissionManager.notifyAttackingPlayersActionbar(
                    level, rx, rz, "actionbar.terrafront.mission.river_dam_destruction_repaired");
        }
        RegionData regions = RegionData.get(level);
        if (regions != null) regions.setDirty();
        ActiveCampaignMissionManager.broadcastHudUpdate(level, rx, rz, sx, sz, progress);
    }

    private static void spawnDamGarrison(
            ServerLevel level, UUID instanceId, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, List<GarrisonSpawn> spawns,
            List<BoundingBox> walkableBoxes, int towerMinY
    ) {
        if (walkableBoxes.size() < 4) {
            spawnRiverGarrison(level, instanceId, rx, rz, sx, sz, progress, spawns, walkableBoxes);
            return;
        }
        List<BoundingBox> deckBoxes = List.of(walkableBoxes.get(0), walkableBoxes.get(1));
        List<BoundingBox> towerABox = List.of(walkableBoxes.get(2));
        List<BoundingBox> towerBBox = List.of(walkableBoxes.get(3));

        List<GarrisonSpawn> deckSpawns = new ArrayList<>();
        List<GarrisonSpawn> towerASpawns = new ArrayList<>();
        List<GarrisonSpawn> towerBSpawns = new ArrayList<>();
        for (GarrisonSpawn gs : spawns) {
            if (gs.pos().getY() >= towerMinY) {
                if (walkableBoxes.get(2).isInside(gs.pos())) {
                    towerASpawns.add(gs);
                } else {
                    towerBSpawns.add(gs);
                }
            } else {
                deckSpawns.add(gs);
            }
        }
        spawnRiverGarrison(level, instanceId, rx, rz, sx, sz, progress, deckSpawns, deckBoxes);
        spawnRiverGarrison(level, instanceId, rx, rz, sx, sz, progress, towerASpawns, towerABox);
        spawnRiverGarrison(level, instanceId, rx, rz, sx, sz, progress, towerBSpawns, towerBBox);
    }

    private static void rehydrateDamLeashes(
            ServerLevel level, ActiveSubRegionProgress progress, List<BoundingBox> walkableBoxes
    ) {
        if (walkableBoxes.size() < 4) {
            rehydrateGarrisonLeashes(level, progress, walkableBoxes);
            return;
        }
        List<BoundingBox> deckBoxes = List.of(walkableBoxes.get(0), walkableBoxes.get(1));
        for (UUID uuid : progress.trackedEntityUuids()) {
            Entity e = level.getEntity(uuid);
            if (!(e instanceof Mob mob) || !mob.isAlive()) continue;
            BlockPos post = RiverDeckContainmentHelper.readSavedPost(mob, mob.blockPosition());
            double radius = RiverDeckContainmentHelper.readSavedRadius(mob, 6.0D);
            List<BoundingBox> targetBoxes = deckBoxes;
            if (walkableBoxes.get(2).isInside(post)) {
                targetBoxes = List.of(walkableBoxes.get(2));
            } else if (walkableBoxes.get(3).isInside(post)) {
                targetBoxes = List.of(walkableBoxes.get(3));
            }
            RiverDeckContainmentHelper.applyDeckContainment(mob, post, radius, targetBoxes, 1.05D);
        }
    }

    private static DamPlacement readSavedPlacement(CompoundTag tag, ActiveSubRegionProgress progress) {
        BlockPos corner = new BlockPos(tag.getInt("dam_min_x"), tag.getInt("dam_min_y"), tag.getInt("dam_min_z"));
        Rotation rot = Rotation.values()[Math.floorMod(tag.getInt("rotation"), 4)];
        int midCount = Math.max(1, tag.getInt("dam_mid_count"));
        return new DamPlacement(
                corner, rot, tag.getInt("water_restore_y"), midCount,
                PendingSalvageManager.readDryLandBox(progress), 0);
    }

    private boolean checkCompletion(ServerLevel level, int rx, int rz, int sx, int sz, ActiveSubRegionProgress progress) {
        boolean garrisonDone = progress.currentProgress() >= progress.targetProgress() || progress.trackedEntityUuids().isEmpty();
        boolean damDone = progress.secondaryCurrentProgress() >= progress.secondaryTargetProgress() || progress.trackedBlockPositions().isEmpty();
        if (!garrisonDone || !damDone) return false;

        SiteData data = siteMap.get(progress.missionInstanceId());
        if (data != null) data.victorious = true;

        ActiveCampaignMissionManager.notifyAttackingPlayersChat(
                level, rx, rz, "chat.terrafront.mission.river_dam_destruction_cleared");
        ActiveCampaignMissionManager.completeMission(level, rx, rz, sx, sz, progress);
        return true;
    }

    @Override
    public boolean onEntityKilled(
            ServerLevel level, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, Faction mobFaction, String mobRoleName, Mob mob
    ) {
        if (progress == null || progress.isCompleted() || mob == null) return false;
        if (!progress.trackedEntityUuids().remove(mob.getUUID())) return false;
        if (progress.currentProgress() < progress.targetProgress()) progress.incrementProgress();
        RegionData regions = RegionData.get(level);
        if (regions != null) regions.setDirty();
        if (!checkCompletion(level, rx, rz, sx, sz, progress)) {
            ActiveCampaignMissionManager.broadcastHudUpdate(level, rx, rz, sx, sz, progress);
        }
        return true;
    }

    @Override
    public boolean onBlockBroken(
            ServerLevel level, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, BlockPos pos, BlockState state, ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted()) return false;
        if (progress.trackedBlockPositions().remove(pos)) {
            progress.incrementSecondaryProgress();
            level.playSound(null, pos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 1.0F, 0.9F);
            level.sendParticles(ParticleTypes.SPLASH, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 6, 0.25D, 0.25D, 0.25D, 0.04D);
            RegionData regions = RegionData.get(level);
            if (regions != null) regions.setDirty();
            if (!checkCompletion(level, rx, rz, sx, sz, progress)) {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, rx, rz, sx, sz, progress);
            }
            return true;
        }
        return false;
    }

    @Override
    public void onCleanup(ServerLevel level, int rx, int rz, int sx, int sz, ActiveSubRegionProgress progress) {
        SiteData data = siteMap.remove(progress.missionInstanceId());
        if (data != null && !data.victorious) clearIncompleteChests(level, data.chestPositions);
        ActiveCampaignMissionManager.disperseTrackedEntitiesOnCleanup(level, progress);
        progress.setPhaseIndex(0);
    }
}
