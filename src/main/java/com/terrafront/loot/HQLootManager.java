package com.terrafront.loot;

import com.terrafront.Terrafront;
import com.terrafront.mission.MissionType;
import com.terrafront.mission.WeightedMissionSelector;
import com.terrafront.mission.site.builder.ForestMissionStructures;
import com.terrafront.region.base.HQLayoutGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.ArrayList;
import java.util.List;

/**
 * Manages data-driven chest loot assignment and zero-drop defeat cleanup
 * for the modular Pillager Headquarters (shell towers, gatehouses, and all 3 facility wings).
 */
public final class HQLootManager {

    public static final ResourceKey<LootTable> LOOT_HQ_SHELL_TOWER = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/hq_shell_tower"));
    public static final ResourceKey<LootTable> LOOT_HQ_SHELL_GATEHOUSE = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/hq_shell_gatehouse"));
    public static final ResourceKey<LootTable> LOOT_HQ_COMMANDER_KEEP = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/hq_commander_keep"));
    public static final ResourceKey<LootTable> LOOT_HQ_INTELLIGENCE_CENTER = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/hq_intelligence_center"));
    public static final ResourceKey<LootTable> LOOT_HQ_SUPPLY_DEPOT = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/hq_supply_depot"));

    private static final Vec3i SHELL_SIZE = new Vec3i(52, 17, 93);

    // Local chest coordinates inside pillager_hq_shell.nbt (52x17x93)
    private static final List<BlockPos> SHELL_SLOT_A_TOWERS = List.of(
            new BlockPos(6, 1, 2), new BlockPos(7, 1, 2),
            new BlockPos(2, 1, 6), new BlockPos(2, 1, 7),
            new BlockPos(44, 1, 2), new BlockPos(45, 1, 2),
            new BlockPos(49, 1, 6), new BlockPos(49, 1, 7)
    );
    private static final List<BlockPos> SHELL_SLOT_A_GATE = List.of(
            new BlockPos(23, 7, 5), new BlockPos(24, 7, 5),
            new BlockPos(27, 7, 5), new BlockPos(28, 7, 5)
    );
    private static final List<BlockPos> SHELL_SLOT_B_TOWERS = List.of(
            new BlockPos(2, 1, 85), new BlockPos(2, 1, 86),
            new BlockPos(6, 1, 90), new BlockPos(7, 1, 90),
            new BlockPos(49, 1, 85), new BlockPos(49, 1, 86),
            new BlockPos(44, 1, 90), new BlockPos(45, 1, 90)
    );
    private static final List<BlockPos> SHELL_SLOT_B_GATE = List.of(
            new BlockPos(23, 7, 87), new BlockPos(24, 7, 87),
            new BlockPos(27, 7, 87), new BlockPos(28, 7, 87)
    );

    // Local chest coordinates inside pillager_hq_commander_keep.nbt (36x18x38)
    private static final List<BlockPos> KEEP_ARMORY_CHESTS = List.of(
            new BlockPos(13, 1, 9), new BlockPos(13, 1, 10),
            new BlockPos(13, 1, 21), new BlockPos(13, 1, 22)
    );
    private static final List<BlockPos> KEEP_OFFICE_CHESTS = List.of(
            new BlockPos(12, 9, 21), new BlockPos(13, 9, 21),
            new BlockPos(12, 10, 21), new BlockPos(13, 10, 21)
    );

    // Local chest coordinates inside pillager_hq_intelligence_center.nbt (36x28x38)
    private static final List<BlockPos> INTEL_CHESTS = List.of(
            new BlockPos(4, 1, 6),
            new BlockPos(4, 1, 31), new BlockPos(4, 1, 32),
            new BlockPos(16, 1, 6),
            new BlockPos(33, 1, 14), new BlockPos(33, 1, 24),
            new BlockPos(4, 7, 8), new BlockPos(16, 7, 8)
    );

    // Local chest coordinates inside pillager_hq_supply_depot.nbt (36x15x38) — 5 single chests
    private static final List<BlockPos> SUPPLY_CHESTS = List.of(
            new BlockPos(5, 1, 12),
            new BlockPos(8, 1, 6),
            new BlockPos(11, 1, 30),
            new BlockPos(12, 1, 16),
            new BlockPos(31, 2, 25)
    );

    private HQLootManager() {
    }

    private record ChestEntry(BlockPos pos, ResourceKey<LootTable> lootTable) {}

    public static void populateWingAndShellHalf(ServerLevel level, BlockPos anchor, MissionType wingType) {
        if (level == null || anchor == null || wingType == null) {
            return;
        }
        long seedBase = level.getSeed() ^ (anchor.asLong() * 0x9E3779B97F4A7C15L);
        for (ChestEntry entry : collectEntries(level, anchor, wingType)) {
            if (!level.hasChunkAt(entry.pos())) {
                continue;
            }
            if (level.getBlockEntity(entry.pos()) instanceof ChestBlockEntity chest) {
                chest.clearContent();
                ForestMissionStructures.assignChestLootTable(
                        level,
                        entry.pos(),
                        entry.lootTable(),
                        WeightedMissionSelector.mix64(seedBase ^ entry.pos().asLong())
                );
            }
        }
    }

    public static void clearWingAndShellHalf(ServerLevel level, BlockPos anchor, MissionType wingType) {
        if (level == null || anchor == null || wingType == null) {
            return;
        }
        for (ChestEntry entry : collectEntries(level, anchor, wingType)) {
            if (!level.hasChunkAt(entry.pos())) {
                continue;
            }
            if (level.getBlockEntity(entry.pos()) instanceof ChestBlockEntity chest) {
                chest.setLootTable(null, 0L);
                chest.clearContent();
                chest.setChanged();
            }
        }
    }

    private static List<ChestEntry> collectEntries(ServerLevel level, BlockPos anchor, MissionType wingType) {
        List<ChestEntry> entries = new ArrayList<>();
        Boolean isSlotAObj = HQLayoutGeometry.resolveWingIsSlotA(level, anchor, wingType);
        if (isSlotAObj == null) {
            return entries;
        }
        boolean isSlotA = isSlotAObj;

        // 1. Wing interior chests
        Rotation wingRot = HQLayoutGeometry.getWingRotation(anchor, isSlotA, wingType);
        BlockPos wingOrigin = HQLayoutGeometry.getWingOrigin(anchor, isSlotA, wingType);
        switch (wingType) {
            case BASE_KILL_COMMANDER -> {
                for (BlockPos local : KEEP_ARMORY_CHESTS) {
                    entries.add(new ChestEntry(
                            HQLayoutGeometry.transformLocalToWorld(wingOrigin, wingRot, local).immutable(),
                            LOOT_HQ_SHELL_TOWER));
                }
                for (BlockPos local : KEEP_OFFICE_CHESTS) {
                    entries.add(new ChestEntry(
                            HQLayoutGeometry.transformLocalToWorld(wingOrigin, wingRot, local).immutable(),
                            LOOT_HQ_COMMANDER_KEEP));
                }
            }
            case BASE_DESTROY_INTEL -> {
                for (BlockPos local : INTEL_CHESTS) {
                    entries.add(new ChestEntry(
                            HQLayoutGeometry.transformLocalToWorld(wingOrigin, wingRot, local).immutable(),
                            LOOT_HQ_INTELLIGENCE_CENTER));
                }
            }
            case BASE_DESTROY_SUPPLIES -> {
                for (BlockPos local : SUPPLY_CHESTS) {
                    entries.add(new ChestEntry(
                            HQLayoutGeometry.transformLocalToWorld(wingOrigin, wingRot, local).immutable(),
                            LOOT_HQ_SUPPLY_DEPOT));
                }
            }
            default -> {
            }
        }

        // 2. Shell corner towers & gatehouse on this wing's side
        boolean isEastWest = HQLayoutGeometry.isEastWest(anchor);
        net.minecraft.core.Direction targetShellFacing = isEastWest
                ? net.minecraft.core.Direction.SOUTH
                : net.minecraft.core.Direction.WEST;
        Rotation shellRot = HQLayoutGeometry.getRotationBetween(HQLayoutGeometry.SHELL_INITIAL_FACING, targetShellFacing);
        BlockPos shellBoxMin = HQLayoutGeometry.getShellBoxMin(anchor);
        BlockPos shellOrigin = HQLayoutGeometry.getRotatedOrigin(shellBoxMin, SHELL_SIZE, shellRot);

        List<BlockPos> towerLocals = isSlotA ? SHELL_SLOT_A_TOWERS : SHELL_SLOT_B_TOWERS;
        List<BlockPos> gateLocals = isSlotA ? SHELL_SLOT_A_GATE : SHELL_SLOT_B_GATE;
        for (BlockPos local : towerLocals) {
            entries.add(new ChestEntry(
                    HQLayoutGeometry.transformLocalToWorld(shellOrigin, shellRot, local).immutable(),
                    LOOT_HQ_SHELL_TOWER));
        }
        for (BlockPos local : gateLocals) {
            entries.add(new ChestEntry(
                    HQLayoutGeometry.transformLocalToWorld(shellOrigin, shellRot, local).immutable(),
                    LOOT_HQ_SHELL_GATEHOUSE));
        }

        return entries;
    }
}
