package com.terrafront.region.army;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks destruction and hybrid neutralization state for a single optional Pillager army tactical structure.
 * Pure data/state logic kept free of ServerLevel calls for headless unit testing.
 */
public final class ArmyTacticalTargetState {

    public static final double BARRACKS_DESTRUCTION_THRESHOLD = 0.40D;
    public static final int MELEE_CAP_PENALTY_PER_BARRACKS = 7;

    public enum TargetUpdateResult {
        NONE,
        MORTAR_AMMO_STARVED,
        COMMAND_PARTIAL_DESK,
        COMMAND_PARTIAL_OFFICER,
        ALCHEMY_PARTIAL_BLOCKS,
        ALCHEMY_PARTIAL_ALCHEMIST,
        NEUTRALIZED
    }

    public record ArmyReliefModifiers(
            int intactBarracks,
            int destroyedBarracks,
            int meleeCapPenalty,
            int intactMortars,
            boolean commandCampNeutralized,
            boolean commandCampPartiallyDisrupted,
            boolean alchemyStationNeutralized
    ) {
        public static final ArmyReliefModifiers NONE =
                new ArmyReliefModifiers(0, 0, 0, 0, false, false, false);
    }

    private final UUID siteId;
    private final ArmyTacticalTargetType type;
    private final BlockPos anchor;
    private final BoundingBox bounds;
    private final int initialStructuralBlockCount;
    private final Set<BlockPos> remainingStructuralBlocks;
    private final Set<BlockPos> remainingPrimaryBlocks;
    private final Set<BlockPos> remainingSecondaryBlocks;
    private final Set<UUID> aliveOfficerUuids;
    private boolean ammoStarved;
    private boolean partialAlertSent;
    private boolean neutralized;

    public ArmyTacticalTargetState(
            UUID siteId,
            ArmyTacticalTargetType type,
            BlockPos anchor,
            BoundingBox bounds,
            int initialStructuralBlockCount,
            Collection<BlockPos> structuralBlocks,
            Collection<BlockPos> primaryBlocks,
            Collection<BlockPos> secondaryBlocks,
            Collection<UUID> officerUuids
    ) {
        this.siteId = siteId != null ? siteId : UUID.randomUUID();
        this.type = type;
        this.anchor = anchor.immutable();
        this.bounds = bounds;
        this.remainingStructuralBlocks = new HashSet<>();
        if (structuralBlocks != null) {
            for (BlockPos p : structuralBlocks) {
                if (p != null) this.remainingStructuralBlocks.add(p.immutable());
            }
        }
        this.initialStructuralBlockCount = Math.max(initialStructuralBlockCount, this.remainingStructuralBlocks.size());
        this.remainingPrimaryBlocks = new HashSet<>();
        if (primaryBlocks != null) {
            for (BlockPos p : primaryBlocks) {
                if (p != null) this.remainingPrimaryBlocks.add(p.immutable());
            }
        }
        this.remainingSecondaryBlocks = new HashSet<>();
        if (secondaryBlocks != null) {
            for (BlockPos p : secondaryBlocks) {
                if (p != null) this.remainingSecondaryBlocks.add(p.immutable());
            }
        }
        this.aliveOfficerUuids = new HashSet<>();
        if (officerUuids != null) {
            for (UUID id : officerUuids) {
                if (id != null) this.aliveOfficerUuids.add(id);
            }
        }
        this.ammoStarved = false;
        this.partialAlertSent = false;
        this.neutralized = false;
    }

    public UUID siteId() {
        return siteId;
    }

    public ArmyTacticalTargetType type() {
        return type;
    }

    public BlockPos anchor() {
        return anchor;
    }

    public BoundingBox bounds() {
        return bounds;
    }

    public int initialStructuralBlockCount() {
        return initialStructuralBlockCount;
    }

    public Set<BlockPos> remainingStructuralBlocks() {
        return Collections.unmodifiableSet(remainingStructuralBlocks);
    }

    public Set<BlockPos> remainingPrimaryBlocks() {
        return Collections.unmodifiableSet(remainingPrimaryBlocks);
    }

    public Set<BlockPos> remainingSecondaryBlocks() {
        return Collections.unmodifiableSet(remainingSecondaryBlocks);
    }

    public Set<UUID> aliveOfficerUuids() {
        return Collections.unmodifiableSet(aliveOfficerUuids);
    }

    public boolean isAmmoStarved() {
        return ammoStarved;
    }

    public boolean isPartialAlertSent() {
        return partialAlertSent;
    }

    public boolean isNeutralized() {
        return neutralized;
    }

    public double getBarracksDestroyedFraction() {
        if (initialStructuralBlockCount <= 0) {
            return 0.0D;
        }
        int destroyed = Math.max(0, initialStructuralBlockCount - remainingStructuralBlocks.size());
        return (double) destroyed / (double) initialStructuralBlockCount;
    }

    /**
     * Records a tracked block removed by mining or explosion and evaluates target neutralization.
     */
    public TargetUpdateResult onBlockRemoved(BlockPos pos) {
        if (pos == null || neutralized) {
            return TargetUpdateResult.NONE;
        }
        BlockPos imm = pos.immutable();
        return switch (type) {
            case BARRACKS -> {
                if (!remainingStructuralBlocks.remove(imm)) {
                    yield TargetUpdateResult.NONE;
                }
                int destroyed = initialStructuralBlockCount - remainingStructuralBlocks.size();
                int required = (int) Math.ceil(initialStructuralBlockCount * BARRACKS_DESTRUCTION_THRESHOLD);
                if (initialStructuralBlockCount > 0 && destroyed >= required) {
                    neutralized = true;
                    yield TargetUpdateResult.NEUTRALIZED;
                }
                yield TargetUpdateResult.NONE;
            }
            case MORTAR_EMPLACEMENT -> {
                boolean removedPrimary = remainingPrimaryBlocks.remove(imm);
                boolean removedSecondary = remainingSecondaryBlocks.remove(imm);
                if (!removedPrimary && !removedSecondary) {
                    yield TargetUpdateResult.NONE;
                }
                if (remainingPrimaryBlocks.isEmpty() && remainingSecondaryBlocks.isEmpty()) {
                    ammoStarved = true;
                    neutralized = true;
                    yield TargetUpdateResult.NEUTRALIZED;
                }
                if (removedSecondary && remainingSecondaryBlocks.isEmpty() && !ammoStarved) {
                    ammoStarved = true;
                    yield TargetUpdateResult.MORTAR_AMMO_STARVED;
                }
                yield TargetUpdateResult.NONE;
            }
            case COMMAND_CAMP -> {
                if (!remainingPrimaryBlocks.remove(imm)) {
                    yield TargetUpdateResult.NONE;
                }
                if (remainingPrimaryBlocks.isEmpty() && aliveOfficerUuids.isEmpty()) {
                    neutralized = true;
                    yield TargetUpdateResult.NEUTRALIZED;
                }
                if (remainingPrimaryBlocks.isEmpty() && !partialAlertSent) {
                    partialAlertSent = true;
                    yield TargetUpdateResult.COMMAND_PARTIAL_DESK;
                }
                yield TargetUpdateResult.NONE;
            }
            case ALCHEMY_STATION -> {
                if (!remainingPrimaryBlocks.remove(imm)) {
                    yield TargetUpdateResult.NONE;
                }
                if (remainingPrimaryBlocks.isEmpty() && aliveOfficerUuids.isEmpty()) {
                    neutralized = true;
                    yield TargetUpdateResult.NEUTRALIZED;
                }
                if (remainingPrimaryBlocks.isEmpty() && !partialAlertSent) {
                    partialAlertSent = true;
                    yield TargetUpdateResult.ALCHEMY_PARTIAL_BLOCKS;
                }
                yield TargetUpdateResult.NONE;
            }
        };
    }

    /**
     * Records a tracked officer/alchemist death and evaluates hybrid neutralization.
     */
    public TargetUpdateResult onOfficerKilled(UUID mobUuid) {
        if (mobUuid == null || neutralized) {
            return TargetUpdateResult.NONE;
        }
        if (!aliveOfficerUuids.remove(mobUuid)) {
            return TargetUpdateResult.NONE;
        }
        return switch (type) {
            case COMMAND_CAMP -> {
                if (aliveOfficerUuids.isEmpty() && remainingPrimaryBlocks.isEmpty()) {
                    neutralized = true;
                    yield TargetUpdateResult.NEUTRALIZED;
                }
                if (aliveOfficerUuids.isEmpty() && !partialAlertSent) {
                    partialAlertSent = true;
                    yield TargetUpdateResult.COMMAND_PARTIAL_OFFICER;
                }
                yield TargetUpdateResult.NONE;
            }
            case ALCHEMY_STATION -> {
                if (aliveOfficerUuids.isEmpty() && remainingPrimaryBlocks.isEmpty()) {
                    neutralized = true;
                    yield TargetUpdateResult.NEUTRALIZED;
                }
                if (aliveOfficerUuids.isEmpty() && !partialAlertSent) {
                    partialAlertSent = true;
                    yield TargetUpdateResult.ALCHEMY_PARTIAL_ALCHEMIST;
                }
                yield TargetUpdateResult.NONE;
            }
            default -> TargetUpdateResult.NONE;
        };
    }

    public boolean isPartiallyDisrupted() {
        if (neutralized) {
            return false;
        }
        return switch (type) {
            case COMMAND_CAMP, ALCHEMY_STATION -> remainingPrimaryBlocks.isEmpty() ^ aliveOfficerUuids.isEmpty();
            case MORTAR_EMPLACEMENT -> ammoStarved && !remainingPrimaryBlocks.isEmpty();
            default -> false;
        };
    }

    public static ArmyReliefModifiers computeReliefModifiers(Collection<ArmyTacticalTargetState> targets) {
        if (targets == null || targets.isEmpty()) {
            return ArmyReliefModifiers.NONE;
        }
        int intactBarracks = 0;
        int destroyedBarracks = 0;
        int intactMortars = 0;
        boolean commandCampNeutralized = false;
        boolean commandCampPartial = false;
        boolean alchemyNeutralized = false;

        for (ArmyTacticalTargetState target : targets) {
            if (target == null) continue;
            switch (target.type()) {
                case BARRACKS -> {
                    if (target.isNeutralized()) {
                        destroyedBarracks++;
                    } else {
                        intactBarracks++;
                    }
                }
                case MORTAR_EMPLACEMENT -> {
                    if (!target.isNeutralized() && !target.isAmmoStarved()) {
                        intactMortars += target.remainingPrimaryBlocks().size();
                    }
                }
                case COMMAND_CAMP -> {
                    if (target.isNeutralized()) {
                        commandCampNeutralized = true;
                    } else if (target.isPartiallyDisrupted()) {
                        commandCampPartial = true;
                    }
                }
                case ALCHEMY_STATION -> {
                    if (target.isNeutralized()) {
                        alchemyNeutralized = true;
                    }
                }
            }
        }
        return new ArmyReliefModifiers(
                intactBarracks,
                destroyedBarracks,
                destroyedBarracks * MELEE_CAP_PENALTY_PER_BARRACKS,
                intactMortars,
                commandCampNeutralized,
                commandCampPartial,
                alchemyNeutralized
        );
    }

    public CompoundTag toCompoundTag() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("site_id", siteId);
        tag.putString("type", type.name());
        tag.putLong("anchor", anchor.asLong());
        tag.putIntArray("bounds", new int[] {
                bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX(), bounds.maxY(), bounds.maxZ()
        });
        tag.putInt("init_struct_count", initialStructuralBlockCount);
        tag.put("struct_blocks", encodeBlockPosSet(remainingStructuralBlocks));
        tag.put("primary_blocks", encodeBlockPosSet(remainingPrimaryBlocks));
        tag.put("secondary_blocks", encodeBlockPosSet(remainingSecondaryBlocks));
        ListTag officers = new ListTag();
        for (UUID id : aliveOfficerUuids) {
            officers.add(NbtUtils.createUUID(id));
        }
        tag.put("officers", officers);
        tag.putBoolean("ammo_starved", ammoStarved);
        tag.putBoolean("partial_alert_sent", partialAlertSent);
        tag.putBoolean("neutralized", neutralized);
        return tag;
    }

    public static ArmyTacticalTargetState fromCompoundTag(CompoundTag tag) {
        UUID siteId = tag.hasUUID("site_id") ? tag.getUUID("site_id") : UUID.randomUUID();
        ArmyTacticalTargetType type = ArmyTacticalTargetType.valueOf(tag.getString("type"));
        BlockPos anchor = BlockPos.of(tag.getLong("anchor"));
        int[] b = tag.getIntArray("bounds");
        BoundingBox bounds = (b.length == 6)
                ? new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5])
                : new BoundingBox(anchor);
        int initCount = tag.getInt("init_struct_count");
        Set<BlockPos> structBlocks = decodeBlockPosSet(tag.getLongArray("struct_blocks"));
        Set<BlockPos> primaryBlocks = decodeBlockPosSet(tag.getLongArray("primary_blocks"));
        Set<BlockPos> secondaryBlocks = decodeBlockPosSet(tag.getLongArray("secondary_blocks"));
        Set<UUID> officers = new HashSet<>();
        if (tag.contains("officers", Tag.TAG_LIST)) {
            ListTag list = tag.getList("officers", Tag.TAG_INT_ARRAY);
            for (Tag entry : list) {
                officers.add(NbtUtils.loadUUID(entry));
            }
        }
        ArmyTacticalTargetState state = new ArmyTacticalTargetState(
                siteId, type, anchor, bounds, initCount, structBlocks, primaryBlocks, secondaryBlocks, officers);
        state.ammoStarved = tag.getBoolean("ammo_starved");
        state.partialAlertSent = tag.getBoolean("partial_alert_sent");
        state.neutralized = tag.getBoolean("neutralized");
        return state;
    }

    private static LongArrayTag encodeBlockPosSet(Set<BlockPos> positions) {
        long[] arr = new long[positions.size()];
        int i = 0;
        for (BlockPos p : positions) {
            arr[i++] = p.asLong();
        }
        return new LongArrayTag(arr);
    }

    private static Set<BlockPos> decodeBlockPosSet(long[] arr) {
        Set<BlockPos> set = new HashSet<>(arr.length);
        for (long l : arr) {
            set.add(BlockPos.of(l));
        }
        return set;
    }
}
