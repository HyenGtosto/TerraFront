package com.terrafront.region;

import com.terrafront.ai.strategy.PillagerAttackStrategy;
import com.terrafront.block.BuildingCoreType;
import com.terrafront.block.entity.BuildingCoreBlockEntity;
import com.terrafront.claim.ClaimStage;
import com.terrafront.mission.site.builder.MissionTemplatePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure headless unit tests for the 3 player region upgrade building core rules,
 * stat bonuses, dynamic food-fuel timer math, rear walking-level placement offsets,
 * Warhorn delay, and Watcher stealth multiplier.
 */
public class RegionUpgradeSystemsTest {

    @Test
    void upgradeStatBonusesMatchSpecification() {
        assertEquals(0.0F, BuildingCoreType.WARHORN_TOWER.resistanceBonus());
        assertEquals(20.0F, BuildingCoreType.WARHORN_TOWER.stabilityBonus());
        assertEquals(1, BuildingCoreType.WARHORN_TOWER.regionCap());

        assertEquals(10.0F, BuildingCoreType.WATCHER_TOWER.resistanceBonus());
        assertEquals(10.0F, BuildingCoreType.WATCHER_TOWER.stabilityBonus());
        assertEquals(1, BuildingCoreType.WATCHER_TOWER.regionCap());

        assertEquals(10.0F, BuildingCoreType.PATROL_BARRACKS.resistanceBonus());
        assertEquals(0.0F, BuildingCoreType.PATROL_BARRACKS.stabilityBonus());
        assertEquals(1, BuildingCoreType.PATROL_BARRACKS.subRegionCap());
        assertEquals(3, BuildingCoreType.PATROL_BARRACKS.regionCap());
    }

    @Test
    void humanityEffectiveStatsApplyUpgradeBonusesOnlyOnFullClaim() {
        float fullRes = RegionBalanceCalculator.calculateHumanityEffectiveStat(
                20.0F, ClaimStage.FULL_CLAIM, 0, 0, 40.0F, true);
        assertEquals(60.0F, fullRes);

        float fullStab = RegionBalanceCalculator.calculateHumanityEffectiveStat(
                20.0F, ClaimStage.FULL_CLAIM, 1, 0, 30.0F, false);
        assertEquals(55.0F, fullStab);

        float semiRes = RegionBalanceCalculator.calculateHumanityEffectiveStat(
                20.0F, ClaimStage.SEMI_OWNED, 4, 3, 40.0F, true);
        assertEquals(20.0F, semiRes);
    }

    @Test
    void foodFuelFormulaAndOperationalState() {
        // Bread: 5 nutrition, 6.0 saturation -> 5 + 3 = 8.0 -> 1600 ticks (80s)
        assertEquals(8.0F, BuildingCoreBlockEntity.computeFoodScore(5, 6.0F), 1.0E-4F);
        assertEquals(1600, BuildingCoreBlockEntity.computeFoodOperationTicks(5, 6.0F));

        // Steak: 8 nutrition, 12.8 saturation -> 8 + 6.4 = 14.4 -> 2880 ticks (144s)
        assertEquals(14.4F, BuildingCoreBlockEntity.computeFoodScore(8, 12.8F), 1.0E-4F);
        assertEquals(2880, BuildingCoreBlockEntity.computeFoodOperationTicks(8, 12.8F));

        // Saturation-only non-zero item accepted; zero nutrition & saturation rejected
        assertTrue(BuildingCoreBlockEntity.computeFoodOperationTicks(0, 2.0F) > 0);
        assertEquals(0, BuildingCoreBlockEntity.computeFoodOperationTicks(0, 0.0F));
        assertEquals(0, BuildingCoreBlockEntity.computeFoodOperationTicks(-1, 0.0F));

        // Operational requires PHASE_BUILT && !deactivated && (remaining > 0 || hasFood)
        assertTrue(BuildingCoreBlockEntity.isOperationalState(BuildingCoreBlockEntity.PHASE_BUILT, false, 1, false));
        assertTrue(BuildingCoreBlockEntity.isOperationalState(BuildingCoreBlockEntity.PHASE_BUILT, false, 0, true));
        assertFalse(BuildingCoreBlockEntity.isOperationalState(BuildingCoreBlockEntity.PHASE_BUILT, false, 0, false));
        assertFalse(BuildingCoreBlockEntity.isOperationalState(BuildingCoreBlockEntity.PHASE_BUILT, true, 1000, true));
        assertFalse(BuildingCoreBlockEntity.isOperationalState(BuildingCoreBlockEntity.PHASE_BLUEPRINT, false, 1000, true));
        assertFalse(BuildingCoreBlockEntity.isOperationalState(BuildingCoreBlockEntity.PHASE_BUILDING, false, 1000, true));
    }

    @Test
    void rearWalkingLevelCorePlacementMapsBackAcrossAllRotations() {
        BlockPos corePos = new BlockPos(100, 64, 200);
        for (BuildingCoreType type : BuildingCoreType.values()) {
            for (Rotation rot : Rotation.values()) {
                BlockPos min = BuildingCoreBlockEntity.computeStructureMinCorner(corePos, type, rot);
                assertEquals(corePos.getY() - 1, min.getY(),
                        type + " " + rot + ": y=0 floor pad must sit 1 block below core walking level");
                BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(min, type.size(), rot);
                BlockPos resolvedCore = MissionTemplatePlacer.transformLocalPos(
                        origin, type.coreLocalPos().getX(), type.coreLocalPos().getY(), type.coreLocalPos().getZ(), rot);
                assertEquals(corePos, resolvedCore,
                        type + " " + rot + ": coreLocalPos must map exactly onto corePos");
            }
        }
    }

    @Test
    void warhornDefenseDelayAndWatcherWeightMultiplier() {
        assertEquals(6000L, RegionBalanceCalculator.WARHORN_DEFENSE_DELAY_TICKS);
        assertEquals(18000L, RegionBalanceCalculator.applyWarhornDelayTicks(12000L, true));
        assertEquals(12000L, RegionBalanceCalculator.applyWarhornDelayTicks(12000L, false));
        assertEquals(0.85D, PillagerAttackStrategy.WATCHER_TARGET_WEIGHT_MULT, 1.0E-9);
    }

    @Test
    void coreTimingConstantsMatchApprovedValues() {
        assertEquals(20, BuildingCoreBlockEntity.AUTO_PATCH_INTERVAL_TICKS);
        assertEquals(1200, BuildingCoreBlockEntity.SQUAD_RESPAWN_TICKS);
        assertEquals(5, BuildingCoreBlockEntity.FOOD_SLOTS);
    }
}
