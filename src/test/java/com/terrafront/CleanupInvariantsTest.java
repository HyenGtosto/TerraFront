package com.terrafront;

import com.terrafront.ai.WallBreakerDistressManager;
import com.terrafront.ai.strategy.HQPos;
import com.terrafront.ai.strategy.StrategicConnectivityHelper;
import com.terrafront.mission.MissionDefinition;
import com.terrafront.mission.MissionType;
import com.terrafront.mission.ObjectiveType;
import com.terrafront.mission.SubRegionMission;
import com.terrafront.mission.WeightedMissionSelector;
import com.terrafront.region.BaseTier;
import com.terrafront.region.BiomeCategory;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.generator.GridClusterFactionGenerator;
import com.terrafront.region.terrain.TerrainClassifier;
import com.terrafront.region.terrain.TerrainType;
import com.terrafront.spawn.ManagedSquadLifecycle;
import com.terrafront.spawn.TerrainSpawnDoctrine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CleanupInvariantsTest {

    @Test
    void oceanAllowsNavalMissionsExcludingDamAndExcludesUniversalLand() {
        assertTrue(TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.RIVER_FISHING_VESSEL, TerrainType.OCEAN) > 0.0);
        assertTrue(TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.RIVER_CARGO_BARGE, TerrainType.OCEAN) > 0.0);
        assertTrue(TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.RIVER_SHIPYARD, TerrainType.OCEAN) > 0.0);
        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.RIVER_DAM_DESTRUCTION, TerrainType.OCEAN));

        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.ELIMINATE_HOSTILES_EASY, TerrainType.OCEAN));
        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.ELIMINATE_HOSTILES_HARD, TerrainType.OCEAN));
        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.WARHORN_TOWER, TerrainType.OCEAN));
        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.ARTILLERY_BATTERY, TerrainType.OCEAN));
        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.STRONGPOINT_ASSAULT, TerrainType.OCEAN));
        assertEquals(0.0, TerrainSpawnDoctrine.getMissionWeightMultiplier(MissionType.OFFICER_HUNT, TerrainType.OCEAN));
    }

    @Test
    void badlandsNamingDoesNotBleedIntoUndead() {
        MissionDefinition checkpoint = new MissionDefinition(
                "desert_checkpoint",
                MissionType.DESERT_ROAD_CHECKPOINT,
                ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                5, 5,
                0.0f,
                List.of("BASIC"),
                "mission.terrafront.desert_road_checkpoint.name",
                "mission.terrafront.desert_road_checkpoint.desc"
        );
        TerrainClassifier.SubRegionMissionProfile badlands = new TerrainClassifier.SubRegionMissionProfile(TerrainType.BADLANDS, null, 100);

        SubRegionMission pillagerMission = WeightedMissionSelector.selectAndGenerate(
                List.of(checkpoint), checkpoint, 0, 0, 0, 0, Faction.PILLAGER_CONQUERORS,
                BaseTier.BASE_TIER_0, 30.0f, BiomeCategory.STANDARD, badlands, 68, 42L, new EnumMap<>(MissionType.class));
        assertEquals("mission.terrafront.badlands_road_checkpoint.name", pillagerMission.nameKey());

        SubRegionMission undeadMission = WeightedMissionSelector.selectAndGenerate(
                List.of(checkpoint), checkpoint, 0, 0, 0, 0, Faction.UNDEAD_HORDE,
                BaseTier.BASE_TIER_0, 30.0f, BiomeCategory.STANDARD, badlands, 68, 42L, new EnumMap<>(MissionType.class));
        assertEquals("mission.terrafront.desert_road_checkpoint.name", undeadMission.nameKey());
    }

    @Test
    void strandedTierZeroReturnsEmptyWhileTierOneConnects() {
        RegionData data = new RegionData();
        // Isolated 2-region BASE_TIER_0 pocket surrounded by UNCLAIMED
        data.setRegion(null, 10, 10, Faction.PILLAGER_CONQUERORS, 20, 20, BaseTier.BASE_TIER_0, 1L);
        data.setRegion(null, 11, 10, Faction.PILLAGER_CONQUERORS, 20, 20, BaseTier.BASE_TIER_0, 1L);
        Optional<HQPos> stranded = StrategicConnectivityHelper.findConnectedHQ(data, 10, 10, Faction.PILLAGER_CONQUERORS, null);
        assertTrue(stranded.isEmpty(), "Stranded BASE_TIER_0 pocket must return empty");

        // Adding a cardinal BASE_TIER_1 Outpost connects the component
        data.setRegion(null, 12, 10, Faction.PILLAGER_CONQUERORS, 50, 50, BaseTier.BASE_TIER_1, 1L);
        Optional<HQPos> connected = StrategicConnectivityHelper.findConnectedHQ(data, 10, 10, Faction.PILLAGER_CONQUERORS, null);
        assertTrue(connected.isPresent(), "BASE_TIER_1 must count as a valid connecting base");
        assertEquals(12, connected.get().x());
        assertEquals(10, connected.get().z());
    }

    @Test
    void encirclementAppliesOnlyPlayerVsAi() {
        RegionData data = new RegionData();
        // AI region surrounded by 3 AI allies and 1 HUMANITY -> NOT encircled by player
        data.setRegion(null, 0, 0, Faction.PILLAGER_CONQUERORS, 50, 50, BaseTier.BASE_TIER_1, 1L);
        data.setRegion(null, 1, 0, Faction.PILLAGER_CONQUERORS, 20, 20, BaseTier.BASE_TIER_0, 1L);
        data.setRegion(null, -1, 0, Faction.HUMANITY, 20, 20, BaseTier.BASE_TIER_0, 0L);
        data.setRegion(null, 0, 1, Faction.UNCLAIMED, 0, 0, BaseTier.BASE_TIER_0, 0L);
        data.setRegion(null, 0, -1, Faction.UNCLAIMED, 0, 0, BaseTier.BASE_TIER_0, 0L);
        assertFalse(data.isEncircledByPlayer(0, 0, Faction.PILLAGER_CONQUERORS));

        // Remove last AI ally -> now 0 AI allies + 1 HUMANITY border -> encircled by player
        data.setRegion(null, 1, 0, Faction.HUMANITY, 20, 20, BaseTier.BASE_TIER_0, 0L);
        assertTrue(data.isEncircledByPlayer(0, 0, Faction.PILLAGER_CONQUERORS));

        // HUMANITY region surrounded by 4 AI regions -> encircled by AI
        data.setRegion(null, 5, 5, Faction.HUMANITY, 20, 20, BaseTier.BASE_TIER_0, 0L);
        data.setRegion(null, 6, 5, Faction.PILLAGER_CONQUERORS, 20, 20, BaseTier.BASE_TIER_0, 2L);
        data.setRegion(null, 4, 5, Faction.PILLAGER_CONQUERORS, 20, 20, BaseTier.BASE_TIER_0, 2L);
        data.setRegion(null, 5, 6, Faction.UNDEAD_HORDE, 20, 20, BaseTier.BASE_TIER_0, 3L);
        data.setRegion(null, 5, 4, Faction.PILLAGER_CONQUERORS, 20, 20, BaseTier.BASE_TIER_0, 2L);
        assertTrue(data.isEncircledByAI(5, 5));
    }

    @Test
    void clusterNaturalDriftUsesMarginTwo() {
        int sep = GridClusterFactionGenerator.DEFAULT_SEPARATION;
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -2; cz <= 2; cz++) {
                int[] center = GridClusterFactionGenerator.getCanonicalCellCenter(12345L, cx, cz, sep, 1001L);
                int lx = center[0] - cx * sep;
                int lz = center[1] - cz * sep;
                assertTrue(lx >= 2 && lx <= 7, "Local X must lie in [2..7] for natural drift, got " + lx);
                assertTrue(lz >= 2 && lz <= 7, "Local Z must lie in [2..7] for natural drift, got " + lz);
            }
        }
    }

    @Test
    void encodeClusterKeyAndSmallHqCornerDeterminism() {
        boolean first = GridClusterFactionGenerator.shouldIncludeSmallHqCornerOutpost(999L, 3, -4);
        assertEquals(first, GridClusterFactionGenerator.shouldIncludeSmallHqCornerOutpost(999L, 3, -4));
        assertTrue(ChunkPos.asLong(0, 0) == 0L);
    }

    @Test
    void surgicalBreachNeverCarvesBelowFootYAndCoversHorizontalDoorway() {
        List<BlockPos> cardinal = WallBreakerDistressManager.computeSurgicalBreachPositions(new BlockPos(10, 65, 20), 65, 1.0D, 0.0D);
        assertEquals(27, cardinal.size());
        for (BlockPos pos : cardinal) {
            assertTrue(pos.getY() >= 65 && pos.getY() <= 67, "Cardinal breach must stay in [footY..footY+2], got Y=" + pos.getY());
            assertTrue(pos.getX() >= 10 && pos.getX() <= 12, "Cardinal depth must advance along +X, got X=" + pos.getX());
            assertTrue(pos.getZ() >= 19 && pos.getZ() <= 21, "Cardinal width must span +-1 along Z, got Z=" + pos.getZ());
        }

        List<BlockPos> diagonal = WallBreakerDistressManager.computeSurgicalBreachPositions(new BlockPos(0, 64, 0), 66, 1.0D, 1.0D);
        assertFalse(diagonal.isEmpty());
        for (BlockPos pos : diagonal) {
            assertTrue(pos.getY() >= 66 && pos.getY() <= 68, "Diagonal breach must clamp floor to minFootY=66, got Y=" + pos.getY());
        }
    }

    @Test
    void wallBreakerRespawnCooldownIsOneMinute() {
        assertEquals(1200L, WallBreakerDistressManager.RESPAWN_COOLDOWN_TICKS);
    }

    @Test
    void chaseLeashStateEnforcesHardSoftAndDirectHurtBypass() {
        ManagedSquadLifecycle.ChaseLeashState leash = new ManagedSquadLifecycle.ChaseLeashState();
        // Inside both soft & hard leash -> allowed
        assertFalse(leash.shouldSuppressTargetAcquisition(false, 100L, true, true));
        // Outside hard leash -> always suppressed even if directly hurt
        assertTrue(leash.shouldSuppressTargetAcquisition(true, 100L, false, false));
        // Outside soft leash (inside hard leash) -> suppressed unless directly hurt within 40 ticks
        assertTrue(leash.shouldSuppressTargetAcquisition(false, 100L, false, true));
        assertFalse(leash.shouldSuppressTargetAcquisition(true, 100L, false, true));
    }

    @Test
    void monotonicBestDistanceDoesNotResetOnWallJostling() {
        double threshold = WallBreakerDistressManager.NET_CLOSING_PROGRESS_THRESHOLD;
        assertFalse(WallBreakerDistressManager.hasNetClosingProgress(null, 10.0D, threshold));
        // Mob pushed back 0.6m then returning 0.6m stays stalled against best distance (10.0m)
        assertFalse(WallBreakerDistressManager.hasNetClosingProgress(10.0D, 10.6D, threshold));
        assertFalse(WallBreakerDistressManager.hasNetClosingProgress(10.0D, 9.4D, threshold));
        // Genuine net progress >= 1.0m closer than best distance resets stall tracking
        assertTrue(WallBreakerDistressManager.hasNetClosingProgress(10.0D, 9.0D, threshold));
    }

    @Test
    void breachCandidatePrefersPlayerPlacedWallOverStructureWall() {
        WallBreakerDistressManager.BreachPlan structureWall =
                new WallBreakerDistressManager.BreachPlan(new BlockPos(0, 65, 0), 64, 1.0D, 0.0D, 1, false);
        WallBreakerDistressManager.BreachPlan playerWall =
                new WallBreakerDistressManager.BreachPlan(new BlockPos(5, 65, 0), 64, 1.0D, 0.0D, 4, true);

        // Player-placed plugged gate beats a thinner, higher-cluster compound perimeter wall
        assertTrue(WallBreakerDistressManager.isBetterBreachCandidate(playerWall, 1, 1, structureWall, 4, 0));
        assertFalse(WallBreakerDistressManager.isBetterBreachCandidate(structureWall, 4, 0, playerWall, 1, 1));
    }
}
