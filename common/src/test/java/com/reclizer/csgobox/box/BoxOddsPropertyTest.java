package com.reclizer.csgobox.box;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Property-based (fuzz) tests for the probability kernel behind JEI/REI/EMI
 * odds and the server roll. Random weight vectors catch drift that a handful
 * of hand-picked examples miss: a grade chance outside [0, 1], chances that no
 * longer sum to 1, or weighted item chances that disagree with the grade
 * chance would all show up as "the displayed odds are a lie".
 */
final class BoxOddsPropertyTest {

    private static final int TRIALS = 1000;

    @Test
    @DisplayName("grade chances always form a probability distribution over positive weights")
    void gradeChancesFormDistribution() {
        Random random = new Random(20261223L);
        for (int trial = 0; trial < TRIALS; trial++) {
            int grades = 1 + random.nextInt(8);
            int[] weights = new int[grades];
            int positives = 0;
            for (int i = 0; i < grades; i++) {
                // Mix zero, negative and positive weights; only positives count.
                weights[i] = random.nextInt(11) - 3;
                if (weights[i] > 0) {
                    positives++;
                }
            }
            long total = BoxOdds.totalWeight(weights);
            double sum = 0.0;
            for (int level = 1; level <= grades; level++) {
                double chance = BoxOdds.gradeChance(weights, level);
                assertTrue(chance >= 0.0 && chance <= 1.0,
                        "grade chance out of range: " + chance + " for weights " + java.util.Arrays.toString(weights));
                if (weights[level - 1] <= 0) {
                    assertEquals(0.0, chance, 0.0, "non-positive weight must be unreachable");
                }
                sum += chance;
            }
            if (positives == 0) {
                assertEquals(0L, total, "all non-positive weights have zero total");
                assertEquals(0.0, sum, 0.0, "no positive weight means no chance at all");
            } else {
                assertEquals(1.0, sum, 1e-12, "grade chances must sum to 1 for weights " + java.util.Arrays.toString(weights));
            }
            // Out-of-range levels are unreachable, never negative or wrapping.
            assertEquals(0.0, BoxOdds.gradeChance(weights, 0), 0.0, "level 0 is out of range");
            assertEquals(0.0, BoxOdds.gradeChance(weights, grades + 1), 0.0, "level past the end is out of range");
        }
    }

    @Test
    @DisplayName("weighted item chances sum to the grade chance and ignore non-positive weights")
    void weightedItemChancesSumToGradeChance() {
        Random random = new Random(7L);
        for (int trial = 0; trial < TRIALS; trial++) {
            int grades = 1 + random.nextInt(5);
            int[] weights = new int[grades];
            for (int i = 0; i < grades; i++) {
                weights[i] = 1 + random.nextInt(10);
            }
            int items = 1 + random.nextInt(10);
            int[] itemWeights = new int[items];
            long positiveSum = 0L;
            for (int i = 0; i < items; i++) {
                itemWeights[i] = random.nextInt(9) - 2; // includes 0 and negatives
                if (itemWeights[i] > 0) {
                    positiveSum += itemWeights[i];
                }
            }
            int level = 1 + random.nextInt(grades);
            double gradeChance = BoxOdds.gradeChance(weights, level);
            double sum = 0.0;
            for (int itemWeight : itemWeights) {
                double chance = BoxOdds.weightedItemChance(gradeChance, itemWeight, positiveSum);
                assertTrue(chance >= 0.0, "item chance must never be negative");
                if (itemWeight <= 0) {
                    assertEquals(0.0, chance, 0.0, "non-positive item weight is unreachable");
                }
                sum += chance;
            }
            if (positiveSum > 0) {
                assertEquals(gradeChance, sum, 1e-12,
                        "weighted item chances must sum to the grade chance");
            } else {
                assertEquals(0.0, sum, 0.0, "no positive item weight means no item is reachable");
            }
        }
    }

    @Test
    @DisplayName("uniform item chance splits the grade evenly and never divides by zero")
    void uniformItemChance() {
        Random random = new Random(99L);
        for (int trial = 0; trial < TRIALS; trial++) {
            double gradeChance = random.nextDouble();
            int items = random.nextInt(12) - 2; // includes 0 and negatives
            double chance = BoxOdds.itemChance(gradeChance, items);
            if (items <= 0) {
                assertEquals(0.0, chance, 0.0, "a grade without items has no item chance");
            } else {
                assertEquals(gradeChance / items, chance, 1e-15, "uniform split must be exact");
                assertEquals(gradeChance, chance * items, 1e-12, "item chances must reconstruct the grade chance");
            }
        }
    }
}
