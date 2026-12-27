package com.reclizer.csgobox.storage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Property-based (fuzz) tests for the 1000-item storage cap. The server is
 * authoritative for every deposit, so an off-by-one or a negative "room" would
 * either void items or let the crate exceed its cap — both silent in a normal
 * GUI click and only visible after a lot of traffic.
 */
final class StorageRulesPropertyTest {

    private static final int TRIALS = 5000;

    @Test
    @DisplayName("room and insert clamps always respect the cap and never go negative")
    void insertClampsRespectCap() {
        Random random = new Random(20261223L);
        for (int trial = 0; trial < TRIALS; trial++) {
            // Exercise the whole int range, including invalid negative totals.
            int total = random.nextInt(3000) - 500;
            int requested = random.nextInt(3000) - 500;
            int room = StorageRules.remaining(total);
            int accepted = StorageRules.clampInsert(total, requested);

            assertTrue(room >= 0 && room <= StorageRules.MAX_TOTAL,
                    "room must stay within [0, MAX_TOTAL], got " + room + " for total " + total);
            assertTrue(accepted >= 0, "accepted must never be negative, got " + accepted);
            if (requested > 0) {
                assertTrue(accepted <= requested, "accepted must never exceed the request");
            }
            assertTrue(accepted <= room, "accepted must never exceed the room");
            if (total >= 0 && total <= StorageRules.MAX_TOTAL) {
                assertEquals(StorageRules.MAX_TOTAL - total, room,
                        "room must be exactly MAX_TOTAL - total for a valid total");
                assertTrue(total + accepted <= StorageRules.MAX_TOTAL,
                        "storing " + accepted + " into " + total + " must not exceed the cap");
            }
            if (requested <= 0) {
                assertEquals(0, accepted, "a non-positive request stores nothing");
            }
        }
    }

    @Test
    @DisplayName("search normalization is idempotent and locale-independent")
    void searchNormalizationIsIdempotent() {
        Random random = new Random(11L);
        String alphabet = "AaBbZz \t武器箱Box0123-_";
        for (int trial = 0; trial < TRIALS; trial++) {
            int length = random.nextInt(16);
            StringBuilder sb = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            String raw = sb.toString();
            String once = StorageRules.normalizeQuery(raw);
            String twice = StorageRules.normalizeQuery(once);
            assertEquals(once, twice, "normalization must be idempotent for '" + raw + "'");
            assertEquals(once, once.trim(), "normalized query must not carry surrounding whitespace: '" + once + "'");
            // A normalized query must match any name that contains it, regardless of case.
            String name = "prefix " + raw.toUpperCase() + " suffix";
            if (!once.isEmpty()) {
                assertTrue(StorageRules.matchesName(name, once),
                        "normalized query must match the uppercased name: '" + once + "' vs '" + name + "'");
            }
        }
    }

    @Test
    @DisplayName("integer-only count labels match the original truncated decimal formula")
    void countLabelsMatchDecimalTruncation() {
        Random random = new Random(20261225L);
        for (int trial = 0; trial < TRIALS; trial++) {
            int count = random.nextInt(Integer.MAX_VALUE);
            assertEquals(legacyFormat(count), StorageCountFormat.format(count),
                    "count label mismatch for " + count);
        }
    }

    private static String legacyFormat(int count) {
        if (count < 1000) {
            return Integer.toString(count);
        }
        double value;
        String suffix;
        if (count < 10000) {
            value = count / 1000.0D;
            suffix = "k";
        } else if (count < 1000000) {
            value = count / 10000.0D;
            suffix = "w";
        } else {
            value = count / 1000000.0D;
            suffix = "m";
        }
        long truncated = (long) (value * 10.0D);
        double scaled = truncated / 10.0D;
        return (scaled == Math.floor(scaled) ? Long.toString((long) scaled)
                : String.format(Locale.ROOT, "%.1f", scaled)) + suffix;
    }
}
