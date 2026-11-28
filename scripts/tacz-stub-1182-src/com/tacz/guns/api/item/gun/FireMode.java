package com.tacz.guns.api.item.gun;

/**
 * COMPILE-ONLY API STUB (see com.tacz.guns.api.TimelessAPI for the rationale).
 * Only the constant names matter: TACZ stores the mode as the enum name in
 * the GunFireMode NBT string, and a freshly crafted gun gets
 * {@code fireModeSet.get(0)} (RawGunTableResult bytecode).
 */
public enum FireMode {
    AUTO,
    SEMI,
    BURST,
    UNKNOWN
}