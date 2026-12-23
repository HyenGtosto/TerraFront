package com.terrafront.map;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.terrafront.region.terrain.RegionBiomeCache;
import com.terrafront.region.terrain.TerrainClassifier;
import com.terrafront.region.terrain.TerrainType;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;

public final class BiomeMapColorReloadListener extends SimpleJsonResourceReloadListener {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DIRECTORY = "biome_map_colors";
    public static final BiomeMapColorReloadListener INSTANCE = new BiomeMapColorReloadListener();

    private BiomeMapColorReloadListener() {
        super(new Gson(), DIRECTORY);
    }

    public static void register(AddReloadListenerEvent event) {
        event.addListener(INSTANCE);
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager resourceManager, ProfilerFiller profiler) {
        Map<ResourceLocation, Integer> loadedColors = new HashMap<>();
        Map<ResourceLocation, TerrainType> loadedClasses = new HashMap<>();
        files.entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                .forEach(entry -> loadFile(entry.getKey(), entry.getValue(), loadedColors, loadedClasses));
        BiomeMapColors.replace(loadedColors, loadedClasses);
        RegionBiomeCache.clearAll();
        TerrainClassifier.clearCaches();
        LOGGER.info("Loaded {} biome map colors and {} terrain classes from {}",
                loadedColors.size(), loadedClasses.size(), DIRECTORY);
    }

    private static void loadFile(
            ResourceLocation fileId,
            JsonElement element,
            Map<ResourceLocation, Integer> loadedColors,
            Map<ResourceLocation, TerrainType> loadedClasses
    ) {
        if (!element.isJsonObject()) {
            LOGGER.error("Biome map color file {} must contain a JSON object", fileId);
            return;
        }

        JsonObject root = element.getAsJsonObject();
        JsonElement colorsElement = root.get("colors");
        JsonElement classesElement = root.get("classes");
        boolean hasColors = colorsElement != null && colorsElement.isJsonObject();
        boolean hasClasses = classesElement != null && classesElement.isJsonObject();

        if (!hasColors && !hasClasses) {
            LOGGER.error("Biome map color file {} is missing a colors or classes object", fileId);
            return;
        }

        if (hasClasses) {
            loadClasses(fileId, classesElement.getAsJsonObject(), loadedColors, loadedClasses);
        }
        if (hasColors) {
            loadColorEntries(fileId, colorsElement.getAsJsonObject(), loadedColors, loadedClasses, null);
        }
    }

    private static void loadClasses(
            ResourceLocation fileId,
            JsonObject classesObj,
            Map<ResourceLocation, Integer> loadedColors,
            Map<ResourceLocation, TerrainType> loadedClasses
    ) {
        for (Map.Entry<String, JsonElement> classEntry : classesObj.entrySet()) {
            TerrainType terrainClass;
            try {
                terrainClass = TerrainType.valueOf(classEntry.getKey().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                LOGGER.error("Invalid terrain class '{}' in biome map color file {}", classEntry.getKey(), fileId);
                continue;
            }
            if (!classEntry.getValue().isJsonObject()) {
                LOGGER.error("Terrain class '{}' in {} must map to a JSON object", classEntry.getKey(), fileId);
                continue;
            }
            loadColorEntries(fileId, classEntry.getValue().getAsJsonObject(), loadedColors, loadedClasses, terrainClass);
        }
    }

    private static void loadColorEntries(
            ResourceLocation fileId,
            JsonObject entriesObj,
            Map<ResourceLocation, Integer> loadedColors,
            Map<ResourceLocation, TerrainType> loadedClasses,
            TerrainType terrainClass
    ) {
        for (Map.Entry<String, JsonElement> colorEntry : entriesObj.entrySet()) {
            ResourceLocation biomeId = ResourceLocation.tryParse(colorEntry.getKey());
            Integer color = parseColor(colorEntry.getValue());
            if (biomeId == null || color == null) {
                LOGGER.error("Invalid biome map color {} in {}", colorEntry.getKey(), fileId);
                continue;
            }
            loadedColors.put(biomeId, color);
            if (terrainClass != null) {
                loadedClasses.put(biomeId, terrainClass);
            }
        }
    }

    private static Integer parseColor(JsonElement element) {
        if (!element.isJsonPrimitive()) {
            return null;
        }

        String value = element.getAsString();
        if (!value.matches("#[0-9a-fA-F]{6}")) {
            return null;
        }

        return Integer.parseInt(value.substring(1), 16);
    }
}
