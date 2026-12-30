package com.reclizer.csgobox.forge_1_20_1.crafting;

import com.reclizer.csgobox.box.TradeUpConfig;
import com.reclizer.csgobox.box.TradeUpRegistry;
import com.reclizer.csgobox.forge_1_20_1.CsgoBox;
import com.reclizer.csgobox.forge_1_20_1.box.BoxItemResolver;
import com.reclizer.csgobox.forge_1_20_1.box.BoxRegistry;
import com.reclizer.csgobox.forge_1_20_1.event.TradeUpAttemptEvent;
import com.reclizer.csgobox.forge_1_20_1.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_20_1.item.ModItems;
import com.reclizer.csgobox.logic.GradeMap;
import com.reclizer.csgobox.logic.GradeMapCache;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.level.Level;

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
 * no ServerLevel; loot-only pool entries are re-picked) → grade + source-box
 * stamp → wear damage. Every roll derives its {@link Random} from a CSPRNG
 * (server-authoritative; the seed never leaves the server). The craft preview
 * rolls independently of the authoritative take-time roll.</p>
 */
public class TradeUpRecipe extends CustomRecipe {

    /** Re-pick budget when the pool keeps drawing loot-table placeholders. */
    private static final int MAX_PICK_ATTEMPTS = 8;

    public TradeUpRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    /** Stamped identity of one grid stack; null when not a stamped reward. */
    private static TradeUpConfig.TradeUpInput inputOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ItemCsgoBox.ensureRarity(stack);
        Integer grade = ItemCsgoBox.getGrade(stack);
        ResourceLocation boxId = ItemCsgoBox.getBoxId(stack);
        if (grade == null || boxId == null) {
            return null;
        }
        return new TradeUpConfig.TradeUpInput(boxId.toString(), grade);
    }

    private static List<TradeUpConfig.TradeUpInput> inputsOf(CraftingContainer container) {
        List<TradeUpConfig.TradeUpInput> inputs = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            TradeUpConfig.TradeUpInput one = inputOf(container.getItem(i));
            if (one != null) {
                inputs.add(one);
            }
        }
        return inputs;
    }

    @Override
    public boolean matches(CraftingContainer container, Level level) {
        TradeUpConfig config = TradeUpRegistry.get();
        if (!config.enabled()) {
            return false;
        }
        List<TradeUpConfig.TradeUpInput> inputs = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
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
        if (!level.isClientSide) {
            TradeUpAttemptEvent attempt = new TradeUpAttemptEvent(
                    plan.boxId(), plan.sourceGrade(), plan.targetGrade(), inputs.size());
            TradeUpAttemptEvent.BUS.post(attempt);
            if (attempt.isCanceled()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack assemble(CraftingContainer container, net.minecraft.core.RegistryAccess registries) {
        TradeUpConfig config = TradeUpRegistry.get();
        List<TradeUpConfig.TradeUpInput> inputs = inputsOf(container);
        if (inputs.size() != config.count()) {
            return ItemStack.EMPTY;
        }
        TradeUpConfig.TradeUpPlan plan = config.plan(inputs);
        if (plan == null) {
            return ItemStack.EMPTY;
        }
        ResourceLocation boxId = ResourceLocation.tryParse(plan.boxId());
        var def = boxId == null ? null : BoxRegistry.get(boxId);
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
        // NBT era: the reward's source box travels in the plain tag key (the
        // ItemCsgoBox.setBoxId helper is box-shaped — it renames + icons the
        // stack — so the reward stamps the raw key instead).
        picked.getOrCreateTag().putString(ItemCsgoBox.TAG_BOX_ID, boxId.toString());
        // Fresh wear roll, same semantics as an open of the target grade.
        if (CsgoBox.CONFIG.damageItemByWear() && picked.getMaxDamage() > 0) {
            int maxDamage = picked.getMaxDamage();
            float wear = def.sampleWear(rng);
            int damage = Math.max(0, Math.min(Math.round(wear * maxDamage), maxDamage - 1));
            picked.setDamageValue(damage);
        }
        return picked;
    }

    @Override
    public net.minecraft.world.item.crafting.RecipeSerializer<?> getSerializer() {
        return ModRecipes.TRADE_UP_SERIALIZER.get();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= TradeUpRegistry.get().count();
    }
}
