package com.reclizer.csgobox.terminal;

import com.reclizer.csgobox.box.PriceTableRegistry;
import com.reclizer.csgobox.box.QuoteCaps;
import com.reclizer.csgobox.utils.GuiRegion;

/**
 * Pure layout / hit-test state shared by all nine era-specific
 * {@code TerminalBootScreen} implementations: the pre-open quote-cap selector
 * (CS2's "报价上限" dropdown), the "检视物品" affordance, and the item-grid
 * click mapping.
 *
 * <p>No Minecraft imports — era screens render the computed rectangles with
 * their own {@code AnimRenderOps} / {@code RenderFontTool} and forward clicks
 * here, so the cap ladder and grid geometry stay identical on all platforms.
 */
public final class TerminalBootFooter {

    public static final int ITEMS_PER_PAGE = 20;

    public record Layout(int capX, int capY, int capW, int capH,
                         int inspectX, int inspectY, int inspectW, int inspectH,
                         int descX, int descY, int descMaxW,
                         int menuX, int menuY, int menuW, int menuRowH) {
    }

    private int cap = QuoteCaps.UNLIMITED;
    private boolean capOpen;

    /** Currently selected cap; {@link QuoteCaps#UNLIMITED} means no cap. */
    public int cap() {
        return cap;
    }

    public boolean isCapOpen() {
        return capOpen;
    }

    public void close() {
        capOpen = false;
    }

    /** Priced tiers synced from the server plus the trailing unlimited entry. */
    public static int[] capOptions() {
        int[] tiers = PriceTableRegistry.quoteCaps();
        int[] out = new int[tiers.length + 1];
        System.arraycopy(tiers, 0, out, 0, tiers.length);
        out[tiers.length] = QuoteCaps.UNLIMITED;
        return out;
    }

    /** Footer geometry matching the existing open/close button band. */
    public static Layout layout(int width, int height) {
        GuiRegion.Region list = GuiRegion.list(width, height);
        int buttonH = Math.max(18, height * 5 / 100);
        int buttonY = height * 94 / 100;
        int actionW = Math.max(72, width * 8 / 100);
        int openButtonX = Math.max(8, width - actionW * 2 - 20);

        int capW = Math.max(64, width * 10 / 100);
        int inspectW = Math.max(48, width * 7 / 100);
        int capX = list.x();
        int inspectX = capX + capW + 6;
        int descX = inspectX + inspectW + 8;
        int descMaxW = Math.max(0, openButtonX - 8 - descX);

        int menuRowH = Math.max(9, buttonH / 2);
        int menuY = buttonY - capOptions().length * menuRowH - 2;
        int menuW = Math.max(capW, width * 12 / 100);
        return new Layout(capX, buttonY, capW, buttonH,
                inspectX, buttonY, inspectW, buttonH,
                descX, buttonY + 3, descMaxW,
                capX, menuY, menuW, menuRowH);
    }

    /**
     * Handles a click on the cap dropdown or its trigger button.
     *
     * @return true when the click was consumed (including clicking outside to
     *         dismiss the open menu).
     */
    public boolean mouseDown(int mx, int my, Layout l) {
        if (capOpen) {
            int[] options = capOptions();
            int row = (my - l.menuY()) / l.menuRowH();
            if (mx >= l.menuX() && mx <= l.menuX() + l.menuW()
                    && my >= l.menuY() && my < l.menuY() + options.length * l.menuRowH()
                    && row >= 0 && row < options.length) {
                cap = PriceTableRegistry.normalizeQuoteCap(options[row]);
                capOpen = false;
                return true;
            }
            capOpen = false;
            // Consume the click so dismissing the menu never toggles it straight
            // back open on the trigger (same rule as TerminalActionBar).
            return true;
        }
        if (mx >= l.capX() && mx <= l.capX() + l.capW()
                && my >= l.capY() && my <= l.capY() + l.capH()) {
            cap = PriceTableRegistry.normalizeQuoteCap(cap);
            capOpen = true;
            return true;
        }
        return false;
    }

    /**
     * Maps a click in the item grid to an {@code itemsList} index, or -1 when
     * the click misses the grid. Callers must still reject grade > 4 (gold
     * special slot) entries before opening an inspect screen.
     */
    public static int gridItemAt(int mx, int my, int width, int height,
                                 int page, int itemCount) {
        GuiRegion.Region list = GuiRegion.list(width, height);
        int cellW = GuiRegion.pctW(width, 9);
        int cellH = GuiRegion.pctH(height, 12);
        int start = page * ITEMS_PER_PAGE;
        for (int px = 0; px < 10; px++) {
            for (int row = 0; row < 2; row++) {
                int idx = start + row * 10 + px;
                if (idx >= itemCount) {
                    return -1;
                }
                int x0 = list.x() + px * cellW;
                int y0 = GuiRegion.pctH(height, row == 0 ? 55 : 73);
                if (mx >= x0 && mx < x0 + cellW && my >= y0 && my < y0 + cellH) {
                    return idx;
                }
            }
        }
        return -1;
    }
}
