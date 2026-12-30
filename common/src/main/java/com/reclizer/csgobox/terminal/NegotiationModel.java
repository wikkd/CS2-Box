package com.reclizer.csgobox.terminal;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Terminal negotiation state machine (HTML prototype design/terminal-chat.html):
 * 5-round script with a dealer typing window, accept/reject busy locks and a
 * generation token so a restarted negotiation invalidates stale timings.
 *
 * <pre>
 *   IDLE --presentRound--> TYPING --(1100ms)--> PENDING
 *        PENDING --acceptNow--> ACCEPT_BUSY --(0ms)--> CLOSED (next tick)
 *        PENDING --rejectNow--> REJECT_BUSY --(450ms)--> round&lt;roundCap ? TYPING(round+1) : FAILED
 * </pre>
 *
 * <p>The regular script is {@link #MAX_ROUNDS} rounds; a server session may
 * unlock one extra {@link #BONUS_ROUND} when the pity rule in
 * {@link TerminalBonusRule} fires, so {@code roundCap} can be 5 or 6.</p>
 *
 * Pure Java (no MC imports — CONSTRAINT-001). Drive with {@link #tick(long)}
 * every frame using the client clock; state transitions take timestamps so
 * they are independent of tick rate.
 */
public final class NegotiationModel {

    public enum Status { IDLE, TYPING, PENDING, ACCEPT_BUSY, REJECT_BUSY, CLOSED, FAILED }

    /** A stable per-round offer (generated once when the round becomes PENDING). */
    public record Offer(int round, int skinIdx, float wearVal, int style, int no, int pattern,
                        boolean finalRound) {
    }

    /**
     * Serialisable negotiation state — server sessions and reopen restore.
     * {@code countdownDeadlineMs} is an ABSOLUTE deadline on the world clock
     * (world game ticks × 50): it advances only while the world runs, so a
     * server stop / crash never grants free time and offline time never counts.
     */
    public record Snapshot(int round, Status status, long generation, int cap, long countdownDeadlineMs,
                           Offer pending, List<Object> history) {
    }

    /** Dealer chat line (bubble). */
    public record LineEntry(int round, String textKey, long atMs) {
    }

    /**
     * System bubble (已接受 / 已拒绝 / 谈判破裂). {@code args} optionally
     * carries translatable placeholders (e.g. the terminal owner's name in the
     * "locked" refusal) — null means "no args" and the client falls back to
     * its default single-arg behaviour.
     */
    public record SystemEntry(String textKey, boolean failed, long atMs, String[] args) {
        public SystemEntry(String textKey, boolean failed, long atMs) {
            this(textKey, failed, atMs, null);
        }
    }

    /** Offer card appended when the round becomes PENDING. */
    public record OfferEntry(Offer offer, long atMs, int status) {
    }

    // ---- offer card status ----

    public static final int OFFER_PENDING = 0, OFFER_REJECTED = 1, OFFER_ACCEPTED = 2;

    // ---- script (HTML LINES / SKINS / ROUNDS) ----

    public static final int MAX_ROUNDS = 5;
    /** Optional pity offer after the regular script (see {@link TerminalBonusRule}). */
    public static final int BONUS_ROUND = 6;
    /** Dealer line for the bonus sixth offer. */
    public static final String LINE_BONUS = "csgobox.terminal.line.bonus";
    /** Dealer line pool: 5 classic script lines plus the arms-dealer quips. */
    public static final String[] LINES = {
            "csgobox.terminal.line.0",
            "csgobox.terminal.line.1",
            "csgobox.terminal.line.2",
            "csgobox.terminal.line.3",
            "csgobox.terminal.line.4",
            "csgobox.terminal.line.5",
            "csgobox.terminal.line.6",
            "csgobox.terminal.line.7",
            "csgobox.terminal.line.8",
            "csgobox.terminal.line.9",
            "csgobox.terminal.line.10",
            "csgobox.terminal.line.11",
    };
    public static final int[] ROUND_SKIN = {0, 2, 1, 2, 0};

    /** Offer price in whole Armory Points (no decimals — the mod's currency). */
    public static final String[] SKIN_PRICE = {"22", "16", "16"};
    /** Dealer line when the player cancels a trade or lacks Armory Points. */
    public static final String LINE_RECONSIDER = "csgobox.terminal.line.reconsider";
    /**
     * Five rarity tier keys, indexed by the box grade (1..5) exactly as
     * {@code BoxGrades.gradeLevel} defines them: 消费级/工业级/军规级/受限级/保密级.
     * The terminal samples real box items, so the displayed tier must match
     * the box's own tiering (not the CS2 5-tier ladder) to stay consistent
     * with box opening, JEI and the grade advancements.
     */
    public static final String[] RARITY_TIER_KEYS = {
            "consumer", "industrial", "mil_spec", "restricted", "classified"
    };

    /** Rarity tier key for a box grade (1..5, clamped). */
    public static String rarityKeyForGrade(int grade) {
        return RARITY_TIER_KEYS[Math.max(0, Math.min(grade - 1, RARITY_TIER_KEYS.length - 1))];
    }
    // ---- timings ----

    public static final long TYPING_MS = 1100L;
    public static final long ACCEPT_BUSY_MS = 0L;
    public static final long REJECT_BUSY_MS = 450L;
    /** Countdown start: 3 hours. */
    public static final long COUNT_INITIAL_MS = 3L * 3600L * 1000L;

    /** Chat history cap — a client spamming "insufficient points" must never
     *  grow a session's history (and the world save with it) without bound. */
    public static final int HISTORY_CAP = 256;

    // ---- cap ----

    /**
     * Selector value meaning "no cap" (a display preference in the action
     * bar). The priced tiers themselves are no longer a constant here: they
     * are derived from {@code config/csbox/_prices.json} by
     * {@link com.reclizer.csgobox.box.QuoteCaps} and published through
     * {@link com.reclizer.csgobox.box.PriceTableRegistry#quoteCaps()}, so the
     * selector follows the server's actual economy. Validation of a reported
     * cap lives in {@code PriceTableRegistry#isAllowedQuoteCap(int)} (unlimited
     * is always legal, anything else must be a current tier).
     */
    public static final int CAP_UNLIMITED = com.reclizer.csgobox.box.QuoteCaps.UNLIMITED;

    // ---- region 11 collection strip (HTML DOT_GROUPS) ----

    /** Dot groups: colour + fill pattern (1 = filled, 0 = hollow). */
    public static final DotGroup[] DOT_GROUPS = {
            new DotGroup(0xFF4B69FF, new int[]{1, 0, 1, 0, 1, 0, 0, 0}),
            new DotGroup(0xFF8847FF, new int[]{1, 0, 0, 0, 0, 0}),
            new DotGroup(0xFFC93CD6, new int[]{1, 1, 0}),
            new DotGroup(0xFFDE4B4B, new int[]{0, 0}),
            new DotGroup(0xFFE5C558, new int[]{0}),
    };

    /** A dot group in the collection strip. */
    public static final class DotGroup {
        public final int color;
        public final int[] pattern;

        public DotGroup(int color, int[] pattern) {
            this.color = color;
            this.pattern = pattern;
        }
    }

    // ---- state ----

    private final List<Object> history = new ArrayList<>();
    private final Random rnd = new Random(new SecureRandom().nextLong());
    private OfferSource offerSource;
    private Status status = Status.IDLE;
    private int round = 0;
    private long roundStartMs;
    private long statusSinceMs;
    private long generation = 0;
    private int cap = CAP_UNLIMITED;
    /**
     * Absolute deadline on the world clock. {@link Long#MAX_VALUE} until
     * {@link #start(long)} / {@link #restore(Snapshot, long)} arms it, so a
     * freshly constructed (never-started) model can never be mistaken for an
     * already-expired one — the GUI may tick it for a few frames before the
     * server state arrives. {@link #COUNT_INITIAL_MS} is a DURATION, not an
     * absolute clock value, so it must never be used as the default here.
     */
    private long countdownDeadlineMs = Long.MAX_VALUE;
    /** v2.x per-box overrides (0 = built-in defaults); server-side only —
     *  round COUNTDOWN_ARM ticks and the round markers stay MAX_ROUNDS
     *  sized on the client (a shorter session just leaves markers idle). */
    private int roundCap = MAX_ROUNDS;
    private long timeoutMs = COUNT_INITIAL_MS;
    private long lastTickMs;
    private Offer pending;
    /** Dealer lines for this session's rounds: unique picks from {@link #LINES}. */
    private final int[] roundLine = new int[BONUS_ROUND];

    // ---- lifecycle ----

    public NegotiationModel() {
        // Restore-only instances (reopen resume) still get a valid per-session line order.
        shuffleRoundLine();
    }

    /** Start a fresh negotiation (generation token invalidates stale state). */
    /** v2.x per-box negotiation params; call BEFORE {@link #start(long)}. */
    public void setParams(int roundCap, long timeoutMs) {
        if (roundCap > 0) {
            this.roundCap = Math.min(roundCap, MAX_ROUNDS);
        }
        if (timeoutMs > 0L) {
            this.timeoutMs = timeoutMs;
        }
    }

    /** Server-only: unlock the pity sixth offer for this negotiation. Call before {@link #start(long)}. */
    public void extendToBonusRound() {
        this.roundCap = Math.max(this.roundCap, BONUS_ROUND);
    }

    /** Highest round index this model can present (roundCap may be 5 or 6). */
    private int maxAllowedRound() {
        return Math.max(MAX_ROUNDS, roundCap);
    }

    public void start(long nowMs) {
        shuffleRoundLine();
        generation++;
        history.clear();
        status = Status.IDLE;
        round = 0;
        pending = null;
        cap = CAP_UNLIMITED;
        countdownDeadlineMs = nowMs + timeoutMs;
        lastTickMs = nowMs;
        presentRound(nowMs);
    }

    /** Draw MAX_ROUNDS unique line indices from {@link #LINES} (Fisher-Yates partial shuffle). */
    private void shuffleRoundLine() {
        int[] idx = new int[LINES.length];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = i;
        }
        for (int i = idx.length - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            int t = idx[i];
            idx[i] = idx[j];
            idx[j] = t;
        }
        System.arraycopy(idx, 0, roundLine, 0, BONUS_ROUND);
    }

    /** Replace the whole state with a server-provided snapshot (reopen resume). */
    public void restore(Snapshot snap, long nowMs) {
        history.clear();
        history.addAll(snap.history());
        while (history.size() > HISTORY_CAP) {
            history.remove(0);
        }
        status = snap.status();
        round = snap.round();
        // The snapshot payload does not carry roundCap; a session whose offer
        // source has a sixth offer unlocks the bonus round on restore (server
        // reload and client reopen alike).
        if (offerSource != null && offerSource.offerFor(BONUS_ROUND) != null) {
            this.roundCap = Math.max(this.roundCap, BONUS_ROUND);
        }
        generation = snap.generation();
        cap = snap.cap();
        countdownDeadlineMs = snap.countdownDeadlineMs();
        pending = snap.pending();
        // A PENDING restore proves the typing window already elapsed; keep the
        // buy/reject gate passable immediately (matches the in-memory syncClose
        // behaviour) instead of bouncing for another typing window after a
        // server restart. TYPING restores replay the animation, so they reset.
        roundStartMs = nowMs - (status == Status.PENDING ? TYPING_MS : 0L);
        statusSinceMs = nowMs;
        lastTickMs = nowMs;
    }

    /** Append a history entry, dropping the oldest when the cap is exceeded. */
    private void appendHistory(Object entry) {
        history.add(entry);
        if (history.size() > HISTORY_CAP) {
            history.remove(0);
        }
    }

    /** Full state snapshot for server sessions / reopen transport. */
    public Snapshot snapshot() {
        return new Snapshot(round, status, generation, cap, countdownDeadlineMs,
                pending, List.copyOf(history));
    }

    /** Advance the machine for the given client clock. */
    public void tick(long nowMs) {
        tickServer(nowMs);
        switch (status) {
            case TYPING -> {
                if (nowMs - roundStartMs >= TYPING_MS) {
                    becomePending(nowMs);
                }
            }
            case ACCEPT_BUSY -> {
                if (nowMs - statusSinceMs >= ACCEPT_BUSY_MS) {
                    status = Status.CLOSED;
                    statusSinceMs = nowMs;
                }
            }
            case REJECT_BUSY -> {
                if (nowMs - statusSinceMs >= REJECT_BUSY_MS) {
                    if (round < roundCap) {
                        presentRound(nowMs);
                    } else {
                        status = Status.FAILED;
                        statusSinceMs = nowMs;
                        appendHistory(new SystemEntry("csgobox.terminal.sys.failed", true, nowMs));
                    }
                }
            }
            default -> {
            }
        }
    }

    /**
     * Server-side clock (driven by the vanilla server tick, once per second):
     * checks the absolute deadline and expires the negotiation — never the
     * round transitions, because the client owns the typing/offer-reveal
     * animation. {@code nowMs} must be the WORLD clock (game ticks × 50), so
     * the countdown follows world running time and pauses/stops with the world.
     * When the deadline passes the negotiation expires (dealer leaves), which
     * also releases the terminal session lock on the server.
     *
     * @return true when the deadline just passed and the negotiation expired
     */
    public boolean tickServer(long nowMs) {
        // A never-started model (round 0, e.g. a client screen ticking a few
        // frames before the server state packet restores it) has no deadline
        // yet and must never "expire": there is no offer to mark and no lock
        // to release. Expiring it would also try to build a round-0 offer.
        if (status == Status.CLOSED || status == Status.FAILED || round < 1) {
            return false;
        }
        lastTickMs = nowMs;
        if (nowMs >= countdownDeadlineMs) {
            expire(nowMs);
            return true;
        }
        return false;
    }

    /** Timeout: the dealer left before a deal — session-wide, releases the lock. */
    private void expire(long nowMs) {
        status = Status.FAILED;
        statusSinceMs = nowMs;
        pending = null;
        ensureOfferEntry(nowMs);
        appendHistory(new SystemEntry("csgobox.terminal.sys.timeout", true, nowMs));
    }

    /** Accept the current offer (only valid while PENDING — typing window lock). */
    public void acceptNow(long nowMs) {
        if (status != Status.PENDING) {
            return;
        }
        status = Status.ACCEPT_BUSY;
        statusSinceMs = nowMs;
        markOfferStatus(OFFER_ACCEPTED);
        appendHistory(new SystemEntry("csgobox.terminal.sys.accepted", false, nowMs));
    }

    /** Reject the current offer (only valid while PENDING). */
    public void rejectNow(long nowMs) {
        if (status != Status.PENDING) {
            return;
        }
        status = Status.REJECT_BUSY;
        statusSinceMs = nowMs;
        markOfferStatus(OFFER_REJECTED);
        appendHistory(new SystemEntry("csgobox.terminal.sys.rejected", false, nowMs));
    }

    /**
     * Server-authoritative reject: the server never watches the client's
     * typing window, so unlike {@link #rejectNow} this advances unconditionally
     * to the next round (or FAILED on round 5).
     */
    public void rejectForced(long nowMs) {
        status = Status.REJECT_BUSY;
        statusSinceMs = nowMs;
        pending = null;
        ensureOfferEntry(nowMs);
        markOfferStatus(OFFER_REJECTED);
        appendHistory(new SystemEntry("csgobox.terminal.sys.rejected", false, nowMs));
        if (round < roundCap) {
            presentRound(nowMs);
            // The legit client plays REJECT_BUSY (450ms) + TYPING (1100ms) before
            // the next offer is revealed; shift the server's round start by the
            // busy duration so the buy/reject gate only opens at the real reveal
            // time, not 450ms early.
            roundStartMs += REJECT_BUSY_MS;
        } else {
            status = Status.FAILED;
            statusSinceMs = nowMs;
            appendHistory(new SystemEntry("csgobox.terminal.sys.failed", true, nowMs));
        }
    }

    /** Server-authoritative buy success — the negotiation is finished. */
    public void buyForced(long nowMs) {
        status = Status.CLOSED;
        statusSinceMs = nowMs;
        pending = null;
        ensureOfferEntry(nowMs);
        markOfferStatus(OFFER_ACCEPTED);
        appendHistory(new SystemEntry("csgobox.terminal.sys.accepted", false, nowMs));
    }

    /**
     * Apply the client's on-close view so a reopen resumes at the exact same
     * round/status (TYPING vs PENDING) instead of replaying the typing window.
     */
    public void syncClose(int round, boolean pendingVisible, long pendingAtMs, int cap, long nowMs) {
        if (status == Status.CLOSED || status == Status.FAILED) {
            return;
        }
        if (round < 1 || round > maxAllowedRound()) {
            return;
        }
        this.round = round;
        this.status = pendingVisible ? Status.PENDING : Status.TYPING;
        this.pending = pendingVisible ? currentOffer() : null;
        // The countdown is server-authoritative (tickServer) — never overwritten
        // from the client, otherwise a reopen would resurrect expired time.
        this.cap = cap;
        // A PENDING close means the typing window already elapsed on the
        // client (1100ms animation), so the server's round-start must stay
        // untouched — resetting it would make a reopen+instant buy/reject
        // bounce off the TYPING_MS gate for another 1.1s. A TYPING close
        // (pendingVisible=false) resets it because the client replays the
        // typing animation on reopen. A crafted close(pending=true) inside
        // the window cannot cheat: the deadline and buy/reject gates keep
        // using the ORIGINAL roundStartMs, so the 1100ms still applies.
        if (!pendingVisible) {
            roundStartMs = nowMs;
        }
        statusSinceMs = nowMs;
        if (pendingVisible && this.pending != null && !hasOfferEntryFor(round)) {
            // The client-reported offer timestamp is display-only; clamp it
            // into [0, nowMs] so a crafted huge value never poisons history.
            long atMs = Math.max(0L, Math.min(pendingAtMs, nowMs));
            appendHistory(new OfferEntry(this.pending, atMs, OFFER_PENDING));
        }
    }

    /** Provider for the offer of a round — server sessions supply pre-sampled offers. */
    public interface OfferSource {
        Offer offerFor(int round);
    }

    public void setOfferSource(OfferSource source) {
        this.offerSource = source;
    }

    /** Dealer chat line: "think it over" — keeps the current offer pending. */
    public void dealerReconsider(long nowMs) {
        appendHistory(new LineEntry(Math.max(1, round), LINE_RECONSIDER, nowMs));
    }

    /** Add a plain system bubble (e.g. insufficient Armory Points). */
    public void addSystem(String textKey, long nowMs) {
        appendHistory(new SystemEntry(textKey, false, nowMs));
    }

    // ---- accessors ----

    public Status status() {
        return status;
    }

    public int round() {
        return round;
    }

    /** World-clock ms when the current round was presented (pacing gate). */
    public long roundStartMs() {
        return roundStartMs;
    }

    /** World-clock ms when the negotiation expires (buy/reject gate). */
    public long countdownDeadlineMs() {
        return countdownDeadlineMs;
    }

    public long generation() {
        return generation;
    }

    public int cap() {
        return cap;
    }

    public void setCap(int cap) {
        this.cap = cap;
    }

    /** Remaining countdown at the last clock input — display only, the server expiry is deadline-based. */
    public long countdownRemainingMs() {
        return Math.max(0L, countdownDeadlineMs - lastTickMs);
    }

    public Offer pending() {
        return pending;
    }

    /** Last offer card entry, or null. */
    public OfferEntry lastOfferEntry() {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i) instanceof OfferEntry oe) {
                return oe;
            }
        }
        return null;
    }

    /** Chat history snapshot (immutable). */
    public List<Object> history() {
        return List.copyOf(history);
    }

    /** Counter label for region 6: lang key + translatable args. */
    public CounterLabel counterLabel(int price) {
        return switch (status) {
            case CLOSED -> new CounterLabel("csgobox.terminal.counter.done");
            case FAILED -> new CounterLabel("csgobox.terminal.counter.failed");
            case IDLE -> new CounterLabel("csgobox.terminal.counter.wait");
            default -> pending == null
                    ? new CounterLabel("csgobox.terminal.counter.preparing")
                    : new CounterLabel("csgobox.terminal.counter.offer", round, "¥" + price);
        };
    }

    /** Lang key plus translatable args (platform renders via Component). */
    public record CounterLabel(String key, Object... args) {
    }

    // ---- internals ----

    private void markOfferStatus(int status) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i) instanceof OfferEntry oe) {
                history.set(i, new OfferEntry(oe.offer(), oe.atMs(), status));
                return;
            }
        }
    }

    private boolean hasOfferEntryFor(int targetRound) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i) instanceof OfferEntry oe && oe.offer().round() == targetRound) {
                return true;
            }
        }
        return false;
    }

    /** The server's model never ticks, so an offer card may be missing — add it. */
    private void ensureOfferEntry(long nowMs) {
        if (round < 1 || round > maxAllowedRound()) {
            // No valid round — nothing to build an offer card for (a fresh
            // model must never turn round 0 into a card / crash on ROUND_SKIN).
            return;
        }
        if (!hasOfferEntryFor(round)) {
            Offer offer = currentOffer();
            if (offer != null) {
                appendHistory(new OfferEntry(offer, nowMs, OFFER_PENDING));
            }
        }
    }

    private void presentRound(long nowMs) {
        round++;
        status = Status.TYPING;
        roundStartMs = nowMs;
        statusSinceMs = nowMs;
        pending = null;
        appendHistory(new LineEntry(round,
                round == BONUS_ROUND ? LINE_BONUS : LINES[roundLine[round - 1]], nowMs));
    }

    private void becomePending(long nowMs) {
        status = Status.PENDING;
        statusSinceMs = nowMs;
        Offer offer = currentOffer();
        pending = offer;
        appendHistory(new OfferEntry(offer, nowMs, OFFER_PENDING));
    }

    private Offer currentOffer() {
        if (round < 1 || round > maxAllowedRound()) {
            // No offer exists outside a scripted round; callers must skip null.
            return null;
        }
        if (pending != null && pending.round() == round) {
            return pending;
        }
        if (offerSource != null) {
            Offer offered = offerSource.offerFor(round);
            if (offered != null) {
                return offered;
            }
        }
        int skinIdx = ROUND_SKIN[(round - 1) % ROUND_SKIN.length];
        // Wear is rolled the same way as box opening: uniform 0..1, server
        // authoritative in real sessions (this fallback only guards paths
        // without an offer source).
        float wearVal = rnd.nextFloat();
        boolean finalRound = round == roundCap;
        return new Offer(round, skinIdx, wearVal,
                rnd.nextInt(5),                    // style 0..4 (style.* keys)
                1000 + rnd.nextInt(900),           // serial no
                rnd.nextInt(1000),                 // pattern
                finalRound);
    }
}
