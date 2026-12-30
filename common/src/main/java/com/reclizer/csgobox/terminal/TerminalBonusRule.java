package com.reclizer.csgobox.terminal;

import java.util.Random;
import java.util.function.IntFunction;

/**
 * Terminal "sixth offer" pity rule: when a negotiation keeps offering
 * high-wear, low-grade items in a row, the dealer may pull one better piece
 * out of the crate as a final (sixth) offer — strictly lower wear and a
 * strictly higher box grade than the whole bad streak.
 *
 * <p>Pure Java (no MC imports — CONSTRAINT-001). The rule is evaluated once
 * when a server session is created against the pre-sampled rounds, so the
 * extra offer is transportable, persistable and identical on reopen. The
 * player still has to survive the regular rounds (by rejecting them) to see
 * the sixth offer; accepting any earlier round ends the negotiation as
 * usual.</p>
 */
public final class TerminalBonusRule {

    /** A "high wear" offer: Battle-Scarred band and above (WearBands tier 4). */
    public static final float HIGH_WEAR_MIN = 0.45F;

    /** A "low grade" offer: consumer (1) or industrial (2). */
    public static final int LOW_GRADE_MAX = 2;

    /** Number of consecutive poor offers needed before the pity roll. */
    public static final int MIN_STREAK = 3;

    /** Probability of the sixth offer once the streak qualifies. */
    public static final float TRIGGER_CHANCE = 0.35F;

    /** The sixth offer's wear is capped at the Factory-New / Minimal-Wear bands. */
    public static final float BONUS_WEAR_MAX = 0.15F;

    /** The sixth offer's wear must drop by at least this much from every bad offer. */
    public static final float BONUS_WEAR_DROP = 0.30F;

    /** Highest box grade. */
    public static final int MAX_GRADE = 5;

    /** Round number of the bonus offer (regular script is {@link NegotiationModel#MAX_ROUNDS}). */
    public static final int BONUS_ROUND = NegotiationModel.BONUS_ROUND;

    /** The qualifying trailing streak of poor offers, summarised for the upgrade. */
    public record Streak(int length, int maxGrade, float minWear) {
        public boolean qualifies() {
            return length >= MIN_STREAK;
        }
    }

    private TerminalBonusRule() {
    }

    /** True when one offer is both high-wear and low-grade. */
    public static boolean isPoorOffer(float wearVal, int grade) {
        return wearVal >= HIGH_WEAR_MIN && grade >= 1 && grade <= LOW_GRADE_MAX;
    }

    /**
     * Longest run of poor offers ending at {@code baseRounds} (the last
     * regular round). Returns null when the run is shorter than
     * {@link #MIN_STREAK}, so a single bad roll never triggers the pity.
     */
    public static Streak trailingStreak(int baseRounds, IntFunction<Float> wearOf,
                                        IntFunction<Integer> gradeOf) {
        int length = 0;
        int maxGrade = 0;
        float minWear = 1F;
        for (int r = baseRounds; r >= 1; r--) {
            float wear = wearOf.apply(r);
            int grade = gradeOf.apply(r);
            if (!isPoorOffer(wear, grade)) {
                break;
            }
            length++;
            maxGrade = Math.max(maxGrade, grade);
            minWear = Math.min(minWear, wear);
        }
        return length >= MIN_STREAK ? new Streak(length, maxGrade, minWear) : null;
    }

    /** Probability roll for the sixth offer; false when no streak qualifies. */
    public static boolean shouldTrigger(Streak streak, Random rnd) {
        return streak != null && streak.qualifies() && rnd.nextFloat() < TRIGGER_CHANCE;
    }

    /**
     * Exclusive upper bound for the sixth offer's wear: strictly below every
     * wear in the qualifying streak, and within the low-wear bands.
     * Sampling {@code rnd.nextFloat() * ceiling} always lowers the wear.
     */
    public static float bonusWearCeiling(Streak streak) {
        if (streak == null || !streak.qualifies()) {
            return 0F;
        }
        return Math.max(0F, Math.min(BONUS_WEAR_MAX, streak.minWear() - BONUS_WEAR_DROP));
    }

    /** Minimum grade for the sixth offer: strictly above the worst grade in the streak. */
    public static int bonusMinGrade(Streak streak) {
        if (streak == null || !streak.qualifies()) {
            return 1;
        }
        return Math.min(MAX_GRADE, Math.max(2, streak.maxGrade() + 1));
    }
}
