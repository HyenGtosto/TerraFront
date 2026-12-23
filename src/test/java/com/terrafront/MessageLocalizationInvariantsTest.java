package com.terrafront;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.terrafront.util.TerrafrontMessages;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageLocalizationInvariantsTest {

    private static final Path EN_LANG = Path.of("src/main/resources/assets/terrafront/lang/en_us.json");
    private static final Path TR_LANG = Path.of("src/main/resources/assets/terrafront/lang/tr_tr.json");
    private static final Path JAVA_SRC = Path.of("src/main/java");

    private static final Pattern FORMAT_SPEC_PATTERN = Pattern.compile("%(?:\\d+\\$)?[sd]");
    private static final Pattern DIRECT_BYPASS_PATTERN = Pattern.compile("\\.(displayClientMessage|sendSystemMessage)\\s*\\(");
    private static final Pattern CHAT_CALL_PATTERN = Pattern.compile(
            "(?:TerrafrontMessages\\.sendChat|TerrafrontMessages\\.sendChatToFactions|notifyAttackingPlayersChat)\\s*\\([^;]*?\"([a-zA-Z0-9_.]+)\"");
    private static final Pattern ACTIONBAR_CALL_PATTERN = Pattern.compile(
            "(?:TerrafrontMessages\\.sendActionBar|TerrafrontMessages\\.sendActionBarToFactions|notifyAttackingPlayersActionbar)\\s*\\([^;]*?\"([a-zA-Z0-9_.]+)\"");

    private static Map<String, String> loadLang(Path path) throws IOException {
        String content = Files.readString(path, StandardCharsets.UTF_8);
        JsonObject obj = JsonParser.parseString(content).getAsJsonObject();
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            map.put(entry.getKey(), entry.getValue().getAsString());
        }
        return map;
    }

    private static int countFormatSpecifiers(String value) {
        String scrubbed = value.replace("%%", "");
        Matcher matcher = FORMAT_SPEC_PATTERN.matcher(scrubbed);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    @Test
    void langFilesHaveStrictParityAndNoLegacyMessagePrefix() throws IOException {
        Map<String, String> en = loadLang(EN_LANG);
        Map<String, String> tr = loadLang(TR_LANG);

        assertEquals(en.keySet(), tr.keySet(), "en_us.json and tr_tr.json keys must match 1:1");
        assertEquals(List.copyOf(en.keySet()), List.copyOf(tr.keySet()), "en_us.json and tr_tr.json key ordering must match");

        for (String key : en.keySet()) {
            assertTrue(!key.startsWith("message.terrafront."), "Retired message.terrafront.* prefix found: " + key);
            if (key.startsWith(TerrafrontMessages.CHAT_PREFIX) || key.startsWith(TerrafrontMessages.ACTIONBAR_PREFIX)) {
                assertEquals(
                        countFormatSpecifiers(en.get(key)),
                        countFormatSpecifiers(tr.get(key)),
                        "Format specifier mismatch between EN and TR for key: " + key
                );
            }
        }
    }

    @Test
    void javaSourcesUseTerrafrontMessagesWithStrictPrefixRouting() throws IOException {
        Map<String, String> en = loadLang(EN_LANG);
        List<String> violations = new ArrayList<>();

        try (Stream<Path> walk = Files.walk(JAVA_SRC)) {
            List<Path> javaFiles = walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            for (Path file : javaFiles) {
                String normalizedPath = file.toString().replace('\\', '/');
                String src = Files.readString(file, StandardCharsets.UTF_8);

                if (!normalizedPath.endsWith("com/terrafront/util/TerrafrontMessages.java")) {
                    Matcher bypassMatcher = DIRECT_BYPASS_PATTERN.matcher(src);
                    while (bypassMatcher.find()) {
                        violations.add(normalizedPath + ": direct bypass ." + bypassMatcher.group(1) + "() outside TerrafrontMessages");
                    }
                }

                Matcher chatMatcher = CHAT_CALL_PATTERN.matcher(src);
                while (chatMatcher.find()) {
                    String key = chatMatcher.group(1);
                    if (!key.startsWith(TerrafrontMessages.CHAT_PREFIX)) {
                        violations.add(normalizedPath + ": chat call used non-chat key '" + key + "'");
                    } else if (!en.containsKey(key)) {
                        violations.add(normalizedPath + ": chat call key missing from en_us.json: '" + key + "'");
                    }
                }

                Matcher actionBarMatcher = ACTIONBAR_CALL_PATTERN.matcher(src);
                while (actionBarMatcher.find()) {
                    String key = actionBarMatcher.group(1);
                    if (key.equals(TerrafrontMessages.ACTIONBAR_PREFIX)) {
                        // Dynamic prefix concatenation (e.g. "actionbar.terrafront." + keyPrefix + ".overworld_only")
                        continue;
                    }
                    if (!key.startsWith(TerrafrontMessages.ACTIONBAR_PREFIX)) {
                        violations.add(normalizedPath + ": action bar call used non-actionbar key '" + key + "'");
                    } else if (!en.containsKey(key)) {
                        violations.add(normalizedPath + ": action bar call key missing from en_us.json: '" + key + "'");
                    }
                }
            }
        }

        assertTrue(violations.isEmpty(), "Localization/channel violations:\n" + String.join("\n", violations));
    }

    @Test
    void terrafrontMessagesEnforcesPrefixesAndFiltersNullIds() {
        assertThrows(IllegalArgumentException.class,
                () -> TerrafrontMessages.requireChatKey("actionbar.terrafront.scout.spotted"));
        assertThrows(IllegalArgumentException.class,
                () -> TerrafrontMessages.requireActionBarKey("chat.terrafront.mission.abandoned"));
        assertThrows(IllegalArgumentException.class,
                () -> TerrafrontMessages.sendChat(null, "actionbar.terrafront.scout.spotted"));
        assertThrows(IllegalArgumentException.class,
                () -> TerrafrontMessages.sendActionBar(null, "chat.terrafront.mission.abandoned"));

        UUID id = UUID.randomUUID();
        Set<UUID> filtered = TerrafrontMessages.collectNonNullIds(null, id, null, id);
        assertEquals(Set.of(id), filtered);
    }
}
