package com.reclizer.csgobox.box;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link ScopeRule} — the {@code "scope"} field that limits a
 * box (or a price-table entry) to certain saves / servers.
 */
final class ScopeRuleTest {

    private static ScopeRule.Parsed parse(String json) {
        return ScopeRule.parse(json == null ? null : JsonParser.parseString(json));
    }

    @Test
    @DisplayName("absent and JSON null mean \"no scope\": no rule, no error")
    void absentIsNull() {
        assertNull(ScopeRule.parse(null).rule());
        assertNull(ScopeRule.parse(null).error());
        assertFalse(ScopeRule.parse(null).present());

        ScopeRule.Parsed jsonNull = parse("null");
        assertNull(jsonNull.rule());
        assertNull(jsonNull.error());
        assertFalse(jsonNull.present());
        assertEquals(ScopeRule.Parsed.ABSENT, jsonNull);
    }

    @Test
    @DisplayName("whitelist: takes effect on a listed key only")
    void onlyMatchesListedKeys() {
        ScopeRule.Parsed parsed = parse("{\"only\": [\"skyblock-1\", \"smp-a\"]}");
        assertNull(parsed.error());
        assertTrue(parsed.present());
        ScopeRule rule = parsed.rule();
        assertNotNull(rule);
        assertEquals(ScopeRule.Mode.ONLY, rule.mode());
        assertEquals(List.of("skyblock-1", "smp-a"), rule.keys());

        assertTrue(rule.matches(Set.of("skyblock-1")));
        assertTrue(rule.matches(Set.of("world", "smp-a")), "any one listed key is enough");
        assertFalse(rule.matches(Set.of("smp-b")));
        assertFalse(rule.matches(Set.of()), "a whitelist never matches an empty identity");
        assertFalse(rule.matches(null));
    }

    @Test
    @DisplayName("blacklist: takes effect everywhere except on a listed key")
    void exceptMatchesUnlistedKeys() {
        ScopeRule rule = parse("{\"except\": [\"test-server\"]}").rule();
        assertNotNull(rule);
        assertEquals(ScopeRule.Mode.EXCEPT, rule.mode());

        assertFalse(rule.matches(Set.of("test-server")));
        assertFalse(rule.matches(Set.of("world", "test-server")), "any one listed key excludes");
        assertTrue(rule.matches(Set.of("world")));
        assertTrue(rule.matches(Set.of()), "a blacklist matches an empty identity");
        assertTrue(rule.matches(null));
    }

    @Test
    @DisplayName("keys are trimmed and deduplicated; matching is case-sensitive and exact")
    void keysAreTrimmedDedupedAndExact() {
        ScopeRule rule = parse("{\"only\": [\"  skyblock-1 \", \"skyblock-1\"]}").rule();
        assertNotNull(rule);
        assertEquals(List.of("skyblock-1"), rule.keys());
        assertTrue(rule.matches(Set.of("skyblock-1")));
        assertFalse(rule.matches(Set.of("Skyblock-1")), "case-sensitive");
        assertFalse(rule.matches(Set.of("skyblock")), "no prefix / substring matching");
    }

    @Test
    @DisplayName("every malformed scope comes back as an error with no rule")
    void malformedScopes() {
        String[][] cases = {
                {"{\"only\": [\"a\"], \"except\": [\"b\"]}", "mutually exclusive"},
                {"{}", "needs"},
                {"{\"only\": []}", "lists no identity key"},
                {"{\"only\": [\"\"]}", "blank"},
                {"{\"only\": [\"a\", \"  \"]}", "blank"},
                {"{\"only\": [\"a\", 5]}", "must be an identity key string"},
                {"{\"only\": [null]}", "must be an identity key string"},
                {"{\"only\": [[\"a\"]]}", "must be an identity key string"},
                {"{\"only\": \"a\"}", "must be an array"},
                {"{\"only\": [\"a\"], \"typo\": 1}", "unknown field 'typo'"},
                {"{\"scope\": [\"a\"]}", "unknown field"},
                {"[\"a\"]", "expected an object"},
                {"\"a\"", "expected an object"},
                {"5", "expected an object"},
                {"true", "expected an object"},
        };
        for (String[] c : cases) {
            ScopeRule.Parsed parsed = parse(c[0]);
            assertNull(parsed.rule(), c[0] + " must not yield a rule");
            assertNotNull(parsed.error(), c[0] + " must report an error");
            assertTrue(parsed.error().contains(c[1]),
                    c[0] + ": error \"" + parsed.error() + "\" should mention \"" + c[1] + "\"");
            assertTrue(parsed.present(), c[0] + " is still a written scope");
        }
    }

    @Test
    @DisplayName("too many keys / too long keys are rejected")
    void sizeLimits() {
        StringBuilder many = new StringBuilder("{\"only\": [");
        for (int i = 0; i <= ScopeRule.MAX_KEYS; i++) {
            many.append(i == 0 ? "" : ",").append("\"k").append(i).append("\"");
        }
        many.append("]}");
        ScopeRule.Parsed tooMany = parse(many.toString());
        assertNull(tooMany.rule());
        assertTrue(tooMany.error().contains("max " + ScopeRule.MAX_KEYS), tooMany.error());

        String longKey = "k".repeat(ScopeRule.MAX_KEY_LENGTH + 1);
        ScopeRule.Parsed tooLong = parse("{\"only\": [\"" + longKey + "\"]}");
        assertNull(tooLong.rule());
        assertTrue(tooLong.error().contains("longer than " + ScopeRule.MAX_KEY_LENGTH), tooLong.error());

        String maxKey = "k".repeat(ScopeRule.MAX_KEY_LENGTH);
        assertNotNull(parse("{\"only\": [\"" + maxKey + "\"]}").rule(), "the limit itself is fine");
    }

    @Test
    @DisplayName("toJson round-trips through parse")
    void toJsonRoundTrip() {
        ScopeRule only = ScopeRule.only(List.of("a", "b"));
        assertEquals("{\"only\":[\"a\",\"b\"]}", only.toJson().toString());
        ScopeRule.Parsed back = ScopeRule.parse(only.toJson());
        assertNull(back.error());
        assertEquals(ScopeRule.Mode.ONLY, back.rule().mode());
        assertEquals(List.of("a", "b"), back.rule().keys());

        ScopeRule except = ScopeRule.except(List.of("x"));
        assertEquals(ScopeRule.Mode.EXCEPT, ScopeRule.parse(except.toJson()).rule().mode());
        assertEquals("except [x]", except.toString());
        assertEquals("only [a, b]", only.toString());
    }

    @Test
    @DisplayName("isOnlyKey: a whitelist naming exactly that key")
    void isOnlyKey() {
        assertTrue(ScopeRule.only(List.of("srv")).isOnlyKey("srv"));
        assertFalse(ScopeRule.only(List.of("srv", "other")).isOnlyKey("srv"));
        assertFalse(ScopeRule.except(List.of("srv")).isOnlyKey("srv"));
        assertFalse(ScopeRule.only(List.of("srv")).isOnlyKey("other"));
    }
}
