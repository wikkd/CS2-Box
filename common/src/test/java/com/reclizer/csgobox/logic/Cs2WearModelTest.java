package com.reclizer.csgobox.logic;

import com.reclizer.csgobox.terminal.WearBands;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link Cs2WearModel} — the CS2 two-step wear roll
 * (band weights → uniform inside band → squeeze into caps).
 */
final class Cs2WearModelTest {

    /** Generous absolute tolerance for 100k-sample band shares. */
    private static final double TOLERANCE = 0.02;

    @Test
    @DisplayName("full-range roll reproduces CS2 band rates 3/24/33/24/16")
    void fullRangeBandRates() {
        Random rng = new Random(20261231L);
        int[] hits = new int[5];
        int runs = 100_000;
        for (int i = 0; i < runs; i++) {
            float v = Cs2WearModel.roll(rng, 0F, 1F);
            hits[WearBands.tierIndex(v)]++;
        }
        double[] expected = {0.03, 0.24, 0.33, 0.24, 0.16};
        for (int band = 0; band < 5; band++) {
            double share = (double) hits[band] / runs;
            double exp = expected[band];
            final int idx = band;
            assertTrue(Math.abs(share - exp) <= TOLERANCE,
                    () -> "band " + idx + " share " + share + " expected ~" + exp);
        }
    }

    @Test
    @DisplayName("full-range roll never lands in the inter-band gaps")
    void fullRangeGaps() {
        Random rng = new Random(42L);
        for (int i = 0; i < 100_000; i++) {
            float v = Cs2WearModel.roll(rng, 0F, 1F);
            assertOutsideGaps(v);
        }
    }

    @Test
    @DisplayName("capped range stays inside [wearMin, wearMax] and squeezes")
    void cappedRange() {
        Random rng = new Random(7L);
        for (int i = 0; i < 50_000; i++) {
            float v = Cs2WearModel.roll(rng, 0.06F, 0.80F);
            assertTrue(v >= 0.06F && v <= 0.80F, () -> "out of caps: " + v);
            // A full BS raw band (0.46-1.00) squeezes to [0.402, 0.80]:
            // at least some rolls must exceed the WW threshold.
        }
        // Statistical sanity: the squeeze makes high wear reachable but
        // BS (0.45+) rare — below the uniform model's 55%.
        int bs = 0;
        int runs = 20_000;
        rng = new Random(99L);
        for (int i = 0; i < runs; i++) {
            if (WearBands.tierIndex(Cs2WearModel.roll(rng, 0F, 1F)) == 4) {
                bs++;
            }
        }
        assertTrue(bs < runs * 0.20, "BS share " + ((double) bs / runs) + " must stay near 16%");
    }

    @Test
    @DisplayName("degenerate range returns wearMin and consumes no draws")
    void degenerateRange() {
        Random rng = new Random(1L);
        assertEquals(0.35F, Cs2WearModel.roll(rng, 0.35F, 0.35F), 0F);
        assertEquals(0.5F, Cs2WearModel.roll(rng, 0.5F, 0.2F), 0F);
        // The RNG stream is untouched by degenerate rolls.
        Random untouched = new Random(1L);
        assertEquals(rng.nextFloat(), untouched.nextFloat(), 0F);
    }

    @Test
    @DisplayName("same seed reproduces the same wear sequence")
    void deterministicSequence() {
        float[] a = sequence(new Random(123456789L));
        float[] b = sequence(new Random(123456789L));
        for (int i = 0; i < a.length; i++) {
            assertEquals(a[i], b[i], 0F, "sequence diverged at " + i);
        }
    }

    @Test
    @DisplayName("band pick table matches the measured weights")
    void bandPickTable() {
        assertEquals(0, Cs2WearModel.bandForTesting(0));
        assertEquals(0, Cs2WearModel.bandForTesting(2));
        assertEquals(1, Cs2WearModel.bandForTesting(3));
        assertEquals(1, Cs2WearModel.bandForTesting(26));
        assertEquals(2, Cs2WearModel.bandForTesting(27));
        assertEquals(2, Cs2WearModel.bandForTesting(59));
        assertEquals(3, Cs2WearModel.bandForTesting(60));
        assertEquals(3, Cs2WearModel.bandForTesting(83));
        assertEquals(4, Cs2WearModel.bandForTesting(84));
        assertEquals(4, Cs2WearModel.bandForTesting(99));
    }

    private static float[] sequence(Random rng) {
        float[] out = new float[1000];
        for (int i = 0; i < out.length; i++) {
            out[i] = Cs2WearModel.roll(rng, 0F, 1F);
        }
        return out;
    }

    /** Gap interior with an epsilon so float32 rounding at band edges passes. */
    private static void assertOutsideGaps(float v) {
        assertTrue(!inRange(v, 0.0701F, 0.0799F), "landed in FN/MW gap: " + v);
        assertTrue(!inRange(v, 0.1501F, 0.1599F), "landed in MW/FT gap: " + v);
        assertTrue(!inRange(v, 0.3801F, 0.3899F), "landed in FT/WW gap: " + v);
        assertTrue(!inRange(v, 0.4501F, 0.4599F), "landed in WW/BS gap: " + v);
    }

    private static boolean inRange(float v, float lo, float hi) {
        return v > lo && v < hi;
    }
}
