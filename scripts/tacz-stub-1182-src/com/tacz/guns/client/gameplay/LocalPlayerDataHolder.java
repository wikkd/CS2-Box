package com.tacz.guns.client.gameplay;

/**
 * COMPILE-ONLY API STUB (see com.tacz.guns.api.TimelessAPI for the rationale).
 * Only the field the first-person inspect flow polls; the real class carries
 * the full client gameplay state (its constructor takes the LocalPlayer).
 */
public class LocalPlayerDataHolder {
    /** True while TACZ's draw/put-away/bolt sequence owns the client state. */
    public volatile boolean clientStateLock;
}
