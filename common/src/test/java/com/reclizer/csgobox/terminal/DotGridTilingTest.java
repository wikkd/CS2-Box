package com.reclizer.csgobox.terminal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DotGridTilingTest {

    @Test
    void chatPanelFitsInOneBlit() {
        // Typical v1_21_1 chat body: 144x180 GUI px at (9,30).
        List<DotGridTiling.Window> windows = DotGridTiling.windows(9, 30, 144, 180);
        assertEquals(1, windows.size());
        DotGridTiling.Window w = windows.get(0);
        assertEquals(9, w.x());
        assertEquals(30, w.y());
        assertEquals(144, w.w());
        assertEquals(180, w.h());
        assertEquals(9, w.u0());
        assertEquals(6, w.v0());
        assertEquals(144, w.uw());
        assertEquals(180, w.vh());
    }

    @Test
    void phaseIsLockedToGlobalCoordinates() {
        for (int x0 : new int[]{-5, 0, 9, 16, 47, 120}) {
            for (int y0 : new int[]{-17, 0, 6, 30, 64}) {
                for (DotGridTiling.Window w : DotGridTiling.windows(x0, y0, 144, 180)) {
                    assertEquals(mod(w.x(), DotGridTiling.PERIOD), w.u0());
                    assertEquals(mod(w.y(), DotGridTiling.PERIOD), w.v0());
                    // Destination pixel X maps to texture u = u0 + (X - x),
                    // which must carry the same 24px phase as X itself.
                    int sampleX = w.x() + w.w() / 2;
                    assertEquals(mod(sampleX, DotGridTiling.PERIOD),
                            mod(w.u0() + (sampleX - w.x()), DotGridTiling.PERIOD));
                    assertTrue(w.u0() >= 0 && w.v0() >= 0);
                    assertTrue(w.u0() + w.uw() <= DotGridTiling.TEXTURE_SIZE);
                    assertTrue(w.v0() + w.vh() <= DotGridTiling.TEXTURE_SIZE);
                }
            }
        }
    }

    @Test
    void largeRegionSplitsWithoutGaps() {
        int x0 = 13, y0 = 7, width = 800, height = 600;
        List<DotGridTiling.Window> windows = DotGridTiling.windows(x0, y0, width, height);
        assertFalse(windows.isEmpty());
        assertTrue(windows.size() <= 9, "should chunk minimally, not per dot: " + windows.size());

        int covered = 0;
        int rowStart = x0;
        int rowY = y0;
        int rowH = 0;
        for (DotGridTiling.Window w : windows) {
            assertTrue(w.u0() + w.uw() <= DotGridTiling.TEXTURE_SIZE);
            assertTrue(w.v0() + w.vh() <= DotGridTiling.TEXTURE_SIZE);
            assertEquals(mod(w.x(), DotGridTiling.PERIOD), w.u0());
            assertEquals(mod(w.y(), DotGridTiling.PERIOD), w.v0());
            assertEquals(w.w(), w.uw());
            assertEquals(w.h(), w.vh());
            if (w.y() != rowY) {
                assertEquals(x0 + width, rowStart, "previous row must be complete");
                rowY = w.y();
                rowStart = x0;
                rowH = 0;
            }
            assertEquals(rowStart, w.x(), "no horizontal gap");
            rowStart += w.w();
            rowH = Math.max(rowH, w.h());
            covered += w.w() * w.h();
        }
        assertEquals(x0 + width, rowStart);
        assertEquals(y0 + height, rowY + rowH);
        assertEquals(width * height, covered);
    }

    @Test
    void emptyRegionReturnsNoWindows() {
        assertTrue(DotGridTiling.windows(0, 0, 0, 100).isEmpty());
        assertTrue(DotGridTiling.windows(0, 0, 100, -1).isEmpty());
    }

    private static int mod(int value, int period) {
        return ((value % period) + period) % period;
    }
}
