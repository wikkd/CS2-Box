package com.reclizer.csgobox.v1_21_1.gui;

import net.minecraft.client.gui.screens.Screen;

/** Fake csgobox TerminalScreen carrying the same private field names as the real screen. */
public class TerminalScreen extends Screen {
    private boolean stateReceived = true;
    private String terminalUid = "uid-abcdef";
    private boolean closeSynced = false;
    private long requestId = 777L;
    private long nowMs = 1000L;
    private int offerEntryCount = 2;
    private float pendingBuyWear = 0.25F;
    private final TerminalModelFake model = new TerminalModelFake();
    private final TerminalActionBarFake actionBar = new TerminalActionBarFake();
    private final TerminalConfirmFake confirmDialog = new TerminalConfirmFake();
    private final Object terminalStack = selftest.ItemStack.box("csgobox:lc_terminal", 1);

    @Override public Object getTitle() { return "Terminal Screen"; }
}
