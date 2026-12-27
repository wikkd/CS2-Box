package com.reclizer.csgobox.storage;

import java.util.Locale;

/**
 * Player-facing rules of the storage component: a fixed total capacity of
 * 1000 stored boxes/terminals (any mix), unlimited count per same-kind entry,
 * and case-insensitive name search. Pure JDK, safe for the common source set.
 */
public final class StorageRules {
    /** Total number of boxes / terminals the block can hold across all cells. */
    public static final int MAX_TOTAL = 1000;

    /** Distinct stored kinds (one entry per kind), 10 pages of 54 cells.
     *  Kept separate from the page size so paging works past one page while
     *  NBT/component payloads stay bounded. */
    public static final int MAX_KINDS = 540;

    private StorageRules() {
    }

    /** Whether one more distinct kind may be added to a crate with {@code kinds} entries. */
    public static boolean canAddKind(int kinds) {
        return kinds < MAX_KINDS;
    }

    /** Free room left for the given current total (never negative). */
    public static int remaining(int total) {
        return Math.max(0, MAX_TOTAL - Math.max(0, total));
    }

    /** How many of a requested amount actually fit (0..requested). */
    public static int clampInsert(int total, int requested) {
        if (requested <= 0) {
            return 0;
        }
        return Math.min(requested, remaining(total));
    }

    /** Lower-cased, trimmed search query for substring matching. */
    public static String normalizeQuery(String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    }

    /** Whether an item display name matches an already-normalized query. */
    public static boolean matchesName(String displayName, String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) {
            return true;
        }
        return displayName != null && displayName.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }
}
