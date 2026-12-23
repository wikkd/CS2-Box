package com.reclizer.csgobox.v1_21_1.item;

/** Fake ItemCsgoBox.getBoxId(ItemStack): reads the fake stack's boxId field. */
public class ItemCsgoBox {
    public static Object getBoxId(Object stack) {
        if (stack instanceof selftest.ItemStack s) {
            return s.boxId;
        }
        if (stack instanceof selftest.FakeLegacyItemStack s) {
            return s.boxId;
        }
        return null;
    }
}
