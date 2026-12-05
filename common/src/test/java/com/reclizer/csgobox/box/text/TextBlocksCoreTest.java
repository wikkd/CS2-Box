package com.reclizer.csgobox.box.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kernel tests for the {@code config/csbox/text/} examine-text namespace. */
final class TextBlocksCoreTest {

    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("csgobox-text-test");

    private static TextBlocksCore.ParsedFile parse(String json) {
        return TextBlocksCore.parseFile("test.json", json, LOG);
    }

    @Test
    @DisplayName("valid file parses; matching lines carry compiled styles")
    void parseAndResolve() {
        TextBlocksCore.ParsedFile file = parse("""
                {
                  "styles": { "blue": { "color": "#8CA3B8" } },
                  "blocks": [
                    { "when": { "items": ["tacz:ak47"] },
                      "lines": [
                        "plain line",
                        { "style": "blue", "text": "blue line" },
                        { "text": "inline line", "color": "#DB8845", "bold": true }
                      ] }
                  ]
                }
                """);
        assertNotNull(file);
        assertEquals(0, file.priority());
        TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(file), LOG);
        List<TextLine> lines = TextBlocksCore.resolve(merged.blocks(), "tacz:ak47", Set.of(), "some_box", 2);
        assertEquals(3, lines.size());
        assertEquals(TextStyle.WHITE, lines.get(0).style());
        assertEquals(0xFF8CA3B8, lines.get(1).style().argb());
        assertEquals(0xFFDB8845, lines.get(2).style().argb());
        assertTrue(lines.get(2).style().bold());
        // non-matching item gets nothing
        assertTrue(TextBlocksCore.resolve(merged.blocks(), "minecraft:diamond", Set.of(), "some_box", 2).isEmpty());
    }

    @Test
    @DisplayName("cascade: later file (higher priority) overrides same-name class")
    void cascadeOverridesClass() {
        TextBlocksCore.ParsedFile low = parse("""
                { "priority": 0,
                  "styles": { "accent": { "color": "#111111" } },
                  "blocks": [ { "lines": [ { "style": "accent", "text": "one" } ] } ] }
                """);
        TextBlocksCore.ParsedFile high = parse("""
                { "priority": 5,
                  "styles": { "accent": { "color": "#222222" } },
                  "blocks": [ { "lines": [ { "style": "accent", "text": "two" } ] } ] }
                """);
        assertNotNull(low);
        assertNotNull(high);
        TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(high, low), LOG);
        // both classes resolve to the high-priority color
        assertEquals(0xFF222222, merged.classes().get("accent").argb());
        List<TextLine> lines = TextBlocksCore.resolve(merged.blocks(), null, Set.of(), null, null);
        assertEquals(2, lines.size()); // blocks concatenated, low-priority lines first
        assertEquals("one", lines.get(0).text());
        assertEquals(0xFF222222, lines.get(0).style().argb());
        assertEquals("two", lines.get(1).text());
    }

    @Test
    @DisplayName("built-in white/blue/orange classes usable without definition")
    void builtInClasses() {
        TextBlocksCore.ParsedFile file = parse("""
                { "blocks": [ { "lines": [
                    { "style": "blue", "text": "a" },
                    { "style": "orange", "text": "b" },
                    { "style": "white", "text": "c" } ] } ] }
                """);
        assertNotNull(file);
        TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(file), LOG);
        List<TextLine> lines = TextBlocksCore.resolve(merged.blocks(), null, Set.of(), null, null);
        assertEquals(TextStyle.BLUE, lines.get(0).style());
        assertEquals(TextStyle.ORANGE, lines.get(1).style());
        assertEquals(TextStyle.WHITE, lines.get(2).style());
    }

    @Test
    @DisplayName("matcher dimensions: boxes/grades gate, tags match with # entries")
    void matcherDimensions() {
        TextBlocksCore.ParsedFile file = parse("""
                { "blocks": [
                    { "when": { "boxes": ["crate_a"], "grades": [4] },
                      "lines": [ "boxed" ] },
                    { "when": { "items": ["#c:ingots"] },
                      "lines": [ "tagged" ] }
                  ] }
                """);
        assertNotNull(file);
        TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(file), LOG);
        // box context missing -> box-bound block skips
        assertTrue(TextBlocksCore.resolve(merged.blocks(), "minecraft:copper_ingot",
                Set.of(), null, 4).isEmpty());
        // right box, wrong grade
        assertTrue(TextBlocksCore.resolve(merged.blocks(), "minecraft:copper_ingot",
                Set.of(), "crate_a", 2).isEmpty());
        // right box + grade
        assertEquals(1, TextBlocksCore.resolve(merged.blocks(), "minecraft:copper_ingot",
                Set.of(), "crate_a", 4).size());
        // tag match (tags carry ids without the '#')
        assertEquals("tagged", TextBlocksCore.resolve(merged.blocks(), "minecraft:brass_ingot",
                Set.of("c:ingots"), null, null).get(0).text());
    }

    @Test
    @DisplayName("unknown fields warn but keep parsing; malformed shapes reject the file")
    void toleranceAndRejection() {
        // unknown keys tolerated
        assertNotNull(parse("""
                { "oops": 1, "blocks": [ { "when": { "what": true }, "wat": 2,
                  "lines": [ { "text": "x", "hue": "#111111" } ] } ] }
                """));
        // malformed JSON rejected
        assertNull(parse("{ not json "));
        // named style missing required color rejected
        assertNull(parse("""
                { "styles": { "broken": { "bold": true } } }
                """));
        // bad shape variants rejected
        assertNull(parse("{ \"blocks\": \"no\" }"));
        assertNull(parse("{ \"priority\": \"high\" }"));
        assertNull(parse("{ \"blocks\": [ { \"lines\": [ 5 ] } ] }"));
        assertNull(parse("{ \"blocks\": [ { \"lines\": [ { \"style\": 5, \"text\": \"x\" } ] } ] }"));
        // unparsable inline color is tolerated (falls back)
        assertNotNull(parse("""
                { "blocks": [ { "lines": [ { "text": "x", "color": "zzz" } ] } ] }
                """));
    }

    @Test
    @DisplayName("inline style overrides sit on top of the referenced class")
    void inlineOverrides() {
        TextBlocksCore.ParsedFile file = parse("""
                { "styles": { "blue": { "color": "#8CA3B8" } },
                  "blocks": [ { "lines": [
                    { "style": "blue", "text": "a", "bold": true, "scale": 1.2 } ] } ] }
                """);
        assertNotNull(file);
        TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(file), LOG);
        TextLine line = TextBlocksCore.resolve(merged.blocks(), null, Set.of(), null, null).get(0);
        assertEquals(0xFF8CA3B8, line.style().argb());
        assertTrue(line.style().bold());
        assertEquals(1.2F, line.style().scale());
    }

    @Test
    @DisplayName("scale clamps into the sane band")
    void scaleClamp() {
        assertEquals(TextStyle.SCALE_MAX, new TextStyle(0xFFFFFFFF, false, false, 99F).scale());
        assertEquals(TextStyle.SCALE_MIN, new TextStyle(0xFFFFFFFF, false, false, 0.01F).scale());
    }

    @Test
    @DisplayName("oversized line truncates; oversized block list rejects the file")
    void capsEnforced() {
        TextBlocksCore.ParsedFile file = parse("""
                { "blocks": [ { "lines": [ { "text": "%s" } ] } ] }
                """.formatted("x".repeat(TextBlocksCore.MAX_TEXT_LENGTH + 50)));
        assertNotNull(file);
        TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(file), LOG);
        assertEquals(TextBlocksCore.MAX_TEXT_LENGTH,
                TextBlocksCore.resolve(merged.blocks(), null, Set.of(), null, null).get(0).text().length());

        StringBuilder many = new StringBuilder("{ \"blocks\": [");
        for (int i = 0; i <= TextBlocksCore.MAX_BLOCKS_PER_FILE; i++) {
            if (i > 0) {
                many.append(',');
            }
            many.append("{ \"lines\": [ \"t\" ] }");
        }
        many.append("] }");
        assertNull(parse(many.toString()));
    }

    @Test
    @DisplayName("empty merge resolves to nothing; bare-string line array accepted")
    void emptyAndBareLines() {
        TextBlocksCore.Merged merged = TextBlocksCore.merge(new ArrayList<>(), LOG);
        assertTrue(merged.blocks().isEmpty());
        assertTrue(TextBlocksCore.resolve(merged.blocks(), null, Set.of(), null, null).isEmpty());

        TextBlocksCore.ParsedFile file = parse("""
                { "blocks": [ { "lines": ["a", "b"] } ] }
                """);
        assertNotNull(file);
        assertEquals(2, TextBlocksCore.merge(List.of(file), LOG).blocks().get(0).lines().size());
    }

    @Test
    @DisplayName("color parses #RRGGBB (opaque) and #AARRGGBB; unparsable falls back to white")
    void colorForms() {
        JsonObjectStyleProbe probe = new JsonObjectStyleProbe();
        assertEquals(0xFF8CA3B8, probe.color("\"#8CA3B8\""));
        assertEquals(0x80112233, probe.color("\"#80112233\""));
        // unparsable values are tolerated: the line compiles with the white fallback
        assertEquals(TextStyle.WHITE.argb(), probe.color("\"#12345\""));
        assertEquals(TextStyle.WHITE.argb(), probe.color("123"));
    }

    /** Thin reflection-free probe: parseColor via a throwaway file context. */
    private static final class JsonObjectStyleProbe {
        Integer color(String jsonColor) {
            TextBlocksCore.ParsedFile file = TextBlocksCore.parseFile("probe.json",
                    "{ \"blocks\": [ { \"lines\": [ { \"text\": \"t\", \"color\": " + jsonColor + " } ] } ] }",
                    LOG);
            if (file == null) {
                return null;
            }
            TextBlocksCore.Merged merged = TextBlocksCore.merge(List.of(file), LOG);
            TextLine line = TextBlocksCore.resolve(merged.blocks(), null, Set.of(), null, null).get(0);
            return line.style().argb();
        }
    }
}
