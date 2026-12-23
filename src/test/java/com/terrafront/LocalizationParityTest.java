package com.terrafront;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies strict 1:1 localization key parity and non-blank values between EN and TR lang files.
 */
class LocalizationParityTest {

    private static final Path EN_PATH = Path.of("src/main/resources/assets/terrafront/lang/en_us.json");
    private static final Path TR_PATH = Path.of("src/main/resources/assets/terrafront/lang/tr_tr.json");

    @Test
    void englishAndTurkishKeysMatchStrictly() throws IOException {
        JsonObject en = readLangObject(EN_PATH);
        JsonObject tr = readLangObject(TR_PATH);

        assertFalse(en.isEmpty(), "en_us.json must not be empty");
        assertFalse(tr.isEmpty(), "tr_tr.json must not be empty");

        Set<String> missingInTr = new TreeSet<>(en.keySet());
        missingInTr.removeAll(tr.keySet());
        assertTrue(missingInTr.isEmpty(), "Keys present in en_us.json but missing in tr_tr.json: " + missingInTr);

        Set<String> extraInTr = new TreeSet<>(tr.keySet());
        extraInTr.removeAll(en.keySet());
        assertTrue(extraInTr.isEmpty(), "Keys present in tr_tr.json but missing in en_us.json: " + extraInTr);

        assertNoBlankValues("en_us.json", en);
        assertNoBlankValues("tr_tr.json", tr);
    }

    private static JsonObject readLangObject(Path path) throws IOException {
        assertTrue(Files.isRegularFile(path), "Missing language file: " + path);
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            assertTrue(parsed.isJsonObject(), path + " must parse to a JSON object");
            return parsed.getAsJsonObject();
        }
    }

    private static void assertNoBlankValues(String filename, JsonObject obj) {
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            assertTrue(entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isString(),
                    filename + " key '" + entry.getKey() + "' must map to a string");
            assertFalse(entry.getValue().getAsString().isBlank(),
                    filename + " key '" + entry.getKey() + "' must not be blank");
        }
    }
}
