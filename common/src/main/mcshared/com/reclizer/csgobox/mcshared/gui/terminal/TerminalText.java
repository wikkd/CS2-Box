package com.reclizer.csgobox.mcshared.gui.terminal;

import net.minecraft.locale.Language;

import java.util.HashMap;
import java.util.Map;

/**
 * Cached no-arg translation lookup for the mcshared terminal regions.
 *
 * <p>The terminal screen renders ~20 fixed translation keys per frame through
 * {@link TerminalGfx#text(String, Object...)} ({@code Component.translatable}
 * + {@code getString()}). Caching them removes repeated language-map lookups
 * and component allocations without changing the era text factory.
 *
 * <p>Invalidation uses the {@link Language#getInstance()} singleton as a
 * sentinel: switching language or reloading resource packs injects a new
 * {@code Language}, which clears the cache on the next lookup. Only the
 * client render thread calls this class, so no synchronization is needed.
 *
 * <p>Parameterized translations are intentionally not cached here — their
 * arguments (prices, round numbers, player names) vary per frame.
 *
 * era: decoupled
 */
public final class TerminalText {

    private static final int MAX_ENTRIES = 256;
    private static final Map<String, String> CACHE = new HashMap<>();
    private static Object languageSentinel = Language.getInstance();

    private TerminalText() {
    }

    /** Era-neutral no-arg translation, cached until the language instance changes. */
    public static String get(TerminalGfx gg, String key) {
        Object current = Language.getInstance();
        if (current != languageSentinel) {
            languageSentinel = current;
            CACHE.clear();
        }
        String cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String value = gg.text(key);
        if (CACHE.size() >= MAX_ENTRIES) {
            CACHE.clear();
        }
        CACHE.put(key, value);
        return value;
    }
}
