package com.reclizer.csgobox.box;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for the RP-01 trade-up configuration kernel (v2.1.1). */
class TradeUpConfigTest {

    private static TradeUpConfig parse(String json) {
        return TradeUpConfig.parse(JsonParser.parseString(json).isJsonObject()
                ? JsonParser.parseString(json).getAsJsonObject()
                : JsonParser.parseString(json), new ArrayList<>());
    }

    private static TradeUpConfig.TradeUpInput input(String boxId, int grade) {
        return new TradeUpConfig.TradeUpInput(boxId, grade);
    }

    @Test
    void defaultsAreEnabledCount9SameBox() {
        TradeUpConfig config = TradeUpConfig.DEFAULT;
        assertTrue(config.enabled());
        assertEquals(9, config.count());
        assertFalse(config.crossBox());
    }

    @Test
    void planRollsSourcePlusOneByDefault() {
        List<TradeUpConfig.TradeUpInput> inputs = List.of(
                input("csgobox:gun_crate", 2), input("csgobox:gun_crate", 2));
        TradeUpConfig.TradeUpPlan plan = TradeUpConfig.DEFAULT.plan(inputs);
        assertNotNull(plan);
        assertEquals("csgobox:gun_crate", plan.boxId());
        assertEquals(2, plan.sourceGrade());
        assertEquals(3, plan.targetGrade());
    }

    @Test
    void mixedGradesAreRejected() {
        assertNull(TradeUpConfig.DEFAULT.plan(List.of(
                input("csgobox:gun_crate", 2), input("csgobox:gun_crate", 3))));
    }

    @Test
    void mixedBoxesAreRejectedByDefault() {
        assertNull(TradeUpConfig.DEFAULT.plan(List.of(
                input("csgobox:gun_crate", 2), input("csgobox:ammo_crate", 2))));
    }

    @Test
    void crossBoxAllowsMixedBoxesOfSameGrade() {
        TradeUpConfig config = parse("{\"cross_box\": true}");
        TradeUpConfig.TradeUpPlan plan = config.plan(List.of(
                input("csgobox:gun_crate", 2), input("csgobox:ammo_crate", 2)));
        assertNotNull(plan);
        assertEquals(2, plan.sourceGrade());
    }

    @Test
    void blankOrMixedBoxIdRejectedEvenCrossBox() {
        TradeUpConfig config = parse("{\"cross_box\": true}");
        assertNull(config.plan(List.of(input("csgobox:gun_crate", 2), input(null, 2))));
        assertNull(config.plan(List.of(input("  ", 2), input("csgobox:gun_crate", 2))));
    }

    @Test
    void gradeBoundsAreEnforced() {
        assertNull(TradeUpConfig.DEFAULT.plan(List.of(input("b", 0))));
        assertNull(TradeUpConfig.DEFAULT.plan(List.of(input("b", BoxGrades.MAX_GRADES + 1))));
        // top grade with no override has no higher grade to roll into
        assertNull(TradeUpConfig.DEFAULT.plan(List.of(input("b", BoxGrades.MAX_GRADES))));
    }

    @Test
    void disabledGlobalSwitchRejectsEverything() {
        TradeUpConfig config = parse("{\"enabled\": false}");
        assertNull(config.plan(List.of(input("b", 1))));
        assertFalse(config.enabled());
    }

    @Test
    void perGradeDisableAndTargetOverride() {
        TradeUpConfig config = parse("{\"grades\": {\"2\": {\"enabled\": false}, \"3\": {\"target\": 5}}}");
        assertNull(config.plan(List.of(input("b", 2))));
        TradeUpConfig.TradeUpPlan plan = config.plan(List.of(input("b", 3)));
        assertNotNull(plan);
        assertEquals(5, plan.targetGrade());
    }

    @Test
    void targetBelowSourceIsRejected() {
        TradeUpConfig config = parse("{\"grades\": {\"3\": {\"target\": 2}}}");
        assertNull(config.plan(List.of(input("b", 3))));
    }

    @Test
    void malformedSectionsKeepDefaultsAndReportIssues() {
        List<String> issues = new ArrayList<>();
        TradeUpConfig config = TradeUpConfig.parse(
                JsonParser.parseString("{\"count\": 7, \"grades\": {\"x\": {}, \"0\": {}, \"2\": {\"target\": \"no\"}}}"),
                issues);
        assertEquals(TradeUpConfig.DEFAULT_COUNT, config.count());
        assertEquals(4, issues.size());
    }

    @Test
    void nonObjectJsonFallsBackToDefault() {
        List<String> issues = new ArrayList<>();
        assertEquals(TradeUpConfig.DEFAULT,
                TradeUpConfig.parse(JsonParser.parseString("[]"), issues));
    }

    @Test
    void emptyInputsAreRejected() {
        assertNull(TradeUpConfig.DEFAULT.plan(List.of()));
    }
}
