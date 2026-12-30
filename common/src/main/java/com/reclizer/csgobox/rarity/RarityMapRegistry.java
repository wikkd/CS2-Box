package com.reclizer.csgobox.rarity;

import java.util.List;

/**
 * Cross-platform holder for the active {@code config/csbox/rarity_map.json}.
 * Every platform's {@code BoxJsonLoader} publishes the parsed map here after
 * each {@code loadAll()} / {@code reloadPreserving()}; platform stamping
 * helpers resolve target ids through {@link #resolve(String, String)}.
 * Defaults to {@link RarityMap#EMPTY}, so semantic-only stamping works even
 * before any config was loaded (and on clients).
 */
public final class RarityMapRegistry {

    private static volatile RarityMap current = RarityMap.EMPTY;
    private static volatile List<RarityMapParser.Diagnostic> lastDiagnostics = List.of();

    private RarityMapRegistry() {
    }

    public static void set(RarityMap map) {
        current = map != null ? map : RarityMap.EMPTY;
    }

    public static void setDiagnostics(List<RarityMapParser.Diagnostic> diagnostics) {
        lastDiagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    public static RarityMap get() {
        return current;
    }

    public static List<RarityMapParser.Diagnostic> lastDiagnostics() {
        return lastDiagnostics;
    }

    /** Target rarity id for the semantic key, or null when unmapped. */
    public static String resolve(String target, String semanticKey) {
        return current.resolve(target, semanticKey);
    }

    /** Semantic key for a legacy grade (1..5), never null. */
    public static String semanticForGrade(int grade) {
        return RarityProtocol.semanticForGrade(grade);
    }

    /** Target rarity id for a legacy grade, or null when unmapped. */
    public static String resolveForGrade(String target, int grade) {
        return current.resolveGrade(target, grade);
    }
}
