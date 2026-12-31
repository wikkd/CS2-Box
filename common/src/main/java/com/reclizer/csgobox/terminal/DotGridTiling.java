package com.reclizer.csgobox.terminal;

import java.util.ArrayList;
import java.util.List;

/**
 * UV-window tiling for the periodic terminal dot-grid texture.
 *
 * <p>The source texture ({@code terminal_dot_tile.png}, 512x512) repeats a
 * 24px dot lattice. Previously the chat region issued one textured blit per
 * 8px cell (~400+ blits/frame at 144x180 GUI px), each forcing a GPU batch
 * flush. A single UV window preserves the exact 1:1 dot size and phase when
 * the destination fits inside the texture, reducing the whole background to
 * one blit; larger regions are split into a minimal number of chunks.
 *
 * <p>Phase alignment: the texture has dots at u ≡ 16,17 (mod 24), so mapping
 * destination x to texture u = x0 + (X - x0) with u0 ≡ x0 (mod 24) keeps the
 * dot lattice locked to global GUI coordinates regardless of panel position.
 */
public final class DotGridTiling {

    public static final int TEXTURE_SIZE = 512;
    public static final int PERIOD = 24;
    /** Leave one period of headroom inside the texture edge. */
    private static final int MAX_WINDOW = TEXTURE_SIZE - PERIOD;

    public record Window(int x, int y, int w, int h,
                         int u0, int v0, int uw, int vh) {
    }

    private DotGridTiling() {
    }

    /** Minimal list of UV windows covering [x0,x0+w) x [y0,y0+h) with the
     *  global 24px dot phase intact. Each window maps UV [u0,u0+uw) to a
     *  destination of the same pixel size (1:1, no stretching). */
    public static List<Window> windows(int x0, int y0, int w, int h) {
        if (w <= 0 || h <= 0) {
            return List.of();
        }
        List<Integer> xs = split(x0, w);
        List<Integer> ys = split(y0, h);
        List<Window> out = new ArrayList<>((xs.size() - 1) * (ys.size() - 1));
        for (int yi = 0; yi < ys.size() - 1; yi++) {
            int y = ys.get(yi);
            int yh = ys.get(yi + 1) - y;
            int v0 = mod(y, PERIOD);
            for (int xi = 0; xi < xs.size() - 1; xi++) {
                int x = xs.get(xi);
                int xw = xs.get(xi + 1) - x;
                int u0 = mod(x, PERIOD);
                out.add(new Window(x, y, xw, yh, u0, v0, xw, yh));
            }
        }
        return out;
    }

    /** Cut [start,start+length) so every chunk starts at u = start mod PERIOD
     *  and its UV window stays inside [0, TEXTURE_SIZE]. */
    private static List<Integer> split(int start, int length) {
        List<Integer> cuts = new ArrayList<>(4);
        int pos = start;
        int end = start + length;
        cuts.add(pos);
        while (pos < end) {
            int u = mod(pos, PERIOD);
            int maxSpan = Math.min(MAX_WINDOW - u, TEXTURE_SIZE - u);
            pos += Math.min(end - pos, maxSpan);
            cuts.add(pos);
        }
        return cuts;
    }

    private static int mod(int value, int period) {
        return ((value % period) + period) % period;
    }
}
