package com.reclizer.csgobox.forge_26_1_2.event;

import com.reclizer.csgobox.forge_26_1_2.box.BoxDefinition;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;

/**
 * v2.1.1 RP-04: fired on the platform event bus ({{@link #BUS}}) once per box
 * definition that declares a {{@code fishing_rate}}, when a player reels in a
 * fishing rod — BEFORE the RNG roll and BEFORE the box joins the catch.
 * Listeners can cancel ({{@code setCanceled(true)}}) or adjust the effective
 * rate ({{@link #setDropRate(float)}}, clamped 0-1, 0 = no roll).
 *
 * <p>The roll reuses the entity-drop RNG discipline (CSPRNG-seeded static
 * Random, server-side only); the global DropRateEvent multiplier applies on
 * top of the configured {{@code fishing_rate}} and can be overridden per-box
 * here.</p>
 *
 * <p><b>KubeJS compatibility:</b> server scripts via
 * {{@code ForgeEvents.onEvent('com.reclizer.csgobox.forge_26_1_2.event.BoxFishedEvent', ...)}}
 * — fields {{@code getEntity()}}, {{@code getHook()}},
 * {{@code getDefinition()}}, {{@code getDropRate()}} /
 * {{@code setDropRate(...)}}.</p>
 */
public class BoxFishedEvent extends MutableEvent {

    public static final EventBus<BoxFishedEvent> BUS = EventBus.create(BoxFishedEvent.class);

    private final Player player;
    private final FishingHook hook;
    private final BoxDefinition definition;
    private float dropRate;
    private boolean canceled;

    public BoxFishedEvent(Player player, FishingHook hook, BoxDefinition definition, float dropRate) {
        this.player = player;
        this.hook = hook;
        this.definition = definition;
        this.dropRate = Math.min(Math.max(dropRate, 0.0F), 1.0F);
    }

    /** The player who reeled in. */
    public Player getEntity() {
        return player;
    }

    /** The fishing hook that was reeled in (read-only; its position is the catch spot). */
    public FishingHook getHook() {
        return hook;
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

    public boolean isCanceled() {
        return canceled;
    }

    public void setCanceled(boolean canceled) {
        this.canceled = canceled;
    }
}
