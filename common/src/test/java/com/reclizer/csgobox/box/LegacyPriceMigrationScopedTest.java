package com.reclizer.csgobox.box;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The legacy per-item {@code price} migration next to scoped / tiered price
 * values: the newer syntax must count as "already priced" and survive a
 * migration write untouched — the migrator itself only ever writes plain
 * integers.
 */
final class LegacyPriceMigrationScopedTest {

    @TempDir
    Path tmp;

    private static final String SCOPED_TABLE = """
            {
              "minecraft:diamond": {"price": 100, "scope": {"only": ["skyblock-1"]}},
              "minecraft:emerald": [60, {"price": 120, "scope": {"only": ["skyblock-1"]}}],
              "minecraft:arrow": {"price": [200, 400]}
            }
            """;

    private void box(String name, String body) throws Exception {
        Files.writeString(tmp.resolve(name), body, StandardCharsets.UTF_8);
    }

    private void table(String body) throws Exception {
        Files.writeString(tmp.resolve(PriceTable.FILE_NAME), body, StandardCharsets.UTF_8);
    }

    private JsonObject readJson(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    @DisplayName("scoped values count as priced, are written back untouched, new keys stay plain")
    void scopedValuesSurviveAMigrationWrite() throws Exception {
        table(SCOPED_TABLE);
        box("x.json", """
                {"name": "x", "grade1": [{"id": "minecraft:diamond", "price": 500},
                                         {"id": "minecraft:emerald", "price": 7},
                                         {"id": "minecraft:iron_ingot", "price": 40}]}
                """);

        LegacyPriceMigration.Result r = LegacyPriceMigration.migrateLegacyPrices(tmp);

        assertEquals(1, r.migratedKeys(), "only iron_ingot is new; the scoped keys are already priced");
        assertEquals(1, r.boxesRewritten());
        assertTrue(r.warnings().stream().anyMatch(w -> w.contains("保留 _prices.json 已有价格 'minecraft:diamond'")),
                r.warnings().toString());
        assertTrue(r.warnings().stream().anyMatch(w -> w.contains("保留 _prices.json 已有价格 'minecraft:emerald'")),
                r.warnings().toString());

        JsonObject after = readJson(tmp.resolve(PriceTable.FILE_NAME));
        JsonObject before = JsonParser.parseString(SCOPED_TABLE).getAsJsonObject();
        for (String key : new String[]{"minecraft:diamond", "minecraft:emerald", "minecraft:arrow"}) {
            assertEquals(before.get(key), after.get(key), key + " must keep its scoped value");
        }
        assertEquals(40, after.get("minecraft:iron_ingot").getAsInt());
        assertTrue(after.get("minecraft:iron_ingot").getAsJsonPrimitive().isNumber(),
                "the migrated key is a plain integer");

        // The box was stripped like always.
        JsonObject box = readJson(tmp.resolve("x.json"));
        box.getAsJsonArray("grade1").forEach(item ->
                assertFalse(item.getAsJsonObject().has("price"), "price stripped: " + item));

        // Second run: nothing left to migrate, table stays as it is.
        Path tableFile = tmp.resolve(PriceTable.FILE_NAME);
        String text = Files.readString(tableFile, StandardCharsets.UTF_8);
        LegacyPriceMigration.Result again = LegacyPriceMigration.migrateLegacyPrices(tmp);
        assertEquals(0, again.migratedKeys());
        assertEquals(text, Files.readString(tableFile, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("when every legacy price is already covered the table file is not rewritten at all")
    void coveredKeysLeaveTheFileByteIdentical() throws Exception {
        String compact = "{\"minecraft:diamond\":{\"price\":100,\"scope\":{\"only\":[\"skyblock-1\"]}}}";
        table(compact);
        box("x.json", """
                {"name": "x", "grade1": [{"id": "minecraft:diamond", "price": 500}]}
                """);

        LegacyPriceMigration.Result r = LegacyPriceMigration.migrateLegacyPrices(tmp);

        assertEquals(0, r.migratedKeys());
        assertEquals(1, r.boxesRewritten(), "the box field is still stripped");
        assertEquals(compact, Files.readString(tmp.resolve(PriceTable.FILE_NAME), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("a table with a malformed scoped value still aborts the migration")
    void malformedScopedValueAborts() throws Exception {
        table("{\"minecraft:diamond\": {\"price\": 100, \"scope\": {\"only\": []}}}");
        box("x.json", """
                {"name": "x", "grade1": [{"id": "minecraft:iron_ingot", "price": 40}]}
                """);

        LegacyPriceMigration.Result r = LegacyPriceMigration.migrateLegacyPrices(tmp);

        assertEquals(0, r.migratedKeys());
        assertEquals(0, r.boxesRewritten());
        assertFalse(r.warnings().isEmpty());
        assertTrue(readJson(tmp.resolve("x.json")).getAsJsonArray("grade1").get(0)
                .getAsJsonObject().has("price"), "box untouched");
    }
}
