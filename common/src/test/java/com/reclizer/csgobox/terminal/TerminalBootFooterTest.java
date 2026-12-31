package com.reclizer.csgobox.terminal;

import com.reclizer.csgobox.box.PriceTableRegistry;
import com.reclizer.csgobox.box.QuoteCaps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TerminalBootFooterTest {

    private int[] originalCaps;

    @BeforeEach
    void setUp() {
        originalCaps = PriceTableRegistry.quoteCaps();
        PriceTableRegistry.setQuoteCaps(new int[]{400, 2000, 20000});
    }

    @AfterEach
    void tearDown() {
        PriceTableRegistry.setQuoteCaps(originalCaps);
    }

    @Test
    void capOptionsAppendUnlimited() {
        assertArrayEquals(new int[]{400, 2000, 20000, QuoteCaps.UNLIMITED},
                TerminalBootFooter.capOptions());
    }

    @Test
    void dropdownSelectionNormalizesCap() {
        TerminalBootFooter footer = new TerminalBootFooter();
        TerminalBootFooter.Layout l = TerminalBootFooter.layout(854, 480);
        assertEquals(QuoteCaps.UNLIMITED, footer.cap());
        assertTrue(footer.mouseDown(l.capX() + 2, l.capY() + 2, l));
        assertTrue(footer.isCapOpen());
        assertTrue(footer.mouseDown(l.menuX() + 2, l.menuY() + l.menuRowH() + 2, l));
        assertFalse(footer.isCapOpen());
        assertEquals(2000, footer.cap());
    }

    @Test
    void clickOutsideDismissesWithoutReopening() {
        TerminalBootFooter footer = new TerminalBootFooter();
        TerminalBootFooter.Layout l = TerminalBootFooter.layout(854, 480);
        assertTrue(footer.mouseDown(l.capX() + 2, l.capY() + 2, l));
        assertTrue(footer.mouseDown(1, 1, l));
        assertFalse(footer.isCapOpen());
        assertEquals(QuoteCaps.UNLIMITED, footer.cap());
    }

    @Test
    void staleCapFallsBackToUnlimited() {
        TerminalBootFooter footer = new TerminalBootFooter();
        TerminalBootFooter.Layout l = TerminalBootFooter.layout(854, 480);
        assertTrue(footer.mouseDown(l.capX() + 2, l.capY() + 2, l));
        assertTrue(footer.mouseDown(l.menuX() + 2, l.menuY() + 2, l));
        assertEquals(400, footer.cap());
        PriceTableRegistry.setQuoteCaps(new int[]{100, 500});
        assertTrue(footer.mouseDown(l.capX() + 2, l.capY() + 2, l));
        assertEquals(QuoteCaps.UNLIMITED, footer.cap());
    }

    @Test
    void gridMappingCoversTwoRowsAndPages() {
        int width = 854;
        int height = 480;
        int cellW = width * 9 / 100;
        int x0 = width * 4 / 100;
        int y0 = height * 55 / 100;
        int y1 = height * 73 / 100;
        assertEquals(0, TerminalBootFooter.gridItemAt(x0 + 2, y0 + 2, width, height, 0, 25));
        assertEquals(9, TerminalBootFooter.gridItemAt(x0 + 9 * cellW + 2, y0 + 2, width, height, 0, 25));
        assertEquals(10, TerminalBootFooter.gridItemAt(x0 + 2, y1 + 2, width, height, 0, 25));
        assertEquals(20, TerminalBootFooter.gridItemAt(x0 + 2, y0 + 2, width, height, 1, 25));
        assertEquals(-1, TerminalBootFooter.gridItemAt(1, 1, width, height, 0, 25));
        assertEquals(-1, TerminalBootFooter.gridItemAt(x0 + 5 * cellW + 2, y0 + 2, width, height, 0, 3));
    }

    private static void assertArrayEquals(int[] expected, int[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], "index " + i);
        }
    }
}
