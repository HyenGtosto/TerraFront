package com.terrafront.mission.base;

import com.terrafront.mission.MissionType;
import com.terrafront.region.base.HQLayoutGeometry;
import com.terrafront.region.base.garrison.PillagerHQGarrisonDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HQWingMissionsTest {

    @Test
    void garrisonHas116UniqueNamedSlotsAcrossShellAndThreeWings() {
        PillagerHQGarrisonDefinition def = PillagerHQGarrisonDefinition.INSTANCE;
        assertEquals(116, def.getSlotCount());
        assertEquals(116, PillagerHQGarrisonDefinition.TOTAL_SLOTS);

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < def.getSlotCount(); i++) {
            String role = def.getSlotRoleId(i);
            assertNotNull(role);
            assertFalse(role.startsWith("UNKNOWN_"), "Slot " + i + " returned UNKNOWN role");
            assertTrue(seen.add(role), "Duplicate role ID: " + role);
        }

        // Verify exact wing mission mapping
        assertEquals(MissionType.BASE_KILL_COMMANDER, PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(49));
        assertEquals(MissionType.BASE_KILL_COMMANDER, PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(59));
        assertEquals(MissionType.BASE_DESTROY_INTEL, PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(60));
        assertEquals(MissionType.BASE_DESTROY_INTEL, PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(87));
        assertEquals(MissionType.BASE_DESTROY_SUPPLIES, PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(88));
        assertEquals(MissionType.BASE_DESTROY_SUPPLIES, PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(115));
        assertNull(PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(0));
        assertNull(PillagerHQGarrisonDefinition.getWingMissionTypeForSlot(48));
    }

    @Test
    void wingSlotCacheSupportsAllTwoOfThreeContractsWithoutDefaultingToKeep() {
        // Intel + Supply (Keep omitted!)
        var intelAndSupply = new PillagerHQGarrisonDefinition.HQWingSlotCache(null, Boolean.TRUE, Boolean.FALSE);
        assertNull(intelAndSupply.isSlotAForWing(49));
        assertEquals(Boolean.TRUE, intelAndSupply.isSlotAForWing(60));
        assertEquals(Boolean.FALSE, intelAndSupply.isSlotAForWing(88));

        // Keep + Intel
        var keepAndIntel = new PillagerHQGarrisonDefinition.HQWingSlotCache(Boolean.FALSE, Boolean.TRUE, null);
        assertEquals(Boolean.FALSE, keepAndIntel.isSlotAForWing(55));
        assertEquals(Boolean.TRUE, keepAndIntel.isSlotAForWing(75));
        assertNull(keepAndIntel.isSlotAForWing(100));

        // Keep + Supply
        var keepAndSupply = new PillagerHQGarrisonDefinition.HQWingSlotCache(Boolean.TRUE, null, Boolean.FALSE);
        assertEquals(Boolean.TRUE, keepAndSupply.isSlotAForWing(50));
        assertNull(keepAndSupply.isSlotAForWing(70));
        assertEquals(Boolean.FALSE, keepAndSupply.isSlotAForWing(110));
    }

    @Test
    void wingTransformWorksForBothEastWestAndNorthSouthHQs() {
        BlockPos ewAnchor = new BlockPos(96, 64, 64); // |96-64|=32 > |64-64|=0 -> East-West
        assertTrue(HQLayoutGeometry.isEastWest(ewAnchor));
        BlockPos intelOriginA = HQLayoutGeometry.getWingOrigin(ewAnchor, true, MissionType.BASE_DESTROY_INTEL);
        Rotation intelRotA = HQLayoutGeometry.getWingRotation(ewAnchor, true, MissionType.BASE_DESTROY_INTEL);
        BlockPos stairGuardA = HQLayoutGeometry.transformLocalToWorld(intelOriginA, intelRotA, new BlockPos(13, 1, 24));
        assertEquals(ewAnchor.getY() + 1, stairGuardA.getY());
        assertTrue(HQLayoutGeometry.getHQEngagementAABB(ewAnchor, 0).contains(stairGuardA.getX(), stairGuardA.getY(), stairGuardA.getZ()));

        BlockPos nsAnchor = new BlockPos(64, 64, 96); // |64-64|=0 < |96-64|=32 -> North-South
        assertFalse(HQLayoutGeometry.isEastWest(nsAnchor));
        BlockPos supplyOriginB = HQLayoutGeometry.getWingOrigin(nsAnchor, false, MissionType.BASE_DESTROY_SUPPLIES);
        Rotation supplyRotB = HQLayoutGeometry.getWingRotation(nsAnchor, false, MissionType.BASE_DESTROY_SUPPLIES);
        BlockPos dockGuardB = HQLayoutGeometry.transformLocalToWorld(supplyOriginB, supplyRotB, new BlockPos(24, 2, 14));
        assertEquals(nsAnchor.getY() + 2, dockGuardB.getY());
        assertTrue(HQLayoutGeometry.getHQEngagementAABB(nsAnchor, 0).contains(dockGuardB.getX(), dockGuardB.getY(), dockGuardB.getZ()));
    }

    @Test
    void supplyDepotDestructionMathUses80PercentCeiling() {
        assertEquals(1, HQSupplyDepotMissionHandler.computeTargetCount(0));
        assertEquals(80, HQSupplyDepotMissionHandler.computeTargetCount(100));
        assertEquals(113, HQSupplyDepotMissionHandler.computeTargetCount(141)); // ceil(141 * 0.80) = 113
        assertEquals(0, HQSupplyDepotMissionHandler.computeDestructionPercent(0, 141));
        assertEquals(50, HQSupplyDepotMissionHandler.computeDestructionPercent(50, 50));
        assertEquals(80, HQSupplyDepotMissionHandler.computeDestructionPercent(113, 28));
        assertEquals(100, HQSupplyDepotMissionHandler.computeDestructionPercent(141, 0));
    }

    @Test
    void intelligenceCenterRadarTowerBoundsAnd50PercentMath() {
        assertTrue(HQIntelligenceCenterMissionHandler.isLocalRadarTowerPos(26, 7, 13));
        assertTrue(HQIntelligenceCenterMissionHandler.isLocalRadarTowerPos(30, 27, 19));
        assertTrue(HQIntelligenceCenterMissionHandler.isLocalRadarTowerPos(34, 15, 25));
        assertFalse(HQIntelligenceCenterMissionHandler.isLocalRadarTowerPos(25, 10, 19));
        assertFalse(HQIntelligenceCenterMissionHandler.isLocalRadarTowerPos(30, 6, 19));
        assertFalse(HQIntelligenceCenterMissionHandler.isLocalRadarTowerPos(30, 28, 19));
        assertEquals(121, HQIntelligenceCenterMissionHandler.computeRadarTargetCount(241)); // ceil(241 * 0.50) = 121
        assertEquals(1, HQIntelligenceCenterMissionHandler.computeRadarTargetCount(0));
    }
}
