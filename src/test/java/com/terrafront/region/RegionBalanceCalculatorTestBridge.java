package com.terrafront.region;

import com.terrafront.claim.ClaimStage;

public final class RegionBalanceCalculatorTestBridge {
    private RegionBalanceCalculatorTestBridge() {}

    public static float humanityStat(
            float baseValue,
            ClaimStage stage,
            int cardinalFullClaimNeighbors,
            int operationalFortifications,
            boolean resistance
    ) {
        return RegionBalanceCalculator.calculateHumanityEffectiveStat(
                baseValue, stage, cardinalFullClaimNeighbors, operationalFortifications, resistance);
    }
}
