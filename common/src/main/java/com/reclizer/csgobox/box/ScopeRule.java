package com.reclizer.csgobox.box;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Where a box — or a price-table entry — takes effect: an optional whitelist
 * ({@code "only"}) or blacklist ({@code "except"}) matched against the current
 * save / server identity keys ({@link ServerIdentity}). A config without a
 * scope is global, exactly as before the field existed.
 *
 * <pre>
 * "scope": { "only":   ["skyblock-1", "smp-a"] }   // whitelist
 * "scope": { "except": ["test-server"] }          // blacklist
 * </pre>
 *
 * <p>{@code only} and {@code except} are mutually exclusive. A malformed scope
 * is reported to the author and rejects the box it belongs to: a broken
 * restriction must never widen into "everywhere". Keys compare by exact string
 * equality (case-sensitive) after trimming.</p>
 *
 * <p>Pure {@link JsonElement} functions — no Minecraft or platform imports.</p>
 */
public final class ScopeRule {

    public enum Mode { ONLY, EXCEPT }

    /** Identity keys one scope may list. */
    public static final int MAX_KEYS = 64;
    /** Longest accepted identity key. */
    public static final int MAX_KEY_LENGTH = 128;

    /**
     * Parse outcome: a rule, or an error, or neither — {@code rule == null &&
     * error == null} means "no scope given" (global). A rule and an error are
     * never both set.
     */
    public record Parsed(ScopeRule rule, String error) {

        /** The absent / JSON-null form: no restriction at all. */
        public static final Parsed ABSENT = new Parsed(null, null);

        /** True when a scope was written (well-formed or not). */
        public boolean present() {
            return rule != null || error != null;
        }
    }

    private final Mode mode;
    private final List<String> keys;

    private ScopeRule(Mode mode, List<String> keys) {
        this.mode = mode;
        this.keys = keys;
    }

    /** Whitelist: takes effect on any of {@code keys}. */
    public static ScopeRule only(Collection<String> keys) {
        return new ScopeRule(Mode.ONLY, List.copyOf(new LinkedHashSet<>(keys)));
    }

    /** Blacklist: takes effect everywhere except on {@code keys}. */
    public static ScopeRule except(Collection<String> keys) {
        return new ScopeRule(Mode.EXCEPT, List.copyOf(new LinkedHashSet<>(keys)));
    }

    public Mode mode() {
        return mode;
    }

    /** Identity keys in file order, trimmed, deduplicated. */
    public List<String> keys() {
        return keys;
    }

    /**
     * Parses one {@code "scope"} value. Never throws: a malformed scope comes
     * back as {@link Parsed#error} for the caller to report.
     */
    public static Parsed parse(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return Parsed.ABSENT;
        }
        if (!element.isJsonObject()) {
            return new Parsed(null, "expected an object {\"only\": [...]} or {\"except\": [...]}");
        }
        JsonObject obj = element.getAsJsonObject();
        boolean hasOnly = obj.has("only");
        boolean hasExcept = obj.has("except");
        for (String field : obj.keySet()) {
            if (!"only".equals(field) && !"except".equals(field)) {
                return new Parsed(null, "unknown field '" + field + "' (expected \"only\" or \"except\")");
            }
        }
        if (hasOnly && hasExcept) {
            return new Parsed(null, "\"only\" and \"except\" are mutually exclusive — keep one");
        }
        if (!hasOnly && !hasExcept) {
            return new Parsed(null, "needs \"only\" or \"except\"");
        }
        String name = hasOnly ? "only" : "except";
        JsonElement list = obj.get(name);
        if (!list.isJsonArray()) {
            return new Parsed(null, "\"" + name + "\" must be an array of save / server identity keys");
        }
        JsonArray arr = list.getAsJsonArray();
        if (arr.isEmpty()) {
            return new Parsed(null, "\"" + name + "\" lists no identity key"
                    + " — remove \"scope\" entirely for an everywhere-active box");
        }
        if (arr.size() > MAX_KEYS) {
            return new Parsed(null, "\"" + name + "\" lists " + arr.size()
                    + " keys (max " + MAX_KEYS + ")");
        }
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (int i = 0; i < arr.size(); i++) {
            JsonElement e = arr.get(i);
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
                return new Parsed(null, name + "[" + i + "] must be an identity key string");
            }
            String key = e.getAsString().trim();
            if (key.isEmpty()) {
                return new Parsed(null, name + "[" + i + "] is blank");
            }
            if (key.length() > MAX_KEY_LENGTH) {
                return new Parsed(null, name + "[" + i + "] is longer than " + MAX_KEY_LENGTH + " characters");
            }
            keys.add(key);
        }
        return new Parsed(new ScopeRule(hasOnly ? Mode.ONLY : Mode.EXCEPT, List.copyOf(keys)), null);
    }

    /**
     * Whether this rule lets a config take effect on the given identity.
     * Whitelist: at least one listed key is present; blacklist: none is.
     */
    public boolean matches(Set<String> identity) {
        if (identity == null || identity.isEmpty()) {
            return mode == Mode.EXCEPT;
        }
        for (String key : keys) {
            if (identity.contains(key)) {
                return mode == Mode.ONLY;
            }
        }
        return mode == Mode.EXCEPT;
    }

    /** The JSON form: {@code {"only":[...]}} or {@code {"except":[...]}}. */
    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        JsonArray arr = new JsonArray();
        for (String key : keys) {
            arr.add(key);
        }
        obj.add(mode == Mode.ONLY ? "only" : "except", arr);
        return obj;
    }

    /** True when this is a whitelist naming exactly {@code key} and nothing else. */
    public boolean isOnlyKey(String key) {
        return mode == Mode.ONLY && keys.size() == 1 && keys.get(0).equals(key);
    }

    @Override
    public String toString() {
        return (mode == Mode.ONLY ? "only " : "except ") + keys;
    }
}
