package com.terrafront.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.terrafront.entity.ScoutBowStateMath;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ScoutBowStateMathTest {

    @Test
    void sequentialReleaseTicksAndArrowMaskTransitions() {
        assertEquals(5, ScoutBowStateMath.SEQ_SHOT_1_TICK);
        assertEquals(19, ScoutBowStateMath.SEQ_SHOT_2_TICK);
        assertEquals(33, ScoutBowStateMath.SEQ_SHOT_3_TICK);
        assertEquals(42, ScoutBowStateMath.SHOOT_SEQUENTIAL_TICKS);

        assertEquals(0b111, ScoutBowStateMath.arrowMaskAfterSequentialTick(0));
        assertEquals(0b111, ScoutBowStateMath.arrowMaskAfterSequentialTick(4));
        assertEquals(0b110, ScoutBowStateMath.arrowMaskAfterSequentialTick(5));
        assertEquals(0b110, ScoutBowStateMath.arrowMaskAfterSequentialTick(18));
        assertEquals(0b100, ScoutBowStateMath.arrowMaskAfterSequentialTick(19));
        assertEquals(0b100, ScoutBowStateMath.arrowMaskAfterSequentialTick(32));
        assertEquals(0b000, ScoutBowStateMath.arrowMaskAfterSequentialTick(33));
        assertEquals(0b000, ScoutBowStateMath.arrowMaskAfterSequentialTick(42));
    }

    @Test
    void volleySpreadAndPitchRotation() {
        assertEquals(10, ScoutBowStateMath.VOLLEY_SHOT_TICK);
        assertEquals(20, ScoutBowStateMath.SHOOT_VOLLEY_TICKS);
        assertEquals(0.75F, ScoutBowStateMath.SEQUENTIAL_CHANCE, 1.0E-6F);
        assertArrayEquals(new float[]{4.0F, 0.0F, -4.0F}, ScoutBowStateMath.SCOUT_VOLLEY_PITCH_OFFSETS_DEG, 1.0E-6F);
        assertArrayEquals(new float[]{3.5F, 0.0F, -3.5F}, ScoutBowStateMath.SPOTTER_VOLLEY_PITCH_OFFSETS_DEG, 1.0E-6F);

        Vec3 forward = new Vec3(0.0D, 0.0D, -1.0D);
        Vec3 up = ScoutBowStateMath.rotateDirectionPitch(forward, 4.0F);
        Vec3 mid = ScoutBowStateMath.rotateDirectionPitch(forward, 0.0F);
        Vec3 down = ScoutBowStateMath.rotateDirectionPitch(forward, -4.0F);

        assertTrue(up.y > mid.y && mid.y > down.y);
        assertEquals(0.0D, mid.y, 1.0E-6D);
        assertEquals(Math.sin(Math.toRadians(4.0D)), up.y, 1.0E-6D);
        assertEquals(Math.sin(Math.toRadians(-4.0D)), down.y, 1.0E-6D);
    }

    @Test
    void meleeAndBowHysteresisThresholds() {
        assertFalse(ScoutBowStateMath.shouldPreferBow(3.0D, true));
        assertFalse(ScoutBowStateMath.shouldPreferBow(5.0D, true));
        assertFalse(ScoutBowStateMath.shouldPreferBow(5.0D, false));

        // Deadband (5.0m, 8.0m) keeps current weapon
        assertTrue(ScoutBowStateMath.shouldPreferBow(6.5D, true));
        assertFalse(ScoutBowStateMath.shouldPreferBow(6.5D, false));

        assertTrue(ScoutBowStateMath.shouldPreferBow(8.0D, false));
        assertTrue(ScoutBowStateMath.shouldPreferBow(18.0D, false));
    }

    @Test
    void geoAndAnimationAssetsMatchBowContract() throws IOException {
        for (String name : new String[]{"pillager_scout", "villager_spotter"}) {
            Path geoPath = Path.of("src/main/resources/assets/terrafront/geo/entity", name + ".geo.json");
            JsonObject geo = JsonParser.parseString(Files.readString(geoPath)).getAsJsonObject();
            JsonArray bones = geo.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones");
            Map<String, String> parentByBone = new HashMap<>();
            for (JsonElement el : bones) {
                JsonObject b = el.getAsJsonObject();
                parentByBone.put(b.get("name").getAsString(), b.has("parent") ? b.get("parent").getAsString() : null);
            }
            for (String required : Set.of("bow_body", "bow", "quiver", "arrow_1", "arrow_2", "arrow_3", "horn", "spyglass_held")) {
                assertTrue(parentByBone.containsKey(required), name + " missing bone " + required);
            }
            assertEquals("left_forearm", parentByBone.get("bow"), name + " bow must be parented to left_forearm");

            Path animPath = Path.of("src/main/resources/assets/terrafront/animations/entity", name + ".animation.json");
            JsonObject anims = JsonParser.parseString(Files.readString(animPath)).getAsJsonObject().getAsJsonObject("animations");
            assertTrue(anims.has("holding_bow"));
            assertTrue(anims.getAsJsonObject("holding_bow").get("loop").getAsBoolean(), name + " holding_bow must loop");

            for (Map.Entry<String, Double> e : Map.of(
                    "pick_up_bow", 0.65D,
                    "put_back_bow", 0.65D,
                    "pick_arrows", 0.55D,
                    "shoot_sequential", 2.1D,
                    "shoot_volley", 1.0D
            ).entrySet()) {
                assertTrue(anims.has(e.getKey()), name + " missing anim " + e.getKey());
                JsonObject clip = anims.getAsJsonObject(e.getKey());
                assertFalse(clip.has("loop") && clip.get("loop").getAsBoolean(), name + " " + e.getKey() + " must be PLAY_ONCE");
                assertEquals(e.getValue(), clip.get("animation_length").getAsDouble(), 1.0E-4D);
            }
        }
    }
}
