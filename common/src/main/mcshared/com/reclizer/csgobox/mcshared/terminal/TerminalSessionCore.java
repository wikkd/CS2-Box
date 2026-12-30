package com.reclizer.csgobox.mcshared.terminal;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.PriceRange;
import com.reclizer.csgobox.logic.OddsCalculator;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.terminal.TerminalBonusRule;
import com.reclizer.csgobox.terminal.TerminalStockManager;
import com.reclizer.csgobox.terminal.TierStockManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The terminal "lock": one server-side negotiation per (player, box type)
 * that survives closing the screen. The wrapped {@link NegotiationModel}
 * owns the round/status/chat history and is the same state machine the
 * client renders; this class only adds the authoritative item data (one
 * sampled offer + actual item per round, plus the region-10 slot item).
 *
 * <p>The lock releases itself when the negotiation finishes: a completed
 * buy ({@code CLOSED}) or all rejected rounds ({@code FAILED}) — the next
 * open then starts a fresh negotiation with newly sampled items.</p>
 *
 * <p>When the regular rounds end with a streak of high-wear, low-grade
 * offers, {@link TerminalBonusRule} may add a sixth, upgraded offer with
 * lower wear and a strictly higher grade.</p>
 *
 * <p>2026-11-29 terminal-logic sink: moved verbatim from the eight platform
 * {@code TerminalSession} copies. The box id is a String here (the id type
 * name differs per era: Identifier on 26.x, ResourceLocation elsewhere) —
 * the platform facade re-parses it for its own public surface. The box
 * definition is consumed through {@link TerminalBoxView}, implemented by
 * the platform record.</p>
 */
public final class TerminalSessionCore {

    /**
     * Uid prefix for negotiations opened through an NPC (arms-dealer
     * villager) instead of a terminal item. Item uids are random stamps on
     * the stack; villager uids encode the entity UUID so the same villager
     * resumes the same session and can never collide with an item uid.
     */
    public static final String VILLAGER_UID_PREFIX = "villager:";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /** Stable villager negotiation uid for an entity UUID. */
    public static String villagerUid(java.util.UUID villagerId) {
        return VILLAGER_UID_PREFIX + villagerId;
    }

    /** True when the uid belongs to a villager-initiated (non-item) session. */
    public static boolean isVillagerUid(String uid) {
        return uid != null && uid.startsWith(VILLAGER_UID_PREFIX);
    }

    private final String playerUuid;
    private final String uid;
    private final String boxId;
    private final NegotiationModel model;
    private final Map<Integer, TerminalRoundData> rounds = new LinkedHashMap<>();
    private final ItemStack sessionItem;

    private TerminalSessionCore(String playerUuid, String uid, String boxId, NegotiationModel model,
                                Map<Integer, TerminalRoundData> rounds, ItemStack sessionItem) {
        this.playerUuid = playerUuid;
        this.uid = uid;
        this.boxId = boxId;
        this.model = model;
        this.rounds.putAll(rounds);
        this.sessionItem = sessionItem;
    }

    /**
     * Sample a fresh negotiation for the box: rounds 1..5 (+ optional pity
     * round 6) + the slot item.
     * {@code nowMs} is the WORLD clock (game ticks × 50) — the countdown
     * deadline lives on the world clock so it expires only while the world
     * runs (see {@link NegotiationModel#start(long)}).
     */
    public static TerminalSessionCore create(String playerUuid, String uid, String boxId,
                                             TerminalBoxView def, long nowMs) {
        // v2.0.1: a stock-limited terminal that is sold out offers nothing —
        // the screen shows an empty (unconfigured-like) state and the buy
        // handler keeps refusing while the stock stays exhausted.
        if (!TerminalStockManager.available(boxId, def.stock())) {
            return null;
        }
        // v2.x tier stock: exhausted tiers are excluded at sampling time
        // (sampleItem checks TierStockManager.offerable).

        // v2.0.1: no grade default price fallback anymore — only items with
        // an entry in _prices.json are sellable. A box without any priced
        // item is treated like an unconfigured terminal (empty state).
        if (!hasPricedItems(def)) {
            return null;
        }
        Random rnd = new Random(SECURE_RANDOM.nextLong());
        Map<Integer, TerminalRoundData> sampled = new LinkedHashMap<>();
        int regularRounds = Math.max(1, Math.min(def.effectiveRounds(), NegotiationModel.MAX_ROUNDS));
        for (int r = 1; r <= NegotiationModel.MAX_ROUNDS; r++) {
            int skinIdx = NegotiationModel.ROUND_SKIN[r - 1];
            NegotiationModel.Offer offer = new NegotiationModel.Offer(
                    r, skinIdx, rnd.nextFloat(),
                    rnd.nextInt(5),                    // style 0..4 (style.* keys)
                    1000 + rnd.nextInt(900),           // serial no
                    rnd.nextInt(1000),                 // pattern
                    false);                            // final flag set after the pity roll
            Sample sample = sampleItem(boxId, def, 1 + rnd.nextInt(5), rnd);
            if (sample == null) {
                continue; // defensive: create's pre-check guarantees one priced item
            }
            sampled.put(r, new TerminalRoundData(r, offer, sample.item(), sample.grade(), sample.price()));
        }
        // Pity rule: consecutive high-wear, low-grade offers at the tail of
        // the regular script may unlock a sixth, upgraded offer. Only the
        // full five-round script applies — BONUS_ROUND is pinned to round 6,
        // so a shorter configured script would otherwise leak rounds 4..5.
        TerminalBonusRule.Streak streak = regularRounds == NegotiationModel.MAX_ROUNDS
                ? TerminalBonusRule.trailingStreak(
                        regularRounds,
                        r -> {
                            TerminalRoundData rd = sampled.get(r);
                            return rd == null ? 0F : rd.offer().wearVal();
                        },
                        r -> {
                            TerminalRoundData rd = sampled.get(r);
                            return rd == null ? 0 : rd.grade();
                        })
                : null;
        boolean bonus = TerminalBonusRule.shouldTrigger(streak, rnd);
        if (bonus) {
            Sample bonusSample = sampleBonusItem(boxId, def, streak, rnd);
            if (bonusSample == null) {
                // No higher-grade priced & offerable item exists — never promise
                // an upgrade that the box cannot deliver.
                bonus = false;
            } else {
                int bonusRound = TerminalBonusRule.BONUS_ROUND;
                NegotiationModel.Offer bonusOffer = new NegotiationModel.Offer(
                        bonusRound, NegotiationModel.ROUND_SKIN[0],
                        rnd.nextFloat() * TerminalBonusRule.bonusWearCeiling(streak),
                        rnd.nextInt(5),
                        1000 + rnd.nextInt(900),
                        rnd.nextInt(1000),
                        true);
                sampled.put(bonusRound, new TerminalRoundData(
                        bonusRound, bonusOffer, bonusSample.item(), bonusSample.grade(), bonusSample.price()));
            }
        }
        // Exactly one offer is styled as the final offer: the last regular
        // round, unless a bonus round took its place.
        if (!bonus) {
            TerminalRoundData last = sampled.get(regularRounds);
            if (last != null) {
                NegotiationModel.Offer o = last.offer();
                sampled.put(regularRounds, new TerminalRoundData(regularRounds,
                        new NegotiationModel.Offer(o.round(), o.skinIdx(), o.wearVal(), o.style(),
                                o.no(), o.pattern(), true),
                        last.item(), last.grade(), last.price()));
            }
        }
        ItemStack slotItem = sampleSessionItem(def, rnd);

        NegotiationModel model = new NegotiationModel();
        model.setParams(def.effectiveRounds(), def.effectiveTimeoutMs());
        if (bonus) {
            model.extendToBonusRound();
        }
        model.setOfferSource(r -> {
            TerminalRoundData rd = sampled.get(r);
            return rd == null ? null : rd.offer();
        });
        model.start(nowMs);
        return new TerminalSessionCore(playerUuid, uid, boxId, model, sampled, slotItem);
    }

    /** True when at least one item in any grade has a price-table entry. */
    private static boolean hasPricedItems(TerminalBoxView def) {
        for (TerminalGradeView grade : def.grades()) {
            for (int i = 0; i < grade.items().size(); i++) {
                PriceRange r = grade.priceForIndex(i);
                if (r != null && !r.isUnpriced()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Rebuild a session from a persisted state snapshot (see the platform
     * {@code TerminalStateStore}); the owner may be offline. The box
     * definition is only needed for sampling, so a restored session reuses
     * the saved offers/items and resumes its countdown where it left off.
     */
    public static TerminalSessionCore fromSnapshot(String playerUuid, String terminalUid, String boxId,
                                                   Map<Integer, TerminalRoundData> restored,
                                                   int statusOrdinal, int round, long generation, int cap,
                                                   long countdownDeadlineMs, NegotiationModel.Offer pending,
                                                   List<Object> history, ItemStack sessionItem, long nowMs) {
        NegotiationModel model = new NegotiationModel();
        model.setOfferSource(r -> {
            TerminalRoundData rd = restored.get(r);
            return rd == null ? null : rd.offer();
        });
        NegotiationModel.Status status = NegotiationModel.Status.values()[
                Math.max(0, Math.min(statusOrdinal, NegotiationModel.Status.values().length - 1))];
        // A corrupted persisted round must never index ROUND_SKIN[round-1]
        // out of bounds (e.g. round 0 on the next reject).
        int safeRound = Math.max(1, Math.min(round, NegotiationModel.BONUS_ROUND));
        model.restore(new NegotiationModel.Snapshot(
                safeRound, status, generation, cap, countdownDeadlineMs, pending, history), nowMs);
        return new TerminalSessionCore(playerUuid, terminalUid, boxId, model, restored, sessionItem);
    }

    public String playerUuid() {
        return playerUuid;
    }

    /** Unique id of the terminal item this negotiation is locked to. */
    public String uid() {
        return uid;
    }

    /** Box id string (era type re-parsed by the platform facade). */
    public String boxId() {
        return boxId;
    }

    public NegotiationModel model() {
        return model;
    }

    public Map<Integer, TerminalRoundData> rounds() {
        return rounds;
    }

    public ItemStack sessionItem() {
        return sessionItem;
    }

    /** CLOSED (bought) or FAILED (five rejects) — the lock is released. */
    public boolean isFinished() {
        NegotiationModel.Status s = model.status();
        return s == NegotiationModel.Status.CLOSED || s == NegotiationModel.Status.FAILED;
    }

    // ---- sampling (mirrors the old client-side TerminalOfferItems logic) ----

    /** One sample from the priced items of the grade pool, falling back down
     *  the tiers. v2.0.1: intra-grade weights are honoured and only items
     *  with an {@code _prices.json} entry are offered (no grade-default
     *  fallback); a table range {@code [min, max]} is sampled once per offer.
     *  Returns null only if no priced item exists anywhere (create's
     *  pre-check prevents that in practice). */
    private static Sample sampleItem(String boxId, TerminalBoxView def, int baseGrade, Random rnd) {
        for (int g = baseGrade; g >= 1; g--) {
            TerminalGradeView gradeGroup = findGrade(def, g);
            if (gradeGroup == null || gradeGroup.items().isEmpty()) {
                continue;
            }
            // v2.x tier stock: a sold-out tier is never offered.
            if (!TierStockManager.offerable(boxId, gradeGroup.id())) {
                continue;
            }
            int idx = pickWeightedPricedIndex(gradeGroup, rnd);
            if (idx < 0) {
                continue; // this tier holds no priced item — fall to a lower tier
            }
            PriceRange range = gradeGroup.priceForIndex(idx);
            int price = range.sample(rnd::nextInt);
            price = def.discountedPrice(price);
            price = (int) def.biasedPrice(price);
            return new Sample(gradeGroup.items().get(idx).copy(), g, price);
        }
        return null;
    }

    /**
     * Sample the pity sixth offer from a grade strictly above the bad streak's
     * highest grade, honouring intra-grade weights, pricing and tier stock.
     * Returns null when no higher grade can deliver a priced, offerable item —
     * the caller then declines to unlock the bonus round at all.
     */
    private static Sample sampleBonusItem(String boxId, TerminalBoxView def,
                                          TerminalBonusRule.Streak streak, Random rnd) {
        int minGrade = TerminalBonusRule.bonusMinGrade(streak);
        for (int g = minGrade; g <= TerminalBonusRule.MAX_GRADE; g++) {
            TerminalGradeView gradeGroup = findGrade(def, g);
            if (gradeGroup == null || gradeGroup.items().isEmpty()) {
                continue;
            }
            if (!TierStockManager.offerable(boxId, gradeGroup.id())) {
                continue;
            }
            int idx = pickWeightedPricedIndex(gradeGroup, rnd);
            if (idx < 0) {
                continue;
            }
            int price = gradeGroup.priceForIndex(idx).sample(rnd::nextInt);
            price = def.discountedPrice(price);
            price = (int) def.biasedPrice(price);
            return new Sample(gradeGroup.items().get(idx).copy(), g, price);
        }
        return null;
    }

    /** Weighted pick restricted to priced items (uniform when every weight
     *  is 1). Returns -1 when the tier has no priced item at all. */
    private static int pickWeightedPricedIndex(TerminalGradeView gradeGroup, Random rnd) {
        List<ItemStack> pool = gradeGroup.items();
        long total = 0;
        for (int i = 0; i < pool.size(); i++) {
            PriceRange r = gradeGroup.priceForIndex(i);
            if (r != null && !r.isUnpriced()) {
                total += Math.max(0, gradeGroup.itemWeightAt(i));
            }
        }
        if (total <= 0) {
            return -1;
        }
        long roll = OddsCalculator.nextBoundedLong(rnd, total);
        long running = 0;
        for (int i = 0; i < pool.size(); i++) {
            PriceRange r = gradeGroup.priceForIndex(i);
            if (r == null || r.isUnpriced()) {
                continue;
            }
            running += Math.max(0, gradeGroup.itemWeightAt(i));
            if (roll < running) {
                return i;
            }
        }
        return -1;
    }

    /** One fixed random item across all tiers for the region-10 slot; diamond if empty. */
    private static ItemStack sampleSessionItem(TerminalBoxView def, Random rnd) {
        List<ItemStack> all = new ArrayList<>();
        for (TerminalGradeView grade : def.grades()) {
            all.addAll(grade.items());
        }
        return all.isEmpty()
                ? new ItemStack(Items.DIAMOND)
                : all.get(rnd.nextInt(all.size())).copy();
    }

    private static TerminalGradeView findGrade(TerminalBoxView def, int gradeLevel) {
        List<? extends TerminalGradeView> tiers = def.grades();
        for (int i = 0; i < tiers.size(); i++) {
            if (BoxGrades.levelAt(tiers.size(), i) == gradeLevel) {
                return tiers.get(i);
            }
        }
        return null;
    }

    private record Sample(ItemStack item, int grade, int price) {
    }
}
