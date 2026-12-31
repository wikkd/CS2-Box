package com.reclizer.csgobox.box;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Central terminal price table ({@code config/csbox/_prices.json}).
 *
 * <p>v2.0.1+: per-item terminal prices are no longer written inside box
 * JSONs — every grade entry's price is resolved from this single table so
 * all terminals share one economy. Keys are item registry ids
 * ({@code "minecraft:diamond_sword"}) or {@code id#variant} sub-keys for
 * items that differ by NBT variant (TACZ guns/ammo: {@code
 * "tacz:modern_kinetic_gun#tacz:deagle_golden"}). There is NO grade-default
 * fallback anymore: a missing entry ({@link PriceRange#UNPRICED} / null)
 * means the item has no price — the terminal never offers it and the
 * recycler pays 0, and the loaders reject box files whose id entries are
 * unpriced (loot_table entries are the only allowed exception, they cannot
 * be keyed and are simply never offered).</p>
 *
 * <p>Values are either a fixed non-negative int ({@code 1500}) or an
 * inclusive random range ({@code [1500, 3000]}, written as a two-element
 * array — same style as the {@code count} interval). When a range is priced,
 * the terminal samples a fresh price per offer and the recycler samples per
 * recycle; fixed values are just ranges with {@code min == max}.</p>
 *
 * <p>Scoped prices (optional, additive — the two shapes above are unchanged):
 * a value may also be one scoped entry {@code {"price": 120, "scope":
 * {"only": ["skyblock-1"]}}} or a list mixing prices and scoped entries
 * {@code [60, {"price": 120, "scope": {...}}]}. A two-number array is always a
 * range, never a list. On a matching save / server the first matching scoped
 * entry wins, otherwise the (single) unscoped default applies, otherwise the
 * item is unpriced. {@link #parseEntries} keeps every tier;
 * {@link #resolve} picks the one in force for an identity and yields an
 * ordinary single-price table — so every consumer keeps using the plain
 * lookup API.</p>
 *
 * <p>Pure {@link JsonElement} functions — no Minecraft or platform imports —
 * so the same source compiles in the common module and is reused by every
 * platform loader. The underscore prefix keeps the file out of the box scan
 * ({@code forEachBoxJson} skips {@code _}*).</p>
 */
public final class PriceTable {

    /**
     * One priced tier of a table key: the price plus the scope it is limited
     * to ({@code null} scope = the everywhere-active default).
     */
    public record Entry(PriceRange range, ScopeRule scope) {

        public Entry {
            if (range == null || range.isUnpriced()) {
                throw new IllegalArgumentException("entry needs a priced range");
            }
        }
    }

    /** File name inside {@code config/csbox/}; underscore = never a box. */
    public static final String FILE_NAME = "_prices.json";

    /** Sentinel returned by {@link #lookup} when no entry exists: the item has
     *  no price at all — the terminal never offers it and the recycler pays
     *  0 (no grade-default fallback). */
    public static final int UNPRICED = -1;

    /** Key shape: {@code ns:path} with an optional {@code #variant} suffix. */
    private static final Pattern KEY_RE = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_./-]+(#.+)?$");

    /** NBT variant field in a legacy {@code "tag"} string: TACZ guns carry
     *  {@code GunId}, ammo carries {@code AmmoId}, attachments carry
     *  {@code AttachmentId}, and any mod may carry the generic {@code
     *  VariantId} marker (e.g. SlashBlade Resharped blades). Group 1 = the
     *  variant id. */
    private static final Pattern VARIANT_FIELD_RE = Pattern.compile(
            "\\b(?:GunId|AmmoId|AttachmentId|VariantId)\\b\\s*[:=]\\s*\"?([A-Za-z0-9_.:+-]+)\"?");

    /**
     * Cheap substring pre-filter for {@link #VARIANT_FIELD_RE}: any
     * word-boundary match of one of the four field names implies a plain
     * substring occurrence, so a miss here guarantees the regex finds
     * nothing. Long SNBT {@code tag} strings (whole gun payloads) skip the
     * O(len) regex scan entirely during box loading.
     */
    private static boolean mayContainVariantField(String tag) {
        return tag.indexOf("GunId") >= 0 || tag.indexOf("AmmoId") >= 0
                || tag.indexOf("AttachmentId") >= 0 || tag.indexOf("VariantId") >= 0;
    }

    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    /** Empty table: every item has no price (terminals offer nothing,
     *  recycler pays 0). */
    public static final PriceTable EMPTY =
            new PriceTable(Collections.emptyMap(), hashOf(Collections.emptyMap()));

    private final Map<String, PriceRange> prices;
    private final String hash;

    private PriceTable(Map<String, PriceRange> prices, String hash) {
        this.prices = prices;
        this.hash = hash;
    }

    /** True for a table key: {@code ns:path} with an optional {@code #variant} suffix. */
    public static boolean isValidKey(String key) {
        return key != null && KEY_RE.matcher(key).matches();
    }

    /**
     * Parses a price table object. Every non-conforming key/value is reported
     * through {@code issues} (as a human-readable message) and skipped; the
     * returned table always contains only valid entries, so a malformed file
     * degrades to the remaining valid prices instead of failing everything.
     * A null root (syntax error produced no object) reports one issue and
     * returns {@link #EMPTY}.
     *
     * <p>Scope-blind: each key contributes its first tier, whatever that
     * tier's scope says. The loaders resolve scoped tables through
     * {@link #parseEntries} + {@link #resolve}; this convenience is for
     * diagnostics and scope-free callers.</p>
     */
    public static PriceTable parse(JsonObject json, List<String> issues) {
        if (json == null) {
            issues.add(FILE_NAME + " root must be a JSON object");
            return EMPTY;
        }
        return resolveUnscoped(parseEntries(json, issues));
    }

    /**
     * Parses a price table object into every tier of every key, in file
     * order. Every non-conforming key/value is reported through
     * {@code issues} and skipped as a whole (a key with one bad tier is out).
     */
    public static Map<String, List<Entry>> parseEntries(JsonObject json, List<String> issues) {
        Map<String, List<Entry>> entries = new LinkedHashMap<>();
        if (json == null) {
            issues.add(FILE_NAME + " root must be a JSON object");
            return entries;
        }
        for (Map.Entry<String, JsonElement> e : json.entrySet()) {
            String key = e.getKey();
            JsonElement value = e.getValue();
            String where = "entry '" + key + "'";
            if (!isValidKey(key)) {
                issues.add(where + " is not a valid key — expected ns:path "
                        + "(optionally '#'variant for NBT-distinguished items)");
                continue;
            }
            List<Entry> parsed = parseValue(value, where, issues);
            if (parsed != null) {
                entries.put(key, parsed);
            }
        }
        return entries;
    }

    /**
     * The single-price table in force on the save / server identified by
     * {@code identityKeys}: per key the first scoped tier matching the
     * identity, else its unscoped default, else unpriced.
     */
    public static PriceTable resolve(Map<String, List<Entry>> entries, Set<String> identityKeys) {
        Map<String, PriceRange> map = new LinkedHashMap<>();
        for (Map.Entry<String, List<Entry>> e : entries.entrySet()) {
            PriceRange chosen = null;
            for (Entry entry : e.getValue()) {
                if (entry.scope() != null && entry.scope().matches(identityKeys)) {
                    chosen = entry.range();
                    break;
                }
            }
            if (chosen == null) {
                for (Entry entry : e.getValue()) {
                    if (entry.scope() == null) {
                        chosen = entry.range();
                        break;
                    }
                }
            }
            if (chosen != null) {
                map.put(e.getKey(), chosen);
            }
        }
        return new PriceTable(Collections.unmodifiableMap(map), hashOf(map));
    }

    /** Scope-blind table: the first tier of every key. */
    public static PriceTable resolveUnscoped(Map<String, List<Entry>> entries) {
        Map<String, PriceRange> map = new LinkedHashMap<>();
        for (Map.Entry<String, List<Entry>> e : entries.entrySet()) {
            if (!e.getValue().isEmpty()) {
                map.put(e.getKey(), e.getValue().get(0).range());
            }
        }
        return new PriceTable(Collections.unmodifiableMap(map), hashOf(map));
    }

    /**
     * One table value → its tiers. A number or a two-number array is the
     * familiar single price; an object is one (optionally scoped) entry; an
     * array holding at least one object is a tier list. Any other array stays
     * on the legacy range path, so its diagnostics are unchanged. Returns null
     * (after reporting) when the value is unusable.
     */
    private static List<Entry> parseValue(JsonElement value, String where, List<String> issues) {
        if (value.isJsonArray()) {
            JsonArray arr = value.getAsJsonArray();
            boolean tierList = false;
            for (JsonElement element : arr) {
                if (element.isJsonObject()) {
                    tierList = true;
                    break;
                }
            }
            if (tierList) {
                return parseTierList(arr, where, issues);
            }
        } else if (value.isJsonObject()) {
            List<String> local = new ArrayList<>();
            Entry entry = parseObjectEntry(value.getAsJsonObject(), where, local);
            if (!local.isEmpty()) {
                issues.addAll(local);
                return null;
            }
            return entry == null ? null : List.of(entry);
        }
        PriceRange range = parsePrice(value, where, issues);
        return range == null ? null : List.of(new Entry(range, null));
    }

    /**
     * A tier list such as {@code [60, {"price": 120, "scope": {...}}]}: each
     * element is a price (integer or {@code [min, max]}) or a
     * {@code {price, scope}} object. At most one tier may go without a scope
     * (the default). One bad element drops the whole key.
     */
    private static List<Entry> parseTierList(JsonArray arr, String where, List<String> issues) {
        List<String> local = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();
        int defaults = 0;
        for (int i = 0; i < arr.size(); i++) {
            JsonElement element = arr.get(i);
            String at = where + " tier " + (i + 1) + "/" + arr.size();
            Entry entry = null;
            if (element.isJsonObject()) {
                entry = parseObjectEntry(element.getAsJsonObject(), at, local);
            } else if (element.isJsonPrimitive() || element.isJsonArray()) {
                PriceRange range = parsePrice(element, at, local);
                if (range != null) {
                    entry = new Entry(range, null);
                }
            } else {
                local.add(at + " must be a price (non-negative integer or [min, max])"
                        + " or an object {\"price\": ..., \"scope\": ...}");
            }
            if (entry != null) {
                if (entry.scope() == null) {
                    defaults++;
                }
                entries.add(entry);
            }
        }
        if (defaults > 1) {
            local.add(where + " lists " + defaults + " prices without a scope"
                    + " — keep exactly one as the default");
        }
        if (!local.isEmpty()) {
            issues.addAll(local);
            return null;
        }
        return entries;
    }

    /** One {@code {"price": ..., "scope": {...}}} object (either field optional). */
    private static Entry parseObjectEntry(JsonObject obj, String at, List<String> issues) {
        for (String field : obj.keySet()) {
            if (!"price".equals(field) && !"scope".equals(field)) {
                issues.add(at + " has an unknown field '" + field + "' (expected \"price\", \"scope\")");
            }
        }
        if (!obj.has("price")) {
            issues.add(at + " is missing \"price\"");
            return null;
        }
        ScopeRule.Parsed scope = ScopeRule.parse(obj.get("scope"));
        if (scope.error() != null) {
            issues.add(at + " \"scope\" " + scope.error());
        }
        PriceRange range = parsePrice(obj.get("price"), at + " \"price\"", issues);
        return range != null && scope.error() == null ? new Entry(range, scope.rule()) : null;
    }

    /**
     * Parses one table value: a non-negative integer (fixed price) or a
     * two-element array {@code [min, max]} (random range, min &le; max).
     * Invalid values are reported through {@code issues} and return null.
     */
    private static PriceRange parsePrice(JsonElement value, String where,
                                         List<String> issues) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            double v = value.getAsDouble();
            if (v < 0 || v > (double) Integer.MAX_VALUE || v != Math.floor(v)) {
                issues.add(where + " must be a non-negative integer or a "
                        + "[min, max] range (Armory Points), got " + v);
                return null;
            }
            return PriceRange.fixed((int) v);
        }
        if (value.isJsonArray()) {
            JsonArray arr = value.getAsJsonArray();
            if (arr.size() != 2) {
                issues.add(where + " range must be exactly [min, max],"
                        + " got " + arr.size() + " element(s)");
                return null;
            }
            int[] bounds = new int[2];
            for (int i = 0; i < 2; i++) {
                JsonElement b = arr.get(i);
                if (!b.isJsonPrimitive() || !b.getAsJsonPrimitive().isNumber()) {
                    issues.add(where + " range bounds must be non-negative "
                            + "integers, got " + b);
                    return null;
                }
                double v = b.getAsDouble();
                if (v < 0 || v > (double) Integer.MAX_VALUE || v != Math.floor(v)) {
                    issues.add(where + " range bounds must be non-negative "
                            + "integers, got " + v);
                    return null;
                }
                bounds[i] = (int) v;
            }
            if (bounds[0] > bounds[1]) {
                issues.add(where + " range min (" + bounds[0]
                        + ") must not exceed max (" + bounds[1] + ")");
                return null;
            }
            return new PriceRange(bounds[0], bounds[1]);
        }
        issues.add(where + " must be a non-negative integer or a "
                + "[min, max] range (Armory Points)");
        return null;
    }

    /**
     * Terminal price range for an item id, or {@code null} when the table has
     * no entry. A variant lookup prefers {@code id#variant} and falls back to
     * the plain {@code id} price, so an author can price one variant
     * differently while everyone else keeps the shared price. The returned
     * range may be fixed ({@code min == max}) or random.
     */
    public PriceRange lookupRange(String itemId, String variant) {
        if (itemId == null) {
            return null;
        }
        if (variant != null && !variant.isEmpty()) {
            PriceRange variantPrice = prices.get(itemId + "#" + variant);
            if (variantPrice != null) {
                return variantPrice;
            }
        }
        return prices.get(itemId);
    }

    /** Plain-id range lookup without a variant. */
    public PriceRange lookupRange(String itemId) {
        return lookupRange(itemId, null);
    }

    /**
     * Extracts the NBT variant id of a box item entry ({@code GunId} /
     * {@code AmmoId} / {@code AttachmentId} for TACZ, generic {@code
     * VariantId} for any mod) from
     * any of its three serialized shapes: a legacy {@code "tag"} SNBT string,
     * a JSON-object {@code "tag"} (NBT eras), or
     * {@code components.minecraft:custom_data} (1.21+). Returns empty for
     * entries without a variant field — the caller then prices by the plain
     * item id. Does not touch the Minecraft NBT API, so it works identically
     * on every platform; {@code /csbox nbt hand} reuses it to suggest the
     * {@code id#variant} price key of the serialized stack.
     */
    public static Optional<String> variantId(JsonObject entry) {
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.has("tag")) {
            JsonElement tag = entry.get("tag");
            if (tag.isJsonPrimitive() && tag.getAsJsonPrimitive().isString()) {
                String tagStr = tag.getAsString();
                if (mayContainVariantField(tagStr)) {
                    Matcher m = VARIANT_FIELD_RE.matcher(tagStr);
                    if (m.find()) {
                        String variant = m.group(1).trim();
                        if (!variant.isEmpty()) {
                            return Optional.of(variant);
                        }
                    }
                }
            } else if (tag.isJsonObject()) {
                // JSON-object NBT form (NBT eras): TACZ writes GunId/AmmoId
                // as plain string fields of the item's root tag, other mods
                // ride the generic VariantId marker alongside the payload.
                Optional<String> v = variantField(tag.getAsJsonObject());
                if (v.isPresent()) {
                    return v;
                }
            }
        }
        // Components era (1.21+): minecraft:custom_data carries GunId
        // (TACZ guns), AmmoId (TACZ ammo) or the generic VariantId marker.
        if (entry.has("components")
                && entry.get("components").isJsonObject()) {
            JsonObject components = entry.getAsJsonObject("components");
            if (components.has("minecraft:custom_data")
                    && components.get("minecraft:custom_data").isJsonObject()) {
                Optional<String> v = variantField(
                        components.getAsJsonObject("minecraft:custom_data"));
                if (v.isPresent()) {
                    return v;
                }
            }
        }
        return Optional.empty();
    }

    /** The variant marker of a flat string-field compound: {@code GunId} /
     *  {@code AmmoId} / {@code VariantId}, in that priority order — mirrors
     *  the platform-side stack readers (TACZ guns, then TACZ ammo, then the
     *  any-mod generic marker). */
    private static Optional<String> variantField(JsonObject obj) {
        Optional<String> v = stringField(obj, "GunId");
        if (v.isPresent()) {
            return v;
        }
        v = stringField(obj, "AmmoId");
        if (v.isPresent()) {
            return v;
        }
        v = stringField(obj, "AttachmentId");
        if (v.isPresent()) {
            return v;
        }
        return stringField(obj, "VariantId");
    }

    /** A non-blank string member of {@code obj}, or empty. */
    private static Optional<String> stringField(JsonObject obj, String field) {
        JsonElement e = obj.get(field);
        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            String v = e.getAsString().trim();
            if (!v.isEmpty()) {
                return Optional.of(v);
            }
        }
        return Optional.empty();
    }

    /** Number of priced entries. */
    public int size() {
        return prices.size();
    }

    /** Unmodifiable view of key → price range entries (used by the legacy
     *  migrator and inspection code). */
    public Map<String, PriceRange> entries() {
        return prices;
    }

    public boolean isEmpty() {
        return prices.isEmpty();
    }

    /** SHA-256 of the sorted {@code key=min..max} lines; changes whenever any
     *  entry changes, used to invalidate the platform loaders' parse cache. */
    public String hash() {
        return hash;
    }

    /**
     * v2.0.1 economy: Armory Recycler payout for a table price — 90% of the
     * price, rounded UP. A 4500-point item recycles for 4050, a 10-point item
     * for 9, an 11-point item for 10; a 1-point item for 1. Non-positive
     * prices (including {@link #UNPRICED}) pay 0. Integer math
     * ({@code ceil(p * 0.9) = (p*9 + 9) / 10}) is exact for every int price.
     */
    public static int recycleYield(int price) {
        if (price <= 0) {
            return 0;
        }
        return (int) ((price * 9L + 9L) / 10L);
    }

    /**
     * Recycler payout for a random range: samples one price from the range
     * through {@code nextBounded} (per recycle) and applies the 90% rule.
     * {@link PriceRange#UNPRICED} (or null) pays 0.
     */
    public static int recycleYield(PriceRange range, IntUnaryOperator nextBounded) {
        if (range == null || range.isUnpriced()) {
            return 0;
        }
        return recycleYield(range.sample(nextBounded));
    }

    private static String hashOf(Map<String, PriceRange> map) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            List<String> keys = new ArrayList<>(map.keySet());
            Collections.sort(keys);
            for (String key : keys) {
                PriceRange r = map.get(key);
                md.update(key.getBytes(StandardCharsets.UTF_8));
                md.update((byte) '=');
                md.update((r.min() + ".." + r.max()).getBytes(StandardCharsets.UTF_8));
                md.update((byte) '\n');
            }
            byte[] out = md.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(HEX_DIGITS[(b >> 4) & 0xF]).append(HEX_DIGITS[b & 0xF]);
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}