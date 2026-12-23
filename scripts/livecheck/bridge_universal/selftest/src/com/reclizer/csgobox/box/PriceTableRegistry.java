package com.reclizer.csgobox.box;

/** Fake common PriceTableRegistry: get()/quoteCaps(). */
public final class PriceTableRegistry {
    public static PriceTableFake get() { return new PriceTableFake(); }
    public static int[] quoteCaps() { return new int[]{-1, 5}; }
}
