package com.reclizer.csgobox.v1_21_1.gui;

public class TerminalConfirmFake {
    private ConfirmStateFake state = ConfirmStateFake.OPEN;
    private Object itemStack = selftest.ItemStack.box("csgobox:lc_terminal", 1);
    private int price = 220;
    private int basePrice = 200;
    private float wearVal = 0.25f;
    private int confirmX = 1, confirmY = 2, confirmW = 3, confirmH = 4;
    private int cancelX = 5, cancelY = 6, cancelW = 7, cancelH = 8;

    public boolean isOpen() { return state != ConfirmStateFake.CLOSED; }
    public boolean isWaiting() { return state == ConfirmStateFake.WAITING; }
}
