package com.reclizer.csgobox.forge_1_20_1.event;

import com.reclizer.csgobox.forge_1_20_1.box.BoxDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * v2.1.1 RP-04: fired on the Forge event bus ({@link #BUS}) once per box
 * definition that declares a {@code chest_rate}, when a player right-clicks a
 * still-unlooted randomizable container (dungeon / village / etc. chest,
 * barrel, dispenser, ...) — BEFORE the RNG roll and BEFORE the box is
 * spawned. Listeners can cancel ({@code setCanceled(true)}) or adjust the
 * effective rate ({@link #setDropRate(float)}, clamped 0-1, 0 = no roll).
 *
 * <p>The roll reuses the entity-drop RNG discipline (CSPRNG-seeded static
 * {@code Random}, server-side only); the global {@code DropRateEvent}
 * multiplier applies on top of the configured {@code chest_rate} and can be
 * overridden per-box here. The grant is an {@link ItemEntity} spawned at the
 * container block, so the box lands where the loot would be.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {@code ForgeEvents.onEvent('com.reclizer.csgobox.forge_1_20_1.event.BoxChestEvent', ...)}
 * — fields {@code entity}, {@code getPos()}, {@code getDefinition()},
 * {@code getDropRate()} / {@code setDropRate(...)}.</p>
 */
public class BoxChestEvent extends Event {

    public static final IEventBus BUS = MinecraftForge.EVENT_BUS;

    private final Player player;
    private final BlockPos pos;
    private final BoxDefinition definition;
    private float dropRate;

    public BoxChestEvent(Player player, BlockPos pos, BoxDefinition definition, float dropRate) {
        this.player = player;
        this.pos = pos;
        this.definition = definition;
        this.dropRate = Math.min(Math.max(dropRate, 0.0F), 1.0F);
    }

    /** The player who opened the container (mirrors Forge player-event conventions). */
    public Player getEntity() {
        return player;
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

    @Override
    public boolean isCancelable() {
        return true;
    }
}
