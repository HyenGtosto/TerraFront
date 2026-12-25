package com.terrafront.mission.base;

import com.terrafront.block.SalvageMachineryBlock;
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
import com.terrafront.region.base.garrison.BaseGarrisonData;
import com.terrafront.region.base.garrison.BaseGarrisonManager;
import com.terrafront.region.base.garrison.BaseGarrisonState;
import com.terrafront.region.base.garrison.GarrisonSlot;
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
import net.minecraft.world.entity.Entity;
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
 * Objective handler for {@link MissionType#BASE_DESTROY_INTEL}.
 *
 * Dual concurrent objectives inside the Pillager HQ Intelligence Center:
 * 1) Eliminate all 28 Intelligence Center &amp; Radar Station defenders (ranged specialists,
 *    stair-covering Ironclads, roof sentries, and radar bunker guards).
 * 2) Destroy 50% of the radar tower atop the secondary building (local X=26..34, Y=7..27, Z=13..25).
 * On victory, disarms the Intelligence Center's War Desks and disperses any remaining wing slots.
 */
public final class HQIntelligenceCenterMissionHandler implements MissionObjectiveHandler {

    private static final HQIntelligenceCenterMissionHandler INSTANCE = new HQIntelligenceCenterMissionHandler();
    public static final double RADAR_DESTRUCTION_RATIO = 0.50D;

    private HQIntelligenceCenterMissionHandler() {
    }

    public static HQIntelligenceCenterMissionHandler getInstance() {
        return INSTANCE;
    }

    public static boolean isLocalRadarTowerPos(int lx, int ly, int lz) {
        return lx >= 26 && lx <= 34 && ly >= 7 && ly <= 27 && lz >= 13 && lz <= 25;
    }

    public static int computeRadarTargetCount(int totalRadarBlocks) {
        if (totalRadarBlocks <= 0) {
            return 1;
        }
        return Math.max(1, (int) Math.ceil(totalRadarBlocks * RADAR_DESTRUCTION_RATIO));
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
            initIntelCenterMission(level, regionX, regionZ, subX, subZ, progress);
            return;
        }

        if (level.getGameTime() % 10L != 0L) {
            return;
        }

        boolean changed = syncGarrisonKills(level, regionX, regionZ, progress);

        List<BlockPos> destroyed = new ArrayList<>();
        for (BlockPos pos : progress.trackedBlockPositions()) {
            if (!level.hasChunkAt(pos)) {
                continue;
            }
            BlockState bs = level.getBlockState(pos);
            if (bs.isAir() || bs.is(Blocks.FIRE) || bs.is(Blocks.SOUL_FIRE)) {
                destroyed.add(pos);
            }
        }
        if (!destroyed.isEmpty()) {
            progress.trackedBlockPositions().removeAll(destroyed);
            progress.addSecondaryProgress(destroyed.size());
            changed = true;
        }

        if (changed) {
            markDirty(level);
            if (!checkCompletion(level, regionX, regionZ, subX, subZ, progress)) {
                ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
            }
        }
    }

    private void initIntelCenterMission(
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
                level, anchor, MissionType.BASE_DESTROY_INTEL);

        progress.trackedEntityUuids().clear();
        progress.trackedBlockPositions().clear();

        // Rearm War Desks and collect radar tower target blocks from the rotated template
        Boolean isSlotA = HQLayoutGeometry.resolveWingIsSlotA(level, anchor, MissionType.BASE_DESTROY_INTEL);
        if (isSlotA != null) {
            Rotation wingRot = HQLayoutGeometry.getWingRotation(anchor, isSlotA, MissionType.BASE_DESTROY_INTEL);
            BlockPos wingOrigin = HQLayoutGeometry.getWingOrigin(anchor, isSlotA, MissionType.BASE_DESTROY_INTEL);
            scanIntelTemplate(level, wingOrigin, wingRot, progress, true);
        }

        // Prepare & enlist ONLY WING_INTEL_* into progress.trackedEntityUuids()
        BaseGarrisonManager.prepareAndEnlistMissionGarrison(
                level, regionX, regionZ, subX, subZ, anchor, instanceId, progress);

        progress.setTargetProgress(Math.max(1, progress.trackedEntityUuids().size()));
        progress.setCurrentProgress(0);
        progress.setSecondaryTargetProgress(computeRadarTargetCount(progress.trackedBlockPositions().size()));
        progress.setSecondaryCurrentProgress(0);
        progress.setPhaseIndex(1);

        markDirty(level);
        ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
    }

    private void scanIntelTemplate(
            ServerLevel level,
            BlockPos wingOrigin,
            Rotation wingRot,
            ActiveSubRegionProgress progress,
            boolean rearmDesks
    ) {
        Optional<StructureTemplate> tplOpt = level.getStructureManager().get(HQLayoutGeometry.TEMPLATE_INTEL);
        if (tplOpt.isEmpty()) {
            return;
        }
        CompoundTag tag = tplOpt.get().save(new CompoundTag());
        ListTag paletteTag = HQSupplyDepotMissionHandler.resolvePaletteTag(tag);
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
            int lx = posTag.getInt(0);
            int ly = posTag.getInt(1);
            int lz = posTag.getInt(2);
            int stateIdx = b.getInt("state");
            if (stateIdx < 0 || stateIdx >= palette.size()) {
                continue;
            }
            BlockState expected = palette.get(stateIdx);
            if (expected.isAir()) {
                continue;
            }
            if (rearmDesks && expected.is(TerrafrontBlocks.COMMANDER_WAR_DESK.get())) {
                BlockPos deskPos = HQLayoutGeometry.transformLocalToWorld(wingOrigin, wingRot, new BlockPos(lx, ly, lz));
                if (level.hasChunkAt(deskPos)) {
                    SalvageMachineryBlock.rearm(level, deskPos);
                }
            }
            if (progress != null && isLocalRadarTowerPos(lx, ly, lz)) {
                BlockPos worldPos = HQLayoutGeometry.transformLocalToWorld(wingOrigin, wingRot, new BlockPos(lx, ly, lz));
                if (level.hasChunkAt(worldPos) && !level.getBlockState(worldPos).isAir()) {
                    progress.trackedBlockPositions().add(worldPos.immutable());
                }
            }
        }
    }

    private void disarmWarDesks(ServerLevel level, BlockPos anchor) {
        if (level == null || anchor == null) {
            return;
        }
        Boolean isSlotA = HQLayoutGeometry.resolveWingIsSlotA(level, anchor, MissionType.BASE_DESTROY_INTEL);
        if (isSlotA == null) {
            return;
        }
        Rotation wingRot = HQLayoutGeometry.getWingRotation(anchor, isSlotA, MissionType.BASE_DESTROY_INTEL);
        BlockPos wingOrigin = HQLayoutGeometry.getWingOrigin(anchor, isSlotA, MissionType.BASE_DESTROY_INTEL);
        Optional<StructureTemplate> tplOpt = level.getStructureManager().get(HQLayoutGeometry.TEMPLATE_INTEL);
        if (tplOpt.isEmpty()) {
            return;
        }
        CompoundTag tag = tplOpt.get().save(new CompoundTag());
        ListTag paletteTag = HQSupplyDepotMissionHandler.resolvePaletteTag(tag);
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
            int stateIdx = b.getInt("state");
            if (stateIdx < 0 || stateIdx >= palette.size()) {
                continue;
            }
            if (!palette.get(stateIdx).is(TerrafrontBlocks.COMMANDER_WAR_DESK.get())) {
                continue;
            }
            ListTag posTag = b.getList("pos", Tag.TAG_INT);
            BlockPos deskPos = HQLayoutGeometry.transformLocalToWorld(
                    wingOrigin, wingRot, new BlockPos(posTag.getInt(0), posTag.getInt(1), posTag.getInt(2)));
            if (level.hasChunkAt(deskPos)) {
                SalvageMachineryBlock.disarm(level, deskPos);
            }
        }
    }

    private boolean syncGarrisonKills(ServerLevel level, int rx, int rz, ActiveSubRegionProgress progress) {
        if (progress.trackedEntityUuids().isEmpty()) {
            return false;
        }
        BaseGarrisonData gData = BaseGarrisonData.get(level);
        BaseGarrisonState gState = (gData != null) ? gData.getGarrison(rx, rz) : null;

        List<UUID> removed = new ArrayList<>();
        for (UUID uuid : progress.trackedEntityUuids()) {
            Entity entity = level.getEntity(uuid);
            if (entity != null && !entity.isAlive()) {
                removed.add(uuid);
                continue;
            }
            if (entity == null && gState != null) {
                boolean slotStillHoldsUuid = false;
                for (GarrisonSlot slot : gState.getSlots()) {
                    if (slot.roleId().startsWith("WING_INTEL_") && uuid.equals(slot.getEntityUuid())) {
                        slotStillHoldsUuid = true;
                        break;
                    }
                }
                if (!slotStillHoldsUuid) {
                    removed.add(uuid);
                }
            }
        }
        if (removed.isEmpty()) {
            return false;
        }
        progress.trackedEntityUuids().removeAll(removed);
        int kills = Math.max(progress.currentProgress(), progress.targetProgress() - progress.trackedEntityUuids().size());
        progress.setCurrentProgress(Math.min(progress.targetProgress(), kills));
        return true;
    }

    @Override
    public boolean onEntityKilled(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ,
            ActiveSubRegionProgress progress, Faction mobFaction, String mobRoleName, Mob mob
    ) {
        if (progress == null || progress.isCompleted() || mob == null) {
            return false;
        }
        if (!progress.trackedEntityUuids().remove(mob.getUUID())) {
            return false;
        }
        int kills = Math.max(progress.currentProgress() + 1, progress.targetProgress() - progress.trackedEntityUuids().size());
        progress.setCurrentProgress(Math.min(progress.targetProgress(), kills));
        markDirty(level);

        if (!checkCompletion(level, regionX, regionZ, subX, subZ, progress)) {
            ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        }
        return true;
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
        progress.addSecondaryProgress(1);
        markDirty(level);

        if (!checkCompletion(level, regionX, regionZ, subX, subZ, progress)) {
            ActiveCampaignMissionManager.broadcastHudUpdate(level, regionX, regionZ, subX, subZ, progress);
        }
        return true;
    }

    private boolean checkCompletion(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ, ActiveSubRegionProgress progress
    ) {
        boolean garrisonCleared = progress.currentProgress() >= progress.targetProgress();
        boolean radarDestroyed = progress.secondaryCurrentProgress() >= progress.secondaryTargetProgress()
                || progress.trackedBlockPositions().isEmpty();
        if (!garrisonCleared || !radarDestroyed) {
            return false;
        }
        BlockPos anchor = progress.missionSiteAnchor();
        disarmWarDesks(level, anchor);
        if (anchor != null) {
            level.playSound(null, anchor, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, anchor.getX() + 0.5D, anchor.getY() + 2.0D, anchor.getZ() + 0.5D, 40, 1.0D, 1.0D, 1.0D, 0.1D);
        }
        ActiveCampaignMissionManager.notifyAttackingPlayersChat(
                level, regionX, regionZ, "chat.terrafront.mission.hq_intelligence_center_neutralized");
        ActiveCampaignMissionManager.completeMission(level, regionX, regionZ, subX, subZ, progress);
        return true;
    }

    @Override
    public void onCleanup(
            ServerLevel level, int regionX, int regionZ, int subX, int subZ, ActiveSubRegionProgress progress
    ) {
        if (progress == null) {
            return;
        }
        if (progress.isCompleted()) {
            disarmWarDesks(level, progress.missionSiteAnchor());
            BaseGarrisonManager.disperseWingSlotsOnVictory(level, regionX, regionZ, "WING_INTEL_");
        } else {
            if (progress.missionSiteAnchor() != null) {
                com.terrafront.loot.HQLootManager.clearWingAndShellHalf(
                        level, progress.missionSiteAnchor(), MissionType.BASE_DESTROY_INTEL);
            }
            progress.trackedEntityUuids().clear();
        }
    }

    private static void markDirty(ServerLevel level) {
        RegionData regions = RegionData.get(level);
        if (regions != null) {
            regions.setDirty();
        }
    }
}
