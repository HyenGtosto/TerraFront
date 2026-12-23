package com.terrafront.region.army;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClusterArmyProximityLockTest {

    @Test
    void locksArmyWithin192BlocksOfRegionCenter() {
        // Region (2, -3) center is (2*128+64, -3*128+64) = (320, -320)
        assertTrue(ClusterArmyManager.isWithinProximityLock(320.0D, -320.0D, 2, -3));
        assertTrue(ClusterArmyManager.isWithinProximityLock(320.0D + 192.0D, -320.0D, 2, -3));
        assertTrue(ClusterArmyManager.isWithinProximityLock(320.0D + 135.0D, -320.0D - 135.0D, 2, -3));
    }

    @Test
    void unlocksArmyOutside192BlockRadius() {
        assertFalse(ClusterArmyManager.isWithinProximityLock(320.0D + 192.1D, -320.0D, 2, -3));
        assertFalse(ClusterArmyManager.isWithinProximityLock(320.0D + 140.0D, -320.0D + 140.0D, 2, -3));
    }
}
