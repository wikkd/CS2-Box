package com.reclizer.csgobox.terminal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the procedural terminal shatter/glitch frame generator.
 * Pure Java (CONSTRAINT-001) — no Minecraft classpath needed.
 */
final class TerminalGlitchPatternTest {

    @Test
    void framesAreDeterministic() {
        List<TerminalGlitchPattern.Rect> a =
                TerminalGlitchPattern.frame(427, 240, 7, TerminalGlitchPattern.Variant.DEAL);
        List<TerminalGlitchPattern.Rect> b =
                TerminalGlitchPattern.frame(427, 240, 7, TerminalGlitchPattern.Variant.DEAL);
        assertEquals(a, b);
    }

    @Test
    void phaseChangesEveryTwoTicks() {
        // At tick 16+ crack growth and void expansion are saturated and the
        // fade-to-black has not started, so only the bar/tear jitter differs.
        assertEquals(TerminalGlitchPattern.frame(427, 240, 16, TerminalGlitchPattern.Variant.FAILED),
                TerminalGlitchPattern.frame(427, 240, 17, TerminalGlitchPattern.Variant.FAILED));
        assertFalse(TerminalGlitchPattern.frame(427, 240, 16, TerminalGlitchPattern.Variant.FAILED)
                .equals(TerminalGlitchPattern.frame(427, 240, 18, TerminalGlitchPattern.Variant.FAILED)));
    }

    @Test
    void allRectsStayInsideScreenAndHavePositiveArea() {
        for (TerminalGlitchPattern.Variant v : TerminalGlitchPattern.Variant.values()) {
            for (int tick = 0; tick < TerminalGlitchPattern.TOTAL_TICKS; tick++) {
                List<TerminalGlitchPattern.Rect> rects = TerminalGlitchPattern.frame(427, 240, tick, v);
                assertFalse(rects.isEmpty());
                for (TerminalGlitchPattern.Rect r : rects) {
                    assertTrue(r.x0() >= 0 && r.y0() >= 0 && r.x1() <= 427 && r.y1() <= 240,
                            "rect out of bounds at tick " + tick + ": " + r);
                    assertTrue(r.x1() > r.x0() && r.y1() > r.y0(),
                            "degenerate rect at tick " + tick + ": " + r);
                }
            }
        }
    }

    @Test
    void cracksGrowFromImpactOverFirstTicks() {
        int early = TerminalGlitchPattern.frame(427, 240, 0, TerminalGlitchPattern.Variant.DEAL).size();
        int grown = TerminalGlitchPattern.frame(427, 240, 8, TerminalGlitchPattern.Variant.DEAL).size();
        assertTrue(grown > early, "radial cracks and void must expand over the opening ticks");
    }

    @Test
    void bothVariantsProduceFullFrames() {
        for (TerminalGlitchPattern.Variant v : TerminalGlitchPattern.Variant.values()) {
            List<TerminalGlitchPattern.Rect> mid =
                    TerminalGlitchPattern.frame(427, 240, 12, v);
            // Full-screen dim base wash is always the first rectangle.
            assertEquals(new TerminalGlitchPattern.Rect(0, 0, 427, 240, 0x66100C08), mid.get(0));
            // Dark shattered void is present once opened.
            assertTrue(mid.stream().anyMatch(r -> r.argb() == 0xFF100C07));
            // White crack pixels are present.
            assertTrue(mid.stream().anyMatch(r -> (r.argb() & 0xFFFFFF) == 0xFFFFFF));
        }
    }

    @Test
    void tinyAndOutOfRangeInputsAreSafe() {
        for (int w : new int[]{1, 3}) {
            for (int h : new int[]{1, 3}) {
                for (int tick : new int[]{-5, 0, TerminalGlitchPattern.TOTAL_TICKS + 10}) {
                    assertFalse(TerminalGlitchPattern.frame(w, h, tick, null).isEmpty());
                }
            }
        }
    }
}
