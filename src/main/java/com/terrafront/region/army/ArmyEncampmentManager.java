package com.terrafront.region.army;

import com.terrafront.Terrafront;
import com.terrafront.block.SalvageMachineryBlock;
import com.terrafront.block.SandbagsBlock;
import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.block.entity.MortarBlockEntity;
import com.terrafront.entity.ModEntities;
import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.MissionType;
import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import com.terrafront.mission.site.builder.MissionTemplatePlacer;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshot;
import com.terrafront.mission.site.snapshot.MissionSiteSnapshotManager;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.army.ArmyEncampmentData.EncampmentRecord;
import com.terrafront.region.army.ArmyEncampmentData.ReservedSiteSlot;
import com.terrafront.region.army.ArmyEncampmentData.SlotKind;
import com.terrafront.region.army.ArmySiteLayoutResolver.FacingPairCandidate;
import com.terrafront.region.army.ArmySiteLayoutResolver.PadCandidate;
import com.terrafront.region.army.ArmyTacticalTargetState.ArmyReliefModifiers;
import com.terrafront.region.army.ArmyTacticalTargetState.TargetUpdateResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages peace-time anchor reservation, persistent ambient camp decorations, facing-pair
 * war structure placement, tactical target tracking, and snapshot cleanup for Pillager
 * Conquerors Mobile Field Armies.
 *
 * Peace pass (excluded from cleanup): reserves pads for all future war sites (2 Barracks
 * facing pairs, 1 Command facing pair, 1 Alchemy facing pair, Mortar Pits, Training Pads),
 * places training pads beside Barracks, and builds persistent paths, lamp posts, curved
 * barbed-wire perimeter ring, staked-out clearings, sandstone firing cover, supply clutter,
 * campfire rest circles, and banner poles.
 *
 * War pass (FIELD_BATTLE, tracked in tacticalSnapshotId): builds the 4-site / 8-building
 * facing-pair layout plus Mortar Pits onto the pre-reserved pads. Only tacticalSnapshotId
 * is rolled back when a battle ends or the army moves away.
 */
public final class ArmyEncampmentManager {

    private static final ResourceLocation TEMPLATE_TRAINING_PAD =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "army/army_training_pad");
    private static final ResourceLocation TEMPLATE_BARRACKS =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "army/army_field_barracks");
    private static final ResourceLocation TEMPLATE_MORTAR_PIT =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "army/army_mortar_pit");
    private static final ResourceLocation TEMPLATE_COMMAND_TENT =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "army/army_command_tent");
    private static final ResourceLocation TEMPLATE_ALCHEMY_TENT =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "army/army_alchemy_tent");

    private static final int REGION_SIZE = RegionData.REGION_SIZE_BLOCKS; // 128
    private static final int FACING_LANE_WIDTH = 6;
    private static final double ALERT_RADIUS_SQ = 224.0D * 224.0D;
    private static final Map<UUID, Long> LAST_PLAYER_INIT_REGION = new ConcurrentHashMap<>();

    private record GapEntry(double angle, BlockPos worldPos) {
    }

    private ArmyEncampmentManager() {
    }

    public static void resetSessionState() {
        LAST_PLAYER_INIT_REGION.clear();
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        long gameTime = level.getGameTime();
        if (gameTime % 20L != 0L) {
            return;
        }

        RegionData regions = RegionData.get(level);
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (regions == null || data == null) {
            return;
        }

        // Self-healing cleanup: roll back tactical war structures if army moved away and no FIELD_BATTLE is active.
        for (EncampmentRecord record : new ArrayList<>(data.getAllRecords())) {
            ClusterArmy stationed = regions.getArmyAt(record.regionX(), record.regionZ());
            boolean matchingArmy = stationed != null
                    && stationed.faction() == Faction.PILLAGER_CONQUERORS
                    && stationed.parentHqKey() == record.parentHqKey();
            if (!matchingArmy && !hasActiveFieldBattle(record.regionX(), record.regionZ())) {
                teardownEncampmentForRegion(level, record.regionX(), record.regionZ());
            }
        }

        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            return;
        }

        // Initialize natural procedural HQ armies near exploring players without waiting for the 5-minute AI tick.
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            int prx = Math.floorDiv(player.getBlockX(), REGION_SIZE);
            int prz = Math.floorDiv(player.getBlockZ(), REGION_SIZE);
            long pKey = ChunkPos.asLong(prx, prz);
            if (!Long.valueOf(pKey).equals(LAST_PLAYER_INIT_REGION.get(player.getUUID()))) {
                LAST_PLAYER_INIT_REGION.put(player.getUUID(), pKey);
                ClusterArmyManager.ensureArmiesInitializedInBox(level, regions, prx - 4, prx + 4, prz - 4, prz + 4);
            }
        }

        for (ClusterArmy army : regions.getAllClusterArmies()) {
            if (army.faction() != Faction.PILLAGER_CONQUERORS) {
                continue;
            }
            int rx = army.currentRegionX();
            int rz = army.currentRegionZ();
            if (!ClusterArmyManager.isPlayerNearArmyRegion(level, rx, rz)) {
                continue;
            }
            ensureAmbientCampBuilt(level, army);
            ActiveSubRegionProgress progress = findActiveFieldBattle(rx, rz);
            if (progress != null) {
                ensureFieldBattleEncampment(level, rx, rz, progress);
            }
        }
    }

    private static boolean areInnerChunksLoaded(ServerLevel level, int rx, int rz) {
        int centerChunkX = (rx * REGION_SIZE + REGION_SIZE / 2) >> 4;
        int centerChunkZ = (rz * REGION_SIZE + REGION_SIZE / 2) >> 4;
        for (int dx = -2; dx <= 1; dx++) {
            for (int dz = -2; dz <= 1; dz++) {
                if (!level.hasChunk(centerChunkX + dx, centerChunkZ + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static void ensureAmbientCampBuilt(ServerLevel level, ClusterArmy army) {
        if (level == null || army == null || army.faction() != Faction.PILLAGER_CONQUERORS) {
            return;
        }
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return;
        }
        int rx = army.currentRegionX();
        int rz = army.currentRegionZ();

        if (!areInnerChunksLoaded(level, rx, rz)) {
            return;
        }

        long regionKey = ChunkPos.asLong(rx, rz);
        EncampmentRecord record = data.getRecord(regionKey);
        if (record == null || record.parentHqKey() != army.parentHqKey()) {
            if (record != null) {
                teardownEncampmentForRegion(level, rx, rz);
            }
            long seed = ArmySiteLayoutResolver.computeEncampmentSeed(level.getSeed(), army.parentHqKey(), rx, rz);
            record = new EncampmentRecord(army.parentHqKey(), rx, rz, seed);
            data.putRecord(record);
        }
        if (record.ambientBuilt()) {
            return;
        }

        Random rng = new Random(record.encampmentSeed() ^ 0x11A0B1E7L);
        reserveAllSiteAnchors(level, army, record, rng);

        // Place training pads directly (persistent, excluded from cleanup snapshot).
        Optional<StructureTemplate> trainingPadOpt = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_TRAINING_PAD);
        if (trainingPadOpt.isPresent()) {
            StructureTemplate tpl = trainingPadOpt.get();
            for (ReservedSiteSlot slot : record.reservedSites()) {
                if (slot.kind() == SlotKind.TRAINING) {
                    placeCampTemplate(level, tpl, slot.padA(), null, null);
                }
            }
        }

        // Persistent ambient decorations placed directly via level.setBlock (excluded from cleanup).
        List<GapEntry> perimeterGaps = placePerimeterBarbedWireRing(level, rx, rz, record.occupiedPads(), rng);
        List<BlockPos> junctions = placeCampPathsAndLamps(level, rx, rz, record, perimeterGaps, rng);
        placeStakedClearings(level, record, rng);
        placeGapSandbagCover(level, perimeterGaps, record.occupiedPads(), rng);
        placeRoadsideSupplyClutter(level, junctions, record.occupiedPads(), rng);
        placeCampfireRestCircles(level, record, rng);
        placeBannerPoles(level, junctions, record, rng);

        record.setAmbientBuilt(true);
        data.setDirty();
    }

    private static void reserveAllSiteAnchors(
            ServerLevel level,
            ClusterArmy army,
            EncampmentRecord record,
            Random rng
    ) {
        int rx = record.regionX();
        int rz = record.regionZ();
        boolean intactHq = !army.hqDestroyed();

        Vec3i barracksSize = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_BARRACKS)
                .map(StructureTemplate::getSize).orElse(new Vec3i(9, 8, 15));
        Vec3i commandSize = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_COMMAND_TENT)
                .map(StructureTemplate::getSize).orElse(new Vec3i(11, 9, 13));
        Vec3i alchemySize = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_ALCHEMY_TENT)
                .map(StructureTemplate::getSize).orElse(new Vec3i(9, 9, 13));
        Vec3i mortarSize = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_MORTAR_PIT)
                .map(StructureTemplate::getSize).orElse(new Vec3i(9, 5, 9));
        Vec3i trainingSize = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_TRAINING_PAD)
                .map(StructureTemplate::getSize).orElse(new Vec3i(9, 5, 9));

        // Shuffle the 4 quadrants so the 4 main sites spread naturally without always sitting in the same corner.
        List<int[]> quadrants = new ArrayList<>(List.of(
                new int[] { 0, 0 }, new int[] { 1, 0 }, new int[] { 0, 1 }, new int[] { 1, 1 }
        ));
        java.util.Collections.shuffle(quadrants, rng);

        // 1. Command Site (1 facing pair = 2 buildings)
        reserveFacingPair(level, rx, rz, quadrants.get(0), SlotKind.COMMAND, commandSize, record, rng);

        // 2. Barracks Sites (2 facing pairs = 4 buildings total)
        List<ReservedSiteSlot> barracksSlots = new ArrayList<>(2);
        ReservedSiteSlot b1 = reserveFacingPair(level, rx, rz, quadrants.get(1), SlotKind.BARRACKS, barracksSize, record, rng);
        if (b1 != null) barracksSlots.add(b1);
        ReservedSiteSlot b2 = reserveFacingPair(level, rx, rz, quadrants.get(2), SlotKind.BARRACKS, barracksSize, record, rng);
        if (b2 != null) barracksSlots.add(b2);

        // 3. Alchemy Site (1 facing pair = 2 buildings)
        reserveFacingPair(level, rx, rz, quadrants.get(3), SlotKind.ALCHEMY, alchemySize, record, rng);

        // 4. Mortar Pits (2-3 intact / 1 decapitated, clustered semi-randomly)
        int mortarCount = intactHq ? (2 + rng.nextInt(2)) : 1;
        int[] clusterSub = ArmySiteLayoutResolver.pickClusterSubregion(rng);
        for (int i = 0; i < mortarCount; i++) {
            int[] prefSub = (rng.nextFloat() < 0.75F) ? clusterSub : ArmySiteLayoutResolver.pickClusterSubregion(rng);
            PadCandidate pad = ArmySiteLayoutResolver.findDryPad(
                    level, rx, rz, prefSub[0], prefSub[1], mortarSize.getX(), mortarSize.getZ(), record.occupiedPads(), rng);
            if (pad == null) continue;
            BoundingBox box = pad.toBoundingBox(mortarSize.getY());
            record.occupiedPads().add(box);
            record.reservedSites().add(new ReservedSiteSlot(
                    SlotKind.MORTAR,
                    pad.minCorner(), pad.groundY(), pad.rotation(), pad.footX(), pad.footZ(),
                    false, null, 0, null, 0, 0,
                    box
            ));
        }

        // 5. Training Pads (1-2 placed directly adjacent 4-10 blocks beside Barracks sites)
        int trainingCount = Math.min(barracksSlots.size(), 1 + rng.nextInt(2));
        for (int i = 0; i < trainingCount; i++) {
            BoundingBox anchorBox = barracksSlots.get(i).combinedBounds();
            PadCandidate pad = ArmySiteLayoutResolver.findAdjacentPad(
                    level, rx, rz, anchorBox, trainingSize.getX(), trainingSize.getZ(), 4, 10, record.occupiedPads(), rng);
            if (pad == null) continue;
            BoundingBox box = pad.toBoundingBox(trainingSize.getY());
            record.occupiedPads().add(box);
            record.reservedSites().add(new ReservedSiteSlot(
                    SlotKind.TRAINING,
                    pad.minCorner(), pad.groundY(), pad.rotation(), pad.footX(), pad.footZ(),
                    false, null, 0, null, 0, 0,
                    box
            ));
        }
    }

    private static ReservedSiteSlot reserveFacingPair(
            ServerLevel level,
            int rx,
            int rz,
            int[] preferredSub,
            SlotKind kind,
            Vec3i size,
            EncampmentRecord record,
            Random rng
    ) {
        FacingPairCandidate pair = ArmySiteLayoutResolver.findFacingPairPad(
                level, rx, rz, preferredSub[0], preferredSub[1],
                size.getX(), size.getY(), size.getZ(), FACING_LANE_WIDTH,
                record.occupiedPads(), rng);
        if (pair == null) {
            return null;
        }
        PadCandidate a = pair.padA();
        PadCandidate b = pair.padB();
        record.occupiedPads().add(a.toBoundingBox(size.getY()));
        if (b != null) {
            record.occupiedPads().add(b.toBoundingBox(size.getY()));
        }
        ReservedSiteSlot slot = new ReservedSiteSlot(
                kind,
                a.minCorner(), a.groundY(), a.rotation(), a.footX(), a.footZ(),
                b != null,
                b != null ? b.minCorner() : null,
                b != null ? b.groundY() : 0,
                b != null ? b.rotation() : null,
                b != null ? b.footX() : 0,
                b != null ? b.footZ() : 0,
                pair.combinedBounds()
        );
        record.reservedSites().add(slot);
        return slot;
    }

    public static void ensureFieldBattleEncampment(
            ServerLevel level,
            int rx,
            int rz,
            ActiveSubRegionProgress progress
    ) {
        if (level == null || progress == null || progress.targetFaction() != Faction.PILLAGER_CONQUERORS) {
            return;
        }
        RegionData regions = RegionData.get(level);
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (regions == null || data == null) {
            return;
        }
        ClusterArmy army = regions.getArmyAt(rx, rz);
        if (army == null || army.faction() != Faction.PILLAGER_CONQUERORS) {
            return;
        }

        ensureAmbientCampBuilt(level, army);
        EncampmentRecord record = data.getRecord(rx, rz);
        if (record == null || !record.ambientBuilt() || record.tacticalBuilt()) {
            return;
        }

        Random rng = new Random(record.encampmentSeed() ^ 0x7AC71CA1L);
        if (record.reservedSites().isEmpty()) {
            // Backward compatibility if an old save reached ambientBuilt without reserved slots.
            reserveAllSiteAnchors(level, army, record, rng);
        }

        boolean intactHq = !army.hqDestroyed();
        MissionSiteSnapshot snapshot = MissionSiteSnapshotManager.getOrCreate(
                level, record.tacticalSnapshotId(), rx, rz, -1, -1);

        Optional<StructureTemplate> barracksOpt = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_BARRACKS);
        Optional<StructureTemplate> mortarPitOpt = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_MORTAR_PIT);
        Optional<StructureTemplate> cmdOpt = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_COMMAND_TENT);
        Optional<StructureTemplate> alchemyOpt = MissionTemplatePlacer.loadTemplate(level, TEMPLATE_ALCHEMY_TENT);

        int maxMortars = intactHq ? 3 : 1;
        int placedMortars = 0;
        boolean spawnAlchemy = intactHq || rng.nextBoolean();

        for (ReservedSiteSlot slot : record.reservedSites()) {
            switch (slot.kind()) {
                case BARRACKS -> {
                    if (barracksOpt.isEmpty()) break;
                    StructureTemplate tpl = barracksOpt.get();
                    Set<BlockPos> structural = new HashSet<>();
                    List<BoundingBox> boxes = new ArrayList<>(2);
                    placeBarracksUnit(level, tpl, slot.padA(), snapshot, structural, boxes);
                    if (slot.hasPair()) {
                        placeBarracksUnit(level, tpl, slot.padB(), snapshot, structural, boxes);
                    }
                    if (!structural.isEmpty()) {
                        BoundingBox combined = BoundingBox.encapsulatingBoxes(boxes).orElse(slot.combinedBounds());
                        record.tacticalTargets().add(new ArmyTacticalTargetState(
                                UUID.randomUUID(),
                                ArmyTacticalTargetType.BARRACKS,
                                slot.laneCenter(),
                                combined,
                                structural.size(),
                                structural,
                                List.of(),
                                List.of(),
                                List.of()
                        ));
                    }
                }
                case MORTAR -> {
                    if (mortarPitOpt.isEmpty() || placedMortars >= maxMortars) break;
                    placedMortars++;
                    MissionTemplatePlacer.PlacementResult res = placeCampTemplate(level, mortarPitOpt.get(), slot.padA(), snapshot, null);
                    if (res == null) break;
                    Set<BlockPos> mortars = new HashSet<>();
                    Set<BlockPos> ammoRacks = new HashSet<>();
                    BoundingBox box = res.box();
                    for (int x = box.minX(); x <= box.maxX(); x++) {
                        for (int y = box.minY(); y <= box.maxY(); y++) {
                            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                                BlockPos p = new BlockPos(x, y, z);
                                BlockState st = level.getBlockState(p);
                                if (st.is(TerrafrontBlocks.MORTAR.get())) {
                                    mortars.add(p.immutable());
                                } else if (st.is(TerrafrontBlocks.AMMO_RACK.get())) {
                                    ammoRacks.add(p.immutable());
                                }
                            }
                        }
                    }
                    if (!mortars.isEmpty() || !ammoRacks.isEmpty()) {
                        record.tacticalTargets().add(new ArmyTacticalTargetState(
                                UUID.randomUUID(),
                                ArmyTacticalTargetType.MORTAR_EMPLACEMENT,
                                slot.padA().minCorner().above(),
                                box,
                                0,
                                List.of(),
                                mortars,
                                ammoRacks,
                                List.of()
                        ));
                    }
                }
                case COMMAND -> {
                    if (cmdOpt.isEmpty()) break;
                    StructureTemplate tpl = cmdOpt.get();
                    Set<BlockPos> desks = new HashSet<>();
                    List<BoundingBox> boxes = new ArrayList<>(2);
                    placeCommandUnit(level, tpl, slot.padA(), snapshot, desks, boxes);
                    if (slot.hasPair()) {
                        placeCommandUnit(level, tpl, slot.padB(), snapshot, desks, boxes);
                    }
                    if (!boxes.isEmpty()) {
                        BoundingBox combined = BoundingBox.encapsulatingBoxes(boxes).orElse(slot.combinedBounds());
                        Set<UUID> officerIds = new HashSet<>();
                        BlockPos center = slot.laneCenter();
                        Mob commander = spawnTargetOfficer(level, ModEntities.PILLAGER_COMMANDER.get(), center, rx, rz, progress, true);
                        if (commander != null) {
                            officerIds.add(commander.getUUID());
                        }
                        spawnTargetOfficer(level, ModEntities.PILLAGER_WARRIOR.get(), center.offset(2, 0, 1), rx, rz, progress, false);
                        spawnTargetOfficer(level, ModEntities.PILLAGER_WARRIOR.get(), center.offset(-2, 0, 1), rx, rz, progress, false);
                        record.tacticalTargets().add(new ArmyTacticalTargetState(
                                UUID.randomUUID(),
                                ArmyTacticalTargetType.COMMAND_CAMP,
                                center,
                                combined,
                                0,
                                List.of(),
                                desks,
                                List.of(),
                                officerIds
                        ));
                    }
                }
                case ALCHEMY -> {
                    if (!spawnAlchemy || alchemyOpt.isEmpty()) break;
                    StructureTemplate tpl = alchemyOpt.get();
                    Set<BlockPos> alchBlocks = new HashSet<>();
                    List<BoundingBox> boxes = new ArrayList<>(2);
                    placeAlchemyUnit(level, tpl, slot.padA(), snapshot, alchBlocks, boxes);
                    if (slot.hasPair()) {
                        placeAlchemyUnit(level, tpl, slot.padB(), snapshot, alchBlocks, boxes);
                    }
                    if (!boxes.isEmpty()) {
                        BoundingBox combined = BoundingBox.encapsulatingBoxes(boxes).orElse(slot.combinedBounds());
                        Set<UUID> alchemistIds = new HashSet<>();
                        BlockPos center = slot.laneCenter();
                        int alchemistCount = intactHq ? 2 : 1;
                        for (int i = 0; i < alchemistCount; i++) {
                            Mob alch = spawnTargetOfficer(level, ModEntities.PILLAGER_ALCHEMIST.get(),
                                    center.offset(i == 0 ? -1 : 1, 0, 1), rx, rz, progress, true);
                            if (alch != null) {
                                alchemistIds.add(alch.getUUID());
                            }
                        }
                        record.tacticalTargets().add(new ArmyTacticalTargetState(
                                UUID.randomUUID(),
                                ArmyTacticalTargetType.ALCHEMY_STATION,
                                center,
                                combined,
                                0,
                                List.of(),
                                alchBlocks,
                                List.of(),
                                alchemistIds
                        ));
                    }
                }
                case TRAINING -> {
                    // Placed at peace time and kept permanently.
                }
            }
        }

        MissionSiteSnapshotManager.persist(level, snapshot);
        record.setTacticalBuilt(true);
        data.setDirty();
    }

    private static void placeBarracksUnit(
            ServerLevel level,
            StructureTemplate tpl,
            PadCandidate pad,
            MissionSiteSnapshot snapshot,
            Set<BlockPos> structural,
            List<BoundingBox> boxes
    ) {
        MissionTemplatePlacer.PlacementResult res = placeCampTemplate(level, tpl, pad, snapshot, null);
        if (res == null) return;
        boxes.add(res.box());
        for (BlockPos p : res.modifiedPositions()) {
            if (p.getY() >= pad.groundY() && !level.getBlockState(p).isAir()) {
                structural.add(p.immutable());
            }
        }
    }

    private static void placeCommandUnit(
            ServerLevel level,
            StructureTemplate tpl,
            PadCandidate pad,
            MissionSiteSnapshot snapshot,
            Set<BlockPos> desks,
            List<BoundingBox> boxes
    ) {
        MissionTemplatePlacer.PlacementResult res = placeCampTemplate(level, tpl, pad, snapshot, null);
        if (res == null) return;
        BoundingBox box = res.box();
        boxes.add(box);
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState st = level.getBlockState(p);
                    if (st.is(TerrafrontBlocks.COMMANDER_WAR_DESK.get())) {
                        // Ensure combat-breakable field command desk (never locked DISARMED=false).
                        if (st.hasProperty(SalvageMachineryBlock.DISARMED) && !st.getValue(SalvageMachineryBlock.DISARMED)) {
                            level.setBlock(p, st.setValue(SalvageMachineryBlock.DISARMED, true), Block.UPDATE_ALL);
                        }
                        desks.add(p.immutable());
                    }
                }
            }
        }
    }

    private static void placeAlchemyUnit(
            ServerLevel level,
            StructureTemplate tpl,
            PadCandidate pad,
            MissionSiteSnapshot snapshot,
            Set<BlockPos> alchBlocks,
            List<BoundingBox> boxes
    ) {
        MissionTemplatePlacer.PlacementResult res = placeCampTemplate(level, tpl, pad, snapshot, null);
        if (res == null) return;
        BoundingBox box = res.box();
        boxes.add(box);
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState st = level.getBlockState(p);
                    if (st.is(Blocks.BREWING_STAND) || st.is(Blocks.CAULDRON) || st.is(Blocks.WATER_CAULDRON)) {
                        alchBlocks.add(p.immutable());
                    }
                }
            }
        }
    }

    private static MissionTemplatePlacer.PlacementResult placeCampTemplate(
            ServerLevel level,
            StructureTemplate template,
            PadCandidate pad,
            MissionSiteSnapshot snapshot,
            List<BoundingBox> occupiedPads
    ) {
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(pad.minCorner(), template.getSize(), pad.rotation());
        MissionTemplatePlacer.PlacementResult res = MissionTemplatePlacer.placeWaterSafeRotatedTemplateWithDiff(
                level, template, origin, pad.rotation(), snapshot, true);
        if (res == null) {
            return null;
        }
        // Build compact biome-matched foundation skirt under floor blocks where terrain slopes down.
        BoundingBox box = res.box();
        int skirtY = box.minY() - 1;
        BlockState[] palette = pickFoundationPalette(level, pad.minCorner());
        BlockState deepFill = palette[0];
        BlockState topFill = palette[1];
        Set<BlockPos> dummy = new HashSet<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                BlockPos floorPos = new BlockPos(x, box.minY(), z);
                if (!level.getBlockState(floorPos).isAir() && level.getBlockState(floorPos).blocksMotion()) {
                    MissionTemplatePlacer.buildTowerFoundationColumn(level, x, z, skirtY, deepFill, topFill, dummy, snapshot);
                }
            }
        }
        if (occupiedPads != null) {
            occupiedPads.add(box);
        }
        return res;
    }

    private static BlockState[] pickFoundationPalette(ServerLevel level, BlockPos near) {
        for (int dy = 0; dy >= -4; dy--) {
            BlockPos sample = near.offset(0, dy, 0);
            if (!level.hasChunkAt(sample)) continue;
            BlockState st = level.getBlockState(sample);
            if (st.isAir() || st.liquid() || !st.blocksMotion()) continue;
            if (st.is(BlockTags.SAND) || st.is(Blocks.SANDSTONE) || st.is(Blocks.RED_SANDSTONE) || st.is(Blocks.SMOOTH_SANDSTONE)) {
                return new BlockState[] { Blocks.SANDSTONE.defaultBlockState(), Blocks.SAND.defaultBlockState() };
            }
            if (st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(Blocks.GRAVEL) || st.is(Blocks.COBBLESTONE)) {
                return new BlockState[] { Blocks.COBBLESTONE.defaultBlockState(), Blocks.STONE.defaultBlockState() };
            }
            break;
        }
        return new BlockState[] { Blocks.DIRT.defaultBlockState(), Blocks.COARSE_DIRT.defaultBlockState() };
    }

    private static List<GapEntry> placePerimeterBarbedWireRing(
            ServerLevel level,
            int rx,
            int rz,
            List<BoundingBox> occupiedPads,
            Random rng
    ) {
        int baseX = rx * REGION_SIZE;
        int baseZ = rz * REGION_SIZE;
        double centerX = baseX + REGION_SIZE * 0.5D;
        double centerZ = baseZ + REGION_SIZE * 0.5D;
        double baseRadius = 48.0D;
        double phase1 = rng.nextDouble() * Math.PI * 2.0D;
        double phase2 = rng.nextDouble() * Math.PI * 2.0D;

        int gapCount = 6 + rng.nextInt(3); // 6-8 approach gaps around 360 deg
        double[] gapCenters = new double[gapCount];
        double[] gapHalfWidths = new double[gapCount];
        double stepAngle = (Math.PI * 2.0D) / gapCount;
        List<GapEntry> gapEntries = new ArrayList<>(gapCount);
        for (int g = 0; g < gapCount; g++) {
            double angle = g * stepAngle + (rng.nextDouble() - 0.5D) * (stepAngle * 0.45D);
            gapCenters[g] = angle;
            double widthDeg = 12.0D + rng.nextDouble() * 6.0D;
            gapHalfWidths[g] = Math.toRadians(widthDeg * 0.5D);
            double r = baseRadius + 4.0D * Math.sin(3.0D * angle + phase1) + 2.5D * Math.cos(5.0D * angle + phase2);
            int gx = Math.clamp((int) Math.round(centerX + Math.cos(angle) * r), baseX + 6, baseX + REGION_SIZE - 7);
            int gz = Math.clamp((int) Math.round(centerZ + Math.sin(angle) * r), baseZ + 6, baseZ + REGION_SIZE - 7);
            int gy = level.hasChunk(gx >> 4, gz >> 4) ? MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, gx, gz) : Integer.MIN_VALUE;
            if (gy != Integer.MIN_VALUE) {
                gapEntries.add(new GapEntry(angle, new BlockPos(gx, gy, gz)));
            }
        }

        BlockState wire = TerrafrontBlocks.BARBED_WIRE.get().defaultBlockState();
        BlockState post = Blocks.SPRUCE_FENCE.defaultBlockState();
        Set<Long> visitedCols = new HashSet<>();
        boolean prevPlaced = false;
        BlockPos lastPlacedPos = null;

        double angleStep = 0.014D;
        for (double theta = 0.0D; theta < Math.PI * 2.0D; theta += angleStep) {
            boolean inGap = false;
            for (int g = 0; g < gapCount; g++) {
                double diff = Math.abs(Math.atan2(Math.sin(theta - gapCenters[g]), Math.cos(theta - gapCenters[g])));
                if (diff <= gapHalfWidths[g]) {
                    inGap = true;
                    break;
                }
            }
            if (inGap) {
                if (prevPlaced && lastPlacedPos != null && level.hasChunkAt(lastPlacedPos)
                        && level.getBlockState(lastPlacedPos).is(TerrafrontBlocks.BARBED_WIRE.get())) {
                    level.setBlock(lastPlacedPos, post, Block.UPDATE_CLIENTS);
                    placeLampPost(level, lastPlacedPos.above(), false);
                }
                prevPlaced = false;
                lastPlacedPos = null;
                continue;
            }

            double r = baseRadius + 4.0D * Math.sin(3.0D * theta + phase1) + 2.5D * Math.cos(5.0D * theta + phase2);
            int x = Math.clamp((int) Math.round(centerX + Math.cos(theta) * r), baseX + 5, baseX + REGION_SIZE - 6);
            int z = Math.clamp((int) Math.round(centerZ + Math.sin(theta) * r), baseZ + 5, baseZ + REGION_SIZE - 6);
            long colKey = ChunkPos.asLong(x, z);
            if (!visitedCols.add(colKey)) {
                continue;
            }
            if (isInsideAnyPad(x, z, occupiedPads, 2) || !level.hasChunk(x >> 4, z >> 4)) {
                prevPlaced = false;
                lastPlacedPos = null;
                continue;
            }
            int y = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, x, z);
            if (y == Integer.MIN_VALUE) {
                prevPlaced = false;
                lastPlacedPos = null;
                continue;
            }
            BlockPos pos = new BlockPos(x, y, z);
            BlockState existing = level.getBlockState(pos);
            if (existing.isAir() || existing.canBeReplaced()) {
                level.setBlock(pos, (!prevPlaced) ? post : wire, Block.UPDATE_CLIENTS);
                if (!prevPlaced) {
                    placeLampPost(level, pos.above(), true);
                }
                prevPlaced = true;
                lastPlacedPos = pos;
            } else {
                prevPlaced = false;
                lastPlacedPos = null;
            }
        }
        return gapEntries;
    }

    private static List<BlockPos> placeCampPathsAndLamps(
            ServerLevel level,
            int rx,
            int rz,
            EncampmentRecord record,
            List<GapEntry> perimeterGaps,
            Random rng
    ) {
        List<BlockPos> laneCenters = new ArrayList<>();
        BlockPos hub = null;
        int sumX = 0;
        int sumZ = 0;
        for (ReservedSiteSlot slot : record.reservedSites()) {
            if (slot.kind() == SlotKind.COMMAND || slot.kind() == SlotKind.BARRACKS || slot.kind() == SlotKind.ALCHEMY) {
                BlockPos c = slot.laneCenter();
                laneCenters.add(c);
                sumX += c.getX();
                sumZ += c.getZ();
            }
        }
        if (!laneCenters.isEmpty()) {
            hub = new BlockPos(sumX / laneCenters.size(), 64, sumZ / laneCenters.size());
        } else {
            hub = new BlockPos(rx * REGION_SIZE + REGION_SIZE / 2, 64, rz * REGION_SIZE + REGION_SIZE / 2);
        }

        List<BlockPos> junctions = new ArrayList<>();
        junctions.add(hub);

        // Connect main reserved site lanes to the camp hub.
        for (BlockPos lane : laneCenters) {
            carveRoad(level, hub, lane, record.occupiedPads(), rng, 1);
            junctions.add(lane);
        }

        // Connect 3-4 perimeter approach gaps inward to the camp hub.
        int roadGapCount = Math.min(perimeterGaps.size(), 3 + rng.nextInt(2));
        for (int i = 0; i < roadGapCount; i++) {
            GapEntry gap = perimeterGaps.get((i * perimeterGaps.size()) / Math.max(1, roadGapCount));
            carveRoad(level, gap.worldPos(), hub, record.occupiedPads(), rng, 1);
            int mx = (gap.worldPos().getX() + hub.getX()) / 2;
            int mz = (gap.worldPos().getZ() + hub.getZ()) / 2;
            junctions.add(new BlockPos(mx, 64, mz));
        }

        // Place military lamp posts beside junctions.
        for (int i = 0; i < junctions.size(); i++) {
            BlockPos j = junctions.get(i);
            int ox = (i % 2 == 0) ? 3 : -3;
            int oz = ((i / 2) % 2 == 0) ? 3 : -3;
            int lx = j.getX() + ox;
            int lz = j.getZ() + oz;
            if (!level.hasChunk(lx >> 4, lz >> 4) || isInsideAnyPad(lx, lz, record.occupiedPads(), 1)) continue;
            int ly = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, lx, lz);
            if (ly == Integer.MIN_VALUE) continue;
            placeStandaloneLampPost(level, new BlockPos(lx, ly, lz), (i % 2) == 0);
        }
        return junctions;
    }

    private static void carveRoad(
            ServerLevel level,
            BlockPos from,
            BlockPos to,
            List<BoundingBox> reservedPads,
            Random rng,
            int halfWidth
    ) {
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        int steps = Math.max(Math.abs(dx), Math.abs(dz));
        if (steps <= 0) return;

        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            int cx = (int) Math.round(from.getX() + dx * t);
            int cz = (int) Math.round(from.getZ() + dz * t);
            for (int ox = -halfWidth; ox <= halfWidth; ox++) {
                for (int oz = -halfWidth; oz <= halfWidth; oz++) {
                    if (ox * ox + oz * oz > halfWidth * halfWidth + 1) continue;
                    int x = cx + ox;
                    int z = cz + oz;
                    if (isInsideAnyPad(x, z, reservedPads, 0) || !level.hasChunk(x >> 4, z >> 4)) continue;
                    int surfaceY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, x, z);
                    if (surfaceY == Integer.MIN_VALUE) continue;
                    BlockPos ground = new BlockPos(x, surfaceY - 1, z);
                    BlockState existing = level.getBlockState(ground);
                    if (existing.liquid() || !existing.blocksMotion()) continue;
                    float roll = rng.nextFloat();
                    BlockState road = (roll < 0.40F) ? Blocks.COARSE_DIRT.defaultBlockState()
                            : (roll < 0.72F) ? Blocks.GRAVEL.defaultBlockState()
                            : (roll < 0.90F) ? Blocks.DIRT_PATH.defaultBlockState()
                            : Blocks.COBBLESTONE.defaultBlockState();
                    level.setBlock(ground, road, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static void placeLampPost(ServerLevel level, BlockPos base, boolean ironPole) {
        if (!level.hasChunkAt(base)) return;
        BlockState pole = ironPole ? Blocks.IRON_BARS.defaultBlockState() : Blocks.SPRUCE_FENCE.defaultBlockState();
        BlockPos p1 = base;
        BlockPos p2 = base.above();
        if (level.getBlockState(p1).isAir() && level.getBlockState(p2).isAir()) {
            level.setBlock(p1, pole, Block.UPDATE_CLIENTS);
            level.setBlock(p2, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void placeStandaloneLampPost(ServerLevel level, BlockPos base, boolean ironTripod) {
        if (!level.hasChunkAt(base)) return;
        BlockState pole = ironTripod ? Blocks.IRON_BARS.defaultBlockState() : Blocks.SPRUCE_FENCE.defaultBlockState();
        if (!level.getBlockState(base).isAir()) return;
        for (int dy = 0; dy < 3; dy++) {
            BlockPos p = base.above(dy);
            if (!level.getBlockState(p).isAir()) return;
            level.setBlock(p, pole, Block.UPDATE_CLIENTS);
        }
        BlockPos top = base.above(3);
        if (level.getBlockState(top).isAir()) {
            level.setBlock(top, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    // Decoration Item 1: Staked-out camp clearings on reserved pads (survey stakes + light dirt patches)
    private static void placeStakedClearings(ServerLevel level, EncampmentRecord record, Random rng) {
        for (ReservedSiteSlot slot : record.reservedSites()) {
            if (slot.kind() == SlotKind.TRAINING) continue;
            stakeSinglePad(level, slot.padA(), rng);
            if (slot.hasPair()) {
                stakeSinglePad(level, slot.padB(), rng);
            }
        }
    }

    private static void stakeSinglePad(ServerLevel level, PadCandidate pad, Random rng) {
        if (pad == null) return;
        int minX = pad.minCorner().getX();
        int minZ = pad.minCorner().getZ();
        int maxX = minX + pad.footX() - 1;
        int maxZ = minZ + pad.footZ() - 1;

        for (int x = minX + 1; x < maxX; x++) {
            for (int z = minZ + 1; z < maxZ; z++) {
                if (rng.nextFloat() >= 0.35F || !level.hasChunk(x >> 4, z >> 4)) continue;
                int y = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, x, z);
                if (y == Integer.MIN_VALUE) continue;
                BlockPos ground = new BlockPos(x, y - 1, z);
                if (level.getBlockState(ground).blocksMotion()) {
                    BlockState patch = rng.nextFloat() < 0.70F
                            ? Blocks.COARSE_DIRT.defaultBlockState()
                            : Blocks.GRAVEL.defaultBlockState();
                    level.setBlock(ground, patch, Block.UPDATE_CLIENTS);
                }
            }
        }

        int[][] corners = { { minX, minZ }, { maxX, minZ }, { minX, maxZ }, { maxX, maxZ } };
        for (int[] c : corners) {
            if (!level.hasChunk(c[0] >> 4, c[1] >> 4)) continue;
            int y = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, c[0], c[1]);
            if (y == Integer.MIN_VALUE) continue;
            BlockPos stake = new BlockPos(c[0], y, c[1]);
            if (level.getBlockState(stake).isAir() || level.getBlockState(stake).canBeReplaced()) {
                level.setBlock(stake, Blocks.SPRUCE_FENCE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    // Decoration Item 2: Short 3-5 block 1-tall connecting sandbag firing cover near perimeter gaps
    private static void placeGapSandbagCover(
            ServerLevel level,
            List<GapEntry> perimeterGaps,
            List<BoundingBox> reservedPads,
            Random rng
    ) {
        BlockState baseSandbags = TerrafrontBlocks.SANDBAGS.get().defaultBlockState();
        for (GapEntry gap : perimeterGaps) {
            double tangentX = -Math.sin(gap.angle());
            double tangentZ = Math.cos(gap.angle());
            double inwardX = -Math.cos(gap.angle());
            double inwardZ = -Math.sin(gap.angle());
            int side = rng.nextBoolean() ? 1 : -1;
            int anchorX = (int) Math.round(gap.worldPos().getX() + tangentX * (side * 3.5D) + inwardX * 3.5D);
            int anchorZ = (int) Math.round(gap.worldPos().getZ() + tangentZ * (side * 3.5D) + inwardZ * 3.5D);
            int length = 3 + rng.nextInt(3); // 3-5 blocks, strictly 1 block tall
            List<BlockPos> placed = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                int x = (int) Math.round(anchorX + tangentX * (i - length * 0.5D));
                int z = (int) Math.round(anchorZ + tangentZ * (i - length * 0.5D));
                if (!level.hasChunk(x >> 4, z >> 4) || isInsideAnyPad(x, z, reservedPads, 1)) continue;
                int y = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, x, z);
                if (y == Integer.MIN_VALUE) continue;
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.getBlockState(pos).isAir() && !level.getBlockState(pos).canBeReplaced()) continue;
                level.setBlock(pos, baseSandbags, Block.UPDATE_CLIENTS);
                placed.add(pos);
            }
            for (BlockPos pos : placed) {
                BlockState connected = SandbagsBlock.computeConnectedState(level, pos, level.getBlockState(pos));
                level.setBlock(pos, connected, Block.UPDATE_CLIENTS);
            }
        }
    }

    // Decoration Item 3: Roadside supply & cargo clusters beside path junctions
    private static void placeRoadsideSupplyClutter(
            ServerLevel level,
            List<BlockPos> junctions,
            List<BoundingBox> reservedPads,
            Random rng
    ) {
        for (BlockPos j : junctions) {
            if (rng.nextFloat() >= 0.75F) continue;
            int bx = j.getX() + (rng.nextBoolean() ? 4 : -4);
            int bz = j.getZ() + (rng.nextBoolean() ? 4 : -4);
            if (!level.hasChunk(bx >> 4, bz >> 4) || isInsideAnyPad(bx, bz, reservedPads, 1)) continue;
            int by = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, bx, bz);
            if (by == Integer.MIN_VALUE) continue;
            BlockPos pos = new BlockPos(bx, by, bz);
            if (!level.getBlockState(pos).isAir()) continue;
            level.setBlock(pos, Blocks.BARREL.defaultBlockState(), Block.UPDATE_CLIENTS);
            BlockPos side1 = pos.east();
            if (level.hasChunkAt(side1) && level.getBlockState(side1).isAir()
                    && !isInsideAnyPad(side1.getX(), side1.getZ(), reservedPads, 0)
                    && MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, side1.getX(), side1.getZ()) == by) {
                level.setBlock(side1, Blocks.HAY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            BlockPos side2 = pos.north();
            if (level.hasChunkAt(side2) && level.getBlockState(side2).isAir()
                    && !isInsideAnyPad(side2.getX(), side2.getZ(), reservedPads, 0)
                    && MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, side2.getX(), side2.getZ()) == by) {
                level.setBlock(side2, Blocks.SPRUCE_SLAB.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    // Decoration Item 4: Campfire rest circles beside reserved Barracks lanes
    private static void placeCampfireRestCircles(ServerLevel level, EncampmentRecord record, Random rng) {
        for (ReservedSiteSlot slot : record.reservedSites()) {
            if (slot.kind() != SlotKind.BARRACKS) continue;
            BoundingBox b = slot.combinedBounds();
            int fx = rng.nextBoolean() ? b.maxX() + 4 : b.minX() - 4;
            int fz = (b.minZ() + b.maxZ()) / 2;
            if (!level.hasChunk(fx >> 4, fz >> 4) || isInsideAnyPad(fx, fz, record.occupiedPads(), 1)) continue;
            int fy = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, fx, fz);
            if (fy == Integer.MIN_VALUE) continue;
            BlockPos center = new BlockPos(fx, fy, fz);
            if (!level.getBlockState(center).isAir()) continue;
            level.setBlock(center, Blocks.CAMPFIRE.defaultBlockState(), Block.UPDATE_CLIENTS);
            int[][] benchOffsets = { { 2, 0 }, { -2, 0 }, { 0, 2 } };
            for (int[] off : benchOffsets) {
                BlockPos bp = new BlockPos(fx + off[0], fy, fz + off[1]);
                if (level.hasChunkAt(bp) && level.getBlockState(bp).isAir()
                        && !isInsideAnyPad(bp.getX(), bp.getZ(), record.occupiedPads(), 0)
                        && MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, bp.getX(), bp.getZ()) == fy) {
                    level.setBlock(bp, Blocks.SPRUCE_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    // Decoration Item 5: Tall 3-block Pillager banner poles at intersections & Command lane
    private static void placeBannerPoles(
            ServerLevel level,
            List<BlockPos> junctions,
            EncampmentRecord record,
            Random rng
    ) {
        for (int i = 0; i < junctions.size(); i++) {
            BlockPos j = junctions.get(i);
            int px = j.getX() + ((i % 2 == 0) ? -3 : 3);
            int pz = j.getZ() + ((i % 3 == 0) ? -3 : 3);
            if (!level.hasChunk(px >> 4, pz >> 4) || isInsideAnyPad(px, pz, record.occupiedPads(), 1)) continue;
            int py = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, px, pz);
            if (py == Integer.MIN_VALUE) continue;
            BlockPos base = new BlockPos(px, py, pz);
            if (!level.getBlockState(base).isAir()) continue;
            boolean ok = true;
            for (int dy = 0; dy < 4; dy++) {
                if (!level.getBlockState(base.above(dy)).isAir()) {
                    ok = false;
                    break;
                }
            }
            if (!ok) continue;
            for (int dy = 0; dy < 3; dy++) {
                level.setBlock(base.above(dy), Blocks.SPRUCE_FENCE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            BlockState banner = rng.nextBoolean() ? Blocks.RED_BANNER.defaultBlockState() : Blocks.BLACK_BANNER.defaultBlockState();
            level.setBlock(base.above(3), banner, Block.UPDATE_CLIENTS);
        }
    }

    private static boolean isInsideAnyPad(int x, int z, List<BoundingBox> pads, int margin) {
        if (pads == null || pads.isEmpty()) return false;
        for (BoundingBox box : pads) {
            if (box == null) continue;
            if (x >= box.minX() - margin && x <= box.maxX() + margin
                    && z >= box.minZ() - margin && z <= box.maxZ() + margin) {
                return true;
            }
        }
        return false;
    }

    private static Mob spawnTargetOfficer(
            ServerLevel level,
            net.minecraft.world.entity.EntityType<? extends Mob> type,
            BlockPos nearPos,
            int rx,
            int rz,
            ActiveSubRegionProgress progress,
            boolean persistOfficer
    ) {
        Mob mob = type.create(level);
        if (mob == null) {
            return null;
        }
        int spawnY = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, nearPos.getX(), nearPos.getZ());
        if (spawnY == Integer.MIN_VALUE) {
            spawnY = nearPos.getY();
        }
        mob.moveTo(nearPos.getX() + 0.5D, spawnY, nearPos.getZ() + 0.5D, level.getRandom().nextFloat() * 360.0F, 0.0F);
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.EVENT, null);

        CompoundTag data = mob.getPersistentData();
        data.putBoolean("isMissionMob", true);
        data.putBoolean("terrafront_field_army", true);
        data.putUUID("missionInstanceId", progress.missionInstanceId());
        data.putInt("originRegionX", rx);
        data.putInt("originRegionZ", rz);
        data.putInt("originSubX", -1);
        data.putInt("originSubZ", -1);
        data.putInt("faction", Faction.PILLAGER_CONQUERORS.id());
        if (persistOfficer) {
            data.putBoolean("preventActiveDespawn", true);
            mob.setPersistenceRequired();
        }
        mob.addTag("terrafront_mission");
        level.addFreshEntity(mob);
        progress.trackedEntityUuids().add(mob.getUUID());
        return mob;
    }

    public static void onBlockBroken(ServerLevel level, int rx, int rz, BlockPos pos, BlockState state, ServerPlayer player) {
        if (level == null || pos == null) {
            return;
        }
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return;
        }
        EncampmentRecord record = data.getRecord(rx, rz);
        if (record == null || !record.tacticalBuilt()) {
            return;
        }
        boolean dirty = false;
        for (ArmyTacticalTargetState target : record.tacticalTargets()) {
            if (target.isNeutralized()) continue;
            TargetUpdateResult result = target.onBlockRemoved(pos);
            if (result != TargetUpdateResult.NONE) {
                dirty = true;
                handleTargetUpdateResult(level, rx, rz, target, result);
            } else if (target.type() == ArmyTacticalTargetType.BARRACKS) {
                dirty = true;
            }
        }
        if (dirty) {
            data.setDirty();
        }
    }

    public static void onExplosionDetonate(ServerLevel level, Vec3 center, float radius, List<BlockPos> affectedBlocks) {
        if (level == null || center == null) {
            return;
        }
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return;
        }

        if (affectedBlocks != null) {
            for (BlockPos pos : affectedBlocks) {
                int rx = Math.floorDiv(pos.getX(), REGION_SIZE);
                int rz = Math.floorDiv(pos.getZ(), REGION_SIZE);
                onBlockBroken(level, rx, rz, pos, level.getBlockState(pos), null);
            }
        }

        // Explicitly allow explosives (TNT/mortars/Create) to destroy the blast-resistant Command Desk.
        double blastReach = Math.max(4.0D, radius + 1.5D);
        double blastReachSq = blastReach * blastReach;
        int centerRx = Math.floorDiv((int) Math.floor(center.x), REGION_SIZE);
        int centerRz = Math.floorDiv((int) Math.floor(center.z), REGION_SIZE);
        for (int drx = -1; drx <= 1; drx++) {
            for (int drz = -1; drz <= 1; drz++) {
                EncampmentRecord record = data.getRecord(centerRx + drx, centerRz + drz);
                if (record == null || !record.tacticalBuilt()) continue;
                for (ArmyTacticalTargetState target : record.tacticalTargets()) {
                    if (target.isNeutralized() || target.type() != ArmyTacticalTargetType.COMMAND_CAMP) continue;
                    for (BlockPos deskPos : new ArrayList<>(target.remainingPrimaryBlocks())) {
                        if (deskPos.distToCenterSqr(center) <= blastReachSq
                                && level.hasChunkAt(deskPos)
                                && level.getBlockState(deskPos).is(TerrafrontBlocks.COMMANDER_WAR_DESK.get())) {
                            BlockState oldState = level.getBlockState(deskPos);
                            level.setBlock(deskPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                            level.levelEvent(null, 2001, deskPos, Block.getId(oldState));
                            onBlockBroken(level, record.regionX(), record.regionZ(), deskPos, oldState, null);
                        }
                    }
                }
            }
        }
    }

    public static void onEntityKilled(ServerLevel level, int rx, int rz, Mob mob) {
        if (level == null || mob == null) {
            return;
        }
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return;
        }
        EncampmentRecord record = data.getRecord(rx, rz);
        if (record == null || !record.tacticalBuilt()) {
            return;
        }
        boolean dirty = false;
        for (ArmyTacticalTargetState target : record.tacticalTargets()) {
            if (target.isNeutralized()) continue;
            TargetUpdateResult result = target.onOfficerKilled(mob.getUUID());
            if (result != TargetUpdateResult.NONE) {
                dirty = true;
                handleTargetUpdateResult(level, rx, rz, target, result);
            }
        }
        if (dirty) {
            data.setDirty();
        }
    }

    private static void handleTargetUpdateResult(
            ServerLevel level,
            int rx,
            int rz,
            ArmyTacticalTargetState target,
            TargetUpdateResult result
    ) {
        String key = switch (result) {
            case MORTAR_AMMO_STARVED -> {
                for (BlockPos mPos : target.remainingPrimaryBlocks()) {
                    if (level.hasChunkAt(mPos) && level.getBlockEntity(mPos) instanceof MortarBlockEntity mbe) {
                        mbe.setAmmoDepleted(true);
                    }
                }
                yield "actionbar.terrafront.army.target.mortar_ammo_starved";
            }
            case COMMAND_PARTIAL_DESK -> "actionbar.terrafront.army.target.command_partial_desk";
            case COMMAND_PARTIAL_OFFICER -> "actionbar.terrafront.army.target.command_partial_officer";
            case ALCHEMY_PARTIAL_BLOCKS -> "actionbar.terrafront.army.target.alchemy_partial_blocks";
            case ALCHEMY_PARTIAL_ALCHEMIST -> "actionbar.terrafront.army.target.alchemy_partial_alchemist";
            case NEUTRALIZED -> switch (target.type()) {
                case BARRACKS -> "actionbar.terrafront.army.target.barracks_destroyed";
                case MORTAR_EMPLACEMENT -> "actionbar.terrafront.army.target.mortar_neutralized";
                case COMMAND_CAMP -> "actionbar.terrafront.army.target.command_neutralized";
                case ALCHEMY_STATION -> "actionbar.terrafront.army.target.alchemy_neutralized";
            };
            default -> null;
        };
        if (key == null) {
            return;
        }
        boolean fullNeutralized = (result == TargetUpdateResult.NEUTRALIZED);
        RegionData regions = RegionData.get(level);
        if (regions == null) {
            return;
        }
        RegionData.SiegeCampaign siege = regions.getSiege(rx, rz);
        java.util.Set<UUID> relevantFactions = com.terrafront.mission.CampaignPresenceTracker.resolveCampaignPlayerFactionIds(
                regions, rx, rz, siege);
        if (relevantFactions.isEmpty()) {
            return;
        }
        int centerX = rx * REGION_SIZE + REGION_SIZE / 2;
        int centerZ = rz * REGION_SIZE + REGION_SIZE / 2;
        for (ServerPlayer player : com.terrafront.util.TerrafrontMessages.resolveFactionPlayersInLevel(level, relevantFactions)) {
            double dx = player.getX() - centerX;
            double dz = player.getZ() - centerZ;
            if (dx * dx + dz * dz <= ALERT_RADIUS_SQ) {
                com.terrafront.util.TerrafrontMessages.sendActionBar(player, key);
                player.playNotifySound(
                        fullNeutralized ? SoundEvents.RAID_HORN.value() : SoundEvents.BELL_RESONATE,
                        SoundSource.HOSTILE,
                        fullNeutralized ? 1.1F : 0.9F,
                        fullNeutralized ? 0.9F : 1.1F
                );
            }
        }
    }

    public static ArmyReliefModifiers getReliefModifiers(ServerLevel level, int rx, int rz) {
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return ArmyReliefModifiers.NONE;
        }
        EncampmentRecord record = data.getRecord(rx, rz);
        if (record == null) {
            return ArmyReliefModifiers.NONE;
        }
        return ArmyTacticalTargetState.computeReliefModifiers(record.tacticalTargets());
    }

    public static void teardownEncampmentForRegion(ServerLevel level, int rx, int rz) {
        if (level == null) {
            return;
        }
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return;
        }
        EncampmentRecord removed = data.removeRecord(ChunkPos.asLong(rx, rz));
        if (removed == null) {
            return;
        }
        restoreRecordSnapshots(level, removed);
    }

    public static void teardownEncampmentForArmy(ServerLevel level, long parentHqKey, int rx, int rz) {
        if (level == null) {
            return;
        }
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) {
            return;
        }
        EncampmentRecord record = data.getRecord(rx, rz);
        if (record != null && record.parentHqKey() == parentHqKey) {
            data.removeRecord(ChunkPos.asLong(rx, rz));
            restoreRecordSnapshots(level, record);
        }
    }

    private static void restoreRecordSnapshots(ServerLevel level, EncampmentRecord record) {
        BlockPos center = new BlockPos(
                record.regionX() * REGION_SIZE + REGION_SIZE / 2,
                64,
                record.regionZ() * REGION_SIZE + REGION_SIZE / 2
        );
        // Only roll back tactical war structures; persistent ambient decorations stay permanently.
        if (record.tacticalSnapshotId() != null) {
            MissionSiteSnapshotManager.restoreAndRemove(level, record.tacticalSnapshotId(), null, center);
        }
    }

    private static ActiveSubRegionProgress findActiveFieldBattle(int rx, int rz) {
        ActiveSubRegionProgress progress = ActiveCampaignMissionManager.getActiveProgress(rx, rz, 0, 0);
        if (progress != null && !progress.isCompleted() && progress.missionType() == MissionType.FIELD_BATTLE) {
            return progress;
        }
        return null;
    }

    private static boolean hasActiveFieldBattle(int rx, int rz) {
        return findActiveFieldBattle(rx, rz) != null;
    }
}
