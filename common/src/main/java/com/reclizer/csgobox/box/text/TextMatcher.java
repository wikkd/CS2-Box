package com.reclizer.csgobox.box.text;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Structured matcher deciding which inspect targets a text block applies to
 * (the block's "when" section). All three dimensions are optional — an
 * absent list matches anything, which is what makes a block written for
 * "item X in any box" work on plain right-click inspects that carry no
 * source-box context.
 *
 * <p>Item entries may be a registry id ({@code "tacz:modern_kinetic_gun"})
 * or a vanilla item tag ({@code "#c:ingots"}).</p>
 *
 * @param items  registry ids / {@code #tag} entries, null = any item
 * @param boxes  box ids, null = any box (and matches box-less inspects)
 * @param grades grade levels (0-based as in box config), null = any grade
 */
public record TextMatcher(List<String> items, List<String> boxes, List<Integer> grades) {

    /** Matches every inspect target (all dimensions unrestricted). */
    public static final TextMatcher EMPTY = new TextMatcher(null, null, null);

    public TextMatcher {
        items = items == null ? List.of() : List.copyOf(items);
        boxes = boxes == null ? List.of() : List.copyOf(boxes);
        grades = grades == null ? List.of() : List.copyOf(grades);
    }

    /** True when this matcher places no restriction at all. */
    public boolean matchesEverything() {
        return this.items.isEmpty() && this.boxes.isEmpty() && this.grades.isEmpty();
    }

    /** Item entry that starts with '#' is a tag reference. */
    public static boolean isTagEntry(String entry) {
        return entry != null && entry.startsWith("#");
    }

    /** Tag name behind a {@code #tag} entry (without the prefix). */
    public static String tagName(String entry) {
        return entry.substring(1);
    }

    /**
     * Tests this matcher against one inspect target. Empty dimension lists
     * match anything; non-empty lists require membership.
     *
     * @param itemId registry id of the inspected item, e.g. {@code "tacz:ak47"}
     * @param itemTags tag ids of the inspected item ({@code "c:ingots"} form, no '#')
     * @param boxId  source box id, or null when the inspect carries no box context
     * @param grade  grade level, or null when unknown
     */
    public boolean matches(String itemId, Set<String> itemTags, String boxId, Integer grade) {
        if (!this.items.isEmpty() && !matchesItem(itemId, itemTags)) {
            return false;
        }
        if (!this.boxes.isEmpty()) {
            if (boxId == null || !this.boxes.contains(boxId)) {
                return false;
            }
        }
        if (!this.grades.isEmpty()) {
            if (grade == null || !this.grades.contains(grade)) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesItem(String itemId, Set<String> itemTags) {
        if (itemId == null) {
            return false;
        }
        for (String entry : this.items) {
            if (isTagEntry(entry)) {
                if (itemTags != null && itemTags.contains(tagName(entry).toLowerCase(Locale.ROOT))) {
                    return true;
                }
            } else if (entry.equals(itemId)) {
                return true;
            }
        }
        return false;
    }
}
