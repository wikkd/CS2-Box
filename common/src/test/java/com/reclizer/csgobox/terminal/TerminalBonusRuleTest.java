package com.reclizer.csgobox.terminal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link TerminalBonusRule} — the terminal sixth-offer pity rule.
 */
final class TerminalBonusRuleTest {

    private static final float[] WEARS = {0.60F, 0.70F, 0.80F, 0.90F, 0.95F};
    private static final int[] GRADES = {1, 2, 1, 2, 1};

    private static TerminalBonusRule.Streak streak() {
        return TerminalBonusRule.trailingStreak(5, r -> WEARS[r - 1], r -> GRADES[r - 1]);
    }

    private static Random fixed(float value) {
        return new Random() {
            @Override
            public float nextFloat() {
                return value;
            }
        };
    }

    @Test
    @DisplayName("poor offer requires both BS-band wear and a low grade")
    void poorOfferBoundaries() {
        assertTrue(TerminalBonusRule.isPoorOffer(0.45F, 1));
        assertTrue(TerminalBonusRule.isPoorOffer(1F, 2));
        assertFalse(TerminalBonusRule.isPoorOffer(0.4499F, 1));
        assertFalse(TerminalBonusRule.isPoorOffer(0.9F, 3));
        assertFalse(TerminalBonusRule.isPoorOffer(0.9F, 0));
    }

    @Test
    @DisplayName("trailing streak counts only the consecutive poor run at the tail")
    void trailingStreak() {
        TerminalBonusRule.Streak s = streak();
        assertNotNull(s);
        assertEquals(5, s.length());
        assertEquals(2, s.maxGrade());
        assertEquals(0.60F, s.minWear(), 1e-6F);
        assertTrue(s.qualifies());

        // One good (low-wear) round at the tail resets the streak.
        TerminalBonusRule.Streak broken = TerminalBonusRule.trailingStreak(5,
                r -> r == 5 ? 0.05F : WEARS[r - 1], r -> GRADES[r - 1]);
        assertNull(broken, "a good final offer must not trigger the pity");

        // A high-grade round at the tail resets the streak too.
        TerminalBonusRule.Streak highGrade = TerminalBonusRule.trailingStreak(5,
                r -> WEARS[r - 1], r -> r == 5 ? 4 : GRADES[r - 1]);
        assertNull(highGrade);

        // Two poor rounds at the tail are not enough.
        TerminalBonusRule.Streak shortRun = TerminalBonusRule.trailingStreak(5,
                r -> r <= 3 ? 0.05F : WEARS[r - 1], r -> GRADES[r - 1]);
        assertNull(shortRun, "MIN_STREAK = 3 consecutive poor offers required");
    }

    @Test
    @DisplayName("trailing streak respects the configured regular round cap")
    void trailingStreakUsesBaseRounds() {
        TerminalBonusRule.Streak s = TerminalBonusRule.trailingStreak(3,
                r -> WEARS[r - 1], r -> GRADES[r - 1]);
        assertNotNull(s);
        assertEquals(3, s.length());
        assertEquals(2, s.maxGrade());
        assertEquals(0.60F, s.minWear(), 1e-6F);
    }

    @Test
    @DisplayName("pity trigger follows the probability threshold and never fires without a streak")
    void triggerChance() {
        TerminalBonusRule.Streak s = streak();
        assertTrue(TerminalBonusRule.shouldTrigger(s, fixed(TerminalBonusRule.TRIGGER_CHANCE - 0.001F)));
        assertFalse(TerminalBonusRule.shouldTrigger(s, fixed(TerminalBonusRule.TRIGGER_CHANCE)));
        assertFalse(TerminalBonusRule.shouldTrigger(null, fixed(0F)));
        assertFalse(TerminalBonusRule.shouldTrigger(
                TerminalBonusRule.trailingStreak(5, r -> 0.01F, r -> 1), fixed(0F)));
    }

    @Test
    @DisplayName("bonus wear is strictly below every bad offer and in the low-wear bands")
    void bonusWearLowers() {
        TerminalBonusRule.Streak s = streak();
        float ceiling = TerminalBonusRule.bonusWearCeiling(s);
        assertTrue(ceiling > 0F && ceiling <= TerminalBonusRule.BONUS_WEAR_MAX);
        assertTrue(ceiling < s.minWear(), "wear must strictly decrease");
        // Sampling rnd.nextFloat() * ceiling is always < ceiling < minWear.
        assertTrue(new Random(42).nextFloat() * ceiling < s.minWear());
        // Even the least worn BS offer (0.45) yields a strictly lower ceiling.
        assertEquals(0.15F, TerminalBonusRule.bonusWearCeiling(
                new TerminalBonusRule.Streak(3, 2, TerminalBonusRule.HIGH_WEAR_MIN)), 1e-6F);
    }

    @Test
    @DisplayName("bonus grade is strictly above the highest grade in the streak")
    void bonusGradeUpgrades() {
        assertEquals(3, TerminalBonusRule.bonusMinGrade(new TerminalBonusRule.Streak(3, 2, 0.9F)));
        assertEquals(2, TerminalBonusRule.bonusMinGrade(new TerminalBonusRule.Streak(3, 1, 0.9F)));
        assertEquals(5, TerminalBonusRule.bonusMinGrade(new TerminalBonusRule.Streak(3, 4, 0.9F)));
        assertEquals(5, TerminalBonusRule.bonusMinGrade(new TerminalBonusRule.Streak(3, 5, 0.9F)));
    }

    @Test
    @DisplayName("bonus round sits immediately after the regular script")
    void bonusRoundNumber() {
        assertEquals(NegotiationModel.MAX_ROUNDS + 1, TerminalBonusRule.BONUS_ROUND);
    }
}
