package com.reclizer.csgobox.box;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Identity of the save / server that is currently running, matched against
 * the {@code "scope"} field of boxes and price-table entries
 * ({@link ScopeRule}).
 *
 * <p>An identity is a set of interchangeable keys:</p>
 * <ul>
 *   <li>the explicit id the owner wrote in {@code config/csbox/_server.json}
 *       ({@code {"id": "skyblock-1"}}), when present;</li>
 *   <li>auto-derived keys bound by the platform when the server starts — the
 *       world folder name, plus the world's display name for single-player.</li>
 * </ul>
 *
 * <p>Outside a running server (client startup pre-load, a client connected to
 * a remote server) no identity is bound and scope filtering is switched off:
 * configs load exactly as they did before the field existed.</p>
 *
 * <p>Cross-platform static holder in the shape of {@link TradeUpRegistry}. The
 * platform entry class calls {@link #bind} on server start (before boxes load)
 * and {@link #unbind} on server stop; {@code BoxJsonCore} publishes the
 * explicit id on every load.</p>
 */
public final class ServerIdentity {

    /** File name inside {@code config/csbox/}; underscore = never a box. */
    public static final String FILE_NAME = "_server.json";

    /** Longest accepted explicit id. */
    public static final int MAX_ID_LENGTH = 128;

    private static volatile boolean bound;
    private static volatile Set<String> autoKeys = Set.of();
    private static volatile String explicitId;

    private ServerIdentity() {
    }

    /**
     * Binds the running server's auto-derived keys (server start), in the
     * order given — the first one is the canonical key configs pulled from
     * this server are tagged with, so it must not change between runs. Blank
     * entries are dropped. An empty collection still counts as bound: a
     * server with no derivable key matches whitelists never and blacklists
     * always.
     */
    public static synchronized void bind(Collection<String> keys) {
        LinkedHashSet<String> kept = new LinkedHashSet<>();
        if (keys != null) {
            for (String key : keys) {
                if (key != null && !key.isBlank()) {
                    kept.add(key.trim());
                }
            }
        }
        autoKeys = Collections.unmodifiableSet(kept);
        bound = true;
    }

    /** Drops the running server's keys (server stop). The explicit id from
     *  {@code _server.json} is kept — it is a file property, not a server one. */
    public static synchronized void unbind() {
        autoKeys = Set.of();
        bound = false;
    }

    public static boolean isBound() {
        return bound;
    }

    /** Publishes the explicit id from {@code _server.json}; null = not configured. */
    public static void setExplicitId(String id) {
        explicitId = (id == null || id.isBlank()) ? null : id.trim();
    }

    /** The configured explicit id, or null. */
    public static String explicitId() {
        return explicitId;
    }

    /** Auto-derived keys of the running server (empty when unbound). */
    public static Set<String> autoKeys() {
        return autoKeys;
    }

    /**
     * Every key the running server answers to — the explicit id first, then
     * the auto-derived keys. Empty when no server is running.
     */
    public static Set<String> keys() {
        if (!bound) {
            return Set.of();
        }
        LinkedHashSet<String> all = new LinkedHashSet<>();
        if (explicitId != null) {
            all.add(explicitId);
        }
        all.addAll(autoKeys);
        return Collections.unmodifiableSet(all);
    }

    /**
     * The one key used to tag configs pulled from this server: the explicit id
     * when configured, otherwise the first auto-derived key. Null when nothing
     * is available.
     */
    public static String canonicalKey() {
        if (explicitId != null) {
            return explicitId;
        }
        for (String key : autoKeys) {
            return key;
        }
        return null;
    }

    /**
     * Whether a config carrying {@code rule} takes effect here. No rule — or
     * no running server — means yes: scope filtering only ever narrows.
     */
    public static boolean applies(ScopeRule rule) {
        return rule == null || !bound || rule.matches(keys());
    }

    /**
     * Reads the {@code _server.json} root. Returns the trimmed id, or null when
     * the file does not configure one; problems are appended to {@code issues}.
     * Never throws.
     */
    public static String parseId(JsonElement root, List<String> issues) {
        if (root == null || root.isJsonNull()) {
            return null;
        }
        if (!root.isJsonObject()) {
            issues.add(FILE_NAME + " root must be a JSON object like {\"id\": \"my-server\"}");
            return null;
        }
        JsonObject obj = root.getAsJsonObject();
        for (String field : obj.keySet()) {
            if (!"id".equals(field)) {
                issues.add(FILE_NAME + " unknown field '" + field + "' (only \"id\" is read)");
            }
        }
        if (!obj.has("id") || obj.get("id").isJsonNull()) {
            return null;
        }
        JsonElement id = obj.get("id");
        if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) {
            issues.add(FILE_NAME + " \"id\" must be a string, got " + id);
            return null;
        }
        String value = id.getAsString().trim();
        if (value.isEmpty()) {
            issues.add(FILE_NAME + " \"id\" is blank");
            return null;
        }
        if (value.length() > MAX_ID_LENGTH) {
            issues.add(FILE_NAME + " \"id\" is longer than " + MAX_ID_LENGTH + " characters");
            return null;
        }
        return value;
    }
}
