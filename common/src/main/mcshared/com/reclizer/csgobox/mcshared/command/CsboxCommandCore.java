package com.reclizer.csgobox.mcshared.command;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.PriceTable;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.logic.BoxStatsTracker;
import com.reclizer.csgobox.logic.PityPolicy;
import com.reclizer.csgobox.logic.PityTracker;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * The shared {@code /csbox} command tree (2026-11-29 command-tree sink):
 * moved from the eight platform {@code CsboxCommand} copies. Tree shape,
 * help/info/reload/validate/scope/give/upgrade/stats/top and {@code nbt hand} live here
 * byte-identical across all eight platforms; the era-sensitive touchpoints
 * are injected once via {@link Hooks} — the text factory (1.18.2 keeps
 * {@code new TranslatableComponent}), the {@code sendSuccess} form (supplier
 * on 1.19.4+, direct on 1.18.2), the permission check (26.x permissions API
 * vs {@code hasPermission(2)}), the box-id argument type
 * ({@code IdentifierArgument} vs {@code ResourceLocationArgument}), the
 * registry/item glue, and the click/hover chat wrappers (26.x record
 * {@code ClickEvent}s vs the pre-1.21.5 action form).
 *
 * <p>The whole {@code nbt look} body stays platform-side
 * ({@link Hooks#lookNbt()}): its entity/block serialization slots are
 * era-specific (26.x {@code TagValueOutput} + ValueOutput tree,
 * 1.21.x data components, NBT-era {@code tag.EntityTag}/{@code tag.BlockEntityTag}).
 * Its shared output tail is rendered here via
 * {@link #sendLookEntry(CommandSourceStack, JsonObject, String, String)}.</p>
 */
public final class CsboxCommandCore {

    /** Platform glue, bound once by the platform shell at class load. */
    public interface Hooks {
        // --- era text & delivery ---

        /** Era translatable factory ({@code Component.translatable} vs
         *  {@code new TranslatableComponent}). */
        Component text(String key, Object... args);

        /** Era literal factory ({@code Component.literal} vs
         *  {@code new TextComponent}). */
        Component literal(String s);

        /** {@code translatable(key)} with a trailing component appended
         *  (the {@code /csbox help} editor/tutorial lines). */
        Component textAppended(String key, Component tail);

        /** Applies color/underline format names — {@code "green"},
         *  {@code "yellow"}, {@code "aqua"}, {@code "underline"}
         *  ({@code ChatFormatting} on every era). */
        Component styled(Component body, String... formats);

        /** Click-to-copy wrapper (era {@code ClickEvent} forms inside). */
        Component copyable(Component body, String clipboard);

        /** Same copy-on-click wrapper with a custom hover label (the
         *  price-key fragment copies a different payload than the full
         *  item JSON). */
        Component copyableHover(Component body, String clipboard, Component hover);

        /** Click-to-open-URL wrapper (editor / tutorial help links). */
        Component urlLink(Component body, String url, Component hover);

        /** Era {@code sendSuccess} form (supplier on 1.19.4+, direct on 1.18.2). */
        void success(CommandSourceStack source, Component msg, boolean actionBar);

        /** 26.x permissions API vs {@code hasPermission(2)}. */
        boolean isGameMaster(CommandSourceStack source);

        /** RP-09 player display name (era: {@code getPlainTextName} vs
         *  {@code getName().getString()} — the same adapter the terminal
         *  session facade already carries per platform). */
        String playerName(ServerPlayer player);

        // --- box registry & ids ---

        /** All configured box ids in registry order. */
        List<String> boxIds();

        /** Box view by id string, or null when unknown. */
        CommandBoxView boxView(String boxId);

        /** Era-native box-id argument type ({@code IdentifierArgument} vs
         *  {@code ResourceLocationArgument}). */
        ArgumentType<?> boxIdArgument();

        /** Reads the box argument as an id string ({@code "ns:path"}). */
        String boxIdFrom(CommandContext<CommandSourceStack> ctx, String name);

        /** TAB completion over the registry ids (era-native id objects). */
        SuggestionProvider<CommandSourceStack> boxSuggestions();

        /** Registry namespace of an item's key ({@code BuiltInRegistries} vs
         *  {@code ForgeRegistries}). */
        String itemNamespace(ItemStack stack);

        // --- items & inventory ---

        /** New box stack stamped with {@code csgobox:box_id}
         *  ({@code ModItems.itemForBox} glue). */
        ItemStack boxStack(String boxId, boolean terminal, int count);

        /** Box id of a stack, or null (non-box stacks). */
        String boxIdOf(ItemStack stack);

        /** True when the stack is a box item of exactly this id (the
         *  {@code /csbox upgrade} consumable scan). */
        boolean isBoxStack(ItemStack stack, String boxId);

        /** Player inventory contents ({@code getNonEquipmentItems()} on 26.x,
         *  the {@code items} field on legacy eras). */
        Iterable<ItemStack> inventoryItems(ServerPlayer player);

        // --- serialization glue ---

        /** {@code BoxItemCodec.serializeItemStack} (platform copy). */
        JsonObject serializeItem(ItemStack stack);

        /** {@code BoxItemCodec.gson()} (platform copy). */
        Gson codecGson();

        // --- config / reload / validation ---

        /** {@code reloadPreserving} + definition broadcast; returns the
         *  registry size after the reload. */
        int reloadConfigs();

        /** The {@code config/csbox} directory ({@code FMLPaths} /
         *  {@code FabricLoader} glue). */
        Path configDir();

        /** Dry-run one box JSON (wraps {@code BoxJsonLoader.ValidateResult}). */
        ValidationReport validateFile(Path file);

        /** Dry-run the central {@code _prices.json} table. */
        ValidationReport validatePriceTable();

        /** Last load errors, already rendered to chat components. */
        List<Component> loadErrors();

        /** RP-09: whether {@code /csbox top} is enabled in the server config
         *  (stat collection keeps running either way). */
        boolean topBoardEnabled();

        // --- platform-owned executors ---

        /** The {@code /csbox nbt look} body — its entity/block
         *  serialization is era-specific and stays platform-side. */
        Command<CommandSourceStack> lookNbt();

        /** {@code EditorCommand.EDITOR_URL} — shared with the
         *  {@code /csbox help} editor link. */
        String editorUrl();
    }

    private static volatile Hooks HOOKS;

    /** Bound once by the platform shell (static initializer), before any
     *  command can execute. */
    public static void bind(Hooks hooks) {
        HOOKS = hooks;
    }

    private static Hooks hooks() {
        Hooks h = HOOKS;
        if (h == null) {
            throw new IllegalStateException(
                    "CsboxCommandCore: platform hooks not bound; "
                            + "the shell must call bind() in its static initializer");
        }
        return h;
    }

    private static final int MAX_NBT_CHARS = 20000;

    /** Leaderboard rows rendered by {@code /csbox top}. */
    private static final int TOP_LIMIT = 10;

    /** Online tutorial mirror, kept in sync with docs/tutorials/ in the repo. */
    private static final String TUTORIAL_URL = "https://gitee.com/hou-xiangling/CS2-Box/tree/main/docs/tutorials";

    /**
     * Exception types need the era text factory, so they initialize lazily
     * (first executor run) — never during class load, which happens inside
     * the shell's static initializer before {@link #bind}.
     */
    private static final class Ex {
        static final DynamicCommandExceptionType BOX_NOT_FOUND = new DynamicCommandExceptionType(
                id -> hooks().text("commands.csgobox.info.not_found", id));
        static final SimpleCommandExceptionType NBT_EMPTY = new SimpleCommandExceptionType(
                hooks().text("commands.csgobox.nbt.hand.empty"));
    }

    private CsboxCommandCore() {
    }

    // --- Command tree ---

    /** Registers the full {@code /csbox} tree. Loader glue (event or fabric
     *  entrypoint call) stays in the platform shell. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        Hooks h = hooks();
        dispatcher.register(
            Commands.literal("csbox")
                .executes(CsboxCommandCore::showHelp)
                .then(Commands.literal("help")
                        .executes(CsboxCommandCore::showHelp))
                .then(Commands.literal("info")
                        .requires(CsboxCommandCore::isGameMaster)
                        .executes(CsboxCommandCore::showInfoOverview)
                        .then(Commands.argument("box", h.boxIdArgument())
                                .suggests(h.boxSuggestions())
                                .executes(ctx -> showBoxInfo(ctx, h.boxIdFrom(ctx, "box"))))
                        .then(Commands.literal("error")
                                .executes(ctx -> showLoadErrors(ctx.getSource()))))
                .then(Commands.literal("reload")
                        .requires(CsboxCommandCore::isGameMaster)
                        .executes(CsboxCommandCore::reloadBoxes))
                .then(Commands.literal("validate")
                        .requires(CsboxCommandCore::isGameMaster)
                        .executes(CsboxCommandCore::validateAll)
                        .then(Commands.argument("box", h.boxIdArgument())
                                .suggests(h.boxSuggestions())
                                .executes(ctx -> validateBox(ctx, h.boxIdFrom(ctx, "box")))))
                .then(Commands.literal("scope")
                        .requires(CsboxCommandCore::isGameMaster)
                        .executes(CsboxCommandCore::showScope))
                .then(Commands.literal("give")
                        .requires(CsboxCommandCore::isGameMaster)
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("box", h.boxIdArgument())
                                        .suggests(h.boxSuggestions())
                                        .executes(ctx -> giveBox(ctx, 1))
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 6400))
                                                .executes(ctx -> giveBox(ctx, IntegerArgumentType.getInteger(ctx, "count")))))))
                .then(Commands.literal("upgrade")
                        .executes(CsboxCommandCore::upgradeBox))
                .then(Commands.literal("stats")
                        .executes(CsboxCommandCore::showOwnStats)
                        .then(Commands.argument("targets", EntityArgument.players())
                                .requires(CsboxCommandCore::isGameMaster)
                                .executes(CsboxCommandCore::showPlayerStats)))
                .then(Commands.literal("top")
                        .requires(CsboxCommandCore::isGameMaster)
                        .executes(ctx -> showTop(ctx, 7))
                        .then(Commands.argument("days",
                                IntegerArgumentType.integer(1, BoxStatsTracker.RETENTION_DAYS))
                                .executes(ctx -> showTop(ctx, IntegerArgumentType.getInteger(ctx, "days")))))
                .then(Commands.literal("nbt")
                        .then(Commands.literal("hand")
                                .executes(CsboxCommandCore::showHandNbt))
                        .then(Commands.literal("look")
                                .executes(hooks().lookNbt())))
        );
    }

    private static boolean isGameMaster(CommandSourceStack source) {
        return hooks().isGameMaster(source);
    }

    // --- Help ---

    /**
     * v2.x upgrade path: the HELD box must declare an "upgrade" rule
     * (target + consume); consuming {@code consume} copies of the held box
     * from the inventory grants one target box. All players (no OP).
     */
    private static int upgradeBox(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ItemStack held = player.getMainHandItem();
        String heldBoxId = h.boxIdOf(held);
        CommandBoxView def = heldBoxId == null ? null : h.boxView(heldBoxId);
        if (def == null) {
            h.success(source, h.text("commands.csgobox.upgrade.need_box"), false);
            return 0;
        }
        if (!def.hasUpgradeRule()) {
            h.success(source, h.text("commands.csgobox.upgrade.no_rule"), false);
            return 0;
        }
        String targetId = def.upgradeTarget();
        int consume = def.upgradeConsume();
        CommandBoxView targetDef = h.boxView(targetId);
        if (targetDef == null) {
            h.success(source, h.text("commands.csgobox.upgrade.target_missing", targetId), false);
            return 0;
        }
        boolean creative = player.getAbilities().instabuild;
        if (!creative) {
            // Count consumable copies of the HELD box's own type; the held stack itself does not count.
            int available = 0;
            for (ItemStack stack : h.inventoryItems(player)) {
                if (stack != null && !stack.isEmpty() && stack != held
                        && h.isBoxStack(stack, heldBoxId)) {
                    available += stack.getCount();
                }
            }
            if (available < consume) {
                h.success(source, h.text("commands.csgobox.upgrade.need_copies", consume, available), false);
                return 0;
            }
            int remaining = consume;
            for (ItemStack stack : h.inventoryItems(player)) {
                if (remaining <= 0) break;
                if (stack != null && !stack.isEmpty() && stack != held
                        && h.isBoxStack(stack, heldBoxId)) {
                    int take = Math.min(remaining, stack.getCount());
                    stack.shrink(take);
                    remaining -= take;
                }
            }
        }
        ItemStack grant = h.boxStack(targetId, targetDef.isTerminal(), 1);
        if (!player.getInventory().add(grant)) {
            player.drop(grant, false);
        }
        h.success(source, h.text("commands.csgobox.upgrade.done",
                def.name(), consume, targetDef.name()), false);
        return 1;
    }

    // --- RP-09 stats & leaderboard ---

    /** {@code /csbox stats} — own stats; every player, no OP. */
    private static int showOwnStats(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        Hooks h = hooks();
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        return showStatsFor(h, ctx.getSource(), player, h.playerName(player));
    }

    /** {@code /csbox stats <players>} — permission level 2; one block per target. */
    private static int showPlayerStats(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        for (ServerPlayer target : EntityArgument.getPlayers(ctx, "targets")) {
            showStatsFor(h, source, target, h.playerName(target));
        }
        return Command.SINGLE_SUCCESS;
    }

    /** One player's stats block: lifetime opens, per-grade counts, wear
     *  accumulation and the per-box pity progress — a read-only passthrough
     *  of {@link PityTracker} (nothing here ever mutates tracker state). */
    private static int showStatsFor(Hooks h, CommandSourceStack source, ServerPlayer player, String name) {
        String key = player.getStringUUID();
        BoxStatsTracker.PlayerSnapshot s = BoxStatsTracker.snapshot(key);
        if (s == null) {
            h.success(source, h.text("commands.csgobox.stats.none", name), false);
            return 0;
        }
        h.success(source, h.text("commands.csgobox.stats.header", name), false);
        h.success(source, h.text("commands.csgobox.stats.total",
                String.valueOf(s.totalOpens())), false);
        List<String> grades = new ArrayList<>();
        for (int level = 1; level <= BoxGrades.MAX_GRADES; level++) {
            int count = s.gradeCounts()[level];
            if (count > 0) {
                grades.add(h.text("gui.csgobox.csgo_box.grade_n", level).getString()
                        + " × " + count);
            }
        }
        if (!grades.isEmpty()) {
            h.success(source, h.text("commands.csgobox.stats.grades", String.join(", ", grades)), false);
        }
        if (s.wearTotal() > 0) {
            h.success(source, h.text("commands.csgobox.stats.wear",
                    String.format("%.2f", s.wearTotal())), false);
        }
        List<Component> pityLines = new ArrayList<>();
        for (String boxId : h.boxIds()) {
            CommandBoxView def = h.boxView(boxId);
            if (def == null) {
                continue;
            }
            Optional<PityPolicy> pity = def.pity();
            if (pity.isEmpty()) {
                continue;
            }
            int streak = PityTracker.missStreak(key, boxId);
            pityLines.add(h.text("commands.csgobox.stats.pity_entry", boxId,
                    String.valueOf(streak), String.valueOf(pity.get().every()),
                    String.valueOf(pity.get().targetLevel())));
        }
        if (!pityLines.isEmpty()) {
            h.success(source, h.text("commands.csgobox.stats.pity_header"), false);
            for (Component line : pityLines) {
                h.success(source, line, false);
            }
        }
        return Command.SINGLE_SUCCESS;
    }

    /** {@code /csbox top [days]} — permission level 2 plus the server config
     *  switch; {@code days} defaults to 7 and is capped at the tracker
     *  retention window. */
    private static int showTop(CommandContext<CommandSourceStack> ctx, int days) {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        if (!h.topBoardEnabled()) {
            h.success(source, h.text("commands.csgobox.top.disabled"), false);
            return 0;
        }
        List<BoxStatsTracker.TopEntry> rows = BoxStatsTracker.top(days, TOP_LIMIT);
        if (rows.isEmpty()) {
            h.success(source, h.text("commands.csgobox.top.empty", String.valueOf(days)), false);
            return 0;
        }
        h.success(source, h.text("commands.csgobox.top.header", String.valueOf(days)), false);
        int rank = 1;
        for (BoxStatsTracker.TopEntry row : rows) {
            h.success(source, h.text("commands.csgobox.top.entry", String.valueOf(rank),
                    row.playerName(), String.valueOf(row.openCount())), false);
            rank++;
        }
        return rows.size();
    }

    // --- Query handlers ---

    /** Help is visible to everyone; carries clickable links to the web editor and the online tutorial mirror. */
    private static int showHelp(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        h.success(source, h.text("commands.csgobox.help.title"), false);
        h.success(source, h.text("commands.csgobox.help.line.info"), false);
        h.success(source, h.text("commands.csgobox.help.line.reload"), false);
        h.success(source, h.text("commands.csgobox.help.line.validate"), false);
        h.success(source, h.text("commands.csgobox.help.line.scope"), false);
        h.success(source, h.text("commands.csgobox.help.line.give_vanilla"), false);
        h.success(source, h.text("commands.csgobox.help.line.give"), false);
        h.success(source, h.text("commands.csgobox.help.line.upgrade"), false);
        h.success(source, h.text("commands.csgobox.help.line.stats"), false);
        h.success(source, h.text("commands.csgobox.help.line.top"), false);
        h.success(source, h.text("commands.csgobox.help.line.nbt"), false);
        h.success(source, h.textAppended("commands.csgobox.help.line.editor",
                editorLink(h)), false);
        h.success(source, h.textAppended("commands.csgobox.help.line.tutorial",
                tutorialOnlineLink(h)), false);
        h.success(source, h.text("commands.csgobox.help.footer"), false);
        return Command.SINGLE_SUCCESS;
    }

    /** Web editor link shown by /csbox help — same URL as the /csbox editor subcommand. */
    private static Component editorLink(Hooks h) {
        String url = h.editorUrl();
        return h.urlLink(h.styled(h.literal(url), "green", "underline"), url,
                h.text("commands.csgobox.editor.hover"));
    }

    /** Opens the online tutorial mirror in the player's browser. */
    private static Component tutorialOnlineLink(Hooks h) {
        return h.urlLink(h.styled(h.text("commands.csgobox.help.tutorial.online"), "aqua", "underline"),
                TUTORIAL_URL, h.text("commands.csgobox.help.tutorial.online_hover"));
    }

    /** Requires permission level 2. Prints the identity keys {@code scope}
     *  rules are matched against on this save / server — the values to copy
     *  into {@code "scope": {"only": [...]}}. */
    private static int showScope(CommandContext<CommandSourceStack> ctx) {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        if (!ServerIdentity.isBound()) {
            h.success(source, h.text("commands.csgobox.scope.unbound"), false);
            return 0;
        }
        Set<String> keys = ServerIdentity.keys();
        h.success(source, h.text("commands.csgobox.scope.header", String.valueOf(keys.size())), false);
        String explicit = ServerIdentity.explicitId();
        for (String key : keys) {
            String role = key.equals(explicit) ? "key_explicit" : "key_auto";
            h.success(source, h.textAppended("commands.csgobox.scope." + role,
                    h.styled(h.literal(key), "aqua")), false);
        }
        h.success(source, h.text("commands.csgobox.scope.canonical",
                ServerIdentity.canonicalKey()), false);
        return keys.size();
    }

    /** Requires permission level 2; lists all boxes then any load errors. */
    private static int showInfoOverview(CommandContext<CommandSourceStack> ctx) {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        List<String> ids = h.boxIds();
        if (ids.isEmpty()) {
            h.success(source, h.text("commands.csgobox.list.empty"), false);
        } else {
            h.success(source, h.text("commands.csgobox.list.header",
                    String.valueOf(ids.size())), false);
            for (String id : ids) {
                CommandBoxView def = h.boxView(id);
                if (def != null) {
                    int gradeCount = def.grades().size();
                    int itemCount = def.grades().stream().mapToInt(g -> g.items().size()).sum();
                    h.success(source, h.text("commands.csgobox.list.entry",
                            id, def.name().getString(), String.valueOf(gradeCount), String.valueOf(itemCount)), false);
                }
            }
        }
        showNamespaceSummary(source, ids);
        return showLoadErrors(source);
    }

    /**
     * 来源模组统计：把所有箱子的全部档位物品按注册表命名空间分组计数，帮助
     * 整合包作者一眼看出「这套箱子开得出哪些模组的货」（联动数据包核对用）。
     */
    private static void showNamespaceSummary(CommandSourceStack source, List<String> ids) {
        Hooks h = hooks();
        Map<String, Integer> byNamespace = new TreeMap<>();
        for (String id : ids) {
            CommandBoxView def = h.boxView(id);
            if (def == null) {
                continue;
            }
            for (CommandGradeView grade : def.grades()) {
                for (ItemStack item : grade.items()) {
                    if (item.isEmpty()) {
                        continue;
                    }
                    String ns = h.itemNamespace(item);
                    byNamespace.merge(ns, 1, Integer::sum);
                }
            }
        }
        if (byNamespace.isEmpty()) {
            return;
        }
        h.success(source, h.text("commands.csgobox.list.mod_summary_header"), false);
        byNamespace.forEach((ns, count) ->
                h.success(source, h.text("commands.csgobox.list.mod_summary_entry",
                        ns, String.valueOf(count)), false));
    }

    /** Requires permission level 2. */
    private static int showBoxInfo(CommandContext<CommandSourceStack> ctx, String boxId)
            throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        CommandBoxView def = getBoxOrThrow(boxId);
        h.success(source, h.text("commands.csgobox.info.header",
                boxId, def.name().getString()), false);
        if (!def.isTerminal()) {
            h.success(source, h.text("commands.csgobox.info.key",
                    def.keyItemText()), false);
        }
        h.success(source, h.text("commands.csgobox.info.drop_rate",
                String.format("%.0f", def.dropRate() * 100)), false);
        if (!def.entityDropRates().isEmpty()) {
            h.success(source, h.text("commands.csgobox.info.entity_drop_rates_header"), false);
            def.entityDropRates().forEach((entity, rate) ->
                h.success(source, h.text("commands.csgobox.info.entity_drop_rate_entry",
                        String.valueOf(entity), String.format("%.0f", rate * 100)), false)
            );
        }
        if (!def.dropEntities().isEmpty()) {
            StringBuilder sb = new StringBuilder();
            int maxShow = 5;
            for (int i = 0; i < Math.min(def.dropEntities().size(), maxShow); i++) {
                if (i > 0) sb.append(", ");
                sb.append(def.dropEntities().get(i));
            }
            if (def.dropEntities().size() > maxShow) {
                sb.append(", ... (").append(def.dropEntities().size()).append(" total)");
            }
            h.success(source, h.text("commands.csgobox.info.drop_entities", sb.toString()), false);
        }
        h.success(source, h.text("commands.csgobox.info.grades_header",
                String.valueOf(def.grades().size())), false);
        for (int i = 0; i < def.grades().size(); i++) {
            CommandGradeView grade = def.grades().get(i);
            boolean weighted = grade.positiveItemWeightSum() != grade.items().size();
            h.success(source, h.text("commands.csgobox.info.grade_entry",
                    grade.id(), String.valueOf(grade.weight()), String.valueOf(grade.items().size())), false);
            List<ItemStack> displayItems = grade.items().stream().limit(5).toList();
            for (int j = 0; j < displayItems.size(); j++) {
                final int itemIndex = j;
                ItemStack item = displayItems.get(j);
                if (weighted) {
                    h.success(source, h.text("commands.csgobox.info.item_entry_weighted",
                            String.valueOf(itemIndex + 1), item.getHoverName().getString(),
                            String.valueOf(grade.itemWeightAt(itemIndex))), false);
                } else {
                    h.success(source, h.text("commands.csgobox.info.item_entry",
                            String.valueOf(itemIndex + 1), item.getHoverName().getString(), String.valueOf(item.getCount())), false);
                }
            }
            if (grade.items().size() > 5) {
                h.success(source, h.text("commands.csgobox.info.items_more",
                        String.valueOf(grade.items().size() - 5)), false);
            }
        }
        // v2.0.1 config flags.
        if (!def.enabled()) {
            h.success(source, h.text("commands.csgobox.info.flag_disabled"), false);
        }
        for (String req : def.requires()) {
            h.success(source, h.text("commands.csgobox.info.flag_requires", req), false);
        }
        def.icon().ifPresent(icon -> h.success(source,
                h.text("commands.csgobox.info.flag_icon", icon), false));
        if (def.discount() > 0F) {
            h.success(source, h.text("commands.csgobox.info.flag_discount",
                    String.format("%.0f", def.discount() * 100)), false);
        }
        if (def.stock() >= 0) {
            h.success(source, h.text("commands.csgobox.info.flag_stock",
                    String.valueOf(def.stock())), false);
        }
        if (def.maxPerPlayer() >= 0) {
            h.success(source, h.text("commands.csgobox.info.flag_max_per_player",
                    String.valueOf(def.maxPerPlayer())), false);
        }
        if (def.cooldownSeconds() > 0) {
            h.success(source, h.text("commands.csgobox.info.flag_cooldown",
                    String.valueOf(def.cooldownSeconds())), false);
        }
        if (!def.permission().isBlank()) {
            h.success(source, h.text("commands.csgobox.info.flag_permission",
                    def.permission()), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    /** Prints the last box JSON load errors, or a green confirmation when none. */
    private static int showLoadErrors(CommandSourceStack source) {
        Hooks h = hooks();
        List<Component> errors = h.loadErrors();
        if (errors.isEmpty()) {
            h.success(source, h.styled(h.text("commands.csgobox.errors.none"), "green"), false);
            return 0;
        }
        h.success(source, h.styled(h.text("commands.csgobox.errors.header",
                String.valueOf(errors.size())), "yellow"), false);
        for (Component err : errors) {
            h.success(source, err, false);
        }
        return errors.size();
    }

    // --- Admin handlers ---

    private static int reloadBoxes(CommandContext<CommandSourceStack> ctx) {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        int size = h.reloadConfigs();
        h.success(source, h.text("commands.csgobox.reload.success", size), false);
        return size;
    }

    // --- v2.0.1 dry-run validation ---

    /** Validates every config/csbox JSON without registering anything. */
    private static int validateAll(CommandContext<CommandSourceStack> ctx) {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        Path dir = h.configDir();
        int ok = 0;
        int bad = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : stream) {
                String name = p.getFileName().toString();
                if (name.startsWith("_")) continue;
                ValidationReport r = h.validateFile(p);
                if (r.ok()) {
                    ok++;
                } else {
                    bad++;
                    h.success(source, h.text("commands.csgobox.validate.fail",
                            name), false);
                    for (Component err : r.errors()) {
                        h.success(source, err, false);
                    }
                }
            }
        } catch (java.io.IOException e) {
            String msg = e.getMessage();
            h.success(source, h.text("commands.csgobox.validate.dir_error",
                    msg), false);
            return 0;
        }
        // v2.0.1+: the central price table (config/csbox/_prices.json) is part
        // of the validate surface; a malformed table is reported like a box.
        ValidationReport priceTable = h.validatePriceTable();
        if (!priceTable.ok()) {
            bad++;
            h.success(source, h.text("commands.csgobox.validate.fail",
                    "_prices"), false);
            for (Component err : priceTable.errors()) {
                h.success(source, err, false);
            }
        }
        h.success(source, h.text("commands.csgobox.validate.summary",
                String.valueOf(ok), String.valueOf(bad)), false);
        return bad == 0 ? ok : -bad;
    }

    /** Validates one box file (by box id → {@code config/csbox/<path>.json}). */
    private static int validateBox(CommandContext<CommandSourceStack> ctx, String boxId)
            throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        // Era id strings are "ns:path"; the file lives under the path part.
        String pathPart = boxId.substring(boxId.indexOf(':') + 1);
        Path dir = h.configDir();
        Path file = dir.resolve(pathPart + ".json").normalize();
        if (!file.startsWith(dir.normalize()) || !Files.exists(file)) {
            throw new SimpleCommandExceptionType(
                    h.text("commands.csgobox.validate.not_found", pathPart)).create();
        }
        ValidationReport r = h.validateFile(file);
        if (r.ok()) {
            h.success(source, h.text("commands.csgobox.validate.ok",
                    pathPart), false);
            for (Component err : r.errors()) {
                h.success(source, err, false);
            }
            return 1;
        }
        h.success(source, h.text("commands.csgobox.validate.fail",
                pathPart), false);
        for (Component err : r.errors()) {
            h.success(source, err, false);
        }
        return 0;
    }

    /**
     * v2.0.1: hands out a box definition. Registry entries are a fixed set now
     * (a box is data, not an item id), so this is the supported way to obtain
     * a box — it picks the fixed item when the id ships with the mod and the
     * generic {@code csgo_box} / {@code terminal} item otherwise, then stamps
     * {@code csgobox:box_id} onto the stack (platform glue in
     * {@link Hooks#boxStack}).
     */
    private static int giveBox(CommandContext<CommandSourceStack> ctx, int count)
            throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        String boxId = h.boxIdFrom(ctx, "box");
        CommandBoxView def = getBoxOrThrow(boxId);
        ItemStack stack = h.boxStack(boxId, def.isTerminal(), count);
        Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "targets");
        for (ServerPlayer player : players) {
            // Hand out legal stacks only: count can exceed maxStackSize (6400
            // cap in the command tree), so split into per-slot stacks like the
            // vanilla /give does instead of producing one oversized stack.
            int remaining = count;
            int maxStack = Math.max(1, stack.getMaxStackSize());
            while (remaining > 0) {
                int n = Math.min(remaining, maxStack);
                ItemStack give = stack.copy();
                give.setCount(n);
                if (!player.getInventory().add(give)) {
                    player.drop(give, false);
                }
                remaining -= n;
            }
        }
        h.success(source, h.text("commands.csgobox.give.success",
                String.valueOf(count), boxId, String.valueOf(players.size())), true);
        return players.size();
    }

    // --- Item tool ---

    /** Any player; prints the main hand item's serialized JSON. */
    private static int showHandNbt(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        Hooks h = hooks();
        CommandSourceStack source = ctx.getSource();
        ItemStack item = source.getPlayerOrException().getMainHandItem();
        if (item.isEmpty()) {
            throw Ex.NBT_EMPTY.create();
        }
        h.success(source, h.text("commands.csgobox.nbt.hand.header",
                item.getHoverName().getString()), false);
        try {
            JsonObject serialized = h.serializeItem(item);
            Gson gson = h.codecGson();
            String json = gson.toJson(serialized);
            if (json.length() > MAX_NBT_CHARS) {
                h.success(source, h.copyable(h.literal(json.substring(0, MAX_NBT_CHARS)), json), false);
                h.success(source, h.copyable(h.text("commands.csgobox.nbt.hand.truncated",
                        String.valueOf(json.length())), json), false);
            } else {
                h.success(source, h.copyable(h.literal(json), json), false);
            }
            h.success(source, h.copyable(
                    h.styled(h.text("commands.csgobox.nbt.hand.copy_button"), "green", "underline"),
                    json), false);
            PriceTable.variantId(serialized).ifPresent(variant -> {
                String itemId = serialized.getAsJsonPrimitive("id").getAsString();
                JsonObject priceKey = new JsonObject();
                priceKey.addProperty(itemId + "#" + variant, 0);
                String priceJson = gson.toJson(priceKey);
                h.success(source, h.copyableHover(
                        h.styled(h.text("commands.csgobox.nbt.hand.price_key", itemId + "#" + variant),
                                "green", "underline"),
                        priceJson,
                        h.text("commands.csgobox.nbt.hand.price_key.click_copy")), false);
            });
        } catch (Exception e) {
            h.success(source, h.text("commands.csgobox.nbt.hand.error",
                    e.getMessage()), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    // --- Shared nbt-look tail (the era body lives in the platform shell) ---

    /** Shared tail: header + full/truncated JSON + copy button + the
     *  mandatory _prices.json price-key line ({@code {itemId: 0}}, 0 =
     *  placeholder, edit to the real price). Public: the platform
     *  {@code nbt look} body (era serialization) calls this for both the
     *  block and the entity branch. */
    public static void sendLookEntry(CommandSourceStack source, JsonObject serialized,
            String priceItemId, String targetName) {
        Hooks h = hooks();
        h.success(source, h.text("commands.csgobox.nbt.look.header", targetName), false);
        String json = h.codecGson().toJson(serialized);
        if (json.length() > MAX_NBT_CHARS) {
            h.success(source, h.copyable(h.literal(json.substring(0, MAX_NBT_CHARS)), json), false);
            h.success(source, h.copyable(h.text("commands.csgobox.nbt.hand.truncated",
                    String.valueOf(json.length())), json), false);
        } else {
            h.success(source, h.copyable(h.literal(json), json), false);
        }
        h.success(source, h.copyable(
                h.styled(h.text("commands.csgobox.nbt.hand.copy_button"), "green", "underline"),
                json), false);
        JsonObject priceKey = new JsonObject();
        priceKey.addProperty(priceItemId, 0);
        String priceJson = h.codecGson().toJson(priceKey);
        h.success(source, h.copyableHover(
                h.styled(h.text("commands.csgobox.nbt.look.price_key", priceItemId),
                        "green", "underline"),
                priceJson,
                h.text("commands.csgobox.nbt.hand.price_key.click_copy")), false);
    }

    // --- Private helpers ---

    private static CommandBoxView getBoxOrThrow(String boxId) throws CommandSyntaxException {
        CommandBoxView def = hooks().boxView(boxId);
        if (def == null) {
            throw Ex.BOX_NOT_FOUND.create(boxId);
        }
        return def;
    }
}
