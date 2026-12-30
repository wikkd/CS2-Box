package com.reclizer.csgobox.rarity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Disk loader for {@code config/csbox/rarity_map.json}. Called by the common
 * {@code BoxJsonCore} on every {@code loadAll} / {@code reloadPreserving}, so
 * every platform picks up edits on {@code /csbox reload} and the file watcher
 * with no per-platform plumbing.
 *
 * <p>Writes the empty default ({@link RarityMap#DEFAULT_JSON}) when the file
 * is missing so server owners can discover the format. A corrupt file is
 * rejected as a whole (diagnostics returned, existing published map kept by
 * the caller) — never a half-applied translation.</p>
 */
public final class RarityConfig {

    private RarityConfig() {
    }

    /** Result of one load attempt: parsed map (null on parse error) + diagnostics. */
    public record LoadResult(RarityMap map, List<RarityMapParser.Diagnostic> diagnostics) {
        public LoadResult {
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        }
    }

    /**
     * Loads {@code boxesDir/rarity_map.json}, creating the empty default file
     * first when absent. Never throws: I/O errors become error diagnostics.
     */
    public static LoadResult load(Path boxesDir) {
        List<RarityMapParser.Diagnostic> diagnostics = new ArrayList<>();
        Path file = boxesDir.resolve(RarityMap.FILE_NAME);
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(boxesDir);
                Files.writeString(file, RarityMap.DEFAULT_JSON, StandardCharsets.UTF_8);
            }
            String text = Files.readString(file, StandardCharsets.UTF_8);
            RarityMap map = RarityMapParser.parse(text, RarityMap.FILE_NAME, diagnostics);
            return new LoadResult(map, diagnostics);
        } catch (IOException e) {
            diagnostics.add(RarityMapParser.Diagnostic.error(
                    RarityMap.FILE_NAME, "cannot read file: " + e.getMessage()));
            return new LoadResult(null, diagnostics);
        }
    }
}
