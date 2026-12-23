package com.reclizer.csgobox.v1_21_1.gui;

import java.util.ArrayList;
import java.util.List;

public class TerminalModelFake {
    public FakeStatus status() { return FakeStatus.PENDING; }
    public int round() { return 2; }
    public int cap() { return -1; }
    public OfferFake pending() { return new OfferFake(); }
    public long countdownDeadlineMs() { return 123456L; }
    public long roundStartMs() { return 100L; }
    public long generation() { return 1L; }
    public List<Object> history() { return new ArrayList<>(); }
    public Object lastOfferEntry() { return null; }
}
