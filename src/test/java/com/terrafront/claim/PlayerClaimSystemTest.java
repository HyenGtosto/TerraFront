package com.terrafront.claim;

import com.terrafront.region.RegionBalanceCalculatorTestBridge;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerClaimSystemTest {

    @Test
    void spawnSuppressionCurveMatchesSpec() {
        assertEquals(0.0F, NaturalSpawnSuppressionHandler.calculateSuppressionChance(0.0F), 1e-4F);
        assertEquals(0.25F, NaturalSpawnSuppressionHandler.calculateSuppressionChance(10.0F), 1e-4F);
        assertEquals(0.50F, NaturalSpawnSuppressionHandler.calculateSuppressionChance(20.0F), 1e-4F);
        assertEquals(0.75F, NaturalSpawnSuppressionHandler.calculateSuppressionChance(50.0F), 1e-4F);
        assertEquals(1.0F, NaturalSpawnSuppressionHandler.calculateSuppressionChance(80.0F), 1e-4F);
        assertEquals(1.0F, NaturalSpawnSuppressionHandler.calculateSuppressionChance(100.0F), 1e-4F);
    }

    @Test
    void twentyFiveSandbagsOnlyGrantTwoAndHalfPoints() {
        ClaimActivityBreakdown b = ClaimActivityBreakdown.empty();
        for (int i = 0; i < 25; i++) {
            b.addBuild(ClaimActivityBreakdown.BUILD_POINTS_PER_BLOCK);
        }
        assertEquals(2.5F, b.buildPoints(), 1e-4F);
        assertEquals(2.5F, b.totalActivity(), 1e-4F);
        assertFalse(b.isThresholdMet());
    }

    @Test
    void categoryCapsPreventSingleCategoryClaiming() {
        ClaimActivityBreakdown b = ClaimActivityBreakdown.empty();
        for (int i = 0; i < 500; i++) b.addPresence(ClaimActivityBreakdown.PRESENCE_POINTS_PER_SAMPLE);
        assertEquals(50.0F, b.presencePoints(), 1e-4F);
        assertFalse(b.isThresholdMet());

        for (int i = 0; i < 1000; i++) b.addBuild(ClaimActivityBreakdown.BUILD_POINTS_PER_BLOCK);
        assertEquals(35.0F, b.buildPoints(), 1e-4F);
        assertFalse(b.isThresholdMet());

        for (int i = 0; i < 100; i++) b.addCombat(ClaimActivityBreakdown.COMBAT_POINTS_PER_KILL);
        assertEquals(25.0F, b.combatPoints(), 1e-4F);

        // Total is strictly capped at 100.0F (never 300 or sum 110)
        assertEquals(100.0F, b.totalActivity(), 1e-4F);
        assertTrue(b.isThresholdMet());
    }

    @Test
    void utilityStationsEnforcePerTypeCapsAndUndoSymmetry() {
        ClaimActivityBreakdown b = ClaimActivityBreakdown.empty();
        assertTrue(b.addUtility(ClaimActivityBreakdown.KEY_BED));
        assertFalse(b.addUtility(ClaimActivityBreakdown.KEY_BED)); // max 1
        assertEquals(8.0F, b.utilityPoints(), 1e-4F);

        assertTrue(b.addUtility(ClaimActivityBreakdown.KEY_CRAFTING_TABLE));
        assertFalse(b.addUtility(ClaimActivityBreakdown.KEY_CRAFTING_TABLE)); // max 1
        assertEquals(11.0F, b.utilityPoints(), 1e-4F);

        assertTrue(b.addUtility(ClaimActivityBreakdown.KEY_FURNACE));
        assertTrue(b.addUtility(ClaimActivityBreakdown.KEY_FURNACE));
        assertFalse(b.addUtility(ClaimActivityBreakdown.KEY_FURNACE)); // max 2
        assertEquals(17.0F, b.utilityPoints(), 1e-4F);

        for (int i = 0; i < 4; i++) assertTrue(b.addUtility(ClaimActivityBreakdown.KEY_STORAGE));
        assertFalse(b.addUtility(ClaimActivityBreakdown.KEY_STORAGE)); // max 4
        assertEquals(23.0F, b.utilityPoints(), 1e-4F);

        // Advanced stations cap at 9.0 total and total utility caps at 30.0
        assertTrue(b.addUtility("adv:anvil"));
        assertTrue(b.addUtility("adv:enchanting_table"));
        assertTrue(b.addUtility("adv:brewing_stand")); // 23 + 9 = 32 -> clamped to 30
        assertFalse(b.addUtility("adv:smithing_table"));
        assertEquals(30.0F, b.utilityPoints(), 1e-4F);

        // Breaking bed reverts its 8 points accurately
        assertTrue(b.deductUtility(ClaimActivityBreakdown.KEY_BED));
        assertEquals(24.0F, b.utilityPoints(), 1e-4F); // 3+6+6+9 = 24
    }

    @Test
    void activityBreakdownRoundTripsThroughNbt() {
        ClaimActivityBreakdown original = ClaimActivityBreakdown.empty();
        original.addPresence(12.5F);
        original.addBuild(4.2F);
        original.addCombat(3.0F);
        original.addUtility(ClaimActivityBreakdown.KEY_BED);
        original.addUtility(ClaimActivityBreakdown.KEY_STORAGE);

        CompoundTag tag = original.toNbt();
        ClaimActivityBreakdown loaded = ClaimActivityBreakdown.fromNbt(tag);

        assertEquals(original.presencePoints(), loaded.presencePoints(), 1e-4F);
        assertEquals(original.buildPoints(), loaded.buildPoints(), 1e-4F);
        assertEquals(original.combatPoints(), loaded.combatPoints(), 1e-4F);
        assertEquals(original.utilityPoints(), loaded.utilityPoints(), 1e-4F);
        assertEquals(original.totalActivity(), loaded.totalActivity(), 1e-4F);
    }

    @Test
    void humanityEffectiveStatsMatchFullClaimScaling() {
        assertEquals(20.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.SEMI_OWNED, 4, 6, true), 1e-4F);
        assertEquals(20.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.SEMI_OWNED, 4, 6, false), 1e-4F);
        assertEquals(20.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 0, 0, true), 1e-4F);
        assertEquals(40.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 4, 0, true), 1e-4F);
        assertEquals(80.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 4, 4, true), 1e-4F);
        assertEquals(80.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 0, 6, true), 1e-4F);
        assertEquals(100.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 4, 6, true), 1e-4F);
        assertEquals(60.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 4, 4, false), 1e-4F);
        assertEquals(70.0F, RegionBalanceCalculatorTestBridge.humanityStat(20.0F, ClaimStage.FULL_CLAIM, 4, 6, false), 1e-4F);
    }

    @Test
    void semiOwnedDecayOnlyAppliesWithoutCoreAndOutsideSiege() {
        long decay = PlayerClaimManager.SEMI_OWNED_DECAY_TICKS;
        assertFalse(PlayerClaimManager.shouldDecaySemiOwned(ClaimStage.SEMI_OWNED, false, false, 0L, decay - 1L, decay));
        assertTrue(PlayerClaimManager.shouldDecaySemiOwned(ClaimStage.SEMI_OWNED, false, false, 0L, decay, decay));
        assertFalse(PlayerClaimManager.shouldDecaySemiOwned(ClaimStage.SEMI_OWNED, true, false, 0L, decay * 5L, decay));
        assertFalse(PlayerClaimManager.shouldDecaySemiOwned(ClaimStage.SEMI_OWNED, false, true, 0L, decay * 5L, decay));
        assertFalse(PlayerClaimManager.shouldDecaySemiOwned(ClaimStage.FULL_CLAIM, false, false, 0L, decay * 5L, decay));
    }
}
