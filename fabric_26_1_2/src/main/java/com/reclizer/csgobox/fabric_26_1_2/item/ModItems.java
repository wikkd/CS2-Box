package com.reclizer.csgobox.fabric_26_1_2.item;

import com.google.common.base.Suppliers;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.block.ModBlocks;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

import java.util.function.Function;
import java.util.function.Supplier;
import com.reclizer.csgobox.mcshared26.item.ItemCsgoKey;

public final class ModItems {
    private ModItems() {
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(CsgoBox.MODID, path);
    }

    /** Fabric form of NeoForge's {@code DeferredRegister.Items.registerItem}:
     *  the factory receives fresh default {@code Item.Properties} and the
     *  memoized supplier keeps the {@code .get()} call-site shape. */
    private static Supplier<Item> registerItem(String name, Function<Item.Properties, ? extends Item> factory) {
        Identifier itemId = id(name);
        return Suppliers.memoize(() -> Registry.register(BuiltInRegistries.ITEM, itemId, factory.apply(propertiesWithId(name))));
    }

    /** 26.x: every item's {@code Item.Properties} must carry its registry id
     *  before construction ({@code Item#itemIdOrThrow} NPEs otherwise).
     *  NeoForge's DeferredRegister.Items.registerItem does this implicitly. */
    private static Item.Properties propertiesWithId(String name) {
        return new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id(name)));
    }

    public static final Supplier<Item> ITEM_CSGOBOX = registerItem("csgo_box", ItemCsgoBox::new);
    public static final Supplier<Item> ITEM_CSGO_KEY0 = registerItem("csgo_key0", ItemCsgoKey::new);
    public static final Supplier<Item> ITEM_CSGO_KEY1 = registerItem("csgo_key1", ItemCsgoKey::new);
    public static final Supplier<Item> ITEM_CSGO_KEY2 = registerItem("csgo_key2", ItemCsgoKey::new);
    public static final Supplier<Item> ITEM_CSGO_KEY3 = registerItem("csgo_key3", ItemCsgoKey::new);
    public static final Supplier<Item> ITEM_CSGO_KEY_COPPER = registerItem("csgo_key_copper", ItemCsgoKey::new);
    public static final Supplier<Item> ITEM_ARMORY_POINT = registerItem("armory_point",
            p -> new Item(p.rarity(Rarity.COMMON)));
    /** Terminal machine — statically registered so it always exists even
     *  without a {@code terminal.json}; the loot pool (BoxDefinition) still
     *  comes from {@code config/csbox/terminal.json} at server start, and the
     *  dynamic item registration skips this id ({@code containsKey}). */
    public static final Supplier<Item> ITEM_TERMINAL = registerItem("terminal", ItemTerminal::new);

    // ===== Fixed box items (v2.0.1, registry-safety hotfix) =====
    // The item registry is synced over the network and frozen at startup, so
    // its contents MUST NOT depend on the local config/csbox/ folder: doing so
    // made a client and server registry diverge and killed the connection with
    // NeoForge's "Failed to synchronize registry data from server".
    // Boxes are data now — the identity lives in the csgobox:box_id component
    // plus the server-synced BoxRegistry. Only the ids that ship with the mod
    // keep a dedicated item (so /give csgobox:gun_crate keeps working and old
    // stacks stay valid); custom boxes use the generic csgo_box / terminal
    // item and are handed out with /csbox give.
    public static final Supplier<Item> ITEM_AMMO_CRATE = fixedBoxItem("ammo_crate", false);
    public static final Supplier<Item> ITEM_ATTACHMENT_CRATE = fixedBoxItem("attachment_crate", false);
    public static final Supplier<Item> ITEM_GUN_CRATE = fixedBoxItem("gun_crate", false);
    public static final Supplier<Item> ITEM_NORMAL_CRATE = fixedBoxItem("normal_crate", false);
    public static final Supplier<Item> ITEM_TACZ_TERMINAL = fixedBoxItem("tacz_terminal", true);

    /** Registers a compile-time box item. 26.x builds a fresh {@link ItemStack}
     *  from the item's registry prototype (never from {@code getDefaultInstance()}),
     *  so the two things a box item needs come from elsewhere:
     *  <ul>
     *    <li>identity — {@code ItemCsgoBox#getBoxId} falls back to the item's
     *        registry id when no {@code csgobox:box_id} component is stored,
     *        which is exactly the box id for these fixed ids;</li>
     *    <li>model — 26.x resolves {@code ITEM_MODEL} against the item's own id
     *        by default, so each fixed id ships an
     *        {@code assets/csgobox/items/<id>.json} pointing at the shared
     *        {@code csgo_box} / {@code terminal} model (kept identical across
     *        the four 26.x modules).</li>
     *  </ul>
     *  Stack size comes from {@link net.minecraft.world.item.Item.Properties}
     *  ({@code ItemCsgoBox} → 16, {@code ItemTerminal} → 1). */
    private static Supplier<Item> fixedBoxItem(String id, boolean terminal) {
        return registerItem(id,
                p -> terminal ? new ItemTerminal(p) : new ItemCsgoBox(p));
    }

    /**
     * Item to hand out for a box definition: the fixed item when the box id is
     * one that ships with the mod, otherwise the generic {@code csgo_box} /
     * {@code terminal} item (identity travels in the {@code csgobox:box_id}
     * component). Used by {@code /csbox give} and the creative tab.
     */
    public static Item itemForBox(Identifier boxId, boolean terminal) {
        Item fixed = BuiltInRegistries.ITEM.get(boxId)
                .map(Holder.Reference::value)
                .orElse(null);
        if (fixed instanceof ItemCsgoBox) {
            return fixed;
        }
        return terminal ? ITEM_TERMINAL.get() : ITEM_CSGOBOX.get();
    }

    // NOTE: the village-exclusive "premium_supply_box" item was permanently
    // removed on 2026-08-19. Do NOT reintroduce it.

    // Declared AFTER the item suppliers. 26.x vanilla builder needs
    // (Row, column) and has no withTabsBefore (a NeoForge patch) - the tab
    // position follows registration order, same contract as the 1.21.1 line.
    public static final Supplier<CreativeModeTab> EQUIPMENT_TAB = Suppliers.memoize(() -> {
        CreativeModeTab tab = CreativeModeTab.builder(CreativeModeTab.Row.TOP, 0)
                .title(Component.translatable("itemGroup." + CsgoBox.MODID + ".cs_tab"))
                .icon(() -> new ItemStack(ITEM_CSGO_KEY0.get()))
                .displayItems((enabledFeatures, entries) -> {
                    entries.accept(ITEM_CSGOBOX.get());
                    entries.accept(ITEM_CSGO_KEY0.get());
                    entries.accept(ITEM_CSGO_KEY1.get());
                    entries.accept(ITEM_CSGO_KEY2.get());
                    entries.accept(ITEM_CSGO_KEY3.get());
                    entries.accept(ITEM_CSGO_KEY_COPPER.get());
                    entries.accept(ITEM_ARMORY_POINT.get());
                    entries.accept(ITEM_TERMINAL.get());
                    entries.accept(ModBlocks.ARMORY_RECYCLER_ITEM.get());
                    entries.accept(ModBlocks.WEAPON_CRATE_ITEM.get());

                    for (BoxDefinition def : BoxRegistry.getAll()) {
                        // Fixed item when the box id ships with the mod, generic
                        // csgo_box / terminal otherwise — box identity travels in
                        // the csgobox:box_id component, never in the registry.
                        ItemStack stack = new ItemStack(itemForBox(def.id(), def.isTerminal()));
                        ItemCsgoBox.setBoxId(def.id(), stack);
                        entries.accept(stack);
                    }
                })
                .build();
        return Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id(CsgoBox.MODID), tab);
    });

    /** Eager registration during mod init (mirrors the DeferredRegister flush). */
    public static void register() {
        ITEM_CSGOBOX.get();
        ITEM_CSGO_KEY0.get();
        ITEM_CSGO_KEY1.get();
        ITEM_CSGO_KEY2.get();
        ITEM_CSGO_KEY3.get();
        ITEM_CSGO_KEY_COPPER.get();
        ITEM_ARMORY_POINT.get();
        ITEM_TERMINAL.get();
        ITEM_AMMO_CRATE.get();
        ITEM_ATTACHMENT_CRATE.get();
        ITEM_GUN_CRATE.get();
        ITEM_NORMAL_CRATE.get();
        ITEM_TACZ_TERMINAL.get();
    }

    public static void registerTab() {
        EQUIPMENT_TAB.get();
    }
}
