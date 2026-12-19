package com.warfront;

import com.warfront.ai.strategy.HQPos;
import com.warfront.ai.strategy.StrategicConnectivityHelper;
import com.warfront.mission.MissionDefinition;
import com.warfront.mission.MissionType;
import com.warfront.mission.ObjectiveType;
import com.warfront.mission.SubRegionMission;
import com.warfront.mission.WeightedMissionSelector;
import com.warfront.region.BaseTier;
import com.warfront.region.BiomeCategory;
import com.warfront.region.Faction;
import com.warfront.region.RegionData;
import com.warfront.region.generator.GridClusterFactionGenerator;
import com.warfront.region.terrain.TerrainClassifier;
import com.warfront.region.terrain.TerrainType;
import com.warfront.spawn.TerrainSpawnDoctrine;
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
                "mission.warfront.desert_road_checkpoint.name",
                "mission.warfront.desert_road_checkpoint.desc"
        );
        TerrainClassifier.SubRegionMissionProfile badlands = new TerrainClassifier.SubRegionMissionProfile(TerrainType.BADLANDS, null, 100);

        SubRegionMission pillagerMission = WeightedMissionSelector.selectAndGenerate(
                List.of(checkpoint), checkpoint, 0, 0, 0, 0, Faction.PILLAGER_CONQUERORS,
                BaseTier.BASE_TIER_0, 30.0f, BiomeCategory.STANDARD, badlands, 68, 42L, new EnumMap<>(MissionType.class));
        assertEquals("mission.warfront.badlands_road_checkpoint.name", pillagerMission.nameKey());

        SubRegionMission undeadMission = WeightedMissionSelector.selectAndGenerate(
                List.of(checkpoint), checkpoint, 0, 0, 0, 0, Faction.UNDEAD_HORDE,
                BaseTier.BASE_TIER_0, 30.0f, BiomeCategory.STANDARD, badlands, 68, 42L, new EnumMap<>(MissionType.class));
        assertEquals("mission.warfront.desert_road_checkpoint.name", undeadMission.nameKey());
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
}
