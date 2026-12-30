package com.reclizer.csgobox.rarity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Era-neutral parser/validator for {@code rarity_map.json}. Structural
 * errors reject the whole file (returns {@code null} with error
 * diagnostics); unknown keys and unknown semantic keys are warnings and are
 * ignored so the format can grow without breaking old/mixed configs.
 */
public final class RarityMapParser {

    /** One parse diagnostic (error or warning), pure data. */
    public record Diagnostic(String source, String reason, boolean warning) {
        public static Diagnostic error(String source, String reason) {
            return new Diagnostic(source, reason, false);
        }

        public static Diagnostic warn(String source, String reason) {
            return new Diagnostic(source, reason, true);
        }
    }

    private static final List<String> KNOWN_ROOT_KEYS = List.of("defaults", "targets");
    private static final List<String> KNOWN_DEFAULTS_KEYS = List.of("color");

    private RarityMapParser() {
    }

    /**
     * Parses one rarity map file. Returns {@code null} on any error (reported
     * through {@code diagnosticsOut}); warnings still produce a map.
     */
    public static RarityMap parse(String jsonText, String source, List<Diagnostic> diagnosticsOut) {
        JsonObject root;
        try {
            root = JsonParser.parseString(jsonText).getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException | NullPointerException e) {
            diagnosticsOut.add(Diagnostic.error(source, "not a JSON object: " + e.getMessage()));
            return null;
        }
        for (String key : root.keySet()) {
            if (!KNOWN_ROOT_KEYS.contains(key)) {
                diagnosticsOut.add(Diagnostic.warn(source, "unknown key ignored: " + key));
            }
        }

        Map<String, String> defaultColors = parseDefaults(root, source, diagnosticsOut);
        if (defaultColors == null) {
            return null;
        }

        Map<String, Map<String, String>> targets = new LinkedHashMap<>();
        JsonElement targetsElement = root.get("targets");
        if (targetsElement != null) {
            if (!targetsElement.isJsonObject()) {
                diagnosticsOut.add(Diagnostic.error(source, "targets must be a JSON object"));
                return null;
            }
            for (Map.Entry<String, JsonElement> targetEntry : targetsElement.getAsJsonObject().entrySet()) {
                String target = targetEntry.getKey();
                if (!isValidTargetName(target)) {
                    diagnosticsOut.add(Diagnostic.error(source,
                            "target name must match [a-z0-9_.-]+: " + target));
                    return null;
                }
                JsonElement mappingElement = targetEntry.getValue();
                if (!mappingElement.isJsonObject()) {
                    diagnosticsOut.add(Diagnostic.error(source,
                            "targets." + target + " must be a JSON object"));
                    return null;
                }
                Map<String, String> mapping = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> entry : mappingElement.getAsJsonObject().entrySet()) {
                    String semantic = entry.getKey();
                    if (!RarityProtocol.isSemanticKey(semantic)) {
                        diagnosticsOut.add(Diagnostic.warn(source,
                                "unknown semantic rarity ignored in targets." + target + ": " + semantic));
                        continue;
                    }
                    JsonElement value = entry.getValue();
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                        diagnosticsOut.add(Diagnostic.error(source,
                                "targets." + target + "." + semantic + " must be a string"));
                        return null;
                    }
                    String targetValue = value.getAsString();
                    if (!isValidTargetValue(targetValue)) {
                        diagnosticsOut.add(Diagnostic.error(source,
                                "targets." + target + "." + semantic
                                        + " is not a valid target rarity id: " + targetValue));
                        return null;
                    }
                    mapping.put(semantic, targetValue);
                }
                targets.put(target, mapping);
            }
        }
        return new RarityMap(targets, defaultColors);
    }

    private static Map<String, String> parseDefaults(JsonObject root, String source,
                                                    List<Diagnostic> diagnosticsOut) {
        Map<String, String> colors = new LinkedHashMap<>();
        JsonElement defaults = root.get("defaults");
        if (defaults == null) {
            return colors;
        }
        if (!defaults.isJsonObject()) {
            diagnosticsOut.add(Diagnostic.error(source, "defaults must be a JSON object"));
            return null;
        }
        JsonObject defaultsObject = defaults.getAsJsonObject();
        for (String key : defaultsObject.keySet()) {
            if (!KNOWN_DEFAULTS_KEYS.contains(key)) {
                diagnosticsOut.add(Diagnostic.warn(source, "unknown key ignored: defaults." + key));
            }
        }
        JsonElement color = defaultsObject.get("color");
        if (color == null) {
            return colors;
        }
        if (!color.isJsonObject()) {
            diagnosticsOut.add(Diagnostic.error(source, "defaults.color must be a JSON object"));
            return null;
        }
        for (Map.Entry<String, JsonElement> entry : color.getAsJsonObject().entrySet()) {
            String semantic = entry.getKey();
            if (!RarityProtocol.isSemanticKey(semantic)) {
                diagnosticsOut.add(Diagnostic.warn(source,
                        "unknown semantic rarity ignored in defaults.color: " + semantic));
                continue;
            }
            JsonElement value = entry.getValue();
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                diagnosticsOut.add(Diagnostic.error(source,
                        "defaults.color." + semantic + " must be a string"));
                return null;
            }
            String rawColor = value.getAsString();
            if (!isValidColor(rawColor)) {
                diagnosticsOut.add(Diagnostic.error(source,
                        "defaults.color." + semantic + " must be a 0xRRGGBB or #RRGGBB color: " + rawColor));
                return null;
            }
            colors.put(semantic, rawColor);
        }
        return colors;
    }

    /** Target names are simple identifiers ({@code vanilla}, {@code apotheosis}). */
    public static boolean isValidTargetName(String name) {
        if (name == null || name.isEmpty() || name.length() > 64) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '.' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Target rarity ids may be plain enum names ({@code epic}) or namespaced
     * ids ({@code apotheosis:mythic}); optional {@code /} path segments are
     * allowed for data-driven registries.
     */
    public static boolean isValidTargetValue(String value) {
        if (value == null || value.isEmpty() || value.length() > 256) {
            return false;
        }
        int colon = value.indexOf(':');
        if (colon >= 0 && (colon == 0 || colon == value.length() - 1
                || value.indexOf(':', colon + 1) >= 0)) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '.' || c == '-' || c == ':' || c == '/';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidColor(String raw) {
        if (raw == null) {
            return false;
        }
        String hex;
        if (raw.startsWith("0x") || raw.startsWith("0X")) {
            hex = raw.substring(2);
        } else if (raw.startsWith("#")) {
            hex = raw.substring(1);
        } else {
            return false;
        }
        return hex.length() == 6 && hex.chars().allMatch(c ->
                (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'));
    }
}
