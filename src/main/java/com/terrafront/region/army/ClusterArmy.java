package com.terrafront.region.army;

import com.terrafront.region.Faction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;

/**
 * Represents a mobile Field Army (Pillager Imperial Legion or Zombie Horde Strain)
 * housed in a non-base (BaseTier.BASE_TIER_0) region and linked strictly to a parent
 * BaseTier.BASE_TIER_2 within its cluster.
 */
public record ClusterArmy(
        long parentHqKey,
        long clusterId,
        Faction faction,
        int currentRegionX,
        int currentRegionZ,
        int ordinalIndex,
        int epithetIndex,
        boolean hqDestroyed
) {
    public static final int PILLAGER_ORDINAL_COUNT = 12;
    public static final int PILLAGER_EPITHET_COUNT = 8;
    public static final int PILLAGER_UNIT_TYPE_COUNT = 2;
    public static final int ZOMBIE_STRAIN_COUNT = 12;

    public long currentRegionKey() {
        return ChunkPos.asLong(currentRegionX, currentRegionZ);
    }

    public int parentHqX() {
        return ChunkPos.getX(parentHqKey);
    }

    public int parentHqZ() {
        return ChunkPos.getZ(parentHqKey);
    }

    public ClusterArmy withPosition(int newRegionX, int newRegionZ) {
        return new ClusterArmy(parentHqKey, clusterId, faction, newRegionX, newRegionZ, ordinalIndex, epithetIndex, hqDestroyed);
    }

    public ClusterArmy withHqDestroyed(boolean destroyed) {
        return new ClusterArmy(parentHqKey, clusterId, faction, currentRegionX, currentRegionZ, ordinalIndex, epithetIndex, destroyed);
    }

    public static final float INTACT_RESISTANCE_BOOST = 45.0F;
    public static final float INTACT_STABILITY_BOOST = 10.0F;
    public static final float DECAPITATED_RESISTANCE_BOOST = 15.0F;
    public static final float DECAPITATED_STABILITY_BOOST = 5.0F;

    public float getResistanceBoost() {
        return hqDestroyed ? DECAPITATED_RESISTANCE_BOOST : INTACT_RESISTANCE_BOOST;
    }

    public float getStabilityBoost() {
        return hqDestroyed ? DECAPITATED_STABILITY_BOOST : INTACT_STABILITY_BOOST;
    }

    public Component getDisplayName() {
        return formatArmyDisplayName(faction, ordinalIndex, epithetIndex);
    }

    public static Component formatArmyDisplayName(Faction faction, int ordinalIndex, int epithetIndex) {
        if (faction == Faction.UNDEAD_HORDE) {
            int strainIdx = Math.floorMod(epithetIndex, ZOMBIE_STRAIN_COUNT);
            Component strainComp = Component.translatable("army.terrafront.zombie.strain." + strainIdx);
            return Component.translatable("army.terrafront.zombie.format", strainComp);
        } else {
            int ordIdx = Math.floorMod(ordinalIndex - 1, PILLAGER_ORDINAL_COUNT) + 1;
            int epIdx = Math.floorMod(epithetIndex, PILLAGER_EPITHET_COUNT);
            int typeIdx = Math.floorMod(epithetIndex / PILLAGER_EPITHET_COUNT, PILLAGER_UNIT_TYPE_COUNT);
            Component ordComp = Component.translatable("army.terrafront.pillager.ordinal." + ordIdx);
            Component epComp = Component.translatable("army.terrafront.pillager.epithet." + epIdx);
            Component typeComp = Component.translatable("army.terrafront.pillager.type." + typeIdx);
            return Component.translatable("army.terrafront.pillager.format", ordComp, epComp, typeComp);
        }
    }

    public CompoundTag toCompoundTag() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("parent_hq_key", parentHqKey);
        tag.putLong("cluster_id", clusterId);
        tag.putInt("faction_id", faction.id());
        tag.putInt("cur_rx", currentRegionX);
        tag.putInt("cur_rz", currentRegionZ);
        tag.putInt("ordinal_idx", ordinalIndex);
        tag.putInt("epithet_idx", epithetIndex);
        tag.putBoolean("hq_destroyed", hqDestroyed);
        return tag;
    }

    public static ClusterArmy fromCompoundTag(CompoundTag tag) {
        long parentHqKey = tag.getLong("parent_hq_key");
        long clusterId = tag.getLong("cluster_id");
        Faction faction = Faction.byId(tag.getInt("faction_id"));
        int curRx = tag.getInt("cur_rx");
        int curRz = tag.getInt("cur_rz");
        int ordinalIdx = tag.getInt("ordinal_idx");
        int epithetIdx = tag.getInt("epithet_idx");
        boolean hqDestroyed = tag.getBoolean("hq_destroyed");
        return new ClusterArmy(parentHqKey, clusterId, faction, curRx, curRz, ordinalIdx, epithetIdx, hqDestroyed);
    }
}
