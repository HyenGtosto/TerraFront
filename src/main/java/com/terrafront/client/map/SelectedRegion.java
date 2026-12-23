package com.terrafront.client.map;

import com.terrafront.network.RegionDetailsPayload;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.terrain.TerrainClassifier;
import com.terrafront.region.terrain.TerrainType;
import net.minecraft.core.BlockPos;

public record SelectedRegion(
        int regionX,
        int regionZ,
        int subX,
        int subZ,
        Faction owner,
        float stability,
        float resistance,
        BaseTier baseTier,
        boolean underSiege,
        boolean isVisited,
        long remainingSiegeTicks,
        int dominoThreshold,
        int reachableMask,
        boolean regionReachable,
        int existingSiegeMask,
        int conqueredMask,
        int lostMask,
        Faction attacker,
        boolean isAwaitingReinforcements,
        long reinforcementRemainingTicks,
        boolean isEncircled,
        BlockPos baseAnchor,
        long missionSeed,
        long baseSeed,
        String playerFactionName,
        String attackerFactionName,
        boolean isFieldBattle,
        float attackerProgress,
        float defenderProgress,
        boolean playerInFactionRegion,
        String terrainName,
        int subTerrainsPacked,
        int subElevationsPacked,
        long subMissionProfilesPacked,
        boolean hasArmy,
        int armyOrdinalIndex,
        int armyEpithetIndex,
        boolean readyToCollapse,
        com.terrafront.claim.ClaimStage claimStage,
        boolean claimCoreInstalled,
        float claimActivity,
        long semiOwnedDecayRemainingTicks,
        int spawnSuppressionPercent
) {
    public static SelectedRegion fromPayload(RegionDetailsPayload payload) {
        RegionDetailsPayload.RegionIdentity id = payload.identity();
        RegionDetailsPayload.SiegeStatus s = payload.siege();
        RegionDetailsPayload.FieldBattleStatus fb = payload.fieldBattle();
        RegionDetailsPayload.ArmyInfo army = payload.army();
        RegionDetailsPayload.TerrainInfo terrain = payload.terrain();
        RegionDetailsPayload.ClaimInfo claim = payload.claim();
        return new SelectedRegion(
                id.regionX(),
                id.regionZ(),
                id.subX(),
                id.subZ(),
                Faction.byId(id.factionId()),
                id.stability(),
                id.resistance(),
                BaseTier.byId(id.baseTierId()),
                s.underSiege(),
                id.isVisited(),
                s.remainingSiegeTicks(),
                s.dominoThreshold(),
                s.reachableMask(),
                s.regionReachable(),
                s.existingSiegeMask(),
                s.conqueredMask(),
                s.lostMask(),
                Faction.byId(s.attackerFactionId()),
                s.isAwaitingReinforcements(),
                s.reinforcementRemainingTicks(),
                s.isEncircled(),
                id.baseAnchor(),
                id.missionSeed(),
                id.baseSeed(),
                id.playerFactionName(),
                s.attackerFactionName(),
                fb.isFieldBattle(),
                fb.attackerProgress(),
                fb.defenderProgress(),
                id.playerInFactionRegion(),
                terrain.terrainName(),
                terrain.subTerrainsPacked(),
                terrain.subElevationsPacked(),
                terrain.subMissionProfilesPacked(),
                army.hasArmy(),
                army.armyOrdinalIndex(),
                army.armyEpithetIndex(),
                s.readyToCollapse(),
                com.terrafront.claim.ClaimStage.byId(claim.claimStageId()),
                claim.claimCoreInstalled(),
                claim.claimActivity(),
                claim.semiOwnedDecayRemainingTicks(),
                claim.spawnSuppressionPercent()
        );
    }

    public TerrainType getSubRegionTerrain(int subIndex) {
        int tOrd = (subTerrainsPacked >> (subIndex * 4)) & 0xF;
        TerrainType[] vals = TerrainType.values();
        return (tOrd < vals.length) ? vals[tOrd] : TerrainType.PLAINS;
    }

    public int getSubRegionElevation(int subIndex) {
        int elev = (subElevationsPacked >> (subIndex * 8)) & 0xFF;
        return elev > 0 ? elev : 68;
    }

    public TerrainType[] getSubRegionTerrains() {
        TerrainType[] res = new TerrainType[4];
        for (int i = 0; i < 4; i++) res[i] = getSubRegionTerrain(i);
        return res;
    }

    public int[] getSubRegionElevations() {
        int[] res = new int[4];
        for (int i = 0; i < 4; i++) res[i] = getSubRegionElevation(i);
        return res;
    }

    public TerrainClassifier.SubRegionMissionProfile[] getSubRegionMissionProfiles() {
        return TerrainClassifier.unpackSubRegionMissionProfiles(subMissionProfilesPacked);
    }

    public SelectedRegion withRemainingSiegeTicks(long newTicks) {
        return new SelectedRegion(regionX, regionZ, subX, subZ, owner, stability, resistance, baseTier, underSiege, isVisited, newTicks, dominoThreshold, reachableMask, regionReachable, existingSiegeMask, conqueredMask, lostMask, attacker, isAwaitingReinforcements, reinforcementRemainingTicks, isEncircled, baseAnchor, missionSeed, baseSeed, playerFactionName, attackerFactionName, isFieldBattle, attackerProgress, defenderProgress, playerInFactionRegion, terrainName, subTerrainsPacked, subElevationsPacked, subMissionProfilesPacked, hasArmy, armyOrdinalIndex, armyEpithetIndex, readyToCollapse, claimStage, claimCoreInstalled, claimActivity, semiOwnedDecayRemainingTicks, spawnSuppressionPercent);
    }

    public SelectedRegion withReinforcementRemainingTicks(long newReinfTicks) {
        return new SelectedRegion(regionX, regionZ, subX, subZ, owner, stability, resistance, baseTier, underSiege, isVisited, remainingSiegeTicks, dominoThreshold, reachableMask, regionReachable, existingSiegeMask, conqueredMask, lostMask, attacker, isAwaitingReinforcements, newReinfTicks, isEncircled, baseAnchor, missionSeed, baseSeed, playerFactionName, attackerFactionName, isFieldBattle, attackerProgress, defenderProgress, playerInFactionRegion, terrainName, subTerrainsPacked, subElevationsPacked, subMissionProfilesPacked, hasArmy, armyOrdinalIndex, armyEpithetIndex, readyToCollapse, claimStage, claimCoreInstalled, claimActivity, semiOwnedDecayRemainingTicks, spawnSuppressionPercent);
    }
}
