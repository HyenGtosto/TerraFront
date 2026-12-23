package com.terrafront.region.army;

import com.terrafront.region.army.ArmySiteLayoutResolver.PadCandidate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Overworld {@link SavedData} persisting physical Pillager mobile army encampments,
 * pre-reserved war site anchors, tactical snapshot references, occupied pad boxes,
 * and tactical target neutralization states.
 */
public final class ArmyEncampmentData extends SavedData {

    private static final String DATA_NAME = "terrafront_army_encampments";

    private static final Factory<ArmyEncampmentData> FACTORY =
            new Factory<>(ArmyEncampmentData::new, ArmyEncampmentData::load);

    public enum SlotKind {
        BARRACKS,
        COMMAND,
        ALCHEMY,
        MORTAR,
        TRAINING
    }

    /**
     * Pre-reserved single or facing-pair site pad calculated at peace time so persistent
     * ambient decorations frame future war structures without overlapping them.
     */
    public record ReservedSiteSlot(
            SlotKind kind,
            BlockPos minCornerA,
            int groundYA,
            Rotation rotA,
            int footXA,
            int footZA,
            boolean hasPair,
            BlockPos minCornerB,
            int groundYB,
            Rotation rotB,
            int footXB,
            int footZB,
            BoundingBox combinedBounds
    ) {
        public PadCandidate padA() {
            return new PadCandidate(minCornerA, groundYA, rotA, footXA, footZA);
        }

        public PadCandidate padB() {
            if (!hasPair || minCornerB == null || rotB == null) {
                return null;
            }
            return new PadCandidate(minCornerB, groundYB, rotB, footXB, footZB);
        }

        public BlockPos laneCenter() {
            return new BlockPos(
                    (combinedBounds.minX() + combinedBounds.maxX()) / 2,
                    hasPair ? (groundYA + groundYB) / 2 : groundYA,
                    (combinedBounds.minZ() + combinedBounds.maxZ()) / 2
            );
        }

        public CompoundTag toCompoundTag() {
            CompoundTag tag = new CompoundTag();
            tag.putString("kind", kind.name());
            tag.putLong("pos_a", minCornerA.asLong());
            tag.putInt("gy_a", groundYA);
            tag.putInt("rot_a", rotA.ordinal());
            tag.putInt("fx_a", footXA);
            tag.putInt("fz_a", footZA);
            tag.putBoolean("has_pair", hasPair);
            if (hasPair && minCornerB != null && rotB != null) {
                tag.putLong("pos_b", minCornerB.asLong());
                tag.putInt("gy_b", groundYB);
                tag.putInt("rot_b", rotB.ordinal());
                tag.putInt("fx_b", footXB);
                tag.putInt("fz_b", footZB);
            }
            tag.putIntArray("bounds", new int[] {
                    combinedBounds.minX(), combinedBounds.minY(), combinedBounds.minZ(),
                    combinedBounds.maxX(), combinedBounds.maxY(), combinedBounds.maxZ()
            });
            return tag;
        }

        public static ReservedSiteSlot fromCompoundTag(CompoundTag tag) {
            SlotKind kind = SlotKind.valueOf(tag.getString("kind"));
            Rotation[] rots = Rotation.values();
            BlockPos posA = BlockPos.of(tag.getLong("pos_a"));
            int gyA = tag.getInt("gy_a");
            Rotation rotA = rots[Math.floorMod(tag.getInt("rot_a"), rots.length)];
            int fxA = tag.getInt("fx_a");
            int fzA = tag.getInt("fz_a");
            boolean hasPair = tag.getBoolean("has_pair");
            BlockPos posB = null;
            int gyB = 0;
            Rotation rotB = null;
            int fxB = 0;
            int fzB = 0;
            if (hasPair) {
                posB = BlockPos.of(tag.getLong("pos_b"));
                gyB = tag.getInt("gy_b");
                rotB = rots[Math.floorMod(tag.getInt("rot_b"), rots.length)];
                fxB = tag.getInt("fx_b");
                fzB = tag.getInt("fz_b");
            }
            int[] b = tag.getIntArray("bounds");
            BoundingBox bounds = (b.length == 6)
                    ? new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5])
                    : new BoundingBox(posA);
            return new ReservedSiteSlot(kind, posA, gyA, rotA, fxA, fzA, hasPair, posB, gyB, rotB, fxB, fzB, bounds);
        }
    }

    public static final class EncampmentRecord {
        private final long parentHqKey;
        private final int regionX;
        private final int regionZ;
        private final long encampmentSeed;
        private boolean ambientBuilt;
        private boolean tacticalBuilt;
        private UUID tacticalSnapshotId;
        private final List<BoundingBox> occupiedPads;
        private final List<ReservedSiteSlot> reservedSites;
        private final List<ArmyTacticalTargetState> tacticalTargets;

        public EncampmentRecord(long parentHqKey, int regionX, int regionZ, long encampmentSeed) {
            this.parentHqKey = parentHqKey;
            this.regionX = regionX;
            this.regionZ = regionZ;
            this.encampmentSeed = encampmentSeed;
            this.ambientBuilt = false;
            this.tacticalBuilt = false;
            this.tacticalSnapshotId = UUID.randomUUID();
            this.occupiedPads = new ArrayList<>();
            this.reservedSites = new ArrayList<>();
            this.tacticalTargets = new ArrayList<>();
        }

        public long regionKey() {
            return ChunkPos.asLong(regionX, regionZ);
        }

        public long parentHqKey() {
            return parentHqKey;
        }

        public int regionX() {
            return regionX;
        }

        public int regionZ() {
            return regionZ;
        }

        public long encampmentSeed() {
            return encampmentSeed;
        }

        public boolean ambientBuilt() {
            return ambientBuilt;
        }

        public void setAmbientBuilt(boolean ambientBuilt) {
            this.ambientBuilt = ambientBuilt;
        }

        public boolean tacticalBuilt() {
            return tacticalBuilt;
        }

        public void setTacticalBuilt(boolean tacticalBuilt) {
            this.tacticalBuilt = tacticalBuilt;
        }

        public UUID tacticalSnapshotId() {
            return tacticalSnapshotId;
        }

        public List<BoundingBox> occupiedPads() {
            return occupiedPads;
        }

        public List<ReservedSiteSlot> reservedSites() {
            return reservedSites;
        }

        public List<ArmyTacticalTargetState> tacticalTargets() {
            return tacticalTargets;
        }

        public CompoundTag toCompoundTag() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("parent_hq_key", parentHqKey);
            tag.putInt("rx", regionX);
            tag.putInt("rz", regionZ);
            tag.putLong("seed", encampmentSeed);
            tag.putBoolean("ambient_built", ambientBuilt);
            tag.putBoolean("tactical_built", tacticalBuilt);
            if (tacticalSnapshotId != null) {
                tag.putUUID("tactical_snapshot_id", tacticalSnapshotId);
            }
            ListTag padList = new ListTag();
            for (BoundingBox box : occupiedPads) {
                CompoundTag bTag = new CompoundTag();
                bTag.putIntArray("b", new int[] {
                        box.minX(), box.minY(), box.minZ(),
                        box.maxX(), box.maxY(), box.maxZ()
                });
                padList.add(bTag);
            }
            tag.put("pads", padList);
            ListTag reservedList = new ListTag();
            for (ReservedSiteSlot slot : reservedSites) {
                reservedList.add(slot.toCompoundTag());
            }
            tag.put("reserved_sites", reservedList);
            ListTag targetList = new ListTag();
            for (ArmyTacticalTargetState state : tacticalTargets) {
                targetList.add(state.toCompoundTag());
            }
            tag.put("targets", targetList);
            return tag;
        }

        public static EncampmentRecord fromCompoundTag(CompoundTag tag) {
            long parentHqKey = tag.getLong("parent_hq_key");
            int rx = tag.getInt("rx");
            int rz = tag.getInt("rz");
            long seed = tag.getLong("seed");
            EncampmentRecord rec = new EncampmentRecord(parentHqKey, rx, rz, seed);
            rec.ambientBuilt = tag.getBoolean("ambient_built");
            rec.tacticalBuilt = tag.getBoolean("tactical_built");
            if (tag.hasUUID("tactical_snapshot_id")) {
                rec.tacticalSnapshotId = tag.getUUID("tactical_snapshot_id");
            }
            if (tag.contains("pads", Tag.TAG_LIST)) {
                ListTag padList = tag.getList("pads", Tag.TAG_COMPOUND);
                for (int i = 0; i < padList.size(); i++) {
                    int[] b = padList.getCompound(i).getIntArray("b");
                    if (b.length == 6) {
                        rec.occupiedPads.add(new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]));
                    }
                }
            }
            if (tag.contains("reserved_sites", Tag.TAG_LIST)) {
                ListTag reservedList = tag.getList("reserved_sites", Tag.TAG_COMPOUND);
                for (int i = 0; i < reservedList.size(); i++) {
                    rec.reservedSites.add(ReservedSiteSlot.fromCompoundTag(reservedList.getCompound(i)));
                }
            }
            if (tag.contains("targets", Tag.TAG_LIST)) {
                ListTag targetList = tag.getList("targets", Tag.TAG_COMPOUND);
                for (int i = 0; i < targetList.size(); i++) {
                    rec.tacticalTargets.add(ArmyTacticalTargetState.fromCompoundTag(targetList.getCompound(i)));
                }
            }
            return rec;
        }
    }

    private final Map<Long, EncampmentRecord> encampmentsByRegion = new HashMap<>();

    private ArmyEncampmentData() {
    }

    public static ArmyEncampmentData get(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            return null;
        }
        ServerLevel overworld = level.getServer().overworld();
        if (overworld == null) {
            return null;
        }
        return overworld.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public EncampmentRecord getRecord(long regionKey) {
        return encampmentsByRegion.get(regionKey);
    }

    public EncampmentRecord getRecord(int rx, int rz) {
        return encampmentsByRegion.get(ChunkPos.asLong(rx, rz));
    }

    public void putRecord(EncampmentRecord record) {
        if (record == null) return;
        encampmentsByRegion.put(record.regionKey(), record);
        setDirty();
    }

    public EncampmentRecord removeRecord(long regionKey) {
        EncampmentRecord removed = encampmentsByRegion.remove(regionKey);
        if (removed != null) {
            setDirty();
        }
        return removed;
    }

    public EncampmentRecord findByParentHq(long parentHqKey) {
        for (EncampmentRecord record : encampmentsByRegion.values()) {
            if (record.parentHqKey() == parentHqKey) {
                return record;
            }
        }
        return null;
    }

    public Collection<EncampmentRecord> getAllRecords() {
        return Collections.unmodifiableCollection(new ArrayList<>(encampmentsByRegion.values()));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (EncampmentRecord record : encampmentsByRegion.values()) {
            list.add(record.toCompoundTag());
        }
        tag.put("encampments", list);
        return tag;
    }

    private static ArmyEncampmentData load(CompoundTag tag, HolderLookup.Provider registries) {
        ArmyEncampmentData data = new ArmyEncampmentData();
        if (tag.contains("encampments", Tag.TAG_LIST)) {
            ListTag list = tag.getList("encampments", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                EncampmentRecord rec = EncampmentRecord.fromCompoundTag(list.getCompound(i));
                data.encampmentsByRegion.put(rec.regionKey(), rec);
            }
        }
        return data;
    }
}
