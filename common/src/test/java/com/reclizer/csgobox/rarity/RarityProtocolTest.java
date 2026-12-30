package com.reclizer.csgobox.rarity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RarityProtocolTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("canonical grades map 1..5 to the five semantic keys")
    void canonicalGradeMapping() {
        assertEquals(List.of("consumer", "industrial", "mil_spec", "restricted", "classified"),
                RarityProtocol.SEMANTIC_KEYS);
        assertEquals("consumer", RarityProtocol.semanticForGrade(1));
        assertEquals("industrial", RarityProtocol.semanticForGrade(2));
        assertEquals("mil_spec", RarityProtocol.semanticForGrade(3));
        assertEquals("restricted", RarityProtocol.semanticForGrade(4));
        assertEquals("classified", RarityProtocol.semanticForGrade(5));
        // Defensive clamps for out-of-range legacy values.
        assertEquals("consumer", RarityProtocol.semanticForGrade(0));
        assertEquals("consumer", RarityProtocol.semanticForGrade(-3));
        assertEquals("classified", RarityProtocol.semanticForGrade(6));
    }

    @Test
    @DisplayName("custom tier counts spread evenly across the five semantic tiers")
    void customTierCountSpreads() {
        assertEquals("consumer", RarityProtocol.semanticForLevel(1, 3));
        assertEquals("mil_spec", RarityProtocol.semanticForLevel(2, 3));
        assertEquals("classified", RarityProtocol.semanticForLevel(3, 3));
        // Single-tier boxes anchor at consumer (the base tier).
        assertEquals("consumer", RarityProtocol.semanticForLevel(1, 1));
    }

    @Test
    @DisplayName("unknown semantic keys normalize to null instead of inventing a tier")
    void unknownSemanticNormalsToNull() {
        assertEquals("classified", RarityProtocol.normalizeSemantic("classified"));
        assertNull(RarityProtocol.normalizeSemantic("mythic"));
        assertNull(RarityProtocol.normalizeSemantic(null));
        assertEquals(-1, RarityProtocol.indexOf("nope"));
        assertEquals(4, RarityProtocol.indexOf("classified"));
    }

    @Test
    @DisplayName("map resolves explicitly configured targets only")
    void mapResolvesOnlyConfiguredTargets() {
        List<RarityMapParser.Diagnostic> diagnostics = new ArrayList<>();
        String json = """
                {
                  "defaults": { "color": { "consumer": "#AAAAAA", "classified": "0xFFAA00" } },
                  "targets": {
                    "vanilla": { "classified": "epic", "restricted": "rare" },
                    "apotheosis": { "classified": "apotheosis:mythic" }
                  }
                }
                """;
        RarityMap map = RarityMapParser.parse(json, "rarity_map.json", diagnostics);
        assertNotNull(map);
        assertTrue(diagnostics.isEmpty());
        assertEquals("epic", map.resolve("vanilla", "classified"));
        assertEquals("epic", map.resolveGrade("vanilla", 5));
        assertEquals("apotheosis:mythic", map.resolveGrade("apotheosis", 5));
        assertNull(map.resolveGrade("vanilla", 1));
        assertNull(map.resolve("missing_mod", "classified"));
        assertEquals("#AAAAAA", map.defaultColor("consumer"));
        assertTrue(map.hasTarget("vanilla"));
        assertFalse(map.hasTarget("missing_mod"));
        assertFalse(map.isEmpty());
    }

    @Test
    @DisplayName("structural errors reject the whole file with diagnostics")
    void structuralErrorsRejectFile() {
        List<RarityMapParser.Diagnostic> diagnostics = new ArrayList<>();
        RarityMap map = RarityMapParser.parse("""
                { "targets": { "vanilla": { "classified": "Not Valid!" } } }
                """, "rarity_map.json", diagnostics);
        assertNull(map);
        assertTrue(diagnostics.stream().anyMatch(d -> !d.warning()));

        diagnostics.clear();
        map = RarityMapParser.parse("[1,2,3]", "rarity_map.json", diagnostics);
        assertNull(map);
        assertTrue(diagnostics.stream().anyMatch(d -> !d.warning()));

        diagnostics.clear();
        map = RarityMapParser.parse("""
                { "targets": { "BAD NAME": {} } }
                """, "rarity_map.json", diagnostics);
        assertNull(map);
        assertTrue(diagnostics.stream().anyMatch(d -> !d.warning()));
    }

    @Test
    @DisplayName("unknown keys and semantic keys warn but keep the usable map")
    void unknownKeysWarnAndKeepMap() {
        List<RarityMapParser.Diagnostic> diagnostics = new ArrayList<>();
        RarityMap map = RarityMapParser.parse("""
                {
                  "future_field": true,
                  "targets": {
                    "vanilla": { "classified": "epic", "mythical": "legendary" }
                  }
                }
                """, "rarity_map.json", diagnostics);
        assertNotNull(map);
        assertEquals("epic", map.resolve("vanilla", "classified"));
        assertNull(map.resolve("vanilla", "mythical"));
        assertTrue(diagnostics.stream().anyMatch(RarityMapParser.Diagnostic::warning));
        assertFalse(diagnostics.stream().anyMatch(d -> !d.warning()));
    }

    @Test
    @DisplayName("config loader writes the empty default and publishes diagnostics")
    void configLoaderWritesDefault() throws Exception {
        RarityConfig.LoadResult result = RarityConfig.load(tempDir);
        assertNotNull(result.map());
        assertTrue(result.map().isEmpty());
        assertTrue(result.diagnostics().isEmpty());
        Path file = tempDir.resolve(RarityMap.FILE_NAME);
        assertTrue(Files.exists(file));
        assertEquals(RarityMap.DEFAULT_JSON, Files.readString(file));

        // A corrupt edit is rejected and does not throw.
        Files.writeString(file, "{ not json");
        RarityConfig.LoadResult broken = RarityConfig.load(tempDir);
        assertNull(broken.map());
        assertTrue(broken.diagnostics().stream().anyMatch(d -> !d.warning()));
    }

    @Test
    @DisplayName("registry publishes maps and resolves grades")
    void registryPublishes() {
        RarityMap previous = RarityMapRegistry.get();
        try {
            RarityMapRegistry.set(RarityMap.EMPTY);
            assertNull(RarityMapRegistry.resolveForGrade("vanilla", 5));
            assertEquals("classified", RarityMapRegistry.semanticForGrade(5));
            RarityMap map = new RarityMap(
                    java.util.Map.of("vanilla", java.util.Map.of("classified", "epic")),
                    java.util.Map.of());
            RarityMapRegistry.set(map);
            assertEquals("epic", RarityMapRegistry.resolveForGrade("vanilla", 5));
            assertNull(RarityMapRegistry.resolveForGrade("vanilla", 1));
        } finally {
            RarityMapRegistry.set(previous);
        }
    }
}
