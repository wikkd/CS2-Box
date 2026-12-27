package com.reclizer.csgobox.storage;

/**
 * Compact count labels for the storage component's grid cells, modelled on
 * the InfiniteStack convention:
 *
 * <ul>
 *   <li>{@code < 1000} — plain decimal ({@code 999});</li>
 *   <li>{@code 1000 .. 9999} — one decimal of thousands ({@code 1.2k});</li>
 *   <li>{@code 10000 .. 999999} — one decimal of ten-thousands ({@code 1.2w});</li>
 *   <li>{@code >= 1000000} — one decimal of millions ({@code 1.2m}).</li>
 * </ul>
 *
 * The decimal is truncated (never rounded up) and a trailing {@code .0} is
 * dropped, so the label is deterministic and never overstates the count.
 * Pure JDK math, safe for the common source set.
 */
public final class StorageCountFormat {
    private StorageCountFormat() {
    }

    public static String format(int count) {
        if (count < 1000) {
            return Integer.toString(count);
        }
        if (count < 10000) {
            return oneDecimal(count / 1000, (count % 1000) / 100) + "k";
        }
        if (count < 1000000) {
            return oneDecimal(count / 10000, (count % 10000) / 1000) + "w";
        }
        return oneDecimal(count / 1000000, (count % 1000000) / 100000) + "m";
    }

    /** Integer-only truncation: one decimal, no trailing .0 and no Formatter allocation. */
    private static String oneDecimal(int whole, int tenth) {
        return tenth == 0 ? Integer.toString(whole) : whole + "." + tenth;
    }
}
