package com.reclizer.csgobox.box;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scoped / multi-tier prices in {@link PriceTable}, plus the hard
 * backward-compatibility regression: an old-format {@code _prices.json} (bare
 * integers and {@code [min, max]} pairs only) must yield exactly the table
 * and the diagnostics it did before the feature existed.
 *
 * <p>The golden hashes and issue lists below were produced by the pre-feature
 * {@code PriceTable} (git HEAD before the scoped-price change) run on the
 * very same fixtures — not by the code under test.</p>
 */
final class PriceTableScopedTest {

    // ------------------------------------------------------------------
    // backward compatibility (golden values from the pre-feature code)
    // ------------------------------------------------------------------

    private static final String FIXTURE_A = """
            {
              "minecraft:stone": 10,
              "minecraft:diamond": [5, 8],
              "minecraft:diamond_sword": 100,
              "minecraft:dirt": 1,
              "tacz:modern_kinetic_gun#tacz:ak47": 2000,
              "tacz:ammo#tacz:9mm": [200, 400]
            }
            """;
    private static final String HASH_A = "bf0c4a2cb1ca6565b241774cdf701477854f2b931709fe90efcd0a2edf029bad";

    private static final String FIXTURE_B = "{\"minecraft:diamond\": 5, \"minecraft:iron_ingot\": 3}";
    private static final String HASH_B = "9b931e34c95a14428ac018d198ecaac8061571aac255d8887ab0e173fe81c85d";

    private static final String FIXTURE_C = "{\"minecraft:diamond\": 100}";
    private static final String HASH_C = "82d83a4cbf978064c854a62214fe7032e82670ae4f564c370ec0d431812191d3";

    private static final String FIXTURE_D = "{\"minecraft:diamond\": [100, 200]}";
    private static final String HASH_D = "81c9d07986192bb60138f1ffc36d85182bbe70c3286d750c607721341bd5ad57";

    /** SHA-256 of nothing — an empty table always hashed to this. */
    private static final String HASH_EMPTY = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final String FIXTURE_RANGES = """
            {
              "minecraft:good": [10, 20],
              "minecraft:empty": [],
              "minecraft:single": [50],
              "minecraft:triple": [1, 2, 3],
              "minecraft:reversed": [5, 2],
              "minecraft:negative": [-1, 5],
              "minecraft:fractional": [1.5, 2],
              "minecraft:nonnumber": ["a", 2]
            }
            """;
    private static final List<String> ISSUES_RANGES = List.of(
            "entry 'minecraft:empty' range must be exactly [min, max], got 0 element(s)",
            "entry 'minecraft:single' range must be exactly [min, max], got 1 element(s)",
            "entry 'minecraft:triple' range must be exactly [min, max], got 3 element(s)",
            "entry 'minecraft:reversed' range min (5) must not exceed max (2)",
            "entry 'minecraft:negative' range bounds must be non-negative integers, got -1.0",
            "entry 'minecraft:fractional' range bounds must be non-negative integers, got 1.5",
            "entry 'minecraft:nonnumber' range bounds must be non-negative integers, got \"a\"");

    private static final String FIXTURE_ENTRIES = """
            {
              "minecraft:diamond": 1,
              "NOT_A_KEY": 5,
              "minecraft:stone": -2,
              "minecraft:iron": 2.5,
              "minecraft:coal": "abc",
              "minecraft:emerald": true
            }
            """;
    private static final List<String> ISSUES_ENTRIES = List.of(
            "entry 'NOT_A_KEY' is not a valid key — expected ns:path (optionally '#'variant for NBT-distinguished items)",
            "entry 'minecraft:stone' must be a non-negative integer or a [min, max] range (Armory Points), got -2.0",
            "entry 'minecraft:iron' must be a non-negative integer or a [min, max] range (Armory Points), got 2.5",
            "entry 'minecraft:coal' must be a non-negative integer or a [min, max] range (Armory Points)",
            "entry 'minecraft:emerald' must be a non-negative integer or a [min, max] range (Armory Points)");

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static PriceTable table(String text) {
        List<String> issues = new ArrayList<>();
        PriceTable t = PriceTable.parse(json(text), issues);
        assertTrue(issues.isEmpty(), issues.toString());
        return t;
    }

    private static PriceRange range(String text, String key, Set<String> identity) {
        List<String> issues = new ArrayList<>();
        PriceTable t = PriceTable.resolve(PriceTable.parseEntries(json(text), issues), identity);
        assertTrue(issues.isEmpty(), issues.toString());
        return t.lookupRange(key);
    }

    @Test
    @DisplayName("old-format tables hash exactly as they did before the feature")
    void oldFormatHashesAreByteIdentical() {
        assertEquals(HASH_A, table(FIXTURE_A).hash());
        assertEquals(HASH_B, table(FIXTURE_B).hash());
        assertEquals(HASH_C, table(FIXTURE_C).hash());
        assertEquals(HASH_D, table(FIXTURE_D).hash());
        assertEquals(HASH_EMPTY, table("{}").hash());
        assertEquals(HASH_EMPTY, PriceTable.EMPTY.hash());
    }

    @Test
    @DisplayName("old-format tables keep every entry, whichever way they are resolved")
    void oldFormatEntriesAreUnchangedUnderEveryResolution() {
        List<String> issues = new ArrayList<>();
        Map<String, List<PriceTable.Entry>> tiers = PriceTable.parseEntries(json(FIXTURE_A), issues);
        assertTrue(issues.isEmpty(), issues.toString());
        // 6 keys, each a single unscoped tier.
        assertEquals(6, tiers.size());
        for (List<PriceTable.Entry> list : tiers.values()) {
            assertEquals(1, list.size());
            assertNull(list.get(0).scope(), "old values carry no scope");
        }
        PriceTable expected = table(FIXTURE_A);
        for (Set<String> identity : List.of(Set.<String>of(), Set.of("skyblock-1"), Set.of("a", "b"))) {
            PriceTable resolved = PriceTable.resolve(tiers, identity);
            assertEquals(HASH_A, resolved.hash(), "identity " + identity);
            assertEquals(expected.entries(), resolved.entries(), "identity " + identity);
        }
        PriceTable unscoped = PriceTable.resolveUnscoped(tiers);
        assertEquals(HASH_A, unscoped.hash());
        assertEquals(expected.entries(), unscoped.entries());

        PriceTable a = table(FIXTURE_A);
        assertEquals(new PriceRange(10, 10), a.lookupRange("minecraft:stone"));
        assertEquals(new PriceRange(5, 8), a.lookupRange("minecraft:diamond"));
        assertEquals(new PriceRange(100, 100), a.lookupRange("minecraft:diamond_sword"));
        assertEquals(new PriceRange(1, 1), a.lookupRange("minecraft:dirt"));
        assertEquals(new PriceRange(2000, 2000),
                a.lookupRange("tacz:modern_kinetic_gun", "tacz:ak47"));
        assertEquals(new PriceRange(200, 400), a.lookupRange("tacz:ammo", "tacz:9mm"));
        assertEquals(6, a.size());
    }

    @Test
    @DisplayName("old-format diagnostics are byte-identical, in order")
    void oldFormatDiagnosticsAreByteIdentical() {
        List<String> ranges = new ArrayList<>();
        PriceTable rangesTable = PriceTable.parse(json(FIXTURE_RANGES), ranges);
        assertEquals(ISSUES_RANGES, ranges);
        assertEquals(1, rangesTable.size());
        assertEquals(new PriceRange(10, 20), rangesTable.lookupRange("minecraft:good"));

        List<String> entries = new ArrayList<>();
        PriceTable entriesTable = PriceTable.parse(json(FIXTURE_ENTRIES), entries);
        assertEquals(ISSUES_ENTRIES, entries);
        assertEquals(1, entriesTable.size());
        assertEquals(new PriceRange(1, 1), entriesTable.lookupRange("minecraft:diamond"));

        // The syntax-only walk (loaders, /csbox validate) reports the same.
        List<String> syntaxOnly = new ArrayList<>();
        Map<String, List<PriceTable.Entry>> tiers = PriceTable.parseEntries(json(FIXTURE_RANGES), syntaxOnly);
        assertEquals(ISSUES_RANGES, syntaxOnly);
        assertEquals(1, tiers.size());

        List<String> nullRoot = new ArrayList<>();
        PriceTable.parse(null, nullRoot);
        assertEquals(List.of("_prices.json root must be a JSON object"), nullRoot);
    }

    @Test
    @DisplayName("a two-number array is always a range, never a tier list")
    void twoNumberArrayIsAlwaysARange() {
        List<String> issues = new ArrayList<>();
        Map<String, List<PriceTable.Entry>> tiers =
                PriceTable.parseEntries(json("{\"minecraft:arrow\": [200, 400]}"), issues);
        assertTrue(issues.isEmpty(), issues.toString());
        List<PriceTable.Entry> arrow = tiers.get("minecraft:arrow");
        assertEquals(1, arrow.size(), "one range tier, not two fixed tiers");
        assertNull(arrow.get(0).scope());
        assertEquals(new PriceRange(200, 400), arrow.get(0).range());
    }

    // ------------------------------------------------------------------
    // scoped prices
    // ------------------------------------------------------------------

    private static final String SCOPED = """
            {
              "minecraft:gold_ingot": [60, {"price": 120, "scope": {"only": ["skyblock-1"]}}],
              "minecraft:emerald": {"price": 5, "scope": {"only": ["skyblock-1"]}},
              "minecraft:quartz": {"price": 99, "scope": {"except": ["test-server"]}},
              "minecraft:arrow": {"price": [200, 400]},
              "minecraft:diamond": 100
            }
            """;

    @Test
    @DisplayName("on a matching identity the scoped price wins, elsewhere the default")
    void scopedEntryResolvesByIdentity() {
        assertEquals(new PriceRange(120, 120), range(SCOPED, "minecraft:gold_ingot", Set.of("skyblock-1")));
        assertEquals(new PriceRange(60, 60), range(SCOPED, "minecraft:gold_ingot", Set.of("smp-a")));
        assertEquals(new PriceRange(60, 60), range(SCOPED, "minecraft:gold_ingot", Set.of()));

        assertEquals(new PriceRange(5, 5), range(SCOPED, "minecraft:emerald", Set.of("skyblock-1")));
        assertNull(range(SCOPED, "minecraft:emerald", Set.of("smp-a")), "scoped-only entry is unpriced elsewhere");

        assertEquals(new PriceRange(99, 99), range(SCOPED, "minecraft:quartz", Set.of("smp-a")));
        assertNull(range(SCOPED, "minecraft:quartz", Set.of("test-server")), "blacklisted here");
        assertEquals(new PriceRange(99, 99), range(SCOPED, "minecraft:quartz", Set.of()), "blacklist off the list");

        // The old shapes are untouched by all of this.
        assertEquals(new PriceRange(200, 400), range(SCOPED, "minecraft:arrow", Set.of("skyblock-1")));
        assertEquals(new PriceRange(200, 400), range(SCOPED, "minecraft:arrow", Set.of("x")));
        assertEquals(new PriceRange(100, 100), range(SCOPED, "minecraft:diamond", Set.of("x")));
    }

    @Test
    @DisplayName("the identity answers to any one of its keys")
    void anyIdentityKeyMatches() {
        assertEquals(new PriceRange(120, 120),
                range(SCOPED, "minecraft:gold_ingot", Set.of("world", "skyblock-1")));
    }

    @Test
    @DisplayName("several scoped tiers: the first matching one in file order wins")
    void firstMatchingScopedTierWins() {
        String text = "{\"minecraft:x\": ["
                + "{\"price\": 1, \"scope\": {\"only\": [\"a\"]}},"
                + "{\"price\": 2, \"scope\": {\"except\": [\"b\"]}},"
                + "{\"price\": 3, \"scope\": {\"only\": [\"a\"]}},"
                + "10]}";
        assertEquals(new PriceRange(1, 1), range(text, "minecraft:x", Set.of("a")));
        assertEquals(new PriceRange(2, 2), range(text, "minecraft:x", Set.of("c")));
        assertEquals(new PriceRange(1, 1), range(text, "minecraft:x", Set.of("a", "c")),
                "file order, not best match");
        assertEquals(new PriceRange(10, 10), range(text, "minecraft:x", Set.of("b")), "nothing matches: the default");
    }

    @Test
    @DisplayName("scoped tiers without a matching identity fall back to the default, else unpriced")
    void defaultThenUnpriced() {
        String text = "{\"minecraft:x\": [{\"price\": 1, \"scope\": {\"only\": [\"a\"]}}],"
                + "\"minecraft:y\": [{\"price\": 1, \"scope\": {\"only\": [\"a\"]}}, 7]}";
        assertNull(range(text, "minecraft:x", Set.of("b")));
        assertEquals(new PriceRange(7, 7), range(text, "minecraft:y", Set.of("b")));
        assertEquals(new PriceRange(1, 1), range(text, "minecraft:y", Set.of("a")));
    }

    @Test
    @DisplayName("the hash follows the resolved table, so caches keyed on it stay correct")
    void hashFollowsTheResolvedTable() {
        List<String> issues = new ArrayList<>();
        Map<String, List<PriceTable.Entry>> tiers = PriceTable.parseEntries(json(SCOPED), issues);
        PriceTable skyblock = PriceTable.resolve(tiers, Set.of("skyblock-1"));
        PriceTable smp = PriceTable.resolve(tiers, Set.of("smp-a"));
        assertNotEquals(skyblock.hash(), smp.hash());
        assertEquals(5, skyblock.size());
        assertEquals(4, smp.size(), "emerald is scoped to skyblock-1 only, unpriced on smp-a");

        // A scoped table that resolves to an old-format one hashes the same.
        Map<String, List<PriceTable.Entry>> scopedFixed = PriceTable.parseEntries(
                json("{\"minecraft:diamond\": {\"price\": 100}}"), issues);
        assertEquals(HASH_C, PriceTable.resolve(scopedFixed, Set.of("x")).hash());
    }

    @Test
    @DisplayName("parseEntries keeps every tier in file order")
    void parseEntriesKeepsTiers() {
        List<String> issues = new ArrayList<>();
        Map<String, List<PriceTable.Entry>> tiers = PriceTable.parseEntries(json(SCOPED), issues);
        assertTrue(issues.isEmpty(), issues.toString());
        List<PriceTable.Entry> gold = tiers.get("minecraft:gold_ingot");
        assertEquals(2, gold.size());
        assertNull(gold.get(0).scope());
        assertEquals(new PriceRange(60, 60), gold.get(0).range());
        assertEquals(ScopeRule.Mode.ONLY, gold.get(1).scope().mode());
        assertEquals(List.of("skyblock-1"), gold.get(1).scope().keys());
        assertEquals(new PriceRange(120, 120), gold.get(1).range());
        assertNull(tiers.get("minecraft:arrow").get(0).scope(), "{price} without scope is the default");
        assertEquals(new PriceRange(200, 400), tiers.get("minecraft:arrow").get(0).range());
    }

    @Test
    @DisplayName("resolveUnscoped is scope-blind: the first tier of every key")
    void resolveUnscopedTakesFirstTier() {
        PriceTable t = PriceTable.resolveUnscoped(PriceTable.parseEntries(json(SCOPED), new ArrayList<>()));
        assertEquals(5, t.size());
        assertEquals(new PriceRange(60, 60), t.lookupRange("minecraft:gold_ingot"));
        assertEquals(new PriceRange(5, 5), t.lookupRange("minecraft:emerald"));
        assertEquals(new PriceRange(99, 99), t.lookupRange("minecraft:quartz"));
    }

    @Test
    @DisplayName("variant sub-keys support scopes like plain ids")
    void scopedVariantKey() {
        String text = "{\"tacz:ammo\": 100,"
                + "\"tacz:ammo#tacz:9mm\": [{\"price\": 300, \"scope\": {\"only\": [\"skyblock-1\"]}}, 150]}";
        assertEquals(new PriceRange(300, 300), range(text, "tacz:ammo#tacz:9mm", Set.of("skyblock-1")));
        assertEquals(new PriceRange(150, 150), range(text, "tacz:ammo#tacz:9mm", Set.of("smp")),
                "the default of the variant key");
        assertEquals(new PriceRange(100, 100), range(text, "tacz:ammo", Set.of("smp")),
                "the plain id is not touched by the variant's tiers");
    }

    // ------------------------------------------------------------------
    // malformed scoped values
    // ------------------------------------------------------------------

    @Test
    @DisplayName("malformed scoped values are reported and drop the whole key")
    void malformedScopedValues() {
        String[][] cases = {
                {"{\"minecraft:x\": {\"scope\": {\"only\": [\"a\"]}}}", "is missing \"price\""},
                {"{\"minecraft:x\": {\"price\": 5, \"typo\": 1}}", "unknown field 'typo'"},
                {"{\"minecraft:x\": {\"price\": 5, \"scope\": {\"only\": [], \"except\": []}}}", "\"scope\""},
                {"{\"minecraft:x\": {\"price\": 5, \"scope\": [\"a\"]}}", "\"scope\""},
                {"{\"minecraft:x\": {\"price\": -1}}", "must be a non-negative integer"},
                {"{\"minecraft:x\": {\"price\": \"five\"}}", "must be a non-negative integer"},
                {"{\"minecraft:x\": {\"price\": []}}", "range must be exactly [min, max]"},
                {"{\"minecraft:x\": {\"price\": null}}", "must be a non-negative integer"},
                {"{\"minecraft:x\": [5, 6, {\"price\": 7}]}", "prices without a scope"},
                {"{\"minecraft:x\": [{\"price\": 1}, {\"price\": 2}]}", "prices without a scope"},
                {"{\"minecraft:x\": [1, \"two\"]}", "range bounds must be non-negative integers"},
                {"{\"minecraft:x\": [1, null]}", "range bounds must be non-negative integers"},
                {"{\"minecraft:x\": [{\"price\": 1}, {\"scope\": [\"a\"]}]}", "is missing \"price\""},
                {"{\"minecraft:x\": {\"price\": [1, {\"price\": 2}]}}", "range bounds"},
        };
        for (String[] c : cases) {
            List<String> issues = new ArrayList<>();
            Map<String, List<PriceTable.Entry>> tiers = PriceTable.parseEntries(json(c[0]), issues);
            assertFalse(issues.isEmpty(), c[0]);
            assertTrue(issues.size() == 1 && issues.get(0).contains(c[1]),
                    c[0] + " -> " + issues + " (expected one issue containing \"" + c[1] + "\")");
            assertFalse(tiers.containsKey("minecraft:x"), c[0] + " must drop the key");
        }
    }

    @Test
    @DisplayName("one bad tier never poisons the other keys")
    void badTierIsLocal() {
        List<String> issues = new ArrayList<>();
        PriceTable t = PriceTable.parse(json("""
                {"minecraft:good": 10, "minecraft:bad": {"nope": 1}, "minecraft:also_good": [1, 2]}
                """), issues);
        // "unknown field 'nope'" + "missing price", both about minecraft:bad.
        assertEquals(2, issues.size(), issues.toString());
        assertTrue(issues.stream().allMatch(s -> s.startsWith("entry 'minecraft:bad'")), issues.toString());
        assertEquals(2, t.size());
        assertEquals(new PriceRange(10, 10), t.lookupRange("minecraft:good"));
        assertEquals(new PriceRange(1, 2), t.lookupRange("minecraft:also_good"));
    }

    @Test
    @DisplayName("an entry needs a priced range")
    void entryNeedsPrice() {
        assertTrue(PriceTable.parseEntries(json("{}"), new ArrayList<>()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new PriceTable.Entry(null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new PriceTable.Entry(PriceRange.UNPRICED, null));
        PriceTable.Entry plain = new PriceTable.Entry(new PriceRange(3, 3), null);
        assertNull(plain.scope());
        assertEquals(new PriceRange(3, 3), plain.range());
    }

    @Test
    @DisplayName("isValidKey mirrors the table key grammar")
    void isValidKey() {
        assertTrue(PriceTable.isValidKey("minecraft:diamond"));
        assertTrue(PriceTable.isValidKey("tacz:ammo#tacz:9mm"));
        assertFalse(PriceTable.isValidKey("NOT_A_KEY"));
        assertFalse(PriceTable.isValidKey("minecraft"));
        assertFalse(PriceTable.isValidKey(null));
    }
}
