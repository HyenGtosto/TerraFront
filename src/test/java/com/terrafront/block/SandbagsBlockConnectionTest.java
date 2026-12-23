package com.terrafront.block;

import com.terrafront.block.SandbagsBlock.ConnectionRules;
import com.terrafront.block.SandbagsBlock.ConnectionState;
import com.terrafront.block.SandbagsBlock.SandbagShape;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SandbagsBlockConnectionTest {

    @Test
    void isolatedBlockKeepsFallbackFacingAndStraightShape() {
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.WEST),
                ConnectionRules.resolveShapeAndFacing(Direction.WEST, false, false, false, false));
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.NORTH),
                ConnectionRules.resolveShapeAndFacing(Direction.UP, false, false, false, false));
    }

    @Test
    void singleAndOppositeNeighborsAlignStraight() {
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.EAST),
                ConnectionRules.resolveShapeAndFacing(Direction.NORTH, true, false, false, false));
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.EAST),
                ConnectionRules.resolveShapeAndFacing(Direction.NORTH, true, false, true, false));
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.NORTH),
                ConnectionRules.resolveShapeAndFacing(Direction.EAST, false, true, false, false));
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.NORTH),
                ConnectionRules.resolveShapeAndFacing(Direction.EAST, false, true, false, true));
    }

    @Test
    void orthogonalPairsResolveAllFourCorners() {
        assertEquals(new ConnectionState(SandbagShape.CORNER, Direction.NORTH),
                ConnectionRules.resolveShapeAndFacing(Direction.SOUTH, true, true, false, false));
        assertEquals(new ConnectionState(SandbagShape.CORNER, Direction.EAST),
                ConnectionRules.resolveShapeAndFacing(Direction.SOUTH, false, true, true, false));
        assertEquals(new ConnectionState(SandbagShape.CORNER, Direction.SOUTH),
                ConnectionRules.resolveShapeAndFacing(Direction.NORTH, false, false, true, true));
        assertEquals(new ConnectionState(SandbagShape.CORNER, Direction.WEST),
                ConnectionRules.resolveShapeAndFacing(Direction.NORTH, true, false, false, true));
    }

    @Test
    void threeOrFourNeighborsResolveStraightAlongConnectedAxis() {
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.NORTH),
                ConnectionRules.resolveShapeAndFacing(Direction.NORTH, true, true, false, true));
        assertEquals(new ConnectionState(SandbagShape.STRAIGHT, Direction.EAST),
                ConnectionRules.resolveShapeAndFacing(Direction.EAST, true, true, true, true));
    }
}
