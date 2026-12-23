package com.terrafront.mission;

import com.terrafront.region.BaseTier;
import com.terrafront.region.BiomeCategory;
import com.terrafront.region.Faction;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Faction-specific mission generator for Pillager Conquerors.
 *
 * Implements S-curve Easy/Hard mission pools across 7 tactical biomes + Ocean (naval subset),
 * universal missions, mandatory base missions (Outpost/HQ/Mega Base), and 2 defense missions.
 */
public final class PillagerMissionGenerator implements FactionMissionGenerator {

    private static final List<MissionDefinition> EASY_DEFINITIONS = new ArrayList<>();
    private static final List<MissionDefinition> HARD_DEFINITIONS = new ArrayList<>();
    private static final List<MissionDefinition> DEFENSE_DEFINITIONS = new ArrayList<>();

    // Base mission definitions
    private static final MissionDefinition OUTPOST_BASE_DEF;
    private static final MissionDefinition HQ_COMMANDER_DEF;
    private static final MissionDefinition HQ_INTEL_DEF;
    private static final MissionDefinition HQ_SUPPLY_DEF;

    static MissionDefinition getHQDefinition(MissionType type) {
        return switch (type) {
            case BASE_KILL_COMMANDER -> HQ_COMMANDER_DEF;
            case BASE_DESTROY_INTEL -> HQ_INTEL_DEF;
            case BASE_DESTROY_SUPPLIES -> HQ_SUPPLY_DEF;
            default -> HQ_INTEL_DEF;
        };
    }

    private static final MissionDefinition MEGA_COMMAND_DEF;
    private static final MissionDefinition MEGA_WAR_ROOM_DEF;
    private static final MissionDefinition MEGA_MUNITIONS_DEF;
    private static final MissionDefinition MEGA_GATES_DEF;
    private static final MissionDefinition MEGA_GUNS_DEF;
    private static final MissionDefinition MEGA_COMMS_DEF;

    private static final MissionDefinition FALLBACK_EASY_DEF;
    private static final MissionDefinition FALLBACK_HARD_DEF;
    private static final MissionDefinition DEFEAT_INVADING_FORCES_DEF;
    private static final MissionDefinition HOLD_THE_CHOKEPOINT_DEF;

    static {
        // ==========================================
        // Universal Easy Mission
        // ==========================================
        MissionDefinition eliminateHostilesEasy = new MissionDefinition(
                "pillager_eliminate_hostiles_easy",
                MissionType.ELIMINATE_HOSTILES_EASY,
                ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                25, 25,
                0.0f,
                List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.eliminate_hostiles.name",
                "mission.terrafront.eliminate_hostiles.desc"
        );
        EASY_DEFINITIONS.add(eliminateHostilesEasy);
        FALLBACK_EASY_DEF = eliminateHostilesEasy;

        // Biome-Specific Easy Missions
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_mountain_lookout_post", MissionType.MOUNTAIN_LOOKOUT_POST, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 5, 5, 0.0f, List.of("SCOUT", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.mountain_lookout_post.name", "mission.terrafront.mountain_lookout_post.desc"));
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_mountain_ridge_camp", MissionType.MOUNTAIN_RIDGE_CAMP, ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 16, 16, 0.0f, List.of("WARRIOR", "MARKSMAN", "SCOUT"),
                "mission.terrafront.mountain_ridge_camp.name", "mission.terrafront.mountain_ridge_camp.desc"));

        EASY_DEFINITIONS.add(new MissionDefinition("pillager_forest_logging_depot", MissionType.FOREST_LOGGING_DEPOT, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 3, 3, 0.03f, List.of("WARRIOR"),
                "mission.terrafront.forest_logging_depot.name", "mission.terrafront.forest_logging_depot.desc"));
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_forest_hunting_stash", MissionType.FOREST_HUNTING_STASH, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 12, 12, 0.02f, List.of("MARKSMAN", "WARRIOR"),
                "mission.terrafront.forest_hunting_stash.name", "mission.terrafront.forest_hunting_stash.desc"));

        EASY_DEFINITIONS.add(new MissionDefinition("pillager_wetland_scout_ambush", MissionType.WETLAND_SCOUT_AMBUSH, ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 3, 3, 0.03f, List.of("SCOUT"),
                "mission.terrafront.wetland_scout_ambush.name", "mission.terrafront.wetland_scout_ambush.desc"));
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_wetland_supply_cache", MissionType.WETLAND_SUPPLY_CACHE, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 3, 3, 0.03f, List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.wetland_supply_cache.name", "mission.terrafront.wetland_supply_cache.desc"));

        EASY_DEFINITIONS.add(new MissionDefinition("pillager_desert_road_checkpoint", MissionType.DESERT_ROAD_CHECKPOINT, ObjectiveType.MULTI_PHASE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 9, 9, 0.0f, List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.desert_road_checkpoint.name", "mission.terrafront.desert_road_checkpoint.desc"));
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_desert_water_wells", MissionType.DESERT_WATER_WELLS, ObjectiveType.DESTROY_STRUCTURE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 50, 50, 0.0f, List.of("WARRIOR", "MARKSMAN", "SCOUT"),
                "mission.terrafront.desert_water_wells.name", "mission.terrafront.desert_water_wells.desc"));

        EASY_DEFINITIONS.add(new MissionDefinition("pillager_plains_scout_paddock", MissionType.PLAINS_SCOUT_PADDOCK, ObjectiveType.DESTROY_STRUCTURE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 50, 50, 0.0f, List.of("SCOUT", "WARRIOR", "ALCHEMIST"),
                "mission.terrafront.plains_scout_paddock.name", "mission.terrafront.plains_scout_paddock.desc"));
        MissionDefinition supplyConvoy = new MissionDefinition(
                "pillager_supply_convoy",
                MissionType.SUPPLY_CONVOY,
                ObjectiveType.INTERCEPT,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                2, 2,
                0.04f,
                List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.supply_convoy.name",
                "mission.terrafront.supply_convoy.desc"
        );
        EASY_DEFINITIONS.add(supplyConvoy);

        EASY_DEFINITIONS.add(new MissionDefinition("pillager_tundra_supply_cache", MissionType.TUNDRA_SUPPLY_CACHE, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 3, 3, 0.03f, List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.tundra_supply_cache.name", "mission.terrafront.tundra_supply_cache.desc"));
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_tundra_sniper_hunt", MissionType.TUNDRA_SNIPER_HUNT, ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 4, 4, 0.0f, List.of("RIFLEMAN"),
                "mission.terrafront.tundra_sniper_hunt.name", "mission.terrafront.tundra_sniper_hunt.desc"));

        // Riverlands Easy Missions
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_river_fishing_vessel", MissionType.RIVER_FISHING_VESSEL, ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 5, 11, 0.0f, List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.river_fishing_vessel.name", "mission.terrafront.river_fishing_vessel.desc"));
        EASY_DEFINITIONS.add(new MissionDefinition("pillager_river_cargo_barge", MissionType.RIVER_CARGO_BARGE, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 13, 13, 0.0f, List.of("WARRIOR", "MARKSMAN", "SCOUT", "COMMANDER"),
                "mission.terrafront.river_cargo_barge.name", "mission.terrafront.river_cargo_barge.desc"));

        // ==========================================
        // Universal Hard Missions (Progressive S-Curve)
        // ==========================================
        MissionDefinition eliminateHostilesHard = new MissionDefinition(
                "pillager_eliminate_hostiles_hard",
                MissionType.ELIMINATE_HOSTILES_HARD,
                ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                50, 50,
                0.0f,
                List.of("WARRIOR", "MARKSMAN", "ARMORED_ELITE"),
                "mission.terrafront.eliminate_hostiles.name",
                "mission.terrafront.eliminate_hostiles.desc"
        );
        HARD_DEFINITIONS.add(eliminateHostilesHard);

        MissionDefinition strongpointAssault = new MissionDefinition(
                "pillager_strongpoint_assault",
                MissionType.STRONGPOINT_ASSAULT,
                ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                11, 11,
                0.0f,
                List.of("WARRIOR", "ARMORED_ELITE", "RAPIDBOW"),
                "mission.terrafront.strongpoint_assault.name",
                "mission.terrafront.strongpoint_assault.desc"
        );
        HARD_DEFINITIONS.add(strongpointAssault);
        FALLBACK_HARD_DEF = strongpointAssault;

        MissionDefinition officerHunt = new MissionDefinition(
                "pillager_officer_hunt",
                MissionType.OFFICER_HUNT,
                ObjectiveType.ELIMINATE_LEADER,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                1, 2,
                0.02f,
                List.of("COMMANDER", "ARMORED_ELITE"),
                "mission.terrafront.officer_hunt.name",
                "mission.terrafront.officer_hunt.desc"
        );
        HARD_DEFINITIONS.add(officerHunt);

        MissionDefinition artilleryBattery = new MissionDefinition(
                "pillager_artillery_battery",
                MissionType.ARTILLERY_BATTERY,
                ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                2, 2,
                0.02f,
                List.of("MARKSMAN", "ARMORED_ELITE"),
                "mission.terrafront.artillery_battery.name",
                "mission.terrafront.artillery_battery.desc"
        );
        HARD_DEFINITIONS.add(artilleryBattery);

        MissionDefinition warhornTower = new MissionDefinition(
                "pillager_warhorn_tower",
                MissionType.WARHORN_TOWER,
                ObjectiveType.MULTI_PHASE,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                4, 4,
                0.02f,
                List.of("RAPIDBOW", "IRONCLAD", "MARKSMAN", "ARMORED_ELITE"),
                "mission.terrafront.warhorn_tower.name",
                "mission.terrafront.warhorn_tower.desc"
        );
        HARD_DEFINITIONS.add(warhornTower);

        // Biome-Specific Hard Missions
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_mountain_beacon_bastion", MissionType.MOUNTAIN_BEACON_BASTION, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 8, 8, 0.02f, List.of("COMMANDER", "IRONCLAD", "RAPIDBOW"),
                "mission.terrafront.mountain_beacon_bastion.name", "mission.terrafront.mountain_beacon_bastion.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_mountain_ridge_battery", MissionType.MOUNTAIN_RIDGE_BATTERY, ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 3, 3, 0.02f, List.of("CANNONEER", "RAPIDBOW", "IRONCLAD"),
                "mission.terrafront.mountain_ridge_battery.name", "mission.terrafront.mountain_ridge_battery.desc"));

        HARD_DEFINITIONS.add(new MissionDefinition("pillager_forest_canopy_blinds", MissionType.FOREST_CANOPY_BLINDS, ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 1, 1, 0.02f, List.of("ARMORED_ELITE", "MARKSMAN"),
                "mission.terrafront.forest_canopy_blinds.name", "mission.terrafront.forest_canopy_blinds.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_forest_underground_bunker", MissionType.FOREST_UNDERGROUND_BUNKER, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 1, 1, 0.02f, List.of("COMMANDER", "ARMORED_ELITE", "RAPIDBOW", "IRONCLAD"),
                "mission.terrafront.forest_underground_bunker.name", "mission.terrafront.forest_underground_bunker.desc"));

        HARD_DEFINITIONS.add(new MissionDefinition("pillager_stilt_redoubt", MissionType.STILT_REDOUBT, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 10, 10, 0.02f, List.of("ARMORED_ELITE", "RAPIDBOW", "CANNONEER", "WARRIOR"),
                "mission.terrafront.stilt_redoubt.name", "mission.terrafront.stilt_redoubt.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_wetland_alchemical_compound", MissionType.WETLAND_ALCHEMICAL_COMPOUND, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 2, 2, 0.02f, List.of("ALCHEMIST", "IRONCLAD", "WARRIOR", "MARKSMAN"),
                "mission.terrafront.wetland_alchemical_compound.name", "mission.terrafront.wetland_alchemical_compound.desc"));

        HARD_DEFINITIONS.add(new MissionDefinition("pillager_arid_ballista_battery", MissionType.ARID_BALLISTA_BATTERY, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 17, 17, 0.02f,
                List.of("ARMORED_ELITE", "COMMANDER", "CANNONEER", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.desert_ballista_battery.name", "mission.terrafront.desert_ballista_battery.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_arid_excavation_site", MissionType.ARID_EXCAVATION_SITE, ObjectiveType.MULTI_PHASE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 19, 19, 0.02f,
                List.of("COMMANDER", "ARMORED_ELITE", "CANNONEER", "RAPIDBOW", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.desert_excavation_site.name", "mission.terrafront.desert_excavation_site.desc"));

        HARD_DEFINITIONS.add(new MissionDefinition("pillager_plains_trench_redoubt", MissionType.PLAINS_TRENCH_REDOUBT, ObjectiveType.MULTI_PHASE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 17, 17, 0.02f,
                List.of("COMMANDER", "ARMORED_ELITE", "CANNONEER", "RAPIDBOW", "MARKSMAN"),
                "mission.terrafront.plains_trench_redoubt.name", "mission.terrafront.plains_trench_redoubt.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_plains_ballista_line", MissionType.PLAINS_BALLISTA_LINE, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 12, 12, 0.02f,
                List.of("IRONCLAD", "CANNONEER", "RAPIDBOW", "WARRIOR"),
                "mission.terrafront.plains_ballista_line.name", "mission.terrafront.plains_ballista_line.desc"));

        HARD_DEFINITIONS.add(new MissionDefinition("pillager_tundra_heating_furnace", MissionType.TUNDRA_HEATING_FURNACE, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 12, 12, 0.02f,
                List.of("COMMANDER", "IRONCLAD", "CANNONEER", "RAPIDBOW", "WARRIOR", "MARKSMAN"),
                "mission.terrafront.tundra_heating_furnace.name", "mission.terrafront.tundra_heating_furnace.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_tundra_snow_minefield", MissionType.TUNDRA_SNOW_MINEFIELD, ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 11, 11, 0.02f,
                List.of("COMMANDER", "ARMORED_ELITE", "CANNONEER", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.tundra_snow_minefield.name", "mission.terrafront.tundra_snow_minefield.desc"));

        // Riverlands Hard Missions
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_river_dam_destruction", MissionType.RIVER_DAM_DESTRUCTION, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 10, 14, 0.02f,
                List.of("COMMANDER", "IRONCLAD", "ARMORED_ELITE", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.river_dam_destruction.name", "mission.terrafront.river_dam_destruction.desc"));
        HARD_DEFINITIONS.add(new MissionDefinition("pillager_river_shipyard", MissionType.RIVER_SHIPYARD, ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS, EnumSet.allOf(BaseTier.class), 0.0f, 100.0f, 100, Map.of(), 13, 13, 0.02f,
                List.of("COMMANDER", "ARMORED_ELITE", "CANNONEER", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.river_shipyard.name", "mission.terrafront.river_shipyard.desc"));

        // ==========================================
        // Mandatory Base Missions
        // ==========================================
        // Outpost (1 variant)
        OUTPOST_BASE_DEF = new MissionDefinition(
                "pillager_outpost_destroy",
                MissionType.OUTPOST_DESTROY_BUILDING,
                ObjectiveType.DESTROY_STRUCTURE,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_1),
                0.0f, 100.0f,
                100,
                Map.of(),
                6, 8,
                0.05f,
                List.of("WARRIOR", "MARKSMAN", "COMMANDER"),
                "mission.terrafront.outpost_destroy.name",
                "mission.terrafront.outpost_destroy.desc"
        );

        // Medium Base / HQ (3 variants)
        HQ_COMMANDER_DEF = new MissionDefinition(
                "pillager_base_commander",
                MissionType.BASE_KILL_COMMANDER,
                ObjectiveType.ELIMINATE_LEADER,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_2),
                0.0f, 100.0f,
                100,
                Map.of(),
                1, 2,
                0.04f,
                List.of("COMMANDER", "ARMORED_ELITE"),
                "mission.terrafront.base_commander.name",
                "mission.terrafront.base_commander.desc"
        );

        HQ_INTEL_DEF = new MissionDefinition(
                "pillager_base_command_center",
                MissionType.BASE_DESTROY_INTEL,
                ObjectiveType.MULTI_OBJECTIVE,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_2),
                0.0f, 100.0f,
                100,
                Map.of(),
                1, 2,
                0.04f,
                List.of("SCOUT", "MARKSMAN", "WARRIOR"),
                "mission.terrafront.base_command_center.name",
                "mission.terrafront.base_command_center.desc"
        );

        HQ_SUPPLY_DEF = new MissionDefinition(
                "pillager_base_storage",
                MissionType.BASE_DESTROY_SUPPLIES,
                ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_2),
                0.0f, 100.0f,
                100,
                Map.of(),
                3, 4,
                0.04f,
                List.of("WARRIOR", "ARMORED_ELITE"),
                "mission.terrafront.base_storage.name",
                "mission.terrafront.base_storage.desc"
        );

        // Mega Base (6 variants)
        MEGA_COMMAND_DEF = new MissionDefinition(
                "pillager_command_bunker",
                MissionType.COMMAND_BUNKER,
                ObjectiveType.ELIMINATE_LEADER,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_3),
                0.0f, 100.0f,
                100,
                Map.of(),
                1, 2,
                0.05f,
                List.of("COMMANDER", "ARMORED_ELITE"),
                "mission.terrafront.command_bunker.name",
                "mission.terrafront.command_bunker.desc"
        );

        MEGA_WAR_ROOM_DEF = new MissionDefinition(
                "pillager_break_the_war_room",
                MissionType.BREAK_THE_WAR_ROOM,
                ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_3),
                0.0f, 100.0f,
                100,
                Map.of(),
                4, 4,
                0.05f,
                List.of("WARRIOR", "ARMORED_ELITE"),
                "mission.terrafront.break_the_war_room.name",
                "mission.terrafront.break_the_war_room.desc"
        );

        MEGA_MUNITIONS_DEF = new MissionDefinition(
                "pillager_munitions_depot",
                MissionType.MUNITIONS_DEPOT,
                ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_3),
                0.0f, 100.0f,
                100,
                Map.of(),
                4, 4,
                0.05f,
                List.of("WARRIOR", "MARKSMAN"),
                "mission.terrafront.munitions_depot.name",
                "mission.terrafront.munitions_depot.desc"
        );

        MEGA_GATES_DEF = new MissionDefinition(
                "pillager_break_the_gates",
                MissionType.BREAK_THE_GATES,
                ObjectiveType.BREACH,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_3),
                0.0f, 100.0f,
                100,
                Map.of(),
                2, 4,
                0.05f,
                List.of("ARMORED_ELITE", "WARRIOR"),
                "mission.terrafront.break_the_gates.name",
                "mission.terrafront.break_the_gates.desc"
        );

        MEGA_GUNS_DEF = new MissionDefinition(
                "pillager_silence_the_guns",
                MissionType.SILENCE_THE_GUNS,
                ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_3),
                0.0f, 100.0f,
                100,
                Map.of(),
                3, 3,
                0.05f,
                List.of("MARKSMAN", "ARMORED_ELITE"),
                "mission.terrafront.silence_the_guns.name",
                "mission.terrafront.silence_the_guns.desc"
        );

        MEGA_COMMS_DEF = new MissionDefinition(
                "pillager_sever_communications",
                MissionType.SEVER_COMMUNICATIONS,
                ObjectiveType.DESTROY_OBJECTIVES,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.of(BaseTier.BASE_TIER_3),
                0.0f, 100.0f,
                100,
                Map.of(),
                3, 3,
                0.05f,
                List.of("SCOUT", "COMMANDER"),
                "mission.terrafront.sever_communications.name",
                "mission.terrafront.sever_communications.desc"
        );

        // ==========================================
        // 2 Defense Missions (Co-Fallbacks)
        // ==========================================
        MissionDefinition defeatInvadingForces = new MissionDefinition(
                "pillager_defeat_invading_forces",
                MissionType.DEFEAT_INVADING_FORCES,
                ObjectiveType.ELIMINATE_TARGETS,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                50, 50,
                0.0f,
                List.of("WARRIOR", "MARKSMAN", "ARMORED_ELITE"),
                "mission.terrafront.defeat_invading_forces.name",
                "mission.terrafront.defeat_invading_forces.desc"
        );
        DEFENSE_DEFINITIONS.add(defeatInvadingForces);
        DEFEAT_INVADING_FORCES_DEF = defeatInvadingForces;

        MissionDefinition holdTheChokepoint = new MissionDefinition(
                "pillager_hold_the_chokepoint",
                MissionType.HOLD_THE_CHOKEPOINT,
                ObjectiveType.SURVIVE_ASSAULT,
                Faction.PILLAGER_CONQUERORS,
                EnumSet.allOf(BaseTier.class),
                0.0f, 100.0f,
                100,
                Map.of(),
                100, 100,
                0.0f,
                List.of("WARRIOR", "ARMORED_ELITE", "COMMANDER"),
                "mission.terrafront.hold_the_chokepoint.name",
                "mission.terrafront.hold_the_chokepoint.desc"
        );
        DEFENSE_DEFINITIONS.add(holdTheChokepoint);
        HOLD_THE_CHOKEPOINT_DEF = holdTheChokepoint;
    }

    @Override
    public SubRegionMission[] generateMissions(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability
    ) {
        return generateMissionsWithSeedAndBase(regionX, regionZ, faction, baseTier, resistance, stability, BiomeCategory.STANDARD, 0L, null);
    }

    @Override
    public SubRegionMission[] generateMissionsWithBiome(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory
    ) {
        return generateMissionsWithSeedAndBase(regionX, regionZ, faction, baseTier, resistance, stability, biomeCategory, 0L, null);
    }

    @Override
    public SubRegionMission[] generateMissionsWithSeedAndBase(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            long seed,
            BlockPos baseAnchor
    ) {
        return generateMissionsWithSeedAndBase(regionX, regionZ, faction, baseTier, resistance, stability, biomeCategory, seed, baseAnchor, false);
    }

    @Override
    public SubRegionMission[] generateMissionsWithSeedAndBase(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            long seed,
            BlockPos baseAnchor,
            boolean isDefense
    ) {
        return generateMissionsWithTerrainAndElevation(
                regionX, regionZ, faction, baseTier, resistance, stability, biomeCategory, null, null, seed, baseAnchor, isDefense);
    }

    @Override
    public SubRegionMission[] generateMissionsWithTerrainAndElevation(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            com.terrafront.region.terrain.TerrainType[] subTerrains,
            int[] subElevations,
            long seed,
            BlockPos baseAnchor,
            boolean isDefense
    ) {
        return generateMissionsInternal(
                regionX, regionZ, faction, baseTier, resistance, stability,
                biomeCategory, subTerrains, null, subElevations, seed, null, baseAnchor, isDefense);
    }

    @Override
    public SubRegionMission[] generateMissionsWithTerrainElevationAndBaseSeed(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            com.terrafront.region.terrain.TerrainType[] subTerrains,
            int[] subElevations,
            long seed,
            long baseSeed,
            BlockPos baseAnchor,
            boolean isDefense
    ) {
        return generateMissionsInternal(
                regionX, regionZ, faction, baseTier, resistance, stability,
                biomeCategory, subTerrains, null, subElevations, seed, Long.valueOf(baseSeed), baseAnchor, isDefense);
    }

    @Override
    public SubRegionMission[] generateMissionsWithProfilesAndElevation(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile[] subProfiles,
            int[] subElevations,
            long seed,
            BlockPos baseAnchor,
            boolean isDefense
    ) {
        return generateMissionsInternal(
                regionX, regionZ, faction, baseTier, resistance, stability,
                biomeCategory, null, subProfiles, subElevations, seed, null, baseAnchor, isDefense);
    }

    @Override
    public SubRegionMission[] generateMissionsWithProfilesElevationAndBaseSeed(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile[] subProfiles,
            int[] subElevations,
            long seed,
            long baseSeed,
            BlockPos baseAnchor,
            boolean isDefense
    ) {
        return generateMissionsInternal(
                regionX, regionZ, faction, baseTier, resistance, stability,
                biomeCategory, null, subProfiles, subElevations, seed, Long.valueOf(baseSeed), baseAnchor, isDefense);
    }

    private SubRegionMission[] generateMissionsInternal(
            int regionX, int regionZ,
            Faction faction,
            BaseTier baseTier,
            float resistance,
            float stability,
            BiomeCategory biomeCategory,
            com.terrafront.region.terrain.TerrainType[] subTerrains,
            com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile[] subProfiles,
            int[] subElevations,
            long seed,
            Long explicitBaseSeed,
            BlockPos baseAnchor,
            boolean isDefense
    ) {
        SubRegionMission[] missions = new SubRegionMission[4];
        float clampedRes = Math.clamp(resistance, 0.0f, 100.0f);

        // Derive authoritative deterministic region seed
        long effectiveSeed = seed != 0L ? seed : ((regionX * 73856093L) ^ (regionZ * 19349663L));

        // Track regional mission type occurrences (max 2 of any type per region)
        Map<MissionType, Integer> regionTypeCounts = new EnumMap<>(MissionType.class);

        // DEFENSE PROTOCOL: Zero structure generation, co-fallback between Defeat Invading Forces and Hold The Chokepoint
        if (isDefense) {
            for (int i = 0; i < 4; i++) {
                int subX = i % 2;
                int subZ = i / 2;
                long subSeed = effectiveSeed ^ (subX * 83492791L) ^ (subZ * 4393139L)
                        ^ faction.id() ^ 0xDEFE1234ABCDL;

                MissionDefinition def = ((subSeed & 1) == 0) ? DEFEAT_INVADING_FORCES_DEF : HOLD_THE_CHOKEPOINT_DEF;
                com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile subProfile = resolveSubProfile(subProfiles, subTerrains, i);
                int subElevation = (subElevations != null && i < subElevations.length) ? subElevations[i] : 68;

                missions[i] = WeightedMissionSelector.selectAndGenerate(
                        List.of(def),
                        def,
                        regionX, regionZ,
                        subX, subZ,
                        faction,
                        BaseTier.BASE_TIER_0,
                        clampedRes,
                        biomeCategory,
                        subProfile,
                        subElevation,
                        subSeed,
                        regionTypeCounts
                );
            }
            return missions;
        }

        // Determine occupied base subregions & anchor subregion
        int occupiedBaseMask = MissionProfile.getOccupiedBaseSubRegionsMask(regionX, regionZ, baseTier, baseAnchor);
        int anchorSubBit = MissionProfile.getAnchorSubRegionBit(regionX, regionZ, baseAnchor);

        // Permanent unsalted base seed: derived from raw worldSeed when supplied, immune to partial victory rerolls
        long baseSeed = (explicitBaseSeed != null)
                ? explicitBaseSeed
                : MissionProfile.calculateBaseSeed(effectiveSeed, regionX, regionZ, baseAnchor);

        MissionProfile.HQWingContract hqContract = null;
        if (baseTier == BaseTier.BASE_TIER_2 && Integer.bitCount(occupiedBaseMask) == 2) {
            hqContract = MissionProfile.getHQWingContractFromBaseSeed(baseSeed, regionX, regionZ, baseAnchor);
        }

        // Prepare Mega Base 3 secondary variants (if Mega Base)
        List<MissionDefinition> megaSecondaryDefs = null;
        if (baseTier == BaseTier.BASE_TIER_3) {
            List<MissionDefinition> candidates = new ArrayList<>(List.of(
                    MEGA_WAR_ROOM_DEF, MEGA_MUNITIONS_DEF, MEGA_GATES_DEF, MEGA_GUNS_DEF, MEGA_COMMS_DEF
            ));
            // Deterministic shuffle of the 5 candidate variants using permanent base seed
            Random rng = new Random(WeightedMissionSelector.mix64(baseSeed ^ 0xCAFEBABE1234L));
            Collections.shuffle(candidates, rng);
            megaSecondaryDefs = candidates.subList(0, 3);
        }
        int megaSecondaryIdx = 0;

        // Pass 1: Resolve and assign mandatory base missions for occupied subregions using unsalted baseSeed
        for (int i = 0; i < 4; i++) {
            int subX = i % 2;
            int subZ = i / 2;
            int bit = subZ * 2 + subX;

            boolean isOccupiedByBase = (occupiedBaseMask & (1 << bit)) != 0;
            if (!isOccupiedByBase) {
                continue;
            }

            long subSeed = baseSeed ^ (subX * 83492791L) ^ (subZ * 4393139L)
                    ^ faction.id() ^ ((long) baseTier.id() << 32);

            MissionDefinition baseDef;
            if (baseTier == BaseTier.BASE_TIER_2) {
                baseDef = (hqContract != null)
                        ? hqContract.getDefinitionForBit(faction, bit)
                        : HQ_INTEL_DEF;
                if (baseDef == null) {
                    baseDef = HQ_INTEL_DEF;
                }
            } else if (bit == anchorSubBit) {
                baseDef = switch (baseTier) {
                    case BASE_TIER_1 -> OUTPOST_BASE_DEF;
                    case BASE_TIER_3 -> MEGA_COMMAND_DEF;
                    default -> FALLBACK_HARD_DEF;
                };
            } else if (baseTier == BaseTier.BASE_TIER_3) {
                baseDef = (megaSecondaryDefs != null && megaSecondaryIdx < megaSecondaryDefs.size())
                        ? megaSecondaryDefs.get(megaSecondaryIdx++)
                        : MEGA_WAR_ROOM_DEF;
            } else {
                baseDef = OUTPOST_BASE_DEF;
            }

            com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile subProfile = resolveSubProfile(subProfiles, subTerrains, i);
            int subElevation = (subElevations != null && i < subElevations.length) ? subElevations[i] : 68;

            missions[i] = WeightedMissionSelector.selectAndGenerate(
                    List.of(baseDef),
                    baseDef,
                    regionX, regionZ,
                    subX, subZ,
                    faction,
                    baseTier,
                    clampedRes,
                    biomeCategory,
                    subProfile,
                    subElevation,
                    subSeed,
                    regionTypeCounts
            );
        }

        // Pass 2: Resolve and assign regular missions for unoccupied subregions via progressive S-curve
        for (int i = 0; i < 4; i++) {
            if (missions[i] != null) {
                continue;
            }

            int subX = i % 2;
            int subZ = i / 2;

            long subSeed = effectiveSeed ^ (subX * 83492791L) ^ (subZ * 4393139L)
                    ^ faction.id() ^ ((long) baseTier.id() << 32);

            com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile subProfile = resolveSubProfile(subProfiles, subTerrains, i);
            boolean isRiverSub = subProfile != null && subProfile.primary() == com.terrafront.region.terrain.TerrainType.RIVER;
            boolean isOceanSub = subProfile != null && subProfile.primary() == com.terrafront.region.terrain.TerrainType.OCEAN;
            boolean isHardTier = WeightedMissionSelector.rollHardTier(clampedRes, subSeed);
            List<MissionDefinition> candidatePool = isHardTier ? HARD_DEFINITIONS : EASY_DEFINITIONS;
            MissionDefinition fallbackDef;
            if (isOceanSub) {
                fallbackDef = isHardTier
                        ? HARD_DEFINITIONS.stream().filter(d -> d.type() == MissionType.RIVER_SHIPYARD).findFirst().orElse(FALLBACK_HARD_DEF)
                        : EASY_DEFINITIONS.stream().filter(d -> d.type() == MissionType.RIVER_FISHING_VESSEL).findFirst().orElse(FALLBACK_EASY_DEF);
            } else if (isRiverSub) {
                fallbackDef = isHardTier
                        ? HARD_DEFINITIONS.stream().filter(d -> d.type() == MissionType.RIVER_DAM_DESTRUCTION).findFirst().orElse(FALLBACK_HARD_DEF)
                        : EASY_DEFINITIONS.stream().filter(d -> d.type() == MissionType.RIVER_FISHING_VESSEL).findFirst().orElse(FALLBACK_EASY_DEF);
            } else {
                fallbackDef = isHardTier ? FALLBACK_HARD_DEF : FALLBACK_EASY_DEF;
            }
            int subElevation = (subElevations != null && i < subElevations.length) ? subElevations[i] : 68;

            missions[i] = WeightedMissionSelector.selectAndGenerate(
                    candidatePool,
                    fallbackDef,
                    regionX, regionZ,
                    subX, subZ,
                    faction,
                    baseTier,
                    clampedRes,
                    biomeCategory,
                    subProfile,
                    subElevation,
                    subSeed,
                    regionTypeCounts
            );
        }

        return missions;
    }

    private static com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile resolveSubProfile(
            com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile[] subProfiles,
            com.terrafront.region.terrain.TerrainType[] subTerrains,
            int index
    ) {
        if (subProfiles != null && index < subProfiles.length && subProfiles[index] != null) {
            return subProfiles[index];
        }
        if (subTerrains != null && index < subTerrains.length && subTerrains[index] != null) {
            return new com.terrafront.region.terrain.TerrainClassifier.SubRegionMissionProfile(subTerrains[index], null, 100);
        }
        return null;
    }
}
