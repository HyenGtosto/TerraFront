package com.terrafront.region.army;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArmyMapSelectionTest {

    @Test
    void enablesArmyButtonWhenRegionReachableFromAnyBorderIncludingSouthOrEast() {
        // Simulates South/East border where NW bit 0 is unset, but regionReachable == true
        assertTrue(FieldArmyConfig.isArmyMissionButtonEnabled(true, true, false, 0, 0));
        assertEquals(0xF, FieldArmyConfig.computeArmyLaunchableMask(false, 0, 0));
    }

    @Test
    void disablesArmyButtonWhileFieldBattleIsActivelyRunning() {
        assertTrue(FieldArmyConfig.isArmyBattleActiveOrConquered(true, 0xF, 0));
        assertFalse(FieldArmyConfig.isArmyMissionButtonEnabled(true, true, true, 0xF, 0));
        assertEquals(0, FieldArmyConfig.computeArmyLaunchableMask(true, 0xF, 0));
    }

    @Test
    void reenablesArmyButtonAfterAbandonWhenUnderSiegeButExistingMaskIsZero() {
        // After abandon, war timer keeps underSiege == true while existingSiegeMask resets to 0
        assertFalse(FieldArmyConfig.isArmyBattleActiveOrConquered(true, 0, 0));
        assertTrue(FieldArmyConfig.isArmyMissionButtonEnabled(true, true, true, 0, 0));
        assertEquals(0xF, FieldArmyConfig.computeArmyLaunchableMask(true, 0, 0));
    }

    @Test
    void disablesArmyButtonWhenUnreachableNotInFactionOrConquered() {
        assertFalse(FieldArmyConfig.isArmyMissionButtonEnabled(false, true, false, 0, 0));
        assertFalse(FieldArmyConfig.isArmyMissionButtonEnabled(true, false, false, 0, 0));
        assertFalse(FieldArmyConfig.isArmyMissionButtonEnabled(true, true, false, 0, 0xF));
        assertEquals(0, FieldArmyConfig.computeArmyLaunchableMask(false, 0, 0xF));
    }
}
