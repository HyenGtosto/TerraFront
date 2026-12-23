package com.terrafront.region.army;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArmyVolleyBudgetTest {

    @Test
    void volleyCyclesTelegraphFiringReloadAndCapsConcurrentShooters() {
        ArmyVolleyBudget budget = new ArmyVolleyBudget(UUID.randomUUID());
        List<UUID> shooters = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            shooters.add(UUID.randomUUID());
        }

        // Tick 0 -> TELEGRAPH (no shooters allowed)
        budget.tick(0L, true, shooters);
        assertEquals(ArmyVolleyBudget.VolleyPhase.TELEGRAPH, budget.phase());
        assertEquals(0, budget.activeTokens().size());

        // After telegraph -> FIRING (capped at VOLLEY_MAX_SHOOTERS = 6)
        budget.tick(FieldArmyConfig.VOLLEY_TELEGRAPH_TICKS, true, shooters);
        assertEquals(ArmyVolleyBudget.VolleyPhase.FIRING, budget.phase());
        assertEquals(FieldArmyConfig.VOLLEY_MAX_SHOOTERS, budget.activeTokens().size());
        Set<UUID> firstWave = new HashSet<>(budget.activeTokens());

        // After firing window -> RELOAD_WINDOW (zero fire tokens)
        long reloadStart = FieldArmyConfig.VOLLEY_TELEGRAPH_TICKS + FieldArmyConfig.VOLLEY_WINDOW_TICKS;
        budget.tick(reloadStart, true, shooters);
        assertEquals(ArmyVolleyBudget.VolleyPhase.RELOAD_WINDOW, budget.phase());
        assertEquals(0, budget.activeTokens().size());

        // After reload + telegraph -> next rotating slice fires
        long nextTelegraph = reloadStart + FieldArmyConfig.VOLLEY_RELOAD_TICKS;
        budget.tick(nextTelegraph, true, shooters);
        budget.tick(nextTelegraph + FieldArmyConfig.VOLLEY_TELEGRAPH_TICKS, true, shooters);
        assertEquals(FieldArmyConfig.VOLLEY_MAX_SHOOTERS, budget.activeTokens().size());
        assertFalse(firstWave.equals(budget.activeTokens()));
    }

    @Test
    void staggeredModeCapsShootersAndUnregisteredMobPassesThrough() {
        ArmyVolleyBudget budget = new ArmyVolleyBudget(UUID.randomUUID());
        List<UUID> shooters = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            shooters.add(UUID.randomUUID());
        }
        budget.tick(0L, false, shooters);
        assertEquals(FieldArmyConfig.STAGGERED_MAX_SHOOTERS, budget.activeTokens().size());
        assertTrue(ArmyVolleyBudget.canFireNow(null, 0L));
    }
}
