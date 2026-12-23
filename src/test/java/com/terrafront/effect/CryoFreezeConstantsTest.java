package com.terrafront.effect;

import com.terrafront.block.entity.LoadedShellType;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CryoFreezeConstantsTest {

    @Test
    void cryoBlastAndTimingConstantsMatchSpecification() {
        assertEquals(9.0D, CryoFreezeHandler.BLAST_DIAMETER, 1.0E-9);
        assertEquals(4.5D, CryoFreezeHandler.BLAST_RADIUS, 1.0E-9);
        assertEquals(60, CryoFreezeHandler.FREEZE_DURATION_TICKS);
        assertEquals(100, CryoFreezeHandler.CHILL_DURATION_TICKS);
        assertEquals(0.20D, 1.0D + CryoFreezeHandler.CHILL_SPEED_MODIFIER, 1.0E-9);
        assertTrue(CryoFreezeHandler.VISUAL_FROST_TICKS < 140,
                "Visual frost must remain strictly below vanilla's 140-tick freeze damage threshold");
    }

    @Test
    void loadedShellTypeRoundTripsAllIdsUniquelyIncludingCryo() {
        Set<Integer> seenIds = new HashSet<>();
        for (LoadedShellType type : LoadedShellType.values()) {
            assertTrue(seenIds.add(type.getId()), "Duplicate shell ID for " + type);
            assertSame(type, LoadedShellType.fromId(type.getId()));
        }
        assertSame(LoadedShellType.CRYO, LoadedShellType.fromId(5));
        assertSame(LoadedShellType.NONE, LoadedShellType.fromId(999));
    }
}
