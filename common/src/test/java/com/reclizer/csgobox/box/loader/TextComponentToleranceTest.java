package com.reclizer.csgobox.box.loader;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for the bare-text loader tolerance (v2.1.1). */
class TextComponentToleranceTest {

    private static JsonElement parse(String json) {
        return JsonParser.parseString(json);
    }

    private static String textOf(JsonElement element) {
        return element.getAsJsonObject().get("text").getAsString();
    }

    @Test
    void bareCustomNameStringIsWrapped() {
        JsonElement out = TextComponentTolerance.tolerantValue(
                "minecraft:custom_name", parse("\"组件之刃\""));
        assertEquals("组件之刃", textOf(out));
    }

    @Test
    void bareItemNameStringIsWrapped() {
        JsonElement out = TextComponentTolerance.tolerantValue(
                "minecraft:item_name", parse("\"Test Sword\""));
        assertEquals("Test Sword", textOf(out));
    }

    @Test
    void quotedStringLiteralDocumentPassesThrough() {
        JsonElement in = parse("\"\\\"组件之刃\\\"\"");
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:custom_name", in));
    }

    @Test
    void objectDocumentPassesThrough() {
        JsonElement in = parse("{\"text\":\"Example\",\"italic\":false}");
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:custom_name", in));
    }

    @Test
    void arrayOpeningValuePassesThroughUntouched() {
        JsonElement in = parse("[{\"text\":\"x\"}]");
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:custom_name", in));
    }

    @Test
    void loreBareMembersAreWrapped() {
        JsonElement out = TextComponentTolerance.tolerantValue(
                "minecraft:lore",
                parse("[\"第一行\", \"{\\\"text\\\":\\\"规范\\\"}\"]"));
        assertTrue(out.isJsonArray());
        assertEquals(2, out.getAsJsonArray().size());
        assertEquals("第一行", textOf(out.getAsJsonArray().get(0)));
        // Document-shaped members (object-opening strings) pass through verbatim.
        assertEquals("{\"text\":\"规范\"}", out.getAsJsonArray().get(1).getAsString());
    }

    @Test
    void loreAllDocumentShapedIsUnchanged() {
        JsonElement in = parse("[{\"text\":\"a\"}, \"\\\"b\\\"\"]");
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:lore", in));
    }

    @Test
    void nonTextComponentKeysAreUntouched() {
        JsonElement in = parse("\"damage\"");
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:damage", in));
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:enchantments", in));
    }

    @Test
    void namespaceIsStrippedWhenMatching() {
        JsonElement out = TextComponentTolerance.tolerantValue("custom_name", parse("\"裸串\""));
        assertEquals("裸串", textOf(out));
    }

    @Test
    void nonStringPrimitivesPassThrough() {
        JsonElement in = parse("42");
        assertSameElement(in, TextComponentTolerance.tolerantValue("minecraft:custom_name", in));
    }

    @Test
    void nullAndNonPrimitiveValuesPassThrough() {
        assertNull(TextComponentTolerance.tolerantValue("minecraft:custom_name", null));
        JsonElement obj = parse("{\"damage\":1}");
        assertSameElement(obj, TextComponentTolerance.tolerantValue("minecraft:custom_name", obj));
    }

    @Test
    void tolerantTextStringWrapsForNbtEra() {
        assertEquals("{\"text\":\"组件之刃\"}",
                TextComponentTolerance.tolerantTextString("组件之刃"));
        assertNull(TextComponentTolerance.tolerantTextString("{\"text\":\"x\"}"));
        assertNull(TextComponentTolerance.tolerantTextString("\"引号文档\""));
        assertNull(TextComponentTolerance.tolerantTextString("   "));
    }

    private static void assertSameElement(JsonElement expected, JsonElement actual) {
        // Element equality alone proves pass-through: a re-wrap always
        // produces {"text": <raw>}, which differs from any document input.
        assertEquals(expected, actual);
        assertFalse(actual == null);
    }
}
