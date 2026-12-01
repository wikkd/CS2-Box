package com.reclizer.csgobox.fabric_1_21_1.crafting;

import com.google.common.base.Suppliers;
import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;

import java.util.function.Supplier;

/**
 * v2.1.1: recipe serializer registrations. The trade-up recipe is a special
 * crafting recipe (isSpecial → hidden from the recipe book and viewers); its
 * JSON is {@code data/csgobox/recipe/trade_up.json} in common single-source.
 */
public final class ModRecipes {

    private ModRecipes() {
    }

    /** Registered lazily on first access (registration happens in onInitialize). */
    public static final Supplier<RecipeSerializer<TradeUpRecipe>> TRADE_UP_SERIALIZER =
            Suppliers.memoize(() -> Registry.register(
                    BuiltInRegistries.RECIPE_SERIALIZER,
                    ResourceKey.create(Registries.RECIPE_SERIALIZER,
                            ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "trade_up")),
                    new SimpleCraftingRecipeSerializer<>(TradeUpRecipe::new)));

    public static void register() {
        TRADE_UP_SERIALIZER.get();
    }
}
