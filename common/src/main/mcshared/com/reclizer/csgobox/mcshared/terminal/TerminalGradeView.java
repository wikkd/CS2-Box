package com.reclizer.csgobox.mcshared.terminal;

import com.reclizer.csgobox.box.PriceRange;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Era-neutral view of one grade/tier, as the terminal sampling needs it
 * (2026-11-29 terminal-logic sink). Implemented by every platform's
 * {@code GradeGroup} — the record accessors already carry these exact
 * signatures on all eight platforms, so implementing the interface is a
 * one-line change with no new code.
 */
public interface TerminalGradeView {

    /** Tier id (custom grades) — also the TierStockManager key. */
    String id();

    /** Items in this tier (never null; may be empty). */
    List<ItemStack> items();

    /** Price-table range for the item at {@code index}, or null/unpriced. */
    PriceRange priceForIndex(int index);

    /** Intra-grade weight at {@code index} (default 1). */
    int itemWeightAt(int index);
}
