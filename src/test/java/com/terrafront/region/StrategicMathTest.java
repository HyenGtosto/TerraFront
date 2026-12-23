package com.terrafront.region;

import com.terrafront.core.TerrafrontDifficultyHelper;

import com.terrafront.region.RegionData.SiegeCampaign;
import com.terrafront.region.RegionData.SourcePos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Headless unit tests for Terrafront's pure strategic math, difficulty scaling, and frontier topology.
 */
class StrategicMathTest {

    @Test
    void encodeClusterIdAvoidsZeroSentinelAndSeparatesCoords() {
        long origin = RegionData.encodeClusterId(0, 0);
        assertNotEquals(0L, origin, "(0, 0) must never encode to the 0L unset sentinel");
        assertEquals(origin, RegionData.encodeClusterId(0, 0), "encodeClusterId must be deterministic");

        assertNotEquals(origin, RegionData.encodeClusterId(1, 0));
        assertNotEquals(origin, RegionData.encodeClusterId(0, 1));
        assertNotEquals(origin, RegionData.encodeClusterId(-1, -1));
    }

    @Test
    void terrafrontDifficultyHelperTimerBoundsUnderNormalDifficulty() {
        assertEquals(18.0D, TerrafrontDifficultyHelper.getAttackDurationMinutes(null, 50.0F, 50.0F), 1e-6);
        assertEquals(25.0D, TerrafrontDifficultyHelper.getAttackDurationMinutes(null, 100.0F, 0.0F), 1e-6);
        assertEquals(10.0D, TerrafrontDifficultyHelper.getAttackDurationMinutes(null, 0.0F, 100.0F), 1e-6);

        assertEquals(20.0D, TerrafrontDifficultyHelper.getDefenseDurationMinutes(null, 50.0F, 50.0F), 1e-6);
        assertEquals(30.0D, TerrafrontDifficultyHelper.getDefenseDurationMinutes(null, 100.0F, 0.0F), 1e-6);
        assertEquals(12.0D, TerrafrontDifficultyHelper.getDefenseDurationMinutes(null, 0.0F, 100.0F), 1e-6);

        assertEquals(TerrafrontDifficultyHelper.REINFORCEMENT_MIN_TICKS,
                TerrafrontDifficultyHelper.scaleReinforcementDurationTicks(null, 0L));
        assertEquals(TerrafrontDifficultyHelper.AI_MAX_SIEGES_MIN,
                TerrafrontDifficultyHelper.getMaxSimultaneousSieges(null, 0));
        assertEquals(0.05D, TerrafrontDifficultyHelper.getAiExpansionChance(null, -1.0D), 1e-6);
        assertEquals(1.0D, TerrafrontDifficultyHelper.getAiExpansionChance(null, 2.0D), 1e-6);
    }

    @Test
    void defenseFrontierProgressesFromAttackingBordersAndLostQuadrants() {
        RegionData data = new RegionData();
        long key = ChunkPos.asLong(0, 0);

        // Attacking from North (0, -1): only North subregions (sz=0 -> bits 0 and 1 -> 0b0011) are open initially
        data.activeSiegeMap().put(key, new SiegeCampaign(
                Faction.PILLAGER_CONQUERORS, 0, 0,
                List.of(new SourcePos(0, -1)), false,
                0L, 12000L, 0xF, 1L, null, null, 0.0F, 0.0F, false,
                0, 0));
        assertEquals(0b0011, RegionTopologyService.computeDefenseFrontierMask(data, 0, 0));

        // NW (bit 0) lost, NE (bit 1) defended -> SW (bit 2) opens via lost-neighbor adjacency; SE (bit 3) stays locked
        data.activeSiegeMap().put(key, new SiegeCampaign(
                Faction.PILLAGER_CONQUERORS, 0, 0,
                List.of(new SourcePos(0, -1)), false,
                0L, 12000L, 0xF, 1L, null, null, 0.0F, 0.0F, false,
                0b0010, 0b0001));
        assertEquals(0b0100, RegionTopologyService.computeDefenseFrontierMask(data, 0, 0));

        // All quadrants settled -> frontier is empty
        data.activeSiegeMap().put(key, new SiegeCampaign(
                Faction.PILLAGER_CONQUERORS, 0, 0,
                List.of(new SourcePos(0, -1)), false,
                0L, 12000L, 0xF, 1L, null, null, 0.0F, 0.0F, false,
                0b1110, 0b0001));
        assertEquals(0, RegionTopologyService.computeDefenseFrontierMask(data, 0, 0));
    }
}
