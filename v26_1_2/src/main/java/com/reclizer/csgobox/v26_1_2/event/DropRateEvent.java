package com.reclizer.csgobox.v26_1_2.event;

import net.neoforged.bus.api.Event;

/**
 * v2.1.1 RP-05: fired on the NeoForge event bus once per mob-death drop
 * evaluation (before per-box iteration in the entity-drop pipeline). The
 * initial rate is the configured global drop multiplier
 * ({@code globalDropRatePercent / 100}); listeners set a new one — e.g.
 * {@code setRate(2.0)} for a weekend double-drop. The value multiplies every
 * matching box's effective rate (final per-box rates are still clamped to
 * [0, 1] exactly as before, and per-box {@code BoxEntityDropEvent} keeps its
 * own override slot on top).
 *
 * <p>Not cancellable: {@code setRate(0)} disables every box drop for the
 * evaluation, which is the same effect.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code NeoForgeEvents.onEvent('com.reclizer.csgobox.v26_1_2.event.DropRateEvent', ...)}
 * — {@code event.getRate()} / {@code event.setRate(...)}.</p>
 */
public class DropRateEvent extends Event {

    private float rate;

    public DropRateEvent(float rate) {
        this.rate = Math.max(rate, 0.0F);
    }

    /** Global drop multiplier applied to every box's effective rate (≥ 0). */
    public float getRate() {
        return rate;
    }

    /** Sets the global multiplier (negative values clamp to 0). */
    public void setRate(float rate) {
        this.rate = Math.max(rate, 0.0F);
    }
}
