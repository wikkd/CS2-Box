package com.reclizer.csgobox.fabric_1_21_1.event;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * v2.1.1 RP-05: fired on the mod event bus ({@link CsgoBus}) after the server
 * settles the rarity grade of one opening (single opens and every item of a
 * bulk open) — before the item is granted, after pity/fallback arbitration.
 * Read-only: the grade already decided the pool; to veto an open entirely use
 * BoxOpeningEvent (fires before consumption).
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code CsgoBus.register} style listeners / Fabric API event wrappers —
 * fields {@code entity}, {@code getBoxId()}, {@code getGrade()},
 * {@code isBulk()}. No KubeJS dependency at compile or runtime.</p>
 */
public class GradeRolledEvent extends PlayerEvent {

    private final ResourceLocation boxId;
    private final int grade;
    private final boolean bulk;

    public GradeRolledEvent(Player player, ResourceLocation boxId, int grade, boolean bulk) {
        super(player);
        this.boxId = boxId;
        this.grade = grade;
        this.bulk = bulk;
    }

    /** The registry id of the box definition that was rolled. */
    public ResourceLocation getBoxId() {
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
