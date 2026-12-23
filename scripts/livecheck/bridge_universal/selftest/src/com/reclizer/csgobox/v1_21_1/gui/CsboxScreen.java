package com.reclizer.csgobox.v1_21_1.gui;

import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Fake csgobox CsboxScreen carrying the same private field names as the real screen. */
public class CsboxScreen extends Screen {
    private long syncRequestId = 4242L;
    private Optional<Object> expectedBoxId = Optional.of("csgobox:lc_plain");
    private boolean openClicked = true;
    private boolean boxEmpty = false;
    private Object hint = null;
    private int hintTicks = 0;
    private int page = 1;
    private int boxKeyCount = 1;
    private int pityRemaining = -1;
    private List<Object> itemsList = new ArrayList<>();
    private List<Integer> gradeList = new ArrayList<>();

    public CsboxScreen() {
        itemsList.add(selftest.ItemStack.box("csgobox:lc_plain", 2));
        gradeList.add(4);
        itemsList.add(selftest.ItemStack.of("minecraft:apple", "Apple", 3));
        gradeList.add(1);
    }

    public int renderableCount() { return 2; }
    public int pageCount() { return 1; }

    @Override public Object getTitle() { return "Csbox Screen"; }
}
