package com.warfront.mission.biome;

import com.warfront.ai.goal.mission.MissionPostGuardGoal;
import com.warfront.block.WarfrontBlocks;
import com.warfront.entity.ModEntities;
import com.warfront.mission.ActiveCampaignMissionManager;
import com.warfront.mission.ActiveSubRegionProgress;
import com.warfront.mission.MissionObjectiveHandler;
import com.warfront.mission.site.builder.ForestMissionStructures;
import com.warfront.mission.site.anchor.MissionSiteAnchorResolver;
import com.warfront.mission.site.snapshot.MissionSiteSnapshot;
import com.warfront.mission.site.snapshot.MissionSiteSnapshotManager;
import com.warfront.mission.site.builder.MissionTemplatePlacer;
import com.warfront.region.Faction;
import com.warfront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Objective handler for FOREST_UNDERGROUND_BUNKER (Hard).
 * Places the single 37x17x40 Forest Underground Bunker (grass entrance bulge + downward stairwell
 * + 4 underground rooms) and tracks dual concurrent objectives with no phases:
 * 1. Eliminate the 11-mob Bunker Garrison (2 Legionnaires, 2 Rapidbows, 4 Warriors, 2 Elites, 1 Commander).
 * 2. Destroy all tracked TNT and Ammo Rack blocks in the Forward Storage Room.
 */
public final class ForestUndergroundBunkerMissionHandler implements MissionObjectiveHandler {

    private static final ForestUndergroundBunkerMissionHandler INSTANCE = new ForestUndergroundBunkerMissionHandler();

    private final Map<UUID, BunkerSiteData> bunkerSiteMap = new ConcurrentHashMap<>();

    private static final class BunkerSiteData {
        final BlockPos anchor;
        final List<BlockPos> remainingStorageTargets;
        final List<BlockPos> chestPositions;
        final int totalStorageTargets;
        final List<BlockPos> allStructureBlocks;

        BunkerSiteData(
                BlockPos anchor,
                List<BlockPos> remainingStorageTargets,
                List<BlockPos> chestPositions,
                int totalStorageTargets,
                List<BlockPos> allStructureBlocks
        ) {
            this.anchor = anchor;
            this.remainingStorageTargets = new ArrayList<>(remainingStorageTargets);
            this.chestPositions = new ArrayList<>(chestPositions);
            this.totalStorageTargets = Math.max(1, totalStorageTargets);
            this.allStructureBlocks = new ArrayList<>(allStructureBlocks);
        }
    }

    private ForestUndergroundBunkerMissionHandler() {}

    public static ForestUndergroundBunkerMissionHandler getInstance() {
        return INSTANCE;
    }

    @Override
    public void clearAll() {
        bunkerSiteMap.clear();
    }

    @Override
    public void onPlayerInSubregion(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted()) return;

        UUID instanceId = progress.missionInstanceId();
        BunkerSiteData data = bunkerSiteMap.get(instanceId);

        if (data == null) {
            long siteSeed = level.getSeed()
                    ^ ((long) regionX * 187236128L)
                    ^ ((long) regionZ * 492817231L)
                    ^ ((long) subX * 8191L)
                    ^ (subZ * 381721L);
            if (!progress.temporaryStructuresBuilt()) {
                MissionSiteAnchorResolver.RotatedBunkerPlacement placement =
                        MissionSiteAnchorResolver.resolveUndergroundBunkerPlacement(
                                level, regionX, regionZ, subX, subZ, siteSeed,
                                com.warfront.spawn.TerrainSpawnDoctrine.getPreferredTerrainsForMission(progress.missionType()));
                if (placement == null) return;
                buildAndPopulateBunker(level, regionX, regionZ, subX, subZ, progress,
                        placement.anchor(), placement.rotation(), false);
                return;
            }

            BlockPos anchor = progress.missionSiteAnchor();
            Rotation rot = readRotation(progress.siteLayoutData());
            if (anchor == null) {
                MissionSiteAnchorResolver.RotatedBunkerPlacement placement =
                        MissionSiteAnchorResolver.resolveUndergroundBunkerPlacement(
                                level, regionX, regionZ, subX, subZ, siteSeed,
                                com.warfront.spawn.TerrainSpawnDoctrine.getPreferredTerrainsForMission(progress.missionType()));
                if (placement == null) return;
                anchor = placement.anchor();
                rot = placement.rotation();
                progress.setMissionSiteAnchor(anchor);
                saveRotation(progress, rot);
            }

            if (progress.phaseIndex() == 0) {
                ActiveCampaignMissionManager.disperseTrackedEntitiesOnCleanup(level, progress);
                buildAndPopulateBunker(level, regionX, regionZ, subX, subZ, progress, anchor, rot, true);
            } else {
                data = rehydrateBunkerSiteData(level, anchor, rot, progress);
                bunkerSiteMap.put(instanceId, data);
            }
            return;
        }

        // Verify tracked storage targets remain intact (handles TNT ignition via Flint & Steel / Flame / Redstone and explosions)
        boolean changed = false;
        var it = data.remainingStorageTargets.iterator();
        while (it.hasNext()) {
            BlockPos tPos = it.next();
            if (level.hasChunkAt(tPos) && !isStorageTargetBlock(level.getBlockState(tPos))) {
                it.remove();
                progress.trackedBlockPositions().remove(tPos);
                changed = true;
            }
        }

        if (changed) {
            progress.setSecondaryCurrentProgress(
                    Math.min(progress.secondaryTargetProgress(), data.totalStorageTargets - data.remainingStorageTargets.size()));
            RegionData regions = RegionData.get(level);
            if (regions != null) regions.setDirty();

            if (!checkBunkerCompletion(level, regionX, regionZ, subX, subZ, progress, player)) {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
            }
        }
    }

    private static void saveRotation(ActiveSubRegionProgress progress, Rotation rot) {
        CompoundTag tag = (progress.siteLayoutData() != null) ? progress.siteLayoutData().copy() : new CompoundTag();
        tag.putInt("rot", rot.ordinal());
        progress.setSiteLayoutData(tag);
    }

    private static Rotation readRotation(CompoundTag layout) {
        if (layout != null && layout.contains("rot")) {
            Rotation[] rots = Rotation.values();
            return rots[Math.floorMod(layout.getInt("rot"), rots.length)];
        }
        return Rotation.NONE;
    }

    private void buildAndPopulateBunker(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            BlockPos anchor,
            Rotation rotation,
            boolean isRetryRebuild
    ) {
        UUID instanceId = progress.missionInstanceId();
        progress.setMissionSiteAnchor(anchor);
        saveRotation(progress, rotation);

        MissionSiteSnapshot snapshot = MissionSiteSnapshotManager.getOrCreate(level, instanceId, regionX, regionZ, subX, subZ);
        ForestMissionStructures.ForestUndergroundBunkerResult res =
                ForestMissionStructures.buildForestUndergroundBunkerDetailed(level, anchor, rotation, snapshot);
        MissionSiteSnapshotManager.persist(level, snapshot);

        int storageCount = Math.max(1, res.storageTargetPositions().size());
        progress.trackedBlockPositions().clear();
        progress.trackedBlockPositions().addAll(res.storageTargetPositions());
        progress.structureBlockPositions().clear();
        progress.structureBlockPositions().addAll(res.allStructureBlocks());
        progress.setTemporaryStructuresBuilt(true);
        progress.setPhaseIndex(1);

        // Primary Objective: Eliminate all 11 bunker garrison enemies (0 / 11)
        progress.trackedEntityUuids().clear();
        spawnBunkerGarrison(level, instanceId, regionX, regionZ, subX, subZ, progress, res);
        int garrisonCount = Math.max(1, progress.trackedEntityUuids().size());
        progress.setTargetProgress(garrisonCount);
        progress.setCurrentProgress(0);

        // Secondary Objective: Destroy Storage Room TNT & Ammo Rack blocks (0 / Y)
        progress.setSecondaryTargetProgress(storageCount);
        progress.setSecondaryCurrentProgress(0);

        bunkerSiteMap.put(instanceId, new BunkerSiteData(
                anchor,
                res.storageTargetPositions(),
                res.chestPositions(),
                storageCount,
                res.allStructureBlocks()
        ));

        RegionData regions = RegionData.get(level);
        if (regions != null) regions.setDirty();
        ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
    }

    private void spawnBunkerGarrison(
            ServerLevel level,
            UUID instanceId,
            int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress,
            ForestMissionStructures.ForestUndergroundBunkerResult res
    ) {
        // 1. Middle Room stair-side corners: 2 Pillager Legionnaires
        for (BlockPos spot : res.legionnaireSpawns()) {
            spawnPostMob(level, ModEntities.PILLAGER_LEGIONNAIRE.get().create(level), instanceId, rx, rz, sx, sz, progress, spot, 10.0D);
        }

        // 2. Bottom end of stairs: 2 Pillager Rapidbows
        for (BlockPos spot : res.rapidbowSpawns()) {
            spawnPostMob(level, ModEntities.PILLAGER_RAPIDBOW.get().create(level), instanceId, rx, rz, sx, sz, progress, spot, 12.0D);
        }

        // 3. Left Room (Sleeping & Weapon Room): 4 Pillager Warriors
        for (BlockPos spot : res.warriorSpawns()) {
            spawnPostMob(level, ModEntities.PILLAGER_WARRIOR.get().create(level), instanceId, rx, rz, sx, sz, progress, spot, 10.0D);
        }

        // 4. Right Room (Command Room): 2 Pillager Armored Elites + 1 Pillager Commander behind War Desk
        for (BlockPos spot : res.eliteSpawns()) {
            spawnPostMob(level, ModEntities.PILLAGER_ELITE.get().create(level), instanceId, rx, rz, sx, sz, progress, spot, 10.0D);
        }
        spawnPostMob(level, ModEntities.PILLAGER_COMMANDER.get().create(level), instanceId, rx, rz, sx, sz, progress, res.commanderSpawn(), 10.0D);
    }

    private void spawnPostMob(
            ServerLevel level,
            Mob mob,
            UUID instanceId,
            int rx, int rz, int sx, int sz,
            ActiveSubRegionProgress progress,
            BlockPos pos,
            double guardRadius
    ) {
        if (mob == null || pos == null) {
            return;
        }
        if (BiomeMissionSiteHelper.placeMissionMobAtExactPos(level, mob, instanceId, rx, rz, sx, sz, progress, pos)) {
            BiomeMissionSiteHelper.stripWanderGoals(mob);
            mob.goalSelector.addGoal(1, new MissionPostGuardGoal(mob, pos, guardRadius, 1.05D));
        }
    }

    private BunkerSiteData rehydrateBunkerSiteData(
            ServerLevel level,
            BlockPos anchor,
            Rotation rotation,
            ActiveSubRegionProgress progress
    ) {
        Vec3i size = new Vec3i(37, 17, 40);
        Vec3i rotSize = MissionTemplatePlacer.rotatedSize(size, rotation);
        BlockPos minCorner = new BlockPos(anchor.getX() - (rotSize.getX() / 2), anchor.getY() - 11, anchor.getZ() - (rotSize.getZ() / 2));
        BlockPos placeOrigin = MissionTemplatePlacer.computeOriginForMinCorner(minCorner, size, rotation);
        BlockPos[] storageBounds = MissionTemplatePlacer.transformLocalBounds(
                placeOrigin, new BlockPos(14, 1, 1), new BlockPos(22, 5, 8), rotation);
        BoundingBox storageBox = BoundingBox.fromCorners(storageBounds[0], storageBounds[1]);

        List<BlockPos> remainingTargets = new ArrayList<>();
        Set<BlockPos> mergedBlocks = new LinkedHashSet<>(progress.structureBlockPositions());

        // Rescan rotated Forward Storage Room interior for surviving TNT/Ammo Racks
        for (int x = storageBox.minX(); x <= storageBox.maxX(); x++) {
            for (int z = storageBox.minZ(); z <= storageBox.maxZ(); z++) {
                for (int y = storageBox.minY(); y <= storageBox.maxY(); y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (level.hasChunkAt(p)) {
                        BlockState bs = level.getBlockState(p);
                        if (isStorageTargetBlock(bs)) {
                            BlockPos imm = p.immutable();
                            remainingTargets.add(imm);
                            mergedBlocks.add(imm);
                        }
                    }
                }
            }
        }
        if (remainingTargets.isEmpty()) {
            for (BlockPos tp : progress.trackedBlockPositions()) {
                if (!level.hasChunkAt(tp) || isStorageTargetBlock(level.getBlockState(tp))) {
                    remainingTargets.add(tp.immutable());
                }
            }
        }
        progress.structureBlockPositions().clear();
        progress.structureBlockPositions().addAll(mergedBlocks);

        for (UUID uuid : progress.trackedEntityUuids()) {
            if (!(level.getEntity(uuid) instanceof Mob mob) || !mob.isAlive()) {
                continue;
            }
            BiomeMissionSiteHelper.stripWanderGoals(mob);
            boolean hasGoal = mob.goalSelector.getAvailableGoals().stream()
                    .anyMatch(w -> w.getGoal() instanceof MissionPostGuardGoal);
            if (!hasGoal) {
                mob.goalSelector.addGoal(1, new MissionPostGuardGoal(mob, mob.blockPosition(), 10.0D, 1.05D));
            }
        }

        List<BlockPos> chestPositions = List.of(
                MissionTemplatePlacer.transformLocalPos(placeOrigin, 1, 1, 17, rotation),
                MissionTemplatePlacer.transformLocalPos(placeOrigin, 1, 1, 18, rotation),
                MissionTemplatePlacer.transformLocalPos(placeOrigin, 35, 1, 17, rotation),
                MissionTemplatePlacer.transformLocalPos(placeOrigin, 35, 1, 18, rotation)
        );
        int totalStorage = Math.max(1, progress.secondaryTargetProgress() > 0
                ? progress.secondaryTargetProgress()
                : remainingTargets.size());
        return new BunkerSiteData(
                anchor,
                remainingTargets,
                chestPositions,
                totalStorage,
                new ArrayList<>(mergedBlocks)
        );
    }

    private static boolean isStorageTargetBlock(BlockState state) {
        return state.is(Blocks.TNT) || state.is(WarfrontBlocks.AMMO_RACK.get());
    }

    private boolean checkBunkerCompletion(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            ServerPlayer player
    ) {
        BunkerSiteData data = bunkerSiteMap.get(progress.missionInstanceId());
        boolean garrisonDone = progress.currentProgress() >= progress.targetProgress()
                || progress.trackedEntityUuids().isEmpty();
        boolean storageDone = progress.secondaryCurrentProgress() >= progress.secondaryTargetProgress()
                || (data != null && data.remainingStorageTargets.isEmpty());

        if (!garrisonDone || !storageDone) {
            return false;
        }

        if (player != null) {
            player.sendSystemMessage(Component.translatable("chat.warfront.mission.underground_bunker_neutralized"));
        } else {
            ActiveCampaignMissionManager.notifyAttackingPlayers(
                    level, regionX, regionZ,
                    Component.translatable("chat.warfront.mission.underground_bunker_neutralized")
            );
        }
        ActiveCampaignMissionManager.completeMission(level, regionX, regionZ, subX, subZ, progress);
        return true;
    }

    @Override
    public boolean onEntityKilled(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            Faction mobFaction,
            String mobRoleName,
            Mob mob
    ) {
        if (progress == null || progress.isCompleted() || mob == null) return false;
        if (!progress.trackedEntityUuids().remove(mob.getUUID())) {
            return false;
        }

        if (progress.currentProgress() < progress.targetProgress()) {
            progress.incrementProgress();
        }
        level.playSound(null, mob.blockPosition(), SoundEvents.CROSSBOW_HIT, SoundSource.HOSTILE, 0.9F, 0.95F);
        level.sendParticles(ParticleTypes.CRIT, mob.getX(), mob.getY() + 1.0D, mob.getZ(), 10, 0.25D, 0.25D, 0.25D, 0.05D);

        RegionData regions = RegionData.get(level);
        if (regions != null) regions.setDirty();

        if (!checkBunkerCompletion(level, regionX, regionZ, subX, subZ, progress, null)) {
            ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        }
        return true;
    }

    @Override
    public boolean onBlockBroken(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            BlockPos pos,
            BlockState state,
            ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted()) return false;

        BunkerSiteData data = bunkerSiteMap.get(progress.missionInstanceId());
        boolean removedFromData = data != null && data.remainingStorageTargets.remove(pos);
        boolean removedFromTracked = progress.trackedBlockPositions().remove(pos);

        if (removedFromData || removedFromTracked) {
            level.playSound(null, pos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 0.9F, 0.95F);
            level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 8, 0.25D, 0.25D, 0.25D, 0.03D);

            if (data != null) {
                progress.setSecondaryCurrentProgress(
                        Math.min(progress.secondaryTargetProgress(), data.totalStorageTargets - data.remainingStorageTargets.size()));
            } else if (progress.secondaryCurrentProgress() < progress.secondaryTargetProgress()) {
                progress.incrementSecondaryProgress();
            }

            RegionData regions = RegionData.get(level);
            if (regions != null) regions.setDirty();

            if (!checkBunkerCompletion(level, regionX, regionZ, subX, subZ, progress, player)) {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
            }
            return true;
        }
        return false;
    }

    @Override
    public void onCleanup(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress
    ) {
        BunkerSiteData data = bunkerSiteMap.remove(progress.missionInstanceId());
        if (!progress.isCompleted()) {
            Iterable<BlockPos> chestCandidates = (data != null && !data.chestPositions.isEmpty())
                    ? data.chestPositions
                    : progress.structureBlockPositions();
            for (BlockPos pos : chestCandidates) {
                if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                    chest.setLootTable(null, 0L);
                    chest.clearContent();
                }
            }
        }
        ActiveCampaignMissionManager.disperseTrackedEntitiesOnCleanup(level, progress);
        if (!progress.isCompleted()) {
            progress.setPhaseIndex(0);
        }
    }
}
