package com.terrafront.block;

import com.terrafront.Terrafront;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;

/**
 * Strategic player region upgrade building core types.
 * Each core sits on walking level (coreY) directly behind the structure's back wall or wool wall;
 * the template's y = 0 floor pad embeds 1 layer below surface (coreY - 1).
 */
public enum BuildingCoreType {
    WARHORN_TOWER(
            "warhorn_tower_core",
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "player/warhorn_tower"),
            new Vec3i(7, 17, 7),
            new Vec3i(3, 1, 0),
            1, 1,
            0.0F, 20.0F,
            "warhorn_tower"
    ),
    WATCHER_TOWER(
            "watcher_tower_core",
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "player/watcher_tower"),
            new Vec3i(9, 15, 9),
            new Vec3i(4, 1, 1),
            1, 1,
            10.0F, 10.0F,
            "watcher_tower"
    ),
    PATROL_BARRACKS(
            "patrol_barracks_core",
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "player/patrol_barracks"),
            new Vec3i(9, 6, 9),
            new Vec3i(4, 1, 0),
            3, 1,
            10.0F, 0.0F,
            "patrol_barracks"
    );

    private final String blockId;
    private final ResourceLocation templateId;
    private final Vec3i size;
    private final Vec3i coreLocalPos;
    private final int regionCap;
    private final int subRegionCap;
    private final float resistanceBonus;
    private final float stabilityBonus;
    private final String langKey;

    BuildingCoreType(
            String blockId,
            ResourceLocation templateId,
            Vec3i size,
            Vec3i coreLocalPos,
            int regionCap,
            int subRegionCap,
            float resistanceBonus,
            float stabilityBonus,
            String langKey
    ) {
        this.blockId = blockId;
        this.templateId = templateId;
        this.size = size;
        this.coreLocalPos = coreLocalPos;
        this.regionCap = regionCap;
        this.subRegionCap = subRegionCap;
        this.resistanceBonus = resistanceBonus;
        this.stabilityBonus = stabilityBonus;
        this.langKey = langKey;
    }

    public String blockId() {
        return blockId;
    }

    public ResourceLocation templateId() {
        return templateId;
    }

    public Vec3i size() {
        return size;
    }

    public Vec3i coreLocalPos() {
        return coreLocalPos;
    }

    public int regionCap() {
        return regionCap;
    }

    public int subRegionCap() {
        return subRegionCap;
    }

    public float resistanceBonus() {
        return resistanceBonus;
    }

    public float stabilityBonus() {
        return stabilityBonus;
    }

    public String langKey() {
        return langKey;
    }

    public static BuildingCoreType byOrdinal(int ordinal) {
        BuildingCoreType[] values = values();
        return values[Math.floorMod(ordinal, values.length)];
    }
}
