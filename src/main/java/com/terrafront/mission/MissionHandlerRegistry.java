package com.terrafront.mission;

import com.terrafront.mission.biome.AridBallistaBatteryMissionHandler;
import com.terrafront.mission.biome.AridExcavationSiteMissionHandler;
import com.terrafront.mission.biome.DesertRoadCheckpointMissionHandler;
import com.terrafront.mission.biome.DesertWaterWellsMissionHandler;
import com.terrafront.mission.biome.ForestCanopyBlindsMissionHandler;
import com.terrafront.mission.biome.ForestHuntingStashMissionHandler;
import com.terrafront.mission.biome.ForestLoggingDepotMissionHandler;
import com.terrafront.mission.biome.ForestUndergroundBunkerMissionHandler;
import com.terrafront.mission.biome.MountainBeaconBastionMissionHandler;
import com.terrafront.mission.biome.MountainLookoutPostMissionHandler;
import com.terrafront.mission.biome.MountainRidgeBatteryMissionHandler;
import com.terrafront.mission.biome.MountainRidgeCampMissionHandler;
import com.terrafront.mission.biome.PlainsBallistaLineMissionHandler;
import com.terrafront.mission.biome.PlainsScoutPaddockMissionHandler;
import com.terrafront.mission.biome.PlainsTrenchRedoubtMissionHandler;
import com.terrafront.mission.biome.RiverCargoBargeMissionHandler;
import com.terrafront.mission.biome.RiverDamDestructionMissionHandler;
import com.terrafront.mission.biome.RiverFishingVesselMissionHandler;
import com.terrafront.mission.biome.RiverShipyardMissionHandler;
import com.terrafront.mission.biome.StiltRedoubtMissionHandler;
import com.terrafront.mission.biome.SupplyConvoyMissionHandler;
import com.terrafront.mission.biome.TundraHeatingFurnaceMissionHandler;
import com.terrafront.mission.biome.TundraSniperHuntMissionHandler;
import com.terrafront.mission.biome.TundraSnowMinefieldMissionHandler;
import com.terrafront.mission.biome.TundraSupplyCacheMissionHandler;
import com.terrafront.mission.biome.WetlandAlchemicalCompoundMissionHandler;
import com.terrafront.mission.biome.WetlandScoutAmbushMissionHandler;
import com.terrafront.mission.biome.WetlandSupplyCacheMissionHandler;
import com.terrafront.mission.universal.ArtilleryBatteryMissionHandler;
import com.terrafront.mission.universal.EliminateHostilesMissionHandler;
import com.terrafront.mission.universal.OfficerHuntMissionHandler;
import com.terrafront.mission.universal.StrongpointAssaultMissionHandler;
import com.terrafront.mission.universal.WarhornTowerMissionHandler;

import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Central registry mapping {@link MissionType} values to their dedicated {@link MissionObjectiveHandler}.
 * Falls back to {@link EliminateHostilesMissionHandler} for any unmigrated mission types.
 */
public final class MissionHandlerRegistry {

    private static final Map<MissionType, MissionObjectiveHandler> HANDLERS = new EnumMap<>(MissionType.class);
    private static final MissionObjectiveHandler DEFAULT_HANDLER = EliminateHostilesMissionHandler.getInstance();

    static {
        // Universal Easy & Hard Eliminate Hostiles
        HANDLERS.put(MissionType.ELIMINATE_HOSTILES_EASY, EliminateHostilesMissionHandler.getInstance());
        HANDLERS.put(MissionType.ELIMINATE_HOSTILES_HARD, EliminateHostilesMissionHandler.getInstance());

        // Base Outpost & Headquarters Mission Handlers
        HANDLERS.put(MissionType.OUTPOST_DESTROY_BUILDING, com.terrafront.mission.base.OutpostDestructionMissionHandler.getInstance());
        HANDLERS.put(MissionType.BASE_KILL_COMMANDER, com.terrafront.mission.base.HQKillCommanderMissionHandler.getInstance());
        HANDLERS.put(MissionType.BASE_DESTROY_INTEL, com.terrafront.mission.base.HQIntelligenceCenterMissionHandler.getInstance());
        HANDLERS.put(MissionType.BASE_DESTROY_SUPPLIES, com.terrafront.mission.base.HQSupplyDepotMissionHandler.getInstance());

        // Mobile Field Army Battle Handler
        HANDLERS.put(MissionType.FIELD_BATTLE, ArmyFieldBattleMissionHandler.getInstance());

        // Universal Hard Tier Mission Handlers
        HANDLERS.put(MissionType.STRONGPOINT_ASSAULT, StrongpointAssaultMissionHandler.getInstance());
        HANDLERS.put(MissionType.OFFICER_HUNT, OfficerHuntMissionHandler.getInstance());
        HANDLERS.put(MissionType.ARTILLERY_BATTERY, ArtilleryBatteryMissionHandler.getInstance());
        HANDLERS.put(MissionType.WARHORN_TOWER, WarhornTowerMissionHandler.getInstance());

        // Defense Mission Handlers (Zero-Structure Defend Operations)
        HANDLERS.put(MissionType.DEFEAT_INVADING_FORCES, com.terrafront.mission.defense.DefeatInvadingForcesMissionHandler.getInstance());
        HANDLERS.put(MissionType.HOLD_THE_CHOKEPOINT, com.terrafront.mission.defense.HoldTheChokepointMissionHandler.getInstance());

        // Biome-Specific Mission Handlers (Highlands, Woodlands, Wetlands, Arid, Plains, Arctic)
        HANDLERS.put(MissionType.MOUNTAIN_LOOKOUT_POST, MountainLookoutPostMissionHandler.getInstance());
        HANDLERS.put(MissionType.MOUNTAIN_RIDGE_CAMP, MountainRidgeCampMissionHandler.getInstance());
        HANDLERS.put(MissionType.MOUNTAIN_BEACON_BASTION, MountainBeaconBastionMissionHandler.getInstance());
        HANDLERS.put(MissionType.MOUNTAIN_RIDGE_BATTERY, MountainRidgeBatteryMissionHandler.getInstance());

        HANDLERS.put(MissionType.FOREST_LOGGING_DEPOT, ForestLoggingDepotMissionHandler.getInstance());
        HANDLERS.put(MissionType.FOREST_HUNTING_STASH, ForestHuntingStashMissionHandler.getInstance());
        HANDLERS.put(MissionType.FOREST_CANOPY_BLINDS, ForestCanopyBlindsMissionHandler.getInstance());
        HANDLERS.put(MissionType.FOREST_UNDERGROUND_BUNKER, ForestUndergroundBunkerMissionHandler.getInstance());

        HANDLERS.put(MissionType.WETLAND_SCOUT_AMBUSH, WetlandScoutAmbushMissionHandler.getInstance());
        HANDLERS.put(MissionType.WETLAND_SUPPLY_CACHE, WetlandSupplyCacheMissionHandler.getInstance());
        HANDLERS.put(MissionType.STILT_REDOUBT, StiltRedoubtMissionHandler.getInstance());
        HANDLERS.put(MissionType.WETLAND_ALCHEMICAL_COMPOUND, WetlandAlchemicalCompoundMissionHandler.getInstance());

        HANDLERS.put(MissionType.DESERT_ROAD_CHECKPOINT, DesertRoadCheckpointMissionHandler.getInstance());
        HANDLERS.put(MissionType.DESERT_WATER_WELLS, DesertWaterWellsMissionHandler.getInstance());
        HANDLERS.put(MissionType.ARID_BALLISTA_BATTERY, AridBallistaBatteryMissionHandler.getInstance());
        HANDLERS.put(MissionType.ARID_EXCAVATION_SITE, AridExcavationSiteMissionHandler.getInstance());

        HANDLERS.put(MissionType.PLAINS_SCOUT_PADDOCK, PlainsScoutPaddockMissionHandler.getInstance());
        HANDLERS.put(MissionType.SUPPLY_CONVOY, SupplyConvoyMissionHandler.getInstance());
        HANDLERS.put(MissionType.PLAINS_TRENCH_REDOUBT, PlainsTrenchRedoubtMissionHandler.getInstance());
        HANDLERS.put(MissionType.PLAINS_BALLISTA_LINE, PlainsBallistaLineMissionHandler.getInstance());

        HANDLERS.put(MissionType.TUNDRA_SUPPLY_CACHE, TundraSupplyCacheMissionHandler.getInstance());
        HANDLERS.put(MissionType.TUNDRA_SNIPER_HUNT, TundraSniperHuntMissionHandler.getInstance());
        HANDLERS.put(MissionType.TUNDRA_HEATING_FURNACE, TundraHeatingFurnaceMissionHandler.getInstance());
        HANDLERS.put(MissionType.TUNDRA_SNOW_MINEFIELD, TundraSnowMinefieldMissionHandler.getInstance());

        // Riverlands Naval Missions (2 Easy, 2 Hard)
        HANDLERS.put(MissionType.RIVER_FISHING_VESSEL, RiverFishingVesselMissionHandler.getInstance());
        HANDLERS.put(MissionType.RIVER_CARGO_BARGE, RiverCargoBargeMissionHandler.getInstance());
        HANDLERS.put(MissionType.RIVER_DAM_DESTRUCTION, RiverDamDestructionMissionHandler.getInstance());
        HANDLERS.put(MissionType.RIVER_SHIPYARD, RiverShipyardMissionHandler.getInstance());
    }

    private MissionHandlerRegistry() {
    }

    /**
     * Resolves the authoritative {@link MissionObjectiveHandler} for the given mission type.
     */
    public static MissionObjectiveHandler getHandler(MissionType type) {
        if (type == null) {
            return DEFAULT_HANDLER;
        }
        return HANDLERS.getOrDefault(type, DEFAULT_HANDLER);
    }

    /**
     * Clears any runtime caches held by registered mission objective handlers.
     */
    public static void clearAllCaches() {
        Set<MissionObjectiveHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        seen.add(DEFAULT_HANDLER);
        seen.addAll(HANDLERS.values());
        for (MissionObjectiveHandler handler : seen) {
            handler.clearAll();
        }
    }
}
