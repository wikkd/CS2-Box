package com.reclizer.csgobox.box.text;

import java.util.List;
import java.util.Set;

/**
 * Process-wide store for the compiled examine-text namespace
 * ({@code config/csbox/text/*.json}), mirroring {@code TradeUpRegistry}:
 * a pure static holder — server side it is replaced by
 * {@code BoxJsonCore.loadTextBlocks}, client side by the
 * {@code PacketSyncTextBlocks} handler. Holds only pure-Java records, so a
 * single copy serves every platform; the platform layer extracts plain
 * ids/tags/boxId/grade from its ItemStacks and renders the lines out.
 */
public final class TextBlocksRegistry {

    private static volatile TextBlocksCore.Merged current = TextBlocksCore.Merged.empty();

    /** Replaces the whole registry (null-safe). */
    public static void set(TextBlocksCore.Merged merged) {
        current = merged == null ? TextBlocksCore.Merged.empty() : merged;
    }

    /** Current merged snapshot (never null). */
    public static TextBlocksCore.Merged get() {
        return current;
    }

    /**
     * Every compiled line whose block matches the target, in cascade order.
     * See {@link TextBlocksCore#resolve} for the parameter contract.
     */
    public static List<TextLine> resolve(String itemId, Set<String> itemTags,
                                         String boxId, Integer grade) {
        return TextBlocksCore.resolve(current.blocks(), itemId, itemTags, boxId, grade);
    }

    private TextBlocksRegistry() {
    }
}
