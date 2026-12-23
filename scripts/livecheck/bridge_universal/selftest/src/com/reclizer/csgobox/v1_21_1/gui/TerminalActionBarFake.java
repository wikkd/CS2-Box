package com.reclizer.csgobox.v1_21_1.gui;

public class TerminalActionBarFake {
    private int acceptX = 10, acceptY = 20, acceptW = 30, acceptH = 40;
    private int rejectX = 50, rejectY = 60, rejectW = 70, rejectH = 80;
    private int capX = 90, capY = 100, capW = 110, capH = 120;
    private int infoX = 130, infoY = 140;
    private PillFake pressPill = PillFake.NONE;
    private boolean capOpen = false;
    private long pressStartMs = 111L;
    private String lastCounterText = "counter";
    private long counterFlipAtMs = 222L;

    public boolean isOpen() { return false; }
}
