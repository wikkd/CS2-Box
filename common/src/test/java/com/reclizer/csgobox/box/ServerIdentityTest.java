package com.reclizer.csgobox.box;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link ServerIdentity} — which keys the running save /
 * server answers to when {@code scope} rules and scoped prices are resolved.
 */
final class ServerIdentityTest {

    private final ScopeRule onlySkyblock = ScopeRule.only(List.of("skyblock-1"));
    private final ScopeRule exceptTest = ScopeRule.except(List.of("test-server"));

    @AfterEach
    void reset() {
        ServerIdentity.unbind();
        ServerIdentity.setExplicitId(null);
    }

    @Test
    @DisplayName("with no server running nothing is bound and every rule applies")
    void unbound() {
        assertFalse(ServerIdentity.isBound());
        assertTrue(ServerIdentity.keys().isEmpty());
        assertNull(ServerIdentity.canonicalKey());
        assertNull(ServerIdentity.explicitId());
        // Scope filtering only ever narrows: no server = no filtering.
        assertTrue(ServerIdentity.applies(onlySkyblock));
        assertTrue(ServerIdentity.applies(exceptTest));
        assertTrue(ServerIdentity.applies(null));
    }

    @Test
    @DisplayName("binding publishes the auto keys; the first is the canonical one")
    void bindAutoKeys() {
        ServerIdentity.bind(List.of("world", "我的存档"));
        assertTrue(ServerIdentity.isBound());
        assertEquals(Set.of("world", "我的存档"), ServerIdentity.keys());
        assertEquals("world", ServerIdentity.canonicalKey());
    }

    @Test
    @DisplayName("the explicit _server.json id leads the key set and is the canonical key")
    void explicitIdLeads() {
        ServerIdentity.bind(List.of("world"));
        ServerIdentity.setExplicitId("  skyblock-1  ");
        assertEquals("skyblock-1", ServerIdentity.explicitId());
        assertEquals(List.of("skyblock-1", "world"), List.copyOf(ServerIdentity.keys()));
        assertEquals("skyblock-1", ServerIdentity.canonicalKey());
    }

    @Test
    @DisplayName("a blank explicit id counts as none")
    void blankExplicitId() {
        ServerIdentity.setExplicitId("   ");
        assertNull(ServerIdentity.explicitId());
        ServerIdentity.bind(List.of("world"));
        assertEquals(Set.of("world"), ServerIdentity.keys());
        assertEquals("world", ServerIdentity.canonicalKey());
    }

    @Test
    @DisplayName("a server with no derivable key still counts as bound")
    void boundWithoutKeys() {
        ServerIdentity.bind(List.of());
        assertTrue(ServerIdentity.isBound());
        assertNull(ServerIdentity.canonicalKey());
        assertFalse(ServerIdentity.applies(onlySkyblock), "whitelists never match");
        assertTrue(ServerIdentity.applies(exceptTest), "blacklists always match");
        ServerIdentity.bind(null);
        assertTrue(ServerIdentity.isBound());
    }

    @Test
    @DisplayName("applies: whitelist on a listed key, blacklist off a listed key")
    void applies() {
        ServerIdentity.bind(List.of("skyblock-1"));
        assertTrue(ServerIdentity.applies(onlySkyblock));
        assertTrue(ServerIdentity.applies(exceptTest));
        ServerIdentity.bind(List.of("test-server"));
        assertFalse(ServerIdentity.applies(onlySkyblock));
        assertFalse(ServerIdentity.applies(exceptTest));
        ServerIdentity.bind(List.of("other"));
        assertFalse(ServerIdentity.applies(onlySkyblock));
        assertTrue(ServerIdentity.applies(exceptTest));
    }

    @Test
    @DisplayName("unbind drops the auto keys but keeps the explicit id (a file property)")
    void unbindKeepsExplicitId() {
        ServerIdentity.bind(List.of("world"));
        ServerIdentity.setExplicitId("skyblock-1");
        ServerIdentity.unbind();
        assertFalse(ServerIdentity.isBound());
        assertTrue(ServerIdentity.keys().isEmpty());
        assertEquals("skyblock-1", ServerIdentity.explicitId());
        assertEquals("skyblock-1", ServerIdentity.canonicalKey());
        assertTrue(ServerIdentity.applies(onlySkyblock), "no server = no filtering");
    }

    @Test
    @DisplayName("parseId reads {\"id\": ...}; everything else is reported, never thrown")
    void parseId() {
        List<String> issues = new ArrayList<>();
        assertEquals("smp-a", ServerIdentity.parseId(JsonParser.parseString("{\"id\": \"  smp-a  \"}"), issues));
        assertTrue(issues.isEmpty(), issues.toString());

        String[][] cases = {
                {"{\"id\": \"   \"}", "is blank"},
                {"{\"id\": 5}", "must be a string"},
                {"{\"note\": \"no id at all\"}", "unknown field 'note'"},
                {"[\"a\"]", "root must be a JSON object"},
                {"\"a\"", "root must be a JSON object"},
                {"{\"id\": \"" + "k".repeat(ServerIdentity.MAX_ID_LENGTH + 1) + "\"}", "longer than"},
        };
        for (String[] c : cases) {
            List<String> found = new ArrayList<>();
            assertNull(ServerIdentity.parseId(JsonParser.parseString(c[0]), found), c[0]);
            assertTrue(found.stream().anyMatch(s -> s.contains(c[1])),
                    c[0] + ": " + found + " should mention \"" + c[1] + "\"");
            assertTrue(found.stream().allMatch(s -> s.startsWith(ServerIdentity.FILE_NAME)),
                    "every issue names the file: " + found);
        }

        // A stray field next to a good id is reported, and the id still counts.
        List<String> stray = new ArrayList<>();
        assertEquals("a", ServerIdentity.parseId(JsonParser.parseString("{\"id\": \"a\", \"extra\": 1}"), stray));
        assertEquals(List.of("_server.json unknown field 'extra' (only \"id\" is read)"), stray);
    }

    @Test
    @DisplayName("bound keys keep their order: the first one is the stable canonical key")
    void boundKeysKeepTheirOrder() {
        ServerIdentity.bind(java.util.Arrays.asList("world", "我的存档", "world", "  ", null));
        assertEquals(Set.of("world", "我的存档"), ServerIdentity.keys());
        assertEquals(List.of("world", "我的存档"), List.copyOf(ServerIdentity.keys()));
        assertEquals(List.of("world", "我的存档"), List.copyOf(ServerIdentity.autoKeys()));
        assertEquals("world", ServerIdentity.canonicalKey());
    }

    @Test
    @DisplayName("parseId: absent id and null roots are simply \"not configured\"")
    void parseIdAbsent() {
        List<String> issues = new ArrayList<>();
        assertNull(ServerIdentity.parseId(null, issues));
        assertNull(ServerIdentity.parseId(JsonParser.parseString("null"), issues));
        assertNull(ServerIdentity.parseId(JsonParser.parseString("{}"), issues));
        assertNull(ServerIdentity.parseId(JsonParser.parseString("{\"id\": null}"), issues));
        assertTrue(issues.isEmpty(), issues.toString());
    }
}
