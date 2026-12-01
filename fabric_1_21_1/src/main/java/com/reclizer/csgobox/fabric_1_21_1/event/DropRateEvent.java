package com.reclizer.csgobox.fabric_1_21_1.event;

/**
 * v2.1.1 RP-05: fired on the mod event bus ({@link CsgoBus}) once per
 * mob-death drop evaluation (before per-box iteration in the entity-drop
 * pipeline). The initial rate is the configured global drop multiplier
 * ({@code globalDropRatePercent / 100}); listeners set a new one — e.g.
 * {@code setRate(2.0)} for a weekend double-drop. The value multiplies every
 * matching box's effective rate (final per-box rates are still clamped to
 * [0, 1] exactly as before, and per-box BoxEntityDropEvent keeps its own
 * override slot on top).
 *
 * <p>Not cancellable: {@code setRate(0)} disables every box drop for the
 * evaluation, which is the same effect.</p>
 */
public class DropRateEvent {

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
