package com.reclizer.csgobox.box;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link RemoteConfigStore}: the configs a server hands out
 * on login land in the player's {@code config/csbox/} tagged with that
 * server's scope, and nothing the player wrote themselves is ever replaced.
 */
final class RemoteConfigStoreTest {

    private static final Logger LOG = LoggerFactory.getLogger("csgobox-test");
    private static final String KEY = "skyblock-1";
    private static final String PRICES = PriceTable.FILE_NAME;
    private static final String LEDGER = RemoteConfigStore.LEDGER_FILE;

    private static final String ONLY_KEY = "{\"only\": [\"" + KEY + "\"]}";

    private static final String BOX_A = """
            {
              "name": "A",
              "scope": {"except": ["nowhere"]},
              "grades": [{"id": "a", "items": [{"id": "minecraft:stone"}]}]
            }
            """;
    private static final String BOX_A_CHANGED = BOX_A.replace("\"A\"", "\"A2\"");

    private static final String SERVER_PRICES = """
            {
              "minecraft:diamond": 100,
              "minecraft:arrow": [200, 400],
              "minecraft:gold_ingot": [60, {"price": 120, "scope": {"only": ["other-server"]}}],
              "minecraft:emerald": {"price": 5}
            }
            """;

    /** Root of the per-test sandbox; {@link #dir} may point below it. */
    @TempDir
    Path tmp;

    private Path dir;

    @org.junit.jupiter.api.BeforeEach
    void sandbox() {
        dir = tmp;
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private RemoteConfigStore.Result apply(String key, Map<String, String> boxes, String prices) {
        return RemoteConfigStore.apply(dir, key, boxes, prices);
    }

    private static Map<String, String> boxes(String... namesAndTexts) {
        Map<String, String> boxes = new LinkedHashMap<>();
        for (int i = 0; i < namesAndTexts.length; i += 2) {
            boxes.put(namesAndTexts[i], namesAndTexts[i + 1]);
        }
        return boxes;
    }

    private RemoteConfigStore.Result pullBoxes(String key, String... namesAndTexts) {
        return apply(key, boxes(namesAndTexts), null);
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject parse(Path file) {
        return JsonParser.parseString(read(file)).getAsJsonObject();
    }

    private String read(String name) {
        return read(dir.resolve(name));
    }

    private JsonObject json(String name) {
        return parse(dir.resolve(name));
    }

    private boolean exists(String name) {
        return Files.exists(dir.resolve(name));
    }

    private static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonElement tagged(int price) {
        JsonObject out = new JsonObject();
        out.addProperty("price", price);
        out.add("scope", JsonParser.parseString(ONLY_KEY));
        return out;
    }

    private static JsonElement taggedRange(int min, int max) {
        JsonObject out = new JsonObject();
        JsonArray range = new JsonArray();
        range.add(min);
        range.add(max);
        out.add("price", range);
        out.add("scope", JsonParser.parseString(ONLY_KEY));
        return out;
    }

    /** Names listed for {@code key} under {@code field} of the ledger. */
    private List<String> ledger(String key, String field) {
        List<String> names = new ArrayList<>();
        if (!exists(LEDGER)) {
            return names;
        }
        JsonObject all = json(LEDGER);
        if (!all.has(key)) {
            return names;
        }
        JsonArray arr = all.getAsJsonObject(key).getAsJsonArray(field);
        arr.forEach(e -> names.add(e.getAsString()));
        return names;
    }

    private static List<String> names(Path dir) {
        try (Stream<Path> listed = Files.list(dir)) {
            return listed.map(p -> p.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RemoteConfigStore.Pull accept(RemoteConfigStore.Receiver receiver, int stream,
                                                 String key, int kind, String name,
                                                 int index, int count, String body) {
        return receiver.accept(stream, key, kind, name, index, count, body);
    }

    // ------------------------------------------------------------------
    // boxes
    // ------------------------------------------------------------------

    @Test
    @DisplayName("a pulled box is stored with the server's scope, whatever its own said")
    void pullsNewBoxScopedToTheServer() {
        RemoteConfigStore.Result r = pullBoxes(KEY, "a.json", BOX_A);
        assertEquals(1, r.boxesWritten());
        assertEquals(0, r.boxesRefreshed());
        assertEquals(0, r.boxesSkipped());
        assertTrue(r.wroteAnything());
        assertEquals(1, r.boxes());

        JsonObject stored = json("a.json");
        assertEquals(JsonParser.parseString(ONLY_KEY), stored.get("scope"),
                "the server's key replaces the box's own scope");
        assertEquals("A", stored.get("name").getAsString());
        assertEquals("minecraft:stone", stored.getAsJsonArray("grades").get(0).getAsJsonObject()
                .getAsJsonArray("items").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(List.of("a.json"), ledger(KEY, "boxes"));
        assertEquals(List.of(LEDGER, "a.json"), names(dir));
    }

    @Test
    @DisplayName("pulling the same content again writes nothing")
    void unchangedContentIsNotRewritten() {
        pullBoxes(KEY, "a.json", BOX_A);
        String before = read("a.json");
        String ledgerBefore = read(LEDGER);

        RemoteConfigStore.Result again = pullBoxes(KEY, "a.json", BOX_A);

        assertEquals(RemoteConfigStore.Result.NONE, again);
        assertFalse(again.wroteAnything());
        assertEquals(before, read("a.json"));
        assertEquals(ledgerBefore, read(LEDGER), "the ledger is not rewritten either");
    }

    @Test
    @DisplayName("a pulled copy follows the server when its content changes")
    void changedContentRefreshesThePulledCopy() {
        pullBoxes(KEY, "a.json", BOX_A);
        RemoteConfigStore.Result r = pullBoxes(KEY, "a.json", BOX_A_CHANGED);
        assertEquals(0, r.boxesWritten());
        assertEquals(1, r.boxesRefreshed());
        assertEquals("A2", json("a.json").get("name").getAsString());
        assertEquals(JsonParser.parseString(ONLY_KEY), json("a.json").get("scope"));
    }

    @Test
    @DisplayName("a box file of the player's own is never replaced")
    void playersOwnFileIsNeverOverwritten() {
        write(dir.resolve("a.json"), "{\"name\": \"mine\"}");

        RemoteConfigStore.Result r = pullBoxes(KEY, "a.json", BOX_A);

        assertEquals(1, r.boxesSkipped());
        assertEquals(0, r.boxes());
        assertFalse(r.wroteAnything());
        assertEquals("{\"name\": \"mine\"}", read("a.json"));
        assertEquals(List.of("a.json"), names(dir), "nothing else was written, not even a ledger");
    }

    @Test
    @DisplayName("a hand-written only-rule is not mistaken for a pulled copy")
    void handWrittenOnlyRuleIsNotAPulledCopy() {
        // A server author's local copy of their own box: already scoped to
        // that server, so it looks exactly like what a pull would write.
        String own = BOX_A.replace("{\"except\": [\"nowhere\"]}", ONLY_KEY);
        write(dir.resolve("a.json"), own);

        RemoteConfigStore.Result r = pullBoxes(KEY, "a.json", BOX_A_CHANGED);

        assertEquals(1, r.boxesSkipped());
        assertEquals(own, read("a.json"), "must not be touched");
        assertTrue(ledger(KEY, "boxes").isEmpty());
    }

    @Test
    @DisplayName("a pulled copy the player made their own is left alone from then on")
    void playerRewrotePulledCopyScope() {
        pullBoxes(KEY, "a.json", BOX_A);
        String taken = BOX_A.replace("{\"except\": [\"nowhere\"]}", "{\"only\": [\"my-save\"]}")
                .replace("\"A\"", "\"mine now\"");
        write(dir.resolve("a.json"), taken);

        RemoteConfigStore.Result r = pullBoxes(KEY, "a.json", BOX_A_CHANGED);

        assertEquals(1, r.boxesSkipped());
        assertEquals(taken, read("a.json"));
        assertEquals(List.of(), ledger(KEY, "boxes"), "no longer ours");
    }

    @Test
    @DisplayName("file names that are not plain box ids are skipped — nothing is written anywhere")
    void unsafeFileNamesAreSkipped() {
        Map<String, String> unsafe = boxes(
                "_server.json", "{\"name\": \"x\"}",
                "_prices.json", "{\"name\": \"x\"}",
                "_pulled.json", "{\"name\": \"x\"}",
                "../evil.json", "{\"name\": \"x\"}",
                "a/b.json", "{\"name\": \"x\"}",
                "a\\b.json", "{\"name\": \"x\"}",
                "..json", "{\"name\": \"x\"}",
                ".json", "{\"name\": \"x\"}",
                "A.json", "{\"name\": \"x\"}",
                "my box.json", "{\"name\": \"x\"}",
                "a.json ", "{\"name\": \"x\"}",
                "k".repeat(RemoteConfigStore.MAX_NAME_LENGTH) + ".json", "{\"name\": \"x\"}");
        write(dir.resolve("keep.json"), "{\"name\": \"keep\"}");

        RemoteConfigStore.Result r = apply(KEY, unsafe, null);

        assertEquals(unsafe.size(), r.boxesSkipped());
        assertEquals(0, r.boxes());
        assertFalse(r.wroteAnything());
        assertEquals(List.of("keep.json"), names(dir), "the directory is exactly as it was");
        assertFalse(Files.exists(tmp.resolve("evil.json")), "no escape into the parent");
    }

    @Test
    @DisplayName("a box file name exactly at the length limit is accepted")
    void nameAtTheLimitIsAccepted() {
        String longest = "k".repeat(RemoteConfigStore.MAX_NAME_LENGTH - ".json".length()) + ".json";
        assertEquals(RemoteConfigStore.MAX_NAME_LENGTH, longest.length());
        assertEquals(1, pullBoxes(KEY, longest, BOX_A).boxesWritten());
        assertTrue(exists(longest));
    }

    @Test
    @DisplayName("content that is not a JSON object is skipped")
    void nonObjectContentIsSkipped() {
        RemoteConfigStore.Result r = pullBoxes(KEY,
                "a.json", "[1, 2]",
                "b.json", "{broken",
                "c.json", "null",
                "d.json", "\"text\"",
                "e.json", "");
        assertEquals(5, r.boxesSkipped());
        assertEquals(0, r.boxes());
        assertEquals(List.of(), names(dir));
    }

    @Test
    @DisplayName("without a usable server key nothing is stored")
    void noKeyStoresNothing() {
        Map<String, String> boxes = boxes("a.json", BOX_A);
        assertEquals(RemoteConfigStore.Result.NONE, apply("   ", boxes, SERVER_PRICES));
        assertEquals(RemoteConfigStore.Result.NONE, apply(null, boxes, SERVER_PRICES));
        assertEquals(RemoteConfigStore.Result.NONE,
                apply("k".repeat(ScopeRule.MAX_KEY_LENGTH + 1), boxes, SERVER_PRICES));
        assertEquals(List.of(), names(dir));

        // The key is trimmed: a padded one works.
        assertEquals(1, apply("  " + KEY + "  ", boxes, null).boxesWritten());
    }

    @Test
    @DisplayName("two servers with a same-named box: the first copy stays")
    void twoServersSameFileName() {
        pullBoxes("server-a", "a.json", BOX_A);
        RemoteConfigStore.Result r = pullBoxes("server-b", "a.json", BOX_A_CHANGED);

        assertEquals(1, r.boxesSkipped());
        assertEquals("A", json("a.json").get("name").getAsString());
        assertEquals(List.of("a.json"), ledger("server-a", "boxes"));
        assertTrue(ledger("server-b", "boxes").isEmpty());
    }

    @Test
    @DisplayName("a missing config directory is created")
    void createsTheDirectory() {
        dir = tmp.resolve("config").resolve("csbox");
        assertEquals(1, pullBoxes(KEY, "a.json", BOX_A).boxesWritten());
        assertTrue(Files.isDirectory(dir));
    }

    // ------------------------------------------------------------------
    // prices
    // ------------------------------------------------------------------

    @Test
    @DisplayName("pulled prices are stored with every tier limited to the server")
    void pricesAreStoredScopedToTheServer() {
        RemoteConfigStore.Result r = apply(KEY, Map.of(), SERVER_PRICES);
        assertEquals(4, r.pricesAdded());
        assertEquals(0, r.pricesSkipped());
        assertTrue(r.wroteAnything());

        JsonObject table = json(PRICES);
        assertEquals(4, table.size());
        assertEquals(tagged(100), table.get("minecraft:diamond"));
        assertEquals(taggedRange(200, 400), table.get("minecraft:arrow"));
        assertEquals(tagged(5), table.get("minecraft:emerald"));
        // A tier list: every tier tagged, the server's own scope overwritten.
        JsonArray gold = table.getAsJsonArray("minecraft:gold_ingot");
        assertEquals(2, gold.size());
        assertEquals(tagged(60), gold.get(0));
        assertEquals(tagged(120), gold.get(1));
        assertEquals(
                List.of("minecraft:diamond", "minecraft:arrow", "minecraft:gold_ingot", "minecraft:emerald"),
                ledger(KEY, "prices"));

        // The stored table is well-formed, and inert off the server it came from.
        List<String> issues = new ArrayList<>();
        Map<String, List<PriceTable.Entry>> tiers = PriceTable.parseEntries(table, issues);
        assertTrue(issues.isEmpty(), issues.toString());
        PriceTable there = PriceTable.resolve(tiers, Set.of(KEY));
        assertEquals(new PriceRange(100, 100), there.lookupRange("minecraft:diamond"));
        assertEquals(new PriceRange(200, 400), there.lookupRange("minecraft:arrow"));
        assertEquals(new PriceRange(60, 60), there.lookupRange("minecraft:gold_ingot"));
        assertEquals(new PriceRange(5, 5), there.lookupRange("minecraft:emerald"));
        PriceTable home = PriceTable.resolve(tiers, Set.of("my-save", "world"));
        assertTrue(home.isEmpty(), "pulled prices must not apply on the player's own save");
    }

    @Test
    @DisplayName("the player's own price table is kept byte for byte; new prices are appended")
    void playersOwnPriceTableIsAppendedToByteForByte() {
        String[][] layouts = {
                // {file text, the part of it that must be the unchanged prefix}
                {"{\n\t\"minecraft:diamond\": 999,\n\t\"minecraft:arrow\": [1,\t2]\n}",
                        "{\n\t\"minecraft:diamond\": 999,\n\t\"minecraft:arrow\": [1,\t2]"},
                {"{\n  \"minecraft:diamond\": 999 // mine\n}\n",
                        "{\n  \"minecraft:diamond\": 999"},
                {"{\"minecraft:diamond\": 999 /* kept */ }",
                        "{\"minecraft:diamond\": 999"},
                {"{ \"minecraft:diamond\": {\"price\": 999} # shell comment\n}\n",
                        "{ \"minecraft:diamond\": {\"price\": 999}"},
                {"{}",
                        "{"},
        };
        for (int i = 0; i < layouts.length; i++) {
            String[] layout = layouts[i];
            String why = "layout " + i + " <" + layout[0] + ">";
            dir = tmp.resolve("layout" + i);
            write(dir.resolve(PRICES), layout[0]);

            // diamond is the player's own price wherever the table has one;
            // on an empty table both server prices are new.
            boolean ownDiamond = layout[0].contains("\"minecraft:diamond\"");
            RemoteConfigStore.Result r = apply(KEY, Map.of(),
                    "{\"minecraft:diamond\": 100, \"minecraft:emerald\": 5}");

            assertEquals(ownDiamond ? 1 : 2, r.pricesAdded(), why);
            assertEquals(ownDiamond ? 1 : 0, r.pricesSkipped(), why);
            String after = read(PRICES);
            assertTrue(after.startsWith(layout[1]), why + " -> " + after);
            JsonObject original = JsonParser.parseString(layout[0]).getAsJsonObject();
            JsonObject table = parse(dir.resolve(PRICES));
            if (ownDiamond) {
                assertEquals(original.get("minecraft:diamond"), table.get("minecraft:diamond"), why);
            } else {
                assertEquals(tagged(100), table.get("minecraft:diamond"), why + ": new, so tagged");
            }
            assertEquals(tagged(5), table.get("minecraft:emerald"), why);
            assertEquals(original.size() + r.pricesAdded(), table.size(), why);
            assertEquals(ownDiamond ? List.of("minecraft:emerald")
                    : List.of("minecraft:diamond", "minecraft:emerald"), ledger(KEY, "prices"), why);
        }
    }

    @Test
    @DisplayName("a pulled price follows the server when it changes")
    void pulledPriceRefreshes() {
        apply(KEY, Map.of(), "{\"minecraft:diamond\": 100}");
        RemoteConfigStore.Result r = apply(KEY, Map.of(), "{\"minecraft:diamond\": 150}");

        assertEquals(1, r.pricesRefreshed());
        assertEquals(0, r.pricesAdded());
        assertEquals(tagged(150), json(PRICES).get("minecraft:diamond"));
        assertEquals(List.of("minecraft:diamond"), ledger(KEY, "prices"));
    }

    @Test
    @DisplayName("an unchanged pulled price is not rewritten")
    void unchangedPulledPriceIsNotRewritten() {
        apply(KEY, Map.of(), "{\"minecraft:diamond\": 100}");
        String before = read(PRICES);
        RemoteConfigStore.Result r = apply(KEY, Map.of(), "{\"minecraft:diamond\": 100}");
        assertEquals(RemoteConfigStore.Result.NONE, r);
        assertEquals(before, read(PRICES));
    }

    @Test
    @DisplayName("a pulled price the player rewrote is theirs from then on")
    void playerRewrotePulledPrice() {
        apply(KEY, Map.of(), "{\"minecraft:diamond\": 100}");
        JsonObject edited = parse(dir.resolve(PRICES));
        edited.addProperty("minecraft:diamond", 7);
        write(dir.resolve(PRICES), new GsonBuilder().setPrettyPrinting().create().toJson(edited));

        RemoteConfigStore.Result r = apply(KEY, Map.of(), "{\"minecraft:diamond\": 150}");

        assertEquals(1, r.pricesSkipped());
        assertEquals(0, r.prices());
        assertEquals(new JsonPrimitive(7), json(PRICES).get("minecraft:diamond"));
        assertEquals(List.of(), ledger(KEY, "prices"));
    }

    @Test
    @DisplayName("a local price table that does not parse is left exactly as it is")
    void brokenLocalTableIsUntouched() {
        write(dir.resolve(PRICES), "{not json");
        RemoteConfigStore.Result r = apply(KEY, Map.of(), SERVER_PRICES);
        assertEquals(4, r.pricesSkipped());
        assertEquals(0, r.prices());
        assertEquals("{not json", read(PRICES));

        write(dir.resolve(PRICES), "[1, 2]");
        r = apply(KEY, Map.of(), SERVER_PRICES);
        assertEquals(4, r.pricesSkipped());
        assertEquals("[1, 2]", read(PRICES));
        assertEquals(List.of(PRICES), names(dir), "no ledger either");
    }

    @Test
    @DisplayName("server prices that its own loader would reject are skipped")
    void malformedServerPricesAreSkipped() {
        String malformed = "{\"minecraft:x\": \"free\","
                + "\"bad key\": 5,"
                + "\"minecraft:y\": {\"price\": -1},"
                + "\"minecraft:z\": [],"
                + "\"minecraft:w\": {\"price\": 1, \"scope\": {\"only\": []}},"
                + "\"minecraft:v\": [1, 2, 3],"
                + "\"minecraft:u\": {\"price\": 1, \"extra\": true}}";
        RemoteConfigStore.Result r = apply(KEY, Map.of(), malformed);
        assertEquals(7, r.pricesSkipped());
        assertEquals(0, r.prices());
        assertEquals(List.of(), names(dir), "nothing to add, so no file");
    }

    @Test
    @DisplayName("a server price table that is not a JSON object is refused as a whole")
    void nonObjectServerPricesRefused() {
        assertEquals(1, apply(KEY, Map.of(), "{broken").pricesSkipped());
        assertEquals(1, apply(KEY, Map.of(), "[1]").pricesSkipped());
        assertEquals(List.of(), names(dir));
    }

    @Test
    @DisplayName("boxes and prices of one pull share one ledger write")
    void boxesAndPricesInOnePull() {
        RemoteConfigStore.Result r = apply(KEY, boxes("a.json", BOX_A), SERVER_PRICES);
        assertEquals(1, r.boxesWritten());
        assertEquals(4, r.pricesAdded());
        JsonObject ledger = json(LEDGER);
        assertEquals(List.of(KEY), List.copyOf(ledger.keySet()));
        assertEquals(List.of("a.json"), ledger(KEY, "boxes"));
        assertEquals(4, ledger(KEY, "prices").size());
    }

    // ------------------------------------------------------------------
    // appendEntries (pure text)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("appendEntries inserts after the last member and keeps every other byte")
    void appendEntriesKeepsTheOriginalBytes() {
        // A string value holding every character the scanner has to see through.
        String original = "{\"a\": 1, \"b\": {\"x\": \"}\\\"// /* # \"}, \"c\": [1, [2, 3]]}";
        JsonObject expected = JsonParser.parseString(original).getAsJsonObject();
        expected.add("new", tagged(5));
        List<Map.Entry<String, JsonElement>> added = List.of(Map.entry("new", tagged(5)));

        String out = RemoteConfigStore.appendEntries(original, added, expected);

        assertNotNull(out);
        assertTrue(out.startsWith(original.substring(0, original.length() - 1)), out);
        assertTrue(out.endsWith(",\n  \"new\": {\n    \"price\": 5,\n    \"scope\": {\n      \"only\": [\n"
                + "        \"" + KEY + "\"\n      ]\n    }\n  }\n}"), out);
        assertEquals(expected, JsonParser.parseString(out).getAsJsonObject());
    }

    @Test
    @DisplayName("appendEntries: several entries, and a trailing newline stays")
    void appendEntriesSeveralAndTrailingNewline() {
        JsonObject expected = JsonParser.parseString("{\"a\": 1}").getAsJsonObject();
        expected.add("b", tagged(1));
        expected.add("c", taggedRange(2, 3));
        List<Map.Entry<String, JsonElement>> added = List.of(
                Map.entry("b", tagged(1)), Map.entry("c", taggedRange(2, 3)));

        String out = RemoteConfigStore.appendEntries("{ \"a\": 1 }\n", added, expected);

        assertNotNull(out);
        assertEquals("{ \"a\": 1, \n  \"b\": {\n    \"price\": 1,\n    \"scope\": {\n      \"only\": [\n"
                + "        \"" + KEY + "\"\n      ]\n    }\n  },\n"
                + "  \"c\": {\n    \"price\": [\n      2,\n      3\n    ],\n    \"scope\": {\n      \"only\": [\n"
                + "        \"" + KEY + "\"\n      ]\n    }\n  }\n}\n", out);
    }

    @Test
    @DisplayName("appendEntries returns null instead of producing something that reads back wrong")
    void appendEntriesSelfChecks() {
        List<Map.Entry<String, JsonElement>> added = List.of(Map.entry("new", tagged(5)));
        assertNull(RemoteConfigStore.appendEntries("not json", added, new JsonObject()));
        assertNull(RemoteConfigStore.appendEntries("[1, 2]", added, new JsonObject()));
        assertNull(RemoteConfigStore.appendEntries("{\"a\": 1", added, new JsonObject()));
        assertNull(RemoteConfigStore.appendEntries("{\"a\": 1}", added,
                JsonParser.parseString("{\"a\": 2, \"new\": 5}").getAsJsonObject()),
                "a mismatch with the expected result is refused");
    }
    // ------------------------------------------------------------------
    // wire: stream -> receiver round trip, receiver limits
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("stream / receiver")
    class Wire {

        private static final int BOX = RemoteConfigStore.KIND_BOX;
        private static final int PRICES_KIND = RemoteConfigStore.KIND_PRICES;
        private static final int END = RemoteConfigStore.KIND_END;

        @Test
        @DisplayName("stream and receiver round-trip multi-chunk files exactly")
        void roundTrip() {
            Path server = tmp.resolve("server");
            String big = "{\"name\": \"" + "x".repeat(RemoteConfigStore.CHUNK_CHARS * 2 + 11) + "\"}";
            write(server.resolve("a.json"), BOX_A);
            write(server.resolve("weapon_supply_box.json"), big);
            write(server.resolve(PRICES), SERVER_PRICES);
            write(server.resolve("_server.json"), "{\"id\": \"secret\"}");

            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            RemoteConfigStore.Pull[] pull = {null};
            int[] packets = {0};
            RemoteConfigStore.Stats stats = RemoteConfigStore.stream(server,
                    List.of("a", "weapon_supply_box", "_server", "../evil", "missing"),
                    KEY, (stream, key, kind, name, index, count, body) -> {
                        packets[0]++;
                        pull[0] = receiver.accept(stream, key, kind, name, index, count, body);
                    });

            assertEquals(3, stats.files(), "two boxes and the price table");
            assertFalse(stats.truncated());
            assertEquals(BOX_A.length() + big.length() + SERVER_PRICES.length(), stats.chars());
            assertNotNull(pull[0], "the end packet hands over the finished pull");
            assertEquals(KEY, pull[0].serverKey());
            assertEquals(Map.of("a.json", BOX_A, "weapon_supply_box.json", big), pull[0].boxes());
            assertEquals(SERVER_PRICES, pull[0].prices(), "the raw table, byte for byte");
            assertEquals(1 + 3 + 1 + 1, packets[0], "a: 1 chunk, big: 3, prices: 1, end: 1");
        }

        @Test
        @DisplayName("a server without a price table sends none, and the pull says so")
        void noPricesOnTheServer() {
            Path server = tmp.resolve("server");
            write(server.resolve("a.json"), BOX_A);
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            RemoteConfigStore.Pull[] pull = {null};
            int[] packets = {0};

            RemoteConfigStore.Stats stats = RemoteConfigStore.stream(server, List.of("a"), KEY,
                    (stream, key, kind, name, index, count, body) -> {
                        packets[0]++;
                        pull[0] = receiver.accept(stream, key, kind, name, index, count, body);
                    });

            assertEquals(1, stats.files());
            assertEquals(BOX_A.length(), stats.chars());
            assertNotNull(pull[0]);
            assertEquals(Map.of("a.json", BOX_A), pull[0].boxes());
            assertNull(pull[0].prices());
            assertEquals(1 + 1, packets[0], "a: 1 chunk, end: 1");
        }

        @Test
        @DisplayName("the pull returns exactly once per stream")
        void returnsOncePerStream() {
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            assertNull(accept(receiver, 7, KEY, BOX, "a.json", 0, 1, BOX_A));
            assertNull(accept(receiver, 7, KEY, PRICES_KIND, PRICES, 0, 1, SERVER_PRICES));
            RemoteConfigStore.Pull pull = accept(receiver, 7, KEY, END, "", 0, 1, "");
            assertNotNull(pull);
            assertEquals(Map.of("a.json", BOX_A), pull.boxes());
            assertEquals(SERVER_PRICES, pull.prices());
            assertNull(accept(receiver, 7, KEY, END, "", 0, 1, ""), "the stream is finished");
        }

        @Test
        @DisplayName("a stream that breaks the protocol is dropped — and only that stream")
        void protocolViolationsDropTheStream() {
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);

            // A file that starts past its first chunk.
            assertNull(accept(receiver, 1, KEY, BOX, "a.json", 1, 2, "{"));
            assertNull(accept(receiver, 1, KEY, END, "", 0, 1, ""), "stream 1 is dead");

            // Zero chunks, or more than a file may span.
            assertNull(accept(receiver, 2, KEY, BOX, "a.json", 0, 0, "{}"));
            assertNull(accept(receiver, 2, KEY, END, "", 0, 1, ""));
            assertNull(accept(receiver, 3, KEY, BOX, "a.json", 0, RemoteConfigStore.MAX_CHUNKS_PER_FILE + 1, "{}"));
            assertNull(accept(receiver, 3, KEY, END, "", 0, 1, ""));

            // A chunk repeated / out of order.
            assertNull(accept(receiver, 4, KEY, BOX, "a.json", 0, 2, "{"));
            assertNull(accept(receiver, 4, KEY, BOX, "a.json", 0, 2, "{"));
            assertNull(accept(receiver, 4, KEY, END, "", 0, 1, ""));
            assertNull(accept(receiver, 5, KEY, BOX, "a.json", 0, 3, "{"));
            assertNull(accept(receiver, 5, KEY, BOX, "a.json", 1, 3, "\"n\""));
            assertNull(accept(receiver, 5, KEY, BOX, "a.json", 1, 3, "}"));
            assertNull(accept(receiver, 5, KEY, END, "", 0, 1, ""));

            // The announced chunk count changes mid-file.
            assertNull(accept(receiver, 6, KEY, BOX, "a.json", 0, 2, "{"));
            assertNull(accept(receiver, 6, KEY, BOX, "a.json", 1, 3, "}"));
            assertNull(accept(receiver, 6, KEY, END, "", 0, 1, ""));

            // The end packet inside an unfinished file.
            assertNull(accept(receiver, 7, KEY, BOX, "a.json", 0, 2, "{"));
            assertNull(accept(receiver, 7, KEY, END, "", 0, 1, ""));
            assertNull(accept(receiver, 7, KEY, BOX, "a.json", 1, 2, "}"), "stream 7 is dead");

            // Another file starts before the current one is complete.
            assertNull(accept(receiver, 8, KEY, BOX, "a.json", 0, 2, "{"));
            assertNull(accept(receiver, 8, KEY, BOX, "b.json", 0, 1, "{}"));
            assertNull(accept(receiver, 8, KEY, END, "", 0, 1, ""));

            // A foreign server key, or no key at all.
            assertNull(accept(receiver, 9, KEY, BOX, "a.json", 0, 2, "{"));
            assertNull(accept(receiver, 9, "other-server", BOX, "a.json", 1, 2, "}"));
            assertNull(accept(receiver, 9, KEY, END, "", 0, 1, ""));
            assertNull(accept(receiver, 10, null, BOX, "a.json", 0, 1, "{}"));
            assertNull(accept(receiver, 10, null, END, "", 0, 1, ""));

            // An unknown kind.
            assertNull(accept(receiver, 11, KEY, 99, "", 0, 1, ""));
            assertNull(accept(receiver, 11, KEY, END, "", 0, 1, ""));

            // Names that are not box file names (the end packet may carry none).
            for (String bad : List.of("_server.json", "_prices.json", "../evil.json", "A.json")) {
                assertNull(accept(receiver, 12, KEY, BOX, bad, 0, 1, "{}"), bad);
                assertNull(accept(receiver, 12, KEY, END, "", 0, 1, ""), bad);
            }

            // A fresh stream still works afterwards.
            assertNull(accept(receiver, 13, KEY, BOX, "a.json", 0, 1, BOX_A));
            assertNotNull(accept(receiver, 13, KEY, END, "", 0, 1, ""));
        }

        @Test
        @DisplayName("the same file may be sent again once its first copy is complete")
        void resendOfACompleteFileRestarts() {
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            assertNull(accept(receiver, 1, KEY, BOX, "a.json", 0, 1, "{\"n\":1}"));
            assertNull(accept(receiver, 1, KEY, BOX, "a.json", 0, 1, "{\"n\":2}"));
            RemoteConfigStore.Pull pull = accept(receiver, 1, KEY, END, "", 0, 1, "");
            assertNotNull(pull);
            assertEquals(Map.of("a.json", "{\"n\":2}"), pull.boxes(), "the last copy wins");
        }

        @Test
        @DisplayName("at most MAX_FILES box files per stream")
        void fileLimit() {
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            for (int i = 0; i < RemoteConfigStore.MAX_FILES; i++) {
                assertNull(accept(receiver, 1, KEY, BOX, "b" + i + ".json", 0, 1, "{}"));
            }
            RemoteConfigStore.Pull pull = accept(receiver, 1, KEY, END, "", 0, 1, "");
            assertNotNull(pull, "the limit itself is fine");
            assertEquals(RemoteConfigStore.MAX_FILES, pull.boxes().size());

            receiver = new RemoteConfigStore.Receiver(LOG);
            for (int i = 0; i <= RemoteConfigStore.MAX_FILES; i++) {
                accept(receiver, 2, KEY, BOX, "b" + i + ".json", 0, 1, "{}");
            }
            assertNull(accept(receiver, 2, KEY, END, "", 0, 1, ""), "one more than the limit drops the stream");
        }

        @Test
        @DisplayName("a stream over the total character budget is dropped")
        void totalBudget() {
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            String chunk = "x".repeat(RemoteConfigStore.CHUNK_CHARS);
            int full = RemoteConfigStore.MAX_TOTAL_CHARS / RemoteConfigStore.CHUNK_CHARS;
            // full chunks fit; the one after them crosses the budget.
            int count = full + 1;
            for (int i = 0; i <= full; i++) {
                accept(receiver, 1, KEY, PRICES_KIND, PRICES, i, count, chunk);
            }
            assertNull(accept(receiver, 1, KEY, END, "", 0, 1, ""));
        }

        @Test
        @DisplayName("the budget counts every packet of the stream")
        void budgetCountsEveryPacket() {
            RemoteConfigStore.Receiver receiver = new RemoteConfigStore.Receiver(LOG);
            String chunk = "x".repeat(RemoteConfigStore.CHUNK_CHARS);
            int perFile = 100;
            String body = chunk.substring(0, RemoteConfigStore.MAX_TOTAL_CHARS / 300);
            for (int f = 0; f < 300; f++) {
                accept(receiver, 1, KEY, BOX, "b" + f + ".json", 0, 1, body);
            }
            accept(receiver, 1, KEY, PRICES_KIND, PRICES, 0, perFile, chunk);
            assertNull(accept(receiver, 1, KEY, END, "", 0, 1, ""),
                    "300 small files plus 100 full chunks are over the budget");
        }
    }
}
