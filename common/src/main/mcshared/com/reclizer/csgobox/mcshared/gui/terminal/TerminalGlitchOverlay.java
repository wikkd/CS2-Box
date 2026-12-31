package com.reclizer.csgobox.mcshared.gui.terminal;

import com.reclizer.csgobox.terminal.TerminalGlitchPattern;

import java.util.List;

/**
 * Draws the procedural CRT-shatter end-of-negotiation overlay through the
 * era-neutral {@link TerminalGfx} surface (no textures, no shader, one shared
 * implementation for all nine platforms).
 *
 * <p>Called by the platform {@code TerminalScreen} after the regular UI has
 * been painted, for {@link TerminalGlitchPattern#TOTAL_TICKS} ticks after the
 * negotiation reaches {@code CLOSED} (deal) or {@code FAILED} (five rejects).
 * The screen closes automatically once the overlay finishes.</p>
 */
public final class TerminalGlitchOverlay {

    private TerminalGlitchOverlay() {
    }

    public static void render(TerminalGfx g, int width, int height, int tick,
                              TerminalGlitchPattern.Variant variant) {
        if (g == null || width <= 0 || height <= 0) {
            return;
        }
        List<TerminalGlitchPattern.Rect> rects =
                TerminalGlitchPattern.frame(width, height, tick, variant);
        for (TerminalGlitchPattern.Rect r : rects) {
            g.fill(r.x0(), r.y0(), r.x1(), r.y1(), r.argb());
        }
    }
}
