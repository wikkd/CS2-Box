package com.reclizer.csgobox.box.text;

import java.util.ArrayList;
import java.util.List;

/** Fake TextBlocksRegistry.get() -> merged.blocks() -> lines()/text()/style()/when(). */
public final class TextBlocksRegistry {
    public static MergedFake get() { return new MergedFake(); }

    public static final class MergedFake {
        public List<Object> blocks() {
            List<Object> out = new ArrayList<>();
            out.add(new CompiledFake());
            return out;
        }
    }

    public static final class CompiledFake {
        public WhenFake when() { return new WhenFake(); }
        public List<Object> lines() {
            List<Object> out = new ArrayList<>();
            out.add(new LineFake("SERVER-TEXT-MARKER-V2", new StyleFake(0xFFDB8845, true, false, 1.0f)));
            return out;
        }
    }

    public static final class WhenFake {
        public List<String> items() { return List.of(); }
        public List<String> boxes() { return List.of("csgobox:lc_plain"); }
        public List<Integer> grades() { return List.of(1, 2); }
    }

    public static final class LineFake {
        private final String text;
        private final StyleFake style;
        LineFake(String text, StyleFake style) { this.text = text; this.style = style; }
        public String text() { return text; }
        public StyleFake style() { return style; }
    }

    public static final class StyleFake {
        private final int argb;
        private final boolean bold;
        private final boolean italic;
        private final float scale;
        StyleFake(int argb, boolean bold, boolean italic, float scale) {
            this.argb = argb; this.bold = bold; this.italic = italic; this.scale = scale;
        }
        public int argb() { return argb; }
        public boolean bold() { return bold; }
        public boolean italic() { return italic; }
        public float scale() { return scale; }
    }
}
