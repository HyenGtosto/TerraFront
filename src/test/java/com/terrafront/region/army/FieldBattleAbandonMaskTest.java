package com.terrafront.region.army;

import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.MissionType;
import com.terrafront.mission.ObjectiveType;
import com.terrafront.region.Faction;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class FieldBattleAbandonMaskTest {

    @Test
    void fieldBattleAbandonClearsAllFourBits() {
        assertEquals(0, ActiveCampaignMissionManager.computeFailedActiveMask(0xF, MissionType.FIELD_BATTLE, -1, -1));
        assertEquals(0, ActiveCampaignMissionManager.computeFailedActiveMask(0xF, MissionType.FIELD_BATTLE, 0, 0));
        assertEquals(0, ActiveCampaignMissionManager.computeFailedActiveMask(0b0101, MissionType.ELIMINATE_HOSTILES_EASY, -1, -1));
    }

    @Test
    void regularSubregionAbandonClearsOnlyTargetBit() {
        assertEquals(0b1110, ActiveCampaignMissionManager.computeFailedActiveMask(0xF, MissionType.STRONGPOINT_ASSAULT, 0, 0));
        assertEquals(0b1101, ActiveCampaignMissionManager.computeFailedActiveMask(0xF, MissionType.STRONGPOINT_ASSAULT, 1, 0));
        assertEquals(0b1011, ActiveCampaignMissionManager.computeFailedActiveMask(0xF, MissionType.STRONGPOINT_ASSAULT, 0, 1));
        assertEquals(0b0111, ActiveCampaignMissionManager.computeFailedActiveMask(0xF, MissionType.STRONGPOINT_ASSAULT, 1, 1));
    }

    @Test
    void resolveProgressHandlesRegionWideNegativeCoordinates() {
        ActiveSubRegionProgress fieldBattle = new ActiveSubRegionProgress(
                1, 2, -1, -1,
                Faction.PILLAGER_CONQUERORS, "LEGION_VANGUARD",
                "mission.terrafront.field_battle.pillager.name",
                "mission.terrafront.field_battle.pillager.desc",
                MissionType.FIELD_BATTLE,
                ObjectiveType.ELIMINATE_TARGETS,
                80
        );
        Map<Integer, ActiveSubRegionProgress> fbMap = new HashMap<>();
        for (int i = 0; i < 4; i++) {
            fbMap.put(i, fieldBattle);
        }
        assertSame(fieldBattle, ActiveCampaignMissionManager.resolveProgress(fbMap, -1, -1));
        assertSame(fieldBattle, ActiveCampaignMissionManager.resolveProgress(fbMap, 0, 0));

        ActiveSubRegionProgress regular = new ActiveSubRegionProgress(
                1, 2, 0, 0,
                Faction.PILLAGER_CONQUERORS, "WARRIOR",
                "name", "desc",
                MissionType.STRONGPOINT_ASSAULT,
                ObjectiveType.ELIMINATE_TARGETS,
                10
        );
        Map<Integer, ActiveSubRegionProgress> regMap = Map.of(0, regular);
        assertNull(ActiveCampaignMissionManager.resolveProgress(regMap, -1, -1));
        assertSame(regular, ActiveCampaignMissionManager.resolveProgress(regMap, 0, 0));
    }
}
