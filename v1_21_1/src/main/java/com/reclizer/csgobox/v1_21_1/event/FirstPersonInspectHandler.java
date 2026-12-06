package com.reclizer.csgobox.v1_21_1.event;

import com.reclizer.csgobox.v1_21_1.CsgoBox;
import com.reclizer.csgobox.v1_21_1.compat.TaczInspectViewport;
import com.reclizer.csgobox.v1_21_1.gui.CsLookItemScreen;
import com.reclizer.csgobox.v1_21_1.gui.FirstPersonInspectScreen;
import com.reclizer.csgobox.v1_21_1.utils.EpicFightInspect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * Drives the opt-in "first-person inspect" flow for {@link CsLookItemScreen}.
 *
 * <p>The gloves toolbar button no longer renders a 3D viewport inside the
 * look screen. TACZ weapons: it asks TACZ to play its real native first-person
 * inspect animation — we inject the drawn gun into the player's main hand
 * (client-side render only), the look screen closes, TACZ's own first-person
 * renderer plays the inspect animation, and once the animation finishes this
 * handler restores the player's previous hand and reopens the look screen.
 * Every other item plays the plain vanilla hold display: the inspected item
 * is swapped into the main hand client-side (vanilla renders its natural
 * first-person hold, no custom animation) behind the transparent input-lock
 * screen until the player clicks or presses Esc. When Epic Fight's player
 * mode is active the session takes the player out of it first (EF renders
 * the first-person hand itself, so neither inspect could ever appear) and
 * restores it afterwards.
 *
 * <p>TACZ is optional; every entry point is guarded by the facade, so in a
 * world without TACZ the native line never starts (the vanilla hold display
 * still does).
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = CsgoBox.MODID)
public final class FirstPersonInspectHandler {
    /** Consecutive ticks with no inspect animation before we consider it done
     *  (the inspect state chains several sub-animations; allow ~1s of quiet so
     *  short gaps between segments are never mistaken for "finished"). */
    private static final int DONE_STREAK = 25;
    /** Never finish before this many ticks have elapsed, so a brief moment
     *  before the inspect animation kicks in can never cause an early return. */
    private static final int MIN_ELAPSED = 40;
    /** Safety timeout: force-return even if completion was never detected. */
    private static final int MAX_TICKS = 220;
    /** Max ticks to wait for TACZ's client state lock to release after the
     *  draw; if it never does, abort the session. */
    private static final int MAX_WAIT_READY = 80;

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
        /** True when the session took the player out of Epic Fight's player
         *  mode (EF renders the first-person hand itself, hiding TACZ's gun)
         *  and must put it back on finish/cancel. */
        boolean leftBattleMode;
        /** True for self-driven hand-inspect sessions (non-TACZ items): the
         *  inspected item sits in the main hand (client-side swap) and the
         *  session ends when the lock screen is dismissed. */
        boolean handDriven;
        int ticks;
        int doneStreak;
        boolean inspectTriggered;
    }

    private FirstPersonInspectHandler() {
    }

    /**
     * Begin a first-person inspect session from the box look screen.
     * Captures the player's current main hand for later restore, injects the
     * gun and starts TACZ's native draw (the inspect input fires once the draw
     * releases the state lock). Returns false if it could not start (caller
     * keeps the GUI).
     */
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
        // Epic Fight's player mode renders the first-person hand itself:
        // TACZ's native draw/inspect can never appear there and the draw
        // leaves TACZ's client state lock up, so the session would sit on a
        // blank lock screen until it aborts (the 2026-11-23 report). Take
        // the player out of that mode for the session and put it back on
        // finish/cancel — EF's own mode-change path, server included.
        s.leftBattleMode = EpicFightInspect.leaveBattleMode(player);
        if (EpicFightInspect.isEpicFightMode(player)) {
            // Still in EF's player mode (another mod cancelled the change,
            // or an EF build without the mode setters): the hand renderer
            // would keep the gun invisible and trap the session. Refuse and
            // leave the caller's GUI up.
            EpicFightInspect.restoreBattleMode(player, s.leftBattleMode);
            return false;
        }
        if (!TaczInspectViewport.startFirstPersonInspect(s.item, player)) {
            EpicFightInspect.restoreBattleMode(player, s.leftBattleMode);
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
        // EF's player mode owns the first-person hand: leave it for the
        // session (server included) and put it back on finish/cancel, same
        // as the TACZ flow.
        s.leftBattleMode = EpicFightInspect.leaveBattleMode(player);
        if (EpicFightInspect.isEpicFightMode(player)) {
            EpicFightInspect.restoreBattleMode(player, s.leftBattleMode);
            return false;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, s.item);
        pending = s;
        Minecraft.getInstance().setScreen(new FirstPersonInspectScreen(true));
        return true;
    }

    public static boolean isActive() {
        return pending != null;
    }

    /** Ends the session immediately (Esc handler / lock-screen close): restore
     *  the hand and reopen the look screen. No-op when idle. */
    public static void requestFinish() {
        Minecraft mc = Minecraft.getInstance();
        if (pending != null) {
            finish(mc);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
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

    /** Hides the HUD while a first-person inspect session is active. This is
     *  used instead of {@code options.hideGui} because hideGui also disables
     *  the first-person hand/gun render in GameRenderer#renderItemInHand. */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        if (pending != null) {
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
            EpicFightInspect.restoreBattleMode(player, s.leftBattleMode);
        }
        restoreUi(mc, s);
    }

    /** Puts the caller's UI back after a session. Aborting without this
     *  leaves the transparent lock screen up with the HUD suppressed and
     *  Esc dead (the session is already gone, so requestFinish is a no-op):
     *  the player cannot move, see the HUD or leave — the 2026-11-23 "TACZ
     *  inspect freezes in EF battle mode" trap. */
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
            // Restore the mode even for a dead/removed player: the change
            // was sent to the server, and leaving it there would strand the
            // player in vanilla mode (the client session is over either way).
            EpicFightInspect.restoreBattleMode(player, s.leftBattleMode);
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