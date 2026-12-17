package com.warfront.mission.site;

import com.warfront.Warfront;
import com.warfront.block.WarfrontBlocks;
import com.warfront.mission.site.MissionTemplatePlacer.PlacementResult;
import com.warfront.mission.site.WaterSiteAnchorResolver.BargePlacement;
import com.warfront.mission.site.WaterSiteAnchorResolver.DamPlacement;
import com.warfront.mission.site.WaterSiteAnchorResolver.HullFootprintSpec;
import com.warfront.mission.site.WaterSiteAnchorResolver.ShipyardPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Water-safe structure assembly and diff-based objective target extraction for all River missions.
 * Pre-loads all required templates BEFORE mutating any blocks, protects non-natural/player blocks,
 * and collects placed positions & objective blocks strictly from actual diff modifications.
 */
public final class RiverMissionStructures {

    private RiverMissionStructures() {
    }

    public static final ResourceKey<LootTable> LOOT_FISHING_VESSEL = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "chests/river_fishing_vessel"));
    public static final ResourceKey<LootTable> LOOT_CARGO_BARGE = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "chests/river_cargo_barge"));
    public static final ResourceKey<LootTable> LOOT_DAM = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "chests/river_dam"));
    public static final ResourceKey<LootTable> LOOT_SHIPYARD = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "chests/river_shipyard"));

    private static final ResourceLocation CARGO_SHIP = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_cargo_ship");
    private static final ResourceLocation FISHING_VESSEL = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_fishing_vessel");
    private static final ResourceLocation FISHING_BOAT = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_fishing_boat");
    private static final ResourceLocation DAM_END = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_dam_end");
    private static final ResourceLocation DAM_MIDDLE = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_dam_middle");
    private static final ResourceLocation DAM_CONTROL_ROOM = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_dam_control_room");
    private static final ResourceLocation SHIPYARD_QUAY = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_shipyard_quay");
    private static final ResourceLocation SHIPYARD_CRANE_PIER = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_shipyard_crane_pier");
    private static final ResourceLocation SHIPYARD_HULL = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_shipyard_hull");
    private static final ResourceLocation SHIPYARD_STORAGE_PIER = ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "river/river_shipyard_storage_pier");

    public record CargoOrFishingResult(
            BlockPos anchor,
            List<BlockPos> allStructureBlocks,
            List<BlockPos> targetCrates,
            List<BlockPos> chestPositions,
            List<BoundingBox> walkableBoxes,
            List<GarrisonSpawn> garrisonSpawns
    ) {}

    public record DamResult(
            BlockPos anchor,
            List<BlockPos> allStructureBlocks,
            List<BlockPos> damWaterBlocks,
            List<BlockPos> chestPositions,
            List<BoundingBox> walkableBoxes,
            List<GarrisonSpawn> garrisonSpawns,
            BoundingBox dryLandBox
    ) {}

    public record ShipyardResult(
            BlockPos anchor,
            List<BlockPos> allStructureBlocks,
            List<BlockPos> craneBlocks,
            List<BlockPos> chestPositions,
            List<BoundingBox> walkableBoxes,
            List<GarrisonSpawn> garrisonSpawns,
            BoundingBox dryLandBox
    ) {}

    public record GarrisonSpawn(String role, BlockPos pos, double leashRadius, float yaw) {}

    private static CargoOrFishingResult emptyCargoOrFishing(BlockPos origin) {
        return new CargoOrFishingResult(origin, List.of(), List.of(), List.of(), List.of(), List.of());
    }

    // =========================================================================
    // 1. Fishing Vessel (17 x 10 x 7 + up to 3 randomly placed 8 x 3 x 5 boats)
    // =========================================================================
    public static CargoOrFishingResult buildFishingVessel(
            ServerLevel level,
            BargePlacement placement,
            MissionSiteSnapshot snapshot
    ) {
        HullFootprintSpec spec = HullFootprintSpec.fishingVessel();
        Vec3i baseSize = new Vec3i(spec.length(), spec.height(), spec.width());
        Rotation rot = placement.rotation();
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(placement.minCorner(), baseSize, rot);

        Optional<StructureTemplate> tpl = MissionTemplatePlacer.loadTemplate(level, FISHING_VESSEL);
        if (tpl.isEmpty()) {
            return emptyCargoOrFishing(origin);
        }
        Optional<StructureTemplate> boatTpl = MissionTemplatePlacer.loadTemplate(level, FISHING_BOAT);

        Set<BlockPos> allPlaced = new LinkedHashSet<>();
        Set<BlockPos> modified = new LinkedHashSet<>();
        dredgeAndClearHullAir(level, origin, spec, rot, placement.waterY(), snapshot, allPlaced);

        PlacementResult mainRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, tpl.get(), origin, rot, snapshot, true);
        if (mainRes == null) {
            return emptyCargoOrFishing(origin);
        }
        modified.addAll(mainRes.modifiedPositions());

        List<BoundingBox> walkable = new ArrayList<>();
        walkable.add(transformBox(origin, 1, 2, 1, 15, 7, 5, rot));

        float baseYaw = MissionTemplatePlacer.transformYaw(-90.0F, rot);
        List<GarrisonSpawn> spawns = new ArrayList<>();
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 10, 3, 2, rot), 6.0D, baseYaw));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 10, 3, 4, rot), 6.0D, baseYaw));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 13, 3, 2, rot), 6.0D, baseYaw));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 13, 3, 4, rot), 6.0D, baseYaw));
        spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 6, 3, 3, rot), 5.0D, baseYaw));

        if (boatTpl.isPresent()) {
            for (int[] off : placement.auxOffsets()) {
                BlockPos bOrigin = MissionTemplatePlacer.transformLocalPos(origin, off[0], 1, off[1], rot);
                PlacementResult bRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                        level, boatTpl.get(), bOrigin, rot, snapshot, true);
                if (bRes != null) {
                    modified.addAll(bRes.modifiedPositions());
                    walkable.add(transformBox(bOrigin, 1, 1, 1, 6, 3, 3, rot));
                    spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(bOrigin, 3, 1, 2, rot), 3.0D, baseYaw));
                    spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(bOrigin, 6, 1, 2, rot), 3.0D, baseYaw));
                }
            }
        }

        List<BlockPos> chests = new ArrayList<>();
        extractTargetsAndChests(level, modified, allPlaced, null, chests, null,
                LOOT_FISHING_VESSEL, level.getSeed() ^ origin.asLong());

        return new CargoOrFishingResult(origin, new ArrayList<>(allPlaced), List.of(), chests, walkable, spawns);
    }

    // =========================================================================
    // 1B. Compact Skiff Skirmish (Stage-2 Fallback: up to 3 x 8x3x5 boats)
    // =========================================================================
    public static CargoOrFishingResult buildCompactSkiffSkirmish(
            ServerLevel level,
            BargePlacement placement,
            MissionSiteSnapshot snapshot
    ) {
        HullFootprintSpec spec = HullFootprintSpec.compactSkiff();
        Vec3i baseSize = new Vec3i(spec.length(), spec.height(), spec.width());
        Rotation rot = placement.rotation();
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(placement.minCorner(), baseSize, rot);

        Optional<StructureTemplate> boatTpl = MissionTemplatePlacer.loadTemplate(level, FISHING_BOAT);
        if (boatTpl.isEmpty()) {
            return emptyCargoOrFishing(origin);
        }

        Set<BlockPos> allPlaced = new LinkedHashSet<>();
        Set<BlockPos> modified = new LinkedHashSet<>();
        dredgeAndClearHullAir(level, origin, spec, rot, placement.waterY(), snapshot, allPlaced);

        PlacementResult mainRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, boatTpl.get(), origin, rot, snapshot, true);
        if (mainRes == null) {
            return emptyCargoOrFishing(origin);
        }
        modified.addAll(mainRes.modifiedPositions());

        List<BoundingBox> walkable = new ArrayList<>();
        walkable.add(transformBox(origin, 1, 1, 1, 6, 3, 3, rot));

        float baseYaw = MissionTemplatePlacer.transformYaw(-90.0F, rot);
        List<GarrisonSpawn> spawns = new ArrayList<>();
        spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 3, 1, 2, rot), 3.0D, baseYaw));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 6, 1, 2, rot), 3.0D, baseYaw));

        for (int[] off : placement.auxOffsets()) {
            BlockPos bOrigin = MissionTemplatePlacer.transformLocalPos(origin, off[0], 0, off[1], rot);
            PlacementResult bRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                    level, boatTpl.get(), bOrigin, rot, snapshot, true);
            if (bRes != null) {
                modified.addAll(bRes.modifiedPositions());
                walkable.add(transformBox(bOrigin, 1, 1, 1, 6, 3, 3, rot));
                spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(bOrigin, 3, 1, 2, rot), 3.0D, baseYaw));
                spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(bOrigin, 6, 1, 2, rot), 3.0D, baseYaw));
            }
        }

        List<BlockPos> chests = new ArrayList<>();
        extractTargetsAndChests(level, modified, allPlaced, null, chests, null,
                LOOT_FISHING_VESSEL, level.getSeed() ^ origin.asLong());

        return new CargoOrFishingResult(origin, new ArrayList<>(allPlaced), List.of(), chests, walkable, spawns);
    }

    // =========================================================================
    // 2. Cargo Ship (Unified Caravel 25 x 18 x 11)
    // =========================================================================
    public static CargoOrFishingResult buildCargoBarge(
            ServerLevel level,
            BargePlacement placement,
            MissionSiteSnapshot snapshot
    ) {
        HullFootprintSpec spec = HullFootprintSpec.cargoBarge();
        Vec3i totalSize = new Vec3i(spec.length(), spec.height(), spec.width());
        Rotation rot = placement.rotation();
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(placement.minCorner(), totalSize, rot);

        Optional<StructureTemplate> shipTpl = MissionTemplatePlacer.loadTemplate(level, CARGO_SHIP);
        if (shipTpl.isEmpty()) {
            return emptyCargoOrFishing(origin);
        }

        Set<BlockPos> allPlaced = new LinkedHashSet<>();
        Set<BlockPos> modified = new LinkedHashSet<>();
        dredgeAndClearHullAir(level, origin, spec, rot, placement.waterY(), snapshot, allPlaced);

        PlacementResult shipRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, shipTpl.get(), origin, rot, snapshot, true);
        if (shipRes == null) {
            return emptyCargoOrFishing(origin);
        }
        modified.addAll(shipRes.modifiedPositions());

        List<BlockPos> chests = new ArrayList<>();
        extractTargetsAndChests(level, modified, allPlaced, null, chests, null,
                LOOT_CARGO_BARGE, level.getSeed() ^ origin.asLong());

        List<BoundingBox> walkable = List.of(
                transformBox(origin, 2, 1, 1, 23, 9, 9, rot),
                transformBox(origin, 11, 13, 4, 13, 16, 6, rot)
        );
        float bowYaw = MissionTemplatePlacer.transformYaw(-90.0F, rot);
        List<GarrisonSpawn> spawns = List.of(
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 9, 4, 2, rot), 6.0D, bowYaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 11, 4, 2, rot), 6.0D, bowYaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 13, 4, 2, rot), 6.0D, bowYaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 9, 4, 8, rot), 6.0D, bowYaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 11, 4, 8, rot), 6.0D, bowYaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 13, 4, 8, rot), 6.0D, bowYaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 14, 4, 4, rot), 8.0D, bowYaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 14, 4, 6, rot), 8.0D, bowYaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 18, 7, 5, rot), 5.0D, bowYaw),
                new GarrisonSpawn("COMMANDER", MissionTemplatePlacer.transformLocalPos(origin, 20, 4, 5, rot), 5.0D, bowYaw),
                new GarrisonSpawn("SCOUT", MissionTemplatePlacer.transformLocalPos(origin, 12, 14, 5, rot), 1.0D, bowYaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 13, 1, 5, rot), 8.0D, bowYaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 19, 1, 5, rot), 8.0D, bowYaw)
        );

        return new CargoOrFishingResult(origin, new ArrayList<>(allPlaced), chests, chests, walkable, spawns);
    }

    // =========================================================================
    // 3. River Dam (Bank-to-Bank Bridgeheads + Odd Middle Spans + Control Room)
    // =========================================================================
    public static DamResult buildDam(
            ServerLevel level,
            DamPlacement placement,
            MissionSiteSnapshot snapshot
    ) {
        int middleCount = Math.max(1, placement.middleCount());
        if ((middleCount & 1) == 0) {
            middleCount++;
        }
        final int totalLen = 14 + 5 * middleCount;
        final int totalWid = 13;
        final int totalHeight = 14;
        Rotation rot = placement.rotation();
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(
                placement.minCorner(), new Vec3i(totalLen, totalHeight, totalWid), rot);

        Optional<StructureTemplate> endTpl = MissionTemplatePlacer.loadTemplate(level, DAM_END);
        Optional<StructureTemplate> midTpl = MissionTemplatePlacer.loadTemplate(level, DAM_MIDDLE);
        Optional<StructureTemplate> ctrlTpl = MissionTemplatePlacer.loadTemplate(level, DAM_CONTROL_ROOM);
        if (endTpl.isEmpty() || midTpl.isEmpty() || ctrlTpl.isEmpty()) {
            return new DamResult(origin, List.of(), List.of(), List.of(), List.of(), List.of(), placement.dryLandBox());
        }

        Set<BlockPos> allPlaced = new LinkedHashSet<>();
        Set<BlockPos> modified = new LinkedHashSet<>();
        Set<BlockPos> damWaterSet = new LinkedHashSet<>();

        int ctrlIndex = middleCount / 2;
        int ctrlX = 7 + ctrlIndex * 5;
        int endBX = 7 + middleCount * 5;
        int waterY = placement.waterY();

        clearAboveDeckRegion(level, origin, rot, 0, totalLen - 1, 0, 6, 4, 15, snapshot, allPlaced);
        clearAboveDeckRegion(level, origin, rot, ctrlX, ctrlX + 4, 7, 12, 4, 13, snapshot, allPlaced);
        dredgeWaterBasin(level, origin, rot, ctrlX, ctrlX + 4, 7, 12, waterY, snapshot, allPlaced);

        // 1. Bank A End (0..6, z=0..6)
        PlacementResult endARes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, endTpl.get(), origin, rot, snapshot, true);
        if (endARes != null) modified.addAll(endARes.modifiedPositions());

        // 2. Odd Middle Spans (x=7..endBX-1) with Control Room at center slot
        for (int i = 0; i < middleCount; i++) {
            int segX = 7 + i * 5;
            BlockPos segOrigin = MissionTemplatePlacer.transformLocalPos(origin, segX, 0, 0, rot);
            boolean isCtrl = (i == ctrlIndex);
            PlacementResult segRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                    level, isCtrl ? ctrlTpl.get() : midTpl.get(), segOrigin, rot, snapshot, true);
            if (segRes != null) {
                modified.addAll(segRes.modifiedPositions());
                for (BlockPos p : segRes.modifiedPositions()) {
                    if (p.getY() > waterY) continue;
                    BlockState bs = level.getBlockState(p);
                    if (bs.isAir() || bs.is(Blocks.WATER) || isRiverIce(bs)) continue;
                    if (isCtrl) {
                        int[] local = MissionTemplatePlacer.inverseTransformLocalXZ(segOrigin, p.getX(), p.getZ(), rot);
                        if (local[1] < 0 || local[1] > 6) continue;
                    }
                    damWaterSet.add(p.immutable());
                }
            }
        }

        // 3. Bank B End rotated 180° so open entry faces outward onto opposite bank
        BlockPos endBOrigin = MissionTemplatePlacer.transformLocalPos(origin, endBX + 6, 0, 6, rot);
        Rotation endBRot = rot.getRotated(Rotation.CLOCKWISE_180);
        PlacementResult endBRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, endTpl.get(), endBOrigin, endBRot, snapshot, true);
        if (endBRes != null) modified.addAll(endBRes.modifiedPositions());

        // 4. Water-blocking riverbed masonry wall under entire dam + pillar-only support under Control Room
        buildDamRiverbedWall(level, origin, rot, totalLen, endBX, waterY - 2, snapshot, allPlaced, damWaterSet);
        BlockState darkLog = Blocks.DARK_OAK_LOG.defaultBlockState();
        BlockState cobble = Blocks.COBBLESTONE.defaultBlockState();
        int[][] ctrlPillars = { { ctrlX, 12 }, { ctrlX + 4, 12 } };
        for (int[] c : ctrlPillars) {
            BlockPos p = MissionTemplatePlacer.transformLocalPos(origin, c[0], 0, c[1], rot);
            MissionTemplatePlacer.buildTowerFoundationColumn(level, p.getX(), p.getZ(), waterY - 2, cobble, darkLog, allPlaced, snapshot);
        }

        List<BlockPos> chests = new ArrayList<>();
        extractTargetsAndChests(level, modified, allPlaced, null, chests, null,
                LOOT_DAM, level.getSeed() ^ origin.asLong());

        List<BoundingBox> walkable = List.of(
                transformBox(origin, 0, 3, 0, totalLen - 1, 7, 6, rot),
                transformBox(origin, ctrlX, 3, 6, ctrlX + 4, 8, 12, rot),
                transformBox(origin, 1, 7, 0, 5, 11, 6, rot),
                transformBox(origin, endBX + 1, 7, 0, endBX + 5, 11, 6, rot)
        );

        float yawEast = MissionTemplatePlacer.transformYaw(-90.0F, rot);
        float yawWest = MissionTemplatePlacer.transformYaw(90.0F, rot);
        List<GarrisonSpawn> spawns = new ArrayList<>();
        // 1 Ironclad in each end bridgehead
        spawns.add(new GarrisonSpawn("IRONCLAD", MissionTemplatePlacer.transformLocalPos(origin, 3, 4, 3, rot), 5.0D, yawWest));
        spawns.add(new GarrisonSpawn("IRONCLAD", MissionTemplatePlacer.transformLocalPos(origin, endBX + 3, 4, 3, rot), 5.0D, yawEast));
        // 2 Marksmen in each open watchtower
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 2, 8, 2, rot), 2.5D, yawWest));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 4, 8, 4, rot), 2.5D, yawEast));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, endBX + 2, 8, 2, rot), 2.5D, yawWest));
        spawns.add(new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, endBX + 4, 8, 4, rot), 2.5D, yawEast));
        // 1 Commander + 1 Armored Elite inside the Control Room
        spawns.add(new GarrisonSpawn("COMMANDER", MissionTemplatePlacer.transformLocalPos(origin, ctrlX + 1, 4, 8, rot), 5.0D, yawEast));
        spawns.add(new GarrisonSpawn("ARMORED_ELITE", MissionTemplatePlacer.transformLocalPos(origin, ctrlX + 3, 4, 8, rot), 5.0D, yawWest));
        // Warriors patrolling along the covered bridge span
        if (middleCount == 1) {
            spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 5, 4, 3, rot), 8.0D, yawEast));
            spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, endBX + 1, 4, 3, rot), 8.0D, yawWest));
        } else {
            int maxBridgeWarriors = Math.min(6, middleCount - 1);
            int placedWarriors = 0;
            for (int i = 0; i < middleCount && placedWarriors < maxBridgeWarriors; i++) {
                if (i == ctrlIndex) continue;
                int wx = 7 + i * 5 + 2;
                float wyaw = (i < ctrlIndex) ? yawWest : yawEast;
                spawns.add(new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, wx, 4, 3, rot), 8.0D, wyaw));
                placedWarriors++;
            }
        }

        return new DamResult(origin, new ArrayList<>(allPlaced), new ArrayList<>(damWaterSet), chests, walkable, spawns, placement.dryLandBox());
    }

    private static void buildDamRiverbedWall(
            ServerLevel level, BlockPos origin, Rotation rot,
            int totalLen, int endBX, int startY,
            MissionSiteSnapshot snapshot, Set<BlockPos> allPlaced, Set<BlockPos> damWaterSet
    ) {
        BlockState[] masonry = {
                Blocks.STONE_BRICKS.defaultBlockState(),
                Blocks.COBBLESTONE.defaultBlockState(),
                Blocks.CRACKED_STONE_BRICKS.defaultBlockState(),
                Blocks.MOSSY_STONE_BRICKS.defaultBlockState()
        };
        for (int lx = 0; lx < totalLen; lx++) {
            boolean inSpan = lx >= 7 && lx < endBX;
            for (int lz = 0; lz <= 6; lz++) {
                boolean isOuterEdge = (lz == 0 || lz == 6);
                if (isOuterEdge) {
                    if (inSpan) {
                        int segRel = (lx - 7) % 5;
                        if (segRel != 0 && segRel != 4) continue;
                    } else {
                        int endRel = (lx < 7) ? lx : (totalLen - 1 - lx);
                        if (endRel % 2 != 0) continue;
                    }
                }
                BlockPos colBase = MissionTemplatePlacer.transformLocalPos(origin, lx, 0, lz, rot);
                if (!level.hasChunkAt(colBase)) continue;
                BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos(colBase.getX(), startY, colBase.getZ());
                for (int d = 0; d < 20; d++) {
                    BlockState existing = level.getBlockState(mp);
                    boolean replaceable = existing.isAir() || existing.liquid()
                            || !existing.blocksMotion() || isRiverIce(existing);
                    if (!replaceable) break;
                    int idx = Math.floorMod(lx * 7 + lz * 13 + d * 3, masonry.length);
                    BlockPos imm = mp.immutable();
                    setSnapshotBlock(level, snapshot, imm, masonry[idx], allPlaced);
                    if (inSpan) {
                        damWaterSet.add(imm);
                    }
                    mp.setY(mp.getY() - 1);
                }
            }
        }
    }

    // =========================================================================
    // 4. River Shipyard (26x35 Shore-Anchored U-Shaped Twin Piers + Quay + Hull)
    // =========================================================================
    public static ShipyardResult buildShipyard(
            ServerLevel level,
            ShipyardPlacement placement,
            MissionSiteSnapshot snapshot
    ) {
        final int coreLen = 26;
        final int coreWid = 35;
        final int coreHeight = 16;
        Rotation rot = placement.rotation();
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(
                placement.minCorner(), new Vec3i(coreLen, coreHeight, coreWid), rot);

        Optional<StructureTemplate> quayTpl = MissionTemplatePlacer.loadTemplate(level, SHIPYARD_QUAY);
        Optional<StructureTemplate> cranePierTpl = MissionTemplatePlacer.loadTemplate(level, SHIPYARD_CRANE_PIER);
        Optional<StructureTemplate> hullTpl = MissionTemplatePlacer.loadTemplate(level, SHIPYARD_HULL);
        Optional<StructureTemplate> storagePierTpl = MissionTemplatePlacer.loadTemplate(level, SHIPYARD_STORAGE_PIER);
        if (quayTpl.isEmpty() || cranePierTpl.isEmpty() || hullTpl.isEmpty() || storagePierTpl.isEmpty()) {
            return new ShipyardResult(origin, List.of(), List.of(), List.of(), List.of(), List.of(), placement.dryLandBox());
        }
        Optional<StructureTemplate> boatTpl = MissionTemplatePlacer.loadTemplate(level, FISHING_BOAT);

        Set<BlockPos> allPlaced = new LinkedHashSet<>();
        Set<BlockPos> modified = new LinkedHashSet<>();
        List<BlockPos> craneBlocks = new ArrayList<>();
        List<BlockPos> chestPositions = new ArrayList<>();

        clearAboveDeckRegion(level, origin, rot, 0, 5, 0, 34, 3, 14, snapshot, allPlaced);
        clearAboveDeckRegion(level, origin, rot, 6, 25, 0, 12, 3, 16, snapshot, allPlaced);
        clearAboveDeckRegion(level, origin, rot, 6, 23, 13, 21, 3, 12, snapshot, allPlaced);
        clearAboveDeckRegion(level, origin, rot, 6, 25, 22, 34, 3, 16, snapshot, allPlaced);
        dredgeWaterBasin(level, origin, rot, 6, 23, 13, 21, placement.waterY(), snapshot, allPlaced);

        // 1. Rear Connecting Quay (0..5, z=0..34)
        PlacementResult qRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, quayTpl.get(), origin, rot, snapshot, true);
        if (qRes != null) modified.addAll(qRes.modifiedPositions());
        buildPierCornerPilings(level, origin, rot, 0, 5, 0, 34, placement.waterY() - 2, snapshot, allPlaced);
        buildPierCornerPilings(level, origin, rot, 0, 5, 12, 22, placement.waterY() - 2, snapshot, allPlaced);

        // 2. Left Crane Pier with 2 Jib Cranes (6..25, z=0..12)
        BlockPos cpOrigin = MissionTemplatePlacer.transformLocalPos(origin, 6, 0, 0, rot);
        PlacementResult crRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, cranePierTpl.get(), cpOrigin, rot, snapshot, true);
        if (crRes != null) {
            int craneTrackMinY = cpOrigin.getY() + 4;
            for (BlockPos p : crRes.modifiedPositions()) {
                BlockState bs = level.getBlockState(p);
                if (!bs.isAir() && !bs.is(Blocks.WATER) && !isRiverIce(bs)) {
                    allPlaced.add(p);
                    if (p.getY() >= craneTrackMinY) {
                        craneBlocks.add(p);
                    }
                }
            }
        }
        buildPierCornerPilings(level, origin, rot, 6, 25, 0, 12, placement.waterY() - 2, snapshot, allPlaced);

        // 3. Center Half-Built Ship Hull + Riverbed Keel Cradle Pilings (6..23, z=13..21)
        BlockPos hullOrigin = MissionTemplatePlacer.transformLocalPos(origin, 6, 0, 13, rot);
        PlacementResult hRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, hullTpl.get(), hullOrigin, rot, snapshot, true);
        if (hRes != null) modified.addAll(hRes.modifiedPositions());
        buildHullKeelPilings(level, hullOrigin, rot, placement.waterY() - 2, snapshot, allPlaced);

        // 4. Right Naval Storage Hall Pier (6..25, z=22..34)
        BlockPos spOrigin = MissionTemplatePlacer.transformLocalPos(origin, 6, 0, 22, rot);
        PlacementResult spRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, storagePierTpl.get(), spOrigin, rot, snapshot, true);
        if (spRes != null) modified.addAll(spRes.modifiedPositions());
        buildPierCornerPilings(level, origin, rot, 6, 25, 22, 34, placement.waterY() - 2, snapshot, allPlaced);

        // 5. Optional Small Supply Boat docked under outward Crane 2
        if (placement.supplyBoatFree() && boatTpl.isPresent()) {
            BlockPos boatOrigin = MissionTemplatePlacer.transformLocalPos(origin, 17, 1, -6, rot);
            PlacementResult bRes = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                    level, boatTpl.get(), boatOrigin, rot, snapshot, true);
            if (bRes != null) modified.addAll(bRes.modifiedPositions());
        }

        extractTargetsAndChests(level, modified, allPlaced, null, chestPositions, null,
                LOOT_SHIPYARD, level.getSeed() ^ origin.asLong());

        List<BoundingBox> walkable = List.of(
                transformBox(origin, 0, 2, 0, 5, 7, 34, rot),
                transformBox(origin, 6, 2, 0, 25, 8, 12, rot),
                transformBox(origin, 6, 2, 13, 23, 8, 21, rot),
                transformBox(origin, 6, 2, 22, 25, 8, 34, rot)
        );

        float yaw = MissionTemplatePlacer.transformYaw(-90.0F, rot);
        List<GarrisonSpawn> spawns = List.of(
                // Quay (3)
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 3, 3, 6, rot), 8.0D, yaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 3, 3, 17, rot), 6.0D, yaw),
                new GarrisonSpawn("COMMANDER", MissionTemplatePlacer.transformLocalPos(origin, 3, 3, 28, rot), 7.0D, yaw),
                // Crane Pier (5)
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 8, 3, 3, rot), 8.0D, yaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 10, 3, 10, rot), 8.0D, yaw),
                new GarrisonSpawn("CANNONEER", MissionTemplatePlacer.transformLocalPos(origin, 16, 3, 6, rot), 5.0D, yaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 18, 3, 2, rot), 5.0D, yaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 24, 3, 6, rot), 5.0D, yaw),
                // Half-Built Hull (2)
                new GarrisonSpawn("ARMORED_ELITE", MissionTemplatePlacer.transformLocalPos(origin, 12, 4, 17, rot), 7.0D, yaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 18, 4, 17, rot), 7.0D, yaw),
                // Storage Pier (3)
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 11, 3, 29, rot), 8.0D, yaw),
                new GarrisonSpawn("WARRIOR", MissionTemplatePlacer.transformLocalPos(origin, 17, 3, 29, rot), 8.0D, yaw),
                new GarrisonSpawn("MARKSMAN", MissionTemplatePlacer.transformLocalPos(origin, 24, 3, 28, rot), 6.0D, yaw)
        );

        return new ShipyardResult(origin, new ArrayList<>(allPlaced), craneBlocks, chestPositions, walkable, spawns, placement.dryLandBox());
    }

    private static void buildHullKeelPilings(
            ServerLevel level, BlockPos hullOrigin, Rotation rot, int startY,
            MissionSiteSnapshot snapshot, Set<BlockPos> allPlaced
    ) {
        BlockState log = Blocks.DARK_OAK_LOG.defaultBlockState();
        BlockState cobble = Blocks.COBBLESTONE.defaultBlockState();
        int[][] cradleCols = {
                { 2, 2 }, { 2, 4 }, { 2, 6 },
                { 6, 2 }, { 6, 4 }, { 6, 6 },
                { 10, 2 }, { 10, 4 }, { 10, 6 },
                { 14, 2 }, { 14, 4 }, { 14, 6 },
                { 0, 3 }, { 0, 5 }, { 5, 0 }, { 11, 8 }
        };
        for (int[] c : cradleCols) {
            BlockPos p = MissionTemplatePlacer.transformLocalPos(hullOrigin, c[0], 0, c[1], rot);
            MissionTemplatePlacer.buildTowerFoundationColumn(level, p.getX(), p.getZ(), startY, cobble, log, allPlaced, snapshot);
        }
    }

    // =========================================================================
    // Shared Modular Assembly & Post-Placement Helpers
    // =========================================================================

    private static void dredgeAndClearHullAir(
            ServerLevel level,
            BlockPos origin,
            HullFootprintSpec spec,
            Rotation rot,
            int waterY,
            MissionSiteSnapshot snapshot,
            Set<BlockPos> allPlaced
    ) {
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        boolean[][] mask = spec.hullMask();
        for (int lx = 0; lx < spec.length(); lx++) {
            for (int lz = 0; lz < spec.width(); lz++) {
                if (!mask[lx][lz]) continue;
                BlockPos colBase = MissionTemplatePlacer.transformLocalPos(origin, lx, 0, lz, rot);
                if (!level.hasChunkAt(colBase)) continue;
                for (int wy = waterY - 1; wy <= waterY; wy++) {
                    BlockPos wp = new BlockPos(colBase.getX(), wy, colBase.getZ());
                    BlockState cur = level.getBlockState(wp);
                    if (!cur.is(Blocks.WATER) && !cur.isAir()
                            && SubregionWaterMap.isSafeNaturalModifiableBlock(cur, wp, null)) {
                        setSnapshotBlock(level, snapshot, wp, water, allPlaced);
                    }
                }
                for (int ay = 1; ay <= spec.height(); ay++) {
                    BlockPos ap = new BlockPos(colBase.getX(), waterY + ay, colBase.getZ());
                    BlockState cur = level.getBlockState(ap);
                    if (!cur.isAir() && SubregionWaterMap.isSafeNaturalModifiableBlock(cur, ap, null)) {
                        setSnapshotBlock(level, snapshot, ap, air, allPlaced);
                    }
                }
            }
        }
    }

    private static void dredgeWaterBasin(
            ServerLevel level, BlockPos origin, Rotation rot,
            int x0, int x1, int z0, int z1, int waterY,
            MissionSiteSnapshot snapshot, Set<BlockPos> allPlaced
    ) {
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                BlockPos colBase = MissionTemplatePlacer.transformLocalPos(origin, lx, 0, lz, rot);
                if (!level.hasChunkAt(colBase)) continue;
                for (int wy = waterY - 1; wy <= waterY; wy++) {
                    BlockPos wp = new BlockPos(colBase.getX(), wy, colBase.getZ());
                    BlockState cur = level.getBlockState(wp);
                    if (!cur.is(Blocks.WATER) && !cur.isAir()
                            && SubregionWaterMap.isSafeNaturalModifiableBlock(cur, wp, null)) {
                        setSnapshotBlock(level, snapshot, wp, water, allPlaced);
                    }
                }
            }
        }
    }

    private static void clearAboveDeckRegion(
            ServerLevel level, BlockPos origin, Rotation rot,
            int x0, int x1, int z0, int z1, int yMin, int yMax,
            MissionSiteSnapshot snapshot, Set<BlockPos> allPlaced
    ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                for (int ly = yMin; ly <= yMax; ly++) {
                    BlockPos p = MissionTemplatePlacer.transformLocalPos(origin, lx, ly, lz, rot);
                    if (!level.hasChunkAt(p)) continue;
                    BlockState cur = level.getBlockState(p);
                    if (!cur.isAir() && !cur.is(Blocks.WATER)
                            && SubregionWaterMap.isSafeNaturalModifiableBlock(cur, p, null)) {
                        setSnapshotBlock(level, snapshot, p, air, allPlaced);
                    }
                }
            }
        }
    }

    private static void setSnapshotBlock(
            ServerLevel level, MissionSiteSnapshot snapshot, BlockPos pos, BlockState state, Set<BlockPos> allPlaced
    ) {
        BlockPos imm = pos.immutable();
        if (snapshot != null) {
            snapshot.setBlock(level, imm, state, Block.UPDATE_CLIENTS);
        } else {
            level.setBlock(imm, state, Block.UPDATE_CLIENTS);
        }
        allPlaced.add(imm);
    }

    private static void placeProtectedBlock(
            ServerLevel level, MissionSiteSnapshot snapshot, BlockPos pos, BlockState state, Set<BlockPos> allPlaced
    ) {
        if (!level.hasChunkAt(pos)) return;
        BlockState cur = level.getBlockState(pos);
        if (!cur.isAir() && !SubregionWaterMap.isSafeNaturalModifiableBlock(cur, pos, null)) {
            return;
        }
        MissionTemplatePlacer.placeStructureBlock(level, snapshot, pos, state, allPlaced);
    }

    private static void extractTargetsAndChests(
            ServerLevel level,
            Set<BlockPos> modifiedPositions,
            Set<BlockPos> allPlaced,
            List<BlockPos> cratesOut,
            List<BlockPos> chestsOut,
            List<BlockPos> doorsOut,
            ResourceKey<LootTable> lootTable,
            long lootSeed
    ) {
        for (BlockPos p : modifiedPositions) {
            if (!level.hasChunkAt(p)) continue;
            BlockState state = level.getBlockState(p);
            if (!state.isAir() && !state.is(Blocks.WATER) && !isRiverIce(state)) {
                allPlaced.add(p);
            }
            if (chestsOut != null && state.is(Blocks.CHEST) && lootTable != null) {
                ForestMissionStructures.assignChestLootTable(level, p, lootTable, lootSeed ^ (p.asLong() * 0x9E3779B97F4A7C15L));
                if (!chestsOut.contains(p)) {
                    chestsOut.add(p);
                }
            }
            if (cratesOut != null && state.is(WarfrontBlocks.AMMO_RACK.get())) {
                cratesOut.add(p);
            }
            if (doorsOut != null && state.is(Blocks.IRON_DOOR)
                    && state.hasProperty(DoorBlock.HALF)
                    && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                doorsOut.add(p);
            }
        }
    }

    private static void buildPierCornerPilings(
            ServerLevel level, BlockPos origin, Rotation rot,
            int x0, int x1, int z0, int z1, int startY,
            MissionSiteSnapshot snapshot, Set<BlockPos> allPlaced
    ) {
        BlockState log = Blocks.DARK_OAK_LOG.defaultBlockState();
        BlockState cobble = Blocks.COBBLESTONE.defaultBlockState();
        int[][] corners = { { x0, z0 }, { x1, z0 }, { x0, z1 }, { x1, z1 } };
        for (int[] c : corners) {
            BlockPos p = MissionTemplatePlacer.transformLocalPos(origin, c[0], 0, c[1], rot);
            MissionTemplatePlacer.buildTowerFoundationColumn(level, p.getX(), p.getZ(), startY, cobble, log, allPlaced, snapshot);
        }
    }

    private static void buildConnectingWalkway(
            ServerLevel level, BlockPos origin, Rotation rot,
            int x0, int x1, int z0, int z1,
            MissionSiteSnapshot snapshot, Set<BlockPos> allPlaced
    ) {
        BlockState plank = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState trim = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                BlockPos p = MissionTemplatePlacer.transformLocalPos(origin, lx, 2, lz, rot);
                if (!level.hasChunkAt(p)) continue;
                BlockState fill = (lx == x0 || lx == x1 || lz == z0 || lz == z1) ? trim : plank;
                placeProtectedBlock(level, snapshot, p, fill, allPlaced);
            }
        }
    }

    private static void clearWalkwayEntrance(
            ServerLevel level, BlockPos origin, Rotation rot,
            int x0, int x1, int z0, int z1,
            MissionSiteSnapshot snapshot
    ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                for (int ly = 3; ly <= 4; ly++) {
                    BlockPos p = MissionTemplatePlacer.transformLocalPos(origin, lx, ly, lz, rot);
                    if (!level.hasChunkAt(p)) continue;
                    BlockState cur = level.getBlockState(p);
                    if (!cur.isAir() && (cur.getBlock() instanceof net.minecraft.world.level.block.FenceBlock
                            || cur.is(Blocks.LANTERN)
                            || SubregionWaterMap.isSafeNaturalModifiableBlock(cur, p, null))) {
                        if (snapshot != null) {
                            snapshot.setBlock(level, p, air, Block.UPDATE_CLIENTS);
                        } else {
                            level.setBlock(p, air, Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
    }

    private static Rotation composeRotation(Rotation a, Rotation b) {
        int idx = (a.ordinal() + b.ordinal()) & 3;
        return Rotation.values()[idx];
    }

    private static BlockPos transformSubBoxMinCorner(
            BlockPos compositeOrigin, Rotation compositeRot, int subX, int subZ, int subW, int subD
    ) {
        BlockPos c1 = MissionTemplatePlacer.transformLocalPos(compositeOrigin, subX, 0, subZ, compositeRot);
        BlockPos c2 = MissionTemplatePlacer.transformLocalPos(compositeOrigin, subX + subW - 1, 0, subZ + subD - 1, compositeRot);
        return new BlockPos(Math.min(c1.getX(), c2.getX()), compositeOrigin.getY(), Math.min(c1.getZ(), c2.getZ()));
    }

    public static BoundingBox transformBox(
            BlockPos origin, int lx0, int ly0, int lz0, int lx1, int ly1, int lz1, Rotation rot
    ) {
        BlockPos[] bounds = MissionTemplatePlacer.transformLocalBounds(
                origin, new BlockPos(lx0, ly0, lz0), new BlockPos(lx1, ly1, lz1), rot);
        return BoundingBox.fromCorners(bounds[0], bounds[1]);
    }

    private static boolean isRiverIce(BlockState state) {
        return state.is(Blocks.ICE) || state.is(Blocks.FROSTED_ICE) || state.is(Blocks.PACKED_ICE);
    }
}
