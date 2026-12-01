package com.reclizer.csgobox.v1_21_1.event;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * v2.1.1 RP-05: fired on the NeoForge event bus when the pity (保底) system
 * becomes due and forces the next roll — the discrete "guarantee fired"
 * moments: a single open whose streak reached the policy (or whose first_open
 * fired) and a bulk open's first_open force. Mid-batch streak-forced picks are
 * arithmetic bookkeeping, not discrete triggers, and do not fire this event.
 * Read-only — the guarantee is part of the open contract; cancelling would
 * break it (use BoxOpeningEvent to veto the whole open instead).
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code NeoForgeEvents.onEvent('com.reclizer.csgobox.v1_21_1.event.PityTriggerEvent', ...)}
 * — fields {@code entity}, {@code getBoxId()}, {@code getTargetGrade()},
 * {@code isFirstOpen()}.</p>
 */
public class PityTriggerEvent extends PlayerEvent {

    private final ResourceLocation boxId;
    private final int targetGrade;
    private final boolean firstOpen;

    public PityTriggerEvent(Player player, ResourceLocation boxId, int targetGrade, boolean firstOpen) {
        super(player);
        this.boxId = boxId;
        this.targetGrade = targetGrade;
        this.firstOpen = firstOpen;
    }

    /** The registry id of the box definition whose pity fired. */
    public ResourceLocation getBoxId() {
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
