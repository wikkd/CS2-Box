package com.reclizer.csgobox.box;

import java.util.LinkedHashMap;
import java.util.Map;

public class PriceTableFake {
    public int size() { return 2; }
    public String hash() { return "hash-abc"; }
    public Map<String, Object> entries() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("minecraft:diamond", new PriceRangeFake(10, 20, false, "10-20"));
        m.put("minecraft:stone", new PriceRangeFake(-1, -1, true, "unpriced"));
        return m;
    }
}
