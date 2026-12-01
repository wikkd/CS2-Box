package com.reclizer.csgobox.v1_21_1.crafting;

import com.reclizer.csgobox.v1_21_1.CsgoBox;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * v2.1.1: recipe serializer registrations. The trade-up recipe is a special
 * crafting recipe (isSpecial → hidden from the recipe book and viewers); its
 * JSON is {@code data/csgobox/recipe/trade_up.json} in common single-source.
 */
public final class ModRecipes {

    private ModRecipes() {
    }

    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, CsgoBox.MODID);

    public static final Supplier<RecipeSerializer<?>> TRADE_UP_SERIALIZER =
            RECIPE_SERIALIZERS.register("trade_up",
                    () -> new SimpleCraftingRecipeSerializer<>(TradeUpRecipe::new));

    public static void register(IEventBus modEventBus) {
        RECIPE_SERIALIZERS.register(modEventBus);
    }
}
