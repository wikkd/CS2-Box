package com.reclizer.csgobox.forge_1_18_2.crafting;

import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleRecipeSerializer;

import java.util.function.Supplier;

/**
 * v2.1.1: recipe serializer registrations. The trade-up recipe is a special
 * crafting recipe (isSpecial → hidden from the recipe book and viewers); its
 * JSON era copy is {@code data/csgobox/recipes/trade_up.json} on this module
 * (1.18.2 only reads the plural directory). 1.18.2 predates
 * SimpleCraftingRecipeSerializer — SimpleRecipeSerializer takes a plain
 * {@code Function<ResourceLocation, T>} factory.
 */
public final class ModRecipes {

    private ModRecipes() {
    }

    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, CsgoBox.MODID);

    public static final Supplier<RecipeSerializer<?>> TRADE_UP_SERIALIZER =
            RECIPE_SERIALIZERS.register("trade_up",
                    () -> new SimpleRecipeSerializer<>(TradeUpRecipe::new));

    public static void register(IEventBus modEventBus) {
        RECIPE_SERIALIZERS.register(modEventBus);
    }
}
