package com.reclizer.csgobox.mcshared.terminal;

import java.util.List;

/**
 * Era-neutral view of a box definition, as the terminal session logic needs
 * it (2026-11-29 terminal-logic sink). Implemented by every platform's
 * {@code BoxDefinition} — the record accessors already carry these exact
 * signatures on all eight platforms, so implementing the interface is a
 * one-line change with no new code. The box id string is passed alongside
 * the view (not part of it) because the id type name differs per era
 * (Identifier on 26.x, ResourceLocation elsewhere).
 */
public interface TerminalBoxView {

    /** Terminal stock limit (0 = unlimited). */
    int stock();

    /** Grades/tiers, highest first; covariant so the platform record's
     *  {@code List<GradeGroup>} conforms without a copy. */
    List<? extends TerminalGradeView> grades();

    /** Configured negotiation rounds (clamped to the model's range). */
    int effectiveRounds();

    /** Configured negotiation timeout in ms. */
    long effectiveTimeoutMs();

    /** Terminal price after the configured discount. */
    int discountedPrice(int basePrice);

    /** Negotiation price-bias applied to a sampled price. */
    float biasedPrice(float basePrice);
}
