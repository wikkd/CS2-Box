package com.reclizer.csgobox.v1_21_1.gui;

import net.minecraft.client.gui.screens.Screen;

/** Fake bulk overview screen: no-arg constructor, live counters as private fields. */
public class CsboxBulkOverviewScreen extends Screen {
    private int boxCount = 3;
    private int keyCount = 3;
    private int openableCount = 3;
    private long lastRecountTick = 12L;
    private String keyId = "csgobox:lc_key";
    private Object templateBox = selftest.ItemStack.box("csgobox:lc_bulk", 1);

    @Override public Object getTitle() { return "Bulk Overview"; }
}
