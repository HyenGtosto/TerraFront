package com.terrafront.loot;

import com.terrafront.Terrafront;
import com.terrafront.mission.WeightedMissionSelector;
import com.terrafront.mission.site.builder.ForestMissionStructures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.ArrayList;
import java.util.List;

/**
 * Manages data-driven chest loot population and zero-drop cleanup for Pillager Outposts.
 *
 * - Lookout tower chests (4 at bottom Y=1): chests/outpost_tower
 * - Floor 1 chests (2 between beds at Y=1): chests/outpost_barracks
 * - Floor 2 double chest (2 halves at Y=5): chests/outpost_commander
 * - Barrels are ignored; only chests are targeted.
 */
public final class OutpostLootManager {

    public static final ResourceKey<LootTable> LOOT_OUTPOST_TOWER = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/outpost_tower"));
    public static final ResourceKey<LootTable> LOOT_OUTPOST_BARRACKS = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/outpost_barracks"));
    public static final ResourceKey<LootTable> LOOT_OUTPOST_COMMANDER = ResourceKey.create(
            Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "chests/outpost_commander"));

    private static final int TEMPLATE_HALF_X = 14;
    private static final int TEMPLATE_HALF_Z = 14;
    private static final int TEMPLATE_Y_OFFSET = -1;

    // Relative chest coordinates in pillager_outpost.nbt (29x25x29)
    private static final List<BlockPos> RELATIVE_TOWER_CHESTS = List.of(
            new BlockPos(3, 1, 3),    // NW tower
            new BlockPos(3, 1, 26),   // SW tower
            new BlockPos(25, 1, 3),   // NE tower
            new BlockPos(25, 1, 26)   // SE tower
    );

    private static final List<BlockPos> RELATIVE_FLOOR1_CHESTS = List.of(
            new BlockPos(10, 1, 12),  // Barracks bed chest 1
            new BlockPos(10, 1, 16)   // Barracks bed chest 2
    );

    private static final List<BlockPos> RELATIVE_FLOOR2_DOUBLE_CHEST = List.of(
            new BlockPos(17, 5, 18),  // Double chest left
            new BlockPos(18, 5, 18)   // Double chest right
    );

    private OutpostLootManager() {
    }

    public static BlockPos getStructureOrigin(BlockPos anchor) {
        return new BlockPos(
                anchor.getX() - TEMPLATE_HALF_X,
                anchor.getY() + TEMPLATE_Y_OFFSET,
                anchor.getZ() - TEMPLATE_HALF_Z
        );
    }

    public static List<BlockPos> getAllOutpostChestPositions(BlockPos anchor) {
        BlockPos origin = getStructureOrigin(anchor);
        List<BlockPos> positions = new ArrayList<>(8);
        for (BlockPos rel : RELATIVE_TOWER_CHESTS) {
            positions.add(origin.offset(rel));
        }
        for (BlockPos rel : RELATIVE_FLOOR1_CHESTS) {
            positions.add(origin.offset(rel));
        }
        for (BlockPos rel : RELATIVE_FLOOR2_DOUBLE_CHEST) {
            positions.add(origin.offset(rel));
        }
        return positions;
    }

    /**
     * Clears all chest contents and loot tables in the outpost so no items drop into the world.
     */
    public static void clearOutpostChests(ServerLevel level, BlockPos anchor) {
        if (level == null || anchor == null) {
            return;
        }
        for (BlockPos pos : getAllOutpostChestPositions(anchor)) {
            if (!level.hasChunkAt(pos)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof ChestBlockEntity chest) {
                chest.setLootTable(null, 0L);
                chest.clearContent();
                chest.setChanged();
            } else if (be instanceof Container container) {
                container.clearContent();
                be.setChanged();
            }
        }
    }

    /**
     * Assigns curated data-driven loot tables to all outpost chests.
     */
    public static void populateOutpostChests(ServerLevel level, BlockPos anchor) {
        if (level == null || anchor == null) {
            return;
        }
        BlockPos origin = getStructureOrigin(anchor);
        long seedBase = level.getSeed() ^ (anchor.asLong() * 0xBF58476D1CE4E5B9L);

        assignGroup(level, origin, RELATIVE_TOWER_CHESTS, LOOT_OUTPOST_TOWER, seedBase);
        assignGroup(level, origin, RELATIVE_FLOOR1_CHESTS, LOOT_OUTPOST_BARRACKS, seedBase);
        assignGroup(level, origin, RELATIVE_FLOOR2_DOUBLE_CHEST, LOOT_OUTPOST_COMMANDER, seedBase);
    }

    private static void assignGroup(
            ServerLevel level,
            BlockPos origin,
            List<BlockPos> locals,
            ResourceKey<LootTable> lootTable,
            long seedBase
    ) {
        for (BlockPos rel : locals) {
            BlockPos worldPos = origin.offset(rel);
            if (!level.hasChunkAt(worldPos)) {
                continue;
            }
            if (level.getBlockEntity(worldPos) instanceof ChestBlockEntity chest) {
                chest.clearContent();
                ForestMissionStructures.assignChestLootTable(
                        level, worldPos, lootTable, WeightedMissionSelector.mix64(seedBase ^ worldPos.asLong()));
            }
        }
    }
}
