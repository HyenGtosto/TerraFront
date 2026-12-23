package com.terrafront.claim;

import net.minecraft.nbt.CompoundTag;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Category-capped player-faction claim activity ledger for a single region.
 * Strictly capped at {@link #ACTIVITY_THRESHOLD} (100.0F) total with independent
 * category caps so no single activity type can claim a region alone.
 */
public final class ClaimActivityBreakdown {
    public static final float ACTIVITY_THRESHOLD = 100.0F;

    public static final float PRESENCE_CAP = 50.0F;
    public static final float BUILD_CAP = 35.0F;
    public static final float UTILITY_CAP = 30.0F;
    public static final float COMBAT_CAP = 25.0F;

    public static final float PRESENCE_POINTS_PER_SAMPLE = 0.5F;
    public static final float BUILD_POINTS_PER_BLOCK = 0.10F;
    public static final float BUILD_RATE_CAP_PER_MINUTE = 6.0F;
    public static final float COMBAT_POINTS_PER_KILL = 1.0F;

    public static final String KEY_BED = "bed";
    public static final String KEY_CRAFTING_TABLE = "crafting_table";
    public static final String KEY_FURNACE = "furnace";
    public static final String KEY_STORAGE = "storage";
    public static final String PREFIX_ADVANCED = "adv:";
    public static final String PREFIX_BLOCK_ENTITY = "be:";

    public static final float BED_POINTS = 8.0F;
    public static final int BED_MAX = 1;
    public static final float CRAFTING_POINTS = 3.0F;
    public static final int CRAFTING_MAX = 1;
    public static final float FURNACE_POINTS = 3.0F;
    public static final int FURNACE_MAX = 2;
    public static final float STORAGE_POINTS = 1.5F;
    public static final int STORAGE_MAX = 4;
    public static final float ADVANCED_POINTS_PER_TYPE = 3.0F;
    public static final float ADVANCED_CATEGORY_CAP = 9.0F;
    public static final float BLOCK_ENTITY_POINTS_PER_TYPE = 4.0F;

    private float presencePoints;
    private float buildPoints;
    private float combatPoints;
    private float utilityPointsCache;
    private boolean forceCompleted;
    private final Map<String, Integer> utilityCounts = new HashMap<>();

    public ClaimActivityBreakdown() {
    }

    public static ClaimActivityBreakdown empty() {
        return new ClaimActivityBreakdown();
    }

    public static ClaimActivityBreakdown completed() {
        ClaimActivityBreakdown b = new ClaimActivityBreakdown();
        b.forceCompleted = true;
        return b;
    }

    public static ClaimActivityBreakdown fromScalar(float total) {
        float clamped = Math.clamp(total, 0.0F, ACTIVITY_THRESHOLD);
        if (clamped >= ACTIVITY_THRESHOLD) {
            return completed();
        }
        ClaimActivityBreakdown b = new ClaimActivityBreakdown();
        float remaining = clamped;
        float p = Math.min(PRESENCE_CAP, remaining);
        b.presencePoints = p;
        remaining -= p;
        float build = Math.min(BUILD_CAP, remaining);
        b.buildPoints = build;
        remaining -= build;
        if (remaining > 0.0F) {
            b.combatPoints = Math.min(COMBAT_CAP, remaining);
        }
        return b;
    }

    public ClaimActivityBreakdown copy() {
        ClaimActivityBreakdown c = new ClaimActivityBreakdown();
        c.presencePoints = this.presencePoints;
        c.buildPoints = this.buildPoints;
        c.combatPoints = this.combatPoints;
        c.utilityPointsCache = this.utilityPointsCache;
        c.forceCompleted = this.forceCompleted;
        c.utilityCounts.putAll(this.utilityCounts);
        return c;
    }

    public float presencePoints() {
        return presencePoints;
    }

    public float buildPoints() {
        return buildPoints;
    }

    public float utilityPoints() {
        return utilityPointsCache;
    }

    public float combatPoints() {
        return combatPoints;
    }

    public boolean isForceCompleted() {
        return forceCompleted;
    }

    public Map<String, Integer> utilityCounts() {
        return Collections.unmodifiableMap(utilityCounts);
    }

    public float totalActivity() {
        if (forceCompleted) {
            return ACTIVITY_THRESHOLD;
        }
        return Math.min(ACTIVITY_THRESHOLD, presencePoints + buildPoints + utilityPointsCache + combatPoints);
    }

    public boolean isThresholdMet() {
        return totalActivity() >= ACTIVITY_THRESHOLD - 1.0e-4F;
    }

    /**
     * Adds presence points capped at {@link #PRESENCE_CAP}. Returns actual delta applied.
     */
    public float addPresence(float amount) {
        if (amount <= 0.0F || forceCompleted) {
            return 0.0F;
        }
        float before = presencePoints;
        presencePoints = Math.clamp(presencePoints + amount, 0.0F, PRESENCE_CAP);
        return presencePoints - before;
    }

    /**
     * Adds construction points capped at {@link #BUILD_CAP}. Returns actual delta applied.
     */
    public float addBuild(float amount) {
        if (amount <= 0.0F || forceCompleted) {
            return 0.0F;
        }
        float before = buildPoints;
        buildPoints = Math.clamp(buildPoints + amount, 0.0F, BUILD_CAP);
        return buildPoints - before;
    }

    /**
     * Deducts construction points (clamped to >= 0) when a recently placed block is broken.
     */
    public float deductBuild(float amount) {
        if (amount <= 0.0F || forceCompleted) {
            return 0.0F;
        }
        float before = buildPoints;
        buildPoints = Math.max(0.0F, buildPoints - amount);
        return before - buildPoints;
    }

    /**
     * Adds combat clearing points capped at {@link #COMBAT_CAP}. Returns actual delta applied.
     */
    public float addCombat(float amount) {
        if (amount <= 0.0F || forceCompleted) {
            return 0.0F;
        }
        float before = combatPoints;
        combatPoints = Math.clamp(combatPoints + amount, 0.0F, COMBAT_CAP);
        return combatPoints - before;
    }

    /**
     * Credits a placed utility station if its per-type count and category caps allow.
     * Returns true only when credit was actually granted so callers only track refundable placements.
     */
    public boolean addUtility(String utilityKey) {
        if (utilityKey == null || utilityKey.isEmpty() || forceCompleted) {
            return false;
        }
        int maxForKey = maxCountForUtilityKey(utilityKey);
        int current = utilityCounts.getOrDefault(utilityKey, 0);
        if (current >= maxForKey) {
            return false;
        }
        float beforeUtility = utilityPointsCache;
        utilityCounts.put(utilityKey, current + 1);
        recomputeUtilityPoints();
        if (utilityPointsCache <= beforeUtility + 1.0e-5F) {
            if (current == 0) {
                utilityCounts.remove(utilityKey);
            } else {
                utilityCounts.put(utilityKey, current);
            }
            utilityPointsCache = beforeUtility;
            return false;
        }
        return true;
    }

    /**
     * Reverts a previously credited utility station placement.
     */
    public boolean deductUtility(String utilityKey) {
        if (utilityKey == null || utilityKey.isEmpty() || forceCompleted) {
            return false;
        }
        int current = utilityCounts.getOrDefault(utilityKey, 0);
        if (current <= 0) {
            return false;
        }
        if (current == 1) {
            utilityCounts.remove(utilityKey);
        } else {
            utilityCounts.put(utilityKey, current - 1);
        }
        recomputeUtilityPoints();
        return true;
    }

    public static int maxCountForUtilityKey(String utilityKey) {
        if (KEY_BED.equals(utilityKey)) return BED_MAX;
        if (KEY_CRAFTING_TABLE.equals(utilityKey)) return CRAFTING_MAX;
        if (KEY_FURNACE.equals(utilityKey)) return FURNACE_MAX;
        if (KEY_STORAGE.equals(utilityKey)) return STORAGE_MAX;
        return 1; // adv:* and be:* are 1 per unique block ID
    }

    private void recomputeUtilityPoints() {
        float base = 0.0F;
        float advanced = 0.0F;
        float blockEntities = 0.0F;

        for (Map.Entry<String, Integer> entry : utilityCounts.entrySet()) {
            String key = entry.getKey();
            int count = Math.max(0, Math.min(entry.getValue(), maxCountForUtilityKey(key)));
            if (count == 0) continue;
            if (KEY_BED.equals(key)) {
                base += count * BED_POINTS;
            } else if (KEY_CRAFTING_TABLE.equals(key)) {
                base += count * CRAFTING_POINTS;
            } else if (KEY_FURNACE.equals(key)) {
                base += count * FURNACE_POINTS;
            } else if (KEY_STORAGE.equals(key)) {
                base += count * STORAGE_POINTS;
            } else if (key.startsWith(PREFIX_ADVANCED)) {
                advanced += count * ADVANCED_POINTS_PER_TYPE;
            } else if (key.startsWith(PREFIX_BLOCK_ENTITY)) {
                blockEntities += count * BLOCK_ENTITY_POINTS_PER_TYPE;
            }
        }

        float cappedAdvanced = Math.min(ADVANCED_CATEGORY_CAP, advanced);
        utilityPointsCache = Math.min(UTILITY_CAP, base + cappedAdvanced + blockEntities);
    }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("presence", presencePoints);
        tag.putFloat("build", buildPoints);
        tag.putFloat("combat", combatPoints);
        tag.putBoolean("completed", forceCompleted);
        if (!utilityCounts.isEmpty()) {
            CompoundTag utilTag = new CompoundTag();
            for (Map.Entry<String, Integer> entry : utilityCounts.entrySet()) {
                if (entry.getValue() > 0) {
                    utilTag.putInt(entry.getKey(), entry.getValue());
                }
            }
            tag.put("utility", utilTag);
        }
        return tag;
    }

    public static ClaimActivityBreakdown fromNbt(CompoundTag tag) {
        ClaimActivityBreakdown b = new ClaimActivityBreakdown();
        if (tag == null) {
            return b;
        }
        b.presencePoints = Math.clamp(tag.getFloat("presence"), 0.0F, PRESENCE_CAP);
        b.buildPoints = Math.clamp(tag.getFloat("build"), 0.0F, BUILD_CAP);
        b.combatPoints = Math.clamp(tag.getFloat("combat"), 0.0F, COMBAT_CAP);
        b.forceCompleted = tag.getBoolean("completed");
        if (tag.contains("utility", CompoundTag.TAG_COMPOUND)) {
            CompoundTag utilTag = tag.getCompound("utility");
            for (String key : utilTag.getAllKeys()) {
                int count = Math.clamp(utilTag.getInt(key), 0, maxCountForUtilityKey(key));
                if (count > 0) {
                    b.utilityCounts.put(key, count);
                }
            }
            b.recomputeUtilityPoints();
        }
        return b;
    }
}
