package com.reclizer.csgobox.box.loader;

import com.google.gson.JsonElement;
import com.reclizer.csgobox.box.PriceRange;
import com.reclizer.csgobox.box.PriceTable;
import com.reclizer.csgobox.box.PriceTableRegistry;
import com.reclizer.csgobox.box.RemoteConfigStore;
import com.reclizer.csgobox.box.ServerIdentity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link BoxJsonCore} against the save / server identity: the backward
 * compatibility half (a box without {@code scope} parses exactly as before,
 * bound or not) and the scope half (whitelist / blacklist skip, broken scope
 * refusal, scoped prices, and pulled configs staying inert).
 */
final class BoxJsonCoreScopeTest {

    private static final Logger LOG = LoggerFactory.getLogger("csgobox-test");

    @TempDir
    Path boxesDir;

    @AfterEach
    void reset() {
        ServerIdentity.unbind();
        ServerIdentity.setExplicitId(null);
        PriceTableRegistry.set(PriceTable.EMPTY);
    }

    // ------------------------------------------------------------------
    // fake era / registry (same shape as BoxJsonCoreTest's)
    // ------------------------------------------------------------------

    private static final class FakeEra implements BoxJsonCore.Era<String> {
        final Path dir;

        FakeEra(Path dir) {
            this.dir = dir;
        }

        @Override
        public Path boxesDir() {
            return dir;
        }

        @Override
        public boolean isModLoaded(String modId) {
            return true;
        }

        @Override
        public String requireId(String value) {
            if (value == null || !value.contains(":") || !value.matches("[a-z0-9_.:/-]+")) {
                throw new IllegalArgumentException("Not a valid resource id: " + value);
            }
            return value;
        }

        @Override
        public BoxJsonCore.ItemResolution<String> resolveItems(JsonElement elem) {
            if (elem.isJsonObject() && elem.getAsJsonObject().has("loot_table")) {
                String table = elem.getAsJsonObject().get("loot_table").getAsString();
                return BoxJsonCore.ItemResolution.ok(List.of("loot:" + table), List.of("loot:" + table),
                        null, List.of(1), List.of());
            }
            String id = elem.isJsonObject() && elem.getAsJsonObject().has("id")
                    ? elem.getAsJsonObject().get("id").getAsString() : null;
            if (id == null || id.isBlank()) {
                return BoxJsonCore.ItemResolution.fail("missing or blank 'id'");
            }
            return BoxJsonCore.ItemResolution.ok(List.of(id), List.of(id), null, List.of(1), List.of());
        }
    }

    private static final class FakeRegistry
            implements BoxJsonCore.RegistryOps<String, BoxJsonCore.ParsedBox<String>> {
        final Map<String, BoxJsonCore.ParsedBox<String>> registered = new LinkedHashMap<>();

        @Override
        public BoxJsonCore.ParsedBox<String> toDefinition(BoxJsonCore.ParsedBox<String> parsed) {
            return parsed;
        }

        @Override
        public void register(BoxJsonCore.ParsedBox<String> definition) {
            registered.put(definition.boxId(), definition);
        }

        @Override
        public Set<String> currentBoxIds() {
            return registered.keySet();
        }

        @Override
        public void removeBox(String boxId) {
            registered.remove(boxId);
        }
    }

    /** One loader core plus the registry it fills. */
    private record Harness(BoxJsonCore<String, BoxJsonCore.ParsedBox<String>> core, FakeRegistry registry) {
        Set<String> ids() {
            return registry.registered.keySet();
        }

        BoxJsonCore.ParsedBox<String> box(String id) {
            return registry.registered.get(id);
        }
    }

    private Harness harness() {
        FakeRegistry registry = new FakeRegistry();
        return new Harness(new BoxJsonCore<>(new FakeEra(boxesDir), registry, LOG), registry);
    }

    private static void write(Path dir, String name, String json) throws Exception {
        Files.writeString(dir.resolve(name), json, StandardCharsets.UTF_8);
    }

    private static final String PRICES = """
            {
              "minecraft:stone": 10,
              "minecraft:diamond": [5, 8],
              "minecraft:diamond_sword": 100,
              "minecraft:dirt": 1
            }
            """;

    /** A custom-grades box holding one item; {@code scopeJson} null = no scope. */
    private static String box(String itemId, String scopeJson) {
        return "{\"name\": \"x\""
                + (scopeJson == null ? "" : ", \"scope\": " + scopeJson)
                + ", \"grades\": [{\"id\": \"a\", \"items\": [{\"id\": \"" + itemId + "\"}]}]}";
    }

    private void writeBox(String name, String itemId, String scopeJson) throws Exception {
        write(boxesDir, name, box(itemId, scopeJson));
    }

    private static List<String> reasons(List<BoxJsonCore.LoadDiagnostic> diagnostics) {
        List<String> reasons = new ArrayList<>();
        diagnostics.forEach(d -> reasons.add((d.warning() ? "W " : "E ") + d.reason()));
        return reasons;
    }

    // ------------------------------------------------------------------
    // backward compatibility
    // ------------------------------------------------------------------

    @Test
    @DisplayName("a box without scope parses identically with or without a bound identity")
    void legacyBoxParsesIdenticallyWithOrWithoutIdentity() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        // A legacy box that produces a warning and bakes a range price.
        write(boxesDir, "legacy_box.json", """
                {
                  "name": "#FF5555 legacy",
                  "random": [60, 25, 10, 4, 1],
                  "grade5": [{"id": "minecraft:diamond"}],
                  "grade3": [{"id": "minecraft:stone"}],
                  "grade2": [],
                  "grade1": [{"id": "minecraft:dirt"}]
                }
                """);

        // Unbound (client start-up pre-load).
        Harness unbound = harness();
        unbound.core().loadAll();
        BoxJsonCore.ValidateResult<BoxJsonCore.ParsedBox<String>> dryUnbound =
                unbound.core().validateFile(boxesDir.resolve("legacy_box.json"));
        String tableUnbound = PriceTableRegistry.get().hash();

        // Bound to an identity that box never heard of.
        ServerIdentity.bind(List.of("my-save", "我的存档"));
        Harness bound = harness();
        bound.core().loadAll();
        BoxJsonCore.ValidateResult<BoxJsonCore.ParsedBox<String>> dryBound =
                bound.core().validateFile(boxesDir.resolve("legacy_box.json"));
        String tableBound = PriceTableRegistry.get().hash();

        assertEquals(Set.of("legacy_box"), unbound.ids());
        assertEquals(unbound.ids(), bound.ids());
        assertEquals(unbound.box("legacy_box").toString(), bound.box("legacy_box").toString(),
                "same definition, field for field");
        assertEquals(new PriceRange(5, 8), bound.box("legacy_box").grades().get(0).prices().get(0));
        assertEquals(reasons(unbound.core().getDiagnostics()), reasons(bound.core().getDiagnostics()),
                "same diagnostics (the empty-tier warning), nothing new");
        assertEquals(1, reasons(bound.core().getDiagnostics()).size());
        assertTrue(reasons(bound.core().getDiagnostics()).get(0).startsWith("W "), "and it is the old warning");
        assertEquals(tableUnbound, tableBound, "the old-format price table resolves the same");
        assertEquals(dryUnbound.ok(), dryBound.ok());
        assertEquals(dryUnbound.definition().toString(), dryBound.definition().toString());
        assertEquals(reasons(dryUnbound.errors()), reasons(dryBound.errors()));
        // The one diagnostic is the warning the box always produced (its
        // empty grade2 tier) — nothing about scope, nothing new.
        assertEquals(List.of("W Grade grade2 has no valid items — the tier will fall back"
                + " to lower grades when rolled (empty tiers are invisible to players)"),
                reasons(dryBound.errors()));
        // The pre-feature hash of this very table, computed by the old code.
        assertEquals("45f56ab5bdbbacc95b92326a6e8d88301547f3d3f66cdb47cf0e767617802910", tableBound,
                "the table hash is the pre-feature value");
    }

    @Test
    @DisplayName("without a bound identity a scope is not filtered (start-up pre-load)")
    void unboundLoadsScopedBoxes() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"skyblock-1\"]}");
        Harness h = harness();
        h.core().loadAll();
        assertEquals(Set.of("mine_box"), h.ids());
        assertTrue(h.core().getDiagnostics().isEmpty());
    }

    // ------------------------------------------------------------------
    // scope
    // ------------------------------------------------------------------

    @Test
    @DisplayName("whitelist: the box is loaded on the named save only, silently elsewhere")
    void whitelistFollowsTheIdentity() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"skyblock-1\"]}");
        writeBox("everywhere_box.json", "minecraft:stone", null);
        Harness h = harness();
        h.core().loadAll();                       // unbound pre-load
        assertEquals(Set.of("mine_box", "everywhere_box"), h.ids());

        ServerIdentity.bind(List.of("my-save"));  // the server starts
        h.core().loadAll();
        assertEquals(Set.of("everywhere_box"), h.ids(), "a copy pre-loaded before the identity was bound is gone");
        assertTrue(h.core().getDiagnostics().isEmpty(), "out of scope is not an error");

        BoxJsonCore.ValidateResult<BoxJsonCore.ParsedBox<String>> dry =
                h.core().validateFile(boxesDir.resolve("mine_box.json"));
        assertTrue(dry.ok(), "the file itself is valid");
        assertTrue(dry.definition() != null);
        assertEquals(List.of("W Scope: only [skyblock-1] does not include this save/server"
                + " — the box is not loaded here"), reasons(dry.errors()));
        assertTrue(h.core().getDiagnostics().isEmpty(), "the dry run's warning is rolled back");

        ServerIdentity.bind(List.of("skyblock-1"));
        h.core().loadAll();
        assertEquals(Set.of("mine_box", "everywhere_box"), h.ids());
        assertTrue(h.core().getDiagnostics().isEmpty());
    }

    @Test
    @DisplayName("blacklist: the box is loaded everywhere except on the named server")
    void blacklistFollowsTheIdentity() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        writeBox("except_box.json", "minecraft:stone", "{\"except\": [\"test-server\"]}");
        Harness h = harness();

        ServerIdentity.bind(List.of("test-server"));
        h.core().loadAll();
        assertEquals(Set.of(), h.ids());
        assertTrue(h.core().getDiagnostics().isEmpty());

        ServerIdentity.bind(List.of("prod"));
        h.core().loadAll();
        assertEquals(Set.of("except_box"), h.ids());

        // Narrowed by the owner while running: a reload takes it off.
        writeBox("except_box.json", "minecraft:stone", "{\"except\": [\"test-server\", \"prod\"]}");
        h.core().reloadPreserving();
        assertEquals(Set.of(), h.ids());
        assertTrue(h.core().getDiagnostics().isEmpty());
    }

    @Test
    @DisplayName("any one identity key is enough (world folder or display name)")
    void anyIdentityKeyMatches() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"我的存档\"]}");
        Harness h = harness();
        ServerIdentity.bind(List.of("new world", "我的存档"));
        h.core().loadAll();
        assertEquals(Set.of("mine_box"), h.ids());
    }

    @Test
    @DisplayName("the explicit _server.json id is part of the identity")
    void explicitServerIdIsPartOfTheIdentity() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"skyblock-1\"]}");
        write(boxesDir, "_server.json", "{\"id\": \"skyblock-1\"}");
        Harness h = harness();

        ServerIdentity.bind(List.of("world"));
        h.core().loadAll();
        assertEquals(Set.of("mine_box"), h.ids(), "the box names the explicit id, not the folder");
        assertEquals("skyblock-1", ServerIdentity.canonicalKey());
        assertTrue(h.core().getDiagnostics().isEmpty());

        // A broken id file is reported and counts as no id.
        write(boxesDir, "_server.json", "{\"id\": \"   \"}");
        h.core().reloadPreserving();
        assertEquals(Set.of(), h.ids());
        assertNull(ServerIdentity.explicitId());
        assertEquals(List.of("E ServerId: _server.json \"id\" is blank"),
                reasons(h.core().getDiagnostics()));

        // Edited to another id: a reload follows it.
        write(boxesDir, "_server.json", "{\"id\": \"other-server\"}");
        h.core().reloadPreserving();
        assertEquals("other-server", ServerIdentity.canonicalKey());
        assertTrue(h.core().getDiagnostics().isEmpty());

        // No file at all.
        Files.delete(boxesDir.resolve("_server.json"));
        h.core().reloadPreserving();
        assertNull(ServerIdentity.explicitId());
        assertEquals("world", ServerIdentity.canonicalKey());
    }

    @Test
    @DisplayName("a broken scope refuses the box everywhere — it never widens into \"everywhere\"")
    void brokenScopeRefusesTheBox() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        String[] broken = {
                "{\"only\": []}",
                "{\"only\": [\"a\"], \"except\": [\"b\"]}",
                "{}",
                "\"abc\"",
                "[\"a\"]",
                "{\"only\": [\"a\"], \"typo\": 1}",
                "{\"only\": [\"a\", \"\"]}",
        };
        for (int i = 0; i < broken.length; i++) {
            write(boxesDir, "broken" + i + ".json", box("minecraft:stone", broken[i]));
        }

        Harness unbound = harness();
        unbound.core().loadAll();
        assertEquals(Set.of(), unbound.ids(), "refused even with no server bound");
        List<String> unboundReasons = reasons(unbound.core().getDiagnostics());
        assertEquals(broken.length, unboundReasons.size(), unboundReasons.toString());
        unboundReasons.forEach(r -> assertTrue(r.startsWith("E Schema: scope — "), r));

        ServerIdentity.bind(List.of("a"));       // "a" would have matched the only-lists
        Harness bound = harness();
        bound.core().loadAll();
        assertEquals(Set.of(), bound.ids());
        assertEquals(unboundReasons, reasons(bound.core().getDiagnostics()), "same verdict bound or not");

        BoxJsonCore.ValidateResult<BoxJsonCore.ParsedBox<String>> dry =
                bound.core().validateFile(boxesDir.resolve("broken0.json"));
        assertFalse(dry.ok(), "validate refuses it too");
        assertNull(dry.definition());
        assertEquals(List.of("E Schema: scope — \"only\" lists no identity key"
                + " — remove \"scope\" entirely for an everywhere-active box"), reasons(dry.errors()));
    }

    @Test
    @DisplayName("an out-of-scope box is skipped before parsing: no item or price noise")
    void skippedBoxProducesNoNoise() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        // An item with no price at all, inside a box that is out of scope.
        writeBox("far_box.json", "minecraft:wooden_sword", "{\"only\": [\"other\"]}");
        Harness unbound = harness();
        unbound.core().loadAll();
        assertEquals(Set.of(), unbound.ids());
        assertTrue(reasons(unbound.core().getDiagnostics()).stream().anyMatch(r -> r.contains("物品未定价")),
                "parsed like always when nothing is bound");

        ServerIdentity.bind(List.of("my-save"));
        Harness bound = harness();
        bound.core().loadAll();
        assertEquals(Set.of(), bound.ids());
        assertTrue(bound.core().getDiagnostics().isEmpty(), "out of scope: neither loaded nor complained about");
    }

    @Test
    @DisplayName("reloadPreserving takes a box off when its scope stops matching, and back on")
    void reloadTracksScopeEdits() throws Exception {
        write(boxesDir, "_prices.json", PRICES);
        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"a\"]}");
        Harness h = harness();
        ServerIdentity.bind(List.of("a"));
        h.core().loadAll();
        assertEquals(Set.of("mine_box"), h.ids());

        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"b\"]}");
        h.core().reloadPreserving();
        assertEquals(Set.of(), h.ids(), "removed like a file that vanished");
        assertTrue(h.core().getDiagnostics().isEmpty());

        writeBox("mine_box.json", "minecraft:stone", "{\"only\": [\"a\"]}");
        h.core().reloadPreserving();
        assertEquals(Set.of("mine_box"), h.ids());
        assertTrue(h.core().getDiagnostics().isEmpty());
    }

    @Test
    @DisplayName("scoped prices follow the identity; the parse cache does not freeze the old price")
    void scopedPricesFollowTheIdentity() throws Exception {
        write(boxesDir, "_prices.json", """
                {"minecraft:stone": [10, {"price": 50, "scope": {"only": ["rich"]}}]}
                """);
        writeBox("stone_box.json", "minecraft:stone", null);
        Harness h = harness();

        ServerIdentity.bind(List.of("poor"));
        h.core().loadAll();
        String poorHash = PriceTableRegistry.get().hash();
        assertEquals(new PriceRange(10, 10), h.box("stone_box").grades().get(0).prices().get(0));

        ServerIdentity.bind(List.of("rich"));
        h.core().loadAll();                       // same file bytes, other identity
        assertNotEquals(poorHash, PriceTableRegistry.get().hash());
        assertEquals(new PriceRange(50, 50), h.box("stone_box").grades().get(0).prices().get(0),
                "the cache is keyed on the resolved table, so the box re-parsed");

        ServerIdentity.unbind();
        h.core().loadAll();
        assertEquals(new PriceRange(10, 10), h.box("stone_box").grades().get(0).prices().get(0),
                "unbound is scope-blind: the first tier");
    }

    @Test
    @DisplayName("a scoped price with nothing in force leaves its item unpriced")
    void unmatchedScopedPriceUnprices() throws Exception {
        write(boxesDir, "_prices.json", """
                {"minecraft:stone": {"price": 50, "scope": {"only": ["rich"]}}}
                """);
        writeBox("stone_box.json", "minecraft:stone", null);
        Harness h = harness();
        ServerIdentity.bind(List.of("poor"));
        h.core().loadAll();
        assertEquals(Set.of(), h.ids(), "no default price on this server: the box is rejected as unpriced");
        assertTrue(reasons(h.core().getDiagnostics()).stream().anyMatch(r -> r.contains("物品未定价")));

        ServerIdentity.bind(List.of("rich"));
        h.core().loadAll();
        assertEquals(Set.of("stone_box"), h.ids());
        assertTrue(h.core().getDiagnostics().isEmpty());
    }

    // ------------------------------------------------------------------
    // pulled configs (RemoteConfigStore) through the loader
    // ------------------------------------------------------------------

    @Test
    @DisplayName("configs pulled from a server are inert on the player's own save")
    void pulledConfigsAreInertOnThePlayersOwnSave() throws Exception {
        write(boxesDir, "_prices.json", "{\"minecraft:diamond\": 5}");
        writeBox("own_box.json", "minecraft:diamond", null);
        RemoteConfigStore.Result pull = RemoteConfigStore.apply(boxesDir, "srv-x",
                Map.of("pulled_box.json", box("minecraft:stone", "{\"except\": [\"nowhere\"]}")),
                "{\"minecraft:stone\": 777}");
        assertEquals(1, pull.boxesWritten());
        assertEquals(1, pull.pricesAdded());

        Harness h = harness();
        ServerIdentity.bind(List.of("my-save"));
        h.core().loadAll();

        assertEquals(Set.of("own_box"), h.ids(), "the pulled box does not show up here");
        assertTrue(h.core().getDiagnostics().isEmpty());
        assertNull(PriceTableRegistry.get().lookupRange("minecraft:stone"), "the pulled price is not in force");
        assertEquals(new PriceRange(5, 5), h.box("own_box").grades().get(0).prices().get(0),
                "the player's own price is untouched");

        // ... and come alive under the key they were tagged with.
        ServerIdentity.bind(List.of("srv-x"));
        h.core().reloadPreserving();
        assertEquals(Set.of("own_box", "pulled_box"), h.ids());
        assertEquals(new PriceRange(777, 777), h.box("pulled_box").grades().get(0).prices().get(0));
        assertTrue(h.core().getDiagnostics().isEmpty());
    }
}
