package com.terrafront.region;

import com.terrafront.core.TerrafrontDifficultyHelper;

import com.terrafront.Terrafront;
import com.terrafront.ai.AIAttackManager;
import com.terrafront.claim.PlayerConstructionTracker;
import com.terrafront.region.RegionData.Region;
import com.terrafront.region.RegionData.RegionState;
import com.terrafront.region.RegionData.SiegeCampaign;
import com.terrafront.region.RegionData.SourcePos;
import com.terrafront.region.army.ClusterArmy;
import com.terrafront.region.generator.ProceduralRegionGenerator;
import com.terrafront.region.strength.RegionalStrengthCalculator;
import java.util.List;
import net.minecraft.server.level.ServerLevel;

/**
 * Pure domain calculations for effective resistance/stability, domino collapse thresholds,
 * war durations, reinforcement durations, and conquered base-tier qualification.
 */
final class RegionBalanceCalculator {
    private RegionBalanceCalculator() {}

    static float calculateArmyStatBoost(RegionData data, int regionX, int regionZ, Faction owner, boolean resistance) {
        if (owner == null || !owner.isAI()) {
            return 0.0F;
        }
        ClusterArmy army = data.getArmyAt(regionX, regionZ);
        if (army == null || army.faction() != owner) {
            return 0.0F;
        }
        // Pure read: decapitation state is updated explicitly when parent HQs change hands
        boolean parentDestroyed = army.hqDestroyed();
        if (!parentDestroyed) {
            RegionState hqState = data.getRawOrSavedRegionState(army.parentHqX(), army.parentHqZ());
            if (hqState.owner() != owner || hqState.baseTier() != BaseTier.BASE_TIER_2) {
                parentDestroyed = true;
            }
        }
        if (parentDestroyed) {
            return resistance ? ClusterArmy.DECAPITATED_RESISTANCE_BOOST : ClusterArmy.DECAPITATED_STABILITY_BOOST;
        }
        return resistance ? army.getResistanceBoost() : army.getStabilityBoost();
    }

    static BaseTier determineBaseTierForConqueredRegion(
            RegionData data, ServerLevel level, int regionX, int regionZ, Faction faction, long attackerClusterId) {
        if (faction == Faction.UNCLAIMED) {
            return BaseTier.BASE_TIER_0;
        }

        long startNano = System.nanoTime();
        ServerLevel targetLevel = (level != null) ? level : data.boundLevel();
        long targetClusterId = attackerClusterId;

        // Count nearby same-cluster regions owned by the conquering faction (MD <= 2)
        int sameClusterRegionCount = 0;
        boolean hasNearbyBaseInCluster = false;
        int radius = 2;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > radius) continue;

                int nx = regionX + dx;
                int nz = regionZ + dz;
                RegionState neighbor = data.rawOrSavedRegionStateForBaseDet(targetLevel, nx, nz);

                if (neighbor.owner() == faction && (targetClusterId == 0L || neighbor.clusterId() == targetClusterId)) {
                    sameClusterRegionCount++;
                    if (dx != 0 || dz != 0) {
                        if (neighbor.baseTier() == BaseTier.BASE_TIER_1 || neighbor.baseTier() == BaseTier.BASE_TIER_2 || neighbor.baseTier() == BaseTier.BASE_TIER_3) {
                            hasNearbyBaseInCluster = true;
                        }
                    }
                }
            }
        }

        long elapsedMs = (System.nanoTime() - startNano) / 1_000_000L;
        Terrafront.LOGGER.info("[PERF AI] Conquered base determination for Region ({}, {}) completed in {} ms (13 neighbor raw states evaluated, 0 strength calculations)",
                regionX, regionZ, elapsedMs);

        if (sameClusterRegionCount >= 3 && !hasNearbyBaseInCluster) {
            long seed = (targetLevel != null) ? targetLevel.getSeed() : 0L;
            if (targetLevel == null || ProceduralRegionGenerator.getInstance()
                    .resolveBasePlacement(targetLevel, seed, regionX, regionZ, BaseTier.BASE_TIER_1).baseTier() == BaseTier.BASE_TIER_1) {
                return BaseTier.BASE_TIER_1;
            }
        }

        return BaseTier.BASE_TIER_0;
    }

    static int calculateDominoThreshold(RegionData data, int regionX, int regionZ) {
        Region region = data.regionAt(regionX, regionZ);
        SiegeCampaign siege = data.getSiege(regionX, regionZ);

        if (region.owner() == Faction.HUMANITY || (siege != null && siege.attacker() != Faction.HUMANITY)) {
            if (siege == null) {
                return 2;
            }
            boolean armyAttacking = false;
            boolean intactArmyAttacking = false;
            if (siege.sources() != null) {
                for (SourcePos src : siege.sources()) {
                    ClusterArmy srcArmy = data.getArmyAt(src.x(), src.z());
                    if (srcArmy != null && srcArmy.faction() == siege.attacker()) {
                        armyAttacking = true;
                        if (!srcArmy.hqDestroyed()) {
                            intactArmyAttacking = true;
                        }
                    }
                }
            }
            if (siege.encircled() || (siege.sources() != null && siege.sources().size() >= 3)) {
                return 4;
            } else if (siege.sources() != null && siege.sources().size() == 2) {
                return armyAttacking ? 4 : 3;
            } else {
                float attackerRes = 50.0F;
                if (siege.sources() != null && !siege.sources().isEmpty()) {
                    SourcePos src = siege.sources().get(0);
                    attackerRes = calculateEffectiveResistance(data, src.x(), src.z());
                }
                int baseThreshold = (attackerRes >= 65.0F) ? 3 :
                                    (attackerRes >= 40.0F) ? 2 : 1;
                if (intactArmyAttacking && attackerRes >= 75.0F) {
                    return 4;
                }
                if (armyAttacking) {
                    return Math.max(3, baseThreshold);
                }
                return baseThreshold;
            }
        } else {
            float effectiveStability = calculateEffectiveStability(data, regionX, regionZ);
            int threshold = (effectiveStability <= 30.0F) ? 1 :
                            (effectiveStability <= 52.0F) ? 2 :
                            (effectiveStability <= 75.0F) ? 3 : 4;
            return switch (region.baseTier()) {
                case BASE_TIER_3 -> 4;
                case BASE_TIER_2, BASE_TIER_1 -> Math.max(2, threshold);
                default -> threshold;
            };
        }
    }

    private static float calculateAttackerResistance(RegionData data, List<SourcePos> sources) {
        if (sources == null || sources.isEmpty()) {
            return 20.0F;
        }
        float maxRes = 0.0F;
        for (SourcePos src : sources) {
            maxRes = Math.max(maxRes, calculateEffectiveResistance(data, src.x(), src.z()));
        }
        float flankBonus = 5.0F * (sources.size() - 1);
        return Math.clamp(maxRes + flankBonus, 0.0F, 100.0F);
    }

    static long calculateAttackDurationTicks(RegionData data, int targetRX, int targetRZ, List<SourcePos> sources) {
        if (AIAttackManager.isTurboAttackTimer()) {
            return 200L; // 10 seconds in turbo mode
        }
        float attackerRes = calculateAttackerResistance(data, sources);
        float defenderStab = calculateEffectiveStability(data, targetRX, targetRZ);
        double minutes = TerrafrontDifficultyHelper.getAttackDurationMinutes(data, attackerRes, defenderStab);
        return Math.round(minutes * 60.0D * 20.0D);
    }

    public static final long WARHORN_DEFENSE_DELAY_TICKS = 5L * 60L * 20L; // +5 minutes (6000 ticks)

    static long applyWarhornDelayTicks(long baseTicks, boolean hasOperationalWarhornTower) {
        return hasOperationalWarhornTower ? baseTicks + WARHORN_DEFENSE_DELAY_TICKS : baseTicks;
    }

    static long calculateDefenseDurationTicks(RegionData data, int targetRX, int targetRZ, List<SourcePos> sources) {
        if (AIAttackManager.isTurboAttackTimer()) {
            return 200L; // 10 seconds in turbo mode
        }
        float attackerRes = calculateAttackerResistance(data, sources);
        float defenderStab = calculateEffectiveStability(data, targetRX, targetRZ);
        double minutes = TerrafrontDifficultyHelper.getDefenseDurationMinutes(data, defenderStab, attackerRes);
        long baseTicks = Math.round(minutes * 60.0D * 20.0D);
        boolean hasWarhorn = false;
        ServerLevel level = data.boundLevel();
        if (level != null && data.regionAt(targetRX, targetRZ).owner() == Faction.HUMANITY) {
            hasWarhorn = PlayerConstructionTracker.getInstance()
                    .hasOperationalWarhornTower(level, targetRX, targetRZ);
        }
        return applyWarhornDelayTicks(baseTicks, hasWarhorn);
    }

    static long calculateReinforcementDurationTicks(RegionData data, int regionX, int regionZ, Faction faction, BaseTier baseTier) {
        if (AIAttackManager.isTurboAttackTimer()) {
            return 400L; // 20 seconds in turbo mode
        }
        long baseTicks = 6L * 60L * 20L; // 6 minutes = 7,200 ticks
        int borderingAllies = RegionTopologyService.countBorderingAllies(data, regionX, regionZ, faction);
        long allyReduction = borderingAllies * (60L * 20L); // -1 minute per ally

        long baseTypeReduction = switch (baseTier) {
            case BASE_TIER_3 -> 60L * 20L; // -1 minute for Mega Base
            case BASE_TIER_2 -> 30L * 20L; // -30 seconds for Headquarters
            default -> 0L;
        };

        long finalTicks = baseTicks - allyReduction - baseTypeReduction;
        return TerrafrontDifficultyHelper.scaleReinforcementDurationTicks(data, finalTicks);
    }

    static RegionalStrengthCalculator.RegionalStrength calculateSurroundingBaseBoosts(
            RegionData data, int centerRX, int centerRZ, Faction faction) {
        if (faction == Faction.UNCLAIMED || faction == Faction.HUMANITY) {
            return new RegionalStrengthCalculator.RegionalStrength(0.0F, 0.0F);
        }

        float totalResBoost = 0.0F;
        float totalStabBoost = 0.0F;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;

                boolean isCardinal = (dx == 0 || dz == 0);
                RegionState neighbor = data.getRawOrSavedRegionState(centerRX + dx, centerRZ + dz);

                if (neighbor.owner() == faction) {
                    switch (neighbor.baseTier()) {
                        case BASE_TIER_3 -> {
                            if (isCardinal) {
                                totalResBoost += 20.0F;
                                totalStabBoost += 25.0F;
                            }
                        }
                        case BASE_TIER_2 -> {
                            if (isCardinal) {
                                totalResBoost += 10.0F;
                                totalStabBoost += 25.0F;
                            }
                        }
                        case BASE_TIER_1 -> {
                            totalResBoost += 20.0F;
                            totalStabBoost += 5.0F;
                        }
                        default -> {}
                    }
                }
            }
        }
        return new RegionalStrengthCalculator.RegionalStrength(totalResBoost, totalStabBoost);
    }

    static float calculateHumanityEffectiveStat(
            float baseValue,
            com.terrafront.claim.ClaimStage stage,
            int cardinalFullClaimNeighbors,
            int operationalFortifications,
            boolean resistance
    ) {
        return calculateHumanityEffectiveStat(baseValue, stage, cardinalFullClaimNeighbors, operationalFortifications, 0.0F, resistance);
    }

    static float calculateHumanityEffectiveStat(
            float baseValue,
            com.terrafront.claim.ClaimStage stage,
            int cardinalFullClaimNeighbors,
            int operationalFortifications,
            float upgradeBonus,
            boolean resistance
    ) {
        if (stage != com.terrafront.claim.ClaimStage.FULL_CLAIM) {
            return Math.clamp(baseValue, 0.0F, 100.0F);
        }
        int clampedNeighbors = Math.clamp(cardinalFullClaimNeighbors, 0, 4);
        int clampedTurrets = Math.clamp(operationalFortifications, 0, 6);
        float cohesionBoost = clampedNeighbors * 5.0F;
        float fortBoost = resistance ? (clampedTurrets * 10.0F) : (clampedTurrets * 5.0F);
        return Math.clamp(baseValue + cohesionBoost + fortBoost + upgradeBonus, 0.0F, 100.0F);
    }

    private static float calculateEffectiveStat(RegionData data, int regionX, int regionZ, boolean resistance) {
        Region region = data.regionAt(regionX, regionZ);
        if (region.owner() == Faction.UNCLAIMED) {
            return 0.0F;
        }
        float baseValue = resistance ? region.resistance() : region.stability();
        if (region.owner() == Faction.HUMANITY) {
            if (region.claimStage() != com.terrafront.claim.ClaimStage.FULL_CLAIM) {
                return Math.clamp(baseValue, 0.0F, 100.0F);
            }
            int cardinalFullClaims = 0;
            java.util.UUID ownerPfId = region.playerFactionId();
            int[][] offsets = new int[][] { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };
            for (int[] off : offsets) {
                RegionState neighbor = data.getRawOrSavedRegionState(regionX + off[0], regionZ + off[1]);
                if (neighbor != null
                        && neighbor.owner() == Faction.HUMANITY
                        && neighbor.claimStage() == com.terrafront.claim.ClaimStage.FULL_CLAIM
                        && java.util.Objects.equals(neighbor.playerFactionId(), ownerPfId)) {
                    cardinalFullClaims++;
                }
            }
            int opTurrets = 0;
            float upgradeBonus = 0.0F;
            ServerLevel level = data.boundLevel();
            if (level != null) {
                PlayerConstructionTracker tracker = PlayerConstructionTracker.getInstance();
                opTurrets = tracker.getOperationalFortificationCount(level, regionX, regionZ);
                upgradeBonus = resistance
                        ? tracker.getUpgradeResistanceBonus(level, regionX, regionZ)
                        : tracker.getUpgradeStabilityBonus(level, regionX, regionZ);
            }
            return calculateHumanityEffectiveStat(baseValue, region.claimStage(), cardinalFullClaims, opTurrets, upgradeBonus, resistance);
        }
        RegionalStrengthCalculator.RegionalStrength boosts = calculateSurroundingBaseBoosts(
                data, regionX, regionZ, region.owner());
        float boost = resistance ? boosts.resistance() : boosts.stability();
        float armyBoost = calculateArmyStatBoost(data, regionX, regionZ, region.owner(), resistance);
        return Math.clamp(baseValue + boost + armyBoost, 0.0F, 100.0F);
    }

    static float calculateEffectiveResistance(RegionData data, int regionX, int regionZ) {
        return calculateEffectiveStat(data, regionX, regionZ, true);
    }

    static float calculateEffectiveStability(RegionData data, int regionX, int regionZ) {
        return calculateEffectiveStat(data, regionX, regionZ, false);
    }
}
