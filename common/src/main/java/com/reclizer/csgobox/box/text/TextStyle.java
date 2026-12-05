package com.reclizer.csgobox.box.text;

import java.util.Objects;

/**
 * Compiled style for one examine-text line (immutable).
 *
 * <p>Config authors define named style classes once per file ("styles"
 * section, CSS-class spirit) and reference them from lines; the merged
 * class table plus any inline overrides compile down to this record at
 * load time, so the render side never sees config shape again.</p>
 *
 * @param argb   line color (alpha defaults to 0xFF when the config omits it)
 * @param bold   bold glyph flag (vanilla font supports it natively)
 * @param italic italic glyph flag
 * @param scale  font scale multiplier; the inspect screen draws its lower
 *               text block at a 0.8F base, so 1.0 means "the block default"
 */
public record TextStyle(int argb, boolean bold, boolean italic, float scale) {

    /** Fallback style for lines without any class or inline override. */
    public static final TextStyle WHITE = new TextStyle(0xFFE8E8E8, false, false, 1.0F);
    /** Built-in mechanic-note blue (CS2 examine description line). */
    public static final TextStyle BLUE = new TextStyle(0xFF8CA3B8, false, false, 1.0F);
    /** Built-in special-value orange (CS2 StatTrak counter line). */
    public static final TextStyle ORANGE = new TextStyle(0xFFDB8845, false, false, 1.0F);

    /** Scale clamp — keeps pathological configs from turning lines into walls. */
    public static final float SCALE_MIN = 0.5F;
    public static final float SCALE_MAX = 2.0F;

    public TextStyle {
        if (scale < SCALE_MIN) {
            scale = SCALE_MIN;
        }
        if (scale > SCALE_MAX) {
            scale = SCALE_MAX;
        }
    }

    /** Applies inline overrides on top of a resolved base class (nulls pass through). */
    public TextStyle with(Boolean boldOver, Boolean italicOver, Float scaleOver) {
        if (boldOver == null && italicOver == null && scaleOver == null) {
            return this;
        }
        return new TextStyle(this.argb,
                boldOver != null ? boldOver : this.bold,
                italicOver != null ? italicOver : this.italic,
                scaleOver != null ? scaleOver : this.scale);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TextStyle)) {
            return false;
        }
        TextStyle other = (TextStyle) o;
        return this.argb == other.argb && this.bold == other.bold && this.italic == other.italic
                && Float.compare(other.scale, this.scale) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.argb, this.bold, this.italic, this.scale);
    }
}
