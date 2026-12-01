package com.reclizer.csgobox.forge_26_1_2.event;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;

/**
 * v2.1.1 RP-05: fired on the platform event bus ({@link #BUS}) when the pity
 * (保底) system becomes due and forces the next roll — the discrete
 * "guarantee fired" moments: a single open whose streak reached the policy
 * (or whose first_open fired) and a bulk open's first_open force. Mid-batch
 * streak-forced picks are arithmetic bookkeeping, not discrete triggers, and
 * do not fire this event. Read-only — the guarantee is part of the open
 * contract; cancelling would break it (use BoxOpeningEvent to veto the whole
 * open instead).
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code ForgeEvents.onEvent('com.reclizer.csgobox.forge_26_1_2.event.PityTriggerEvent', ...)}
 * — fields {@code entity}, {@code getBoxId()}, {@code getTargetGrade()},
 * {@code isFirstOpen()}.</p>
 */
public class PityTriggerEvent extends MutableEvent implements PlayerEvent {

    public static final EventBus<PityTriggerEvent> BUS = EventBus.create(PityTriggerEvent.class);

    private final Player player;
    private final Identifier boxId;
    private final int targetGrade;
    private final boolean firstOpen;

    public PityTriggerEvent(Player player, Identifier boxId, int targetGrade, boolean firstOpen) {
        this.player = player;
        this.boxId = boxId;
        this.targetGrade = targetGrade;
        this.firstOpen = firstOpen;
    }

    @Override
    public Player getEntity() {
        return player;
    }

    /** The registry id of the box definition whose pity fired. */
    public Identifier getBoxId() {
        return boxId;
    }

    /** The grade the pity policy forces toward (policy target, 1-based). */
    public int getTargetGrade() {
        return targetGrade;
    }

    /** Whether this trigger was the first_open guarantee rather than a streak. */
    public boolean isFirstOpen() {
        return firstOpen;
    }
}
