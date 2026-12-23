package com.terrafront.region.army;

import com.terrafront.region.army.ArmyPlayerThreatTracker.PlayerSample;
import com.terrafront.region.army.ArmyPlayerThreatTracker.ThreatAllocation;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArmyPlayerThreatTrackerTest {

    @Test
    void prioritizesHigherThreatPlayerAndAllocatesSecondaryShareWithinCap() {
        ArmyPlayerThreatTracker tracker = new ArmyPlayerThreatTracker();
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        List<BlockPos> targets = List.of(new BlockPos(50, 64, 50));

        tracker.recordKill(p1, 100L);
        tracker.recordKill(p1, 110L);
        tracker.recordSiteDamage(p1, 120L, 1.5D);

        ThreatAllocation alloc = tracker.evaluate(
                List.of(new PlayerSample(p1, 52, 52), new PlayerSample(p2, 110, 110)),
                targets,
                130L
        );

        assertEquals(p1, alloc.primaryPlayerId());
        assertTrue(alloc.secondaryShares().containsKey(p2));
        double secondaryShare = alloc.secondaryShares().get(p2);
        assertTrue(secondaryShare >= 0.0D && secondaryShare <= (1.0D - ArmyPlayerThreatTracker.MIN_PRIMARY_FORCE_SHARE) + 1.0E-6D);
    }

    @Test
    void enforcesHoldLockAndHysteresisBeforeSwitchingPrimary() {
        ArmyPlayerThreatTracker tracker = new ArmyPlayerThreatTracker();
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        List<PlayerSample> players = List.of(new PlayerSample(p1, 0, 0), new PlayerSample(p2, 100, 100));

        // Assign p1 initially at tick 0
        tracker.recordKill(p1, 0L);
        assertEquals(p1, tracker.evaluate(players, List.of(), 0L).primaryPlayerId());

        // p2 surges at tick 40 (still within 100-tick hold lock -> stays p1)
        tracker.recordKill(p2, 40L);
        tracker.recordKill(p2, 40L);
        tracker.recordKill(p2, 40L);
        assertEquals(p1, tracker.evaluate(players, List.of(), 40L).primaryPlayerId());

        // After hold expires at tick 110 and exceeds 20% hysteresis -> switches to p2
        assertEquals(p2, tracker.evaluate(players, List.of(), 110L).primaryPlayerId());
    }
}
