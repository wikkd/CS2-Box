package com.reclizer.csgobox.box.text;

/**
 * Parse-level style property bag (nullable fields = "not specified").
 * Used for both named style classes and inline line overrides; compiled
 * onto a {@link TextStyle} fallback once the class cascade has settled.
 */
public final class StyleSpec {

    /** Nullable: unset properties inherit from the compile fallback. */
    public Integer argb;
    public Boolean bold;
    public Boolean italic;
    public Float scale;

    public StyleSpec() {
    }

    public StyleSpec(int argb, Boolean bold, Boolean italic, Float scale) {
        this.argb = argb;
        this.bold = bold;
        this.italic = italic;
        this.scale = scale;
    }

    /** True when no property is set (an empty override bag). */
    public boolean isEmpty() {
        return this.argb == null && this.bold == null && this.italic == null && this.scale == null;
    }

    /** Copies every set property of {@code over} onto a copy of this spec. */
    public StyleSpec merge(StyleSpec over) {
        if (over == null || over.isEmpty()) {
            return this;
        }
        StyleSpec out = new StyleSpec(this.argb, this.bold, this.italic, this.scale);
        if (over.argb != null) {
            out.argb = over.argb;
        }
        if (over.bold != null) {
            out.bold = over.bold;
        }
        if (over.italic != null) {
            out.italic = over.italic;
        }
        if (over.scale != null) {
            out.scale = over.scale;
        }
        return out;
    }

    /** Compiles onto {@code fallback}: unset properties inherit from it. */
    public TextStyle compile(TextStyle fallback) {
        if (fallback == null) {
            fallback = TextStyle.WHITE;
        }
        return new TextStyle(
                this.argb != null ? this.argb : fallback.argb(),
                this.bold != null ? this.bold : fallback.bold(),
                this.italic != null ? this.italic : fallback.italic(),
                this.scale != null ? this.scale : fallback.scale());
    }
}
