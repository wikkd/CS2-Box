package com.reclizer.csgobox.box;

public class PriceRangeFake {
    private final int min, max;
    private final boolean unpriced;
    private final String display;

    public PriceRangeFake(int min, int max, boolean unpriced, String display) {
        this.min = min; this.max = max; this.unpriced = unpriced; this.display = display;
    }

    public int min() { return min; }
    public int max() { return max; }
    public boolean isUnpriced() { return unpriced; }
    public String toDisplayString() { return display; }
}
