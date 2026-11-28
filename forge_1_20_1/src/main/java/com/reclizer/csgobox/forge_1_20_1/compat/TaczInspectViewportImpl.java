package com.reclizer.csgobox.forge_1_20_1.compat;

import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.api.client.animation.ObjectAnimationRunner;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.reclizer.csgobox.forge_1_20_1.gui.CsLookItemScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import javax.annotation.Nullable;

/**
 * TACZ (Timeless & Classics Guns: Zero, official 1.20.1) inspect integration
 * for {@link CsLookItemScreen}: the inspect toolbar button injects the drawn
 * gun into the player's main hand (client-side render only), lets TACZ play
 * its native first-person inspect, and the shared
 * {@code FirstPersonInspectHandler} session watches the animation and
 * reopens the look screen afterwards.
 *
 * <p>{@link #isAvailable} checks the gun's display for an animation state
 * machine: the AnimateGeoItemRenderer's state machine is what the native
 * inspect drives.
 *
 * <p>Optional dependency discipline: TACZ is compileOnly. Every public entry
 * point gates on {@link ModList#isLoaded} BEFORE touching any TACZ class
 * (JVM resolves lazily per method invocation) and wraps the TACZ-touching
 * part in {@code catch (Throwable)} so a missing/incompatible TACZ degrades
 * to a silent no-op.
 */
public final class TaczInspectViewportImpl {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TACZ_MOD_ID = "tacz";

    private TaczInspectViewportImpl() {
    }

    /**
     * True when the inspect viewport can be offered for this stack: TACZ is
     * loaded, the stack is a TACZ gun and its gun display carries an
     * animation state machine.
     */
    public static boolean isAvailable(ItemStack stack) {
        if (!isTaczLoaded()) {
            return false;
        }
        try {
            return isGunWithAnimation(stack);
        } catch (Throwable t) {
            LOGGER.warn("TACZ inspect availability check failed, treating as unavailable", t);
            return false;
        }
    }

    /**
     * Enter the viewport: initialize the gun's animation state machine when
     * needed, trigger the inspect input and play TACZ's inspect sound.
     * Returns false when the viewport cannot be started (caller keeps 2D).
     */
    private static boolean isTaczLoaded() {
        return ModList.get().isLoaded(TACZ_MOD_ID);
    }

    private static boolean isGunWithAnimation(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IGun)) {
            return false;
        }
        return TimelessAPI.getGunDisplay(stack)
                .map(display -> display.getAnimationStateMachine() != null)
                .orElse(false);
    }

    @Nullable
    private static AnimateGeoItemRenderer<?, ?> taczRenderer(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IGun)) {
            return null;
        }
        if (IClientItemExtensions.of(stack).getCustomRenderer() instanceof AnimateGeoItemRenderer<?, ?> renderer) {
            return renderer;
        }
        return null;
    }

    private static void exitInternal(ItemStack stack) {
        SoundPlayManager.stopPlayGunSound();
        AnimateGeoItemRenderer<?, ?> renderer = taczRenderer(stack);
        if (renderer == null) {
            return;
        }
        LuaAnimationStateMachine<?> stateMachine = renderer.getStateMachine(stack);
        if (stateMachine != null && stateMachine.isInitialized()) {
            stateMachine.exit();
        }
    }

    /**
     * Start the REAL first-person TACZ inspect: inject the drawn gun into the
     * player's main hand (client-side render only) and trigger TACZ's native
     * inspect. Caller closes the look screen so the native animation plays.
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
            // true, and injecting a gun sets that lock while the draw plays.
            // Once the draw finishes (state unlocked), the handler fires the
            // genuine inspect().
            IClientPlayerGunOperator.fromLocalPlayer(player).draw(stack);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("TACZ first-person inspect start failed", t);
            return false;
        }
    }

    /** True once TACZ's client state lock is released (draw/put-away done),
     *  i.e. the operator is idle and ready to accept a native inspect input. */
    public static boolean isReadyForInspect(LocalPlayer player) {
        if (!isTaczLoaded()) {
            return false;
        }
        try {
            if (player == null) {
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
            AnimateGeoItemRenderer<?, ?> renderer = taczRenderer(stack);
            if (renderer == null) {
                return false;
            }
            LuaAnimationStateMachine<?> stateMachine = renderer.getStateMachine(stack);
            if (stateMachine == null || !stateMachine.isInitialized()) {
                return false;
            }
            AnimationController controller = stateMachine.getAnimationController();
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
            SoundPlayManager.stopPlayGunSound();
            AnimateGeoItemRenderer<?, ?> renderer = taczRenderer(stack);
            if (renderer != null) {
                LuaAnimationStateMachine<?> stateMachine = renderer.getStateMachine(stack);
                if (stateMachine != null && stateMachine.isInitialized()) {
                    stateMachine.exit();
                }
            }
            if (player != null) {
                player.setItemInHand(InteractionHand.MAIN_HAND, restoreHand);
            }
        } catch (Throwable t) {
            LOGGER.warn("TACZ first-person inspect end failed", t);
        }
    }
}
