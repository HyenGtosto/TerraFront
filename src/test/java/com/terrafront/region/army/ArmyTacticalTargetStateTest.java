package com.terrafront.region.army;

import com.terrafront.region.army.ArmyTacticalTargetState.ArmyReliefModifiers;
import com.terrafront.region.army.ArmyTacticalTargetState.TargetUpdateResult;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArmyTacticalTargetStateTest {

    @Test
    void barracksNeutralizesAtFortyPercentDestruction() {
        List<BlockPos> blocks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            blocks.add(new BlockPos(i, 64, 0));
        }
        ArmyTacticalTargetState state = new ArmyTacticalTargetState(
                UUID.randomUUID(),
                ArmyTacticalTargetType.BARRACKS,
                new BlockPos(0, 64, 0),
                new BoundingBox(0, 64, 0, 9, 68, 8),
                10,
                blocks, List.of(), List.of(), List.of()
        );

        assertEquals(TargetUpdateResult.NONE, state.onBlockRemoved(blocks.get(0)));
        assertEquals(TargetUpdateResult.NONE, state.onBlockRemoved(blocks.get(1)));
        assertEquals(TargetUpdateResult.NONE, state.onBlockRemoved(blocks.get(2)));
        assertFalse(state.isNeutralized());
        // 4/10 == 40%
        assertEquals(TargetUpdateResult.NEUTRALIZED, state.onBlockRemoved(blocks.get(3)));
        assertTrue(state.isNeutralized());
    }

    @Test
    void mortarStarvesWhenAmmoRacksClearedThenNeutralizesWhenMortarBreaks() {
        BlockPos mortarPos = new BlockPos(4, 64, 3);
        BlockPos rack1 = new BlockPos(2, 64, 3);
        BlockPos rack2 = new BlockPos(6, 64, 3);

        ArmyTacticalTargetState state = new ArmyTacticalTargetState(
                UUID.randomUUID(),
                ArmyTacticalTargetType.MORTAR_EMPLACEMENT,
                mortarPos,
                new BoundingBox(0, 64, 0, 8, 67, 6),
                0,
                List.of(),
                List.of(mortarPos),
                List.of(rack1, rack2),
                List.of()
        );

        assertEquals(TargetUpdateResult.NONE, state.onBlockRemoved(rack1));
        assertFalse(state.isAmmoStarved());
        assertEquals(TargetUpdateResult.MORTAR_AMMO_STARVED, state.onBlockRemoved(rack2));
        assertTrue(state.isAmmoStarved());
        assertFalse(state.isNeutralized());

        assertEquals(TargetUpdateResult.NEUTRALIZED, state.onBlockRemoved(mortarPos));
        assertTrue(state.isNeutralized());
    }

    @Test
    void commandCampRequiresBothCommanderAndDesk() {
        BlockPos desk = new BlockPos(5, 64, 5);
        UUID commanderId = UUID.randomUUID();

        ArmyTacticalTargetState state = new ArmyTacticalTargetState(
                UUID.randomUUID(),
                ArmyTacticalTargetType.COMMAND_CAMP,
                desk,
                new BoundingBox(0, 64, 0, 10, 69, 10),
                0,
                List.of(),
                List.of(desk),
                List.of(),
                List.of(commanderId)
        );

        assertEquals(TargetUpdateResult.COMMAND_PARTIAL_DESK, state.onBlockRemoved(desk));
        assertTrue(state.isPartiallyDisrupted());
        assertFalse(state.isNeutralized());

        assertEquals(TargetUpdateResult.NEUTRALIZED, state.onOfficerKilled(commanderId));
        assertTrue(state.isNeutralized());
        assertFalse(state.isPartiallyDisrupted());
    }

    @Test
    void alchemyStationRequiresBothAlchemistsAndBlocks() {
        BlockPos stand = new BlockPos(2, 65, 2);
        BlockPos cauldron = new BlockPos(3, 64, 2);
        UUID alch1 = UUID.randomUUID();
        UUID alch2 = UUID.randomUUID();

        ArmyTacticalTargetState state = new ArmyTacticalTargetState(
                UUID.randomUUID(),
                ArmyTacticalTargetType.ALCHEMY_STATION,
                stand,
                new BoundingBox(0, 64, 0, 8, 68, 8),
                0,
                List.of(),
                List.of(stand, cauldron),
                List.of(),
                List.of(alch1, alch2)
        );

        assertEquals(TargetUpdateResult.NONE, state.onOfficerKilled(alch1));
        assertEquals(TargetUpdateResult.ALCHEMY_PARTIAL_ALCHEMIST, state.onOfficerKilled(alch2));
        assertFalse(state.isNeutralized());

        assertEquals(TargetUpdateResult.NONE, state.onBlockRemoved(stand));
        assertEquals(TargetUpdateResult.NEUTRALIZED, state.onBlockRemoved(cauldron));
        assertTrue(state.isNeutralized());
    }

    @Test
    void reliefModifiersAndNbtRoundTripMatch() {
        List<BlockPos> barracksBlocks = List.of(
                new BlockPos(0, 64, 0), new BlockPos(1, 64, 0),
                new BlockPos(2, 64, 0), new BlockPos(3, 64, 0), new BlockPos(4, 64, 0)
        );
        ArmyTacticalTargetState barracks = new ArmyTacticalTargetState(
                UUID.randomUUID(), ArmyTacticalTargetType.BARRACKS,
                new BlockPos(0, 64, 0), new BoundingBox(0, 64, 0, 4, 68, 4),
                5, barracksBlocks, List.of(), List.of(), List.of()
        );
        barracks.onBlockRemoved(barracksBlocks.get(0));
        assertEquals(TargetUpdateResult.NEUTRALIZED, barracks.onBlockRemoved(barracksBlocks.get(1)));

        BlockPos mortarPos = new BlockPos(10, 64, 10);
        ArmyTacticalTargetState mortar = new ArmyTacticalTargetState(
                UUID.randomUUID(), ArmyTacticalTargetType.MORTAR_EMPLACEMENT,
                mortarPos, new BoundingBox(8, 64, 8, 12, 67, 12),
                0, List.of(), List.of(mortarPos), List.of(new BlockPos(9, 64, 10)), List.of()
        );

        CompoundTag saved = barracks.toCompoundTag();
        ArmyTacticalTargetState loaded = ArmyTacticalTargetState.fromCompoundTag(saved);
        assertEquals(barracks.siteId(), loaded.siteId());
        assertEquals(barracks.type(), loaded.type());
        assertTrue(loaded.isNeutralized());
        assertEquals(3, loaded.remainingStructuralBlocks().size());

        ArmyReliefModifiers mods = ArmyTacticalTargetState.computeReliefModifiers(List.of(loaded, mortar));
        assertEquals(0, mods.intactBarracks());
        assertEquals(1, mods.destroyedBarracks());
        assertEquals(ArmyTacticalTargetState.MELEE_CAP_PENALTY_PER_BARRACKS, mods.meleeCapPenalty());
        assertEquals(1, mods.intactMortars());
    }
}
