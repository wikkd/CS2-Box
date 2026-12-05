package com.reclizer.csgobox.fabric_26_1_2.event;


/**
 * v2.1.1 RP-05: fired on the NeoForge event bus when a Trade Up craft
 * (RP-01) is about to match — server side only, before any roll. Listeners
 * can cancel the craft ({@code setCanceled(true)}), e.g. gating trade-ups
 * behind a permission or an event window.
 *
 * <p>The crafting recipe has no player context (vanilla passes none to
 * {@code matches}), so this event carries the stamped identities only. For
 * player-bound bookkeeping, pair it with the post-craft
 * {@code BoxOpenedEvent}-style flows or the vanilla
 * {@code ItemCraftedEvent}.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code NeoForgeEvents.onEvent('com.reclizer.csgobox.fabric_26_1_2.event.TradeUpAttemptEvent', ...)}
 * — {@code event.cancel()}, {@code getBoxId()}, {@code getSourceGrade()},
 * {@code getTargetGrade()}, {@code getInputCount()}.</p>
 */
public class TradeUpAttemptEvent implements Cancellable {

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

    @Override
    public boolean isCanceled() {
        return canceled;
    }

    @Override
    public void setCanceled(boolean canceled) {
        this.canceled = canceled;
    }
}
