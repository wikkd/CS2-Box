package com.reclizer.csgobox.fabric_1_21_1.event;

import com.reclizer.csgobox.fabric_1_21_1.compat.TaczInspectViewport;
import com.reclizer.csgobox.fabric_1_21_1.gui.CsLookItemScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;

/**
 * Drives the opt-in "first-person inspect" flow for {@link CsLookItemScreen}
 * (Fabric edition).
 *
 * <p>The gloves toolbar button asks TACZ to play its real native first-person
 * inspect animation: we inject the drawn gun into the player's main hand
 * (client-side render only), the look screen closes, TACZ's own first-person
 * renderer plays the inspect animation, and once the animation finishes this
 * handler restores the player's previous hand and reopens the look screen.</p>
 *
 * <p>Every other item plays the plain vanilla hold display: the inspected
 * item is swapped into the main hand client-side (vanilla renders its
 * natural first-person hold, no custom animation) behind the transparent
 * input-lock screen until the player clicks or presses Esc, then the real
 * hand comes back.</p>
 *
 * <p><b>Fabric note:</b> TACZ here is TaCZ: Refabricated (optional); without
 * it the native line never starts (the vanilla hold display still does). The
 * NeoForge handler's {@code RenderGuiEvent.Pre} HUD cancellation during the
 * inspect has no cancel-style Fabric equivalent (fabric-api only offers
 * post-render {@code HudRenderCallback}), so the HUD stays visible behind
 * the transparent {@code FirstPersonInspectScreen} for the duration — a
 * known minor visual difference vs v1_21_1, not worth a mixin.</p>
 */
public final class FirstPersonInspectHandler {
    /** Consecutive ticks with no inspect animation before we consider it done. */
    private static final int DONE_STREAK = 25;
    /** Never finish before this many ticks have elapsed. */
    private static final int MIN_ELAPSED = 40;
    /** Safety timeout: force-return even if completion was never detected. */
    private static final int MAX_TICKS = 220;
    /** Max ticks to wait for TACZ's client state lock to release after the draw. */
    private static final int MAX_WAIT_READY = 80;

    private static Session pending;

    private static final class Session {
        ItemStack item;
        ItemStack restoreHand;
        int grade;
        /** Screen to restore on finish; {@code null} in the box flow. */
        Screen returnScreen;
        /** The look screen's own previousScreen (right-click inspect context),
         *  handed back to {@link CsLookItemScreen#openQuietly} so the reopen
         *  keeps the inspect context (no wear button for non-shipment views). */
        Screen lookPreviousScreen;
        /** Snapshot of the look screen's reopen state (browse position,
         *  box context); replayed by {@link CsLookItemScreen#reopenQuietly}
         *  when the animation finishes. Null when started elsewhere. */
        CsLookItemScreen.QuietReopen reopen;
        int ticks;
        int doneStreak;
        boolean inspectTriggered;
        /** True for self-driven hand-inspect sessions (non-TACZ items): the
         *  inspected item sits in the main hand (client-side swap) and the
         *  session ends when the lock screen is dismissed. */
        boolean handDriven;
    }

    private FirstPersonInspectHandler() {
    }

    /** Begin a first-person inspect session from the box look screen. */
    public static boolean start(LocalPlayer player, ItemStack item, int grade) {
        return start(player, item, grade, null, null, null);
    }

    /**
     * Begin a first-person inspect session, restoring {@code returnScreen}
     * when the animation finishes instead of reopening the box look screen.
     * Returns false if it could not start (caller keeps the GUI).
     */
    public static boolean start(LocalPlayer player, ItemStack item, int grade, Screen returnScreen) {
        return start(player, item, grade, returnScreen, null, null);
    }

    /**
     * Full form. {@code lookPreviousScreen} carries the look screen's own
     * previousScreen (right-click inspect context) through the session so the
     * reopen keeps the same toolbar (no wear button for non-shipment views).
     * Returns false if it could not start (caller keeps the GUI).
     */
    public static boolean start(LocalPlayer player, ItemStack item, int grade,
                                Screen returnScreen, Screen lookPreviousScreen,
                                CsLookItemScreen.QuietReopen reopen) {
        if (player == null || item == null || item.isEmpty() || pending != null) {
            return false;
        }
        Session s = new Session();
        s.item = item.copy();
        s.grade = grade;
        s.returnScreen = returnScreen;
        s.lookPreviousScreen = lookPreviousScreen;
        s.reopen = reopen;
        s.restoreHand = player.getMainHandItem().copy();
        if (!TaczInspectViewport.startFirstPersonInspect(s.item, player)) {
            return false;
        }
        pending = s;
        Minecraft mc = Minecraft.getInstance();
        // Lock input behind a transparent full-screen that only lets Esc exit.
        mc.setScreen(new com.reclizer.csgobox.fabric_1_21_1.gui.FirstPersonInspectScreen());
        return true;
    }

    /** Begins a self-driven first-person hand-inspect session (non-TACZ
     *  items): swaps the inspected item into the main hand client-side so
     *  vanilla renders its natural first-person hold (no custom animation),
     *  closes the look screen behind the transparent lock screen and leaves
     *  it up until the player clicks or presses Esc. The server never sees
     *  the swap: the real hand stack is restored untouched when the session
     *  ends (same client-side pattern as the TACZ flow). Returns false if it
     *  could not start (caller keeps the GUI and falls back). */
    public static boolean startHandInspect(LocalPlayer player, ItemStack item, int grade,
                                           CsLookItemScreen.QuietReopen reopen) {
        if (player == null || item == null || item.isEmpty() || pending != null) {
            return false;
        }
        Session s = new Session();
        s.item = item.copy();
        s.grade = grade;
        s.reopen = reopen;
        s.handDriven = true;
        s.restoreHand = player.getMainHandItem().copy();
        player.setItemInHand(InteractionHand.MAIN_HAND, s.item);
        pending = s;
        Minecraft.getInstance().setScreen(new com.reclizer.csgobox.fabric_1_21_1.gui.FirstPersonInspectScreen(true));
        return true;
    }

    public static boolean isActive() {
        return pending != null;
    }

    /** Ends the session immediately (Esc handler / lock-screen close). No-op when idle. */
    public static void requestFinish() {
        Minecraft mc = Minecraft.getInstance();
        if (pending != null) {
            finish(mc);
        }
    }

    /** Client tick driver (registered from {@code CsgoBoxClient}). */
    public static void onClientTick() {
        if (pending == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isRemoved()) {
            cancel(mc);
            return;
        }
        Session s = pending;
        s.ticks++;
        if (s.handDriven) {
            // Self-driven session: vanilla renders the swapped main hand and
            // nothing is watched; the session ends when the player dismisses
            // the lock screen (click / Esc) or dies.
            return;
        }
        // Phase 1: wait for the draw to release TACZ's state lock, then fire
        // the genuine native inspect input exactly once.
        if (!s.inspectTriggered) {
            if (TaczInspectViewport.isReadyForInspect(player)) {
                TaczInspectViewport.retryFirstPersonInspect(player);
                s.inspectTriggered = true;
                s.ticks = 0; // completion timing starts from the inspect trigger
            } else if (s.ticks >= MAX_WAIT_READY) {
                cancel(mc);
            }
            return;
        }
        // Phase 2: wait for the inspect animation to finish, then return UI.
        boolean playing = TaczInspectViewport.isInspectPlaying(s.item, player);
        s.doneStreak = playing ? 0 : s.doneStreak + 1;
        if (s.ticks >= MIN_ELAPSED && (s.doneStreak >= DONE_STREAK || s.ticks >= MAX_TICKS)) {
            finish(mc);
        }
    }

    private static void finish(Minecraft mc) {
        Session s = pending;
        pending = null;
        LocalPlayer player = mc.player;
        if (player != null) {
            if (s.handDriven) {
                player.setItemInHand(InteractionHand.MAIN_HAND, s.restoreHand);
            } else {
                TaczInspectViewport.endFirstPersonInspect(s.item, player, s.restoreHand);
            }
        }
        if (s.returnScreen != null) {
            mc.setScreen(s.returnScreen);
        } else if (s.reopen != null) {
            CsLookItemScreen.reopenQuietly(s.reopen, mc);
        } else {
            CsLookItemScreen.openQuietly(s.item, s.grade, s.lookPreviousScreen, mc);
        }
    }

    private static void cancel(Minecraft mc) {
        Session s = pending;
        pending = null;
        LocalPlayer player = mc.player;
        if (player != null) {
            if (s.handDriven) {
                player.setItemInHand(InteractionHand.MAIN_HAND, s.restoreHand);
            } else {
                TaczInspectViewport.endFirstPersonInspect(s.item, player, s.restoreHand);
            }
        }
    }
}
