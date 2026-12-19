package com.reclizer.csgobox.forge_26_1_2.menu;

import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * Registers the mod's {@code MenuType}s: the armory recycler GUI and the
 * inventory storage component page.
 */
public final class ModMenus {

    private ModMenus() {
    }

    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, CsgoBox.MODID);

    public static final Supplier<MenuType<ArmoryRecyclerMenu>> ARMORY_RECYCLER =
            MENUS.register("armory_recycler", () ->
                    new MenuType<>(ArmoryRecyclerMenu::new, FeatureFlags.VANILLA_SET));

    public static final Supplier<MenuType<WeaponCrateMenu>> WEAPON_CRATE =
            MENUS.register("weapon_crate", () ->
                    new MenuType<>(WeaponCrateMenu::new, FeatureFlags.VANILLA_SET));

    public static void register(BusGroup eventBus) {
        MENUS.register(eventBus);
    }
}
