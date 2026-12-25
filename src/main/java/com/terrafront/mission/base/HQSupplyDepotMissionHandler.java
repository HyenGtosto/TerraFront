package com.terrafront.mission.base;

import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.MissionObjectiveHandler;
import com.terrafront.mission.MissionType;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.base.BasePlacementManager;
import com.terrafront.region.base.HQLayoutGeometry;
import com.terrafront.region.base.PersistentBaseProtectionManager;
import com.terrafront.region.base.garrison.BaseGarrisonManager;
import com.terrafront.region.generator.ProceduralRegionGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Objective handler for {@link MissionType#BASE_DESTROY_SUPPLIES}.
 *
 * Tracks all supply-cargo blocks inside the Pillager HQ Supply Depot (barrels, chests, TNT,
 * hay bales, coal blocks, raw iron blocks, stripped spruce logs, and ammo racks) and requires
 * destroying 80% of them (via mining, TNT chain blasts, fire, or ordnance).
 */
public final class HQSupplyDepotMissionHandler implements MissionObjectiveHandler {

    private static final HQSupplyDepotMissionHandler INSTANCE = new HQSupplyDepotMissionHandler();
    public static final double DESTRUCTION_RATIO = 0.80D;

    private HQSupplyDepotMissionHandler() {
    }

    public static HQSupplyDepotMissionHandler getInstance() {
        return INSTANCE;
    }

    public static boolean isSupplyTargetBlock(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        return state.is(TerrafrontBlocks.AMMO_RACK.get())
                || state.is(Blocks.BARREL)
                || state.is(Blocks.CHEST)
                || state.is(Blocks.TNT)
                || state.is(Blocks.HAY_BLOCK)
                || state.is(Blocks.COAL_BLOCK)
                || state.is(Blocks.RAW_IRON_BLOCK)
                || state.is(Blocks.STRIPPED_SPRUCE_LOG);
    }

    public static int computeTargetCount(int totalSupplyBlocks) {
        if (totalSupplyBlocks <= 0) {
            return 1;
        }
        return Math.max(1, (int) Math.ceil(totalSupplyBlocks * DESTRUCTION_RATIO));
    }

    public static int computeDestructionPercent(int destroyed, int remainingTracked) {
        int total = destroyed + Math.max(0, remainingTracked);
        if (total <= 0) {
            return 0;
        }
        return Math.min(100, (Math.max(0, destroyed) * 100) / total);
    }

    @Override
    public void onPlayerInSubregion(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress,
            ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted()) {
            return;
        }

        if (progress.phaseIndex() == 0) {
            initSupplyDepotMission(level, regionX, regionZ, subX, subZ, progress);
            return;
        }

        if (level.getGameTime() % 10L != 0L || progress.trackedBlockPositions().isEmpty()) {
            return;
        }

        List<BlockPos> destroyed = new ArrayList<>();
        for (BlockPos pos : progress.trackedBlockPositions()) {
            if (!level.hasChunkAt(pos)) {
                continue;
            }
            if (!isSupplyTargetBlock(level.getBlockState(pos))) {
                destroyed.add(pos);
            }
        }

        if (!destroyed.isEmpty()) {
            progress.trackedBlockPositions().removeAll(destroyed);
            progress.addProgress(destroyed.size());
            markDirty(level);

            if (progress.currentProgress() >= progress.targetProgress() || progress.trackedBlockPositions().isEmpty()) {
                finishVictory(level, regionX, regionZ, subX, subZ, progress);
            } else {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
            }
        }
    }

    private void initSupplyDepotMission(
            ServerLevel level,
            int regionX, int regionZ,
            int subX, int subZ,
            ActiveSubRegionProgress progress
    ) {
        RegionData regions = RegionData.get(level);
        if (regions != null && !regions.isBasePlaced(regionX, regionZ)) {
            BasePlacementManager.tryPlaceBase(level, regionX, regionZ, false);
        }

        RegionData.RegionState state = (regions != null) ? regions.getSavedRegionState(regionX, regionZ) : null;
        BlockPos anchor = (state != null) ? state.baseAnchor() : null;
        if (anchor == null) {
            anchor = ProceduralRegionGenerator.getInstance()
                    .findPhysicalBaseAnchor(level, level.getSeed(), regionX, regionZ, BaseTier.BASE_TIER_2)
                    .orElse(null);
        }
        if (anchor == null) {
            int cx = regionX * RegionData.REGION_SIZE_BLOCKS + subX * 64 + 32;
            int cz = regionZ * RegionData.REGION_SIZE_BLOCKS + subZ * 64 + 32;
            anchor = new BlockPos(cx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz), cz);
        }

        progress.setMissionSiteAnchor(anchor);
        progress.setTemporaryStructuresBuilt(true);
        UUID instanceId = progress.missionInstanceId();

        RegionData.RegionState regState = (state != null) ? state : new RegionData.RegionState(
                progress.targetFaction(), 100.0F, 100.0F, BaseTier.BASE_TIER_2, 0L, anchor, true);

        PersistentBaseProtectionManager.instantRepairBaseSubregion(level, regionX, regionZ, subX, subZ, anchor, regState);

        com.terrafront.loot.HQLootManager.populateWingAndShellHalf(
                level, anchor, MissionType.BASE_DESTROY_SUPPLIES);

        progress.trackedBlockPositions().clear();
        Boolean isSlotA = HQLayoutGeometry.resolveWingIsSlotA(level, anchor, MissionType.BASE_DESTROY_SUPPLIES);
        if (isSlotA != null) {
            Rotation wingRot = HQLayoutGeometry.getWingRotation(anchor, isSlotA, MissionType.BASE_DESTROY_SUPPLIES);
            BlockPos wingOrigin = HQLayoutGeometry.getWingOrigin(anchor, isSlotA, MissionType.BASE_DESTROY_SUPPLIES);
            collectSupplyTargets(level, wingOrigin, wingRot, anchor, isSlotA, progress);
        }

        int total = progress.trackedBlockPositions().size();
        progress.setTargetProgress(computeTargetCount(total));
        progress.setCurrentProgress(0);
        progress.setPhaseIndex(1);

        BaseGarrisonManager.prepareAndEnlistMissionGarrison(
                level, regionX, regionZ, subX, subZ, anchor, instanceId, progress);

        markDirty(level);
        ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
    }

    private void collectSupplyTargets(
            ServerLevel level,
            BlockPos wingOrigin,
            Rotation wingRot,
            BlockPos anchor,
            boolean isSlotA,
            ActiveSubRegionProgress progress
    ) {
        Optional<StructureTemplate> tplOpt = level.getStructureManager().get(HQLayoutGeometry.TEMPLATE_SUPPLY);
        if (tplOpt.isPresent()) {
            CompoundTag tag = tplOpt.get().save(new CompoundTag());
            ListTag paletteTag = resolvePaletteTag(tag);
            List<BlockState> palette = new ArrayList<>();
            if (paletteTag != null) {
                var lookup = level.holderLookup(Registries.BLOCK);
                for (int i = 0; i < paletteTag.size(); i++) {
                    palette.add(NbtUtils.readBlockState(lookup, paletteTag.getCompound(i)).rotate(wingRot));
                }
            }
            ListTag blocksTag = tag.getList("blocks", Tag.TAG_COMPOUND);
            for (int i = 0; i < blocksTag.size(); i++) {
                CompoundTag b = blocksTag.getCompound(i);
                ListTag posTag = b.getList("pos", Tag.TAG_INT);
                int ly = posTag.getInt(1);
                if (ly < 1) {
                    continue;
                }
                int stateIdx = b.getInt("state");
                if (stateIdx < 0 || stateIdx >= palette.size()) {
                    continue;
                }
                BlockState expected = palette.get(stateIdx);
                if (!isSupplyTargetBlock(expected)) {
                    continue;
                }
                BlockPos worldPos = HQLayoutGeometry.transformLocalToWorld(
                        wingOrigin, wingRot, new BlockPos(posTag.getInt(0), ly, posTag.getInt(2)));
                if (level.hasChunkAt(worldPos) && isSupplyTargetBlock(level.getBlockState(worldPos))) {
                    progress.trackedBlockPositions().add(worldPos.immutable());
                }
            }
            if (!progress.trackedBlockPositions().isEmpty()) {
                return;
            }
        }

        // Fallback: scan wing's world bounding box if template lookup was unavailable
        BlockPos boxMin = HQLayoutGeometry.getSlotBoxMin(
                HQLayoutGeometry.getShellBoxMin(anchor),
                HQLayoutGeometry.isEastWest(anchor),
                isSlotA,
                HQLayoutGeometry.SUPPLY_SIZE,
                wingRot);
        for (int x = boxMin.getX(); x < boxMin.getX() + 38; x++) {
            for (int z = boxMin.getZ(); z < boxMin.getZ() + 38; z++) {
                for (int y = anchor.getY() + 1; y < anchor.getY() + HQLayoutGeometry.SUPPLY_SIZE.getY(); y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.hasChunkAt(pos) && isSupplyTargetBlock(level.getBlockState(pos))) {
                        progress.trackedBlockPositions().add(pos.immutable());
                    }
                }
            }
        }
    }

    static ListTag resolvePaletteTag(CompoundTag tag) {
        if (tag.contains("palette", Tag.TAG_LIST)) {
            return tag.getList("palette", Tag.TAG_COMPOUND);
        }
        if (tag.contains("palettes", Tag.TAG_LIST)) {
            ListTag palettes = tag.getList("palettes", Tag.TAG_LIST);
            if (!palettes.isEmpty()) {
                return (ListTag) palettes.get(0);
            }
        }
        return null;
    }

    @Override
    public boolean onEntityKilled(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ,
            ActiveSubRegionProgress progress, Faction mobFaction, String mobRoleName, Mob mob
    ) {
        return false;
    }

    @Override
    public boolean onBlockBroken(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ,
            ActiveSubRegionProgress progress, BlockPos pos, BlockState state, ServerPlayer player
    ) {
        if (progress == null || progress.isCompleted() || pos == null) {
            return false;
        }
        if (!progress.trackedBlockPositions().remove(pos)) {
            return false;
        }
        progress.addProgress(1);
        markDirty(level);

        if (progress.currentProgress() >= progress.targetProgress() || progress.trackedBlockPositions().isEmpty()) {
            finishVictory(level, regionX, regionZ, subX, subZ, progress);
        } else {
            ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        }
        return true;
    }

    private void finishVictory(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ, ActiveSubRegionProgress progress
    ) {
        BlockPos anchor = progress.missionSiteAnchor();
        if (anchor != null) {
            level.playSound(null, anchor, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, anchor.getX() + 0.5D, anchor.getY() + 2.0D, anchor.getZ() + 0.5D, 40, 1.0D, 1.0D, 1.0D, 0.1D);
        }
        ActiveCampaignMissionManager.notifyAttackingPlayersChat(
                level, regionX, regionZ, "chat.terrafront.mission.hq_supply_depot_destroyed");
        ActiveCampaignMissionManager.completeMission(level, regionX, regionZ, subX, subZ, progress);
    }

    @Override
    public void onCleanup(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ, ActiveSubRegionProgress progress
    ) {
        if (progress != null && progress.isCompleted()) {
            BaseGarrisonManager.disperseWingSlotsOnVictory(level, regionX, regionZ, "WING_SUPPLY_");
        } else if (progress != null && progress.missionSiteAnchor() != null) {
            com.terrafront.loot.HQLootManager.clearWingAndShellHalf(
                    level, progress.missionSiteAnchor(), MissionType.BASE_DESTROY_SUPPLIES);
        }
    }

    private static void markDirty(ServerLevel level) {
        RegionData regions = RegionData.get(level);
        if (regions != null) {
            regions.setDirty();
        }
    }
}
