package com.reclizer.csgobox.fabric_26_1_2.menu;

import com.google.common.base.Suppliers;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;

import java.util.function.Supplier;

/**
 * Registers the mod's {@code MenuType}s: the armory recycler GUI and the
 * inventory storage component page.
 */
public final class ModMenus {

    private ModMenus() {
    }

    public static final Supplier<MenuType<ArmoryRecyclerMenu>> ARMORY_RECYCLER =
            Suppliers.memoize(() -> Registry.register(
                    BuiltInRegistries.MENU,
                    ResourceKey.create(Registries.MENU,
                            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "armory_recycler")),
                    new MenuType<>(ArmoryRecyclerMenu::new, FeatureFlags.VANILLA_SET)));

    public static final Supplier<MenuType<WeaponCrateMenu>> WEAPON_CRATE = Suppliers.memoize(() -> Registry.register(
            BuiltInRegistries.MENU,
            ResourceKey.create(Registries.MENU,
                    Identifier.fromNamespaceAndPath(CsgoBox.MODID, "weapon_crate")),
            new MenuType<>(WeaponCrateMenu::new, FeatureFlags.VANILLA_SET)));

    public static void register() {
        ARMORY_RECYCLER.get();
        WEAPON_CRATE.get();
    }
}
