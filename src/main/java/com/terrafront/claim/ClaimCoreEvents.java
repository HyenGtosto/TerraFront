package com.terrafront.claim;

import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import com.terrafront.util.TerrafrontMessages;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.UUID;

public final class ClaimCoreEvents {
    private ClaimCoreEvents() {
    }

    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        if (event.getPlacedBlock().is(TerrafrontBlocks.CLAIM_CORE.get())) {
            handleClaimCorePlaced(event, level);
        } else if (event.getPlacedBlock().is(TerrafrontBlocks.FRIENDLY_MORTAR.get())) {
            handleFriendlyMortarPlaced(event, level);
        } else if (event.getPlacedBlock().is(TerrafrontBlocks.FRIENDLY_BALLISTA.get())) {
            handleFriendlyBallistaPlaced(event, level);
        } else if (event.getPlacedBlock().getBlock() instanceof com.terrafront.block.BuildingCoreBlock coreBlock) {
            handleBuildingCorePlaced(event, level, coreBlock, coreBlock.getCoreType());
        }
    }

    private static void handleBuildingCorePlaced(
            BlockEvent.EntityPlaceEvent event,
            ServerLevel level,
            Block coreBlock,
            com.terrafront.block.BuildingCoreType type
    ) {
        if (level.dimension() != Level.OVERWORLD) {
            cancelFortificationPlacement(event, level);
            if (event.getEntity() instanceof ServerPlayer player) {
                TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.overworld_only");
            }
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            cancelFortificationPlacement(event, level);
            return;
        }

        PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (pf == null) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.must_be_in_faction");
            return;
        }

        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(event.getPos());
        if (region.owner() != Faction.HUMANITY || region.playerFactionId() == null
                || !region.playerFactionId().equals(pf.getId())) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.not_own_faction_territory");
            return;
        }

        if (region.claimStage() != ClaimStage.FULL_CLAIM) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.full_claim_required");
            return;
        }

        int regCount = PlayerConstructionTracker.getInstance()
                .getBuildingCountInRegion(level, region.x(), region.z(), coreBlock);
        if (regCount > type.regionCap()) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.region_limit_reached", type.regionCap());
            return;
        }

        SubRegionPos subPos = SubRegionPos.fromChunk(event.getPos().getX() >> 4, event.getPos().getZ() >> 4);
        int subCount = PlayerConstructionTracker.getInstance()
                .getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), coreBlock);
        if (subCount > type.subRegionCap()) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.subregion_limit_reached", type.subRegionCap());
        }
    }

    private static void handleClaimCorePlaced(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) {
            cancelPlacementAndSyncInventory(event);
            if (event.getEntity() instanceof ServerPlayer player) {
                TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.overworld_only");
            }
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            cancelPlacementAndSyncInventory(event);
            return;
        }

        PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (pf == null) {
            cancelPlacementAndSyncInventory(event);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.must_be_in_faction");
            return;
        }
        UUID playerFactionId = pf.getId();

        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(event.getPos());

        if (regions.getSiege(region.x(), region.z()) != null) {
            cancelPlacementAndSyncInventory(event);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.under_siege");
            return;
        }

        if (region.owner().isAI()) {
            cancelPlacementAndSyncInventory(event);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.enemy_territory");
            return;
        }

        if (region.owner() == Faction.HUMANITY) {
            if (region.playerFactionId() == null || !region.playerFactionId().equals(playerFactionId)) {
                cancelPlacementAndSyncInventory(event);
                TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.other_faction_territory");
                return;
            }
            if (region.claimCoreInstalled()) {
                cancelPlacementAndSyncInventory(event);
                TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.core_already_installed");
                return;
            }
        }

        ClaimStage resultingStage = regions.installClaimCore(level, region.x(), region.z(), playerFactionId);
        level.playSound(null, event.getPos(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.0F);
        if (resultingStage == ClaimStage.FULL_CLAIM) {
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.core_installed_full");
        } else {
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.core_installed_semi");
        }
    }

    private static void handleFriendlyMortarPlaced(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        handleHeavyFortificationPlaced(event, level, TerrafrontBlocks.FRIENDLY_MORTAR.get(), "mortar");
    }

    private static void handleFriendlyBallistaPlaced(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        handleHeavyFortificationPlaced(event, level, TerrafrontBlocks.FRIENDLY_BALLISTA.get(), "ballista");
    }

    private static void handleHeavyFortificationPlaced(
            BlockEvent.EntityPlaceEvent event,
            ServerLevel level,
            Block blockType,
            String keyPrefix
    ) {
        if (level.dimension() != Level.OVERWORLD) {
            cancelFortificationPlacement(event, level);
            if (event.getEntity() instanceof ServerPlayer player) {
                TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".overworld_only");
            }
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            cancelFortificationPlacement(event, level);
            return;
        }

        PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (pf == null) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".must_be_in_faction");
            return;
        }

        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(event.getPos());

        if (region.owner() != Faction.HUMANITY || region.playerFactionId() == null || !region.playerFactionId().equals(pf.getId())) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".not_own_faction_territory");
            return;
        }

        if (region.claimStage() != ClaimStage.FULL_CLAIM) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".full_claim_required");
            return;
        }

        int regionCount = PlayerConstructionTracker.getInstance().getBuildingCountInRegion(level, region.x(), region.z(), blockType);
        if (regionCount > 3) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".region_limit_reached");
            return;
        }

        SubRegionPos subPos = SubRegionPos.fromChunk(event.getPos().getX() >> 4, event.getPos().getZ() >> 4);
        int subRegionMortars = PlayerConstructionTracker.getInstance().getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), TerrafrontBlocks.FRIENDLY_MORTAR.get());
        int subRegionBallistas = PlayerConstructionTracker.getInstance().getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), TerrafrontBlocks.FRIENDLY_BALLISTA.get());
        if ((subRegionMortars + subRegionBallistas) > 2) {
            cancelFortificationPlacement(event, level);
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.fortification.subregion_combination_limit_reached");
        }
    }

    private static void cancelFortificationPlacement(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        cancelPlacementAndSyncInventory(event);
        // Roll back tracker entry if setPlacedBy already registered it before the event dispatched
        PlayerConstructionTracker.getInstance().onBlockBroken(level, event.getPos(), event.getPlacedBlock());
    }

    private static void cancelPlacementAndSyncInventory(BlockEvent.EntityPlaceEvent event) {
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer player) {
            player.inventoryMenu.sendAllDataToRemote();
            if (player.containerMenu != player.inventoryMenu) {
                player.containerMenu.sendAllDataToRemote();
            }
        }
    }
}
