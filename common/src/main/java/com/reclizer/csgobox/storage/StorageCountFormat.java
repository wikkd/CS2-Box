package com.reclizer.csgobox.storage;

import java.util.Locale;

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
        if (count < 0) {
            return Integer.toString(count);
        }
        if (count < 1000) {
            return Integer.toString(count);
        }
        if (count < 10000) {
            return trimToOneDecimal(count / 1000.0D) + "k";
        }
        if (count < 1000000) {
            return trimToOneDecimal(count / 10000.0D) + "w";
        }
        return trimToOneDecimal(count / 1000000.0D) + "m";
    }

    private static String trimToOneDecimal(double value) {
        long truncated = (long) (value * 10.0D);
        double scaled = truncated / 10.0D;
        if (scaled == Math.floor(scaled)) {
            return Long.toString((long) scaled);
        }
        return String.format(Locale.ROOT, "%.1f", scaled);
    }
}
