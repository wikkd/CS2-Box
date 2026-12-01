package com.reclizer.csgobox.box;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * v2.1.1 RP-01 Trade Up configuration ({@code config/csbox/_tradeups.json}),
 * the CS:GO "N 换 1" grade-upgrade craft: N same-grade stamped items from one
 * box craft into one item of the next grade, rolled from that box's target
 * grade pool.
 *
 * <p>The file is optional; missing or broken means the defaults (enabled,
 * 9 inputs, same box only, target = source + 1 for every grade). The crafting
 * grid caps the input count, so only 9 (full 3x3) or 5 (plus shape) are
 * accepted counts. Pure Java — parsed beside the price table by
 * {@code BoxJsonCore} and published through {@link TradeUpRegistry}.</p>
 *
 * <p>Schema:</p>
 * <pre>
 * {
 *   "enabled": true,
 *   "count": 9,                 // 9 or 5 (crafting grid constraint)
 *   "cross_box": false,         // true: inputs may mix boxes of the same grade
 *   "grades": {
 *     "3": { "enabled": false },      // grade 3 cannot be traded up
 *     "4": { "target": 5 }            // grade 4 skips grade 5... (max clamp applies)
 *   }
 * }
 * </pre>
 */
public final class TradeUpConfig {

    public static final String FILE_NAME = "_tradeups.json";
    /** The vanilla crafting grid caps the input count: 3x3 full or the
     *  5-slot plus shape. Anything else is a config authoring error. */
    public static final Set<Integer> ALLOWED_COUNTS = Set.of(5, 9);
    public static final int DEFAULT_COUNT = 9;

    /** Defaults: everything on, no per-grade overrides. */
    public static final TradeUpConfig DEFAULT = new TradeUpConfig(true, DEFAULT_COUNT, false, Map.of());

    private final boolean enabled;
    private final int count;
    private final boolean crossBox;
    private final Map<Integer, GradeRule> grades;

    /** Per-source-grade override (absent fields fall back to the global rule). */
    public record GradeRule(boolean enabled, Integer targetOverride) {
    }

    /** One stamped input stack, reduced to its era-neutral identity. */
    public record TradeUpInput(String boxId, int grade) {
    }

    /** A valid trade-up: what the craft rolls from and into. */
    public record TradeUpPlan(String boxId, int sourceGrade, int targetGrade) {
    }

    private TradeUpConfig(boolean enabled, int count, boolean crossBox, Map<Integer, GradeRule> grades) {
        this.enabled = enabled;
        this.count = count;
        this.crossBox = crossBox;
        this.grades = grades;
    }

    public boolean enabled() {
        return enabled;
    }

    /** Required input count (5 or 9). */
    public int count() {
        return count;
    }

    /** Whether inputs may come from different boxes of the same grade. */
    public boolean crossBox() {
        return crossBox;
    }

    /**
     * Validates a craft grid reduced to its stamped identities. Returns the
     * plan to roll against, or null when the craft must not produce anything
     * (feature disabled, mixed grades/boxes, unregistered grade, disabled
     * source grade, no higher grade reachable).
     */
    public TradeUpPlan plan(List<TradeUpInput> inputs) {
        if (!enabled || inputs == null || inputs.isEmpty()) {
            return null;
        }
        int sourceGrade = inputs.get(0).grade();
        String boxId = inputs.get(0).boxId();
        if (sourceGrade < 1 || sourceGrade > BoxGrades.MAX_GRADES
                || boxId == null || boxId.isBlank()) {
            return null;
        }
        for (TradeUpInput input : inputs) {
            if (input.grade() != sourceGrade || input.boxId() == null) {
                return null;
            }
            if (!crossBox && !boxId.equals(input.boxId())) {
                return null;
            }
        }
        GradeRule rule = grades.get(sourceGrade);
        if (rule != null && !rule.enabled()) {
            return null;
        }
        int target = rule != null && rule.targetOverride() != null
                ? rule.targetOverride()
                : sourceGrade + 1;
        if (target <= sourceGrade || target > BoxGrades.MAX_GRADES) {
            return null;
        }
        return new TradeUpPlan(boxId, sourceGrade, target);
    }

    /**
     * Lenient parse (mirrors {@code PriceTable.parse}): collects issues into
     * {@code issues} instead of throwing; any malformed section keeps the
     * corresponding default. Returns {@link #DEFAULT} for a non-object input.
     */
    public static TradeUpConfig parse(JsonElement json, List<String> issues) {
        if (json == null || !json.isJsonObject()) {
            return DEFAULT;
        }
        JsonObject obj = json.getAsJsonObject();

        boolean enabled = obj.has("enabled") && obj.get("enabled").isJsonPrimitive()
                ? obj.get("enabled").getAsBoolean()
                : true;

        int count = DEFAULT_COUNT;
        if (obj.has("count")) {
            try {
                int requested = obj.get("count").getAsInt();
                if (ALLOWED_COUNTS.contains(requested)) {
                    count = requested;
                } else {
                    issues.add("count must be one of " + ALLOWED_COUNTS
                            + " (crafting grid limit), got " + requested);
                }
            } catch (Exception e) {
                issues.add("count must be a number, got " + obj.get("count"));
            }
        }

        boolean crossBox = obj.has("cross_box") && obj.get("cross_box").isJsonPrimitive()
                ? obj.get("cross_box").getAsBoolean()
                : false;

        Map<Integer, GradeRule> grades = new HashMap<>();
        if (obj.has("grades")) {
            if (!obj.get("grades").isJsonObject()) {
                issues.add("grades must be an object");
            } else {
                for (Map.Entry<String, JsonElement> entry : obj.getAsJsonObject("grades").entrySet()) {
                    int level;
                    try {
                        level = Integer.parseInt(entry.getKey().trim());
                    } catch (NumberFormatException e) {
                        issues.add("grades key \"" + entry.getKey() + "\" is not a grade level");
                        continue;
                    }
                    if (level < 1 || level > BoxGrades.MAX_GRADES) {
                        issues.add("grades key " + level + " is outside 1.." + BoxGrades.MAX_GRADES);
                        continue;
                    }
                    if (entry.getValue() == null || !entry.getValue().isJsonObject()) {
                        issues.add("grades." + level + " must be an object");
                        continue;
                    }
                    JsonObject rule = entry.getValue().getAsJsonObject();
                    boolean ruleEnabled = rule.has("enabled") && rule.get("enabled").isJsonPrimitive()
                            ? rule.get("enabled").getAsBoolean()
                            : true;
                    Integer targetOverride = null;
                    if (rule.has("target") && rule.get("target").isJsonPrimitive()) {
                        try {
                            int requested = rule.get("target").getAsInt();
                            if (requested >= 1 && requested <= BoxGrades.MAX_GRADES) {
                                targetOverride = requested;
                            } else {
                                issues.add("grades." + level + ".target " + requested
                                        + " is outside 1.." + BoxGrades.MAX_GRADES);
                            }
                        } catch (Exception e) {
                            issues.add("grades." + level + ".target must be a number");
                        }
                    }
                    grades.put(level, new GradeRule(ruleEnabled, targetOverride));
                }
            }
        }

        return new TradeUpConfig(enabled, count, crossBox, Map.copyOf(grades));
    }
}
