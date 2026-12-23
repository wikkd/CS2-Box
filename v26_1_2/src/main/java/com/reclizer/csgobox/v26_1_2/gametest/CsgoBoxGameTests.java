package com.reclizer.csgobox.v26_1_2.gametest;

import com.reclizer.csgobox.logic.BoxConstraintTracker;
import com.reclizer.csgobox.logic.PityPolicy;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.v26_1_2.CsgoBox;
import com.reclizer.csgobox.v26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.v26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.v26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.mcshared26.box.GradeGroup;
import com.reclizer.csgobox.mcshared26.box.LoadError;
import com.reclizer.csgobox.v26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.v26_1_2.item.ModItems;
import com.reclizer.csgobox.v26_1_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.v26_1_2.service.OpenService;
import com.reclizer.csgobox.v26_1_2.terminal.TerminalSession;
import com.reclizer.csgobox.v26_1_2.terminal.TerminalSessionManager;
import com.reclizer.csgobox.v26_1_2.villager.ModVillagers;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.providers.number.NumberProvider;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Headless server-side GameTest suite (run via
 * {@code ./gradlew :v26_1_2:gameTestServer -Pactive_versions=<mc version>} and the
 * "GameTest Integration" CI job). Exercises the server-authoritative open
 * pipeline ({@link OpenService#openSingle}) end to end against fixture box
 * configs written to {@code config/csbox/} at test time — the same
 * config → registry → roll → grant → bookkeeping path a real server runs.
 *
 * <p>Isolation contract: every test asks for a fresh mock player (unique
 * UUID), and every fixture box has its own id, so the per-(player, box)
 * static state (OpenBlockGuard / BoxConstraintTracker / PityTracker) never
 * leaks between tests. The 10-tick open guard is asserted inside a single
 * test instead.</p>
 *
 * <p>26.x registration model: the old {@code @GameTestHolder} annotation
 * scanning is gone — tests are {@code GameTestInstance} registry objects,
 * registered through {@link RegisterGameTestsEvent} (fired during datapack
 * registry load when {@code neoforge.enableGameTest=true}, which the
 * NeoGradle {@code gameTestServer} run sets). Each test gets its own
 * environment id ({@code csgobox:env_…}), which makes it its own batch —
 * batches run sequentially, so the shared registry/loader state is never
 * touched by two tests at once. The test functions live in the built-in
 * TEST_FUNCTION registry (registered via {@link RegisterEvent}); the
 * instances wrap them as {@link FunctionGameTestInstance}s over the
 * {@code csgobox:empty5x5} structure template (each platform ships its own
 * template with the matching DataVersion).</p>
 *
 * <p>These classes ship in the main jar but are inert outside the gametest
 * server: the event only fires when the enable-game-test property is set.</p>
 */
@EventBusSubscriber(modid = CsgoBox.MODID)
public final class CsgoBoxGameTests {

    private static final Identifier STRUCTURE_ID = id("empty5x5");
    private static final int TIMEOUT_TICKS = 400;

    private static final Identifier PLAIN_ID = id("gametest_plain");
    private static final Identifier KEYED_ID = id("gametest_keyed");
    private static final Identifier PITY_ID = id("gametest_pity");
    private static final Identifier CAPPED_ID = id("gametest_capped");
    private static final Identifier TERMINAL_ID = id("gametest_terminal");
    private static final Identifier NBT_ID = id("gametest_nbt_spec");

    private record Case(String name, Consumer<GameTestHelper> fn) {
    }

    private static final List<Case> CASES = List.of(
            new Case("gametest_registry_loads_fixture_boxes", CsgoBoxGameTests::gametestRegistryLoadsFixtureBoxes),
            new Case("gametest_open_grants_reward_and_consumes_box", CsgoBoxGameTests::gametestOpenGrantsRewardAndConsumesBox),
            new Case("gametest_missing_key_refuses_open", CsgoBoxGameTests::gametestMissingKeyRefusesOpen),
            new Case("gametest_first_open_pity_forces_top_tier", CsgoBoxGameTests::gametestFirstOpenPityForcesTopTier),
            new Case("gametest_max_per_player_enforced", CsgoBoxGameTests::gametestMaxPerPlayerEnforced),
            new Case("gametest_terminal_rejected_by_box_executor", CsgoBoxGameTests::gametestTerminalRejectedByBoxExecutor),
            new Case("gametest_terminal_three_hour_timeout_destroys_uid", CsgoBoxGameTests::gametestTerminalThreeHourTimeoutDestroysUid),
            new Case("gametest_broken_box_config_reports_gracefully", CsgoBoxGameTests::gametestBrokenBoxConfigReportsGracefully),
            new Case("gametest_command_tree_complete", CsgoBoxGameTests::gametestCommandTreeComplete),
            new Case("gametest_item_spec_count_and_components_resolve", CsgoBoxGameTests::gametestItemSpecCountAndComponentsResolve),
            new Case("gametest_sync_packet_carries_full_registry", CsgoBoxGameTests::gametestSyncPacketCarriesFullRegistry),
            new Case("gametest_arms_dealer_trade_sets_resolve", CsgoBoxGameTests::gametestArmsDealerTradeSetsResolve),
            new Case("gametest_recipes_load_without_errors", CsgoBoxGameTests::gametestRecipesLoadWithoutErrors)
    );

    private CsgoBoxGameTests() {
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("csgobox", name);
    }

    // ------------------------------------------------------------------
    // Registration (TEST_FUNCTION entries + GameTestInstance wrappers)
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onRegisterTestFunctions(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.TEST_FUNCTION)) {
            return;
        }
        for (Case c : CASES) {
            event.register(Registries.TEST_FUNCTION, id("fn_" + c.name()), () -> c.fn());
        }
    }

    @SubscribeEvent
    public static void onRegisterGameTests(RegisterGameTestsEvent event) {
        for (Case c : CASES) {
            // One environment per test = one batch per test; batches run
            // sequentially so shared registry/loader state is never raced.
            Holder<TestEnvironmentDefinition<?>> env = event.registerEnvironment(
                    id("env_" + c.name()), new TestEnvironmentDefinition.AllOf(List.of()));
            TestData<Holder<TestEnvironmentDefinition<?>>> data =
                    new TestData<>(env, STRUCTURE_ID, TIMEOUT_TICKS, 0, true);
            event.registerTest(id(c.name()), new FunctionGameTestInstance(
                    ResourceKey.create(Registries.TEST_FUNCTION, id("fn_" + c.name())), data));
        }
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static Path boxesDir() {
        return FMLPaths.CONFIGDIR.get().resolve("csbox");
    }

    /**
     * Writes the fixture box configs (first run only) and reloads the
     * registry from disk. Idempotent on both levels: existing files are left
     * as-is, and once the plain fixture is registered the whole deployment is
     * skipped — with per-test batches (sequential) only the first test runs
     * the loader, so later tests just consume the ready registry.
     */
    private static void deployFixtures() {
        if (BoxRegistry.get(PLAIN_ID) != null && BoxRegistry.get(NBT_ID) != null) {
            return;
        }
        try {
            deployFixturesNow();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write gametest fixtures", e);
        }
    }

    private static void deployFixturesNow() throws IOException {
        Path dir = boxesDir();
        Files.createDirectories(dir);
        writeIfAbsent(dir, "gametest_plain.json", """
                {
                  "name": "Gametest Plain",
                  "key": "minecraft:air",
                  "random": [100, 0, 0, 0, 0],
                  "grade1": [{ "id": "minecraft:stone" }],
                  "grade2": [{ "id": "minecraft:iron_ingot" }],
                  "grade3": [{ "id": "minecraft:diamond" }],
                  "grade4": [{ "id": "minecraft:netherite_ingot" }],
                  "grade5": [{ "id": "minecraft:diamond_block" }]
                }
                """);
        writeIfAbsent(dir, "gametest_keyed.json", """
                {
                  "name": "Gametest Keyed",
                  "random": [100, 0, 0, 0, 0],
                  "grade1": [{ "id": "minecraft:stone" }],
                  "grade2": [{ "id": "minecraft:iron_ingot" }],
                  "grade3": [{ "id": "minecraft:diamond" }],
                  "grade4": [{ "id": "minecraft:netherite_ingot" }],
                  "grade5": [{ "id": "minecraft:diamond_block" }]
                }
                """);
        writeIfAbsent(dir, "gametest_pity.json", """
                {
                  "name": "Gametest Pity",
                  "key": "minecraft:air",
                  "random": [40, 30, 20, 8, 2],
                  "pity": { "grade": "classified", "every": 100, "first_open": true },
                  "grade1": [{ "id": "minecraft:stone" }],
                  "grade2": [{ "id": "minecraft:iron_ingot" }],
                  "grade3": [{ "id": "minecraft:diamond" }],
                  "grade4": [{ "id": "minecraft:netherite_ingot" }],
                  "grade5": [{ "id": "minecraft:diamond_block" }]
                }
                """);
        writeIfAbsent(dir, "gametest_capped.json", """
                {
                  "name": "Gametest Capped",
                  "key": "minecraft:air",
                  "max_per_player": 1,
                  "random": [100, 0, 0, 0, 0],
                  "grade1": [{ "id": "minecraft:stone" }],
                  "grade2": [{ "id": "minecraft:iron_ingot" }],
                  "grade3": [{ "id": "minecraft:diamond" }],
                  "grade4": [{ "id": "minecraft:netherite_ingot" }],
                  "grade5": [{ "id": "minecraft:diamond_block" }]
                }
                """);
        writeIfAbsent(dir, "gametest_terminal.json", """
                {
                  "name": "Gametest Terminal",
                  "type": "terminal",
                  "random": [10, 20, 40, 80, 160],
                  "grade1": [{ "id": "minecraft:stone" }],
                  "grade2": [{ "id": "minecraft:iron_ingot" }],
                  "grade3": [{ "id": "minecraft:diamond" }],
                  "grade4": [{ "id": "minecraft:netherite_ingot" }],
                  "grade5": [{ "id": "minecraft:diamond_block" }]
                }
                """);
        // Item-spec/components fixture: count range resolved at open time plus
        // a custom_data component parsed at load time.
        writeIfAbsent(dir, "gametest_nbt_spec.json", """
                {
                  "name": "Gametest Nbt Spec",
                  "key": "minecraft:air",
                  "random": [100, 0, 0, 0, 0],
                  "grade1": [{
                    "id": "minecraft:chest",
                    "count": [2, 2],
                    "components": {
                      "minecraft:custom_data": { "csgobox_test": 42, "nested": { "flag": "yes" } }
                    }
                  }],
                  "grade2": [{ "id": "minecraft:iron_ingot" }],
                  "grade3": [{ "id": "minecraft:diamond" }],
                  "grade4": [{ "id": "minecraft:netherite_ingot" }],
                  "grade5": [{ "id": "minecraft:diamond_block" }]
                }
                """);
        ensureFixturePrices(dir);
        BoxJsonLoader.loadAll();
    }

    private static final Gson GSON = new Gson();

    /**
     * Fixture item prices. The loader REJECTS boxes containing unpriced ids,
     * so every fixture item needs a table entry — merged into any existing
     * _prices.json (a dev environment may already have a populated table
     * without our fixture items; existing keys always win, idempotent).
     */
    private static final Map<String, Integer> FIXTURE_PRICES = Map.of(
            "minecraft:stone", 1,
            "minecraft:iron_ingot", 2,
            "minecraft:diamond", 10,
            "minecraft:netherite_ingot", 40,
            "minecraft:diamond_block", 90,
            "minecraft:chest", 8);

    private static void ensureFixturePrices(Path dir) throws IOException {
        Path prices = dir.resolve("_prices.json");
        JsonObject table = null;
        if (Files.exists(prices)) {
            try {
                table = GSON.fromJson(Files.readString(prices, StandardCharsets.UTF_8), JsonObject.class);
            } catch (RuntimeException e) {
                // corrupt table: the loader will report it; start a fresh one
            }
        }
        if (table == null) {
            table = new JsonObject();
        }
        boolean changed = false;
        for (Map.Entry<String, Integer> e : FIXTURE_PRICES.entrySet()) {
            if (!table.has(e.getKey())) {
                table.addProperty(e.getKey(), e.getValue());
                changed = true;
            }
        }
        if (changed) {
            Files.writeString(prices, GSON.toJson(table), StandardCharsets.UTF_8);
        }
    }

    private static void writeIfAbsent(Path dir, String fileName, String json) throws IOException {
        Path file = dir.resolve(fileName);
        if (!Files.exists(file)) {
            Files.writeString(file, json, StandardCharsets.UTF_8);
        }
    }

    /** A generic box item stamped with the given box id (identity is the component). */
    private static ItemStack boxStack(Identifier boxId) {
        return ItemCsgoBox.setBoxId(boxId, new ItemStack(ModItems.ITEM_CSGOBOX.get()));
    }

    /**
     * A fresh mock player with a unique UUID per call. Deliberately uses
     * {@link GameTestHelper#makeMockPlayer} (NOT makeMockServerPlayerInLevel):
     * the placed variant runs placeNewPlayer, whose player-join definition
     * sync ({@code PacketSyncBoxDefinitions}) is refused by the mock's
     * embedded channel ("may not be sent to the client") and aborts the mock
     * creation. The unplaced mock is enough for the server-authoritative open
     * path — only the stats/permission/loot-resolution branches need a real
     * ServerPlayer, and none of them are on this suite's assertions. Survival
     * abilities are forced so key/box consumption paths are always exercised.
     */
    private static Player freshPlayer(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.getAbilities().instabuild = false;
        player.onUpdateAbilities();
        return player;
    }

    private static int countInInventory(Player player, Item item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty() && stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** First inventory stack of the given item (or null). */
    private static ItemStack findInInventory(Player player, Item item) {
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty() && stack.is(item)) {
                return stack;
            }
        }
        return null;
    }

    /** Slot-by-slot dump for failure diagnostics (36 main slots). */
    private static String invSummary(Player player) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < player.getInventory().getNonEquipmentItems().size(); i++) {
            ItemStack stack = player.getInventory().getNonEquipmentItems().get(i);
            if (!stack.isEmpty()) {
                if (sb.length() > 1) {
                    sb.append(", ");
                }
                sb.append(i).append(':').append(stack.getItem()).append('x').append(stack.getCount());
            }
        }
        return sb.append(']').toString();
    }

    // ------------------------------------------------------------------
    // Tests
    // ------------------------------------------------------------------

    private static void gametestRegistryLoadsFixtureBoxes(GameTestHelper helper) {
        deployFixtures();
        helper.assertTrue(BoxRegistry.get(PLAIN_ID) != null, "plain fixture box must be registered");
        helper.assertTrue(BoxRegistry.get(KEYED_ID) != null, "keyed fixture box must be registered");
        helper.assertTrue(BoxRegistry.get(PITY_ID) != null, "pity fixture box must be registered");
        BoxDefinition capped = BoxRegistry.get(CAPPED_ID);
        helper.assertTrue(capped != null, "capped fixture box must be registered");
        if (capped != null) {
            helper.assertTrue(capped.maxPerPlayer() == 1, "max_per_player=1 must parse through");
        }
        helper.assertTrue(BoxRegistry.get(TERMINAL_ID) != null, "terminal fixture box must be registered");
        helper.succeed();
    }

    private static void gametestOpenGrantsRewardAndConsumesBox(GameTestHelper helper) {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(PLAIN_ID);

        OpenService.SingleOpenOutcome outcome = OpenService.openSingle(player, box);
        helper.assertTrue(outcome != null, "keyless open must succeed (boxIdComp="
                + ItemCsgoBox.getBoxId(box)
                + ", registryHasPlain=" + (BoxRegistry.get(PLAIN_ID) != null) + ")");
        if (outcome != null) {
            helper.assertTrue(outcome.finalGrade() >= 1 && outcome.finalGrade() <= 5,
                    "rolled grade must be a valid tier level, got " + outcome.finalGrade());
            // Fixture weights [100,0,0,0,0] — the only positive tier is level 1
            // (stone); an explicit 0 must keep its tier out of the roll.
            int stones = countInInventory(player, Items.STONE);
            helper.assertTrue(stones == 1,
                    "prize must be granted to the inventory (stones=" + stones
                            + ", grade=" + outcome.finalGrade()
                            + ", inv=" + invSummary(player) + ")");
            ItemStack granted = findInInventory(player, Items.STONE);
            Integer stamped = granted == null ? null : granted.get(ItemCsgoBox.GRADE.get());
            helper.assertTrue(stamped != null && stamped == outcome.finalGrade(),
                    "granted item must carry the stamped grade component (grade="
                            + outcome.finalGrade() + ", component=" + stamped
                            + ", inv=" + invSummary(player) + ")");
        }
        helper.assertTrue(box.isEmpty(), "box stack must be consumed on open");

        // The 10-tick OpenBlockGuard must refuse an immediate second open.
        OpenService.SingleOpenOutcome second = OpenService.openSingle(player, boxStack(PLAIN_ID));
        helper.assertTrue(second == null, "second open within the 10-tick guard must be refused");
        helper.succeed();
    }

    private static void gametestMissingKeyRefusesOpen(GameTestHelper helper) {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(KEYED_ID);

        OpenService.SingleOpenOutcome refused = OpenService.openSingle(player, box);
        helper.assertTrue(refused == null, "open without the required key must be refused");
        helper.assertTrue(!box.isEmpty(), "a refused open must not consume the box");
        helper.assertTrue(countInInventory(player, Items.STONE) == 0,
                "a refused open must not grant a prize");

        player.getInventory().add(new ItemStack(ModItems.ITEM_CSGO_KEY0.get()));
        OpenService.SingleOpenOutcome opened = OpenService.openSingle(player, box);
        helper.assertTrue(opened != null, "open with the key present must succeed");
        helper.assertTrue(countInInventory(player, ModItems.ITEM_CSGO_KEY0.get()) == 0,
                "the key must be consumed on success");
        helper.succeed();
    }

    private static void gametestFirstOpenPityForcesTopTier(GameTestHelper helper) {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(PITY_ID);

        OpenService.SingleOpenOutcome outcome = OpenService.openSingle(player, box);
        helper.assertTrue(outcome != null, "first open must succeed");
        if (outcome != null) {
            // every=100 keeps shouldForce(streak=0) false, so the ONLY way to
            // reach tier 5 here is the first-open force (first_open: true).
            helper.assertTrue(outcome.finalGrade() == 5,
                    "first_open must force the target tier (classified=5), got " + outcome.finalGrade());
            helper.assertTrue(countInInventory(player, Items.DIAMOND_BLOCK) == 1,
                    "the forced classified-tier prize must be granted");
        }
        helper.succeed();
    }

    private static void gametestMaxPerPlayerEnforced(GameTestHelper helper) {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(CAPPED_ID);

        OpenService.SingleOpenOutcome first = OpenService.openSingle(player, box);
        helper.assertTrue(first != null, "first open under the cap must succeed");

        // Wait out the 10-tick OpenBlockGuard so the second attempt reaches
        // the max_per_player check instead of tripping the spam guard.
        helper.runAfterDelay(20, () -> {
            OpenService.SingleOpenOutcome second = OpenService.openSingle(player, boxStack(CAPPED_ID));
            helper.assertTrue(second == null, "max_per_player=1 must refuse the second open");
            helper.assertTrue(!BoxConstraintTracker.underPerPlayerCap(
                            player.getStringUUID(), CAPPED_ID.toString(), 1),
                    "the tracker must have recorded the first open");
            helper.succeed();
        });
    }

    private static void gametestTerminalRejectedByBoxExecutor(GameTestHelper helper) {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(TERMINAL_ID);

        OpenService.SingleOpenOutcome refused = OpenService.openSingle(player, box);
        helper.assertTrue(refused == null,
                "terminal-type definitions must be rejected by the box executor");
        helper.assertTrue(!box.isEmpty(), "the refused terminal stack must stay intact");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Extended coverage: terminal lifetime, broken configs, command tree,
    // item-spec components parsing
    // ------------------------------------------------------------------

    private static void gametestTerminalThreeHourTimeoutDestroysUid(GameTestHelper helper) {
        deployFixtures();
        BoxDefinition def = BoxRegistry.get(TERMINAL_ID);
        helper.assertTrue(def != null, "terminal fixture must be registered");
        helper.assertTrue(def.effectiveTimeoutMs() == NegotiationModel.COUNT_INITIAL_MS,
                "terminal fixture must use the 3-hour default, got " + def.effectiveTimeoutMs());

        MinecraftServer server = helper.getLevel().getServer();
        String playerUuid = UUID.randomUUID().toString();
        String uid = "gt-" + UUID.randomUUID();
        long start = 5_000_000L;
        TerminalSession session = TerminalSession.create(playerUuid, uid, TERMINAL_ID, def, start);
        helper.assertTrue(session != null, "terminal session must sample the priced fixture items");
        TerminalSessionManager.restore(session);
        long deadline = start + NegotiationModel.COUNT_INITIAL_MS;

        TerminalSessionManager.tickSessions(server, deadline - 1);
        helper.assertTrue(TerminalSessionManager.allSessions().stream().anyMatch(s -> uid.equals(s.uid())),
                "session must survive until the 3-hour deadline");
        helper.assertTrue(!TerminalSessionManager.destroyedUids().contains(uid),
                "nothing is destroyed before the deadline");

        TerminalSessionManager.tickSessions(server, deadline);
        helper.assertTrue(TerminalSessionManager.allSessions().stream().noneMatch(s -> uid.equals(s.uid())),
                "expired session must be dropped on the deadline tick");
        helper.assertTrue(TerminalSessionManager.destroyedUids().contains(uid),
                "an offline owner's terminal uid must be remembered for destruction");
        helper.assertTrue(TerminalSessionManager.consumeDestroyedUid(uid),
                "the next open consumes the destroyed uid");
        helper.assertTrue(!TerminalSessionManager.consumeDestroyedUid(uid),
                "destruction is consumed exactly once");
        helper.succeed();
    }

    private static void gametestBrokenBoxConfigReportsGracefully(GameTestHelper helper) {
        deployFixtures();
        Path broken = boxesDir().resolve("gametest_broken.json");
        try {
            Files.writeString(broken, "{\"name\": \"broken\", \"grades\": [", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot write the broken fixture", e);
        }
        try {
            BoxJsonLoader.loadAll();

            helper.assertTrue(BoxJsonLoader.hasLoadErrors(),
                    "a broken config must surface a load diagnostic");
            LoadError error = BoxJsonLoader.getLastLoadErrors().stream()
                    .filter(e -> "gametest_broken.json".equals(e.file().getFileName().toString()))
                    .findFirst()
                    .orElse(null);
            helper.assertTrue(error != null,
                    "diagnostic must name the broken file: " + BoxJsonLoader.getLastLoadErrors());
            helper.assertTrue(error.reason().contains("Invalid JSON syntax"),
                    "reason must point at the syntax error, got: " + error.reason());
            helper.assertTrue(error.line() > 0, "syntax errors carry a line number");
            helper.assertTrue(!error.warning(), "a parse failure is an error, not a warning");
            helper.assertTrue(BoxRegistry.get(PLAIN_ID) != null,
                    "one bad file must not unregister the valid boxes");
            helper.assertTrue(error.toChatMessage() != null,
                    "the diagnostic must be renderable as a chat entry");

            BoxJsonLoader.ValidateResult dryRun = BoxJsonLoader.validateFile(broken);
            helper.assertTrue(!dryRun.ok(), "/csbox validate dry-run must fail for the same file");
            helper.assertTrue(!dryRun.errors().isEmpty(), "dry-run must return the diagnostics");
        } finally {
            try {
                Files.deleteIfExists(broken);
            } catch (IOException e) {
                throw new IllegalStateException("cannot delete the broken fixture", e);
            }
            BoxJsonLoader.loadAll();
        }
        helper.assertTrue(BoxJsonLoader.getLastLoadErrors().stream()
                        .noneMatch(e -> "gametest_broken.json".equals(e.file().getFileName().toString())),
                "removing the file clears its diagnostics");
        helper.succeed();
    }

    private static void gametestCommandTreeComplete(GameTestHelper helper) {
        deployFixtures();
        MinecraftServer server = helper.getLevel().getServer();
        CommandNode<CommandSourceStack> csbox =
                server.getCommands().getDispatcher().getRoot().getChild("csbox");
        helper.assertTrue(csbox != null, "/csbox must be registered");
        for (String sub : List.of("help", "info", "reload", "validate", "give", "upgrade", "nbt", "editor")) {
            helper.assertTrue(csbox.getChild(sub) != null, "missing /csbox " + sub);
        }
        helper.assertTrue(csbox.getChild("info").getChild("error") != null,
                "missing /csbox info error");
        helper.assertTrue(csbox.getChild("nbt").getChild("hand") != null,
                "missing /csbox nbt hand");
        helper.assertTrue(csbox.getChild("nbt").getChild("look") != null,
                "missing /csbox nbt look");

        CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
        helper.assertTrue(runCommand(server, source, "csbox help") > 0,
                "/csbox help must execute successfully");
        helper.assertTrue(runCommand(server, source, "csbox validate") >= 0,
                "/csbox validate must execute without throwing");
        helper.succeed();
    }

    /** {@code Consumer<GameTestHelper>} cannot throw checked exceptions. */
    private static int runCommand(MinecraftServer server, CommandSourceStack source, String command) {
        try {
            return server.getCommands().getDispatcher().execute(command, source);
        } catch (Exception e) {
            throw new IllegalStateException("command failed: " + command, e);
        }
    }

    private static void gametestItemSpecCountAndComponentsResolve(GameTestHelper helper) {
        deployFixtures();
        Player player = freshPlayer(helper);
        OpenService.SingleOpenOutcome outcome = OpenService.openSingle(player, boxStack(NBT_ID));
        helper.assertTrue(outcome != null, "item-spec fixture open must succeed");
        ItemStack prize = findInInventory(player, Items.CHEST);
        helper.assertTrue(prize != null, "the open must grant the configured chest");
        helper.assertTrue(prize.getCount() == 2,
                "count:[2,2] must resolve to 2 at open time, got " + prize.getCount());
        CustomData data = prize.get(DataComponents.CUSTOM_DATA);
        helper.assertTrue(data != null, "the custom_data component must be parsed onto the stack");
        CompoundTag tag = data.copyTag();
        // 26.x CompoundTag accessors return Optional; the Or-variants keep
        // the assertion readable and give a concrete default on absence.
        helper.assertTrue(tag.getIntOr("csgobox_test", -1) == 42,
                "int component value must survive resolution, tag=" + tag);
        helper.assertTrue("yes".equals(tag.getCompoundOrEmpty("nested").getStringOr("flag", "")),
                "nested string component must survive resolution, tag=" + tag);
        helper.succeed();
    }

    private static void gametestSyncPacketCarriesFullRegistry(GameTestHelper helper) {
        deployFixtures();
        // The payload a joining client receives (player join, /csbox reload
        // and file hot reloads all broadcast exactly ofAll()): encode it the
        // way the server does, decode it the way the client does, and require
        // the full definition list — weights, prices, item stacks/components,
        // gameplay fields — to survive the wire byte-for-byte. The broadcast
        // triggers themselves are transport glue, covered by the L4
        // two-client runtime pass (docs/RELEASE.md quality gate).
        PacketSyncBoxDefinitions packet = PacketSyncBoxDefinitions.ofAll();
        helper.assertTrue(!packet.definitions().isEmpty(),
                "fixture boxes must be registered before the sync fires");
        helper.assertTrue(BoxRegistry.get(NBT_ID) != null,
                "the item-spec fixture must be part of the synced registry");

        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(
                new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer()),
                helper.getLevel().getServer().registryAccess());
        PacketSyncBoxDefinitions.STREAM_CODEC.encode(buf, packet);
        PacketSyncBoxDefinitions decoded = PacketSyncBoxDefinitions.STREAM_CODEC.decode(buf);

        helper.assertTrue(decoded.definitions().size() == packet.definitions().size(),
                "the synced list must carry every definition, got "
                        + decoded.definitions().size() + " of " + packet.definitions().size());
        Map<Identifier, BoxDefinition> byId = new HashMap<>();
        for (BoxDefinition def : packet.definitions()) {
            byId.put(def.id(), def);
        }
        for (BoxDefinition def : decoded.definitions()) {
            BoxDefinition source = byId.get(def.id());
            helper.assertTrue(source != null, "decoded packet carries an unknown box: " + def.id());
            helper.assertTrue(definitionsEqual(source, def),
                    "box '" + def.id() + "' differs after the wire roundtrip"
                            + "\nsource  = " + source
                            + "\ndecoded = " + def);
        }
        helper.assertTrue(Arrays.equals(packet.quoteCaps(), decoded.quoteCaps()),
                "the quote-cap ladder must survive the wire roundtrip");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Extended coverage: arms-dealer villager trade tables (26.x datapack)
    // ------------------------------------------------------------------

    /** Shipped trade-list length per level, from data/csgobox/villager_trade/
     *  arms_dealer/<level>/ — level 1: 5 mineral buys; level 2: 3 minerals +
     *  box_sell + box_sell_change; level 3: 2 minerals + key0; level 4: key1
     *  + terminal; level 5: 4 minerals + key2. */
    private static final int[] EXPECTED_TRADE_LISTS = {5, 5, 3, 2, 5};

    /**
     * 26.x flavour of the arms-dealer test: trades are datapack registries,
     * not code listings, so the assertions target the datapack wiring —
     * (1) the four custom codec types the trade JSONs deserialize through
     * must be registered, (2) the profession must map every level to the
     * shipped {@code csgobox:arms_dealer/level_N} TradeSet, and (3) every
     * TradeSet must have loaded from the datapack with its full trade list —
     * a decode failure of any custom provider/condition inside the JSON
     * silently drops the entry, which the size assertions catch. The offer
     * economics themselves (pool gating, EV pricing) are common-module math,
     * exercised by the legacy suites' offer-resolution tests and the L1
     * villager unit tests.
     */
    private static void gametestArmsDealerTradeSetsResolve(GameTestHelper helper) {
        RegistryAccess access = helper.getLevel().getServer().registryAccess();

        Registry<MapCodec<? extends NumberProvider>> numberProviders =
                access.lookupOrThrow(Registries.LOOT_NUMBER_PROVIDER_TYPE);
        helper.assertTrue(numberProviders.get(id("arms_dealer_price")).isPresent(),
                "csgobox:arms_dealer_price number provider must be registered");
        helper.assertTrue(numberProviders.get(id("arms_dealer_box_price")).isPresent(),
                "csgobox:arms_dealer_box_price number provider must be registered");
        Registry<MapCodec<? extends LootItemFunction>> boxFunctions =
                access.lookupOrThrow(Registries.LOOT_FUNCTION_TYPE);
        helper.assertTrue(boxFunctions.get(id("villager_box")).isPresent(),
                "csgobox:villager_box loot function must be registered");
        Registry<MapCodec<? extends LootItemCondition>> poolConditions =
                access.lookupOrThrow(Registries.LOOT_CONDITION_TYPE);
        helper.assertTrue(poolConditions.get(id("pool_member")).isPresent(),
                "csgobox:pool_member loot condition must be registered");

        Int2ObjectMap<ResourceKey<TradeSet>> byLevel =
                ModVillagers.ARMS_DEALER.get().tradeSetsByLevel();
        Registry<TradeSet> tradeSets = access.lookupOrThrow(Registries.TRADE_SET);
        for (int level = 1; level <= 5; level++) {
            ResourceKey<TradeSet> shipped = ResourceKey.create(Registries.TRADE_SET,
                    id("arms_dealer/level_" + level));
            ResourceKey<TradeSet> key = byLevel.get(level);
            helper.assertTrue(shipped.equals(key),
                    "the profession must map level " + level + " to the shipped trade set, got "
                            + key);
            TradeSet tradeSet = tradeSets.get(shipped).map(ref -> ref.value()).orElse(null);
            helper.assertTrue(tradeSet != null,
                    "datapack trade set must have loaded: " + shipped
                            + " (a custom provider/condition decode failure drops the entry)");
            if (tradeSet != null) {
                int got = tradeSet.getTrades().size();
                helper.assertTrue(got == EXPECTED_TRADE_LISTS[level - 1],
                        "trade set " + shipped + " must carry " + EXPECTED_TRADE_LISTS[level - 1]
                                + " trade lists, got " + got);
            }
        }
        helper.succeed();
    }

    /**
     * 26.x recipe load guard (2026-12-23): the eight vanilla-codec recipes use
     * bare-string ingredients in this era and the trade-up recipe needs the
     * csgobox:trade_up serializer registered. A missing era copy or a dropped
     * ModRecipes.register() shows up here as an absent recipe.
     */
    private static void gametestRecipesLoadWithoutErrors(GameTestHelper helper) {
        net.minecraft.world.item.crafting.RecipeManager recipes = helper.getLevel().getServer().getRecipeManager();
        for (String name : List.of("weapon_crate", "armory_point_exchange", "armory_recycler",
                "csgo_key_copper", "csgo_key0", "csgo_key1", "csgo_key2",
                "csgo_key3_smithing", "trade_up")) {
            helper.assertTrue(recipes.byKey(ResourceKey.create(Registries.RECIPE, id(name))).isPresent(),
                    "csgobox recipe must load from the datapack: " + name);
        }
        helper.succeed();
    }

    /** Full-fidelity definition comparison for the wire roundtrip. Record
     *  equals cannot be used as-is: 26.x {@link ItemStack} does not override
     *  {@code equals} (the components era compares via
     *  {@link ItemStack#matches}, so a GradeGroup's item list would compare
     *  by reference), and {@link PityPolicy} is a plain class without
     *  equals — both get explicit value comparisons here. */
    private static boolean definitionsEqual(BoxDefinition a, BoxDefinition b) {
        if (!a.id().equals(b.id()) || !a.name().equals(b.name())
                || !a.type().equals(b.type()) || !a.keyItem().equals(b.keyItem())
                || a.dropRate() != b.dropRate()
                || a.fishingRate() != b.fishingRate()
                || a.chestRate() != b.chestRate()
                || !a.dropEntities().equals(b.dropEntities())
                || a.grades().size() != b.grades().size()
                || !a.sound().equals(b.sound())
                || !a.entityDropRates().equals(b.entityDropRates())
                || a.enabled() != b.enabled()
                || !a.requires().equals(b.requires())
                || !a.icon().equals(b.icon())
                || a.discount() != b.discount() || a.stock() != b.stock()
                || a.maxPerPlayer() != b.maxPerPlayer()
                || a.cooldownSeconds() != b.cooldownSeconds()
                || !a.permission().equals(b.permission())
                || a.hideOdds() != b.hideOdds() || a.allowBulk() != b.allowBulk()
                || !a.extraKeys().equals(b.extraKeys())
                || a.wearMin() != b.wearMin() || a.wearMax() != b.wearMax()
                || a.bonusChance() != b.bonusChance()
                || a.bonusMode() != b.bonusMode()
                || a.announceLevel() != b.announceLevel()
                || a.availableFromMs() != b.availableFromMs()
                || a.availableUntilMs() != b.availableUntilMs()
                || a.openCost() != b.openCost()
                || a.negotiationRounds() != b.negotiationRounds()
                || a.negotiationTimeoutMinutes() != b.negotiationTimeoutMinutes()
                || a.priceBias() != b.priceBias()
                || !a.upgrade().equals(b.upgrade())) {
            return false;
        }
        java.util.Optional<PityPolicy> pa = a.pity();
        java.util.Optional<PityPolicy> pb = b.pity();
        if (pa.isPresent() != pb.isPresent()) {
            return false;
        }
        if (pa.isPresent() && (pa.get().targetLevel() != pb.get().targetLevel()
                || pa.get().every() != pb.get().every()
                || pa.get().firstOpen() != pb.get().firstOpen())) {
            return false;
        }
        for (int i = 0; i < a.grades().size(); i++) {
            GradeGroup ga = a.grades().get(i);
            GradeGroup gb = b.grades().get(i);
            if (!ga.id().equals(gb.id()) || !ga.displayName().equals(gb.displayName())
                    || ga.color() != gb.color() || ga.weight() != gb.weight()
                    || ga.items().size() != gb.items().size()
                    || !ga.prices().equals(gb.prices())
                    || !ga.itemWeights().equals(gb.itemWeights())) {
                return false;
            }
            for (int j = 0; j < ga.items().size(); j++) {
                if (!ItemStack.matches(ga.items().get(j), gb.items().get(j))) {
                    return false;
                }
            }
        }
        return true;
    }
}
