package com.reclizer.csgobox.box;

/**
 * v2.1.1 cross-platform holder of the current {@link TradeUpConfig}, loaded
 * beside the price table on every {@code loadAll} / {@code /csbox reload}
 * (validate dry-runs do not publish). Consumers (the eight platform trade-up
 * recipes) read the config at craft time, so editing {@code _tradeups.json}
 * applies on the next reload without a restart. Never null: null parameters
 * degrade to {@link TradeUpConfig#DEFAULT}.
 */
public final class TradeUpRegistry {

    private static volatile TradeUpConfig current = TradeUpConfig.DEFAULT;

    private TradeUpRegistry() {
    }

    /** Publishes a freshly parsed config (loader calls this after every scan). */
    public static void set(TradeUpConfig config) {
        current = config != null ? config : TradeUpConfig.DEFAULT;
    }

    public static TradeUpConfig get() {
        return current;
    }
}
