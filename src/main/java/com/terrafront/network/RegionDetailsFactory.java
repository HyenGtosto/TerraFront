package com.terrafront.network;

import com.terrafront.Terrafront;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.map.MapViewType;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.MissionProfile;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.army.ClusterArmy;
import com.terrafront.region.terrain.BiomeElevation;
import com.terrafront.region.terrain.TerrainClassifier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.UUID;

/**
 * Single authoritative builder for {@link RegionDetailsPayload}, shared by
 * region detail queries and post-cancellation state refreshes.
 */
public final class RegionDetailsFactory {

    private RegionDetailsFactory() {
    }

    public static RegionDetailsPayload build(ServerPlayer player, int regionX, int regionZ, int subX, int subZ, MapViewType viewType) {
        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);
        boolean isVisited = !viewType.hasFogOfWar() || regions.isRegionVisitedForPlayer(level, player.getUUID(), regionX, regionZ);
        if (!isVisited) {
            return RegionDetailsPayload.unvisited(regionX, regionZ, subX, subZ);
        }

        RegionData.Region region = regions.regionAt(regionX, regionZ);
        float effectiveResistance = regions.calculateEffectiveResistance(regionX, regionZ);
        float effectiveStability = regions.calculateEffectiveStability(regionX, regionZ);

        long remainingTicks = 0L;
        RegionData.SiegeCampaign siege = regions.getActiveSieges().get(ChunkPos.asLong(regionX, regionZ));
        if (siege != null) {
            long elapsed = level.getGameTime() - siege.startTick();
            remainingTicks = Math.max(0L, siege.durationTicks() - elapsed);
        }

        PlayerFactionData factionData = PlayerFactionData.get(level);
        PlayerFaction pf = factionData.getFactionByPlayer(player.getUUID());
        UUID pfId = (pf != null) ? pf.getId() : null;

        boolean playerInFactionRegion = (pfId != null)
                && regions.isPlayerInUnlostFactionSubRegion(player.blockPosition(), pfId);

        int dominoThreshold = regions.calculateDominoThreshold(regionX, regionZ);
        int reachableMask = regions.computeReachableMask(regionX, regionZ, pfId);
        int conqueredMask = regions.computeConqueredMask(regionX, regionZ, pfId);
        boolean regionReachable = regions.isRegionReachable(regionX, regionZ, pfId);

        int existingSiegeMask = 0;
        int lostMask = 0;
        if (siege != null) {
            if (siege.attacker() == Faction.HUMANITY) {
                existingSiegeMask = siege.activeSubRegionsMask() & ~conqueredMask;
            } else {
                lostMask = siege.lostSubRegionsMask() & 0xF;
                existingSiegeMask = ActiveCampaignMissionManager.getActiveSubRegionsMask(regionX, regionZ)
                        & ~(conqueredMask | lostMask);
            }
        }

        int attackerFactionId = (siege != null) ? siege.attacker().id() : Faction.UNCLAIMED.id();

        boolean isAwaitingReinf = regions.hasActiveReinforcement(regionX, regionZ);
        long reinfRemainingTicks = 0L;
        boolean isEncircled = regions.isEncircled(regionX, regionZ, region.owner());
        if (isAwaitingReinf) {
            RegionData.ReinforcementState rs = regions.getReinforcement(regionX, regionZ);
            if (rs != null) {
                long elapsed = level.getGameTime() - rs.startTick();
                reinfRemainingTicks = Math.max(0L, rs.durationTicks() - elapsed);
            }
        }

        long missionSeed = regions.calculateMissionSeed(region.x(), region.z());
        BlockPos baseAnchor = region.baseAnchor();

        String playerFactionName = "";
        if (region.playerFactionId() != null) {
            PlayerFaction ownerPf = factionData.getFactionById(region.playerFactionId());
            if (ownerPf != null) {
                playerFactionName = ownerPf.getName();
            }
        } else if (siege != null && siege.defenderPlayerFactionId() != null) {
            PlayerFaction defPf = factionData.getFactionById(siege.defenderPlayerFactionId());
            if (defPf != null) {
                playerFactionName = defPf.getName();
            }
        }

        String attackerFactionName = "";
        boolean isFieldBattle = false;
        float attackerProgress = 0.0F;
        float defenderProgress = 0.0F;
        if (siege != null) {
            if (siege.attackerPlayerFactionId() != null) {
                PlayerFaction apf = factionData.getFactionById(siege.attackerPlayerFactionId());
                if (apf != null) {
                    attackerFactionName = apf.getName();
                }
            }
            isFieldBattle = siege.isFieldBattle();
            attackerProgress = siege.attackerProgress();
            defenderProgress = siege.defenderProgress();
        }

        String terrainName = TerrainClassifier.getRegionTerrainName(level, region.x(), region.z());
        int subTerrainsPacked = 0;
        int subElevationsPacked = 0;
        TerrainClassifier.SubRegionMissionProfile[] subProfiles = new TerrainClassifier.SubRegionMissionProfile[4];
        for (int i = 0; i < 4; i++) {
            int sx = i % 2;
            int sz = i / 2;
            TerrainClassifier.SubRegionMissionProfile subProfile =
                    TerrainClassifier.getSubRegionMissionProfile(level, region.x(), region.z(), sx, sz);
            subProfiles[i] = subProfile;
            int tOrd = subProfile.primary().ordinal();
            subTerrainsPacked |= ((tOrd & 0xF) << (i * 4));

            int elev = BiomeElevation.getSubRegionElevation(level, region.x(), region.z(), sx, sz);
            subElevationsPacked |= ((Math.clamp(elev, 0, 255) & 0xFF) << (i * 8));
        }
        long subMissionProfilesPacked = TerrainClassifier.packSubRegionMissionProfiles(subProfiles);

        Terrafront.LOGGER.debug("Sending details for sub-region ({}, {}, sub: {}, {})", region.x(), region.z(), subX, subZ);
        ClusterArmy stationedArmy = regions.getArmyAt(region.x(), region.z());
        boolean hasArmy = (stationedArmy != null && stationedArmy.faction() == region.owner());
        int armyOrdinal = hasArmy ? stationedArmy.ordinalIndex() : 0;
        int armyEpithet = hasArmy ? stationedArmy.epithetIndex() : 0;
        boolean readyToCollapse = pfId != null
                && siege != null
                && siege.attacker() == Faction.HUMANITY
                && (siege.attackerPlayerFactionId() == null || pfId.equals(siege.attackerPlayerFactionId()))
                && regions.canCollapseRegion(region.x(), region.z());

        int claimStageId = region.claimStage().id();
        boolean claimCoreInstalled = region.claimCoreInstalled();
        float claimActivity = region.claimActivity();
        long decayRemainingTicks = 0L;
        int spawnSuppressionPercent = 0;
        if (region.owner() == Faction.UNCLAIMED && pfId != null) {
            claimActivity = regions.getUnclaimedActivityForFaction(region.x(), region.z(), pfId);
        } else if (region.owner() == Faction.HUMANITY) {
            if (region.claimStage() == com.terrafront.claim.ClaimStage.SEMI_OWNED
                    && !claimCoreInstalled
                    && siege == null) {
                long elapsedSinceVisit = Math.max(0L, level.getGameTime() - region.lastFactionVisitTick());
                decayRemainingTicks = Math.max(0L, com.terrafront.claim.PlayerClaimManager.effectiveDecayTicks() - elapsedSinceVisit);
            } else if (region.claimStage() == com.terrafront.claim.ClaimStage.FULL_CLAIM) {
                spawnSuppressionPercent = Math.round(
                        com.terrafront.claim.NaturalSpawnSuppressionHandler.calculateSuppressionChance(effectiveResistance) * 100.0F);
            }
        }

        return new RegionDetailsPayload(
                new RegionDetailsPayload.RegionIdentity(
                        region.x(), region.z(), subX, subZ,
                        region.owner().id(), effectiveStability, effectiveResistance,
                        region.baseTier().id(), true, baseAnchor, missionSeed,
                        MissionProfile.calculateBaseSeed(regions.getWorldSeed(), region.x(), region.z(), baseAnchor),
                        playerFactionName, playerInFactionRegion),
                new RegionDetailsPayload.SiegeStatus(
                        (siege != null), remainingTicks, dominoThreshold, reachableMask, regionReachable,
                        existingSiegeMask, conqueredMask, lostMask, attackerFactionId, attackerFactionName,
                        isAwaitingReinf, reinfRemainingTicks, isEncircled, readyToCollapse),
                new RegionDetailsPayload.FieldBattleStatus(isFieldBattle, attackerProgress, defenderProgress),
                new RegionDetailsPayload.ArmyInfo(hasArmy, armyOrdinal, armyEpithet),
                new RegionDetailsPayload.TerrainInfo(terrainName, subTerrainsPacked, subElevationsPacked, subMissionProfilesPacked),
                new RegionDetailsPayload.ClaimInfo(claimStageId, claimCoreInstalled, claimActivity, decayRemainingTicks, spawnSuppressionPercent)
        );
    }
}
