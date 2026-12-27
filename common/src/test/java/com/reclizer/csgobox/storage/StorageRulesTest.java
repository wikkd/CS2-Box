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

    @Test
    @DisplayName("negative and extreme counts never abbreviate or overflow")
    void negativeAndOverflowCounts() {
        assertEquals("-1", StorageCountFormat.format(-1));
        assertEquals("-999", StorageCountFormat.format(-999));
        assertEquals("2147.4m", StorageCountFormat.format(Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("abbreviation truncates instead of rounding up")
    void abbreviationTruncates() {
        // 1999 / 1000.0 = 1.999 -> truncated 1.9, never 2.0
        assertEquals("1.9k", StorageCountFormat.format(1999));
        assertEquals("10w", StorageCountFormat.format(100000));
        assertEquals("15w", StorageCountFormat.format(150000));
        // 1_234_567 / 1e6 = 1.234567 -> truncated 1.2
        assertEquals("1.2m", StorageCountFormat.format(1234567));
    }

    @Test
    @DisplayName("capacity math clamps negative totals and non-positive requests")
    void capacityEdgeCases() {
        assertEquals(1000, StorageRules.remaining(-5));
        assertEquals(1000, StorageRules.remaining(Integer.MIN_VALUE));
        assertEquals(10, StorageRules.clampInsert(-5, 10));
        assertEquals(0, StorageRules.clampInsert(0, -1));
        assertEquals(0, StorageRules.clampInsert(StorageRules.MAX_TOTAL, Integer.MAX_VALUE));
        assertEquals(1000, StorageRules.clampInsert(0, Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("search treats null query as match-all and null name as no-match")
    void searchNullHandling() {
        assertEquals("", StorageRules.normalizeQuery(null));
        assertTrue(StorageRules.matchesName("x", null));
        assertTrue(StorageRules.matchesName(null, ""));
        assertFalse(StorageRules.matchesName(null, "x"));
    }

    @Test
    @DisplayName("distinct kind cap is decoupled from the 54-cell page size")
    void kindCapRule() {
        assertEquals(540, StorageRules.MAX_KINDS);
        assertTrue(StorageRules.canAddKind(0));
        assertTrue(StorageRules.canAddKind(54));
        assertTrue(StorageRules.canAddKind(539));
        assertFalse(StorageRules.canAddKind(540));
        assertFalse(StorageRules.canAddKind(1000));
    }
}
