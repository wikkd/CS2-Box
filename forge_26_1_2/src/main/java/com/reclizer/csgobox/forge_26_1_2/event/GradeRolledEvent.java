package com.reclizer.csgobox.forge_26_1_2.event;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;

/**
 * v2.1.1 RP-05: fired on the platform event bus ({@link #BUS}) after the
 * server settles the rarity grade of one opening (single opens and every
 * item of a bulk open) — before the item is granted, after pity/fallback
 * arbitration. Read-only: the grade already decided the pool; to veto an
 * open entirely use BoxOpeningEvent (fires before consumption).
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code ForgeEvents.onEvent('com.reclizer.csgobox.forge_26_1_2.event.GradeRolledEvent', ...)}
 * — fields {@code entity}, {@code getBoxId()}, {@code getGrade()},
 * {@code isBulk()}. No KubeJS dependency at compile or runtime.</p>
 */
public class GradeRolledEvent extends MutableEvent implements PlayerEvent {

    public static final EventBus<GradeRolledEvent> BUS = EventBus.create(GradeRolledEvent.class);

    private final Player player;
    private final Identifier boxId;
    private final int grade;
    private final boolean bulk;

    public GradeRolledEvent(Player player, Identifier boxId, int grade, boolean bulk) {
        this.player = player;
        this.boxId = boxId;
        this.grade = grade;
        this.bulk = bulk;
    }

    @Override
    public Player getEntity() {
        return player;
    }

    /** The registry id of the box definition that was rolled. */
    public Identifier getBoxId() {
        return boxId;
    }

    /** The settled rarity grade (1..tier count; positional tiers included). */
    public int getGrade() {
        return grade;
    }

    /** Whether this roll was one item of a bulk (batch) open. */
    public boolean isBulk() {
        return bulk;
    }
}
