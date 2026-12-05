package com.reclizer.csgobox.box;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code "scope"} member as the schema validator sees it: a known
 * top-level field, clean when well-formed, reported on its own field when not.
 */
final class BoxJsonSchemaValidatorScopeTest {

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static List<BoxJsonSchemaValidator.SchemaIssue> validate(String json) {
        return BoxJsonSchemaValidator.validate(parse(json));
    }

    @Test
    @DisplayName("a well-formed scope — or a null one — raises no issue")
    void wellFormedScopeIsClean() {
        assertTrue(validate("{\"name\": \"x\", \"scope\": {\"only\": [\"skyblock-1\"]}}").isEmpty());
        assertTrue(validate("{\"scope\": {\"except\": [\"test-server\", \"other\"]}}").isEmpty());
        assertTrue(validate("{\"scope\": null}").isEmpty());
    }

    @Test
    @DisplayName("scope is a known top-level field (no unknown-field noise)")
    void scopeIsAKnownTopLevelField() {
        List<BoxJsonSchemaValidator.SchemaIssue> issues = validate("{\"scope\": {\"only\": [\"a\"]}}");
        assertTrue(issues.isEmpty(), issues.toString());
    }

    @Test
    @DisplayName("a malformed scope is reported once, on the scope field")
    void malformedScopeIsReportedOnItsField() {
        String[] malformed = {
                "{\"scope\": {\"only\": [\"a\"], \"except\": [\"b\"]}}",
                "{\"scope\": {}}",
                "{\"scope\": {\"only\": []}}",
                "{\"scope\": {\"only\": [\"a\", \"\"]}}",
                "{\"scope\": {\"only\": \"a\"}}",
                "{\"scope\": {\"only\": [\"a\"], \"typo\": 1}}",
                "{\"scope\": [\"a\"]}",
                "{\"scope\": \"everywhere\"}",
                "{\"scope\": 5}",
        };
        for (String json : malformed) {
            List<BoxJsonSchemaValidator.SchemaIssue> issues = validate(json);
            assertEquals(1, issues.size(), json + " -> " + issues);
            assertEquals("scope", issues.get(0).field(), json + " -> " + issues.get(0));
            assertFalse(issues.get(0).reason().isBlank(), json);
        }
    }
}
