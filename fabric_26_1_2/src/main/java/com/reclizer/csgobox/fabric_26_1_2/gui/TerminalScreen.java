package com.reclizer.csgobox.fabric_26_1_2.gui;

import com.reclizer.csgobox.fabric_26_1_2.gui.terminal.TerminalGfxAdapter;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalActionBar;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalBottomRow;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalChatRegion;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalConfirmDialog;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalGlitchOverlay;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalGfx;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalOfferRegion;

import com.reclizer.csgobox.mcshared.util.WorldClock;
import com.reclizer.csgobox.box.PriceTableRegistry;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.terminal.TerminalGlitchPattern;
import com.reclizer.csgobox.terminal.TerminalPalette;
import com.reclizer.csgobox.utils.ColorTools;
import com.reclizer.csgobox.utils.Easing;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalOfferItems;
import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalBuy;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalBuyResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalClose;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalOpen;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalReject;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalState;
import com.reclizer.csgobox.fabric_26_1_2.sounds.ModSounds;
import com.reclizer.csgobox.fabric_26_1_2.utils.AnimRenderOps;
import com.reclizer.csgobox.mcshared26.utils.RenderFontTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Terminal machine screen — the full HTML prototype (design/terminal-chat.html)
 * migrated to Java: chat + offer cards (left), action bar (bottom-left),
 * offer inspection panel (right), countdown / item slot / collection strip
 * (bottom-right). All animation timing lives in common
 * {@link com.reclizer.csgobox.terminal.TerminalAnims}; this screen only
 * assembles the four region helpers and forwards input.
 *
 * era: decoupled
 */
public class TerminalScreen extends Screen {

    /** The open terminal screen, or null. Only one screen can be open at a time. */
    private static TerminalScreen OPEN_INSTANCE;

    /** Current open terminal screen (buy result handler looks it up this way). */
    public static TerminalScreen getOpen() {
        return OPEN_INSTANCE;
    }

    private final NegotiationModel model = new NegotiationModel();
    private final TerminalChatRegion chatRegion = new TerminalChatRegion();
    /** Per-frame era render handle for the shared regions (set in render). */
    private TerminalGfx tg;
    private final TerminalActionBar actionBar = new TerminalActionBar();
    private final TerminalOfferRegion offerRegion = new TerminalOfferRegion();
    private final TerminalBottomRow bottomRow = new TerminalBottomRow();
    private final TerminalConfirmDialog confirmDialog = new TerminalConfirmDialog();
    private long nowMs;
    private long buyRequestId;
    /** When the buy request was sent — the waiting dialog must not hang forever. */
    private long buySentAtMs;
    /** True once the server's locked session state has been applied. */
    private boolean stateReceived;
    private boolean closeSynced;
    /** v2.0.2: black intro overlay fading out over the first ticks after
     *  opening (mirrors v26_2's intro fade; screen-local tick counter). */
    private static final int INTRO_FADE_TICKS = 10;
    private int introTicks;
    /** End-of-negotiation CRT shatter overlay (deal accepted / five rejects). */
    private int glitchTicks;
    private boolean glitchActive;
    private boolean glitchDeal;
    /** Last observed negotiation status, for detecting terminal transitions. */
    private NegotiationModel.Status observedStatus = NegotiationModel.Status.IDLE;
    /** Set when this screen is replaced by the "检视" sub-screen — re-show
     *  ({@link #init()}) re-arms the server OPEN_UID binding and singleton. */
    private boolean rearmOnShow;
    /** Offer cards already present when the session was restored — a new card
     *  (round becomes PENDING) bumps this and plays the item-pop sound. */
    private int offerEntryCount;
    /** The server-side session uid — identifies THIS terminal on close. */
    private String terminalUid;
    /** Nonce echoed by the server so a stale reply for another terminal is dropped. */
    private long requestId = System.nanoTime();
    /** When this open was requested — the server must answer within 5s
     *  (world clock, so a server lag-spike that stalls the world never
     *  triggers a false "unreachable"; a genuinely lost packet surfaces as
     *  the world still ticking past the deadline). */
    private long openSentAtMs = worldNowMs();
    /** Terminal item stack (copy) — box_id travels with the buy request. */
    private final ItemStack terminalStack;
    /** Terminal item display name (config name or anvil rename). */
    private final Component terminalName;
    /** Villager entity id for villager-initiated talks, 0 for item terminals. */
    private final int villagerEntityId;
    /** True when this screen negotiates with an arms-dealer villager (no item). */
    private final boolean villagerMode;
    /** Client display cap carried from the boot screen or changed in-session. */
    private Integer preferredCap;

    public TerminalScreen(ItemStack terminalStack) {
        this(terminalStack, 0, terminalStack.getHoverName(), null);
    }

    /** Boot-screen entry with a pre-selected quote cap (client display preference). */
    public TerminalScreen(ItemStack terminalStack, int cap) {
        this(terminalStack, 0, terminalStack.getHoverName(),
                PriceTableRegistry.normalizeQuoteCap(cap));
    }

    /** Villager-initiated negotiation: opens the same screen without a terminal item. */
    public TerminalScreen(int villagerEntityId, Component villagerName) {
        this(ItemStack.EMPTY, villagerEntityId, villagerName, null);
    }

    private TerminalScreen(ItemStack terminalStack, int villagerEntityId,
                           Component terminalName, Integer cap) {
        super(Component.translatable("gui.csgobox.terminal.title"));
        OPEN_INSTANCE = this;
        this.terminalStack = terminalStack.copy();
        this.terminalName = terminalName;
        this.villagerEntityId = villagerEntityId;
        this.villagerMode = villagerEntityId > 0;
        this.preferredCap = cap;
        sendOpen();
    }

    private void sendOpen() {
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            conn.send(new ServerboundCustomPayloadPacket(new PacketTerminalOpen(
                    terminalStack, requestId, villagerEntityId)));
        }
    }

    /**
     * Applies the server's locked session snapshot (round/status/history,
     * sampled per-round items, slot item) so this open resumes exactly where
     * the player left off — or starts a fresh negotiation when the lock was
     * released by a buy or five rejects.
     */
    public void onTerminalState(PacketTerminalState state) {
        if (stateReceived) {
            return;
        }
        // A stale reply from a previously opened terminal (or a server push)
        // must never leak into this screen — every terminal of the same type
        // shares the box id, so only the matching request nonce proves this
        // reply belongs to THIS open.
        if (state.requestId() != requestId) {
            return;
        }
        TerminalOfferItems.reset();
        // A stale reply from a previously opened terminal (or a server push)
        // must never leak into a different terminal's screen.
        if (!villagerMode) {
            net.minecraft.resources.Identifier boxId = ItemCsgoBox.getBoxId(terminalStack);
            if (boxId == null || !boxId.toString().equals(state.boxId())) {
                return;
            }
        }
        this.stateReceived = true;
        // Detect the terminal CLOSED / FAILED transition from this baseline;
        // a resumed already-finished session must not replay the shatter.
        this.observedStatus = model.status();
        this.terminalUid = state.terminalUid();
        Map<Integer, NegotiationModel.Offer> offers = new HashMap<>();
        for (PacketTerminalState.RoundItem ri : state.rounds()) {
            offers.put(ri.round(), ri.offer());
            TerminalOfferItems.setRoundItem(ri.round(), ri.item(), ri.grade(), ri.offer().wearVal(), ri.price());
        }
        TerminalOfferItems.setSessionItem(state.sessionItem());
        model.setOfferSource(offers::get);
        NegotiationModel.Status status = NegotiationModel.Status.values()[
                Math.max(0, Math.min(state.status(), NegotiationModel.Status.values().length - 1))];
        model.restore(new NegotiationModel.Snapshot(
                state.round(), status, state.generation(), state.cap(),
                state.countdownDeadlineMs(), state.pending(), state.history()),
                worldNowMs());
        // A stored cap from an older price-table ladder (e.g. the old fixed
        // 30/64/200/400/800 set) is no longer selectable; normalize it to
        // "unlimited" so the on-close report passes the server-side tiers
        // check instead of pinning a stale value in the session forever.
        // The quote cap is a client display preference; keep the boot-screen
        // choice (or an in-session change) sticky across state packets.
        model.setCap(preferredCap != null ? preferredCap
                : PriceTableRegistry.normalizeQuoteCap(state.cap()));
        // Baseline for the offer-pop sound: cards already in the restored
        // history must not replay; only NEW cards (future rounds) pop.
        this.offerEntryCount = countOfferEntries(model);
    }

    /** Number of offer cards currently in the chat history. */
    private static int countOfferEntries(NegotiationModel model) {
        int count = 0;
        for (Object entry : model.history()) {
            if (entry instanceof NegotiationModel.OfferEntry) {
                count++;
            }
        }
        return count;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.introTicks < INTRO_FADE_TICKS) {
            this.introTicks++;
        }
        if (glitchActive) {
            if (++glitchTicks >= TerminalGlitchPattern.TOTAL_TICKS) {
                onClose();
            }
            return;
        }
        long worldNow = worldNowMs();
        // The server never answered (held item changed mid-open, death, or an
        // unexpected server error): fail visibly instead of hanging forever.
        if (!stateReceived && worldNow - openSentAtMs > 5_000L) {
            if (this.minecraft != null && this.minecraft.player != null) {
                this.minecraft.player.sendSystemMessage(
                        Component.translatable("csgobox.terminal.sys.unreachable"));
            }
            onClose();
            return;
        }
        // A buy reply that never arrives must not trap the confirm dialog in
        // its input-consuming waiting state forever — bail out after 6 s.
        if (confirmDialog.isWaiting() && worldNow - buySentAtMs > 6_000L) {
            confirmDialog.close();
            model.dealerReconsider(worldNow);
            model.addSystem("csgobox.terminal.sys.unreachable", worldNow);
        }
    }

    /**
     * World running time in ms (world game ticks × 50) — the terminal
     * countdown follows the world's clock, so it pauses/stops with the world
     * instead of the player's wall clock.
     */
    private static long worldNowMs() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null ? WorldClock.now(mc.level) : System.currentTimeMillis();
    }

    // ---- layout fractions (HTML prototype) ----
    private int px(double f) {
        return (int) Math.round(width * f);
    }

    private int py(double f) {
        return (int) Math.round(height * f);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gg, int mouseX, int mouseY, float partialTicks) {
        // Shared regions render through the mcshared TerminalGfx surface.
        this.tg = new TerminalGfxAdapter(gg);
        super.extractRenderState(gg, mouseX, mouseY, partialTicks);
        this.nowMs = worldNowMs();
        model.tick(nowMs);
        checkTerminalEnd();
        Player player = Minecraft.getInstance().player;
        // A new offer card popped into the chat (round became PENDING) — play
        // the item-pop feedback. Baseline set when the session was restored.
        if (stateReceived && player != null) {
            int cardCount = countOfferEntries(model);
            if (cardCount > offerEntryCount) {
                offerEntryCount = cardCount;
                playItemPop(player);
            }
        }

        // ---- stage background ----
        AnimRenderOps.fill(gg, 0, 0, width, height, TerminalPalette.OUTSIDE);

        // frame: olive border + inner bg
        int fx0 = px(0.010), fy0 = py(0.012), fx1 = px(0.990), fy1 = py(0.988);
        AnimRenderOps.fill(gg, fx0 - 2, fy0 - 2, fx1 + 2, fy1 + 2, TerminalPalette.FRAME);
        AnimRenderOps.fill(gg, fx0, fy0, fx1, fy1, 0xFF17191C);

        // ---- top bar (slim gradient strip, HTML .title-strip) ----
        int tx0 = fx0, ty0 = fy0, tx1 = fx1, ty1 = py(0.050);
        AnimRenderOps.fillGradient(gg, tx0, ty0, tx1, ty1, TerminalPalette.TITLE_TOP,
                TerminalPalette.TITLE);
        AnimRenderOps.fill(gg, tx0, ty1 - 1, tx1, ty1, TerminalPalette.FRAME);
        Font font = Minecraft.getInstance().font;
        // left: battery + signal (compact icons)
        int iconY = ty0 + (ty1 - ty0) / 2 - 3;
        AnimRenderOps.fill(gg, tx0 + 8, iconY, tx0 + 14, iconY + 6, 0xFF14181C);
        AnimRenderOps.fill(gg, tx0 + 9, iconY + 1, tx0 + 13, iconY + 5, TerminalPalette.BATTERY);
        for (int i = 0; i < 3; i++) {
            AnimRenderOps.fill(gg, tx0 + 18 + i * 3, iconY + 6 - (i + 1) * 2,
                    tx0 + 20 + i * 3, iconY + 6, TerminalPalette.BATTERY);
        }
        // lock status icon (CS2 title-strip status cluster)
        int lockX = tx0 + 30;
        int lockY = iconY + 1;
        AnimRenderOps.fill(gg, lockX + 1, lockY, lockX + 5, lockY + 1, 0xFFC7D0D9);
        AnimRenderOps.fill(gg, lockX + 1, lockY + 1, lockX + 2, lockY + 3, 0xFFC7D0D9);
        AnimRenderOps.fill(gg, lockX + 4, lockY + 1, lockX + 5, lockY + 3, 0xFFC7D0D9);
        AnimRenderOps.fill(gg, lockX, lockY + 3, lockX + 6, lockY + 6, 0xFFC7D0D9);
        AnimRenderOps.fill(gg, lockX + 2, lockY + 4, lockX + 3, lockY + 6, 0xFF14181C);
        // centre: title
        Component title = Component.translatable("gui.csgobox.terminal.title");
        int titleW = Math.round(font.width(title.getString()) * 0.55F)
                + Math.round(0.7F * (title.getString().length() - 1));
        RenderFontTool.drawSpacedText(gg, font, title.getString(),
                (tx0 + tx1) / 2F - titleW / 2F, ty0 + 2, 0.7F, 0.55F, 0xFFE6EAED);
        // right: close button (glyph only; hover shows a subtle square)
        closeX = tx1 - 7;
        closeY = ty0 + 3;
        closeW = 6;
        closeH = 6;
        boolean closeHover = mouseX >= closeX - 1 && mouseX <= closeX + closeW + 1
                && mouseY >= closeY - 1 && mouseY <= closeY + closeH + 1;
        if (closeHover) {
            AnimRenderOps.fill(gg, closeX - 1, closeY - 1, closeX + closeW + 1,
                    closeY + closeH + 1, TerminalPalette.CLOSE_HOVER);
        }
        RenderFontTool.drawString(gg, font, fcs("✕"), closeX + 2, closeY + 1, 0, 0, 0.5F,
                closeHover ? 0xFFFFFFFF : 0xFFC7D0D9);

        // ---- left column: chat (region 4+5) ----
        int lx0 = px(0.020), ly0 = py(0.122), lx1 = px(0.358), ly1 = py(0.873);
        chatX0 = lx0;
        chatY0 = ly0;
        chatX1 = lx1;
        chatY1 = ly1;
        drawPanel(gg, lx0, ly0, lx1, ly1);
        chatRegion.render(tg, lx0, ly0, lx1, ly1, nowMs, model);

        // ---- action bar (region 6) ----
        int ax0 = px(0.020), ay0 = py(0.875), ax1 = px(0.358), ay1 = py(0.988);
        drawPanel(gg, ax0, ay0, ax1, ay1);
        actionBar.render(tg, ax0, ay0, ax1, ay1, nowMs, model, mouseX, mouseY);

        // ---- right column: offer panel (region 7+8) ----
        int rx0 = px(0.370), ry0 = py(0.122), rx1 = px(0.998), ry1 = py(0.855);
        drawPanel(gg, rx0, ry0, rx1, ry1);
        // region 7 title strip
        int rty = ry0 + 9;
        AnimRenderOps.fill(gg, rx0, ry0, rx1, rty, TerminalPalette.TITLE);
        Component offerTitle = Component.translatable("csgobox.terminal.offer.title");
        int offerTitleW = Math.round(font.width(offerTitle.getString()) * 0.47F)
                + Math.round(0.6F * (offerTitle.getString().length() - 1));
        RenderFontTool.drawSpacedText(gg, font, offerTitle.getString(),
                rx0 + 4, ry0 + 2, 0.6F, 0.47F, TerminalPalette.TEXT);
        // previewVisible: the 3D offer preview would occlude anything drawn
        // after it (PIP composites post-frame), so drop it under modal layers
        offerRegion.render(tg, rx0, rty, rx1, ry1, nowMs, model, player, mouseX, mouseY,
                !confirmDialog.isOpen());

        // ---- bottom row (region 9+10+11) ----
        int bx0 = px(0.370), by0 = py(0.875), bx1 = px(0.998), by1 = py(0.988);
        drawPanel(gg, bx0, by0, bx1, by1);
        bottomRow.render(tg, bx0, by0, bx1, by1, nowMs, model, player, terminalName);

        // ---- trade-confirm dialog (modal overlay) ----
        confirmDialog.render(tg, width, height, player);
        renderIntroFade(gg);
        if (glitchActive) {
            TerminalGlitchOverlay.render(tg, width, height, glitchTicks,
                    glitchDeal ? TerminalGlitchPattern.Variant.DEAL
                            : TerminalGlitchPattern.Variant.FAILED);
        }
    }

    /** Deal accepted (CLOSED) or all rounds rejected (FAILED) starts the shatter. */
    private void checkTerminalEnd() {
        NegotiationModel.Status status = model.status();
        if (!stateReceived || status == observedStatus) {
            return;
        }
        if (observedStatus != NegotiationModel.Status.IDLE
                && (status == NegotiationModel.Status.CLOSED
                    || status == NegotiationModel.Status.FAILED)) {
            glitchActive = true;
            glitchTicks = 0;
            glitchDeal = status == NegotiationModel.Status.CLOSED;
        }
        observedStatus = status;
    }

    /** Black overlay fading out over the first ticks after opening. */
    private void renderIntroFade(GuiGraphicsExtractor gg) {
        if (this.introTicks >= INTRO_FADE_TICKS) {
            return;
        }
        float p = Easing.smoothstep(0F, 1F, Math.min(1F, this.introTicks / (float) INTRO_FADE_TICKS));
        int alpha = Math.round(255F * (1F - p));
        AnimRenderOps.fill(gg, 0, 0, this.width, this.height, ColorTools.withAlpha(0xFF000000, alpha));
    }

    /** FormattedCharSequence wrapper for plain strings. */
    private static FormattedCharSequence fcs(String s) {
        return FormattedCharSequence.forward(s, Style.EMPTY);
    }

    private void drawPanel(GuiGraphicsExtractor gg, int x0, int y0, int x1, int y1) {
        AnimRenderOps.fill(gg, x0 - 2, y0 - 2, x1 + 2, y1 + 2, TerminalPalette.FRAME);
        AnimRenderOps.fill(gg, x0, y0, x1, y1, 0xFF17191C);
    }

    // ---- close button rect (for hit-testing) ----
    private int closeX, closeY, closeW, closeH;
    // last-known pointer position (Screen has no mouse fields in 26.x)
    private int mouseX, mouseY;
    // chat panel rect (region 4+5, for wheel hit-testing)
    private int chatX0, chatY0, chatX1, chatY1;

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (glitchActive) {
            return true;
        }
        this.mouseX = (int) event.x();
        this.mouseY = (int) event.y();
        long now = worldNowMs();
        if (confirmDialog.isOpen()) {
            TerminalConfirmDialog.Hit hit = confirmDialog.mouseDown(mouseX, mouseY, now);
            if (hit == TerminalConfirmDialog.Hit.CONFIRM) {
                sendBuyRequest(now);
            } else if (hit == TerminalConfirmDialog.Hit.CANCEL) {
                confirmDialog.close();
                model.dealerReconsider(now);
            }
            return true;
        }
        // Same 8x8 rect (+1px halo) as the hover highlight — the old 6x6 test
        // dropped clicks on the highlighted edge pixels.
        if (mouseX >= closeX - 1 && mouseX <= closeX + closeW + 1
                && mouseY >= closeY - 1 && mouseY <= closeY + closeH + 1) {
            onClose();
            return true;
        }
        int capBeforeClick = model.cap();
        if (actionBar.mouseDown(mouseX, mouseY, now, model, tg)) {
            if (model.cap() != capBeforeClick) {
                preferredCap = model.cap();
            }
            return true;
        }
        if (offerRegion.mouseDown(mouseX, mouseY, this, tg)) {
            return true;
        }
        if (chatRegion.mouseDown(mouseX, mouseY, this, tg)) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.mouseX = (int) event.x();
        this.mouseY = (int) event.y();
        if (confirmDialog.isOpen()) {
            offerRegion.mouseUp();
            return true;
        }
        long now = worldNowMs();
        TerminalActionBar.Fired fired = actionBar.mouseUp(mouseX, mouseY, now);
        if (fired == TerminalActionBar.Fired.ACCEPT) {
            playLongPressSound();
            NegotiationModel.Offer offer = model.pending();
            if (offer != null) {
                confirmDialog.open(TerminalOfferItems.itemFor(offer),
                        TerminalOfferItems.priceFor(offer),
                        TerminalOfferItems.basePriceFor(offer), offer.wearVal());
            }
        } else if (fired == TerminalActionBar.Fired.REJECT) {
            playLongPressSound();
            model.rejectNow(now);
            sendRejectRequest(model.round());
        }
        offerRegion.mouseUp();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        this.mouseX = (int) event.x();
        this.mouseY = (int) event.y();
        if (offerRegion.mouseDragged(mouseX, mouseY)) {
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= chatX0 && mouseX <= chatX1 && mouseY >= chatY0 && mouseY <= chatY1) {
            chatRegion.scrolled(scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (glitchActive) {
            return true;
        }
        if (event.key() == 256) { // GLFW_KEY_ESCAPE
            if (actionBar.isOpen()) {
                actionBar.close(); // the cap dropdown closes first, not the screen
                return true;
            }
            if (confirmDialog.isOpen()) {
                if (confirmDialog.isWaiting()) {
                    return true; // buy request in flight — never cancel mid-trade
                }
                long now = worldNowMs();
                confirmDialog.close();
                model.dealerReconsider(now);
                return true;
            }
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    /** Sends the buy request for the offer currently shown in the dialog. */
    private void sendBuyRequest(long now) {
        NegotiationModel.Offer offer = model.pending();
        if (offer == null) {
            confirmDialog.close();
            return;
        }
        this.buyRequestId = System.nanoTime();
        this.buySentAtMs = now;
        confirmDialog.setWaiting();
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            conn.send(new ServerboundCustomPayloadPacket(new PacketTerminalBuy(
                    buyRequestId, terminalStack, TerminalOfferItems.itemFor(offer),
                    offer.wearVal(), offer.round())));
        } else {
            confirmDialog.close();
            model.dealerReconsider(now);
        }
    }

    /** Tells the server the current round was rejected (server commits the advance). */
    private void sendRejectRequest(int round) {
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            conn.send(new ServerboundCustomPayloadPacket(new PacketTerminalReject(round)));
        }
    }

    /** Pins the session to the view we leave, so a reopen resumes identically. */
    private void syncCloseState() {
        if (closeSynced || !stateReceived) {
            return;
        }
        closeSynced = true;
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn == null) {
            return;
        }
        long pendingAtMs = 0L;
        NegotiationModel.OfferEntry lastOffer = model.lastOfferEntry();
        if (lastOffer != null) {
            pendingAtMs = lastOffer.atMs();
        }
        conn.send(new ServerboundCustomPayloadPacket(new PacketTerminalClose(
                terminalUid, model.round(), model.pending() != null,
                pendingAtMs, model.cap())));
    }

    /** Server verdict for the pending buy request. */
    public void onBuyResult(long requestId, int result, ItemStack givenItem) {
        if (requestId != buyRequestId || !confirmDialog.isOpen()) {
            return;
        }
        confirmDialog.close();
        long now = worldNowMs();
        if (result == PacketTerminalBuyResult.RESULT_SUCCESS) {
            model.acceptNow(now);
        } else if (result == PacketTerminalBuyResult.RESULT_INSUFFICIENT) {
            model.dealerReconsider(now);
            model.addSystem("csgobox.terminal.sys.poor", now);
        } else {
            model.dealerReconsider(now);
            model.addSystem("csgobox.terminal.sys.invalid", now);
        }
    }

    /**
     * Re-shown after the "检视" sub-screen closes (setScreen(previousScreen)):
     * the constructor does not run again, so restore the singleton and re-send
     * the open packet to re-pin the server-side OPEN_UID binding (removed()
     * already sent the implicit close). A plain first show / resize is a no-op.
     */
    @Override
    public void init() {
        super.init();
        OPEN_INSTANCE = this;
        if (rearmOnShow) {
            rearmOnShow = false;
            closeSynced = false;
            stateReceived = false;
            requestId = System.nanoTime();
            openSentAtMs = worldNowMs();
            sendOpen();
        }
    }

    @Override
    public void onClose() {
        syncCloseState();
        if (OPEN_INSTANCE == this) {
            OPEN_INSTANCE = null;
        }
        actionBar.close();
        confirmDialog.close();
        super.onClose();
    }

    @Override
    public void removed() {
        // setScreen() replacement / death only calls removed(), never
        // onClose() — clear the stale singleton so late buy results are dropped.
        syncCloseState();
        if (OPEN_INSTANCE == this) {
            OPEN_INSTANCE = null;
        }
        rearmOnShow = stateReceived;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- terminal UI sound feedback ----

    /** Item-pop when a new offer card is revealed — respects the open volume. */
    private void playItemPop(Player player) {
        float vol = 1.0F;
        if (vol > 0) {
            player.playSound(ModSounds.TERMINAL_ITEM_POP.get(), vol * 10F, 1F);
        }
    }

    /** Long-press capsule fired (accept / reject) — respects the open volume. */
    private void playLongPressSound() {
        if (this.minecraft != null && this.minecraft.player != null) {
            float vol = 1.0F;
            if (vol > 0) {
                this.minecraft.player.playSound(ModSounds.TERMINAL_LONG_PRESS.get(), vol * 10F, 1F);
            }
        }
    }
}
