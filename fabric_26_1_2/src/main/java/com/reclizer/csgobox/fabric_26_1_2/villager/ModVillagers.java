package com.reclizer.csgobox.fabric_26_1_2.villager;

import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import com.reclizer.csgobox.box.PriceTableRegistry;
import com.mojang.serialization.MapCodec;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.block.ModBlocks;
import com.reclizer.csgobox.villager.VillagerTradePool;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.providers.number.NumberProvider;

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
 * {@code data/csgobox/villager_trade/arms_dealer/N/*.json} (served from the
 * common shared resources — Fabric's resource loader ships them like any
 * datapack content).</p>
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

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(CsgoBox.MODID, path);
    }

    /** Fabric form of the NeoForge DeferredRegister block: memoized
     *  Registry.register keeps the same supplier call-site shape. */
    private static <T> Supplier<T> register(Registry<T> registry, String name, Supplier<T> factory) {
        Identifier key = id(name);
        return Suppliers.memoize(() -> Registry.register(registry, key, factory.get()));
    }

    /** Registers the {@code csgobox:arms_dealer_price} loot number provider
     *  referenced by the dynamic villager-trade datapack JSON. */
    public static final Supplier<MapCodec<? extends NumberProvider>> ARMS_DEALER_PRICE =
            register(BuiltInRegistries.LOOT_NUMBER_PROVIDER_TYPE, "arms_dealer_price",
                    () -> ArmsDealerPriceProvider.MAP_CODEC);

    /** Registers the {@code csgobox:arms_dealer_box_price} loot number provider
     *  pricing the villager's assigned box / terminal sale. */
    public static final Supplier<MapCodec<? extends NumberProvider>> ARMS_DEALER_BOX_PRICE =
            register(BuiltInRegistries.LOOT_NUMBER_PROVIDER_TYPE, "arms_dealer_box_price",
                    () -> ArmsDealerBoxPriceProvider.MAP_CODEC);

    /** Registers the {@code csgobox:villager_box} loot function rewriting the
     *  pooled box / terminal trade items (see {@link VillagerBoxSell}). */
    public static final Supplier<MapCodec<? extends LootItemFunction>> VILLAGER_BOX_FUNCTION =
            register(BuiltInRegistries.LOOT_FUNCTION_TYPE, "villager_box",
                    () -> ArmsDealerBoxFunction.MAP_CODEC);

    /** Registers the {@code csgobox:pool_member} loot condition gating the
     *  pooled mineral-buy villager trades (see {@link VillagerTradePool}). */
    public static final Supplier<MapCodec<? extends LootItemCondition>> POOL_MEMBER_CONDITION =
            register(BuiltInRegistries.LOOT_CONDITION_TYPE, "pool_member",
                    () -> ArmsDealerPoolCondition.MAP_CODEC);

    private static final ResourceKey<PoiType> POI_KEY = ResourceKey.create(
            Registries.POINT_OF_INTEREST_TYPE, id("armory_recycler"));

    public static final Supplier<PoiType> ARMORY_RECYCLER_POI = Suppliers.memoize(() -> {
        PoiType poiType = new PoiType(
                Set.copyOf(ModBlocks.ARMORY_RECYCLER.get().getStateDefinition().getPossibleStates()),
                1, 1);
        Registry.register(BuiltInRegistries.POINT_OF_INTEREST_TYPE, id("armory_recycler"), poiType);
        // NeoForge populates the state→POI map automatically on registration;
        // on Fabric the mod must do it itself or villagers can never claim
        // the workstation (access widened via csgobox-fabric.accesswidener).
        PoiTypes.registerBlockStates(
                BuiltInRegistries.POINT_OF_INTEREST_TYPE.wrapAsHolder(poiType),
                poiType.matchingStates());
        return poiType;
    });

    public static final Supplier<VillagerProfession> ARMS_DEALER = Suppliers.memoize(() ->
            Registry.register(BuiltInRegistries.VILLAGER_PROFESSION, id("arms_dealer"),
                    new VillagerProfession(
                            Component.translatable("entity.csgobox.arms_dealer"),
                            holder -> holder.is(POI_KEY),
                            holder -> holder.is(POI_KEY),
                            ImmutableSet.of(),
                            ImmutableSet.of(),
                            SoundEvents.VILLAGER_WORK_ARMORER,
                            tradeSets())));

    /** Maps villager level (1..5) to the datapack {@code TradeSet} that level offers. */
    private static Int2ObjectMap<ResourceKey<TradeSet>> tradeSets() {
        Int2ObjectMap<ResourceKey<TradeSet>> map = new Int2ObjectOpenHashMap<>();
        for (int level = 1; level <= 5; level++) {
            map.put(level, tradeSetKey("arms_dealer/level_" + level));
        }
        return map;
    }

    private static ResourceKey<TradeSet> tradeSetKey(String path) {
        return ResourceKey.create(Registries.TRADE_SET, id(path));
    }

    /** Eager registration during mod init (mirrors the DeferredRegister flush). */
    public static void register() {
        ARMS_DEALER_PRICE.get();
        ARMS_DEALER_BOX_PRICE.get();
        VILLAGER_BOX_FUNCTION.get();
        POOL_MEMBER_CONDITION.get();
        ARMORY_RECYCLER_POI.get();
        ARMS_DEALER.get();
    }
}
