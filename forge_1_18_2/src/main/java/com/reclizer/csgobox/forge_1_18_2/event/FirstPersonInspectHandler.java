package com.reclizer.csgobox.forge_1_18_2.event;

import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import com.reclizer.csgobox.forge_1_18_2.compat.TaczInspectViewport;
import com.reclizer.csgobox.forge_1_18_2.gui.CsLookItemScreen;
import com.reclizer.csgobox.forge_1_18_2.gui.FirstPersonInspectScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Drives the opt-in "first-person inspect" flow for {@link CsLookItemScreen}
 * on Forge 1.18.2. TACZ weapons: the inspect toolbar button closes the look
 * screen, injects the gun into the main hand (client-side) and triggers
 * TACZ's native inspect; this handler watches for the animation to finish,
 * then restores the hand and reopens the look screen. Every other item plays
 * the plain vanilla hold display: the inspected item is swapped into the
 * main hand client-side (vanilla renders its natural first-person hold, no
 * custom animation) behind the transparent input-lock screen until the
 * player clicks or presses Esc. TACZ is optional and each entry is
 * facade-guarded.
 */
@Mod.EventBusSubscriber(value = Dist.CLIENT, modid = CsgoBox.MODID)
public final class FirstPersonInspectHandler {
    private static final int DONE_STREAK = 25;
    private static final int MIN_ELAPSED = 40;
    private static final int MAX_TICKS = 220;
    private static final int MAX_WAIT_READY = 80;
    /** Re-fire cadence for the native inspect input while it has not yet been
     *  observed playing: TACZ 1.1.4 silently drops an inspect input that
     *  arrives before its delayed draw trigger moved the state machine out of
     *  its "start" state, so a single early shot is not reliable. */
    private static final int INSPECT_RETRY_TICKS = 5;

    private static Session pending;

    private static final class Session {
        ItemStack item;
        ItemStack restoreHand;
        int grade;
        /** Screen to restore on finish; {@code null} in the box flow (the
         *  look screen is then reopened). Non-null when started from the
         *  terminal offer panel so the negotiation screen comes back. */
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
        int inspectAttempts;
        boolean inspectTriggered;
        /** True for self-driven hand-inspect sessions (non-TACZ items): the
         *  inspected item sits in the main hand (client-side swap) and the
         *  session ends when the lock screen is dismissed. */
        boolean handDriven;
    }

    private FirstPersonInspectHandler() {
    }

    public static boolean start(LocalPlayer player, ItemStack item, int grade) {
        return start(player, item, grade, null, null, null);
    }

    /**
     * Begin a first-person inspect session, restoring {@code returnScreen}
     * when the animation finishes instead of reopening the box look screen
     * (used by the terminal offer panel — the negotiation screen comes back).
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
        // Lock input behind a transparent full-screen that only lets Esc exit
        // (vanilla swallows all input while a screen is up). The HUD is hidden
        // via RenderGuiEvent.Pre cancellation (NOT options.hideGui, which would
        // also disable the first-person hand/gun rendering).
        mc.setScreen(new FirstPersonInspectScreen());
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
        Minecraft.getInstance().setScreen(new FirstPersonInspectScreen(true));
        return true;
    }

    public static boolean isActive() {
        return pending != null;
    }

    /** Ends the session immediately (Esc handler / lock-screen close). */
    public static void requestFinish() {
        Minecraft mc = Minecraft.getInstance();
        if (pending != null) {
            finish(mc);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || pending == null) {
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
        // Phase 1: wait until TACZ's draw has released the state lock AND its
        // delayed native draw trigger has run (see TaczInspectViewportImpl's
        // inspectReadyAtMillis), then fire the genuine native inspect input.
        // The input is re-fired every few ticks until the inspect animation is
        // actually observed playing: this TACZ line drops an inspect trigger
        // that arrives while the state machine is still in its "start" state.
        if (!s.inspectTriggered) {
            if (TaczInspectViewport.isInspectPlaying(s.item, player)) {
                s.inspectTriggered = true;
                s.ticks = 0; // completion timing starts from the confirmed play
                return;
            }
            s.inspectAttempts++;
            if (TaczInspectViewport.isReadyForInspect(player)
                    && s.inspectAttempts % INSPECT_RETRY_TICKS == 1) {
                TaczInspectViewport.retryFirstPersonInspect(player);
            }
            if (s.ticks >= MAX_WAIT_READY) {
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

    /** Hides the HUD while a first-person inspect session is active. This is
     *  used instead of {@code options.hideGui} because hideGui also disables
     *  the first-person hand/gun render in GameRenderer#renderItemInHand. */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGameOverlayEvent.Pre event) {
        if (pending != null) {
            event.setCanceled(true);
            return;
        }
        // The HUD-hiding screens (progress/bulk-result/look) set options.hideGui,
        // but ForgeGui's overlay path checks that flag per entry only — the chat
        // panel entry renders unguarded, so the chat box stayed visible behind
        // our translucent screens (2026-11-22 maintainer report). Cancelling the
        // whole GUI while a screen is up with hideGui on suppresses every overlay
        // at once; F1 without a screen keeps the vanilla per-entry gating.
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui && mc.screen != null) {
            event.setCanceled(true);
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
        restoreUi(mc, s);
    }

    /** Puts the caller's UI back after a session. Aborting without this
     *  leaves the transparent lock screen up with the HUD suppressed and
     *  Esc dead (the session is already gone, so requestFinish is a no-op):
     *  the player cannot move, see the HUD or leave. Mirrors the 1.20.1
     *  fix for the 2026-11-23 freeze trap. */
    private static void restoreUi(Minecraft mc, Session s) {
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
        boolean canRestore = player != null && player.isAlive() && !player.isRemoved();
        if (player != null) {
            if (s.handDriven) {
                player.setItemInHand(InteractionHand.MAIN_HAND, s.restoreHand);
            } else {
                TaczInspectViewport.endFirstPersonInspect(s.item, player, s.restoreHand);
            }
        }
        // Dead/removed players (respawn replaced the screen) must not get the
        // look screen back; everyone else does, so an aborted session never
        // strands the player on the invisible lock screen.
        if (canRestore) {
            restoreUi(mc, s);
        } else if (mc.screen instanceof FirstPersonInspectScreen) {
            mc.setScreen(null);
        }
    }
}