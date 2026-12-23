package com.terrafront.region.base;

import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Context container passed to a {@link BaseBuildingGenerator} when placing a base.
 */
public record BasePlacementContext(
        ServerLevel level,
        int regionX,
        int regionZ,
        Faction faction,
        BaseTier baseTier,
        BlockPos anchor,
        long worldSeed
) {
}
