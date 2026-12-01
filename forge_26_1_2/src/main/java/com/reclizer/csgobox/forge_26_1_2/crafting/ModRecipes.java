package com.reclizer.csgobox.forge_26_1_2.crafting;

import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * v2.1.1: recipe serializer registrations. The trade-up recipe is a special
 * crafting recipe (isSpecial → hidden from the recipe book and viewers); its
 * JSON is {@code data/csgobox/recipe/trade_up.json} in common single-source.
 * 26.x has no SimpleCraftingRecipeSerializer — RecipeSerializer is a final
 * (codec, streamCodec) record built directly from the recipe's own codecs.
 */
public final class ModRecipes {

    private ModRecipes() {
    }

    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, CsgoBox.MODID);

    public static final Supplier<RecipeSerializer<?>> TRADE_UP_SERIALIZER =
            RECIPE_SERIALIZERS.register("trade_up",
                    () -> new RecipeSerializer<>(TradeUpRecipe.CODEC, TradeUpRecipe.STREAM_CODEC));

    public static void register(BusGroup modEventBus) {
        RECIPE_SERIALIZERS.register(modEventBus);
    }
}
