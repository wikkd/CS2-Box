package com.reclizer.csgobox.forge_1_18_2.event;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.Event;

/**
 * v2.1.1 RP-05: fired on the Forge event bus ({@link #BUS}) when a Trade Up
 * craft (RP-01) is about to match — server side only, before any roll.
 * Listeners can cancel the craft ({@code setCanceled(true)}), e.g. gating
 * trade-ups behind a permission or an event window.
 *
 * <p>The crafting recipe has no player context (vanilla passes none to
 * {@code matches}), so this event carries the stamped identities only.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code ForgeEvents.onEvent('com.reclizer.csgobox.forge_1_18_2.event.TradeUpAttemptEvent', ...)}
 * — {@code event.setCanceled(true)}, {@code getBoxId()},
 * {@code getSourceGrade()}, {@code getTargetGrade()}, {@code getInputCount()}.</p>
 */
public class TradeUpAttemptEvent extends Event {

    public static final IEventBus BUS = MinecraftForge.EVENT_BUS;

    private final String boxId;
    private final int sourceGrade;
    private final int targetGrade;
    private final int inputCount;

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
}
