package com.reclizer.csgobox.fabric_26_1_2.item;

import java.util.Locale;
import com.reclizer.csgobox.rarity.RarityProtocol;
import com.reclizer.csgobox.rarity.RarityMapRegistry;
import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.BoxOdds;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.mcshared26.box.GradeGroup;
import com.reclizer.csgobox.fabric_26_1_2.gui.BoxScreenOpener;
import com.google.common.base.Suppliers;
import com.mojang.serialization.Codec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class ItemCsgoBox extends Item {

    private static final ChatFormatting[] TOOLTIP_GRADE_COLORS = {
            ChatFormatting.BLUE,
            ChatFormatting.DARK_BLUE,
            ChatFormatting.DARK_PURPLE,
            ChatFormatting.RED,
            ChatFormatting.GOLD
    };

    /** Fabric form of the NeoForge DeferredRegister block: memoized
     *  Registry.register keeps the same supplier call-site shape. */
    private static <T> Supplier<DataComponentType<T>> registerDataComponent(
            String name, Supplier<DataComponentType<T>> factory) {
        Identifier id = Identifier.fromNamespaceAndPath(CsgoBox.MODID, name);
        return Suppliers.memoize(() -> Registry.register(
                BuiltInRegistries.DATA_COMPONENT_TYPE, id, factory.get()));
    }

    public static final Supplier<DataComponentType<Identifier>> BOX_ID =
            registerDataComponent("box_id", () ->
                    DataComponentType.<Identifier>builder()
                            .persistent(Identifier.CODEC)
                            .networkSynchronized(Identifier.STREAM_CODEC)
                            .build());

    /**
     * Rarity grade (1=consumer .. 5=classified) stamped onto the opened item
     * when it is granted to the player. The Armory Recycler reads this to
     * decide how many Armory Points an item is worth, so recycling stays
     * rarity-accurate without re-deriving grade from the (ambiguous) item id.
     */
    public static final Supplier<DataComponentType<Integer>> GRADE =
            registerDataComponent("grade", () ->
                    DataComponentType.<Integer>builder()
                            .persistent(Codec.INT)
                            .networkSynchronized(ByteBufCodecs.INT)
                            .build());

    /**
     * Unique per-terminal id, stamped by the server the first time the player
     * opens that terminal. The locked session binds to it so a timeout can
     * destroy THE terminal that was opened (and only that one), even after a
     * rename or a trip through a chest.
     */
    public static final Supplier<DataComponentType<String>> TERMINAL_UID =
            registerDataComponent("terminal_uid", () ->
                    DataComponentType.<String>builder()
                            .persistent(Codec.STRING)
                            .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                            .build());

    /**
     * Display name of the player whose live negotiation owns this terminal,
     * stamped by the server when a fresh session is created for the terminal.
     * The dealer reads it when another player opens a locked terminal ("去问问
     * xxx吧"), so the owner's name survives hand-offs, server restarts and the
     * owner being offline without needing a runtime profile lookup.
     */
    public static final Supplier<DataComponentType<String>> TERMINAL_OWNER =
            registerDataComponent("terminal_owner", () ->
                    DataComponentType.<String>builder()
                            .persistent(Codec.STRING)
                            .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                            .build());

    /**
     * Optional JSON spec for box items that need open-time resolution (v2.0.1):
     * count range {@code {"c":[min,max]}}, random enchant
     * {@code {"e":{"id":"...","level":[3,5]}}}, loot-table reference
     * {@code {"l":"namespace:path"}} — combined fields allowed. Absent on plain
     * items so the default network payload stays unchanged.
     */
    public static final Supplier<DataComponentType<String>> ITEM_SPEC =
            registerDataComponent("item_spec", () ->
                    DataComponentType.<String>builder()
                            .persistent(Codec.STRING)
                            .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                            .build());

    /**
     * v2.2 rarity protocol (docs/DESIGN-rarity-mapping.md): semantic rarity
     * key written alongside the grade on every opened item
     * (consumer/industrial/mil_spec/restricted/classified). External mods
     * read this instead of re-deriving rarity from item ids.
     */
    public static final Supplier<DataComponentType<String>> RARITY =
            registerDataComponent("rarity", () ->
                    DataComponentType.<String>builder()
                            .persistent(Codec.STRING)
                            .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                            .build());

    /** Semantic rarity key carried by the stack, or null for unstamped items. */
    public static String getSemanticRarity(ItemStack stack) {
        String stored = RarityProtocol.normalizeSemantic(stack.get(RARITY.get()));
        if (stored != null) {
            return stored;
        }
        Integer grade = stack.get(GRADE.get());
        return grade == null ? null : RarityProtocol.semanticForGrade(grade);
    }

    /**
     * Idempotent old-save migration: stamps the semantic rarity component on
     * items that only carry a legacy GRADE, deriving it from the grade.
     */
    public static String ensureRarity(ItemStack stack) {
        String stored = RarityProtocol.normalizeSemantic(stack.get(RARITY.get()));
        if (stored != null) {
            return stored;
        }
        Integer grade = stack.get(GRADE.get());
        if (grade == null) {
            return null;
        }
        String semantic = RarityProtocol.semanticForGrade(grade);
        stack.set(RARITY.get(), semantic);
        applyVanillaRarity(stack, grade);
        return semantic;
    }

    /**
     * Canonical grade stamping exit: writes the legacy grade, the semantic
     * rarity component and the optional data-driven vanilla target rarity.
     */
    public static void setGrade(ItemStack stack, int grade) {
        stack.set(GRADE.get(), grade);
        String semantic = RarityProtocol.semanticForGrade(grade);
        stack.set(RARITY.get(), semantic);
        applyVanillaRarity(stack, grade);
    }

    /** Explicit semantic rarity override (protocol API; does not touch grade). */
    public static void setRarity(ItemStack stack, String semantic) {
        String normalized = RarityProtocol.normalizeSemantic(semantic);
        if (normalized != null) {
            stack.set(RARITY.get(), normalized);
        }
    }

    private static void applyVanillaRarity(ItemStack stack, int grade) {
        String mapped = RarityMapRegistry.resolveForGrade(RarityProtocol.VANILLA_TARGET, grade);
        if (mapped == null) {
            return;
        }
        try {
            stack.set(DataComponents.RARITY, Rarity.valueOf(mapped.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) {
            // Unknown vanilla rarity name: the semantic component still applies.
        }
    }

    /** Eager registration during mod init (mirrors the DeferredRegister flush). */
    public static void registerDataComponents() {
        BOX_ID.get();
        GRADE.get();
        TERMINAL_UID.get();
        TERMINAL_OWNER.get();
        ITEM_SPEC.get();
        RARITY.get();
    }

    public ItemCsgoBox(Properties properties) {
        this(properties, 16);
    }

    /** Terminal machines are unstackable — every terminal owns its own uid/lock. */
    protected ItemCsgoBox(Properties properties, int maxStack) {
        super(properties.stacksTo(maxStack).rarity(Rarity.EPIC));
    }

    public static Optional<BoxDefinition> getDefinition(ItemStack stack) {
        Identifier id = getBoxId(stack);
        return id == null ? Optional.empty() : Optional.ofNullable(BoxRegistry.get(id));
    }

    public static Identifier getBoxId(ItemStack stack) {
        Identifier id = stack.get(BOX_ID.get());
        if (id != null) {
            return id;
        }
        // Fallback for vanilla /give: use the item's own registry id as the
        // default box_id so `/give @p csgobox:csgo_box` Just Works without any
        // components syntax. The player can still override via vanilla
        // components: `/give @p csgobox:csgo_box[csgobox:box_id='"csgobox:..."']`
        if (stack.getItem() instanceof ItemCsgoBox) {
            return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        }
        return null;
    }

    /** The terminal's unique id, or null when never opened (e.g. a fresh /give). */
    public static String getTerminalUid(ItemStack stack) {
        return stack.get(TERMINAL_UID.get());
    }

    /** Returns the terminal's unique id, stamping a fresh one on first use. */
    public static String ensureTerminalUid(ItemStack stack) {
        String uid = stack.get(TERMINAL_UID.get());
        if (uid == null) {
            uid = UUID.randomUUID().toString();
            stack.set(TERMINAL_UID.get(), uid);
        }
        return uid;
    }

    /** The stamped owner name of the terminal, or null when never opened. */
    public static String getTerminalOwner(ItemStack stack) {
        return stack.get(TERMINAL_OWNER.get());
    }

    /** Stamp the terminal's owner name (kept current on every fresh session). */
    public static void stampTerminalOwner(ItemStack stack, String name) {
        if (name != null && !name.isEmpty()) {
            stack.set(TERMINAL_OWNER.get(), name);
        }
    }

    public static ItemStack setBoxId(Identifier boxId, ItemStack stack) {
        if (stack.getItem() instanceof ItemCsgoBox) {
            stack.set(BOX_ID.get(), boxId);
            BoxDefinition def = BoxRegistry.get(boxId);
            if (def != null) {
                stack.set(DataComponents.CUSTOM_NAME, def.name());
                applyIcon(def, stack);
            }
        }
        return stack;
    }

    /**
     * v2.0.1: applies the configured {@code icon} to a box stack. An integer
     * value sets CustomModelData (pair with a resource pack); a {@code ns:path}
     * value sets the item-model component (26.x renders it directly, no pack).
     */
    static void applyIcon(BoxDefinition def, ItemStack stack) {
        def.icon().ifPresent(icon -> {
            try {
                int cmd = Integer.parseInt(icon);
                stack.set(DataComponents.CUSTOM_MODEL_DATA,
                        new CustomModelData(List.of(), List.of(), List.of(), List.of(cmd)));
            } catch (NumberFormatException e) {
                try {
                    stack.set(DataComponents.ITEM_MODEL, Identifier.parse(icon));
                } catch (Exception ex) {
                    CsgoBox.LOGGER.warn("Invalid icon '{}' for box {} — ignored", icon, def.id());
                }
            }
        });
    }

    /**
     * Client-side open entry: plays the open sound and opens the classic crate
     * screen (Shift → bulk overview). The terminal machine overrides this in
     * {@link ItemTerminal}. Only called from {@code ClickEvent} on the client;
     * never invoke on a dedicated server. The actual screen code lives in
     * {@link BoxScreenOpener} so server-side class loading stays client-free.
     */
    public void openScreen(ItemStack stack) {
        // v2.0.1: dispatch on the box definition rather than the item class.
        // Box items are generic now (identity in the box_id component), so a
        // terminal-type box handed out as csgo_box must still open the terminal UI.
        if (getDefinition(stack).map(BoxDefinition::isTerminal).orElse(false)) {
            BoxScreenOpener.openTerminal(stack);
        } else {
            BoxScreenOpener.openClassic(stack);
        }
    }

    public static int[] getRandom(ItemStack stack) {
        return getDefinition(stack)
                .map(BoxDefinition::getWeightArray)
                .orElseGet(() -> BoxGrades.DEFAULT_WEIGHTS.clone());
    }

    public static Map<ItemStack, Integer> getItemGroup(ItemStack stack) {
        Map<ItemStack, Integer> itemsMap = new LinkedHashMap<>();
        getDefinition(stack).ifPresent(def -> {
            List<GradeGroup> tiers = def.grades();
            for (int i = 0; i < tiers.size(); i++) {
                int gradeLevel = BoxGrades.levelAt(tiers.size(), i);
                for (ItemStack item : tiers.get(i).items()) {
                    if (!item.isEmpty()) {
                        itemsMap.put(item.copy(), gradeLevel);
                    }
                }
            }
        });
        return itemsMap;
    }

    /**
     * v2.0.1: builds the weighted grade pool for opening. Items with a
     * non-positive {@code weight} are excluded (authors disable entries
     * without deleting them); the rest are weighted inside their grade.
     */
    public static com.reclizer.csgobox.logic.GradeMap<ItemStack> buildGradeMap(ItemStack box) {
        Map<Integer, List<com.reclizer.csgobox.logic.GradeMap.Weighted<ItemStack>>> raw = new LinkedHashMap<>();
        getDefinition(box).ifPresent(def -> {
            List<GradeGroup> tiers = def.grades();
            for (int t = 0; t < tiers.size(); t++) {
                int gradeLevel = BoxGrades.levelAt(tiers.size(), t);
                GradeGroup grade = tiers.get(t);
                for (int i = 0; i < grade.items().size(); i++) {
                    ItemStack item = grade.items().get(i);
                    if (item == null || item.isEmpty()) continue;
                    int w = grade.itemWeightAt(i);
                    if (w <= 0) continue;
                    raw.computeIfAbsent(gradeLevel, k -> new java.util.ArrayList<>())
                            .add(new com.reclizer.csgobox.logic.GradeMap.Weighted<>(item, w));
                }
            }
        });
        return com.reclizer.csgobox.logic.GradeMap.fromWeighted(raw,
                stack -> !stack.isEmpty(), ItemStack::copy);
    }

    public static Identifier getKey(ItemStack stack) {
        return getDefinition(stack)
                .map(BoxDefinition::keyItem)
                .orElse(null);
    }

    /** v2.x: every accepted key id (primary + extras); empty = keyless. */
    public static java.util.List<String> getAcceptedKeys(ItemStack stack) {
        return getDefinition(stack).map(BoxDefinition::acceptedKeys)
                .orElseGet(java.util.List::of);
    }

    @Override
    public Component getName(ItemStack stack) {
        return getDefinition(stack)
                .map(BoxDefinition::name)
                .orElseGet(() -> super.getName(stack));
    }

    /** Per-grade tooltip line cap. The full list stays reachable via
     *  {@code /csbox info} and the JEI/REI probability tables; an oversized
     *  crate otherwise pushes its tooltip past the screen edge. */
    private static final int MAX_TOOLTIP_ITEMS_PER_GRADE = 8;

    /**
     * v2.0.2 perf: vanilla re-invokes {@link #appendHoverText} every frame the
     * tooltip is visible, so the grade list is built once per (definition,
     * advanced) pair and cached. Keyed on the definition instance — a reload
     * constructs fresh {@link BoxDefinition} objects, which invalidates the
     * cache naturally without hooks. Render-thread only, single slot.
     */
    private record TooltipKey(BoxDefinition def, boolean advanced) {
    }

    private static TooltipKey sTooltipKey;
    private static List<Component> sTooltipLines = List.of();

    /** Adds the configured box contents to the item tooltip. */
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                TooltipDisplay display, Consumer<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        if (display.hideTooltip()) {
            return;
        }
        tooltipComponents.accept(Component.translatable("tooltips.csgobox.item.cs_box").withStyle(ChatFormatting.GRAY));
        getDefinition(stack).ifPresent(def -> {
            TooltipKey key = new TooltipKey(def, tooltipFlag.isAdvanced());
            if (!key.equals(sTooltipKey)) {
                sTooltipKey = key;
                sTooltipLines = buildTooltipLines(def, key.advanced());
            }
            for (Component line : sTooltipLines) {
                tooltipComponents.accept(line);
            }
        });
    }

    /** Builds the full grade/probability line list for one tooltip cache slot. */
    private static List<Component> buildTooltipLines(BoxDefinition def, boolean advanced) {
        List<Component> lines = new ArrayList<>();
        if (def.openCost() > 0) {
            lines.add(Component.translatable("tooltips.csgobox.item.open_cost",
                    String.valueOf(def.openCost())).withStyle(ChatFormatting.GRAY));
        }
        if (def.availableFromMs() > 0L || def.availableUntilMs() > 0L) {
            lines.add(Component.translatable("tooltips.csgobox.item.window",
                    def.windowText(), def.windowTextUntil()).withStyle(ChatFormatting.GRAY));
        }
        // v2.1.1: required key line (any-of aware) so players can see which
        // keys open the box without visiting the terminal or a recipe viewer.
        List<String> acceptedKeyIds = def.acceptedKeys();
        if (!acceptedKeyIds.isEmpty()) {
            List<String> keyNames = new ArrayList<>();
            for (String keyId : acceptedKeyIds) {
                Identifier keyRl;
                try {
                    keyRl = Identifier.parse(keyId);
                } catch (Exception e) {
                    continue;
                }
                Item keyItem = BuiltInRegistries.ITEM.get(keyRl).map(Holder.Reference::value).orElse(null);
                if (keyItem != null && keyItem != Items.AIR) {
                    keyNames.add(keyItem.getDefaultInstance().getHoverName().getString());
                }
            }
            if (!keyNames.isEmpty()) {
                lines.add(Component.translatable(
                        keyNames.size() > 1 ? "tooltips.csgobox.item.key_any" : "tooltips.csgobox.item.key",
                        String.join(", ", keyNames)).withStyle(ChatFormatting.GRAY));
            }
        }
        int[] weights = def.getWeightArray();
        boolean showChances = advanced && !def.hideOdds();
        int tierCount = def.grades().size();
        for (int i = 0; i < tierCount; i++) {
            GradeGroup grade = def.grades().get(i);
            // Positional tiers: the list runs highest → lowest, so the level
            // of index i is tierCount - i and its weight slot is level - 1.
            // (The old code indexed the low→high weights array with the
            // high→low list index, which scrambled advanced tooltips.)
            int level = BoxGrades.levelAt(tierCount, i);
            ChatFormatting color = level - 1 < TOOLTIP_GRADE_COLORS.length
                    ? TOOLTIP_GRADE_COLORS[level - 1] : ChatFormatting.WHITE;
            if (level - 1 < weights.length && weights[level - 1] > 0) {
                if (showChances) {
                    // Server-authoritative odds, same source as /csbox info and JEI.
                    double gradeChance = BoxOdds.gradeChance(weights, level);
                    lines.add(Component.translatable("tooltips.csgobox.item.grade_chance",
                            String.valueOf(level), BoxOdds.percent(gradeChance)).withStyle(color));
                    appendGradeItems(grade, color, lines, true, gradeChance);
                } else {
                    appendGradeItems(grade, color, lines, false, 0.0D);
                }
            } else {
                appendGradeItems(grade, color, lines, false, 0.0D);
            }
        }
        // "Gold" hint is legacy-tier vocabulary; custom tier sets skip it.
        if (tierCount >= BoxGrades.GRADE_COUNT && def.grades().stream().allMatch(g -> BoxGrades.gradeLevel(g.id()) > 0)) {
            lines.add(Component.translatable("gui.csgobox.csgo_box.label_gold").withStyle(ChatFormatting.YELLOW));
        }
        return List.copyOf(lines);
    }

    /** One line per item (weighted mode shows the per-item chance), capped at
     *  {@link #MAX_TOOLTIP_ITEMS_PER_GRADE} lines with a "+N more" summary. */
    private static void appendGradeItems(GradeGroup grade, ChatFormatting color, List<Component> lines,
                                         boolean weighted, double gradeChance) {
        int size = grade.items().size();
        long itemWeightSum = grade.positiveItemWeightSum();
        boolean useWeights = weighted && itemWeightSum != size;
        for (int j = 0; j < size; j++) {
            if (j == MAX_TOOLTIP_ITEMS_PER_GRADE) {
                lines.add(Component.translatable("tooltips.csgobox.item.more",
                        String.valueOf(size - j)).withStyle(ChatFormatting.GRAY));
                break;
            }
            ItemStack itemStack = grade.items().get(j);
            Component name = itemStack.getItem().getName(itemStack).copy().withStyle(color);
            if (useWeights) {
                lines.add(Component.translatable("tooltips.csgobox.item.item_chance",
                        name, BoxOdds.percent(BoxOdds.weightedItemChance(
                                gradeChance, grade.itemWeightAt(j), itemWeightSum)))
                        .withStyle(ChatFormatting.GRAY));
            } else {
                lines.add(name);
            }
        }
    }
}
