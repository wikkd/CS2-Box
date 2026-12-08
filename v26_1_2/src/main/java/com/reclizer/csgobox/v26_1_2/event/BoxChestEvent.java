package com.reclizer.csgobox.v26_1_2.event;

import com.reclizer.csgobox.v26_1_2.box.BoxDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * v2.1.1 RP-04: fired on the NeoForge event bus once per box definition that
 * declares a {@code chest_rate}, when a player right-clicks a still-unlooted
 * {@link net.minecraft.world.RandomizableContainer} (dungeon / village / etc.
 * chest, barrel, dispenser, ...) — BEFORE the RNG roll and BEFORE the box is
 * spawned. Listeners can cancel ({@code setCanceled(true)}) or adjust the
 * effective rate ({@link #setDropRate(float)}, clamped 0-1, 0 = no roll).
 *
 * <p>The roll reuses the entity-drop RNG discipline (CSPRNG-seeded static
 * {@code Random}, server-side only); the global {@code DropRateEvent}
 * multiplier applies on top of the configured {@code chest_rate} and can be
 * overridden per-box here. The grant is an {@link net.minecraft.world.entity.item.ItemEntity}
 * spawned at the container block, so the box lands where the loot would be.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code NeoForgeEvents.onEvent('com.reclizer.csgobox.v26_1_2.event.BoxChestEvent', ...)}
 * — fields {@code entity}, {@code getPos()}, {@code getDefinition()},
 * {@code getDropRate()} / {@code setDropRate(...)}.</p>
 */
public class BoxChestEvent extends PlayerEvent implements ICancellableEvent {

    private final BlockPos pos;
    private final BoxDefinition definition;
    private float dropRate;

    public BoxChestEvent(Player player, BlockPos pos, BoxDefinition definition, float dropRate) {
        super(player);
        this.pos = pos;
        this.definition = definition;
        this.dropRate = Math.min(Math.max(dropRate, 0.0F), 1.0F);
    }

    /** The container block that was opened (read-only; the box spawns here). */
    public BlockPos getPos() {
        return pos;
    }

    /** The box definition about to be rolled (read-only). */
    public BoxDefinition getDefinition() {
        return definition;
    }

    /** Effective chance after the global multiplier, clamped to [0, 1]. */
    public float getDropRate() {
        return dropRate;
    }

    /** Overrides the effective chance (clamped to [0, 1]; 0 suppresses the roll). */
    public void setDropRate(float dropRate) {
        this.dropRate = Math.min(Math.max(dropRate, 0.0F), 1.0F);
    }
}
