package com.terrafront.claim;

import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.SubRegionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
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
        }
    }

    private static void handleClaimCorePlaced(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player) {
                com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.overworld_only");
            }
            return;
        }

        UUID playerFactionId = null;
        if (event.getEntity() instanceof ServerPlayer player) {
            PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
            if (pf == null) {
                event.setCanceled(true);
                com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.claim.must_be_in_faction");
                return;
            }
            playerFactionId = pf.getId();
        } else {
            event.setCanceled(true);
            return;
        }

        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(event.getPos());
        regions.claim(level, region.x(), region.z(), Faction.HUMANITY, 20.0F, 20.0F, BaseTier.BASE_TIER_0, playerFactionId);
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
            net.minecraft.world.level.block.Block blockType,
            String keyPrefix
    ) {
        if (level.dimension() != Level.OVERWORLD) {
            cancelFortificationPlacement(event, level);
            if (event.getEntity() instanceof ServerPlayer player) {
                com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".overworld_only");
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
            com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".must_be_in_faction");
            return;
        }

        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(event.getPos());

        if (region.owner() != Faction.HUMANITY || region.playerFactionId() == null || !region.playerFactionId().equals(pf.getId())) {
            cancelFortificationPlacement(event, level);
            com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".not_own_faction_territory");
            return;
        }

        int regionCount = PlayerConstructionTracker.getInstance().getBuildingCountInRegion(level, region.x(), region.z(), blockType);
        if (regionCount > 3) {
            cancelFortificationPlacement(event, level);
            com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront." + keyPrefix + ".region_limit_reached");
            return;
        }

        SubRegionPos subPos = SubRegionPos.fromChunk(event.getPos().getX() >> 4, event.getPos().getZ() >> 4);
        int subRegionMortars = PlayerConstructionTracker.getInstance().getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), TerrafrontBlocks.FRIENDLY_MORTAR.get());
        int subRegionBallistas = PlayerConstructionTracker.getInstance().getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), TerrafrontBlocks.FRIENDLY_BALLISTA.get());
        if ((subRegionMortars + subRegionBallistas) > 2) {
            cancelFortificationPlacement(event, level);
            com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.fortification.subregion_combination_limit_reached");
        }
    }

    private static void cancelFortificationPlacement(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        event.setCanceled(true);
        // Roll back tracker entry if setPlacedBy already registered it before the event dispatched
        PlayerConstructionTracker.getInstance().onBlockBroken(level, event.getPos(), event.getPlacedBlock());
    }
}
