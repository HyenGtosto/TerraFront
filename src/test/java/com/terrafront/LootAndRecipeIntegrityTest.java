package com.terrafront;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Validates crafting recipes, loot tables, modified structure NBTs, and EN/TR localization parity
 * after converting salvaged_mortar_core / heavy_pivot_bearing to mortar_barrel / heavy_bearing.
 */
public class LootAndRecipeIntegrityTest {

    private static final Set<String> DELETED_IDS = Set.of(
            "terrafront:salvaged_mortar_core",
            "terrafront:heavy_pivot_bearing"
    );

    private static final Set<String> KNOWN_TERRAFRONT_ITEMS = Set.of(
            "terrafront:claim_core",
            "terrafront:command_terminal",
            "terrafront:map_terminal",
            "terrafront:testing_map_terminal",
            "terrafront:friendly_mortar",
            "terrafront:friendly_ballista",
            "terrafront:mortar",
            "terrafront:pillager_ballista",
            "terrafront:ammo_rack",
            "terrafront:barbed_wire",
            "terrafront:sandbags",
            "terrafront:landmine",
            "terrafront:pillager_landmine",
            "terrafront:warhorn",
            "terrafront:commander_war_desk",
            "terrafront:mortar_barrel",
            "terrafront:heavy_bearing",
            "terrafront:acoustic_horn",
            "terrafront:tactical_documents",
            "terrafront:scout_spyglass",
            "terrafront:warhorn_tower_core",
            "terrafront:watcher_tower_core",
            "terrafront:patrol_barracks_core",
            "terrafront:ballista_bolt",
            "terrafront:giant_bolt_bundle",
            "terrafront:he_artillery_shell",
            "terrafront:incendiary_artillery_shell",
            "terrafront:airburst_artillery_shell",
            "terrafront:smoke_artillery_shell",
            "terrafront:cryo_artillery_shell",
            "terrafront:pillager_javelin",
            "terrafront:combat_stim",
            "terrafront:acrobatics_stim",
            "terrafront:healing_stim"
    );

    @Test
    void allRecipesAreValidAndReferenceKnownItems() throws IOException {
        Path recipeDir = Path.of("src/main/resources/data/terrafront/recipe");
        assertTrue(Files.isDirectory(recipeDir), "Recipe directory must exist");

        int count = 0;
        try (Stream<Path> files = Files.list(recipeDir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                count++;
                String raw = Files.readString(p);
                for (String deleted : DELETED_IDS) {
                    assertFalse(raw.contains(deleted), p.getFileName() + " references deleted ID " + deleted);
                }
                JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
                assertTrue(obj.has("type"), p.getFileName() + " missing type");
                JsonObject result = obj.getAsJsonObject("result");
                assertNotNull(result, p.getFileName() + " missing result");
                String id = result.get("id").getAsString();
                assertTrue(result.get("count").getAsInt() > 0, p.getFileName() + " invalid count");
                assertTrue(KNOWN_TERRAFRONT_ITEMS.contains(id), p.getFileName() + " unknown result id " + id);

                if (obj.has("key")) {
                    for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("key").entrySet()) {
                        JsonObject kObj = e.getValue().getAsJsonObject();
                        if (kObj.has("item")) {
                            String item = kObj.get("item").getAsString();
                            if (item.startsWith("terrafront:")) {
                                assertTrue(KNOWN_TERRAFRONT_ITEMS.contains(item),
                                        p.getFileName() + " unknown ingredient id " + item);
                            }
                        }
                    }
                }
            }
        }
        assertEquals(17, count, "Expected all 17 crafting recipes");

        JsonObject cmdTerminal = JsonParser.parseString(
                Files.readString(recipeDir.resolve("command_terminal.json"))).getAsJsonObject();
        assertEquals(4, cmdTerminal.getAsJsonObject("result").get("count").getAsInt(),
                "command_terminal recipe must craft 4 blocks at once");

        String claimCoreRaw = Files.readString(recipeDir.resolve("claim_core.json"));
        assertTrue(claimCoreRaw.contains("diamond"), "claim_core recipe must require diamonds");
    }

    @Test
    void allLootTablesAreValidAndReferenceKnownItems() throws IOException {
        for (String sub : new String[]{"chests", "blocks"}) {
            Path dir = Path.of("src/main/resources/data/terrafront/loot_table", sub);
            assertTrue(Files.isDirectory(dir), "Loot table directory must exist: " + dir);
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                    String raw = Files.readString(p);
                    for (String deleted : DELETED_IDS) {
                        assertFalse(raw.contains(deleted), p.getFileName() + " references deleted ID " + deleted);
                    }
                    JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
                    assertTrue(obj.has("pools"), p.getFileName() + " missing pools");
                    for (JsonElement poolEl : obj.getAsJsonArray("pools")) {
                        JsonObject pool = poolEl.getAsJsonObject();
                        for (JsonElement entryEl : pool.getAsJsonArray("entries")) {
                            JsonObject entry = entryEl.getAsJsonObject();
                            if (entry.has("name")) {
                                String name = entry.get("name").getAsString();
                                if (name.startsWith("terrafront:")) {
                                    assertTrue(KNOWN_TERRAFRONT_ITEMS.contains(name),
                                            p.getFileName() + " unknown loot item " + name);
                                }
                            }
                        }
                    }
                }
            }
        }

        // Check forest_underground_bunker.nbt war desk trimmed to 3x2 (6 blocks)
        CompoundTag bunkerRoot = NbtIo.readCompressed(
                Path.of("src/main/resources/data/terrafront/structure/forest/forest_underground_bunker.nbt"),
                NbtAccounter.unlimitedHeap());
        ListTag bPalette = bunkerRoot.getList("palette", Tag.TAG_COMPOUND);
        ListTag bBlocks = bunkerRoot.getList("blocks", Tag.TAG_COMPOUND);
        int deskCount = 0;
        for (int i = 0; i < bBlocks.size(); i++) {
            CompoundTag st = bPalette.getCompound(bBlocks.getCompound(i).getInt("state"));
            if ("terrafront:commander_war_desk".equals(st.getString("Name"))) {
                deskCount++;
            }
        }
        assertEquals(6, deskCount, "forest_underground_bunker.nbt war desk must be trimmed to 3x2 (6 blocks)");

        // Check all 3 player region upgrade structures parse cleanly
        for (String pathStr : new String[]{
                "src/main/resources/data/terrafront/structure/player/warhorn_tower.nbt",
                "src/main/resources/data/terrafront/structure/player/watcher_tower.nbt",
                "src/main/resources/data/terrafront/structure/player/patrol_barracks.nbt"
        }) {
            CompoundTag root = NbtIo.readCompressed(Path.of(pathStr), NbtAccounter.unlimitedHeap());
            assertTrue(root.getList("blocks", Tag.TAG_COMPOUND).size() > 20, pathStr + " unexpectedly small");
        }
    }

    @Test
    void modifiedStructureNbtsParseCleanlyAndMatchNewBlocks() throws IOException {
        String[] mortarNbts = {
                "src/main/resources/data/terrafront/structure/universal/pillager_mortar_emplacement.nbt",
                "src/main/resources/data/terrafront/structure/plains/plains_trench_mortar_pit.nbt"
        };
        for (String pathStr : mortarNbts) {
            CompoundTag root = NbtIo.readCompressed(Path.of(pathStr), NbtAccounter.unlimitedHeap());
            ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
            for (int i = 0; i < palette.size(); i++) {
                String name = palette.getCompound(i).getString("Name");
                assertFalse(DELETED_IDS.contains(name), pathStr + " still contains " + name);
            }
        }

        // Check warhorn tower orientations
        CompoundTag whRoot = NbtIo.readCompressed(
                Path.of("src/main/resources/data/terrafront/structure/universal/pillager_warhorn_tower.nbt"),
                NbtAccounter.unlimitedHeap());
        ListTag whPalette = whRoot.getList("palette", Tag.TAG_COMPOUND);
        ListTag whBlocks = whRoot.getList("blocks", Tag.TAG_COMPOUND);
        Map<String, String> warhornFacings = new HashMap<>();
        for (int i = 0; i < whBlocks.size(); i++) {
            CompoundTag b = whBlocks.getCompound(i);
            CompoundTag st = whPalette.getCompound(b.getInt("state"));
            if ("terrafront:warhorn".equals(st.getString("Name"))) {
                ListTag pos = b.getList("pos", Tag.TAG_INT);
                String key = pos.getInt(0) + "," + pos.getInt(1) + "," + pos.getInt(2);
                String facing = st.getCompound("Properties").getString("facing");
                warhornFacings.put(key, facing);
            }
        }
        assertEquals(4, warhornFacings.size());
        assertEquals("west", warhornFacings.get("1,48,3"));
        assertEquals("north", warhornFacings.get("3,48,1"));
        assertEquals("south", warhornFacings.get("3,48,5"));
        assertEquals("east", warhornFacings.get("5,48,3"));

        // Check baked chest items cleared in mountain NBTs
        for (String pathStr : new String[]{
                "src/main/resources/data/terrafront/structure/mountain/mountain_lookout_post.nbt",
                "src/main/resources/data/terrafront/structure/mountain/mountain_ridge_camp.nbt"
        }) {
            CompoundTag root = NbtIo.readCompressed(Path.of(pathStr), NbtAccounter.unlimitedHeap());
            ListTag blocks = root.getList("blocks", Tag.TAG_COMPOUND);
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag b = blocks.getCompound(i);
                if (b.contains("nbt", Tag.TAG_COMPOUND)) {
                    CompoundTag nbt = b.getCompound("nbt");
                    if ("minecraft:chest".equals(nbt.getString("id"))) {
                        assertTrue(nbt.getList("Items", Tag.TAG_COMPOUND).isEmpty(),
                                pathStr + " still contains stale baked chest items");
                    }
                }
            }
        }

        // Check forest_underground_bunker.nbt war desk trimmed to 3x2 (6 blocks)
        CompoundTag bunkerRoot = NbtIo.readCompressed(
                Path.of("src/main/resources/data/terrafront/structure/forest/forest_underground_bunker.nbt"),
                NbtAccounter.unlimitedHeap());
        ListTag bPalette = bunkerRoot.getList("palette", Tag.TAG_COMPOUND);
        ListTag bBlocks = bunkerRoot.getList("blocks", Tag.TAG_COMPOUND);
        int deskCount = 0;
        for (int i = 0; i < bBlocks.size(); i++) {
            CompoundTag st = bPalette.getCompound(bBlocks.getCompound(i).getInt("state"));
            if ("terrafront:commander_war_desk".equals(st.getString("Name"))) {
                deskCount++;
            }
        }
        assertEquals(6, deskCount, "forest_underground_bunker.nbt war desk must be trimmed to 3x2 (6 blocks)");

        // Check all 3 player region upgrade structures parse cleanly
        for (String pathStr : new String[]{
                "src/main/resources/data/terrafront/structure/player/warhorn_tower.nbt",
                "src/main/resources/data/terrafront/structure/player/watcher_tower.nbt",
                "src/main/resources/data/terrafront/structure/player/patrol_barracks.nbt"
        }) {
            CompoundTag root = NbtIo.readCompressed(Path.of(pathStr), NbtAccounter.unlimitedHeap());
            assertTrue(root.getList("blocks", Tag.TAG_COMPOUND).size() > 20, pathStr + " unexpectedly small");
        }
    }

    @Test
    void localizationFilesMaintainStrictKeyParity() throws IOException {
        JsonObject en = JsonParser.parseString(
                Files.readString(Path.of("src/main/resources/assets/terrafront/lang/en_us.json"))).getAsJsonObject();
        JsonObject tr = JsonParser.parseString(
                Files.readString(Path.of("src/main/resources/assets/terrafront/lang/tr_tr.json"))).getAsJsonObject();

        assertEquals(en.keySet(), tr.keySet(), "en_us.json and tr_tr.json must have identical keys");
        assertTrue(en.has("item.terrafront.mortar_barrel"));
        assertTrue(en.has("item.terrafront.heavy_bearing"));
        assertFalse(en.has("block.terrafront.salvaged_mortar_core"));
        assertFalse(en.has("block.terrafront.heavy_pivot_bearing"));
    }
}
