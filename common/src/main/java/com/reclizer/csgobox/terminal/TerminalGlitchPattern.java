package com.reclizer.csgobox.terminal;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java procedural CRT shatter / glitch frame generator for the terminal
 * end-of-negotiation screen (deal accepted / five rejects). Zero textures,
 * zero MC imports (CONSTRAINT-001) — every visual element is an ARGB rectangle
 * that the mcshared {@code TerminalGlitchOverlay} paints through
 * {@code TerminalGfx.fill}.
 *
 * <p>Visual layers, in paint order (approximate reference: a cracked CRT
 * terminal with dense vertical RGB tear bars, an impact point above centre
 * with radial white cracks, and a dark shattered void in the lower right):</p>
 * <ol>
 *   <li>dim base wash so the underlying terminal UI survives as a ghost;</li>
 *   <li>dense vertical chromatic bars, jittered every two ticks;</li>
 *   <li>horizontal tear bands and scanlines;</li>
 *   <li>lower-right shattered void (polygon scanline fill);</li>
 *   <li>radial impact cracks, arc fracture boundaries and glass glints;</li>
 *   <li>impact white flash (first ticks) and fade-to-black (last ticks).</li>
 * </ol>
 *
 * <p>{@link #frame(int, int, int, Variant)} is deterministic: identical inputs
 * always yield identical output, so visual regression screenshots and unit
 * tests are reproducible.</p>
 */
public final class TerminalGlitchPattern {

    public enum Variant {
        /** Deal accepted — warmer chromatic skew, slightly brighter flash. */
        DEAL,
        /** All rounds rejected — colder chromatic skew, wider dark void. */
        FAILED
    }

    /** One axis-aligned ARGB rectangle in screen coordinates. */
    public record Rect(int x0, int y0, int x1, int y1, int argb) {
    }

    /** Duration of the end-of-negotiation glitch, in client ticks. */
    public static final int TOTAL_TICKS = 30;

    /** Warm / cold chromatic bar palettes (all opaque base colours). */
    private static final int[] PALETTE_DEAL = {
            0xFFE83048, 0xFF28E05A, 0xFF2A78FF, 0xFFE4AE39,
            0xFFEAEAF4, 0xFFE838C8, 0xFF28D8E8, 0xFF9B3CFF
    };
    private static final int[] PALETTE_FAILED = {
            0xFF2A78FF, 0xFF9B3CFF, 0xFFE83048, 0xFF28D8E8,
            0xFF28E05A, 0xFFEAEAF4, 0xFFE838C8, 0xFF4B69FF
    };

    private static final int VOID_ARGB = 0xFF100C07;
    private static final int CRACK_ARGB = 0xDEFFFFFF;
    private static final int CRACK_FINE_ARGB = 0x8CDCE8F4;
    private static final int GLINT_ARGB = 0x2AFFFFFF;

    private TerminalGlitchPattern() {
    }

    /**
     * Build one deterministic glitch frame. All rectangles are clamped to
     * {@code [0, w] x [0, h]} and have positive area.
     *
     * @param w     screen width in logical pixels (must be &gt; 0)
     * @param h     screen height in logical pixels (must be &gt; 0)
     * @param tick  animation tick, clamped to {@code [0, TOTAL_TICKS - 1]}
     */
    public static List<Rect> frame(int w, int h, int tick, Variant variant) {
        int width = Math.max(1, w);
        int height = Math.max(1, h);
        int t = Math.max(0, Math.min(TOTAL_TICKS - 1, tick));
        Variant v = variant == null ? Variant.FAILED : variant;
        int[] palette = v == Variant.DEAL ? PALETTE_DEAL : PALETTE_FAILED;
        List<Rect> out = new ArrayList<>();

        float grow = Math.min(1F, (t + 1) / 8F);
        float voidGrow = Math.min(1F, Math.max(0F, (t - 2) / 12F));
        // Jitter the chromatic bars every two ticks; keep cracks stable.
        int phase = t / 2;
        Random barsRnd = new Random(0x5A17_0000L + v.ordinal() * 7919L + phase * 104729L);
        Random crackRnd = new Random(0xC4AC_0000L + v.ordinal() * 1511L);

        // 1. Dim base wash — terminal UI remains visible as a ghost image.
        out.add(rect(0, 0, width, height, 0x66100C08));

        // 2. Dense vertical chromatic bars (the dominant CRT-failure cue).
        int barCount = Math.max(32, width / 2);
        for (int i = 0; i < barCount; i++) {
            int x = barsRnd.nextInt(width);
            int bw = 1 + barsRnd.nextInt(3);
            // Leave sparse gaps in the mid-left plate so the terminal UI ghost survives.
            if (x >= width * 0.20F && x <= width * 0.56F && barsRnd.nextInt(3) == 0) {
                continue;
            }
            int alpha = barsRnd.nextInt(3) != 0
                    ? 0x30 + barsRnd.nextInt(0x60)
                    : 0x90 + barsRnd.nextInt(0x60);
            int color = withAlpha(palette[barsRnd.nextInt(palette.length)], alpha);
            out.add(rect(x, 0, x + bw, height, color));
            if (barsRnd.nextInt(7) == 0) {
                // Occasional bright 1px needle — the reference has thin white lines.
                out.add(rect(x, 0, x + 1, height, 0x98FFFFFF));
            }
        }

        // 3. Horizontal tear bands (displaced bright / dark scan blocks).
        int tearCount = Math.max(5, height / 22);
        for (int i = 0; i < tearCount; i++) {
            int y = barsRnd.nextInt(height);
            int bh = 1 + barsRnd.nextInt(Math.max(2, Math.min(6, height / 60 + 2)));
            int x0 = barsRnd.nextInt(Math.max(1, width / 3));
            int x1 = width - barsRnd.nextInt(Math.max(1, width / 3));
            int color = barsRnd.nextBoolean()
                    ? withAlpha(palette[barsRnd.nextInt(palette.length)], 0xB0)
                    : 0xA0000000;
            out.add(rect(x0, y, x1, y + bh, color));
        }

        // 4. Lower-right shattered void (polygon scanline fill).
        float voidShift = v == Variant.FAILED ? -0.03F : 0F;
        float[][] voidPoly = {
                {0.58F + voidShift, 0.42F}, {0.66F + voidShift, 0.39F}, {0.76F, 0.37F},
                {0.88F, 0.38F}, {0.98F, 0.40F}, {1.00F, 0.44F},
                {1.00F, 1.00F}, {0.46F + voidShift, 1.00F},
                {0.43F + voidShift, 0.86F}, {0.44F + voidShift, 0.74F},
                {0.48F + voidShift, 0.64F}, {0.54F + voidShift, 0.52F}
        };
        // The void opens out from the impact corner over the first 14 ticks.
        int voidTop = Math.round(height * (1F - voidGrow));
        for (int y = Math.max(0, voidTop); y < height; y += 2) {
            float[] span = scanlineSpan(voidPoly, (y + 1F) / height);
            if (span == null) {
                continue;
            }
            int x0 = Math.round(span[0] * width);
            int x1 = Math.round(span[1] * width);
            out.add(rect(x0, y, x1, y + 2, VOID_ARGB));
            // Thin fracture highlight along the upper-left edge of the hole.
            if (y >= voidTop + 2 && x0 > 0 && x0 < width) {
                out.add(rect(x0 - 1, y, x0 + 1, y + 2, 0x70404044));
            }
        }

        // 5. Impact cracks radiating from the slightly-above-centre impact point.
        int cx = Math.round(width * 0.46F);
        int cy = Math.round(height * 0.30F);
        float impactGlow = Math.min(1F, (t + 1) / 5F);
        out.add(rect(cx - 2, cy - 2, cx + 3, cy + 3, withAlpha(0xFFFFFFFF, (int) (220 * impactGlow))));

        int mainRays = 12;
        for (int r = 0; r < mainRays; r++) {
            double angle = (2.0 * Math.PI * r) / mainRays + (crackRnd.nextDouble() - 0.5) * 0.28;
            int segments = 5 + crackRnd.nextInt(4);
            double x = cx, y = cy;
            double reach = Math.min(width, height) * (0.22 + crackRnd.nextDouble() * 0.55);
            double segLen = reach / segments;
            for (int s = 0; s < segments; s++) {
                float visible = Math.min(1F, grow * segments - s);
                if (visible <= 0F) {
                    break;
                }
                angle += (crackRnd.nextDouble() - 0.5) * 0.34;
                double nx = x + Math.cos(angle) * segLen * visible;
                double ny = y + Math.sin(angle) * segLen * visible;
                addLine(out, (int) Math.round(x), (int) Math.round(y),
                        (int) Math.round(nx), (int) Math.round(ny),
                        s < 3 ? CRACK_ARGB : CRACK_FINE_ARGB, width, height);
                // Branch cracks on the outer half, as in the reference spiderweb.
                if (s >= 2 && crackRnd.nextInt(3) == 0) {
                    double bAngle = angle + (crackRnd.nextBoolean() ? 0.55 : -0.55);
                    double bLen = segLen * (0.7 + crackRnd.nextDouble() * 0.9);
                    addLine(out, (int) Math.round(nx), (int) Math.round(ny),
                            (int) Math.round(nx + Math.cos(bAngle) * bLen),
                            (int) Math.round(ny + Math.sin(bAngle) * bLen),
                            CRACK_FINE_ARGB, width, height);
                }
                x = nx;
                y = ny;
            }
        }

        // Three large curved fracture arcs outline the broken glass plates.
        float[][] arcA = {
                {0.04F, 0.26F}, {0.09F, 0.38F}, {0.16F, 0.45F}, {0.24F, 0.50F},
                {0.33F, 0.52F}, {0.41F, 0.50F}, {0.49F, 0.47F}, {0.55F, 0.40F},
                {0.59F, 0.32F}
        };
        float[][] arcB = {
                {0.01F, 0.54F}, {0.08F, 0.63F}, {0.16F, 0.70F}, {0.26F, 0.76F},
                {0.36F, 0.79F}, {0.46F, 0.78F}, {0.54F, 0.72F}, {0.59F, 0.61F}
        };
        float[][] arcC = {
                {0.46F, 0.30F}, {0.55F, 0.22F}, {0.66F, 0.16F},
                {0.78F, 0.11F}, {0.90F, 0.11F}, {0.99F, 0.16F}
        };
        addArc(out, arcA, grow, width, height);
        addArc(out, arcB, grow, width, height);
        addArc(out, arcC, grow, width, height);

        // Faint glass glints — triangular shards around the impact point.
        float[][] glintPoly = {
                {0.46F, 0.30F}, {0.36F, 0.22F}, {0.30F, 0.42F}
        };
        fillPolygon(out, glintPoly, GLINT_ARGB, width, height, 3);
        float[][] glintPoly2 = {
                {0.46F, 0.30F}, {0.56F, 0.22F}, {0.64F, 0.36F}
        };
        fillPolygon(out, glintPoly2, GLINT_ARGB, width, height, 3);

        // 6. CRT scanlines — subtle horizontal darkening.
        for (int y = 0; y < height; y += 4) {
            out.add(rect(0, y, width, y + 1, 0x28000000));
        }

        // 7. Impact white flash, then fade to black before closing the screen.
        if (t == 0) {
            out.add(rect(0, 0, width, height, v == Variant.DEAL ? 0xC8FFFFFF : 0xB0FFFFFF));
        } else if (t == 1) {
            out.add(rect(0, 0, width, height, 0x50FFFFFF));
        }
        if (t >= 22) {
            float p = (t - 22) / (float) (TOTAL_TICKS - 22);
            int alpha = Math.round(255F * Math.min(1F, p * p));
            out.add(rect(0, 0, width, height, withAlpha(0xFF000000, alpha)));
        }
        return clampAll(out, width, height);
    }

    // ---- geometry helpers ----

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Clamp every rectangle into the screen and drop degenerate ones. */
    private static List<Rect> clampAll(List<Rect> src, int width, int height) {
        List<Rect> out = new ArrayList<>(src.size());
        for (Rect r : src) {
            int x0 = clamp(r.x0(), 0, width);
            int y0 = clamp(r.y0(), 0, height);
            int x1 = clamp(r.x1(), 0, width);
            int y1 = clamp(r.y1(), 0, height);
            if (x1 > x0 && y1 > y0) {
                out.add(new Rect(x0, y0, x1, y1, r.argb()));
            }
        }
        return out;
    }

    private static Rect rect(int x0, int y0, int x1, int y1, int argb) {
        return new Rect(Math.max(0, x0), Math.max(0, y0),
                Math.max(Math.max(0, x0), Math.min(x1, Integer.MAX_VALUE)),
                Math.max(Math.max(0, y0), Math.min(y1, Integer.MAX_VALUE)), argb);
    }

    private static int withAlpha(int argb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /** Bresenham-style thin line as a chain of 1x1 pixel rectangles. */
    private static void addLine(List<Rect> out, int x0, int y0, int x1, int y1,
                                int argb, int width, int height) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int x = x0, y = y0;
        int guard = Math.max(dx, dy) + 2;
        for (int i = 0; i < guard; i++) {
            int rx = Math.min(width, Math.max(0, x));
            int ry = Math.min(height, Math.max(0, y));
            out.add(rect(rx, ry, rx + 1, ry + 1, argb));
            if (x == x1 && y == y1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x += sx;
            }
            if (e2 < dx) {
                err += dx;
                y += sy;
            }
        }
    }

    private static void addArc(List<Rect> out, float[][] points, float grow,
                               int width, int height) {
        int visible = Math.max(1, (int) Math.ceil((points.length - 1) * grow));
        for (int i = 0; i < visible; i++) {
            addLine(out,
                    Math.round(points[i][0] * width), Math.round(points[i][1] * height),
                    Math.round(points[i + 1][0] * width), Math.round(points[i + 1][1] * height),
                    CRACK_ARGB, width, height);
        }
    }

    /** Scanline intersection of a normalized polygon at normalized y. */
    private static float[] scanlineSpan(float[][] poly, float ny) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int i = 0; i < poly.length; i++) {
            float[] a = poly[i];
            float[] b = poly[(i + 1) % poly.length];
            if ((a[1] <= ny && b[1] > ny) || (b[1] <= ny && a[1] > ny)) {
                float x = a[0] + (ny - a[1]) * (b[0] - a[0]) / (b[1] - a[1]);
                min = Math.min(min, x);
                max = Math.max(max, x);
            }
        }
        return max <= min ? null : new float[]{min, max};
    }

    /** Scanline-fill a small normalized polygon (for glass glints). */
    private static void fillPolygon(List<Rect> out, float[][] poly, int argb,
                                    int width, int height, int step) {
        for (int y = 0; y < height; y += step) {
            float[] span = scanlineSpan(poly, (y + 1F) / height);
            if (span == null) {
                continue;
            }
            out.add(rect(Math.round(span[0] * width), y,
                    Math.round(span[1] * width), y + step, argb));
        }
    }
}
