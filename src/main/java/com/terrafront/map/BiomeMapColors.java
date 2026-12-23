package com.terrafront.map;

import com.terrafront.region.terrain.TerrainType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

public final class BiomeMapColors {
    public static final int DEFAULT_COLOR = 0x666666;
    private static volatile Map<ResourceLocation, Integer> colors = Map.of();
    private static volatile Map<ResourceLocation, TerrainType> terrainClasses = Map.of();
    private static final Map<Holder<Biome>, Integer> holderCache = new ConcurrentHashMap<>();

    private BiomeMapColors() {
    }

    public static int colorFor(Holder<Biome> biome) {
        if (biome == null) {
            return DEFAULT_COLOR;
        }
        return holderCache.computeIfAbsent(biome, b -> b.unwrapKey()
                .map(key -> colors.getOrDefault(key.location(), DEFAULT_COLOR))
                .orElse(DEFAULT_COLOR));
    }

    public static int colorForId(ResourceLocation id) {
        if (id == null) {
            return DEFAULT_COLOR;
        }
        return colors.getOrDefault(id, DEFAULT_COLOR);
    }

    public static TerrainType terrainClassForId(ResourceLocation id) {
        if (id == null) {
            return null;
        }
        return terrainClasses.get(id);
    }

    static void replace(Map<ResourceLocation, Integer> loadedColors, Map<ResourceLocation, TerrainType> loadedClasses) {
        colors = Map.copyOf(loadedColors);
        terrainClasses = Map.copyOf(loadedClasses);
        holderCache.clear();
    }
}
