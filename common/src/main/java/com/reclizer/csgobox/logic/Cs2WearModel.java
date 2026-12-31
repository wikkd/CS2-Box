package com.reclizer.csgobox.logic;

import java.util.Random;

/**
 * CS2-style two-step wear roll (opt-in {@code "wear_model": "cs2"}).
 *
 * <p>Reverse-engineered distribution (CSFloat FloatDB 2020, cross-checked by
 * cs2.sh / cs2cases.cc simulators): the game does NOT roll a uniform float
 * over {@code [0,1]} — it first picks one of the five raw wear bands with
 * fixed weights, samples uniformly inside that band, then squeezes the value
 * linearly into the skin's {@code [min_wear, max_wear]} caps:</p>
 *
 * <pre>
 *   raw bands (with Valve's inter-band gaps):  weight
 *   FN  0.00 - 0.07                             3%
 *   MW  0.08 - 0.15                            24%
 *   FT  0.16 - 0.38                            33%
 *   WW  0.39 - 0.45                            24%
 *   BS  0.46 - 1.00                            16%
 *
 *   final = u * (max_wear - min_wear) + min_wear
 * </pre>
 *
 * <p>The gaps (0.07–0.08, 0.15–0.16, 0.38–0.39, 0.45–0.46) are part of the
 * measured model: unboxed floats never land there (trade-ups bypass them —
 * this mod's Trade Up re-rolls, which is a separate design decision, so the
 * gaps apply here too). For a full-range box ({@code [0,1]}) this yields the
 * measured band rates 3/24/33/24/16 instead of the uniform 7/8/23/7/55.</p>
 *
 * <p>Band membership of the final float is still decided by the standard
 * {@code WearBands} thresholds — the squeeze decides which band a roll lands
 * in, exactly like CS2. Pure JDK (CONSTRAINT-001); band draw shares the one
 * unbiased {@link OddsCalculator#nextBoundedLong} implementation.</p>
 */
public final class Cs2WearModel {

    /** Raw band lower bounds (inclusive), parallel to {@link #BAND_WEIGHT}. */
    private static final float[] BAND_LO = {0.00F, 0.08F, 0.16F, 0.39F, 0.46F};

    /** Raw band upper bounds (exclusive), parallel to {@link #BAND_WEIGHT}. */
    private static final float[] BAND_HI = {0.07F, 0.15F, 0.38F, 0.45F, 1.00F};

    /** Raw band weights in percent (CSFloat 2020 full-range measurements). */
    private static final int[] BAND_WEIGHT = {3, 24, 33, 24, 16};

    /** Sum of {@link #BAND_WEIGHT} (exactly 100). */
    private static final long TOTAL_WEIGHT = 100L;

    private Cs2WearModel() {
    }

    /**
     * One CS2-style wear roll within {@code [wearMin, wearMax]}: two RNG
     * draws (band pick, then uniform inside the band), then the linear
     * squeeze. Degenerate ranges ({@code wearMax <= wearMin}) return
     * {@code wearMin} without drawing, matching the legacy single-draw
     * fallback shape.
     *
     * @param rng     random source (server CSPRNG discipline unchanged)
     * @param wearMin lower cap (entry {@code wear[0]})
     * @param wearMax upper cap (entry {@code wear[1]})
     * @return wear fraction in {@code [wearMin, wearMax]}
     */
    public static float roll(Random rng, float wearMin, float wearMax) {
        float span = wearMax - wearMin;
        if (!(span > 0F)) {
            return wearMin;
        }
        long rn = OddsCalculator.nextBoundedLong(rng, TOTAL_WEIGHT);
        int band = 0;
        long running = 0L;
        for (int i = 0; i < BAND_WEIGHT.length; i++) {
            running += BAND_WEIGHT[i];
            band = i;
            if (rn < running) {
                break;
            }
        }
        float u = BAND_LO[band] + rng.nextFloat() * (BAND_HI[band] - BAND_LO[band]);
        float v = u * span + wearMin;
        // Float32 rounding guard: keep the result inside the caps.
        if (v < wearMin) {
            return wearMin;
        }
        if (v > wearMax) {
            return wearMax;
        }
        return v;
    }

    /** Index of the raw band a raw (pre-squeeze) uniform value falls in. */
    static int bandForTesting(long roll) {
        long running = 0L;
        for (int i = 0; i < BAND_WEIGHT.length; i++) {
            running += BAND_WEIGHT[i];
            if (roll < running) {
                return i;
            }
        }
        return BAND_WEIGHT.length - 1;
    }
}
