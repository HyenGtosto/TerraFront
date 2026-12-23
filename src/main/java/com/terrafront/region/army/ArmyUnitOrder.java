package com.terrafront.region.army;

import net.minecraft.core.BlockPos;

import java.util.UUID;

/**
 * Lightweight immutable order pushed by {@link FieldArmyDirector} to an army unit's goals.
 */
public record ArmyUnitOrder(
        UUID battleId,
        ArmyCompanyRole role,
        FieldArmyTactic tactic,
        UUID assignedPlayerId,
        BlockPos slotPos,
        BlockPos flankWaypointPos,
        boolean shieldWallLocked,
        double moveSpeed
) {
}
