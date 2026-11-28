package com.reclizer.csgobox.forge_1_18_2.compat;

import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.api.client.animation.ObjectAnimationRunner;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.reclizer.csgobox.forge_1_18_2.gui.CsLookItemScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.util.Locale;

/**
 * TACZ (Timeless & Classics Guns: Zero, official 1.18.2 line 1.1.4) inspect
 * integration for {@link CsLookItemScreen}: the inspect toolbar button
 * injects the drawn gun into the player's main hand (client-side render
 * only), lets TACZ play its native first-person inspect, and the shared
 * {@code FirstPersonInspectHandler} session watches the animation and
 * reopens the look screen afterwards.
 *
 * <p>The state machine lives on the shared {@link GunDisplayInstance} on
 * this line (1.1.4 exposes no per-renderer machine to query), which is what
 * {@link #isAvailable} checks: a gun whose display carries an inspect
 * animation state machine can hand over to the native flow.
 *
 * <p>Optional dependency discipline: TACZ is compileOnly (the in-tree
 * signature stub jar; see forge_1_18_2/build.gradle). The facade loads this
 * class reflectively only after ModList.isLoaded("tacz") and catches
 * Throwable per call, so a missing/incompatible TACZ degrades to a silent
 * no-op. Compile-time signatures are javap-verified against the deployed
 * 1.1.4-hotfix2 jar.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class TaczInspectViewportImpl {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TACZ_MOD_ID = "tacz";
    /** Mirrors GunItemDataAccessor: TACZ gun identity lives in the stack's
     *  top-level tag on this line (no DataComponent system in 1.18.2). */
    private static final String TACZ_GUN_ID_TAG = "GunId";

    /** Earliest wall-clock millisecond at which a native inspect input can
     *  actually take effect. On this TACZ line (1.1.4) {@code draw()} only
     *  initializes the display's state machine and schedules the real
     *  {@code trigger("draw")} on the shared executor {@code put_away_time}
     *  seconds later (LocalPlayerDraw.doDraw -> drawFuture). Until that
     *  trigger runs, default_state_machine.lua keeps the machine in
     *  {@code main_track_states.start}, which accepts ONLY the draw input --
     *  an inspect trigger fired earlier is silently dropped (and the same
     *  happens again when TACZ's own InventoryEvent re-draws after the
     *  main-hand stack swap). 1.20.1's 1.1.8 triggers draw synchronously in
     *  tryInit, which is why the same handler logic works there. */
    private static volatile long inspectReadyAtMillis;


    private TaczInspectViewportImpl() {
    }

    /**
     * True when the first-person inspect can be offered for this stack: TACZ
     * is loaded, the stack is a TACZ gun and its display carries an
     * animation state machine.
     */
    public static boolean isAvailable(ItemStack stack) {
        if (!isTaczLoaded()) {
            return false;
        }
        try {
            boolean gun = !stack.isEmpty() && stack.getItem() instanceof IGun;
            boolean display = gun && TimelessAPI.getGunDisplay(stack).isPresent();
            boolean machine = display
                    && TimelessAPI.getGunDisplay(stack).get().getAnimationStateMachine() != null;
            LOGGER.info("[csgobox] tacz inspect availability: item={} gun={} display={} machine={} -> {}",
                    stack.getItem(), gun, display, machine, machine);
            return machine;
        } catch (Throwable t) {
            LOGGER.warn("TACZ inspect availability check failed, treating as unavailable", t);
            return false;
        }
    }

    /**
     * Start the REAL first-person TACZ inspect: inject the drawn gun into the
     * player's main hand (client-side render only) and trigger TACZ's native
     * draw. Caller closes the look screen so the native animation plays.
     */
    public static boolean startFirstPersonInspect(ItemStack stack, LocalPlayer player) {
        if (!isTaczLoaded()) {
            return false;
        }
        try {
            if (player == null || stack.isEmpty() || !(stack.getItem() instanceof IGun)) {
                return false;
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            // Equip through TACZ's own draw path (NOT inspect directly): the
            // native inspect() is silently dropped while clientStateLock is
            // true (LocalPlayerInspect.inspect bytecode bails on the lock),
            // and injecting a gun sets that lock while the draw plays. Once
            // the draw finishes (state unlocked), the handler fires the
            // genuine inspect().
            IClientPlayerGunOperator.fromLocalPlayer(player).draw(stack);
            // Readiness is not only the lock: the machine sits in the "start"
            // state until TACZ's delayed draw trigger fires (see the field
            // doc above), so inspect is gate-kept by that wall-clock moment.
            long delay = putAwayMillis(stack);
            inspectReadyAtMillis = System.currentTimeMillis() + delay + 100L;
            LOGGER.info("[csgobox] tacz fp inspect: session started (draw queued, native inspect in {} ms)",
                    delay + 100L);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("TACZ first-person inspect start failed", t);
            return false;
        }
    }

    /** True once TACZ's client state lock is released (draw/put-away done) AND
     *  the delayed native draw trigger has had time to run, i.e. the state
     *  machine has left its "start" state and will accept an inspect input. */
    public static boolean isReadyForInspect(LocalPlayer player) {
        if (!isTaczLoaded()) {
            return false;
        }
        try {
            if (player == null) {
                return false;
            }
            if (System.currentTimeMillis() < inspectReadyAtMillis) {
                return false;
            }
            return !IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder().clientStateLock;
        } catch (Throwable t) {
            LOGGER.warn("TACZ inspect readiness check failed", t);
            return false;
        }
    }

    /** Fire the native inspect input; only meaningful once the gun is drawn
     *  and the client state lock is released (see {@link #isReadyForInspect}). */
    public static void retryFirstPersonInspect(LocalPlayer player) {
        if (!isTaczLoaded()) {
            return;
        }
        try {
            if (player != null) {
                IClientPlayerGunOperator.fromLocalPlayer(player).inspect();
            }
        } catch (Throwable t) {
            LOGGER.warn("TACZ first-person inspect retry failed", t);
        }
    }

    /** Whether TACZ's inspect animation is currently playing for this gun. */
    public static boolean isInspectPlaying(ItemStack stack, LocalPlayer player) {
        if (!isTaczLoaded()) {
            return false;
        }
        try {
            LuaAnimationStateMachine machine = inspectMachine(stack);
            if (machine == null || !machine.isInitialized()) {
                return false;
            }
            AnimationController controller = machine.getAnimationController();
            if (controller == null) {
                return false;
            }
            for (Integer track : controller.getUpdatingTrackArray()) {
                ObjectAnimationRunner runner = controller.getAnimation(track);
                // Active includes running, holding and paused runners: the
                // inspect state stays "active" across its sub-animation gaps,
                // so we must not treat a brief hold/pause as "finished".
                if (runner != null && (runner.isRunning() || runner.isHolding() || runner.isPausing())
                        && runner.getAnimation() != null) {
                    String name = runner.getAnimation().name;
                    if (name != null && name.toLowerCase(Locale.ROOT).contains("inspect")) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Throwable t) {
            LOGGER.warn("TACZ inspect playing check failed", t);
            return false;
        }
    }

    /** End the session: stop sounds, exit the state machine, restore hand. */
    public static void endFirstPersonInspect(ItemStack stack, LocalPlayer player, ItemStack restoreHand) {
        if (!isTaczLoaded()) {
            return;
        }
        try {
            exitInternal(stack);
            inspectReadyAtMillis = 0L;
            if (player != null) {
                player.setItemInHand(InteractionHand.MAIN_HAND, restoreHand);
            }
        } catch (Throwable t) {
            LOGGER.warn("TACZ first-person inspect end failed", t);
        }
    }

    /** The gun's {@code put_away_time} (seconds -> ms), i.e. the delay TACZ
     *  1.1.4 applies before firing its native draw trigger after draw().
     *  Best effort: 0 when the gun index is unavailable (TACZ then fires the
     *  draw trigger immediately, so the 100 ms caller margin still applies). */
    private static long putAwayMillis(ItemStack stack) {
        try {
            CompoundTag tag = stack.getTag();
            if (tag == null || !tag.contains(TACZ_GUN_ID_TAG, 8)) {
                return 0L;
            }
            ResourceLocation gunId = ResourceLocation.tryParse(tag.getString(TACZ_GUN_ID_TAG));
            if (gunId == null) {
                return 0L;
            }
            float seconds = TimelessAPI.getCommonGunIndex(gunId)
                    .map(CommonGunIndex::getGunData)
                    .map(GunData::getPutAwayTime)
                    .orElse(0.0F);
            return (long) (seconds * 1000.0F);
        } catch (Throwable t) {
            LOGGER.warn("TACZ put-away time lookup failed", t);
            return 0L;
        }
    }

    private static boolean isTaczLoaded() {
        return ModList.get().isLoaded(TACZ_MOD_ID);
    }

    @SuppressWarnings("rawtypes")
    private static LuaAnimationStateMachine inspectMachine(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IGun)) {
            return null;
        }
        return TimelessAPI.getGunDisplay(stack)
                .map(GunDisplayInstance::getAnimationStateMachine)
                .orElse(null);
    }

    private static void exitInternal(ItemStack stack) {
        SoundPlayManager.stopPlayGunSound();
        LuaAnimationStateMachine machine = inspectMachine(stack);
        if (machine != null && machine.isInitialized()) {
            machine.exit();
        }
    }
}