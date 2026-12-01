package com.reclizer.csgobox.forge_26_1_2.box;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import com.reclizer.csgobox.forge_26_1_2.item.ItemCsgoBox;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * v2.0.1 open-time item resolution: applies the {@code csgobox:item_spec}
 * marker carried by box JSON items that cannot be fixed at load time —
 * count ranges ({@code {"c":[min,max]}}), random enchant
 * ({@code {"e":...}}) and loot-table references ({@code {"l":"ns:path"}}).
 *
 * <p>Server-authoritative: only the server resolves specs (the open handler
 * and the terminal buy handler), so crafted packets cannot force a reroll or
 * a specific loot outcome. The strip preview shows the parsed base item
 * (minimum count / base model / barrel placeholder).</p>
 */
public final class BoxItemResolver {

    private BoxItemResolver() {
    }

    /**
     * Resolves the spec of {@code stack} in place and returns it. Plain items
     * (no marker) pass through unchanged. Loot-table entries return a random
     * draw of the referenced table (possibly multiple stacks merged into the
     * first slot; empty tables return an empty stack).
     */
    public static ItemStack resolve(ItemStack stack, ServerLevel level, Random rng) {
        if (stack == null || stack.isEmpty()) {
            return stack;
        }
        String spec = stack.get(ItemCsgoBox.ITEM_SPEC.get());
        if (spec == null || spec.isBlank()) {
            return stack;
        }
        try {
            JsonObject obj = JsonParser.parseString(spec).getAsJsonObject();
            // Loot table first: it fully replaces the placeholder stack.
            if (obj.has("l")) {
                return resolveLootTable(obj.get("l").getAsString(), level, rng);
            }
            if (obj.has("c")) {
                JsonArray range = obj.get("c").getAsJsonArray();
                int min = range.get(0).getAsInt();
                int max = range.get(1).getAsInt();
                int count = min + (max > min ? rng.nextInt(max - min + 1) : 0);
                // A [min, max] wider than the item's stack size must not mint
                // an illegal oversized stack (config authoring error, but the
                // resolver runs server-side on every open).
                stack.setCount(Math.min(count, stack.getMaxStackSize()));
            }
            if (obj.has("e")) {
                applyRandomEnchant(stack, obj.get("e"), rng, level);
            }
            stack.remove(ItemCsgoBox.ITEM_SPEC.get());
            return stack;
        } catch (Exception e) {
            CsgoBox.LOGGER.warn("Failed to resolve item spec '{}': {}", spec, e.getMessage());
            stack.remove(ItemCsgoBox.ITEM_SPEC.get());
            return stack;
        }
    }

    /** Rolls the loot table once. Returns the first stack (or a merged stack
     *  when multiple items drop); an empty draw yields an empty stack. */
    private static ItemStack resolveLootTable(String tableId, ServerLevel level, Random rng) {
        try {
            ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse(tableId));
            LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
            LootParams params = new LootParams.Builder(level).create(LootTable.DEFAULT_PARAM_SET);
            var drops = table.getRandomItems(params, rng.nextLong());
            if (drops == null || drops.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack first = drops.get(0).copy();
            for (int i = 1; i < drops.size(); i++) {
                if (!first.isEmpty()) {
                    if (ItemStack.isSameItemSameComponents(first, drops.get(i))) {
                        int added = Math.min(first.getMaxStackSize() - first.getCount(), drops.get(i).getCount());
                        first.grow(added);
                    }
                    // different items in one draw: keep only the first (the
                    // box grants one item slot per roll).
                }
            }
            return first;
        } catch (Exception e) {
            CsgoBox.LOGGER.warn("Loot table '{}' failed to resolve: {}", tableId, e.getMessage());
            return ItemStack.EMPTY;
        }
    }

    /**
     * Applies a random enchantment to {@code stack}: pick a random enchantment
     * that can enchant it, roll a level in [minLevel, maxLevel] (or the
     * requested range/level), and add it to the item's enchantments. The
     * enchantment registry is dynamic (world-scoped), so it is read from the
     * level's registry access, never from {@code BuiltInRegistries}.
     */
    private static void applyRandomEnchant(ItemStack stack, com.google.gson.JsonElement enchantSpec, Random rng,
                                           ServerLevel serverLevel) {
        List<Holder<Enchantment>> candidates = new ArrayList<>();
        var lookup = serverLevel.registryAccess().lookup(Registries.ENCHANTMENT).orElse(null);
        if (lookup == null) {
            return;
        }
        lookup.listElements().forEach(holder -> {
            if (holder.value().canEnchant(stack)) {
                candidates.add(holder);
            }
        });
        applyEnchantFromCandidates(stack, enchantSpec, rng, candidates);
    }

    /**
     * v2.1.1 RP-01 trade-up output resolution: count ranges and random
     * enchants roll exactly as at open time, but loot-table placeholders are
     * not resolvable inside a crafting recipe (assemble() has no ServerLevel)
     * — they return null so the recipe re-picks from the pool. 26.x's
     * assemble carries no registry access at all and enchantments are a
     * dynamic registry, so enchant rolls read the live server registry
     * (preview rolls simply skip the enchant).
     */
    public static ItemStack resolveTradeUpOutput(ItemStack stack, Random rng) {
        if (stack == null || stack.isEmpty()) {
            return stack;
        }
        String spec = stack.get(ItemCsgoBox.ITEM_SPEC.get());
        if (spec == null || spec.isBlank()) {
            return stack;
        }
        try {
            JsonObject obj = JsonParser.parseString(spec).getAsJsonObject();
            if (obj.has("l")) {
                return null;
            }
            if (obj.has("c")) {
                JsonArray range = obj.get("c").getAsJsonArray();
                int min = range.get(0).getAsInt();
                int max = range.get(1).getAsInt();
                int count = min + (max > min ? rng.nextInt(max - min + 1) : 0);
                stack.setCount(Math.min(count, stack.getMaxStackSize()));
            }
            if (obj.has("e")) {
                applyTradeUpEnchant(stack, obj.get("e"), rng);
            }
            stack.remove(ItemCsgoBox.ITEM_SPEC.get());
            return stack;
        } catch (Exception e) {
            CsgoBox.LOGGER.warn("Failed to resolve trade-up spec '{}': {}", spec, e.getMessage());
            stack.remove(ItemCsgoBox.ITEM_SPEC.get());
            return stack;
        }
    }

    /** Random enchant for the crafting context: same pick logic as
     *  {@link #applyRandomEnchant} but reading the live server registry
     *  (assemble has no level; preview rolls skip the enchant). */
    private static void applyTradeUpEnchant(ItemStack stack, com.google.gson.JsonElement enchantSpec, Random rng) {
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        var lookup = server.registryAccess().lookup(Registries.ENCHANTMENT).orElse(null);
        if (lookup == null) {
            return;
        }
        List<Holder<Enchantment>> candidates = new ArrayList<>();
        lookup.listElements().forEach(holder -> {
            if (holder.value().canEnchant(stack)) {
                candidates.add(holder);
            }
        });
        applyEnchantFromCandidates(stack, enchantSpec, rng, candidates);
    }

    /** Shared pick/range/id logic behind both enchant callers. */
    private static void applyEnchantFromCandidates(ItemStack stack, com.google.gson.JsonElement enchantSpec,
                                                   Random rng, List<Holder<Enchantment>> candidates) {
        if (candidates.isEmpty()) {
            return;
        }
        Holder<Enchantment> pick = candidates.get(rng.nextInt(candidates.size()));
        Enchantment ench = pick.value();
        int minLevel = ench.getMinLevel();
        int maxLevel = ench.getMaxLevel();
        if (enchantSpec.isJsonObject()) {
            JsonObject eo = enchantSpec.getAsJsonObject();
            try {
                if (eo.has("level") && eo.get("level").isJsonArray()) {
                    JsonArray lr = eo.get("level").getAsJsonArray();
                    int lo = Math.max(minLevel, lr.get(0).getAsInt());
                    int hi = Math.min(maxLevel, lr.get(1).getAsInt());
                    if (hi < lo) hi = lo;
                    minLevel = lo;
                    maxLevel = hi;
                } else if (eo.has("level") && eo.get("level").isJsonPrimitive()) {
                    int lvl = eo.get("level").getAsInt();
                    minLevel = Math.max(minLevel, Math.min(maxLevel, lvl));
                    maxLevel = minLevel;
                }
                if (eo.has("id")) {
                    // Restrict to the requested enchantment id when present.
                    String wantId = eo.get("id").getAsString();
                    Holder<Enchantment> match = null;
                    for (Holder<Enchantment> h : candidates) {
                        if (h.getRegisteredName().equals(wantId) && h.value().canEnchant(stack)) {
                            match = h;
                            break;
                        }
                    }
                    if (match == null) {
                        return;
                    }
                    pick = match;
                    ench = pick.value();
                }
            } catch (Exception ignored) {
                // fall back to the full random range
            }
        }
        int level = minLevel + (maxLevel > minLevel ? rng.nextInt(maxLevel - minLevel + 1) : 0);
        final int fLevel = level;
        final Holder<Enchantment> fPick = pick;
        EnchantmentHelper.updateEnchantments(stack, mutable ->
                mutable.set(fPick, fLevel));
    }
}
