package com.warfront.claim;

import com.warfront.block.WarfrontBlocks;
import com.warfront.faction.PlayerFaction;
import com.warfront.faction.PlayerFactionData;
import com.warfront.region.BaseTier;
import com.warfront.region.Faction;
import com.warfront.region.RegionData;
import com.warfront.region.SubRegionPos;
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

        if (event.getPlacedBlock().is(WarfrontBlocks.CLAIM_CORE.get())) {
            handleClaimCorePlaced(event, level);
        } else if (event.getPlacedBlock().is(WarfrontBlocks.FRIENDLY_MORTAR.get())) {
            handleFriendlyMortarPlaced(event, level);
        } else if (event.getPlacedBlock().is(WarfrontBlocks.FRIENDLY_BALLISTA.get())) {
            handleFriendlyBallistaPlaced(event, level);
        }
    }

    private static void handleClaimCorePlaced(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player) {
                com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront.claim.overworld_only");
            }
            return;
        }

        UUID playerFactionId = null;
        if (event.getEntity() instanceof ServerPlayer player) {
            PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
            if (pf == null) {
                event.setCanceled(true);
                com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront.claim.must_be_in_faction");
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
        handleHeavyFortificationPlaced(event, level, WarfrontBlocks.FRIENDLY_MORTAR.get(), "mortar");
    }

    private static void handleFriendlyBallistaPlaced(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        handleHeavyFortificationPlaced(event, level, WarfrontBlocks.FRIENDLY_BALLISTA.get(), "ballista");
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
                com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront." + keyPrefix + ".overworld_only");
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
            com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront." + keyPrefix + ".must_be_in_faction");
            return;
        }

        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(event.getPos());

        if (region.owner() != Faction.HUMANITY || region.playerFactionId() == null || !region.playerFactionId().equals(pf.getId())) {
            cancelFortificationPlacement(event, level);
            com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront." + keyPrefix + ".not_own_faction_territory");
            return;
        }

        int regionCount = PlayerConstructionTracker.getInstance().getBuildingCountInRegion(level, region.x(), region.z(), blockType);
        if (regionCount > 3) {
            cancelFortificationPlacement(event, level);
            com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront." + keyPrefix + ".region_limit_reached");
            return;
        }

        SubRegionPos subPos = SubRegionPos.fromChunk(event.getPos().getX() >> 4, event.getPos().getZ() >> 4);
        int subRegionMortars = PlayerConstructionTracker.getInstance().getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), WarfrontBlocks.FRIENDLY_MORTAR.get());
        int subRegionBallistas = PlayerConstructionTracker.getInstance().getBuildingCountInSubRegion(level, region.x(), region.z(), subPos.subX(), subPos.subZ(), WarfrontBlocks.FRIENDLY_BALLISTA.get());
        if ((subRegionMortars + subRegionBallistas) > 2) {
            cancelFortificationPlacement(event, level);
            com.warfront.util.WarfrontMessages.sendActionBar(player, "actionbar.warfront.fortification.subregion_combination_limit_reached");
        }
    }

    private static void cancelFortificationPlacement(BlockEvent.EntityPlaceEvent event, ServerLevel level) {
        event.setCanceled(true);
        // Roll back tracker entry if setPlacedBy already registered it before the event dispatched
        PlayerConstructionTracker.getInstance().onBlockBroken(level, event.getPos(), event.getPlacedBlock());
    }
}
