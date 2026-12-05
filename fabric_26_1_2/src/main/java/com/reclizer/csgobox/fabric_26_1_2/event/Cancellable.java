package com.reclizer.csgobox.fabric_26_1_2.event;

/**
 * Fabric equivalent of NeoForge's {@code ICancellableEvent} — the mod's own
 * cancellable events implement this so listener code ports unchanged.
 */
public interface Cancellable {
    boolean isCanceled();

    void setCanceled(boolean canceled);
}
