package com.reclizer.csgobox.forge_26_1_2.event;

import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;

/**
 * v2.1.1 RP-05: fired on the platform event bus ({@link #BUS}) when a Trade
 * Up craft (RP-01) is about to match — server side only, before any roll.
 * Listeners can cancel the craft ({@code setCanceled(true)}), e.g. gating
 * trade-ups behind a permission or an event window.
 *
 * <p>The crafting recipe has no player context (vanilla passes none to
 * {@code matches}), so this event carries the stamped identities only.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code ForgeEvents.onEvent('com.reclizer.csgobox.forge_26_1_2.event.TradeUpAttemptEvent', ...)}
 * — {@code event.setCanceled(true)}, {@code getBoxId()},
 * {@code getSourceGrade()}, {@code getTargetGrade()}, {@code getInputCount()}.</p>
 */
public class TradeUpAttemptEvent extends MutableEvent {

    public static final EventBus<TradeUpAttemptEvent> BUS = EventBus.create(TradeUpAttemptEvent.class);

    private final String boxId;
    private final int sourceGrade;
    private final int targetGrade;
    private final int inputCount;
    private boolean canceled;

    public TradeUpAttemptEvent(String boxId, int sourceGrade, int targetGrade, int inputCount) {
        this.boxId = boxId;
        this.sourceGrade = sourceGrade;
        this.targetGrade = targetGrade;
        this.inputCount = inputCount;
    }

    /** The registry id (string form) of the box the inputs came from. */
    public String getBoxId() {
        return boxId;
    }

    /** The shared grade of every input stack. */
    public int getSourceGrade() {
        return sourceGrade;
    }

    /** The grade the craft would roll into. */
    public int getTargetGrade() {
        return targetGrade;
    }

    /** The configured input count for this craft (5 or 9). */
    public int getInputCount() {
        return inputCount;
    }

    public boolean isCanceled() {
        return canceled;
    }

    public void setCanceled(boolean canceled) {
        this.canceled = canceled;
    }
}
