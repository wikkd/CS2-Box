package com.reclizer.csgobox.storage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link StorageCountFormat} and {@link StorageRules}.
 */
final class StorageRulesTest {

    @Test
    @DisplayName("counts below 1000 stay plain decimal")
    void plainCounts() {
        assertEquals("0", StorageCountFormat.format(0));
        assertEquals("1", StorageCountFormat.format(1));
        assertEquals("999", StorageCountFormat.format(999));
    }

    @Test
    @DisplayName("thousands / ten-thousands / millions abbreviate with truncated single decimal")
    void abbreviatedCounts() {
        assertEquals("1k", StorageCountFormat.format(1000));
        assertEquals("1.5k", StorageCountFormat.format(1500));
        assertEquals("9.9k", StorageCountFormat.format(9999));
        assertEquals("1w", StorageCountFormat.format(10000));
        assertEquals("1.2w", StorageCountFormat.format(12345));
        assertEquals("99.9w", StorageCountFormat.format(999999));
        assertEquals("1m", StorageCountFormat.format(1000000));
        assertEquals("1.5m", StorageCountFormat.format(1500000));
    }

    @Test
    @DisplayName("capacity rule: 1000 total across any number of entries")
    void capacityRule() {
        assertEquals(1000, StorageRules.MAX_TOTAL);
        assertEquals(1000, StorageRules.remaining(0));
        assertEquals(0, StorageRules.remaining(1000));
        assertEquals(0, StorageRules.remaining(1200));
        assertEquals(250, StorageRules.clampInsert(750, 500));
        assertEquals(0, StorageRules.clampInsert(1000, 1));
        assertEquals(0, StorageRules.clampInsert(10, 0));
        assertEquals(37, StorageRules.clampInsert(10, 37));
    }

    @Test
    @DisplayName("search matching is trimmed, case-insensitive and substring based")
    void searchRule() {
        String query = StorageRules.normalizeQuery("  武器 ");
        assertEquals("武器", query);
        assertTrue(StorageRules.matchesName("武器箱", query));
        assertTrue(StorageRules.matchesName("Weapon Crate", StorageRules.normalizeQuery("crate")));
        assertTrue(StorageRules.matchesName("anything", StorageRules.normalizeQuery("  ")));
        assertFalse(StorageRules.matchesName("Weapon Crate", StorageRules.normalizeQuery("ak47")));
        assertFalse(StorageRules.matchesName(null, "x"));
    }
}
