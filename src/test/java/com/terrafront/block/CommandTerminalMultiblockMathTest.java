package com.terrafront.block;

import com.terrafront.block.CommandTerminalBlock.TerminalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CommandTerminalMultiblockMathTest {

    @Test
    void masterPosRoundTripsAllFourQuadrants() {
        BlockPos master = new BlockPos(12, 64, -20);
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                TerminalPart part = TerminalPart.forOffset(dx, dz);
                assertTrue(part.isFormed());
                assertEquals(dx == 0 && dz == 0, part.isMaster());
                assertEquals(dx, part.offsetX());
                assertEquals(dz, part.offsetZ());
                BlockPos worldPos = master.offset(dx, 0, dz);
                assertEquals(master, part.masterPos(worldPos));
            }
        }
    }

    @Test
    void unformedPartIsSafeAndPointsToItself() {
        BlockPos pos = new BlockPos(5, 70, 9);
        assertFalse(TerminalPart.UNFORMED.isFormed());
        assertFalse(TerminalPart.UNFORMED.isMaster());
        assertEquals(pos, TerminalPart.UNFORMED.masterPos(pos));
    }

    @Test
    void candidateMasterOffsetsCoverAllFourFootprintCorners() {
        assertEquals(4, TerminalPart.CANDIDATE_MASTER_OFFSETS.length);
        BlockPos placed = new BlockPos(10, 64, 10);
        BlockPos trueMaster = new BlockPos(9, 64, 9);
        boolean found = false;
        for (int[] off : TerminalPart.CANDIDATE_MASTER_OFFSETS) {
            if (placed.offset(off[0], 0, off[1]).equals(trueMaster)) {
                found = true;
            }
        }
        assertTrue(found);
    }

    @Test
    void unformedFacingMapsOutwardPerQuadrant() {
        assertEquals(Direction.NORTH, TerminalPart.unformedFacingForPart(TerminalPart.NW));
        assertEquals(Direction.EAST, TerminalPart.unformedFacingForPart(TerminalPart.NE));
        assertEquals(Direction.SOUTH, TerminalPart.unformedFacingForPart(TerminalPart.SE));
        assertEquals(Direction.WEST, TerminalPart.unformedFacingForPart(TerminalPart.SW));
        assertEquals(Direction.NORTH, TerminalPart.unformedFacingForPart(TerminalPart.UNFORMED));
    }

    @Test
    void forOffsetRejectsOutOfBoundsOffsets() {
        assertThrows(IllegalArgumentException.class, () -> TerminalPart.forOffset(2, 0));
        assertThrows(IllegalArgumentException.class, () -> TerminalPart.forOffset(-1, 0));
    }
}
