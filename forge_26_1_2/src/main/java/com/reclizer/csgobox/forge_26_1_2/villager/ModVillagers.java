package com.reclizer.csgobox.forge_26_1_2.villager;

import com.google.common.collect.ImmutableSet;
import com.reclizer.csgobox.box.PriceTableRegistry;
import com.mojang.serialization.MapCodec;
import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import com.reclizer.csgobox.forge_26_1_2.block.ModBlocks;
import com.reclizer.csgobox.villager.VillagerTradePool;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.providers.number.NumberProvider;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.registries.DeferredRegister;

import java.util.Set;
import java.util.function.Supplier;

/**
 * The arms-dealer villager: a {@link PoiType} (the Armory Recycler block) plus
 * the {@link VillagerProfession} itself.
 *
 * <p><b>26.x note:</b> villager trades are no longer code-registered. The old
 * {@code VillagerTrades.TRADES} map and {@code VillagerTrades.ItemListing} are
 * gone; {@code TradeSet} / {@code VillagerTrade} are datapack registries now.
 * A profession just carries {@code Int2ObjectMap<ResourceKey<TradeSet>>}, and
 * the actual trades live in JSON under
 * {@code data/csgobox/trade_set/arms_dealer/level_N.json} and
 * {@code data/csgobox/villager_trade/arms_dealer/N/*.json}.</p>
 *
 * <p>Mineral-buy trades come from a <b>random pool</b> (shared JSON, see
 * {@link VillagerTradePool}): each level's TradeSet lists the full mineral
 * pool, the buy trades are gated by the {@code csgobox:pool_member}
 * condition (registered here), and the {@code amount: 2} draw fills the
 * slots with the active minerals plus the sell trades.</p>
 *
 * <p>The box (level 2) and terminal (level 4) sales draw from the live
 * {@code BoxRegistry} ({@link VillagerBoxSell}): the {@code csgobox:villager_box}
 * loot function rewrites the trade item to the villager's deterministic
 * per-UUID pick (stable across level-ups) and the
 * {@code csgobox:arms_dealer_box_price} provider prices it at the contents'
 * table-price expectation × {@code box_sell_ratio} — both registered here.
 * An empty pool drops the trade entirely (no unbound empty boxes for sale).</p>
 *
 * <p>All point values are anchored to the in-repo economy: 9 Armory Points =
 * 1 {@code csgo_key0} (see {@code data/csgobox/recipe/armory_point_exchange.json}).
 * Mineral-to-point trades pay no more than crafting a key0 from the
 * same minerals (3 iron = 9 points = 1 key0 at the defaults), so there is
 * no arbitrage loop.</p>
 */
public final class ModVillagers {

    private ModVillagers() {
    }

    /** True when the villager is our arms-dealer profession. */
    public static boolean isArmsDealer(Villager villager) {
        return villager != null && villager.getVillagerData().profession().value() == ARMS_DEALER.get();
    }

    /** The terminal box this villager offers for negotiation, or null when none is sellable. */
    public static Identifier terminalBoxFor(Villager villager) {
        if (!isArmsDealer(villager)) {
            return null;
        }
        VillagerBoxSell.Offer offer = VillagerBoxSell.resolve(
                villager.getUUID().getLeastSignificantBits(), true,
                ArmsDealerPriceProvider.config(), PriceTableRegistry.get());
        return offer == null ? null : offer.boxId();
    }

    public static final DeferredRegister<PoiType> POI_TYPES =
            DeferredRegister.create(Registries.POINT_OF_INTEREST_TYPE, CsgoBox.MODID);
    public static final DeferredRegister<VillagerProfession> PROFESSIONS =
            DeferredRegister.create(Registries.VILLAGER_PROFESSION, CsgoBox.MODID);

    /** Registers the {@code csgobox:arms_dealer_price} loot number provider
     *  referenced by the dynamic villager-trade datapack JSON. */
    public static final DeferredRegister<MapCodec<? extends NumberProvider>> PRICE_PROVIDERS =
            DeferredRegister.create(Registries.LOOT_NUMBER_PROVIDER_TYPE, CsgoBox.MODID);

    /** Registers the {@code csgobox:arms_dealer_box_price} loot number provider
     *  pricing the villager's assigned box / terminal sale. */
    public static final DeferredRegister<MapCodec<? extends NumberProvider>> BOX_PROVIDERS =
            DeferredRegister.create(Registries.LOOT_NUMBER_PROVIDER_TYPE, CsgoBox.MODID);

    /** Registers the {@code csgobox:villager_box} loot function rewriting the
     *  pooled box / terminal trade items (see {@link VillagerBoxSell}). */
    public static final DeferredRegister<MapCodec<? extends LootItemFunction>> BOX_FUNCTIONS =
            DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, CsgoBox.MODID);

    /** Registers the {@code csgobox:pool_member} loot condition gating the
     *  pooled mineral-buy villager trades (see {@link VillagerTradePool}). */
    public static final DeferredRegister<MapCodec<? extends LootItemCondition>> POOL_CONDITIONS =
            DeferredRegister.create(Registries.LOOT_CONDITION_TYPE, CsgoBox.MODID);

    static {
        PRICE_PROVIDERS.register("arms_dealer_price", () -> ArmsDealerPriceProvider.MAP_CODEC);
        BOX_PROVIDERS.register("arms_dealer_box_price", () -> ArmsDealerBoxPriceProvider.MAP_CODEC);
        BOX_FUNCTIONS.register("villager_box", () -> ArmsDealerBoxFunction.MAP_CODEC);
        POOL_CONDITIONS.register("pool_member", () -> ArmsDealerPoolCondition.MAP_CODEC);
    }

    private static final ResourceKey<PoiType> POI_KEY = ResourceKey.create(
            Registries.POINT_OF_INTEREST_TYPE,
            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "armory_recycler"));

    public static final Supplier<PoiType> ARMORY_RECYCLER_POI = POI_TYPES.register("armory_recycler",
            () -> new PoiType(
                    Set.copyOf(ModBlocks.ARMORY_RECYCLER.get().getStateDefinition().getPossibleStates()),
                    1, 1));

    public static final Supplier<VillagerProfession> ARMS_DEALER = PROFESSIONS.register("arms_dealer",
            () -> new VillagerProfession(
                    Component.translatable("entity.csgobox.arms_dealer"),
                    holder -> holder.is(POI_KEY),
                    holder -> holder.is(POI_KEY),
                    ImmutableSet.of(),
                    ImmutableSet.of(),
                    SoundEvents.VILLAGER_WORK_ARMORER,
                    tradeSets()));

    /** Maps villager level (1..5) to the datapack {@code TradeSet} that level offers. */
    private static Int2ObjectMap<ResourceKey<TradeSet>> tradeSets() {
        Int2ObjectMap<ResourceKey<TradeSet>> map = new Int2ObjectOpenHashMap<>();
        for (int level = 1; level <= 5; level++) {
            map.put(level, tradeSetKey("arms_dealer/level_" + level));
        }
        return map;
    }

    private static ResourceKey<TradeSet> tradeSetKey(String path) {
        return ResourceKey.create(Registries.TRADE_SET,
                Identifier.fromNamespaceAndPath(CsgoBox.MODID, path));
    }

    public static void register(BusGroup eventBus) {
        POI_TYPES.register(eventBus);
        PROFESSIONS.register(eventBus);
        PRICE_PROVIDERS.register(eventBus);
        BOX_PROVIDERS.register(eventBus);
        BOX_FUNCTIONS.register(eventBus);
        POOL_CONDITIONS.register(eventBus);
    }
}
