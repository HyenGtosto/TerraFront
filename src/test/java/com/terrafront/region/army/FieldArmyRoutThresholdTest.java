package com.terrafront.region.army;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldArmyRoutThresholdTest {

    @Test
    void triggersRoutAtEightyFivePercentKillsRegardlessOfQuota() {
        // Quota 100 -> rout at 85
        assertFalse(FieldArmyConfig.isRoutThresholdReached(84, 100));
        assertTrue(FieldArmyConfig.isRoutThresholdReached(85, 100));
        assertTrue(FieldArmyConfig.isRoutThresholdReached(95, 100));

        // Quota 60 -> ceil(51.0) = 51
        assertFalse(FieldArmyConfig.isRoutThresholdReached(50, 60));
        assertTrue(FieldArmyConfig.isRoutThresholdReached(51, 60));

        // Quota 55 -> ceil(46.75) = 47
        assertFalse(FieldArmyConfig.isRoutThresholdReached(46, 55));
        assertTrue(FieldArmyConfig.isRoutThresholdReached(47, 55));

        assertFalse(FieldArmyConfig.isRoutThresholdReached(0, 0));
    }
}
