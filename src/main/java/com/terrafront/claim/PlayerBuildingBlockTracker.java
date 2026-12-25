package com.terrafront.claim;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Overworld SavedData mapping every block placed by a player Building Core back to its owning core.
 * Ensures zero item drops when players/explosions break core-placed structure blocks.
 */
public final class PlayerBuildingBlockTracker extends SavedData {

    private static final String DATA_NAME = "terrafront_player_building_blocks";

    private final Map<BlockPos, BlockPos> blockToCore = new HashMap<>();
    private final Map<BlockPos, Set<BlockPos>> coreToBlocks = new HashMap<>();

    public PlayerBuildingBlockTracker() {
    }

    public static PlayerBuildingBlockTracker get(ServerLevel level) {
        ServerLevel overworld = level.getServer() != null ? level.getServer().overworld() : level;
        if (overworld == null) {
            return new PlayerBuildingBlockTracker();
        }
        return overworld.getDataStorage().computeIfAbsent(
                new Factory<>(PlayerBuildingBlockTracker::new, PlayerBuildingBlockTracker::load),
                DATA_NAME
        );
    }

    public static boolean isTrackedPlayerBuildingBlock(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || level.dimension() != Level.OVERWORLD) {
            return false;
        }
        return get(level).blockToCore.containsKey(pos);
    }

    @Nullable
    public static BlockPos getOwningCore(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || level.dimension() != Level.OVERWORLD) {
            return null;
        }
        return get(level).blockToCore.get(pos);
    }

    public void trackBlock(BlockPos corePos, BlockPos placedPos) {
        BlockPos immCore = corePos.immutable();
        BlockPos immPlaced = placedPos.immutable();
        BlockPos prevCore = blockToCore.put(immPlaced, immCore);
        if (prevCore != null && !prevCore.equals(immCore)) {
            Set<BlockPos> prevSet = coreToBlocks.get(prevCore);
            if (prevSet != null) {
                prevSet.remove(immPlaced);
                if (prevSet.isEmpty()) {
                    coreToBlocks.remove(prevCore);
                }
            }
        }
        coreToBlocks.computeIfAbsent(immCore, k -> new HashSet<>()).add(immPlaced);
        setDirty();
    }

    public void untrackBlock(BlockPos pos) {
        BlockPos imm = pos.immutable();
        BlockPos owner = blockToCore.remove(imm);
        if (owner != null) {
            Set<BlockPos> set = coreToBlocks.get(owner);
            if (set != null) {
                set.remove(imm);
                if (set.isEmpty()) {
                    coreToBlocks.remove(owner);
                }
            }
            setDirty();
        }
    }

    public Set<BlockPos> getTrackedBlocksForCore(BlockPos corePos) {
        Set<BlockPos> set = coreToBlocks.get(corePos);
        if (set == null || set.isEmpty()) {
            return Collections.emptySet();
        }
        return new HashSet<>(set);
    }

    public Set<BlockPos> removeAllForCore(BlockPos corePos) {
        Set<BlockPos> removed = coreToBlocks.remove(corePos);
        if (removed == null || removed.isEmpty()) {
            return Collections.emptySet();
        }
        for (BlockPos p : removed) {
            blockToCore.remove(p, corePos);
        }
        setDirty();
        return removed;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag coresList = new ListTag();
        for (Map.Entry<BlockPos, Set<BlockPos>> entry : coreToBlocks.entrySet()) {
            CompoundTag coreTag = new CompoundTag();
            coreTag.putLong("core", entry.getKey().asLong());
            long[] blocks = entry.getValue().stream().mapToLong(BlockPos::asLong).toArray();
            coreTag.put("blocks", new LongArrayTag(blocks));
            coresList.add(coreTag);
        }
        tag.put("cores", coresList);
        return tag;
    }

    public static PlayerBuildingBlockTracker load(CompoundTag tag, HolderLookup.Provider registries) {
        PlayerBuildingBlockTracker tracker = new PlayerBuildingBlockTracker();
        ListTag coresList = tag.getList("cores", Tag.TAG_COMPOUND);
        for (int i = 0; i < coresList.size(); i++) {
            CompoundTag coreTag = coresList.getCompound(i);
            BlockPos corePos = BlockPos.of(coreTag.getLong("core")).immutable();
            long[] blocks = coreTag.getLongArray("blocks");
            Set<BlockPos> set = new HashSet<>(blocks.length);
            for (long packed : blocks) {
                BlockPos p = BlockPos.of(packed).immutable();
                set.add(p);
                tracker.blockToCore.put(p, corePos);
            }
            if (!set.isEmpty()) {
                tracker.coreToBlocks.put(corePos, set);
            }
        }
        return tracker;
    }
}
