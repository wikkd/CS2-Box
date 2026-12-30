package com.reclizer.csgobox.fabric_26_1_2.crafting;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.reclizer.csgobox.box.TradeUpConfig;
import com.reclizer.csgobox.box.TradeUpRegistry;
import com.reclizer.csgobox.logic.GradeMap;
import com.reclizer.csgobox.logic.GradeMapCache;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxItemResolver;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.fabric_26_1_2.event.TradeUpAttemptEvent;
import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.item.ModItems;
import com.reclizer.csgobox.fabric_26_1_2.event.CsgoBus;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * v2.1.1 RP-01 Trade Up (CS:GO "N 换 1"): N same-grade stamped rewards from
 * one box craft into one item of the next grade, rolled with fresh
 * wear/enchant randomness from that box's target-grade pool. Rules live in
 * {@code config/csbox/_tradeups.json} ({@link TradeUpRegistry}); the vanilla
 * recipe JSON only registers the craft ({@code csgobox:trade_up}, special
 * recipe — hidden from the recipe book and recipe viewers).
 *
 * <p>Output construction mirrors a normal open of the target grade: pool pick
 * (itemWeights respected) → spec resolution minus loot tables (assemble has
 * no ServerLevel on 26.x at all; loot-only pool entries are re-picked) →
 * grade + source-box stamp → wear damage. Every roll derives its
 * {@link Random} from a CSPRNG (server-authoritative; the seed never leaves
 * the server). The craft preview rolls independently of the authoritative
 * take-time roll.</p>
 */
public class TradeUpRecipe extends CustomRecipe {

    /** Re-pick budget when the pool keeps drawing loot-table placeholders. */
    private static final int MAX_PICK_ATTEMPTS = 8;

    public TradeUpRecipe() {
        super();
    }

    /** 26.x serializer = a record of (map codec, stream codec). */
    public static final MapCodec<TradeUpRecipe> CODEC =
            RecordCodecBuilder.mapCodec(instance ->
                    instance.group(
                            CraftingBookCategory.CODEC.fieldOf("category")
                                    .orElse(CraftingBookCategory.MISC).forGetter(TradeUpRecipe::category))
                            .apply(instance, category -> new TradeUpRecipe()));

    public static final StreamCodec<RegistryFriendlyByteBuf, TradeUpRecipe> STREAM_CODEC =
            StreamCodec.composite(CraftingBookCategory.STREAM_CODEC, TradeUpRecipe::category,
                    category -> new TradeUpRecipe());

    /** Stamped identity of one grid stack; null when not a stamped reward. */
    private static TradeUpConfig.TradeUpInput inputOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ItemCsgoBox.ensureRarity(stack);
        Integer grade = stack.get(ItemCsgoBox.GRADE.get());
        Identifier boxId = stack.get(ItemCsgoBox.BOX_ID.get());
        if (grade == null || boxId == null) {
            return null;
        }
        return new TradeUpConfig.TradeUpInput(boxId.toString(), grade);
    }

    private static List<TradeUpConfig.TradeUpInput> inputsOf(CraftingInput input) {
        List<TradeUpConfig.TradeUpInput> inputs = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            TradeUpConfig.TradeUpInput one = inputOf(input.getItem(i));
            if (one != null) {
                inputs.add(one);
            }
        }
        return inputs;
    }

    @Override
    public boolean matches(CraftingInput input, net.minecraft.world.level.Level level) {
        TradeUpConfig config = TradeUpRegistry.get();
        if (!config.enabled()) {
            return false;
        }
        List<TradeUpConfig.TradeUpInput> inputs = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            TradeUpConfig.TradeUpInput one = inputOf(stack);
            if (one == null) {
                // Any non-stamped item poisons the craft (the whole grid is
                // consumed on take, so a mixed grid must not produce).
                return false;
            }
            inputs.add(one);
        }
        TradeUpConfig.TradeUpPlan plan = config.plan(inputs);
        if (plan == null) {
            return false;
        }
        // v2.1.1 RP-05: server-side veto hook (KubeJS). Client previews fire
        // nothing — the authoritative match runs on the server.
        if (!level.isClientSide()) {
            TradeUpAttemptEvent attempt = new TradeUpAttemptEvent(
                    plan.boxId(), plan.sourceGrade(), plan.targetGrade(), inputs.size());
            CsgoBus.post(attempt);
            if (attempt.isCanceled()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        TradeUpConfig config = TradeUpRegistry.get();
        List<TradeUpConfig.TradeUpInput> inputs = inputsOf(input);
        if (inputs.size() != config.count()) {
            return ItemStack.EMPTY;
        }
        TradeUpConfig.TradeUpPlan plan = config.plan(inputs);
        if (plan == null) {
            return ItemStack.EMPTY;
        }
        Identifier boxId;
        try {
            boxId = Identifier.parse(plan.boxId());
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
        var def = BoxRegistry.get(boxId);
        if (def == null) {
            return ItemStack.EMPTY;
        }
        ItemStack boxStack = new ItemStack(ModItems.itemForBox(boxId, def.isTerminal()));
        if (boxStack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        GradeMap<ItemStack> pool = GradeMapCache.get(plan.boxId(),
                () -> ItemCsgoBox.buildGradeMap(boxStack));

        Random rng = new Random(new SecureRandom().nextLong());
        ItemStack picked = ItemStack.EMPTY;
        for (int attempt = 0; attempt < MAX_PICK_ATTEMPTS && picked.isEmpty(); attempt++) {
            ItemStack drawn = pool.pickRandom(rng, plan.targetGrade());
            ItemStack resolved = drawn.isEmpty() ? null
                    : BoxItemResolver.resolveTradeUpOutput(drawn.copy(), rng);
            if (resolved != null && !resolved.isEmpty()) {
                picked = resolved;
            }
        }
        if (picked.isEmpty()) {
            return ItemStack.EMPTY;
        }

        ItemCsgoBox.setGrade(picked, plan.targetGrade());
        picked.set(ItemCsgoBox.BOX_ID.get(), boxId);
        // Fresh wear roll, same semantics as an open of the target grade.
        // 26.x drift: only DAMAGE is written (OpenService.applyWearDamage).
        if (CsgoBox.CONFIG.damageItemByWear() && picked.getMaxDamage() > 0) {
            int maxDamage = picked.getMaxDamage();
            float wear = def.sampleWear(rng);
            int damage = Math.max(0, Math.min(Math.round(wear * maxDamage), maxDamage - 1));
            picked.set(DataComponents.DAMAGE, damage);
        }
        return picked;
    }

    @Override
    @SuppressWarnings("unchecked")
    public net.minecraft.world.item.crafting.RecipeSerializer<? extends CustomRecipe> getSerializer() {
        // The registry holds RecipeSerializer<?>; our entry is our own type.
        return (net.minecraft.world.item.crafting.RecipeSerializer<? extends CustomRecipe>)
                ModRecipes.TRADE_UP_SERIALIZER.get();
    }

}
