package com.terrafront.mission.biome;

import com.terrafront.Terrafront;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshot;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshotManager;
import com.terrafront.mission.site.builder.RiverMissionStructures;
import com.terrafront.mission.site.water.SubregionWaterMap;
import com.terrafront.mission.site.anchor.WaterSiteAnchorResolver;
import com.terrafront.mission.site.anchor.WaterSiteAnchorResolver.BargePlacement;
import com.terrafront.mission.site.anchor.WaterSiteAnchorResolver.HullFootprintSpec;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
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
 * Objective handler for RIVER_FISHING_VESSEL (River Easy #2 & compact fallback).
 * Single objective: eliminate the entire Pillager fishing vessel and escort boat garrison.
 */
public final class RiverFishingVesselMissionHandler extends AbstractRiverMissionHandler {

    private static final RiverFishingVesselMissionHandler INSTANCE = new RiverFishingVesselMissionHandler();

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

    private RiverFishingVesselMissionHandler() {}

    public static RiverFishingVesselMissionHandler getInstance() { return INSTANCE; }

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
            Optional<BargePlacement> opt = WaterSiteAnchorResolver.resolveBargePlacement(
                    map, seed, HullFootprintSpec.fishingVessel(), 8, 5, 2, 3, 10);
            if (opt.isEmpty()) {
                Terrafront.LOGGER.warn("[Terrafront] River fishing vessel could not fit at ({},{}) Sub ({},{}).", rx, rz, sx, sz);
                return;
            }
            buildWithPlacement(level, rx, rz, sx, sz, progress, opt.get(), false, player);
            return;
        }

        if (data == null) {
            CompoundTag layoutTag = progress.siteLayoutData();
            if (progress.phaseIndex() == 0 && layoutTag != null && layoutTag.contains("barge_min_x")) {
                BargePlacement saved = readSavedBargePlacement(layoutTag);
                if (layoutTag.getBoolean("compact_skiff")) {
                    buildCompactSkiffWithPlacement(level, rx, rz, sx, sz, progress, saved, true, player);
                } else {
                    buildWithPlacement(level, rx, rz, sx, sz, progress, saved, true, player);
                }
                return;
            }
            List<BoundingBox> walkable = readWalkableBoxes(progress);
            rehydrateGarrisonLeashes(level, progress, walkable);
            siteMap.put(id, new SiteData(readRewardChests(progress), walkable));
            return;
        }

        if (level.getGameTime() % 10L != 0L) return;

        protectRewardChests(level, data.chestPositions, data.cachedLoot, data.droppedChests);
        boolean changed = false;

        int beforeKills = progress.currentProgress();
        syncGarrisonKills(level, progress);
        if (progress.currentProgress() != beforeKills) changed = true;

        if (changed) {
            RegionData regions = RegionData.get(level);
            if (regions != null) regions.setDirty();
            if (!checkCompletion(level, rx, rz, sx, sz, progress)) {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, rx, rz, sx, sz, progress);
            }
        }
    }

    boolean buildWithPlacement(
            ServerLevel level, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, BargePlacement placement,
            boolean isRetryRepair, ServerPlayer player
    ) {
        return buildVesselOrSkiff(level, rx, rz, sx, sz, progress, placement, isRetryRepair, player, false);
    }

    boolean buildCompactSkiffWithPlacement(
            ServerLevel level, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, BargePlacement placement,
            boolean isRetryRepair, ServerPlayer player
    ) {
        return buildVesselOrSkiff(level, rx, rz, sx, sz, progress, placement, isRetryRepair, player, true);
    }

    private boolean buildVesselOrSkiff(
            ServerLevel level, int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress, BargePlacement placement,
            boolean isRetryRepair, ServerPlayer player, boolean compactSkiff
    ) {
        UUID id = progress.missionInstanceId();
        if (isRetryRepair) {
            ActiveCampaignMissionManager.disperseTrackedEntitiesOnCleanup(level, progress);
        }
        MissionSiteSnapshot snapshot = MissionSiteSnapshotManager.getOrCreate(level, id, rx, rz, sx, sz);

        RiverMissionStructures.CargoOrFishingResult res = compactSkiff
                ? RiverMissionStructures.buildCompactSkiffSkirmish(level, placement, snapshot)
                : RiverMissionStructures.buildFishingVessel(level, placement, snapshot);
        if (res.allStructureBlocks().isEmpty()) {
            com.terrafront.Terrafront.LOGGER.error(
                    "[Terrafront] Aborting {} placement at ({},{}) Sub ({},{}) due to template load failure.",
                    compactSkiff ? "compact skiff" : "RIVER_FISHING_VESSEL", rx, rz, sx, sz);
            return false;
        }
        MissionSiteSnapshotManager.persist(level, snapshot);

        progress.setMissionSiteAnchor(res.anchor());
        progress.trackedBlockPositions().clear();
        progress.structureBlockPositions().clear();
        progress.structureBlockPositions().addAll(res.allStructureBlocks());
        progress.setTemporaryStructuresBuilt(true);
        progress.setPhaseIndex(1);

        saveBaseLayoutData(progress, res.anchor(), placement.rotation(), placement.waterY(),
                null, res.walkableBoxes(), res.chestPositions());
        CompoundTag layoutTag = progress.siteLayoutData();
        layoutTag.putInt("barge_min_x", placement.minCorner().getX());
        layoutTag.putInt("barge_min_y", placement.minCorner().getY());
        layoutTag.putInt("barge_min_z", placement.minCorner().getZ());
        writeAuxOffsets(layoutTag, placement.auxOffsets());
        layoutTag.putBoolean("compact_skiff", compactSkiff);
        progress.setSiteLayoutData(layoutTag);

        progress.trackedEntityUuids().clear();
        spawnRiverGarrison(level, id, rx, rz, sx, sz, progress, res.garrisonSpawns(), res.walkableBoxes());
        progress.setTargetProgress(Math.max(1, progress.trackedEntityUuids().size()));
        progress.setCurrentProgress(0);
        progress.setSecondaryTargetProgress(0);
        progress.setSecondaryCurrentProgress(0);

        siteMap.put(id, new SiteData(res.chestPositions(), res.walkableBoxes()));
        if (isRetryRepair) {
            ActiveCampaignMissionManager.notifyAttackingPlayersActionbar(
                    level, rx, rz, "actionbar.terrafront.mission.river_fishing_vessel_repaired");
        }
        RegionData regions = RegionData.get(level);
        if (regions != null) regions.setDirty();
        ActiveCampaignMissionManager.broadcastHudUpdate(level, rx, rz, sx, sz, progress);
        return true;
    }

    static void writeAuxOffsets(CompoundTag tag, List<int[]> auxOffsets) {
        int n = (auxOffsets == null) ? 0 : auxOffsets.size();
        int[] dxs = new int[n];
        int[] dzs = new int[n];
        for (int i = 0; i < n; i++) {
            dxs[i] = auxOffsets.get(i)[0];
            dzs[i] = auxOffsets.get(i)[1];
        }
        tag.putIntArray("aux_dx", dxs);
        tag.putIntArray("aux_dz", dzs);
    }

    static BargePlacement readSavedBargePlacement(CompoundTag tag) {
        BlockPos corner = new BlockPos(tag.getInt("barge_min_x"), tag.getInt("barge_min_y"), tag.getInt("barge_min_z"));
        Rotation rot = Rotation.values()[Math.floorMod(tag.getInt("rotation"), 4)];
        int[] dxs = tag.getIntArray("aux_dx");
        int[] dzs = tag.getIntArray("aux_dz");
        int count = Math.min(dxs.length, dzs.length);
        List<int[]> aux = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            aux.add(new int[] { dxs[i], dzs[i] });
        }
        return new BargePlacement(corner, rot, tag.getInt("water_restore_y"), 1, 0, aux);
    }

    private boolean checkCompletion(ServerLevel level, int rx, int rz, int sx, int sz, ActiveSubRegionProgress progress) {
        boolean garrisonDone = progress.currentProgress() >= progress.targetProgress() || progress.trackedEntityUuids().isEmpty();
        if (!garrisonDone) return false;

        SiteData data = siteMap.get(progress.missionInstanceId());
        if (data != null) data.victorious = true;

        ActiveCampaignMissionManager.notifyAttackingPlayersChat(
                level, rx, rz, "chat.terrafront.mission.river_fishing_vessel_cleared");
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
