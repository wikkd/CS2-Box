package com.reclizer.csgobox.rarity;

import com.reclizer.csgobox.box.BoxGrades;

import java.util.List;

/**
 * Semantic rarity protocol shared by every platform (docs/DESIGN-rarity-mapping.md).
 *
 * <p>CS2-Box stamps opened items with a <b>semantic</b> rarity key derived
 * from the five canonical grade tiers:</p>
 *
 * <pre>consumer, industrial, mil_spec, restricted, classified</pre>
 *
 * <p>The semantic key is the single source of truth written onto the item
 * (data component {@code csgobox:rarity} on 1.20.5+ platforms, NBT tag
 * {@code csgobox:rarity} on 1.18.2/1.20.1). Cross-mod translations are
 * intentionally separate and data-driven through {@code rarity_map.json};
 * presentation (name color) is handled by the existing nameColor pipeline and
 * is never derived from this protocol.</p>
 */
public final class RarityProtocol {

    private RarityProtocol() {
    }

    /** Resource/network id of the semantic rarity carrier. */
    public static final String COMPONENT_ID = "csgobox:rarity";

    /** NBT tag used on pre-component platforms (1.18.2 / 1.20.1). */
    public static final String LEGACY_TAG = "csgobox:rarity";

    /** The five canonical semantic tiers, most common → rarest. */
    public static final List<String> SEMANTIC_KEYS = List.of(
            "consumer", "industrial", "mil_spec", "restricted", "classified");

    /** Built-in target name for the vanilla item rarity (1.20.5+ component). */
    public static final String VANILLA_TARGET = "vanilla";

    /**
     * Maps a legacy 1..5 grade to its semantic key. Invalid grades clamp to
     * the nearest canonical tier instead of throwing (defensive: callers
     * stamp values read from old configs).
     */
    public static String semanticForGrade(int grade) {
        return semanticForLevel(grade, BoxGrades.GRADE_COUNT);
    }

    /**
     * Positional mapping from a tier level (1 = most common, {@code tierCount}
     * = rarest) to one of the five canonical semantic keys. For the canonical
     * five tiers this is the identity ({@code 1→consumer … 5→classified});
     * custom boxes with fewer or more tiers spread evenly across the five
     * semantic tiers so the rarest tier always lands on {@code classified}.
     */
    public static String semanticForLevel(int level, int tierCount) {
        int count = Math.max(1, tierCount);
        int clamped = Math.max(1, Math.min(level, count));
        int index;
        if (count == 1) {
            index = 0;
        } else {
            double ratio = (clamped - 1) / (double) (count - 1);
            index = (int) Math.round(ratio * (SEMANTIC_KEYS.size() - 1));
        }
        index = Math.max(0, Math.min(index, SEMANTIC_KEYS.size() - 1));
        return SEMANTIC_KEYS.get(index);
    }

    /** True when {@code key} is one of the five canonical semantic keys. */
    public static boolean isSemanticKey(String key) {
        return key != null && SEMANTIC_KEYS.contains(key);
    }

    /** Canonical index 0..4 of a semantic key, or -1 when unknown. */
    public static int indexOf(String key) {
        return key == null ? -1 : SEMANTIC_KEYS.indexOf(key);
    }

    /**
     * Fallback for a semantic key read from an item: unknown or missing
     * values return {@code null} rather than inventing a tier. Callers can
     * fall back to {@link #semanticForGrade(int)} using the grade component.
     */
    public static String normalizeSemantic(String raw) {
        return isSemanticKey(raw) ? raw : null;
    }
}
