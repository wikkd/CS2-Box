package com.reclizer.csgobox.rarity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Parsed {@code config/csbox/rarity_map.json}: data-driven translation from
 * CS2-Box semantic rarity keys to target-mod rarity ids.
 *
 * <p>Shape:</p>
 *
 * <pre>{@code
 * {
 *   "defaults": { "color": { "consumer": "0xAAAAAA" } },
 *   "targets": {
 *     "apotheosis": { "classified": "apotheosis:mythic" },
 *     "vanilla":    { "classified": "epic" }
 *   }
 * }
 * }</pre>
 *
 * <p>Lookups are deliberately strict: a missing target or a missing semantic
 * entry returns {@code null} (no invented target tiers) so platforms only
 * apply translations that were explicitly configured. {@code defaults.color}
 * is reserved presentation metadata and is never used to override the
 * existing nameColor display path (semantic vs presentation separation).</p>
 */
public record RarityMap(
        Map<String, Map<String, String>> targets,
        Map<String, String> defaultColors
) {

    /** File name inside {@code config/csbox/}. */
    public static final String FILE_NAME = "rarity_map.json";

    /** Default file content written on first run: semantic only, no translations. */
    public static final String DEFAULT_JSON = "{\n  \"targets\": {}\n}\n";

    /** Empty map: semantic rarity only, no cross-mod translations. */
    public static final RarityMap EMPTY = new RarityMap(Map.of(), Map.of());

    public RarityMap {
        Map<String, Map<String, String>> targetsCopy = new LinkedHashMap<>();
        if (targets != null) {
            for (Map.Entry<String, Map<String, String>> entry : targets.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                Map<String, String> inner = new LinkedHashMap<>();
                for (Map.Entry<String, String> mapping : entry.getValue().entrySet()) {
                    if (mapping.getKey() != null && mapping.getValue() != null) {
                        inner.put(mapping.getKey(), mapping.getValue());
                    }
                }
                targetsCopy.put(entry.getKey(), Collections.unmodifiableMap(inner));
            }
        }
        targets = Collections.unmodifiableMap(targetsCopy);
        defaultColors = defaultColors == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(defaultColors));
    }

    /**
     * Target rarity id for a semantic key, or {@code null} when the target or
     * semantic key is not configured. Never invents a fallback.
     */
    public String resolve(String target, String semanticKey) {
        if (target == null || semanticKey == null) {
            return null;
        }
        Map<String, String> mapping = targets.get(target);
        return mapping == null ? null : mapping.get(semanticKey);
    }

    /** Convenience: resolves a legacy grade (1..5) through the semantic tier. */
    public String resolveGrade(String target, int grade) {
        return resolve(target, RarityProtocol.semanticForGrade(grade));
    }

    /** True when no translation rows are configured. */
    public boolean isEmpty() {
        return targets.isEmpty();
    }

    /** True when {@code target} has at least one mapped semantic tier. */
    public boolean hasTarget(String target) {
        Map<String, String> mapping = targets.get(target);
        return mapping != null && !mapping.isEmpty();
    }

    /** Reserved presentation metadata lookup; not applied by the protocol. */
    public String defaultColor(String semanticKey) {
        return semanticKey == null ? null : defaultColors.get(semanticKey);
    }
}
