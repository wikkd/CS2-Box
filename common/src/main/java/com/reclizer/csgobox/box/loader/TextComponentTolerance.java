package com.reclizer.csgobox.box.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Locale;
import java.util.Set;

/**
 * v2.1.1 loader tolerance for the text-component valued data components
 * ({@code minecraft:custom_name} / {@code item_name} / {@code lore}).
 *
 * Vanilla's codecs expect these values to be JSON text documents (an object,
 * an array for lore, or a quoted JSON string literal). A bare string such as
 * {@code "组件之刃"} is not a document; it only ever worked by decoder
 * leniency (and broke on the strict FLAT codec — the modern_crate demo hit
 * exactly this). The loader wraps bare strings as {"text": ...} so
 * hand-written configs keep working on strict codecs, while document-shaped
 * values pass through untouched.
 */
public final class TextComponentTolerance {

    /** Component keys (namespace stripped) whose value is a text component. */
    private static final Set<String> TEXT_VALUED_KEYS = Set.of("custom_name", "item_name", "lore");

    private TextComponentTolerance() {
    }

    /** Returns the (possibly wrapped) value for one components entry. */
    public static JsonElement tolerantValue(String componentKey, JsonElement value) {
        if (value == null || !(value.isJsonPrimitive() || value.isJsonArray())) {
            return value;
        }
        String key = componentKey.toLowerCase(Locale.ROOT);
        int colon = key.indexOf(':');
        if (colon >= 0) {
            key = key.substring(colon + 1);
        }
        if (!TEXT_VALUED_KEYS.contains(key)) {
            return value;
        }
        if (value.isJsonPrimitive()) {
            JsonPrimitive primitive = value.getAsJsonPrimitive();
            if (!primitive.isString()) {
                return value;
            }
            JsonElement wrapped = wrapBareText(primitive.getAsString());
            return wrapped != null ? wrapped : value;
        }
        // lore: wrap each bare string member, keep the rest verbatim.
        JsonArray array = value.getAsJsonArray();
        JsonArray out = new JsonArray();
        boolean changed = false;
        for (JsonElement element : array) {
            if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                JsonElement wrapped = wrapBareText(element.getAsString());
                if (wrapped != null) {
                    out.add(wrapped);
                    changed = true;
                    continue;
                }
            }
            out.add(element);
        }
        return changed ? out : value;
    }

    /**
     * NBT-era form of the same rule ({@code display.Name} / {@code display.Lore}
     * strings are hover-time JSON documents): returns the wrapped document as a
     * serialized JSON string, or null when the value already looks like a
     * document (object/array opening, or a quoted JSON string literal).
     */
    public static String tolerantTextString(String raw) {
        JsonElement wrapped = wrapBareText(raw);
        return wrapped != null ? wrapped.toString() : null;
    }

    /** {"text": raw} for a bare string; null when the value already looks like
     *  a document (object/array opening, or a quoted JSON string literal). */
    private static JsonElement wrapBareText(String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()
                || trimmed.charAt(0) == '{'
                || trimmed.charAt(0) == '['
                || trimmed.charAt(0) == '"') {
            return null;
        }
        JsonObject text = new JsonObject();
        text.addProperty("text", raw);
        return text;
    }
}
