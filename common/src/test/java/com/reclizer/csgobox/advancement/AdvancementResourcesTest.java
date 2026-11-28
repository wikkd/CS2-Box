package com.reclizer.csgobox.advancement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Static coverage for the advancement tree shipped in {@code common}'s
 * resources: every JSON must parse, every criterion must reference a trigger
 * the platforms actually register, parents must resolve inside the tree, and
 * every display title/description key must exist in both language files.
 *
 * <p>The runtime award path (opening a box fires {@code csgobox:opened_box})
 * needs a real {@code ServerPlayer} and stays on the L4 checklist; this test
 * catches the resource-shaped regressions (renamed/missing trigger id, broken
 * parent chain, untranslated toast) that would otherwise only surface when a
 * player opens a box.
 */
final class AdvancementResourcesTest {

    /** Trigger ids the eight platform modules register or vanilla provides. */
    private static final Set<String> ALLOWED_TRIGGERS = Set.of(
            "csgobox:mod_loaded",
            "csgobox:opened_box",
            "csgobox:terminal_deal",
            "csgobox:terminal_broke",
            "minecraft:inventory_changed");

    private static final int EXPECTED_ADVANCEMENTS = 13;

    private static Path resource(String relative) {
        Path direct = Path.of(relative);
        if (Files.exists(direct)) {
            return direct;
        }
        Path fromRoot = Path.of("common", relative);
        if (Files.exists(fromRoot)) {
            return fromRoot;
        }
        throw new AssertionError("resource not found: " + relative
                + " (cwd=" + Path.of("").toAbsolutePath() + ")");
    }

    private static Path advancementDir() {
        return resource("src/main/resources/data/csgobox/advancement");
    }

    private static Map<String, JsonObject> readAdvancements() throws IOException {
        Map<String, JsonObject> out = new HashMap<>();
        try (Stream<Path> files = Files.list(advancementDir())) {
            List<Path> jsons = files
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .toList();
            for (Path file : jsons) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - ".json".length());
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement parsed;
                try {
                    parsed = JsonParser.parseString(raw);
                } catch (RuntimeException e) {
                    fail("advancement " + name + " is not valid JSON: " + e.getMessage());
                    return out;
                }
                assertTrue(parsed.isJsonObject(), name + " root must be a JSON object");
                out.put(id, parsed.getAsJsonObject());
            }
        }
        return out;
    }

    private static JsonObject readLang(String file) throws IOException {
        Path path = resource("src/main/resources/assets/csgobox/lang/" + file);
        return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    @DisplayName("every advancement parses, uses a registered trigger, and links to an existing parent")
    void treeShapeAndTriggers() throws IOException {
        Map<String, JsonObject> all = readAdvancements();
        assertEquals(EXPECTED_ADVANCEMENTS, all.size(),
                "the shipped tree changed — update the count and the release checklist together");

        for (Map.Entry<String, JsonObject> entry : all.entrySet()) {
            String id = entry.getKey();
            JsonObject json = entry.getValue();

            assertTrue(json.has("display"), id + " must have a display block");
            JsonObject display = json.getAsJsonObject("display");
            assertNotNull(display.get("icon"), id + " must declare an icon");
            assertTrue(display.getAsJsonObject("icon").has("id"),
                    id + " icon must use the 1.21 'id' shape (legacy platform dirs are generated)");

            JsonObject criteria = json.getAsJsonObject("criteria");
            assertNotNull(criteria, id + " must declare criteria");
            assertTrue(criteria.size() > 0, id + " criteria must not be empty");
            for (Map.Entry<String, JsonElement> criterion : criteria.entrySet()) {
                String trigger = criterion.getValue().getAsJsonObject().get("trigger").getAsString();
                assertTrue(ALLOWED_TRIGGERS.contains(trigger),
                        id + "." + criterion.getKey() + " uses unknown trigger '" + trigger
                                + "' — register it on every platform or fix the JSON");
            }

            if (json.has("parent")) {
                String parent = json.get("parent").getAsString();
                if (parent.startsWith("csgobox:")) {
                    String parentId = parent.substring("csgobox:".length());
                    assertTrue(all.containsKey(parentId),
                            id + " parent '" + parent + "' has no matching advancement file");
                }
            }
        }

        JsonObject root = all.get("root");
        assertNotNull(root, "root advancement must exist");
        assertEquals("csgobox:mod_loaded",
                root.getAsJsonObject("criteria").entrySet().iterator().next()
                        .getValue().getAsJsonObject().get("trigger").getAsString(),
                "root must open the tree through the mod-loaded trigger");
        assertTrue(!root.has("parent"), "root must not have a parent");
    }

    @Test
    @DisplayName("every display title/description key exists in en_us and zh_cn")
    void translationsComplete() throws IOException {
        Map<String, JsonObject> all = readAdvancements();
        JsonObject en = readLang("en_us.json");
        JsonObject zh = readLang("zh_cn.json");

        for (Map.Entry<String, JsonObject> entry : all.entrySet()) {
            String id = entry.getKey();
            JsonObject display = entry.getValue().getAsJsonObject("display");
            for (String field : List.of("title", "description")) {
                String key = display.getAsJsonObject(field).get("translate").getAsString();
                assertTrue(en.has(key), "en_us missing " + id + " " + field + " key " + key);
                assertTrue(zh.has(key), "zh_cn missing " + id + " " + field + " key " + key);
                assertTrue(!en.get(key).getAsString().isBlank(), "en_us " + key + " is blank");
                assertTrue(!zh.get(key).getAsString().isBlank(), "zh_cn " + key + " is blank");
            }
        }
    }

    @Test
    @DisplayName("box-count and grade ladders match the documented thresholds")
    void ladderThresholds() throws IOException {
        Map<String, JsonObject> all = readAdvancements();

        Map<String, Integer> countThresholds = new HashMap<>();
        Set<Integer> gradeThresholds = new HashSet<>();
        for (Map.Entry<String, JsonObject> entry : all.entrySet()) {
            JsonObject criteria = entry.getValue().getAsJsonObject("criteria");
            for (Map.Entry<String, JsonElement> criterion : criteria.entrySet()) {
                JsonObject conditions = criterion.getValue().getAsJsonObject()
                        .getAsJsonObject("conditions");
                if (conditions == null) {
                    continue;
                }
                if (conditions.has("count")) {
                    countThresholds.put(entry.getKey(), conditions.get("count").getAsInt());
                }
                if (conditions.has("grade")) {
                    gradeThresholds.add(conditions.get("grade").getAsInt());
                }
            }
        }

        assertEquals(Set.of("collector_10", "collector_50", "collector_100", "shopper", "terminal_mogul"),
                countThresholds.keySet(), "count-gated advancements");
        assertEquals(10, countThresholds.get("collector_10"));
        assertEquals(50, countThresholds.get("collector_50"));
        assertEquals(100, countThresholds.get("collector_100"));
        assertEquals(200, countThresholds.get("shopper"));
        assertEquals(10, countThresholds.get("terminal_mogul"),
                "terminal deal ladder counts successful deals");

        assertEquals(Set.of(3, 4, 5), gradeThresholds,
                "grade milestones cover restricted/mil-spec/classified");
    }

    @Test
    @DisplayName("the recycler milestone is wired to the armory-point item")
    void recyclerMilestoneUsesArmoryPoint() throws IOException {
        JsonObject recycler = readAdvancements().get("recycler_first");
        assertNotNull(recycler, "recycler_first advancement must exist");
        JsonObject criterion = recycler.getAsJsonObject("criteria")
                .getAsJsonObject("get_armory_point");
        assertEquals("minecraft:inventory_changed", criterion.get("trigger").getAsString());
        assertEquals("csgobox:armory_point",
                criterion.getAsJsonObject("conditions")
                        .getAsJsonArray("items").get(0).getAsJsonObject()
                        .get("items").getAsString(),
                "the item predicate must reference the real armory-point item id");
    }
}