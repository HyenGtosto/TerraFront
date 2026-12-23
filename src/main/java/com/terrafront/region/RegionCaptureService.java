package com.terrafront.region;

import com.terrafront.Terrafront;
import com.terrafront.claim.ClaimActivityBreakdown;
import com.terrafront.claim.ClaimStage;
import com.terrafront.claim.PlayerClaimManager;
import com.terrafront.claim.PlayerConstructionTracker;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.FieldBattleManager;
import com.terrafront.network.RequestRegionMapPayload;
import com.terrafront.region.RegionData.Region;
import com.terrafront.region.RegionData.RegionState;
import com.terrafront.region.RegionData.SiegeCampaign;
import com.terrafront.region.RegionData.SourcePos;
import com.terrafront.region.RegionData.SubRegionState;
import com.terrafront.region.army.ClusterArmy;
import com.terrafront.region.army.ClusterArmyManager;
import com.terrafront.region.base.PersistentBaseProtectionManager;
import com.terrafront.region.base.garrison.BaseGarrisonManager;
import com.terrafront.region.generator.ProceduralRegionGenerator;
import com.terrafront.region.strength.RegionalStrengthCalculator;
import com.terrafront.spawn.SubregionPatrolManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Coordinates all stateful ownership transitions, sieges, subregion captures, region collapse,
 * outpost-to-HQ promotions, cluster overrides, gambits, and active vector re-evaluations.
 */
final class RegionCaptureService {
    private RegionCaptureService() {}

    static void setSiege(RegionData data, int regionX, int regionZ, int subX, int subZ, boolean underSiege) {
        long key = RegionData.subRegionKey(regionX, regionZ, subX, subZ);
        SubRegionState current = data.subRegionAt(regionX, regionZ, subX, subZ);
        data.subRegionMap().put(key, new SubRegionState(current.owner(), current.stability(), underSiege, current.clusterId(), current.playerFactionId()));
        data.setDirty();
    }

    static void setRegionSiege(RegionData data, int regionX, int regionZ, boolean underSiege) {
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                SubRegionState current = data.subRegionAt(regionX, regionZ, sx, sz);
                data.subRegionMap().put(RegionData.subRegionKey(regionX, regionZ, sx, sz),
                        new SubRegionState(current.owner(), current.stability(), underSiege, current.clusterId(), current.playerFactionId()));
            }
        }
        if (!underSiege) {
            data.activeSiegeMap().remove(ChunkPos.asLong(regionX, regionZ));
        }
        data.setDirty();
    }

    static void setRegionSiegeWithCampaign(RegionData data, int targetX, int targetZ, SiegeCampaign campaign) {
        int mask = campaign.activeSubRegionsMask();
        int defendedMask = campaign.defendedSubRegionsMask() & 0xF;
        int lostMask = campaign.lostSubRegionsMask() & 0xF;
        boolean isDefenseCampaign = !campaign.isFieldBattle() && campaign.attacker() != Faction.HUMANITY;
        RegionState targetRegion = data.getSavedRegionState(targetX, targetZ);
        if (targetRegion == null) {
            ServerLevel targetLevel = data.boundLevel();
            long seed = (targetLevel != null) ? targetLevel.getSeed() : 0L;
            targetRegion = ProceduralRegionGenerator.getInstance().generateRawRegionState(targetLevel, seed, targetX, targetZ);
        }
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                int bit = sz * 2 + sx;
                int bitMask = 1 << bit;
                boolean isSubActive = (mask & bitMask) != 0;
                SubRegionState current = data.subRegionAt(targetX, targetZ, sx, sz);
                if (isDefenseCampaign && (lostMask & bitMask) != 0) {
                    data.subRegionMap().put(RegionData.subRegionKey(targetX, targetZ, sx, sz),
                            new SubRegionState(campaign.attacker(), 0.0F, false, campaign.attackerClusterId(), null));
                    continue;
                }
                boolean siegeFlag;
                if (isDefenseCampaign) {
                    siegeFlag = (defendedMask & bitMask) == 0;
                } else if (targetRegion.owner() == Faction.HUMANITY) {
                    siegeFlag = isSubActive || current.underSiege();
                } else {
                    siegeFlag = isSubActive && current.owner() != Faction.HUMANITY;
                }
                setSiege(data, targetX, targetZ, sx, sz, siegeFlag);
            }
        }
        data.activeSiegeMap().put(ChunkPos.asLong(targetX, targetZ), campaign);
        data.setDirty();
    }

    static void claimSubRegion(RegionData data, ServerLevel level, int regionX, int regionZ, int subX, int subZ, Faction faction, float stability, UUID playerFactionId) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        SiegeCampaign activeCampaign = data.activeSiegeMap().get(regionKey);
        if (activeCampaign != null && activeCampaign.attacker() == faction) {
            int bit = subZ * 2 + subX;
            boolean isMissionActive = (activeCampaign.activeSubRegionsMask() & (1 << bit)) != 0;
            if (!isMissionActive) {
                return;
            }
        }

        Region targetRegion = data.regionAt(regionX, regionZ);
        boolean isDefenseWar = faction == Faction.HUMANITY && activeCampaign != null
                && !activeCampaign.isFieldBattle()
                && activeCampaign.attacker() != Faction.HUMANITY
                && (targetRegion.owner() == Faction.HUMANITY || (targetRegion.owner() == Faction.UNCLAIMED && activeCampaign.defenderPlayerFactionId() != null));
        if (isDefenseWar) {
            int bitMask = 1 << (subZ * 2 + subX);
            if ((activeCampaign.lostSubRegionsMask() & bitMask) != 0) {
                return;
            }
        }

        UUID effectivePfId = playerFactionId;
        if (effectivePfId == null && activeCampaign != null) {
            if (activeCampaign.attacker() == faction) {
                effectivePfId = activeCampaign.attackerPlayerFactionId();
            } else if (faction == Faction.HUMANITY) {
                effectivePfId = activeCampaign.defenderPlayerFactionId();
            }
        }

        long key = RegionData.subRegionKey(regionX, regionZ, subX, subZ);
        SubRegionState prevSubState = data.subRegionAt(regionX, regionZ, subX, subZ);
        if (faction == Faction.HUMANITY && prevSubState.owner() != null && prevSubState.owner().isAI()) {
            data.addFactionRetaliation(prevSubState.owner(), regionX, regionZ, 2);
        }
        long subClusterId = (faction == Faction.HUMANITY) ? 0L : prevSubState.clusterId();
        if (subClusterId == 0L && faction.isAI()) {
            if (activeCampaign != null && activeCampaign.attackerClusterId() != 0L) {
                subClusterId = activeCampaign.attackerClusterId();
            } else {
                subClusterId = RegionTopologyService.findAdjacentClusterId(data, regionX, regionZ, faction);
            }
        }
        data.subRegionMap().put(key, new SubRegionState(faction, (faction == Faction.HUMANITY) ? 20.0F : stability, false, subClusterId, effectivePfId));
        if (faction == Faction.HUMANITY && level != null) {
            SubregionPatrolManager.onSubregionCaptured(level, regionX, regionZ, subX, subZ);
        }

        int dominoThreshold = RegionBalanceCalculator.calculateDominoThreshold(data, regionX, regionZ);

        if (isDefenseWar) {
            int bitMask = 1 << (subZ * 2 + subX);
            int newLost = activeCampaign.lostSubRegionsMask() & 0xF;
            int newDefended = (activeCampaign.defendedSubRegionsMask() | bitMask) & ~newLost;
            int newActive = activeCampaign.activeSubRegionsMask() & ~bitMask;
            SiegeCampaign updatedCampaign = activeCampaign
                    .withActiveSubRegionsMask(newActive)
                    .withDefenseMasks(newDefended, newLost);
            data.activeSiegeMap().put(regionKey, updatedCampaign);

            if (RegionTopologyService.isDefenseWon(data, regionX, regionZ)) {
                concludeDefenseVictory(data, level, regionX, regionZ);
            } else {
                int defendedCount = Integer.bitCount(newDefended);
                int remainingFrontier = Integer.bitCount(RegionTopologyService.computeDefenseFrontierMask(data, regionX, regionZ));
                data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.defense_subregion_won",
                        subX, subZ, regionX, regionZ, defendedCount, defendedCount + remainingFrontier));
                if (level != null) {
                    RequestRegionMapPayload.notifyActiveMapTerminals(level);
                }
            }
        } else {
            int matchingCount = 0;
            for (int sx = 0; sx <= 1; sx++) {
                for (int sz = 0; sz <= 1; sz++) {
                    if (data.subRegionAt(regionX, regionZ, sx, sz).owner() == faction) {
                        matchingCount++;
                    }
                }
            }

            boolean allMandatoryCompleted = RegionTopologyService.areAllMandatoryBaseMissionsCompleted(data, regionX, regionZ, faction);
            boolean isArmyFieldRegion = (data.getArmyAt(regionX, regionZ) != null && targetRegion.baseTier() == BaseTier.BASE_TIER_0);
            boolean deferToPlayerCollapse = (faction == Faction.HUMANITY)
                    && (activeCampaign != null)
                    && (activeCampaign.attacker() == Faction.HUMANITY)
                    && !activeCampaign.isFieldBattle()
                    && !isArmyFieldRegion;

            if (matchingCount >= dominoThreshold && allMandatoryCompleted && !deferToPlayerCollapse) {
                long clusterId = 0L;
                SiegeCampaign campaign = data.activeSiegeMap().get(regionKey);
                if (campaign != null && campaign.attackerClusterId() != 0L) {
                    clusterId = campaign.attackerClusterId();
                } else if (faction.isAI()) {
                    clusterId = RegionTopologyService.findAdjacentClusterId(data, regionX, regionZ, faction);
                    if (clusterId == 0L) {
                        clusterId = RegionData.encodeClusterId(regionX, regionZ);
                    }
                }
                float subStab = (faction == Faction.HUMANITY) ? 20.0F : 100.0F;
                for (int sx = 0; sx <= 1; sx++) {
                    for (int sz = 0; sz <= 1; sz++) {
                        data.subRegionMap().put(RegionData.subRegionKey(regionX, regionZ, sx, sz),
                                new SubRegionState(faction, subStab, false, clusterId, effectivePfId));
                    }
                }
                BaseTier baseTier = RegionBalanceCalculator.determineBaseTierForConqueredRegion(data, level, regionX, regionZ, faction, clusterId);
                float initialStab = 20.0F;
                float initialRes = 20.0F;
                if (faction != Faction.HUMANITY) {
                    RegionalStrengthCalculator.RegionalStrength strength =
                            RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, baseTier, clusterId, data.rawWorldSeedField());
                    initialStab = strength.stability();
                    initialRes = strength.resistance();
                }
                setRegion(data, level, regionX, regionZ, faction, initialStab, initialRes, baseTier, clusterId, effectivePfId);
                data.activeSiegeMap().remove(regionKey);
                ActiveCampaignMissionManager.clearCampaign(level, regionX, regionZ);
                if (faction == Faction.HUMANITY) {
                    if (level != null) {
                        BaseGarrisonManager.cleanupGarrisonOnConquest(level, regionX, regionZ);
                    }
                    Component attNameComp = Faction.HUMANITY.displayName();
                    if (level != null && effectivePfId != null) {
                        PlayerFaction pf = PlayerFactionData.get(level).getFactionById(effectivePfId);
                        if (pf != null) attNameComp = Component.literal(pf.getName());
                    }
                    if (targetRegion.baseTier() == BaseTier.BASE_TIER_3) {
                        data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.intel_base_tier_3_breached", regionX, regionZ, attNameComp));
                    } else if (targetRegion.baseTier() == BaseTier.BASE_TIER_2) {
                        data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.intel_base_tier_2_neutralized", regionX, regionZ, attNameComp));
                    } else if (targetRegion.baseTier() == BaseTier.BASE_TIER_1) {
                        data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.intel_base_tier_1_demolished", regionX, regionZ, attNameComp));
                    }
                    data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.region_conquered", regionX, regionZ, attNameComp));
                    RegionData.broadcastTitleToFactions(level, Component.translatable("title.terrafront.attack_successful"), Component.translatable("subtitle.terrafront.attack_successful", regionX, regionZ, attNameComp), effectivePfId);
                    com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, com.terrafront.util.TerrafrontMessages.collectNonNullIds(effectivePfId), "chat.terrafront.war.attack_successful", regionX, regionZ, attNameComp);
                }
                if (level != null) {
                    RequestRegionMapPayload.notifyActiveMapTerminals(level);
                }
            } else {
                if (activeCampaign != null) {
                    int bit = subZ * 2 + subX;
                    int newActiveMask = activeCampaign.activeSubRegionsMask() & ~(1 << bit);
                    data.activeSiegeMap().put(regionKey, activeCampaign.withActiveSubRegionsMask(newActiveMask));
                }

                if (matchingCount >= dominoThreshold && allMandatoryCompleted) {
                    data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.collapse_ready",
                            regionX, regionZ, matchingCount, dominoThreshold));
                } else if (matchingCount >= dominoThreshold && !allMandatoryCompleted) {
                    Terrafront.LOGGER.info("Domino collapse held for Region ({}, {}): Mandatory base missions must be completed first.", regionX, regionZ);
                    data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.domino_pending", regionX, regionZ));
                } else {
                    data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.subregion_secured", regionX, regionZ, matchingCount, dominoThreshold));
                }
                if (level != null) {
                    RequestRegionMapPayload.notifyActiveMapTerminals(level);
                }
            }
        }

        data.setDirty();
    }

    static void failDefenseSubRegion(RegionData data, ServerLevel level, int regionX, int regionZ, int subX, int subZ) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        SiegeCampaign siege = data.activeSiegeMap().get(regionKey);
        if (siege == null || siege.isFieldBattle() || siege.attacker() == Faction.HUMANITY) {
            return;
        }
        int bit = subZ * 2 + subX;
        int bitMask = 1 << bit;
        if (((siege.defendedSubRegionsMask() | siege.lostSubRegionsMask()) & bitMask) != 0) {
            return;
        }

        int newLost = (siege.lostSubRegionsMask() | bitMask) & 0xF;
        int newDefended = (siege.defendedSubRegionsMask() & 0xF) & ~newLost;
        int newActive = siege.activeSubRegionsMask() & ~bitMask;
        SiegeCampaign updated = siege
                .withActiveSubRegionsMask(newActive)
                .withDefenseMasks(newDefended, newLost);
        data.activeSiegeMap().put(regionKey, updated);

        // Flip lost quadrant to enemy occupation and switch from siege roamer exclusion to ambient patrols (underSiege = false)
        data.subRegionMap().put(
                RegionData.subRegionKey(regionX, regionZ, subX, subZ),
                new SubRegionState(siege.attacker(), 0.0F, false, siege.attackerClusterId(), null));
        data.setDirty();

        int lostCount = Integer.bitCount(newLost);
        int maxLosses = RegionTopologyService.getDefenseMaxLosses(data, regionX, regionZ);
        data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.defense_subregion_lost",
                subX, subZ, regionX, regionZ, siege.attacker().displayName(), lostCount, maxLosses));
        Terrafront.LOGGER.info("Defense subregion lost: Region ({}, {}) Sub ({}, {}) occupied by {} ({}/{} losses).",
                regionX, regionZ, subX, subZ, siege.attacker().commandName(), lostCount, maxLosses);

        if (RegionTopologyService.isDefenseLost(data, regionX, regionZ)) {
            concludeDefenseDefeat(data, level, regionX, regionZ);
        } else if (RegionTopologyService.isDefenseWon(data, regionX, regionZ)) {
            concludeDefenseVictory(data, level, regionX, regionZ);
        } else if (level != null) {
            reevaluateAllActiveSiegeVectors(data, level);
            RequestRegionMapPayload.notifyActiveMapTerminals(level);
        }
    }

    static void concludeDefenseVictory(RegionData data, ServerLevel level, int regionX, int regionZ) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        SiegeCampaign siege = data.activeSiegeMap().remove(regionKey);
        if (siege == null) {
            return;
        }

        Region targetRegion = data.regionAt(regionX, regionZ);
        UUID winningDefenderPfId = siege.defenderPlayerFactionId() != null ? siege.defenderPlayerFactionId() : targetRegion.playerFactionId();
        Component defNameComp = Faction.HUMANITY.displayName();
        if (level != null && winningDefenderPfId != null) {
            PlayerFaction pf = PlayerFactionData.get(level).getFactionById(winningDefenderPfId);
            if (pf != null) {
                defNameComp = Component.literal(pf.getName());
            }
        }

        int dominoThreshold = RegionBalanceCalculator.calculateDominoThreshold(data, regionX, regionZ);
        int defendedCount = Integer.bitCount(siege.defendedSubRegionsMask() & 0xF);
        int winSectors = Math.max(dominoThreshold, defendedCount);

        if (targetRegion.owner() == Faction.UNCLAIMED && winningDefenderPfId != null) {
            claim(data, level, regionX, regionZ, Faction.HUMANITY, 20.0F, 20.0F, BaseTier.BASE_TIER_0, winningDefenderPfId);
            ActiveCampaignMissionManager.endCampaignWithScenario(level, regionX, regionZ, winSectors, dominoThreshold, true);
            if (level != null) {
                SubregionPatrolManager.onRegionCaptured(level, regionX, regionZ);
                RequestRegionMapPayload.notifyActiveMapTerminals(level);
            }
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.wilderness_repelled", regionX, regionZ, defNameComp));
            RegionData.broadcastTitleToFactions(level, Component.translatable("title.terrafront.wilderness_secured"), Component.translatable("subtitle.terrafront.wilderness_secured", regionX, regionZ, defNameComp), winningDefenderPfId);
            com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, com.terrafront.util.TerrafrontMessages.collectNonNullIds(winningDefenderPfId), "chat.terrafront.war.wilderness_secured", regionX, regionZ, defNameComp);
            Terrafront.LOGGER.info("Wilderness incursion repelled: Region ({}, {}) claimed by {}.", regionX, regionZ, defNameComp.getString());
        } else {
            revertRegionSubRegionsToOwner(data, regionX, regionZ);
            ActiveCampaignMissionManager.endCampaignWithScenario(level, regionX, regionZ, winSectors, dominoThreshold, true);
            if (level != null) {
                SubregionPatrolManager.onRegionCaptured(level, regionX, regionZ);
                RequestRegionMapPayload.notifyActiveMapTerminals(level);
            }
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.defense_successful", regionX, regionZ, defNameComp));
            RegionData.broadcastTitleToFactions(level, Component.translatable("title.terrafront.defense_successful"), Component.translatable("subtitle.terrafront.defense_successful", regionX, regionZ, defNameComp), winningDefenderPfId);
            com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, com.terrafront.util.TerrafrontMessages.collectNonNullIds(winningDefenderPfId), "chat.terrafront.war.defense_successful", regionX, regionZ, defNameComp);
            Terrafront.LOGGER.info("Defense successful: Region ({}, {}), frontline cleared by {}.", regionX, regionZ, defNameComp.getString());
        }
        data.setDirty();
    }

    static void concludeDefenseDefeat(RegionData data, ServerLevel level, int regionX, int regionZ) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        SiegeCampaign siege = data.activeSiegeMap().get(regionKey);
        if (siege == null || siege.isFieldBattle() || siege.attacker() == Faction.HUMANITY) {
            return;
        }

        Faction attacker = siege.attacker();
        Region targetRegion = data.regionAt(regionX, regionZ);
        UUID defPfId = siege.defenderPlayerFactionId() != null ? siege.defenderPlayerFactionId() : targetRegion.playerFactionId();
        Component defenderComp = targetRegion.owner().displayName();
        if (level != null && defPfId != null) {
            PlayerFaction pf = PlayerFactionData.get(level).getFactionById(defPfId);
            if (pf != null) {
                defenderComp = Component.literal(pf.getName());
            }
        }

        int dominoThreshold = RegionBalanceCalculator.calculateDominoThreshold(data, regionX, regionZ);
        SiegeCampaign existingSiege = data.activeSiegeMap().get(regionKey);
        long attackerClusterId = (existingSiege != null) ? existingSiege.attackerClusterId() : 0L;
        if (attackerClusterId == 0L && attacker.isAI()) {
            attackerClusterId = RegionTopologyService.findAdjacentClusterId(data, regionX, regionZ, attacker);
        }
        BaseTier baseTier = data.determineBaseTierForConqueredRegion(level, regionX, regionZ, attacker, attackerClusterId);
        // claim() reads attackerClusterId from activeSiegeMap before setRegion() clears the siege and active missions
        claim(data, level, regionX, regionZ, attacker, 0.0F, 0.0F, baseTier, null);
        data.activeSiegeMap().remove(regionKey);
        ActiveCampaignMissionManager.endCampaignWithScenario(level, regionX, regionZ, 0, dominoThreshold, false);
        data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.defense_collapsed",
                regionX, regionZ, defenderComp, attacker.displayName()));
        if (defPfId != null) {
            com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, com.terrafront.util.TerrafrontMessages.collectNonNullIds(defPfId),
                    "chat.terrafront.war.defense_defeated", regionX, regionZ, defenderComp, attacker.displayName());
        }
        Terrafront.LOGGER.info("Defense collapsed (loss quota exceeded): Region ({}, {}) [{}] conquered by {}.",
                regionX, regionZ, defenderComp.getString(), attacker.commandName());
        if (level != null) {
            RequestRegionMapPayload.notifyActiveMapTerminals(level);
        }
        data.setDirty();
    }

    static boolean canCollapseRegion(RegionData data, int regionX, int regionZ) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        SiegeCampaign siege = data.activeSiegeMap().get(regionKey);
        if (siege == null || siege.attacker() != Faction.HUMANITY || siege.isFieldBattle()) {
            return false;
        }
        Region targetRegion = data.regionAt(regionX, regionZ);
        if (!targetRegion.owner().isAI()) {
            return false;
        }
        ClusterArmy army = data.getArmyAt(regionX, regionZ);
        if (army != null && army.faction() == targetRegion.owner() && targetRegion.baseTier() == BaseTier.BASE_TIER_0) {
            return false;
        }
        int dominoThreshold = RegionBalanceCalculator.calculateDominoThreshold(data, regionX, regionZ);
        int heldSectors = 0;
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                if (data.subRegionAt(regionX, regionZ, sx, sz).owner() == Faction.HUMANITY) {
                    heldSectors++;
                }
            }
        }
        return heldSectors >= dominoThreshold && RegionTopologyService.areAllMandatoryBaseMissionsCompleted(data, regionX, regionZ, Faction.HUMANITY);
    }

    static void collapseRegionForHumanity(RegionData data, ServerLevel level, int regionX, int regionZ, UUID winningPfId, boolean viaTimeout) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        Region targetRegion = data.regionAt(regionX, regionZ);
        BaseTier prevBaseType = targetRegion.baseTier();
        int dominoThreshold = RegionBalanceCalculator.calculateDominoThreshold(data, regionX, regionZ);
        int heldSectors = Math.max(dominoThreshold, Integer.bitCount(RegionTopologyService.computeSecuredMask(data, regionX, regionZ, winningPfId)));

        data.activeSiegeMap().remove(regionKey);
        setRegion(data, level, regionX, regionZ, Faction.HUMANITY, 20.0F, 20.0F, BaseTier.BASE_TIER_0, 0L, winningPfId);
        ActiveCampaignMissionManager.endCampaignWithScenario(level, regionX, regionZ, heldSectors, dominoThreshold, true);

        if (level != null) {
            BaseGarrisonManager.cleanupGarrisonOnConquest(level, regionX, regionZ);
        }

        Component attNameComp = Faction.HUMANITY.displayName();
        if (level != null && winningPfId != null) {
            PlayerFaction pf = PlayerFactionData.get(level).getFactionById(winningPfId);
            if (pf != null) {
                attNameComp = Component.literal(pf.getName());
            }
        }

        if (prevBaseType == BaseTier.BASE_TIER_3) {
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.intel_base_tier_3_breached", regionX, regionZ, attNameComp));
        } else if (prevBaseType == BaseTier.BASE_TIER_2) {
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.intel_base_tier_2_neutralized", regionX, regionZ, attNameComp));
        } else if (prevBaseType == BaseTier.BASE_TIER_1) {
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.intel_base_tier_1_demolished", regionX, regionZ, attNameComp));
        }

        if (viaTimeout) {
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.campaign_victory_timeout", regionX, regionZ, attNameComp));
            Terrafront.LOGGER.info("Campaign expired with victory: Region ({}, {}) captured by {}.", regionX, regionZ, attNameComp.getString());
        } else {
            data.addLog(level, regionX, regionZ, Component.translatable("log.terrafront.region_collapsed", regionX, regionZ, attNameComp));
            Terrafront.LOGGER.info("Region collapsed manually: Region ({}, {}) captured by {}.", regionX, regionZ, attNameComp.getString());
        }

        RegionData.broadcastTitleToFactions(level, Component.translatable("title.terrafront.attack_successful"), Component.translatable("subtitle.terrafront.attack_successful", regionX, regionZ, attNameComp), winningPfId);
        com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, com.terrafront.util.TerrafrontMessages.collectNonNullIds(winningPfId), "chat.terrafront.war.attack_successful", regionX, regionZ, attNameComp);
        if (level != null) {
            RequestRegionMapPayload.notifyActiveMapTerminals(level);
        }
        data.setDirty();
    }

    static void setOwner(RegionData data, ServerLevel level, int regionX, int regionZ, Faction faction) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        long clusterId = 0L;
        if (faction.isAI()) {
            clusterId = RegionTopologyService.findAdjacentClusterId(data, regionX, regionZ, faction);
            if (clusterId == 0L) {
                clusterId = RegionData.encodeClusterId(regionX, regionZ);
            }
        }
        float stability = 20.0F;
        float resistance = 20.0F;
        if (faction != Faction.HUMANITY) {
            RegionalStrengthCalculator.RegionalStrength strength =
                    RegionalStrengthCalculator.calculateInitialStrength(effectiveLevel, regionX, regionZ, faction, BaseTier.BASE_TIER_0, clusterId, data.rawWorldSeedField());
            stability = strength.stability();
            resistance = strength.resistance();
        }
        setRegion(data, effectiveLevel, regionX, regionZ, faction, stability, resistance, BaseTier.BASE_TIER_0, clusterId, (UUID) null);
    }

    static void claim(RegionData data, ServerLevel level, int regionX, int regionZ, Faction faction, float stability, float resistance, BaseTier baseTier, UUID playerFactionId) {
        long clusterId = 0L;
        long regionId = ChunkPos.asLong(regionX, regionZ);
        SiegeCampaign campaign = data.activeSiegeMap().get(regionId);
        if (campaign != null && campaign.attackerClusterId() != 0L) {
            clusterId = campaign.attackerClusterId();
        } else if (faction.isAI()) {
            clusterId = RegionTopologyService.findAdjacentClusterId(data, regionX, regionZ, faction);
            if (clusterId == 0L) {
                clusterId = RegionData.encodeClusterId(regionX, regionZ);
            }
        }
        if (stability <= 0.0F && resistance <= 0.0F) {
            RegionalStrengthCalculator.RegionalStrength strength =
                    RegionalStrengthCalculator.calculateInitialStrength(level != null ? level : data.boundLevel(), regionX, regionZ, faction, baseTier, clusterId, data.rawWorldSeedField());
            stability = strength.stability();
            resistance = strength.resistance();
        }
        setRegion(data, level, regionX, regionZ, faction, stability, resistance, baseTier, clusterId, playerFactionId);
    }

    static void setRegion(RegionData data, ServerLevel level, int regionX, int regionZ, Faction faction, float stability, float resistance, BaseTier baseTier, long clusterId, BlockPos baseAnchor, UUID playerFactionId) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        long now = (effectiveLevel != null) ? effectiveLevel.getGameTime() : 0L;
        if (faction == Faction.HUMANITY) {
            setRegionInternal(data, level, regionX, regionZ, faction, 20.0F, 20.0F, baseTier, clusterId, baseAnchor, playerFactionId,
                    ClaimStage.SEMI_OWNED, false, ClaimActivityBreakdown.ACTIVITY_THRESHOLD, now);
        } else {
            setRegionInternal(data, level, regionX, regionZ, faction, stability, resistance, baseTier, clusterId, baseAnchor, playerFactionId,
                    ClaimStage.NONE, false, 0.0F, 0L);
        }
    }

    private static void setRegionInternal(
            RegionData data, ServerLevel level, int regionX, int regionZ,
            Faction faction, float stability, float resistance, BaseTier baseTier,
            long clusterId, BlockPos baseAnchor, UUID playerFactionId,
            ClaimStage claimStage, boolean claimCoreInstalled, float claimActivity, long lastFactionVisitTick) {
        long regionId = ChunkPos.asLong(regionX, regionZ);
        RegionData.failedHqUpgradeAnchors().remove(regionId);
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        SiegeCampaign existingSiege = data.activeSiegeMap().remove(regionId);
        if (existingSiege != null && effectiveLevel != null) {
            setRegionSiege(data, regionX, regionZ, false);
            ActiveCampaignMissionManager.clearCampaign(effectiveLevel, regionX, regionZ);
            if (existingSiege.isFieldBattle()) {
                FieldBattleManager.clearHudForFieldBattle(effectiveLevel, regionX, regionZ, existingSiege.attackerPlayerFactionId(), existingSiege.defenderPlayerFactionId());
            }
        }

        long finalClusterId = (faction == Faction.HUMANITY) ? 0L : clusterId;
        RegionState existing = data.regionMap().get(regionId);
        Faction oldFaction = (existing != null)
                ? existing.owner()
                : (effectiveLevel != null
                        ? ProceduralRegionGenerator.getInstance().generateRawRegionState(
                                effectiveLevel, data.rawWorldSeedField(), regionX, regionZ).owner()
                        : Faction.UNCLAIMED);
        if (faction == Faction.HUMANITY && oldFaction != null && oldFaction.isAI()) {
            data.addFactionRetaliation(oldFaction, regionX, regionZ, 6);
            if (effectiveLevel != null) {
                data.setPostCaptureGraceUntil(regionX, regionZ,
                        effectiveLevel.getGameTime() + RegionData.POST_CAPTURE_GRACE_TICKS);
            }
        } else if (faction != Faction.HUMANITY) {
            data.clearPostCaptureGrace(regionX, regionZ);
            if (faction != null && faction.isAI()) {
                data.clearFactionRetaliation(faction, regionX, regionZ);
            }
        }
        UUID oldPlayerFactionId = (existing != null) ? existing.playerFactionId() : null;
        boolean basePlaced = (existing != null && existing.baseTier() == baseTier) && existing.basePlaced();
        float finalStability = (faction == Faction.HUMANITY) ? 20.0F : Math.clamp(stability, 0.0F, 100.0F);
        float finalResistance = (faction == Faction.HUMANITY) ? 20.0F : Math.clamp(resistance, 0.0F, 100.0F);
        ClaimStage finalStage = (faction == Faction.HUMANITY) ? claimStage : ClaimStage.NONE;
        boolean finalCore = (faction == Faction.HUMANITY) && claimCoreInstalled;
        float finalActivity = (faction == Faction.HUMANITY)
                ? Math.clamp(claimActivity, 0.0F, ClaimActivityBreakdown.ACTIVITY_THRESHOLD)
                : 0.0F;
        long finalVisitTick = (faction == Faction.HUMANITY) ? lastFactionVisitTick : 0L;

        data.unclaimedRegionActivityMap().remove(regionId);
        if (finalStage != ClaimStage.SEMI_OWNED || !finalCore || finalActivity >= ClaimActivityBreakdown.ACTIVITY_THRESHOLD) {
            data.semiOwnedRegionActivityMap().remove(regionId);
        }

        data.regionMap().put(regionId, new RegionState(
                faction,
                finalStability,
                finalResistance,
                baseTier,
                finalClusterId,
                baseAnchor,
                basePlaced,
                playerFactionId,
                false,
                finalStage,
                finalCore,
                finalActivity,
                finalVisitTick));
        ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(regionX, regionZ);
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                data.subRegionMap().put(RegionData.subRegionKey(regionX, regionZ, sx, sz),
                        new SubRegionState(faction, finalStability, false, finalClusterId, playerFactionId));
            }
        }

        ClusterArmy linkedArmy = data.getArmyByHq(regionId);
        if (linkedArmy != null && (faction != linkedArmy.faction() || baseTier != BaseTier.BASE_TIER_2)) {
            if (!linkedArmy.hqDestroyed()) {
                ClusterArmy decapitated = linkedArmy.withHqDestroyed(true);
                data.putClusterArmy(decapitated);
                ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(decapitated.currentRegionX(), decapitated.currentRegionZ());
            }
        }
        ClusterArmy stationedArmy = data.getArmyAt(regionX, regionZ);
        if (stationedArmy != null) {
            if (faction != stationedArmy.faction()) {
                data.removeClusterArmy(stationedArmy.parentHqKey());
                if (effectiveLevel != null) {
                    com.terrafront.region.army.ArmyEncampmentManager.teardownEncampmentForRegion(effectiveLevel, regionX, regionZ);
                }
            } else if (baseTier != BaseTier.BASE_TIER_0 && effectiveLevel != null) {
                ClusterArmyManager.evacuateArmyFromRegion(effectiveLevel, data, stationedArmy, new Random());
            }
        }
        data.cancelReinforcement(regionX, regionZ);

        refreshCardinalNeighborCohesion(data, effectiveLevel, regionX, regionZ);
        if (faction != null && faction.isAI()) {
            evaluateAndUpgradeSurroundingBaseTier1s(data, effectiveLevel, regionX, regionZ, faction);
        }

        if (effectiveLevel != null) {
            PlayerConstructionTracker.getInstance().onRegionOwnershipChanged(
                    effectiveLevel, regionX, regionZ, oldFaction, oldPlayerFactionId, faction, playerFactionId);
            if (oldPlayerFactionId != null) {
                PlayerClaimManager.syncWarReadyIfChanged(effectiveLevel, oldPlayerFactionId);
            }
            if (playerFactionId != null && !playerFactionId.equals(oldPlayerFactionId)) {
                PlayerClaimManager.syncWarReadyIfChanged(effectiveLevel, playerFactionId);
            }
        }

        if (faction == Faction.HUMANITY && effectiveLevel != null) {
            checkAndExecuteGambit(data, effectiveLevel, regionX, regionZ);
            SubregionPatrolManager.onRegionCaptured(effectiveLevel, regionX, regionZ);

            if (existing != null && existing.baseAnchor() != null) {
                Region regView = new Region(regionX, regionZ, existing.owner(), existing.stability(), existing.resistance(), existing.baseTier(), existing.clusterId(), existing.baseAnchor(), existing.basePlaced(), existing.playerFactionId(), existing.claimStage(), existing.claimCoreInstalled(), existing.claimActivity(), existing.lastFactionVisitTick());
                PersistentBaseProtectionManager.decayBaseRemainsIfPresent(effectiveLevel, regionX, regionZ, regView, existing.baseAnchor(), data);
            }
        } else if (existing != null && existing.owner().isAI() && faction != null && faction.isAI()
                && existing.owner() != faction && effectiveLevel != null) {
            // AI-vs-AI capture: clean up old AI garrison, blueprint cache, and HQ gate controller
            BaseGarrisonManager.cleanupGarrisonOnConquest(effectiveLevel, regionX, regionZ);
            PersistentBaseProtectionManager.invalidateBaseCache(regionX, regionZ);
            if (existing.baseAnchor() != null) {
                com.terrafront.region.base.hq.HQGatePortcullisController.removeForHq(existing.baseAnchor());
            }
        }

        if (effectiveLevel != null) {
            reevaluateAllActiveSiegeVectors(data, effectiveLevel);
            RequestRegionMapPayload.notifyActiveMapTerminals(effectiveLevel);
        }

        data.setDirty();
    }

    static void setRegion(RegionData data, ServerLevel level, int regionX, int regionZ, Faction faction, float stability, float resistance, BaseTier baseTier, long clusterId, UUID playerFactionId) {
        BlockPos anchor = null;
        if (baseTier != BaseTier.BASE_TIER_0) {
            Region existing = data.regionAt(regionX, regionZ);
            if (existing != null && existing.baseAnchor() != null && existing.baseTier() == baseTier) {
                anchor = existing.baseAnchor();
            } else {
                long seed = (level != null) ? level.getSeed() : (data.boundLevel() != null ? data.boundLevel().getSeed() : data.rawWorldSeedField());
                ServerLevel targetLevel = (level != null) ? level : data.boundLevel();
                anchor = ProceduralRegionGenerator.getInstance().findPhysicalBaseAnchor(targetLevel, seed, regionX, regionZ, baseTier).orElse(null);
            }
        }
        setRegion(data, level, regionX, regionZ, faction, stability, resistance, baseTier, clusterId, anchor, playerFactionId);
    }

    static int forceApplyEnemyCluster(RegionData data, ServerLevel level, int centerRX, int centerRZ, Faction faction, Map<ChunkPos, BaseTier> layout) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        if (effectiveLevel == null || faction == null || !faction.isAI() || layout == null || layout.isEmpty()) {
            return 0;
        }

        long seed = effectiveLevel.getSeed();
        long clusterId = RegionData.encodeClusterId(centerRX, centerRZ);

        for (Map.Entry<ChunkPos, BaseTier> entry : layout.entrySet()) {
            int rx = entry.getKey().x;
            int rz = entry.getKey().z;
            BaseTier baseTier = entry.getValue();
            long regionId = ChunkPos.asLong(rx, rz);

            RegionState existing = data.regionMap().get(regionId);
            if (existing != null) {
                BaseGarrisonManager.cleanupGarrisonOnConquest(effectiveLevel, rx, rz);
                if (existing.basePlaced() && existing.baseTier() == BaseTier.BASE_TIER_1 && existing.baseAnchor() != null) {
                    PersistentBaseProtectionManager.instantDemolishBaseTier1ForUpgrade(
                            effectiveLevel, rx, rz, existing.owner(), existing.baseAnchor());
                } else {
                    PersistentBaseProtectionManager.invalidateBaseCache(rx, rz);
                }
            } else {
                PersistentBaseProtectionManager.invalidateBaseCache(rx, rz);
            }

            data.initializedHqArmyKeySet().remove(regionId);
            data.removeClusterArmy(regionId);
            com.terrafront.region.army.ArmyEncampmentManager.teardownEncampmentForRegion(effectiveLevel, rx, rz);

            BlockPos anchor = null;
            if (baseTier != BaseTier.BASE_TIER_0) {
                anchor = ProceduralRegionGenerator.getInstance()
                        .findPhysicalBaseAnchor(effectiveLevel, seed, rx, rz, baseTier)
                        .orElseGet(() -> resolveForcedFallbackAnchor(effectiveLevel, rx, rz, baseTier));
            }

            setRegion(data, effectiveLevel, rx, rz, faction, 20.0F, 20.0F, baseTier, clusterId, anchor, null);
            data.setBasePlaced(rx, rz, false, anchor);
        }

        for (Map.Entry<ChunkPos, BaseTier> entry : layout.entrySet()) {
            int rx = entry.getKey().x;
            int rz = entry.getKey().z;
            long regionId = ChunkPos.asLong(rx, rz);
            RegionState current = data.regionMap().get(regionId);
            if (current == null || current.owner() != faction) {
                continue;
            }

            RegionalStrengthCalculator.RegionalStrength recalculated =
                    RegionalStrengthCalculator.calculateInitialStrength(
                            effectiveLevel, rx, rz, faction, current.baseTier(), current.clusterId(), seed);
            float stab = Math.clamp(recalculated.stability(), 0.0F, 100.0F);
            float res = Math.clamp(recalculated.resistance(), 0.0F, 100.0F);

            RegionState updated = new RegionState(
                    current.owner(), stab, res, current.baseTier(), current.clusterId(),
                    current.baseAnchor(), current.basePlaced(), current.playerFactionId());
            data.regionMap().put(regionId, updated);
            for (int sx = 0; sx <= 1; sx++) {
                for (int sz = 0; sz <= 1; sz++) {
                    data.subRegionMap().put(RegionData.subRegionKey(rx, rz, sx, sz),
                            new SubRegionState(faction, stab, false, current.clusterId(), null));
                }
            }
            ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(rx, rz);
        }

        for (Map.Entry<ChunkPos, BaseTier> entry : layout.entrySet()) {
            int rx = entry.getKey().x;
            int rz = entry.getKey().z;
            long regionId = ChunkPos.asLong(rx, rz);
            RegionState current = data.regionMap().get(regionId);
            if (current != null && current.owner() == faction && current.baseTier() == BaseTier.BASE_TIER_2) {
                ClusterArmyManager.ensureBaseTier2ArmyInitialized(effectiveLevel, data, rx, rz, current);
            }
        }

        RequestRegionMapPayload.notifyActiveMapTerminals(effectiveLevel);
        data.setDirty();
        return layout.size();
    }

    private static BlockPos resolveForcedFallbackAnchor(ServerLevel level, int rx, int rz, BaseTier baseTier) {
        int startX = rx * RegionData.REGION_SIZE_BLOCKS;
        int startZ = rz * RegionData.REGION_SIZE_BLOCKS;
        int ox;
        int oz;
        switch (baseTier) {
            case BASE_TIER_1 -> {
                ox = 32;
                oz = 32;
            }
            case BASE_TIER_2 -> {
                ox = 96;
                oz = 64;
            }
            default -> {
                ox = 64;
                oz = 64;
            }
        }
        int x = startX + ox;
        int z = startZ + oz;
        int surfaceY = level.hasChunk(x >> 4, z >> 4)
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                : ProceduralRegionGenerator.getSurfaceHeightAt(level, x, z);
        int clampedY = Math.clamp(surfaceY, level.getMinBuildHeight() + 10, level.getMaxBuildHeight() - 35);
        return new BlockPos(x, clampedY, z);
    }

    private static void refreshCardinalNeighborCohesion(RegionData data, ServerLevel level, int centerRX, int centerRZ) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        long seed = (effectiveLevel != null) ? effectiveLevel.getSeed() : data.rawWorldSeedField();
        int[][] cardinalOffsets = new int[][] { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };

        for (int[] offset : cardinalOffsets) {
            int nx = centerRX + offset[0];
            int nz = centerRZ + offset[1];
            long nKey = ChunkPos.asLong(nx, nz);
            RegionState nState = data.regionMap().get(nKey);
            if (nState == null || nState.owner() == null || !nState.owner().isAI()) {
                continue;
            }

            RegionalStrengthCalculator.RegionalStrength recalculated =
                    RegionalStrengthCalculator.calculateInitialStrength(
                            effectiveLevel, nx, nz, nState.owner(), nState.baseTier(), nState.clusterId(), seed);

            float newStab = Math.clamp(Math.max(nState.stability(), recalculated.stability()), 0.0F, 100.0F);
            float newRes = Math.clamp(Math.max(nState.resistance(), recalculated.resistance()), 0.0F, 100.0F);

            if (Math.abs(newStab - nState.stability()) > 0.001F || Math.abs(newRes - nState.resistance()) > 0.001F) {
                data.regionMap().put(nKey, new RegionState(
                        nState.owner(),
                        newStab,
                        newRes,
                        nState.baseTier(),
                        nState.clusterId(),
                        nState.baseAnchor(),
                        nState.basePlaced(),
                        nState.playerFactionId()));
                ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(nx, nz);

                if (!data.activeSiegeMap().containsKey(nKey)) {
                    for (int sx = 0; sx <= 1; sx++) {
                        for (int sz = 0; sz <= 1; sz++) {
                            long subKey = RegionData.subRegionKey(nx, nz, sx, sz);
                            SubRegionState curSub = data.subRegionMap().get(subKey);
                            if (curSub != null && curSub.owner() == nState.owner() && !curSub.underSiege()) {
                                data.subRegionMap().put(subKey, new SubRegionState(
                                        curSub.owner(), newStab, false, curSub.clusterId(), curSub.playerFactionId()));
                            }
                        }
                    }
                }
            }
        }
    }

    private static void evaluateAndUpgradeSurroundingBaseTier1s(RegionData data, ServerLevel level, int centerRX, int centerRZ, Faction faction) {
        if (faction == null || !faction.isAI()) {
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                tryUpgradeBaseTier1ToTier2(data, level, centerRX + dx, centerRZ + dz);
            }
        }
    }

    static boolean tryUpgradeBaseTier1ToTier2(RegionData data, ServerLevel level, int ux, int uz) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        RegionState state = data.rawOrSavedRegionStateForBaseDet(effectiveLevel, ux, uz);
        if (state == null || state.owner() == null || !state.owner().isAI() || state.baseTier() != BaseTier.BASE_TIER_1) {
            return false;
        }

        long uKey = ChunkPos.asLong(ux, uz);
        if (RegionData.failedHqUpgradeAnchors().contains(uKey) || data.activeSiegeMap().containsKey(uKey)) {
            return false;
        }

        Faction owner = state.owner();

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int nx = ux + dx;
                int nz = uz + dz;
                if (data.activeSiegeMap().containsKey(ChunkPos.asLong(nx, nz))) {
                    return false;
                }
                RegionState neighbor = data.rawOrSavedRegionStateForBaseDet(effectiveLevel, nx, nz);
                if (neighbor == null || neighbor.owner() != owner) {
                    return false;
                }
            }
        }

        if (state.basePlaced() && effectiveLevel != null) {
            for (ServerPlayer player : effectiveLevel.players()) {
                int prx = Math.floorDiv(player.getBlockX(), RegionData.REGION_SIZE_BLOCKS);
                int prz = Math.floorDiv(player.getBlockZ(), RegionData.REGION_SIZE_BLOCKS);
                if (prx == ux && prz == uz) {
                    return false;
                }
            }
        }

        long seed = (effectiveLevel != null) ? effectiveLevel.getSeed() : data.rawWorldSeedField();
        Optional<BlockPos> hqAnchorOpt = ProceduralRegionGenerator.getInstance()
                .findPhysicalBaseAnchor(effectiveLevel, seed, ux, uz, BaseTier.BASE_TIER_2);
        if (hqAnchorOpt.isEmpty()) {
            RegionData.failedHqUpgradeAnchors().add(uKey);
            return false;
        }
        BlockPos hqAnchor = hqAnchorOpt.get();

        if (state.basePlaced() && effectiveLevel != null) {
            PersistentBaseProtectionManager.instantDemolishBaseTier1ForUpgrade(
                    effectiveLevel, ux, uz, owner, state.baseAnchor());
        } else {
            PersistentBaseProtectionManager.invalidateBaseCache(ux, uz);
        }

        long clusterId = state.clusterId();
        if (clusterId == 0L) {
            clusterId = RegionTopologyService.findAdjacentClusterId(data, ux, uz, owner);
            if (clusterId == 0L) {
                clusterId = RegionData.encodeClusterId(ux, uz);
            }
        }

        RegionalStrengthCalculator.RegionalStrength hqStrength =
                RegionalStrengthCalculator.calculateInitialStrength(
                        effectiveLevel, ux, uz, owner, BaseTier.BASE_TIER_2, clusterId, seed);

        float finalStab = Math.clamp(Math.max(state.stability(), hqStrength.stability()), 0.0F, 100.0F);
        float finalRes = Math.clamp(Math.max(state.resistance(), hqStrength.resistance()), 0.0F, 100.0F);

        RegionState newHqState = new RegionState(
                owner,
                finalStab,
                finalRes,
                BaseTier.BASE_TIER_2,
                clusterId,
                hqAnchor,
                false,
                null,
                state.basePlaced());
        data.regionMap().put(uKey, newHqState);
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                data.subRegionMap().put(RegionData.subRegionKey(ux, uz, sx, sz), new SubRegionState(owner, finalStab, false, clusterId, null));
            }
        }
        data.initializedHqArmyKeySet().remove(uKey);
        ClusterArmyManager.ensureBaseTier2ArmyInitialized(effectiveLevel, data, ux, uz, newHqState);

        ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(ux, uz);
        data.setDirty();

        data.addLog(effectiveLevel, ux, uz, Component.translatable("log.terrafront.intel_base_tier_1_fortified", ux, uz));
        Terrafront.LOGGER.info("[Terrafront] Upgraded fully surrounded {} Outpost at Region ({}, {}) to HEADQUARTERS (anchor: {}, Res: {}, Stab: {}).",
                owner.displayName().getString(), ux, uz, hqAnchor, finalRes, finalStab);
        return true;
    }

    static ClaimStage installClaimCore(RegionData data, ServerLevel level, int regionX, int regionZ, UUID playerFactionId) {
        if (playerFactionId == null) {
            return ClaimStage.NONE;
        }
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        long regionId = ChunkPos.asLong(regionX, regionZ);
        long now = (effectiveLevel != null) ? effectiveLevel.getGameTime() : 0L;
        RegionState existing = data.regionMap().get(regionId);

        if (existing != null && existing.owner() == Faction.HUMANITY) {
            if (!playerFactionId.equals(existing.playerFactionId()) || existing.claimCoreInstalled()) {
                return existing.claimStage();
            }
            float activity = Math.clamp(existing.claimActivity(), 0.0F, ClaimActivityBreakdown.ACTIVITY_THRESHOLD);
            ClaimStage nextStage = (activity >= ClaimActivityBreakdown.ACTIVITY_THRESHOLD)
                    ? ClaimStage.FULL_CLAIM
                    : ClaimStage.SEMI_OWNED;
            if (nextStage == ClaimStage.FULL_CLAIM) {
                data.semiOwnedRegionActivityMap().remove(regionId);
            } else {
                data.semiOwnedRegionActivityMap().computeIfAbsent(regionId, k -> ClaimActivityBreakdown.fromScalar(activity));
            }
            data.regionMap().put(regionId, new RegionState(
                    Faction.HUMANITY, 20.0F, 20.0F, BaseTier.BASE_TIER_0, 0L, null, false,
                    playerFactionId, false, nextStage, true, activity, now));
            ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(regionX, regionZ);
            if (effectiveLevel != null) {
                if (nextStage == ClaimStage.FULL_CLAIM) {
                    notifyClaimUpgradedToFull(data, effectiveLevel, regionX, regionZ, playerFactionId);
                }
                PlayerConstructionTracker.getInstance().onRegionClaimStageChanged(effectiveLevel, regionX, regionZ, playerFactionId, nextStage);
                PlayerClaimManager.syncWarReadyIfChanged(effectiveLevel, playerFactionId);
                reevaluateAllActiveSiegeVectors(data, effectiveLevel);
                RequestRegionMapPayload.notifyActiveMapTerminals(effectiveLevel);
            }
            data.setDirty();
            return nextStage;
        }

        // UNCLAIMED -> transfer any existing unclaimed activity for this faction
        Map<UUID, ClaimActivityBreakdown> unclaimedMap = data.unclaimedRegionActivityMap().remove(regionId);
        ClaimActivityBreakdown transferred = (unclaimedMap != null) ? unclaimedMap.get(playerFactionId) : null;
        float activity = (transferred != null) ? transferred.totalActivity() : 0.0F;
        ClaimStage nextStage = (activity >= ClaimActivityBreakdown.ACTIVITY_THRESHOLD)
                ? ClaimStage.FULL_CLAIM
                : ClaimStage.SEMI_OWNED;

        setRegionInternal(data, effectiveLevel, regionX, regionZ, Faction.HUMANITY, 20.0F, 20.0F,
                BaseTier.BASE_TIER_0, 0L, null, playerFactionId, nextStage, true, activity, now);

        if (nextStage == ClaimStage.SEMI_OWNED && transferred != null && transferred.totalActivity() > 0.0F) {
            data.semiOwnedRegionActivityMap().put(regionId, transferred);
        }

        if (effectiveLevel != null) {
            if (nextStage == ClaimStage.FULL_CLAIM) {
                notifyClaimUpgradedToFull(data, effectiveLevel, regionX, regionZ, playerFactionId);
            } else {
                notifySemiOwnedClaimed(data, effectiveLevel, regionX, regionZ, playerFactionId);
            }
            PlayerConstructionTracker.getInstance().onRegionClaimStageChanged(effectiveLevel, regionX, regionZ, playerFactionId, nextStage);
        }
        data.setDirty();
        return nextStage;
    }

    static void onActivityUpdated(RegionData data, ServerLevel level, int regionX, int regionZ, UUID playerFactionId, ClaimActivityBreakdown breakdown) {
        if (playerFactionId == null || breakdown == null) {
            return;
        }
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        long regionId = ChunkPos.asLong(regionX, regionZ);
        long now = (effectiveLevel != null) ? effectiveLevel.getGameTime() : 0L;
        float total = breakdown.totalActivity();
        RegionState existing = data.regionMap().get(regionId);

        if (existing != null && existing.owner() == Faction.HUMANITY) {
            if (!playerFactionId.equals(existing.playerFactionId()) || existing.claimStage() != ClaimStage.SEMI_OWNED) {
                return;
            }
            boolean promoted = existing.claimCoreInstalled() && total >= ClaimActivityBreakdown.ACTIVITY_THRESHOLD;
            ClaimStage nextStage = promoted ? ClaimStage.FULL_CLAIM : ClaimStage.SEMI_OWNED;
            if (promoted) {
                data.semiOwnedRegionActivityMap().remove(regionId);
            } else if (total > 0.0F) {
                data.semiOwnedRegionActivityMap().put(regionId, breakdown);
            } else {
                data.semiOwnedRegionActivityMap().remove(regionId);
            }
            data.regionMap().put(regionId, new RegionState(
                    existing.owner(), existing.stability(), existing.resistance(), existing.baseTier(),
                    existing.clusterId(), existing.baseAnchor(), existing.basePlaced(),
                    existing.playerFactionId(), existing.pendingTierUpgradeCleanup(),
                    nextStage, existing.claimCoreInstalled(), total, now));
            if (promoted) {
                ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(regionX, regionZ);
                if (effectiveLevel != null) {
                    notifyClaimUpgradedToFull(data, effectiveLevel, regionX, regionZ, playerFactionId);
                    PlayerConstructionTracker.getInstance().onRegionClaimStageChanged(effectiveLevel, regionX, regionZ, playerFactionId, ClaimStage.FULL_CLAIM);
                    reevaluateAllActiveSiegeVectors(data, effectiveLevel);
                    RequestRegionMapPayload.notifyActiveMapTerminals(effectiveLevel);
                }
            }
            data.setDirty();
            return;
        }

        if (total <= 0.0F) {
            Map<UUID, ClaimActivityBreakdown> map = data.unclaimedRegionActivityMap().get(regionId);
            if (map != null) {
                map.remove(playerFactionId);
                if (map.isEmpty()) {
                    data.unclaimedRegionActivityMap().remove(regionId);
                }
            }
            data.setDirty();
            return;
        }

        if (total >= ClaimActivityBreakdown.ACTIVITY_THRESHOLD) {
            data.unclaimedRegionActivityMap().remove(regionId);
            setRegionInternal(data, effectiveLevel, regionX, regionZ, Faction.HUMANITY, 20.0F, 20.0F,
                    BaseTier.BASE_TIER_0, 0L, null, playerFactionId,
                    ClaimStage.SEMI_OWNED, false, ClaimActivityBreakdown.ACTIVITY_THRESHOLD, now);
            if (effectiveLevel != null) {
                notifySemiOwnedClaimed(data, effectiveLevel, regionX, regionZ, playerFactionId);
            }
            return;
        }

        data.setDirty();
    }

    static boolean abandonSemiOwnedRegion(RegionData data, ServerLevel level, int regionX, int regionZ, UUID playerFactionId) {
        long regionId = ChunkPos.asLong(regionX, regionZ);
        RegionState state = data.regionMap().get(regionId);
        if (state == null || state.owner() != Faction.HUMANITY || state.claimStage() != ClaimStage.SEMI_OWNED) {
            return false;
        }
        if (playerFactionId == null || !playerFactionId.equals(state.playerFactionId())) {
            return false;
        }
        if (data.activeSiegeMap().containsKey(regionId)) {
            return false;
        }
        revertHumanityToUnclaimed(data, level, regionX, regionZ, playerFactionId, false);
        return true;
    }

    static boolean expireSemiOwnedRegion(RegionData data, ServerLevel level, int regionX, int regionZ) {
        long regionId = ChunkPos.asLong(regionX, regionZ);
        RegionState state = data.regionMap().get(regionId);
        if (state == null || state.owner() != Faction.HUMANITY
                || state.claimStage() != ClaimStage.SEMI_OWNED
                || state.claimCoreInstalled()
                || data.activeSiegeMap().containsKey(regionId)) {
            return false;
        }
        revertHumanityToUnclaimed(data, level, regionX, regionZ, state.playerFactionId(), true);
        return true;
    }

    private static void revertHumanityToUnclaimed(RegionData data, ServerLevel level, int regionX, int regionZ, UUID oldPfId, boolean expiredByDecay) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        unclaim(data, effectiveLevel, regionX, regionZ);
        if (effectiveLevel != null) {
            PlayerConstructionTracker.getInstance().onRegionOwnershipChanged(
                    effectiveLevel, regionX, regionZ, Faction.HUMANITY, oldPfId, Faction.UNCLAIMED, null);
            if (oldPfId != null) {
                PlayerClaimManager.syncWarReadyIfChanged(effectiveLevel, oldPfId);
                String logKey = expiredByDecay ? "log.terrafront.claim.decayed" : "log.terrafront.claim.abandoned";
                String chatKey = expiredByDecay ? "chat.terrafront.claim.decayed" : "chat.terrafront.claim.abandoned";
                data.recordIntelEntry(effectiveLevel, Component.translatable(logKey, regionX, regionZ), java.util.Set.of(oldPfId));
                com.terrafront.util.TerrafrontMessages.sendChatToFactions(
                        effectiveLevel, java.util.List.of(oldPfId), chatKey, regionX, regionZ);
            }
            RequestRegionMapPayload.notifyActiveMapTerminals(effectiveLevel);
        }
    }

    static void setClaimStageAdmin(RegionData data, ServerLevel level, int regionX, int regionZ, UUID playerFactionId, ClaimStage stage) {
        ServerLevel effectiveLevel = (level != null) ? level : data.boundLevel();
        long now = (effectiveLevel != null) ? effectiveLevel.getGameTime() : 0L;
        if (stage == null || stage == ClaimStage.NONE) {
            long regionId = ChunkPos.asLong(regionX, regionZ);
            RegionState existing = data.regionMap().get(regionId);
            UUID oldPfId = existing != null ? existing.playerFactionId() : null;
            unclaim(data, effectiveLevel, regionX, regionZ);
            if (effectiveLevel != null && oldPfId != null) {
                PlayerClaimManager.syncWarReadyIfChanged(effectiveLevel, oldPfId);
            }
            return;
        }
        if (playerFactionId == null) {
            return;
        }
        boolean core = (stage == ClaimStage.FULL_CLAIM);
        float activity = ClaimActivityBreakdown.ACTIVITY_THRESHOLD;
        setRegionInternal(data, effectiveLevel, regionX, regionZ, Faction.HUMANITY, 20.0F, 20.0F,
                BaseTier.BASE_TIER_0, 0L, null, playerFactionId, stage, core, activity, now);
        if (effectiveLevel != null) {
            PlayerConstructionTracker.getInstance().onRegionClaimStageChanged(effectiveLevel, regionX, regionZ, playerFactionId, stage);
        }
    }

    static void setClaimActivityAdmin(RegionData data, ServerLevel level, int regionX, int regionZ, UUID playerFactionId, float activity) {
        if (playerFactionId == null) {
            return;
        }
        float clamped = Math.clamp(activity, 0.0F, ClaimActivityBreakdown.ACTIVITY_THRESHOLD);
        ClaimActivityBreakdown breakdown = ClaimActivityBreakdown.fromScalar(clamped);
        long regionId = ChunkPos.asLong(regionX, regionZ);
        RegionState state = data.regionMap().get(regionId);
        if (state != null && state.owner() == Faction.HUMANITY && playerFactionId.equals(state.playerFactionId())) {
            onActivityUpdated(data, level, regionX, regionZ, playerFactionId, breakdown);
            return;
        }
        Region raw = data.regionAt(regionX, regionZ);
        if (raw.owner() == Faction.UNCLAIMED) {
            data.unclaimedRegionActivityMap()
                    .computeIfAbsent(regionId, k -> new HashMap<>())
                    .put(playerFactionId, breakdown);
            onActivityUpdated(data, level, regionX, regionZ, playerFactionId, breakdown);
        }
    }

    private static void notifySemiOwnedClaimed(RegionData data, ServerLevel level, int rx, int rz, UUID pfId) {
        Component factionName = Faction.HUMANITY.displayName();
        PlayerFaction pf = PlayerFactionData.get(level).getFactionById(pfId);
        if (pf != null) {
            factionName = Component.literal(pf.getName());
        }
        data.addLog(level, rx, rz, Component.translatable("log.terrafront.claim.semi_owned", factionName, rx, rz));
        com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, java.util.List.of(pfId),
                "chat.terrafront.claim.semi_owned", rx, rz);
    }

    private static void notifyClaimUpgradedToFull(RegionData data, ServerLevel level, int rx, int rz, UUID pfId) {
        Component factionName = Faction.HUMANITY.displayName();
        PlayerFaction pf = PlayerFactionData.get(level).getFactionById(pfId);
        if (pf != null) {
            factionName = Component.literal(pf.getName());
        }
        data.addLog(level, rx, rz, Component.translatable("log.terrafront.claim.full_claim", factionName, rx, rz));
        RegionData.broadcastTitleToFactions(level,
                Component.translatable("title.terrafront.claim.full_claim"),
                Component.translatable("subtitle.terrafront.claim.full_claim", rx, rz),
                pfId);
        com.terrafront.util.TerrafrontMessages.sendChatToFactions(level, java.util.List.of(pfId),
                "chat.terrafront.claim.full_claim", rx, rz);
    }

    static void unclaim(RegionData data, ServerLevel level, int regionX, int regionZ) {
        long regionId = ChunkPos.asLong(regionX, regionZ);
        RegionData.failedHqUpgradeAnchors().remove(regionId);
        data.activeSiegeMap().remove(regionId);
        data.unclaimedRegionActivityMap().remove(regionId);
        data.semiOwnedRegionActivityMap().remove(regionId);
        data.cancelReinforcement(regionX, regionZ);
        data.regionMap().put(regionId, new RegionState(Faction.UNCLAIMED, 0.0F, 0.0F, BaseTier.BASE_TIER_0, 0L, null, false, null, false, ClaimStage.NONE, false, 0.0F, 0L));
        ProceduralRegionGenerator.getInstance().invalidateFullStateCacheAround(regionX, regionZ);
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                data.subRegionMap().put(RegionData.subRegionKey(regionX, regionZ, sx, sz),
                        new SubRegionState(Faction.UNCLAIMED, 0.0F, false, 0L, null));
            }
        }
        if (level != null) {
            reevaluateAllActiveSiegeVectors(data, level);
        }
        data.setDirty();
    }

    static void revertRegionSubRegionsToOwner(RegionData data, int regionX, int regionZ) {
        Region region = data.regionAt(regionX, regionZ);
        long clusterId = (region.owner() == Faction.HUMANITY) ? 0L : region.clusterId();
        for (int sx = 0; sx <= 1; sx++) {
            for (int sz = 0; sz <= 1; sz++) {
                data.subRegionMap().put(RegionData.subRegionKey(regionX, regionZ, sx, sz),
                        new SubRegionState(region.owner(), region.stability(), false, clusterId, region.playerFactionId()));
            }
        }
        data.setDirty();
    }

    static void cancelReinforcement(RegionData data, int regionX, int regionZ) {
        long key = ChunkPos.asLong(regionX, regionZ);
        if (data.activeReinforcementMap().remove(key) != null) {
            data.setDirty();
        }
    }

    static void checkAndExecuteGambit(RegionData data, ServerLevel level, int claimedRegionX, int claimedRegionZ) {
        List<Long> resolvedTargetIds = new ArrayList<>();

        for (Map.Entry<Long, SiegeCampaign> entry : data.activeSiegeMap().entrySet()) {
            SiegeCampaign campaign = entry.getValue();
            if (campaign.attacker() != Faction.HUMANITY) {
                for (SourcePos src : campaign.sources()) {
                    if (src.x() == claimedRegionX && src.z() == claimedRegionZ) {
                        resolvedTargetIds.add(entry.getKey());
                        break;
                    }
                }
            }
        }

        if (!resolvedTargetIds.isEmpty()) {
            for (long targetId : resolvedTargetIds) {
                SiegeCampaign campaign = data.activeSiegeMap().get(targetId);
                if (campaign != null) {
                    int targetX = campaign.targetRegionX();
                    int targetZ = campaign.targetRegionZ();

                    setRegionSiege(data, targetX, targetZ, false);
                    revertRegionSubRegionsToOwner(data, targetX, targetZ);
                    ActiveCampaignMissionManager.clearCampaign(level, targetX, targetZ);
                    if (level != null) {
                        SubregionPatrolManager.onRegionCaptured(level, targetX, targetZ);
                    }

                    data.addLog(level, claimedRegionX, claimedRegionZ, targetX, targetZ,
                            Component.translatable("log.terrafront.staging_captured",
                                    claimedRegionX, claimedRegionZ, targetX, targetZ));

                    Terrafront.LOGGER.info("Staging region captured: Region ({}, {}). Siege defense cleared for Region ({}, {}).",
                            claimedRegionX, claimedRegionZ, targetX, targetZ);
                }
            }
            RequestRegionMapPayload.notifyActiveMapTerminals(level);
        }
    }

    static void reevaluateAllActiveSiegeVectors(RegionData data, ServerLevel level) {
        if (level == null || data.activeSiegeMap().isEmpty()) {
            return;
        }

        List<Long> siegesToCancel = new ArrayList<>();
        Map<Long, SiegeCampaign> updatedSieges = new HashMap<>();

        for (Map.Entry<Long, SiegeCampaign> entry : data.activeSiegeMap().entrySet()) {
            SiegeCampaign campaign = entry.getValue();
            int trx = campaign.targetRegionX();
            int trz = campaign.targetRegionZ();

            if (campaign.attacker() == Faction.HUMANITY) {
                UUID attackerPfId = campaign.attackerPlayerFactionId();

                List<SourcePos> currentValidSources = new ArrayList<>();
                int[][] offsets = { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };
                for (int[] off : offsets) {
                    int nx = trx + off[0];
                    int nz = trz + off[1];
                    Region neighbor = data.regionAt(nx, nz);
                    boolean validEdge = (attackerPfId == null)
                            ? (neighbor.owner() == Faction.HUMANITY)
                            : RegionTopologyService.hasFriendlyBorderEdge(data, trx, trz, nx, nz, attackerPfId);
                    if (validEdge) {
                        currentValidSources.add(new SourcePos(nx, nz));
                    }
                }

                if (currentValidSources.isEmpty()) {
                    siegesToCancel.add(entry.getKey());
                } else {
                    boolean changed = currentValidSources.size() != campaign.sources().size();
                    if (!changed) {
                        for (SourcePos s : currentValidSources) {
                            if (!campaign.sources().contains(s)) {
                                changed = true;
                                break;
                            }
                        }
                    }
                    if (changed) {
                        long newDuration = campaign.isFieldBattle()
                                ? campaign.durationTicks()
                                : RegionBalanceCalculator.calculateAttackDurationTicks(data, trx, trz, currentValidSources);
                        updatedSieges.put(entry.getKey(),
                                campaign.withSourcesEncircledAndDuration(currentValidSources, false, newDuration));
                    }
                }
            } else {
                List<SourcePos> currentValidSources = new ArrayList<>();
                int[][] offsets = { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };
                for (int[] off : offsets) {
                    int nx = trx + off[0];
                    int nz = trz + off[1];
                    Region srcReg = data.regionAt(nx, nz);
                    if (srcReg.owner() == campaign.attacker()) {
                        SourcePos sp = new SourcePos(nx, nz);
                        if (campaign.sources().contains(sp) || !currentValidSources.contains(sp)) {
                            currentValidSources.add(sp);
                        }
                    }
                }
                if (currentValidSources.isEmpty()) {
                    siegesToCancel.add(entry.getKey());
                } else {
                    Region targetReg = data.regionAt(trx, trz);
                    boolean newEncircled = (targetReg.owner() == Faction.HUMANITY)
                            && RegionTopologyService.isEncircledByAI(data, trx, trz);
                    boolean sourcesChanged = currentValidSources.size() != campaign.sources().size();
                    if (!sourcesChanged) {
                        for (SourcePos s : currentValidSources) {
                            if (!campaign.sources().contains(s)) {
                                sourcesChanged = true;
                                break;
                            }
                        }
                    }
                    if (sourcesChanged || newEncircled != campaign.encircled()) {
                        long newDuration = sourcesChanged
                                ? RegionBalanceCalculator.calculateDefenseDurationTicks(data, trx, trz, currentValidSources)
                                : campaign.durationTicks();
                        updatedSieges.put(entry.getKey(),
                                campaign.withSourcesEncircledAndDuration(currentValidSources, newEncircled, newDuration));
                    }
                }
            }
        }

        boolean anyChanges = false;
        for (long key : siegesToCancel) {
            SiegeCampaign campaign = data.activeSiegeMap().remove(key);
            if (campaign != null) {
                int trx = campaign.targetRegionX();
                int trz = campaign.targetRegionZ();
                setRegionSiege(data, trx, trz, false);
                ActiveCampaignMissionManager.clearCampaign(level, trx, trz);
                revertRegionSubRegionsToOwner(data, trx, trz);
                SubregionPatrolManager.onRegionCaptured(level, trx, trz);
                if (campaign.isFieldBattle()) {
                    FieldBattleManager.clearHudForFieldBattle(level, trx, trz, campaign.attackerPlayerFactionId(), campaign.defenderPlayerFactionId());
                }
                data.addLog(level, trx, trz, Component.translatable("log.terrafront.attack_collapsed_staging", trx, trz));
                anyChanges = true;
            }
        }

        for (Map.Entry<Long, SiegeCampaign> update : updatedSieges.entrySet()) {
            data.activeSiegeMap().put(update.getKey(), update.getValue());
            anyChanges = true;
        }

        for (Map.Entry<Long, SiegeCampaign> update : updatedSieges.entrySet()) {
            SiegeCampaign updated = update.getValue();
            if (!updated.isFieldBattle() && updated.attacker() != Faction.HUMANITY
                    && RegionTopologyService.isDefenseWon(data, updated.targetRegionX(), updated.targetRegionZ())) {
                concludeDefenseVictory(data, level, updated.targetRegionX(), updated.targetRegionZ());
            }
        }

        if (anyChanges) {
            data.setDirty();
            RequestRegionMapPayload.notifyActiveMapTerminals(level);
        }
    }
}
