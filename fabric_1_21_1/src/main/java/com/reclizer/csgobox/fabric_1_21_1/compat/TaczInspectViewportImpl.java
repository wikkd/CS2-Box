package com.reclizer.csgobox.fabric_1_21_1.compat;

import cn.sh1rocu.tacz.api.extension.IItem;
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
import com.reclizer.csgobox.fabric_1_21_1.gui.CsLookItemScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import org.slf4j.Logger;

import org.jetbrains.annotations.Nullable;

/**
 * TACZ (TaCZ: Refabricated, the Fabric port of Timeless &amp; Classics Guns:
 * Zero) inspect viewport integration for {@link CsLookItemScreen}. Renders
 * the drawn gun's TACZ model + inspect animation inside the look screen,
 * driven through TACZ's public renderer/state-machine API (no held-item
 * requirement).
 *
 * <p>Optional dependency discipline: TACZ is compileOnly. Every public entry
 * point gates on {@link FabricLoader#isModLoaded} BEFORE touching any TACZ
 * class (JVM resolves lazily per method invocation) and wraps the
 * TACZ-touching part in {@code catch (Throwable)} so a missing/incompatible
 * TACZ degrades to a silent no-op.
 *
 * <p>Fabric adaptation vs the v1_21_1 (NeoForge) baseline: mod presence is
 * checked through FabricLoader, and the per-item renderer comes from TACZ's
 * own {@link IItem#getCustomRenderer()} hook (Fabric has no
 * {@code IClientItemExtensions} equivalent). Everything else matches the
 * baseline — same MC version, same Mojang mappings, same TACZ 1.1.8-line API.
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

    private static boolean isTaczLoaded() {
        return FabricLoader.getInstance().isModLoaded(TACZ_MOD_ID);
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
        if (stack.isEmpty() || !(stack.getItem() instanceof IItem iItem)) {
            return null;
        }
        if (iItem.getCustomRenderer() instanceof AnimateGeoItemRenderer<?, ?> renderer) {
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
     * inspect via {@link IClientPlayerGunOperator#inspect()}. Caller should
     * close the look screen immediately so the player sees the native
     * first-person inspect animation.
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

    /**
     * Whether TACZ's inspect animation is currently playing for this gun. Used
     * by the client-tick session to know when the first-person inspect has
     * finished so the UI can be restored. Matching on any running animation
     * whose name contains "inspect" (gun-pack inspect states vary: inspect /
     * inspect_empty / custom names).
     */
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

    /** End the first-person inspect session: stop sounds, exit the state
     *  machine and restore the player's previous main hand. */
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
