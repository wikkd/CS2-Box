package com.reclizer.csgobox.box.text;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java kernel for the {@code config/csbox/text/} examine-text namespace:
 * parses the per-file JSON (styles + blocks), merges files with the CSS-spirit
 * cascade, and resolves matching lines for one inspect target. No Minecraft
 * imports — the platform layer feeds plain ids/tags/boxId/grade in and renders
 * the {@link TextLine} list out.
 *
 * <p>Cascade contract: files sort by (priority ascending, source name
 * ascending); style classes merge in that order with later files overriding
 * same-name classes; matching blocks keep that order, so a higher-priority
 * file appends its lines after lower-priority ones. Unknown fields warn and
 * are ignored; malformed shapes reject the whole file (mirroring the
 * inspect-audio declaration layer's discipline).</p>
 */
public final class TextBlocksCore {

    /** Per-file sanity caps (abuse guard; exceeding rejects the file). */
    public static final int MAX_BLOCKS_PER_FILE = 200;
    public static final int MAX_LINES_PER_BLOCK = 64;
    public static final int MAX_TEXT_LENGTH = 512;
    /** Post-merge block cap — extras are skipped with one warning. */
    public static final int MAX_BLOCKS_TOTAL = 1000;

    private static final Set<String> FILE_KEYS = Set.of("priority", "styles", "blocks");
    private static final Set<String> STYLE_KEYS = Set.of("color", "bold", "italic", "scale");
    private static final Set<String> BLOCK_KEYS = Set.of("when", "base", "lines");
    private static final Set<String> WHEN_KEYS = Set.of("items", "boxes", "grades");
    private static final Set<String> LINE_KEYS = Set.of("text", "style", "color", "bold", "italic", "scale");

    private TextBlocksCore() {
    }

    // ------------------------------------------------------------------ parse

    /** One parsed (not yet merged) file. */
    public record ParsedFile(int priority, String source,
                             Map<String, StyleSpec> styles, List<Block> blocks) {
    }

    /** Parse-level block: matcher + base class name + raw lines. */
    public record Block(TextMatcher when, String base, List<Line> lines) {
    }

    /** Parse-level line: text + optional class reference + optional inline bag. */
    public record Line(String text, String style, StyleSpec inline) {
    }

    /**
     * Parses one file's JSON text. Returns null when the file is rejected
     * (parse error or malformed shape) — rejection is always logged.
     */
    public static ParsedFile parseFile(String source, String jsonText, Logger log) {
        JsonElement root;
        try {
            root = JsonParser.parseString(jsonText);
        } catch (JsonParseException | IllegalStateException e) {
            log.error("[csgobox text] {} is not valid JSON, rejecting the file: {}", source, e.getMessage());
            return null;
        }
        if (!root.isJsonObject()) {
            log.error("[csgobox text] {} must be a JSON object, rejecting the file", source);
            return null;
        }
        JsonObject obj = root.getAsJsonObject();
        warnUnknownKeys(source, obj, FILE_KEYS, "file", log);

        int priority = 0;
        if (obj.has("priority")) {
            if (!obj.get("priority").isJsonPrimitive() || !obj.getAsJsonPrimitive("priority").isNumber()) {
                log.error("[csgobox text] {}: 'priority' must be an integer, rejecting the file", source);
                return null;
            }
            priority = obj.getAsJsonPrimitive("priority").getAsInt();
        }

        Map<String, StyleSpec> styles = new LinkedHashMap<>();
        if (obj.has("styles")) {
            if (!obj.get("styles").isJsonObject()) {
                log.error("[csgobox text] {}: 'styles' must be an object, rejecting the file", source);
                return null;
            }
            for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("styles").entrySet()) {
                StyleSpec spec = parseStyleSpec(source, e.getKey(), e.getValue(), true, log);
                if (spec == null) {
                    return null; // named class with malformed shape rejects the file
                }
                styles.put(e.getKey(), spec);
            }
        }

        List<Block> blocks = new ArrayList<>();
        if (obj.has("blocks")) {
            if (!obj.get("blocks").isJsonArray()) {
                log.error("[csgobox text] {}: 'blocks' must be an array, rejecting the file", source);
                return null;
            }
            JsonArray arr = obj.getAsJsonArray("blocks");
            if (arr.size() > MAX_BLOCKS_PER_FILE) {
                log.error("[csgobox text] {}: {} blocks exceeds the cap of {}, rejecting the file",
                        source, arr.size(), MAX_BLOCKS_PER_FILE);
                return null;
            }
            for (int i = 0; i < arr.size(); i++) {
                Block block = parseBlock(source, i, arr.get(i), log);
                if (block == null) {
                    return null;
                }
                blocks.add(block);
            }
        }
        return new ParsedFile(priority, source, styles, blocks);
    }

    /** Null = reject file (named classes) / skip line (inline bags). */
    private static StyleSpec parseStyleSpec(String source, String ctx, JsonElement el,
                                            boolean colorRequired, Logger log) {
        if (!el.isJsonObject()) {
            log.error("[csgobox text] {}: style '{}' must be an object", source, ctx);
            return null;
        }
        JsonObject obj = el.getAsJsonObject();
        warnUnknownKeys(source, obj, STYLE_KEYS, "style '" + ctx + "'", log);
        StyleSpec spec = new StyleSpec();
        if (obj.has("color")) {
            Integer argb = parseColor(source, ctx, obj.get("color"), log);
            if (argb == null) {
                return colorRequired ? null : spec; // bad inline color just falls back
            }
            spec.argb = argb;
        } else if (colorRequired) {
            log.error("[csgobox text] {}: style '{}' is missing required 'color', rejecting the file", source, ctx);
            return null;
        }
        spec.bold = parseBool(source, ctx, obj, "bold", log);
        spec.italic = parseBool(source, ctx, obj, "italic", log);
        if (obj.has("scale")) {
            if (!obj.get("scale").isJsonPrimitive() || !obj.getAsJsonPrimitive("scale").isNumber()) {
                log.warn("[csgobox text] {}: style '{}' has non-number 'scale', ignoring it", source, ctx);
            } else {
                spec.scale = obj.getAsJsonPrimitive("scale").getAsFloat();
            }
        }
        return spec;
    }

    private static Boolean parseBool(String source, String ctx, JsonObject obj, String key, Logger log) {
        if (!obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            log.warn("[csgobox text] {}: '{}' must be a boolean, ignoring it", source, ctx);
            return null;
        }
        return el.getAsBoolean();
    }

    /** "#RRGGBB" or "#AARRGGBB" (opaque assumed when alpha omitted). Null = unparsable. */
    public static Integer parseColor(String source, String ctx, JsonElement el, Logger log) {
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            log.warn("[csgobox text] {}: color must be a \"#RRGGBB\" string", source);
            return null;
        }
        String s = el.getAsString().trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        try {
            long v = Long.parseLong(s, 16);
            if (s.length() == 6) {
                return (int) (0xFF000000L | v);
            }
            if (s.length() == 8) {
                return (int) v;
            }
        } catch (NumberFormatException ignored) {
            // fall through to the warning below
        }
        log.warn("[csgobox text] {}: unparsable color value, ignoring it", source);
        return null;
    }

    private static Block parseBlock(String source, int index, JsonElement el, Logger log) {
        String ctx = "blocks[" + index + "]";
        if (!el.isJsonObject()) {
            log.error("[csgobox text] {}: must be an object, rejecting the file", source);
            return null;
        }
        JsonObject obj = el.getAsJsonObject();
        warnUnknownKeys(source, obj, BLOCK_KEYS, ctx, log);

        TextMatcher when = TextMatcher.EMPTY;
        if (obj.has("when")) {
            if (!obj.get("when").isJsonObject()) {
                log.error("[csgobox text] {}: 'when' must be an object, rejecting the file", source);
                return null;
            }
            when = parseWhen(source, obj.getAsJsonObject("when"), log);
            if (when == null) {
                return null;
            }
        }

        String base = null;
        if (obj.has("base")) {
            if (!obj.get("base").isJsonPrimitive() || !obj.getAsJsonPrimitive("base").isString()) {
                log.error("[csgobox text] {}: 'base' must be a style class name, rejecting the file", source);
                return null;
            }
            base = obj.getAsJsonPrimitive("base").getAsString();
        }

        if (!obj.has("lines") || !obj.get("lines").isJsonArray()) {
            log.error("[csgobox text] {}: missing 'lines' array, rejecting the file", source);
            return null;
        }
        JsonArray arr = obj.getAsJsonArray("lines");
        if (arr.size() > MAX_LINES_PER_BLOCK) {
            log.error("[csgobox text] {}: {} lines exceeds the cap of {}, rejecting the file",
                    ctx, arr.size(), MAX_LINES_PER_BLOCK);
            return null;
        }
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            Line line = parseLine(source, ctx + "[" + i + "]", arr.get(i), log);
            if (line == null) {
                return null;
            }
            if (!line.text().isEmpty()) {
                lines.add(line);
            }
        }
        return new Block(when, base, List.copyOf(lines));
    }

    private static TextMatcher parseWhen(String source, JsonObject obj, Logger log) {
        warnUnknownKeys(source, obj, WHEN_KEYS, "'when'", log);
        List<String> items = parseStringList(source, obj, "items", log);
        if (items == null) {
            return null;
        }
        List<String> boxes = parseStringList(source, obj, "boxes", log);
        if (boxes == null) {
            return null;
        }
        List<Integer> grades = new ArrayList<>();
        if (obj.has("grades")) {
            if (!obj.get("grades").isJsonArray()) {
                log.error("[csgobox text] {}: 'grades' must be an array of integers, rejecting the file", source);
                return null;
            }
            for (JsonElement el : obj.getAsJsonArray("grades")) {
                if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
                    log.error("[csgobox text] {}: 'grades' must be an array of integers, rejecting the file", source);
                    return null;
                }
                grades.add(el.getAsInt());
            }
        }
        return new TextMatcher(items, boxes, grades);
    }

    /** Null = reject file. */
    private static List<String> parseStringList(String source, JsonObject obj, String key, Logger log) {
        if (!obj.has(key)) {
            return List.of();
        }
        if (!obj.get(key).isJsonArray()) {
            log.error("[csgobox text] {}: '{}' must be an array of strings, rejecting the file", source, key);
            return null;
        }
        List<String> out = new ArrayList<>();
        for (JsonElement el : obj.getAsJsonArray(key)) {
            if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
                log.error("[csgobox text] {}: '{}' must be an array of strings, rejecting the file", source, key);
                return null;
            }
            out.add(el.getAsString());
        }
        return out;
    }

    private static Line parseLine(String source, String ctx, JsonElement el, Logger log) {
        // A bare string is accepted as a default-styled line (tolerance precedent).
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            return truncate(new Line(el.getAsString(), null, null), ctx, log);
        }
        if (!el.isJsonObject()) {
            log.error("[csgobox text] {}: must be a string or an object, rejecting the file", ctx);
            return null;
        }
        JsonObject obj = el.getAsJsonObject();
        warnUnknownKeys(source, obj, LINE_KEYS, ctx, log);
        if (!obj.has("text") || !obj.get("text").isJsonPrimitive() || !obj.getAsJsonPrimitive("text").isString()) {
            log.error("[csgobox text] {}: missing string 'text', rejecting the file", ctx);
            return null;
        }
        String styleName = null;
        if (obj.has("style")) {
            if (!obj.get("style").isJsonPrimitive() || !obj.getAsJsonPrimitive("style").isString()) {
                log.error("[csgobox text] {}: 'style' must be a style class name, rejecting the file", ctx);
                return null;
            }
            styleName = obj.getAsJsonPrimitive("style").getAsString();
        }
        StyleSpec inline = parseStyleSpec(source, ctx, obj, false, log);
        if (inline == null) {
            return null;
        }
        if (inline.isEmpty()) {
            inline = null;
        }
        return truncate(new Line(obj.get("text").getAsString(), styleName, inline), ctx, log);
    }

    private static Line truncate(Line line, String ctx, Logger log) {
        if (line.text().length() > MAX_TEXT_LENGTH) {
            log.warn("[csgobox text] {}: line longer than {} chars, truncated", ctx, MAX_TEXT_LENGTH);
            return new Line(line.text().substring(0, MAX_TEXT_LENGTH), line.style(), line.inline());
        }
        return line;
    }

    private static void warnUnknownKeys(String source, JsonObject obj, Set<String> known, String ctx, Logger log) {
        for (String key : obj.keySet()) {
            if (!known.contains(key)) {
                log.warn("[csgobox text] {}: unknown field '{}' in {} ignored", source, key, ctx);
            }
        }
    }

    // ------------------------------------------------------------------ merge

    /** One compiled, ready-to-sync block. */
    public record Compiled(TextMatcher when, List<TextLine> lines) {
    }

    /** Cascade-merged result: style class table + compiled blocks in file order. */
    public record Merged(Map<String, TextStyle> classes, List<Compiled> blocks) {

        /** Empty merge (folder absent or every file rejected). */
        public static Merged empty() {
            return new Merged(Map.of(), List.of());
        }
    }

    /**
     * Merges parsed files with the cascade contract (see class javadoc) and
     * compiles every line's style against the settled class table.
     */
    public static Merged merge(List<ParsedFile> files, Logger log) {
        List<ParsedFile> ordered = new ArrayList<>(files);
        ordered.sort(Comparator.comparingInt(ParsedFile::priority)
                .thenComparing(ParsedFile::source));

        Map<String, TextStyle> classes = new LinkedHashMap<>();
        // built-in classes seeded first and re-definable by config (CSS default-stylesheet spirit)
        classes.put("white", TextStyle.WHITE);
        classes.put("blue", TextStyle.BLUE);
        classes.put("orange", TextStyle.ORANGE);

        for (ParsedFile file : ordered) {
            for (Map.Entry<String, StyleSpec> e : file.styles().entrySet()) {
                StyleSpec spec = e.getValue();
                TextStyle compiled = spec.compile(classes.getOrDefault(e.getKey(), TextStyle.WHITE));
                classes.put(e.getKey(), compiled);
            }
        }

        List<Compiled> blocks = new ArrayList<>();
        for (ParsedFile file : ordered) {
            for (Block block : file.blocks()) {
                if (blocks.size() >= MAX_BLOCKS_TOTAL) {
                    log.warn("[csgobox text] total block cap {} reached, further blocks skipped",
                            MAX_BLOCKS_TOTAL);
                    return new Merged(classes, List.copyOf(blocks));
                }
                TextStyle base = block.base() != null
                        ? classes.getOrDefault(block.base(), TextStyle.WHITE)
                        : TextStyle.WHITE;
                if (block.base() != null && !classes.containsKey(block.base())) {
                    log.warn("[csgobox text] {}: unknown style class '{}', using default white",
                            file.source(), block.base());
                }
                List<TextLine> lines = new ArrayList<>();
                for (Line line : block.lines()) {
                    TextStyle style = base;
                    if (line.style() != null) {
                        TextStyle named = classes.get(line.style());
                        if (named == null) {
                            log.warn("[csgobox text] {}: unknown style class '{}' on line, using block base",
                                    file.source(), line.style());
                        } else {
                            style = named;
                        }
                    }
                    if (line.inline() != null) {
                        style = line.inline().compile(style);
                    }
                    lines.add(new TextLine(line.text(), style));
                }
                blocks.add(new Compiled(block.when(), List.copyOf(lines)));
            }
        }
        return new Merged(classes, List.copyOf(blocks));
    }

    // ---------------------------------------------------------------- resolve

    /**
     * Returns every compiled line whose matcher accepts the target, in merge
     * order. {@code itemId} uses the {@code ns:path} form, {@code itemTags}
     * tag ids without the '#' prefix, {@code boxId}/{@code grade} may be null
     * when the inspect carries no box context.
     */
    public static List<TextLine> resolve(List<Compiled> blocks, String itemId,
                                         Set<String> itemTags, String boxId, Integer grade) {
        List<TextLine> out = new ArrayList<>();
        for (Compiled block : blocks) {
            if (block.when().matches(itemId, itemTags, boxId, grade)) {
                out.addAll(block.lines());
            }
        }
        return out;
    }
}
