package com.reclizer.csgobox.villager;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Config-intake coverage for the arms-dealer trade list
 * ({@code config/csbox/_villager_prices.json}) — the file a server owner
 * edits to tune what the villager sells. Mirrors the "村民交易列表按要求加载"
 * release-test item at the pure-Java layer: every documented field must land
 * in the record, malformed files/fields must degrade to defaults without
 * throwing, and the on-disk writer must round-trip.
 */
class VillagerPricingConfigTest {

    @Test
    @DisplayName("missing file falls back to the built-in defaults")
    void missingFileUsesDefaults(@TempDir Path dir) {
        VillagerPricingConfig cfg = VillagerPricingConfig.load(dir);
        assertEquals(VillagerPricingConfig.DEFAULT, cfg,
                "a fresh config dir must yield the documented defaults");
        assertEquals(9, cfg.key0Price(), "9 points = 1 key0 currency anchor");
        assertEquals(1.0, cfg.boxSellRatio(), 1.0e-9, "box sales default to zero margin");
        assertEquals(2.0, cfg.terminalKeyRatio(), 1.0e-9, "terminal = 2 key0");
        assertTrue(cfg.poolEnabled(), "random mineral pool is on by default");
    }

    @Test
    @DisplayName("every field in the file overrides its default")
    void fullFileOverridesEveryField(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(VillagerPricingConfig.FILE_NAME), """
                {
                  "enabled": false,
                  "buy_rate": 0.25,
                  "sell_markup": 1.5,
                  "fluctuation": 0.2,
                  "key0_price": 12,
                  "key0_fluctuation": 0.08,
                  "box_sell_ratio": 0.9,
                  "terminal_key_ratio": 3,
                  "pool_enabled": false,
                  "fallbacks": { "minecraft:iron_ingot": 40, "custom:gem": 7 }
                }
                """, StandardCharsets.UTF_8);

        VillagerPricingConfig cfg = VillagerPricingConfig.load(dir);

        assertFalse(cfg.enabled(), "enabled");
        assertEquals(0.25, cfg.buyRate(), 1.0e-9, "buy_rate");
        assertEquals(1.5, cfg.sellMarkup(), 1.0e-9, "sell_markup");
        assertEquals(0.2, cfg.fluctuation(), 1.0e-9, "fluctuation");
        assertEquals(12, cfg.key0Price(), "key0_price");
        assertEquals(0.08, cfg.key0Fluctuation(), 1.0e-9, "key0_fluctuation");
        assertEquals(0.9, cfg.boxSellRatio(), 1.0e-9, "box_sell_ratio");
        assertEquals(3.0, cfg.terminalKeyRatio(), 1.0e-9, "terminal_key_ratio");
        assertFalse(cfg.poolEnabled(), "pool_enabled");
        assertEquals(40, cfg.fallbackFor("minecraft:iron_ingot"), "fallback override");
        assertEquals(7, cfg.fallbackFor("custom:gem"), "new fallback key");
        assertEquals(200, cfg.fallbackFor("minecraft:diamond"),
                "untouched default fallbacks stay present");
    }

    @Test
    @DisplayName("malformed JSON degrades to defaults instead of throwing")
    void malformedFileUsesDefaults(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(VillagerPricingConfig.FILE_NAME),
                "{ \"enabled\": true, ", StandardCharsets.UTF_8);
        assertEquals(VillagerPricingConfig.DEFAULT, VillagerPricingConfig.load(dir),
                "a truncated file must not crash trade setup");
    }

    @Test
    @DisplayName("invalid known fields are reported and replaced one by one")
    void invalidFieldsFallBackPerField() {
        List<String> issues = new ArrayList<>();
        JsonObject json = JsonParser.parseString("""
                {
                  "buy_rate": 6.0,
                  "key0_price": -3,
                  "fluctuation": "not-a-number",
                  "fallbacks": {
                    "minecraft:iron_ingot": -1,
                    "minecraft:gold_ingot": "nope",
                    "custom:valid": 5
                  }
                }
                """).getAsJsonObject();

        VillagerPricingConfig cfg = VillagerPricingConfig.parse(json, issues);

        assertEquals(VillagerPricingConfig.DEFAULT.buyRate(), cfg.buyRate(), 1.0e-9,
                "out-of-range buy_rate keeps the default");
        assertEquals(VillagerPricingConfig.DEFAULT.key0Price(), cfg.key0Price(),
                "negative key0_price keeps the default");
        assertEquals(VillagerPricingConfig.DEFAULT.fluctuation(), cfg.fluctuation(), 1.0e-9,
                "non-numeric fluctuation keeps the default");
        assertEquals(50, cfg.fallbackFor("minecraft:iron_ingot"),
                "negative fallback is ignored, default survives");
        assertEquals(50, cfg.fallbackFor("minecraft:gold_ingot"),
                "non-numeric fallback is ignored, default survives");
        assertEquals(5, cfg.fallbackFor("custom:valid"), "valid fallback still applies");

        assertTrue(issues.stream().anyMatch(s -> s.contains("buy_rate")), "buy_rate issue");
        assertTrue(issues.stream().anyMatch(s -> s.contains("key0_price")), "key0_price issue");
        assertTrue(issues.stream().anyMatch(s -> s.contains("fluctuation")), "fluctuation issue");
        assertTrue(issues.stream().anyMatch(s -> s.contains("minecraft:iron_ingot")), "negative fallback issue");
        assertTrue(issues.stream().anyMatch(s -> s.contains("minecraft:gold_ingot")), "type fallback issue");
    }

    @Test
    @DisplayName("null root reports one issue and returns the defaults")
    void nullRootUsesDefaults() {
        List<String> issues = new ArrayList<>();
        assertEquals(VillagerPricingConfig.DEFAULT, VillagerPricingConfig.parse(null, issues));
        assertEquals(1, issues.size(), "exactly one root-shape issue");
    }

    @Test
    @DisplayName("toJson round-trips every field through parse")
    void toJsonRoundTrips() {
        VillagerPricingConfig source = new VillagerPricingConfig(
                false, 0.3, 1.25, 0.05, 11, 0.02, 0.8, 1.5, false,
                java.util.Map.of("minecraft:iron_ingot", 44, "custom:gem", 3));
        JsonObject json = JsonParser.parseString(source.toJson()).getAsJsonObject();
        List<String> issues = new ArrayList<>();

        VillagerPricingConfig parsed = VillagerPricingConfig.parse(json, issues);

        assertTrue(issues.isEmpty(), "writer output must parse without issues: " + issues);
        assertEquals(source.enabled(), parsed.enabled(), "enabled");
        assertEquals(source.buyRate(), parsed.buyRate(), 1.0e-9, "buyRate");
        assertEquals(source.sellMarkup(), parsed.sellMarkup(), 1.0e-9, "sellMarkup");
        assertEquals(source.fluctuation(), parsed.fluctuation(), 1.0e-9, "fluctuation");
        assertEquals(source.key0Price(), parsed.key0Price(), "key0Price");
        assertEquals(source.key0Fluctuation(), parsed.key0Fluctuation(), 1.0e-9, "key0Fluctuation");
        assertEquals(source.boxSellRatio(), parsed.boxSellRatio(), 1.0e-9, "boxSellRatio");
        assertEquals(source.terminalKeyRatio(), parsed.terminalKeyRatio(), 1.0e-9, "terminalKeyRatio");
        assertEquals(source.poolEnabled(), parsed.poolEnabled(), "poolEnabled");
        assertEquals(44, parsed.fallbackFor("minecraft:iron_ingot"), "fallback override survives");
        assertEquals(3, parsed.fallbackFor("custom:gem"), "custom fallback survives");
        assertTrue(source.toJson().contains("_doc"), "the on-disk form keeps its doc comment");
    }
}