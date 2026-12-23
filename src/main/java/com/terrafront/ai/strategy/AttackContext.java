package com.terrafront.ai.strategy;

import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.Optional;
import java.util.Random;

public record AttackContext(
        ServerLevel level,
        RegionData regions,
        Faction faction,
        int playerProximityRadius,
        Random random,
        Map<Long, Optional<HQPos>> evaluationCache
) {
}
