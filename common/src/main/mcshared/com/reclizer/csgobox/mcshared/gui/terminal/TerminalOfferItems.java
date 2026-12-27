package com.reclizer.csgobox.mcshared.gui.terminal;

import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.terminal.WearPenalty;
import net.minecraft.locale.Language;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Resolves the ACTUAL offered item for each negotiation round from the
 * server's locked terminal session (the server samples one item per round
 * and the region-10 slot item; the client never randomizes). Populated from
 * {@code PacketTerminalState} when the screen opens.
 *
 */
public final class TerminalOfferItems {

    private static final Map<Integer, ItemStack> ROUND_ITEM = new HashMap<>();
    /** Cached display names so per-frame GUI renders don't rebuild hover components. */
    private static final Map<Integer, String> ROUND_NAME = new HashMap<>();
    /** Language instance the cached display names were resolved with. */
    private static Object languageSentinel = Language.getInstance();
    private static final Map<Integer, Integer> ROUND_GRADE = new HashMap<>();
    private static final Map<Integer, Float> ROUND_WEAR = new HashMap<>();
    private static final Map<Integer, Integer> ROUND_PRICE = new HashMap<>();
    private static ItemStack sessionItem = ItemStack.EMPTY;

    private TerminalOfferItems() {
    }

    /** Start a fresh session view: drop the previous terminal's sampled data. */
    public static void reset() {
        ROUND_ITEM.clear();
        ROUND_NAME.clear();
        ROUND_GRADE.clear();
        ROUND_WEAR.clear();
        ROUND_PRICE.clear();
        sessionItem = ItemStack.EMPTY;
    }

    /** Register the server-sampled item + box grade + offered wear + terminal price for one round. */
    public static void setRoundItem(int round, ItemStack item, int grade, float wearVal, int price) {
        ItemStack copy = item.copy();
        ROUND_ITEM.put(round, copy);
        ROUND_NAME.put(round, copy.getHoverName().getString());
        ROUND_GRADE.put(round, grade);
        ROUND_WEAR.put(round, wearVal);
        ROUND_PRICE.put(round, price);
    }

    /** Register the server-sampled region-10 slot item. */
    public static void setSessionItem(ItemStack item) {
        sessionItem = item.copy();
    }

    /** The round's actual offered item (server-sampled), or empty before sync. */
    public static ItemStack itemFor(NegotiationModel.Offer offer) {
        return ROUND_ITEM.getOrDefault(offer.round(), ItemStack.EMPTY);
    }

    /** Box grade (1..5) of the round's offered item (server-sampled). */
    public static int gradeFor(NegotiationModel.Offer offer) {
        return ROUND_GRADE.getOrDefault(offer.round(), 1);
    }

    /** Display name of the round's actual offered item. */
    public static String nameFor(NegotiationModel.Offer offer) {
        Object current = Language.getInstance();
        if (current != languageSentinel) {
            languageSentinel = current;
            ROUND_NAME.clear();
            for (Map.Entry<Integer, ItemStack> e : ROUND_ITEM.entrySet()) {
                ROUND_NAME.put(e.getKey(), e.getValue().getHoverName().getString());
            }
        }
        String cached = ROUND_NAME.get(offer.round());
        return cached != null ? cached : itemFor(offer).getHoverName().getString();
    }

    /** Rarity tier key ("consumer".."classified") of the offered item (box grade 1..5). */
    public static String rarityKeyFor(NegotiationModel.Offer offer) {
        return NegotiationModel.rarityKeyForGrade(gradeFor(offer));
    }

    /**
     * Whole Armory Point price of the offered item: the server-sampled table
     * price (a range was drawn once per offer) plus the wear surcharge when
     * the item has no durability bar (matches the server's authoritative buy
     * price).
     */
    public static int priceFor(NegotiationModel.Offer offer) {
        return priceFor(itemFor(offer), gradeFor(offer), offer.wearVal(),
                ROUND_PRICE.getOrDefault(offer.round(), -1));
    }

    /** Whole Armory Point price of a round by its server-sampled grade. */
    public static int priceForRound(int round) {
        return priceFor(ROUND_ITEM.getOrDefault(round, ItemStack.EMPTY),
                ROUND_GRADE.getOrDefault(round, 1),
                ROUND_WEAR.getOrDefault(round, 0F),
                ROUND_PRICE.getOrDefault(round, -1));
    }

    /** Base price without the wear surcharge (for the penalty breakdown).
     *  The price is the server-sampled table price (a range is already drawn
     *  once per offer); unpriced items are never offered. */
    public static int basePriceFor(NegotiationModel.Offer offer) {
        return ROUND_PRICE.getOrDefault(offer.round(), 0);
    }

    private static int priceFor(ItemStack item, int grade, float wearVal, int customPrice) {
        int price = customPrice >= 0 ? customPrice : 0;
        if (!item.isEmpty() && !item.isDamageableItem()) {
            price += WearPenalty.surcharge(price, wearVal);
        }
        return price;
    }

    /** The server-sampled region-10 slot item. */
    public static ItemStack sessionItem() {
        return sessionItem;
    }
}
