package com.reclizer.csgobox.forge_1_20_1.gametest;

import com.reclizer.csgobox.logic.BoxConstraintTracker;
import com.reclizer.csgobox.logic.PityPolicy;
import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.forge_1_20_1.block.ModBlocks;
import com.reclizer.csgobox.forge_1_20_1.block.WeaponCrateBlock;
import com.reclizer.csgobox.forge_1_20_1.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.forge_1_20_1.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_20_1.box.BoxJsonLoader;
import com.reclizer.csgobox.forge_1_20_1.box.BoxRegistry;
import com.reclizer.csgobox.forge_1_20_1.box.GradeGroup;
import com.reclizer.csgobox.forge_1_20_1.box.LoadError;
import com.reclizer.csgobox.forge_1_20_1.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_20_1.item.ModItems;
import com.reclizer.csgobox.forge_1_20_1.menu.WeaponCrateMenu;
import com.reclizer.csgobox.forge_1_20_1.packet.BoxOpenExecutor;
import com.reclizer.csgobox.forge_1_20_1.packet.PacketStorageState;
import com.reclizer.csgobox.forge_1_20_1.packet.PacketStorageView;
import com.reclizer.csgobox.forge_1_20_1.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.forge_1_20_1.terminal.TerminalSession;
import com.reclizer.csgobox.forge_1_20_1.terminal.TerminalSessionManager;
import com.reclizer.csgobox.forge_1_20_1.villager.ModVillagers;
import com.reclizer.csgobox.villager.VillagerPricing;
import com.reclizer.csgobox.villager.VillagerPricingConfig;
import com.reclizer.csgobox.villager.VillagerTradePool;
import com.mojang.brigadier.tree.CommandNode;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.items.IItemHandler;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.nio.file.Path;

/**
 * Headless server-side GameTest suite (run via
 * {@code ./gradlew :forge_1_20_1:gameTestServer -Pactive_versions=forge-1.20.1}
 * and the "GameTest Integration" CI job). Exercises the server-authoritative
 * open pipeline ({@link BoxOpenExecutor#execute}) end to end against fixture
 * box configs written to {@code config/csbox/} at test time — the same
 * config → registry → roll → grant → bookkeeping path a real server runs.
 *
 * <p>Isolation contract: every test asks for a fresh mock player (unique
 * UUID), and every fixture box has its own id, so the per-(player, box)
 * static state (OpenBlockGuard / BoxConstraintTracker / PityTracker) never
 * leaks between tests. The 10-tick open guard is asserted inside a single
 * test instead.</p>
 *
 * <p>Era notes (1.20.1): the grade stamp is an ItemStack NBT int
 * ({@link ItemCsgoBox#getGrade}), not a DataComponent; the template folder is
 * {@code data/csgobox/structures/} (plural, pre-24w21a layout) and ships its
 * own empty5x5.nbt with DataVersion 3465.</p>
 *
 * <p>These classes ship in the main jar but are inert outside the gametest
 * server: registration only happens when {@code forge.enabledGameTestNamespaces}
 * includes {@code csgobox} and the game-test launch handler is active.</p>
 */
@GameTestHolder("csgobox")
@PrefixGameTestTemplate(false)
public final class CsgoBoxGameTests {

    private static final ResourceLocation PLAIN_ID = id("gametest_plain");
    private static final ResourceLocation KEYED_ID = id("gametest_keyed");
    private static final ResourceLocation PITY_ID = id("gametest_pity");
    private static final ResourceLocation CAPPED_ID = id("gametest_capped");
    private static final ResourceLocation TERMINAL_ID = id("gametest_terminal");
    private static final ResourceLocation NBT_ID = id("gametest_nbt_spec");

    private CsgoBoxGameTests() {
    }

    private static ResourceLocation id(String name) {
        return new ResourceLocation("csgobox", name);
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
    private static void deployFixtures() throws IOException {
        if (BoxRegistry.get(PLAIN_ID) != null && BoxRegistry.get(NBT_ID) != null) {
            return;
        }
        deployFixturesNow();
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
        // Item-spec/NBT fixture: count range resolved at open time plus a
        // legacy NBT tag parsed at load time (the 1.20.1 "tag" form).
        writeIfAbsent(dir, "gametest_nbt_spec.json", """
                {
                  "name": "Gametest Nbt Spec",
                  "key": "minecraft:air",
                  "random": [100, 0, 0, 0, 0],
                  "grade1": [{
                    "id": "minecraft:chest",
                    "count": [2, 2],
                    "tag": { "csgobox_test": 42, "nested": { "flag": "yes" } }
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

    /** A generic box item stamped with the given box id (identity is the NBT tag). */
    private static ItemStack boxStack(ResourceLocation boxId) {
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
        // 1.20.1 predates the GameType-parameterized makeMockPlayer (1.20.5);
        // the survival variant is a dedicated no-arg method.
        Player player = helper.makeMockSurvivalPlayer();
        player.getAbilities().instabuild = false;
        player.onUpdateAbilities();
        return player;
    }

    private static int countInInventory(Player player, Item item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** Slot-by-slot dump for failure diagnostics (36 main slots). */
    private static String invSummary(Player player) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            ItemStack stack = player.getInventory().items.get(i);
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

    @GameTest(batch = "gt1", template = "empty5x5", timeoutTicks = 400)
    public static void gametestRegistryLoadsFixtureBoxes(GameTestHelper helper) throws IOException {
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

    @GameTest(batch = "gt2", template = "empty5x5", timeoutTicks = 400)
    public static void gametestOpenGrantsRewardAndConsumesBox(GameTestHelper helper) throws IOException {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(PLAIN_ID);

        BoxOpenExecutor.Outcome outcome = BoxOpenExecutor.execute(player, box, true, true);
        helper.assertTrue(outcome != null, "keyless open must succeed (boxIdComp="
                + ItemCsgoBox.getBoxId(box)
                + ", registryHasPlain=" + (BoxRegistry.get(PLAIN_ID) != null) + ")");
        if (outcome != null) {
            helper.assertTrue(outcome.grade() >= 1 && outcome.grade() <= 5,
                    "rolled grade must be a valid tier level, got " + outcome.grade());
            // Fixture weights [100,0,0,0,0] — the only positive tier is level 1
            // (stone); an explicit 0 must keep its tier out of the roll.
            int stones = countInInventory(player, Items.STONE);
            helper.assertTrue(stones == 1,
                    "prize must be granted to the inventory (stones=" + stones
                            + ", prize=" + outcome.giveItem().getItem() + "x" + outcome.giveItem().getCount()
                            + ", grade=" + outcome.grade()
                            + ", inv=" + invSummary(player) + ")");
            Integer stamped = ItemCsgoBox.getGrade(outcome.giveItem());
            helper.assertTrue(stamped != null && stamped == outcome.grade(),
                    "granted item must carry the stamped grade NBT (grade="
                            + outcome.grade() + ", component=" + stamped
                            + ", prize=" + outcome.giveItem().getItem() + "x" + outcome.giveItem().getCount()
                            + ", inv=" + invSummary(player) + ")");
        }
        helper.assertTrue(box.isEmpty(), "box stack must be consumed on open");

        // The 10-tick OpenBlockGuard must refuse an immediate second open.
        BoxOpenExecutor.Outcome second = BoxOpenExecutor.execute(player, boxStack(PLAIN_ID), true, true);
        helper.assertTrue(second == null, "second open within the 10-tick guard must be refused");
        helper.succeed();
    }

    @GameTest(batch = "gt3", template = "empty5x5", timeoutTicks = 400)
    public static void gametestMissingKeyRefusesOpen(GameTestHelper helper) throws IOException {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(KEYED_ID);

        BoxOpenExecutor.Outcome refused = BoxOpenExecutor.execute(player, box, true, true);
        helper.assertTrue(refused == null, "open without the required key must be refused");
        helper.assertTrue(!box.isEmpty(), "a refused open must not consume the box");
        helper.assertTrue(countInInventory(player, Items.STONE) == 0,
                "a refused open must not grant a prize");

        player.getInventory().add(new ItemStack(ModItems.ITEM_CSGO_KEY0.get()));
        BoxOpenExecutor.Outcome opened = BoxOpenExecutor.execute(player, box, true, true);
        helper.assertTrue(opened != null, "open with the key present must succeed");
        helper.assertTrue(countInInventory(player, ModItems.ITEM_CSGO_KEY0.get()) == 0,
                "the key must be consumed on success");
        helper.succeed();
    }

    @GameTest(batch = "gt4", template = "empty5x5", timeoutTicks = 400)
    public static void gametestFirstOpenPityForcesTopTier(GameTestHelper helper) throws IOException {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(PITY_ID);

        BoxOpenExecutor.Outcome outcome = BoxOpenExecutor.execute(player, box, true, true);
        helper.assertTrue(outcome != null, "first open must succeed");
        if (outcome != null) {
            // every=100 keeps shouldForce(streak=0) false, so the ONLY way to
            // reach tier 5 here is the first-open force (first_open: true).
            helper.assertTrue(outcome.grade() == 5,
                    "first_open must force the target tier (classified=5), got " + outcome.grade());
            helper.assertTrue(countInInventory(player, Items.DIAMOND_BLOCK) == 1,
                    "the forced classified-tier prize must be granted");
        }
        helper.succeed();
    }

    @GameTest(batch = "gt5", template = "empty5x5", timeoutTicks = 400)
    public static void gametestMaxPerPlayerEnforced(GameTestHelper helper) throws IOException {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(CAPPED_ID);

        BoxOpenExecutor.Outcome first = BoxOpenExecutor.execute(player, box, true, true);
        helper.assertTrue(first != null, "first open under the cap must succeed");

        // Wait out the 10-tick OpenBlockGuard so the second attempt reaches
        // the max_per_player check instead of tripping the spam guard.
        helper.runAfterDelay(20, () -> {
            BoxOpenExecutor.Outcome second = BoxOpenExecutor.execute(player, boxStack(CAPPED_ID), true, true);
            helper.assertTrue(second == null, "max_per_player=1 must refuse the second open");
            helper.assertTrue(!BoxConstraintTracker.underPerPlayerCap(
                            player.getStringUUID(), CAPPED_ID.toString(), 1),
                    "the tracker must have recorded the first open");
            helper.succeed();
        });
    }

    @GameTest(batch = "gt6", template = "empty5x5", timeoutTicks = 400)
    public static void gametestTerminalRejectedByBoxExecutor(GameTestHelper helper) throws IOException {
        deployFixtures();
        Player player = freshPlayer(helper);
        ItemStack box = boxStack(TERMINAL_ID);

        BoxOpenExecutor.Outcome refused = BoxOpenExecutor.execute(player, box, true, true);
        helper.assertTrue(refused == null,
                "terminal-type definitions must be rejected by the box executor");
        helper.assertTrue(!box.isEmpty(), "the refused terminal stack must stay intact");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Extended coverage: terminal lifetime, broken configs, command tree,
    // item-spec NBT parsing
    // ------------------------------------------------------------------

    @GameTest(batch = "gt7", template = "empty5x5", timeoutTicks = 400)
    public static void gametestTerminalThreeHourTimeoutDestroysUid(GameTestHelper helper) throws IOException {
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

    @GameTest(batch = "gt8", template = "empty5x5", timeoutTicks = 400)
    public static void gametestBrokenBoxConfigReportsGracefully(GameTestHelper helper) throws IOException {
        deployFixtures();
        Path broken = boxesDir().resolve("gametest_broken.json");
        Files.writeString(broken, "{\"name\": \"broken\", \"grades\": [", StandardCharsets.UTF_8);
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
            Files.deleteIfExists(broken);
            BoxJsonLoader.loadAll();
        }
        helper.assertTrue(BoxJsonLoader.getLastLoadErrors().stream()
                        .noneMatch(e -> "gametest_broken.json".equals(e.file().getFileName().toString())),
                "removing the file clears its diagnostics");
        helper.succeed();
    }

    @GameTest(batch = "gt9", template = "empty5x5", timeoutTicks = 400)
    public static void gametestCommandTreeComplete(GameTestHelper helper) throws IOException {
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
        helper.assertTrue(server.getCommands().performPrefixedCommand(source, "csbox help") > 0,
                "/csbox help must execute successfully");
        helper.assertTrue(server.getCommands().performPrefixedCommand(source, "csbox validate") >= 0,
                "/csbox validate must execute without throwing");
        helper.succeed();
    }

    @GameTest(batch = "gt10", template = "empty5x5", timeoutTicks = 400)
    public static void gametestItemSpecCountAndLegacyNbtResolve(GameTestHelper helper) throws IOException {
        deployFixtures();
        Player player = freshPlayer(helper);
        BoxOpenExecutor.Outcome outcome = BoxOpenExecutor.execute(player, boxStack(NBT_ID), true, true);
        helper.assertTrue(outcome != null, "item-spec fixture open must succeed");
        ItemStack prize = outcome.giveItem();
        helper.assertTrue(!prize.isEmpty(), "the open must grant a prize");
        helper.assertTrue(prize.is(Items.CHEST), "prize must be the configured chest, got " + prize);
        helper.assertTrue(prize.getCount() == 2,
                "count:[2,2] must resolve to 2 at open time, got " + prize.getCount());
        CompoundTag tag = prize.getTag();
        helper.assertTrue(tag != null, "the legacy 'tag' object must be parsed onto the stack");
        helper.assertTrue(tag.getInt("csgobox_test") == 42,
                "int tag value must survive resolution, tag=" + tag);
        helper.assertTrue("yes".equals(tag.getCompound("nested").getString("flag")),
                "nested string tag must survive resolution, tag=" + tag);
        helper.succeed();
    }

    @GameTest(batch = "gt11", template = "empty5x5", timeoutTicks = 400)
    public static void gametestSyncPacketCarriesFullRegistry(GameTestHelper helper) throws IOException {
        deployFixtures();
        // The payload a joining client receives (player join, /csbox reload
        // and file hot reloads all broadcast exactly ofAll()): encode it the
        // way the server does, decode it the way the client does, and require
        // the full definition list — weights, prices, item stacks/NBT,
        // gameplay fields — to survive the wire byte-for-byte. The broadcast
        // triggers themselves are transport glue, covered by the L4
        // two-client runtime pass (docs/RELEASE.md quality gate).
        PacketSyncBoxDefinitions packet = PacketSyncBoxDefinitions.ofAll();
        helper.assertTrue(!packet.definitions().isEmpty(),
                "fixture boxes must be registered before the sync fires");
        helper.assertTrue(BoxRegistry.get(NBT_ID) != null,
                "the item-spec fixture must be part of the synced registry");

        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        packet.encode(buf);
        PacketSyncBoxDefinitions decoded = new PacketSyncBoxDefinitions(buf);

        helper.assertTrue(decoded.definitions().size() == packet.definitions().size(),
                "the synced list must carry every definition, got "
                        + decoded.definitions().size() + " of " + packet.definitions().size());
        Map<ResourceLocation, BoxDefinition> byId = new HashMap<>();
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
    // Extended coverage: arms-dealer villager trade table
    // ------------------------------------------------------------------

    /** {@link VillagerTradePool} mineral key → the item the buy offers cost. */
    private static final Map<String, Item> POOL_MINERALS = Map.of(
            VillagerTradePool.COAL, Items.COAL,
            VillagerTradePool.COPPER, Items.COPPER_INGOT,
            VillagerTradePool.IRON, Items.IRON_INGOT,
            VillagerTradePool.EMERALD, Items.EMERALD,
            VillagerTradePool.GOLD, Items.GOLD_INGOT,
            VillagerTradePool.DIAMOND, Items.DIAMOND);

    /** Per-level mineral-buy pools (mirrors VillagerTradePool's private tables;
     *  levels 4 has no buys — key1 + terminal only). */
    private static final Map<Integer, List<String>> MINERAL_POOLS = Map.of(
            1, List.of(VillagerTradePool.COAL, VillagerTradePool.COPPER, VillagerTradePool.IRON,
                    VillagerTradePool.EMERALD, VillagerTradePool.GOLD),
            2, List.of(VillagerTradePool.IRON, VillagerTradePool.EMERALD, VillagerTradePool.GOLD),
            3, List.of(VillagerTradePool.GOLD, VillagerTradePool.DIAMOND),
            5, List.of(VillagerTradePool.IRON, VillagerTradePool.EMERALD, VillagerTradePool.GOLD,
                    VillagerTradePool.DIAMOND));

    /**
     * The arms-dealer trade table must resolve real MerchantOffers for every
     * level: inactive {@link VillagerTradePool} members gate themselves off
     * (null, without consuming a slot) and the always-present sales (box at
     * level 2, key0 at 3, key1 + terminal at 4, key2 at 5) must price
     * themselves against the live fixture registry. The expected offer count
     * is <b>computed</b> from the same public pool config the listings read
     * (VillagerTradePool.isActive + the effective {@code _villager_prices.json}),
     * so it holds for ANY trader UUID and any config — not just the defaults.
     * Pool gating is UUID-seeded, never rng-seeded, so a second resolve pass
     * over the same trader must yield the identical offer-identity set (the
     * ±fluctuation sampling may move prices, it may not move the set).
     */
    @GameTest(batch = "gt12", template = "empty5x5", timeoutTicks = 400)
    public static void gametestArmsDealerOffersResolve(GameTestHelper helper) throws IOException {
        deployFixtures();
        Int2ObjectMap<VillagerTrades.ItemListing[]> byLevel =
                VillagerTrades.TRADES.get(ModVillagers.ARMS_DEALER.get());
        helper.assertTrue(byLevel != null,
                "arms-dealer trades must be registered into VillagerTrades.TRADES at setup");

        // The listings read this same file lazily at offer build time —
        // loading it here mirrors their view of pool_enabled / box_sell_ratio.
        VillagerPricingConfig cfg = VillagerPricingConfig.load(boxesDir());
        boolean salesEnabled = cfg.boxSellRatio() > 0;

        Player trader = freshPlayer(helper); // listings only consume getUUID()
        long seed = trader.getUUID().getLeastSignificantBits();

        List<String> firstPass = new ArrayList<>();
        for (int level = 1; level <= 5; level++) {
            VillagerTrades.ItemListing[] listings = byLevel.get(level);
            helper.assertTrue(listings != null && listings.length > 0,
                    "level " + level + " must list trades");

            List<MerchantOffer> offers = new ArrayList<>();
            for (VillagerTrades.ItemListing listing : listings) {
                MerchantOffer offer = listing.getOffer(trader, RandomSource.create());
                if (offer != null) {
                    offers.add(offer);
                    firstPass.add(offerSignature(offer));
                }
            }

            int expected = activeMinerals(seed, level, cfg.poolEnabled())
                    + fixedSaleCount(level, salesEnabled);
            helper.assertTrue(offers.size() == expected,
                    "level " + level + " must resolve " + expected + " offers, got "
                            + offers.size() + " (" + firstPass + ")");
            assertLevelOfferShapes(helper, level, offers, seed, cfg);
        }

        List<String> secondPass = new ArrayList<>();
        for (int level = 1; level <= 5; level++) {
            for (VillagerTrades.ItemListing listing : byLevel.get(level)) {
                MerchantOffer offer = listing.getOffer(trader, RandomSource.create());
                if (offer != null) {
                    secondPass.add(offerSignature(offer));
                }
            }
        }
        helper.assertTrue(secondPass.size() == firstPass.size()
                        && secondPass.containsAll(firstPass),
                "re-resolving the same trader must gate the identical offer set: "
                        + firstPass + " vs " + secondPass);
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Inventory storage component (weapon_crate) storage rules
    // ------------------------------------------------------------------

    /**
     * The inventory storage component stores only boxes/terminals: same-kind
     * deposits merge into one unlimited entry (total capped at 1000),
     * terminals merge per box definition with uid/owner stripped, name search
     * filters entries, clicking withdraws a stack/half stack, and removing
     * the block drops everything stored. Drives the block entity and menu
     * directly on a real placed block at the test origin.
     */
    @GameTest(batch = "gt13", template = "empty5x5", timeoutTicks = 400)
    public static void gametestWeaponCrateStorageRules(GameTestHelper helper) throws IOException {
        deployFixtures();
        BlockPos pos = BlockPos.ZERO;
        helper.setBlock(pos, ModBlocks.WEAPON_CRATE.get());
        BlockEntity raw = helper.getBlockEntity(pos);
        helper.assertTrue(raw instanceof WeaponCrateBlockEntity, "weapon crate must create its block entity");
        WeaponCrateBlockEntity crate = (WeaponCrateBlockEntity) raw;

        // Search a box id by its display name (defined in the fixture json).
        BoxDefinition plainDef = BoxRegistry.get(PLAIN_ID);
        helper.assertTrue(plainDef != null, "plain fixture box must be registered");

        // Deposit: one plain stack of 16, one partial stack, and an unrelated
        // (non-box) item that must be refused.
        ItemStack stone = new ItemStack(Items.STONE, 5);
        helper.assertTrue(!WeaponCrateBlockEntity.isStorable(stone), "plain items are not storable");
        helper.assertTrue(crate.insert(stone, 5, 0) == 0, "non-box items must be refused");

        ItemStack plain = boxStack(PLAIN_ID);
        plain.setCount(16);
        helper.assertTrue(crate.insert(plain, 16, 0) == 16, "a new kind deposits fully");
        helper.assertTrue(plain.isEmpty(), "deposited stack shrinks to empty");
        ItemStack plain2 = boxStack(PLAIN_ID);
        plain2.setCount(3);
        helper.assertTrue(crate.insert(plain2, 3, -1) == 3, "same kind merges into the existing entry");
        helper.assertTrue(crate.entries().size() == 1, "same-kind deposits share one entry");
        helper.assertTrue(crate.entries().get(0).count() == 19, "merged count is 16+3=19");
        helper.assertTrue(crate.totalCount() == 19, "total stored count is 19");

        // Terminal merging: two terminals of the same box definition carrying
        // different uid/owner tags normalize to the same kind and share one cell.
        ItemStack t1 = boxStack(TERMINAL_ID);
        t1.setCount(1);
        ItemCsgoBox.ensureTerminalUid(t1);
        ItemCsgoBox.stampTerminalOwner(t1, "alice");
        ItemStack t2 = boxStack(TERMINAL_ID);
        t2.setCount(1);
        ItemCsgoBox.ensureTerminalUid(t2);
        ItemCsgoBox.stampTerminalOwner(t2, "bob");
        helper.assertTrue(!ItemCsgoBox.getTerminalUid(t1).equals(ItemCsgoBox.getTerminalUid(t2)),
                "the two terminals start with distinct uids");
        helper.assertTrue(crate.insert(t1, 1, 1) == 1, "first terminal deposits as a new kind");
        helper.assertTrue(crate.insert(t2, 1, -1) == 1, "second same-definition terminal merges");
        helper.assertTrue(crate.entries().size() == 2, "plain box + terminal kinds only");
        helper.assertTrue(crate.entries().get(1).count() == 2, "two terminals share one entry");
        helper.assertTrue(crate.entries().get(1).stack().getTag() == null
                        || ItemCsgoBox.getTerminalUid(crate.entries().get(1).stack()) == null,
                "stored terminal representative must have its uid/owner stripped");

        // Capacity rule: fill to 1000, then every further insert is refused.
        ItemStack bulk = boxStack(PLAIN_ID);
        bulk.setCount(1000);
        // insert takes at most the carried stack's count, and only 1000-21=979 fits.
        int moved = crate.insert(bulk, bulk.getCount(), -1);
        helper.assertTrue(moved == 979, "only the remaining 979 of the 1000 capacity fits, got " + moved);
        helper.assertTrue(crate.totalCount() == 1000, "total count is capped at 1000");
        helper.assertTrue(bulk.getCount() == 21, "unfitted 21 remain on the carried stack");
        ItemStack extra = boxStack(PLAIN_ID);
        extra.setCount(1);
        helper.assertTrue(crate.insert(extra, 1, -1) == 0, "no deposit once the total is 1000");
        helper.assertTrue(crate.totalCount() == 1000, "total count stays 1000");

        // Persistence: counts far above vanilla's 99-slot sync limit must
        // survive a save/load round trip (manual NBT, one int per entry).
        CompoundTag saved = crate.saveWithoutMetadata();
        WeaponCrateBlockEntity restored = new WeaponCrateBlockEntity(pos, helper.getBlockState(pos));
        restored.load(saved);
        helper.assertTrue(restored.totalCount() == 1000,
                "a reloaded crate keeps the full 1000 total, got " + restored.totalCount());
        helper.assertTrue(restored.entries().size() == 2,
                "a reloaded crate keeps both stored kinds, got " + restored.entries().size());
        helper.assertTrue(restored.entries().get(1).count() == 2,
                "a reloaded terminal entry keeps its count, got " + restored.entries().get(1).count());

        // Legacy / hostile NBT: a crate tag written by an older build (no
        // Entries key at all), malformed entries, non-storable stacks and
        // counts past the cap must all load without throwing, and a hostile
        // over-cap count must be clamped rather than trusted.
        WeaponCrateBlockEntity legacy = new WeaponCrateBlockEntity(pos, helper.getBlockState(pos));
        legacy.load(new CompoundTag());
        helper.assertTrue(legacy.entries().isEmpty() && legacy.totalCount() == 0,
                "a tag without Entries loads as an empty crate");

        CompoundTag hostile = new CompoundTag();
        net.minecraft.nbt.ListTag hostileList = new net.minecraft.nbt.ListTag();
        // count <= 0: skipped
        CompoundTag zero = new CompoundTag();
        zero.put("Stack", boxStack(PLAIN_ID).save(new CompoundTag()));
        zero.putInt("Count", 0);
        hostileList.add(zero);
        // missing Stack: skipped
        CompoundTag noStack = new CompoundTag();
        noStack.putInt("Count", 5);
        hostileList.add(noStack);
        // non-storable stack: skipped
        CompoundTag stoneEntry = new CompoundTag();
        stoneEntry.put("Stack", new ItemStack(Items.STONE, 1).save(new CompoundTag()));
        stoneEntry.putInt("Count", 7);
        hostileList.add(stoneEntry);
        // over-cap count for a valid box: clamped to MAX_TOTAL
        CompoundTag over = new CompoundTag();
        over.put("Stack", boxStack(PLAIN_ID).save(new CompoundTag()));
        over.putInt("Count", 999999);
        hostileList.add(over);
        // duplicate entry of the same kind: merged into the first, clamped
        CompoundTag dup = new CompoundTag();
        dup.put("Stack", boxStack(PLAIN_ID).save(new CompoundTag()));
        dup.putInt("Count", 10);
        hostileList.add(dup);
        hostile.put("Entries", hostileList);
        WeaponCrateBlockEntity hostileCrate = new WeaponCrateBlockEntity(pos, helper.getBlockState(pos));
        hostileCrate.load(hostile);
        helper.assertTrue(hostileCrate.totalCount() == StorageRules.MAX_TOTAL,
                "an over-cap hostile save is clamped to 1000, got " + hostileCrate.totalCount());
        helper.assertTrue(hostileCrate.entries().size() == 1,
                "duplicate kinds merge and invalid entries are dropped, got " + hostileCrate.entries().size());
        helper.assertTrue(hostileCrate.entries().get(0).count() == StorageRules.MAX_TOTAL,
                "the clamped duplicate keeps the full cap");

        // Recipe obtainability: the era copy under data/csgobox/recipes must
        // parse into a shaped recipe that yields the crate item.
        Recipe<?> crateRecipe = helper.getLevel().getRecipeManager()
                .byKey(new ResourceLocation("csgobox", "weapon_crate")).orElse(null);
        helper.assertTrue(crateRecipe != null, "the weapon crate recipe must load from the datapack");
        helper.assertTrue(crateRecipe.getResultItem(helper.getLevel().registryAccess())
                        .is(ModBlocks.WEAPON_CRATE_ITEM.get()),
                "the weapon crate recipe must craft the crate item");

        // Search filter + paging over the block entity through a server menu.
        Player player = freshPlayer(helper);
        WeaponCrateMenu menu = new WeaponCrateMenu(1, player.getInventory(), crate);
        helper.assertTrue(menu.pageCount() == 1, "two entries fit one page");
        helper.assertTrue(menu.storedCount(0) == 1000 - 2, "cell 0 is the merged plain entry");
        helper.assertTrue(!menu.storedStack(0).isEmpty(), "cell 0 has a representative stack");
        menu.applyRemoteView(plainDef.name().getString(), 0);
        helper.assertTrue(menu.filteredEntries().size() == 1, "search by name narrows to the plain box entry");
        menu.applyRemoteView("zzz-no-such-box", 0);
        helper.assertTrue(menu.filteredEntries().isEmpty(), "non-matching search hides every entry");
        menu.applyRemoteView("", 0);
        helper.assertTrue(menu.filteredEntries().size() == 2, "empty query restores both entries");

        // Kind cap is decoupled from the 54-cell page: 55 distinct kinds must
        // span 2 pages and the snapshot must only carry the visible cells.
        WeaponCrateBlockEntity multi = new WeaponCrateBlockEntity(pos,
                ModBlocks.WEAPON_CRATE.get().defaultBlockState());
        for (int k = 0; k < 55; k++) {
            ItemStack variant = boxStack(id("gametest_variant_" + k));
            multi.insert(variant, 1, multi.entries().size());
        }
        helper.assertTrue(multi.entries().size() == 55, "55 distinct kinds fit past one page, got " + multi.entries().size());
        helper.assertTrue(multi.totalCount() == 55, "cached total matches 55 inserts, got " + multi.totalCount());
        WeaponCrateMenu multiMenu = new WeaponCrateMenu(2, player.getInventory(), multi);
        helper.assertTrue(multiMenu.pageCount() == 2, "55 kinds span two 54-cell pages, got " + multiMenu.pageCount());
        multiMenu.applyRemoteView("", 1);
        helper.assertTrue(multiMenu.storedCount(0) == 1, "page 2 cell 0 holds the 55th kind");
        PacketStorageState page2 = PacketStorageState.of(multiMenu);
        helper.assertTrue(page2.stacks().size() == 1 && page2.counts().size() == 1,
                "the snapshot only carries visible cells, got " + page2.stacks().size());

        // SWAP (number key / offhand F) over display cells is server-authoritative:
        // storing the hotbar stack must consume it even when the target cell is
        // empty (regression: inserting a copy left the hotbar stack in place and
        // duplicated the items).
        WeaponCrateBlockEntity swapCrate = new WeaponCrateBlockEntity(pos,
                ModBlocks.WEAPON_CRATE.get().defaultBlockState());
        WeaponCrateMenu swapMenu = new WeaponCrateMenu(3, player.getInventory(), swapCrate);
        ItemStack swapBox = boxStack(PLAIN_ID);
        swapBox.setCount(4);
        player.getInventory().items.set(0, swapBox);
        swapMenu.clicked(0, 0, net.minecraft.world.inventory.ClickType.SWAP, player);
        helper.assertTrue(swapCrate.entries().size() == 1 && swapCrate.totalCount() == 4,
                "SWAP into an empty cell stores the hotbar stack once, got " + swapCrate.totalCount());
        helper.assertTrue(player.getInventory().items.get(0).isEmpty(),
                "SWAP into an empty cell consumes the hotbar stack, got "
                        + player.getInventory().items.get(0).getCount());

        ItemStack swapTerminal = boxStack(TERMINAL_ID);
        swapTerminal.setCount(1);
        player.getInventory().items.set(0, swapTerminal);
        swapMenu.clicked(0, 0, net.minecraft.world.inventory.ClickType.SWAP, player);
        ItemStack swappedBack = player.getInventory().items.get(0);
        helper.assertTrue(swapCrate.entries().size() == 1 && swapCrate.totalCount() == 1,
                "SWAP with an occupied cell replaces the stored kind, got total " + swapCrate.totalCount());
        helper.assertTrue(!swappedBack.isEmpty() && PLAIN_ID.equals(ItemCsgoBox.getBoxId(swappedBack))
                        && swappedBack.getCount() == 4,
                "SWAP returns the previous cell kind to the hotbar, got " + swappedBack.getCount());
        helper.assertTrue(TERMINAL_ID.equals(ItemCsgoBox.getBoxId(swapCrate.entries().get(0).stack())),
                "the crate now holds the swapped-in terminal kind");
        player.getInventory().items.set(0, ItemStack.EMPTY);

        // 56th distinct kind swaps in past the old 54-cell cap
        // (StorageRules.MAX_KINDS = 540).
        ItemStack variant56 = boxStack(id("gametest_variant_56"));
        player.getInventory().items.set(0, variant56);
        multiMenu.applyRemoteView("", 1);
        multiMenu.clicked(1, 0, net.minecraft.world.inventory.ClickType.SWAP, player);
        helper.assertTrue(multi.entries().size() == 56 && multi.totalCount() == 56,
                "SWAP may add a kind past the 54-cell page, got kinds=" + multi.entries().size());
        helper.assertTrue(player.getInventory().items.get(0).isEmpty(),
                "SWAP of the 56th kind consumes the hotbar stack");
        player.getInventory().items.set(0, ItemStack.EMPTY);

        // CLONE (creative middle-click) must be refused for non-creative players.
        multiMenu.applyRemoteView("", 0);
        multiMenu.setCarried(ItemStack.EMPTY);
        int beforeClone = multi.totalCount();
        multiMenu.clicked(0, 0, net.minecraft.world.inventory.ClickType.CLONE, player);
        helper.assertTrue(multiMenu.getCarried().isEmpty(),
                "non-creative CLONE leaves the cursor empty");
        helper.assertTrue(multi.totalCount() == beforeClone,
                "non-creative CLONE must not withdraw from the crate");

        // Packet state round trip: server snapshot encodes/decodes with the
        // full count (1000-ish, above vanilla's 99 display limit).
        PacketStorageState snapshot = PacketStorageState.of(menu);
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        snapshot.encode(buf);
        PacketStorageState decoded = new PacketStorageState(buf);
        helper.assertTrue(decoded.containerId() == snapshot.containerId(), "packet container id survives");
        helper.assertTrue(decoded.totalStored() == 1000, "packet carries the full 1000 total");
        helper.assertTrue(decoded.counts().size() == 2, "packet carries only the 2 visible cells, got " + decoded.counts().size());
        helper.assertTrue(decoded.counts().get(0) == 1000 - 2, "cell 0 carries the real high count");

        // Left click with an empty cursor withdraws one max stack (16 for the
        // generic box item) into the carried stack.
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().getCount() == 16,
                "left-click withdraw takes one max stack, got " + menu.getCarried().getCount());
        helper.assertTrue(crate.totalCount() == 984, "withdraw reduces the total by 16, got " + crate.totalCount());
        menu.setCarried(ItemStack.EMPTY);

        // Quick-move a storable player inventory slot (index 54 = first
        // player slot, inventory slot 9) deposits it into the crate.
        ItemStack invBox = boxStack(PLAIN_ID);
        invBox.setCount(4);
        player.getInventory().items.set(9, invBox);
        menu.quickMoveStack(player, 54);
        helper.assertTrue(crate.totalCount() == 988,
                "quick-move deposits the 4 boxes into the merged entry, got " + crate.totalCount());

        // Single-item drop on break: breaking with drops enabled runs the
        // shulker-box-style block loot table (copy_nbt), spawning exactly one
        // weapon_crate item carrying all stored entries in BlockEntityTag,
        // so a full crate never floods the world with item entities.
        // Note: helper.destroyBlock(pos) passes drop=false and never runs loot.
        int expectedTotal = crate.totalCount();
        helper.getLevel().destroyBlock(helper.absolutePos(pos), true);
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(helper.absolutePos(pos)).inflate(4.0D));
        helper.assertTrue(drops.size() == 1,
                "breaking a full crate spawns one item entity, got " + drops.size());
        ItemStack crateDrop = drops.isEmpty() ? ItemStack.EMPTY : drops.get(0).getItem();
        helper.assertTrue(crateDrop.is(ModBlocks.WEAPON_CRATE_ITEM.get()),
                "the single drop is the weapon crate item");
        CompoundTag beTag = crateDrop.getTagElement("BlockEntityTag");
        helper.assertTrue(beTag != null && beTag.contains("Entries"),
                "the dropped crate carries its stored entries");
        WeaponCrateBlockEntity restoredCrate = new WeaponCrateBlockEntity(pos,
                ModBlocks.WEAPON_CRATE.get().defaultBlockState());
        restoredCrate.load(beTag);
        helper.assertTrue(restoredCrate.totalCount() == expectedTotal,
                "the dropped crate restores everything stored: got " + restoredCrate.totalCount()
                        + " of " + expectedTotal);
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Inventory storage component (weapon_crate) automation + comparator
    // ------------------------------------------------------------------

    /**
     * The crate's automation face and redstone output: the item-handler
     * capability is reachable for it, simulated inserts/extracts report without
     * mutating, insertion merges same kinds and hands overflow back instead of
     * voiding it at the 1000-item cap, extraction pulls from the referenced
     * entry, and the comparator signal tracks how full the crate is.
     */
    @GameTest(batch = "gt14", template = "empty5x5", timeoutTicks = 400)
    public static void gametestWeaponCrateAutomationAndComparator(GameTestHelper helper) throws IOException {
        deployFixtures();
        BlockPos pos = BlockPos.ZERO;
        helper.setBlock(pos, ModBlocks.WEAPON_CRATE.get());
        WeaponCrateBlockEntity crate = (WeaponCrateBlockEntity) helper.getBlockEntity(pos);

        helper.assertTrue(comparatorSignal(helper, pos) == 0, "an empty crate emits no comparator signal");

        LazyOptional<IItemHandler> capability = crate.getCapability(ForgeCapabilities.ITEM_HANDLER, null);
        helper.assertTrue(capability.isPresent(), "the crate exposes the item-handler capability");
        IItemHandler handler = capability.orElseThrow(() -> new IllegalStateException("item handler missing"));
        helper.assertTrue(handler.getSlots() == WeaponCrateMenu.GRID_SIZE,
                "the handler exposes the 54-slot window, got " + handler.getSlots());

        // Simulated insert must report and change nothing.
        ItemStack plain = boxStack(PLAIN_ID);
        plain.setCount(5);
        helper.assertTrue(handler.insertItem(0, plain.copy(), true).isEmpty(),
                "a simulated insert reports the whole stack fits");
        helper.assertTrue(crate.totalCount() == 0, "a simulated insert stores nothing");

        // A real insert consumes the stack; non-boxes are refused.
        helper.assertTrue(handler.insertItem(0, plain.copy(), false).isEmpty(),
                "a real insert consumes the stack");
        helper.assertTrue(crate.totalCount() == 5, "5 boxes stored through the handler, got " + crate.totalCount());
        helper.assertTrue(handler.insertItem(0, new ItemStack(Items.STONE, 1), false).getCount() == 1,
                "non-box stacks are refused by the handler");

        // Fill to the cap; overflow comes back instead of being voided.
        ItemStack chunk = boxStack(PLAIN_ID);
        chunk.setCount(16);
        int guard = 0;
        while (crate.totalCount() < StorageRules.MAX_TOTAL && guard++ < 100) {
            handler.insertItem(0, chunk.copy(), false);
        }
        helper.assertTrue(crate.totalCount() == StorageRules.MAX_TOTAL,
                "the handler fills the crate to the cap, got " + crate.totalCount());
        ItemStack overflow = handler.insertItem(0, chunk.copy(), false);
        helper.assertTrue(overflow.getCount() == 16, "overflow past the cap is returned, not voided");
        helper.assertTrue(comparatorSignal(helper, pos) == 15,
                "a full crate emits signal 15, got " + comparatorSignal(helper, pos));

        // Extraction: simulated first, then real; the stored total follows.
        helper.assertTrue(handler.extractItem(0, 7, true).getCount() == 7, "a simulated extract reports 7");
        helper.assertTrue(crate.totalCount() == StorageRules.MAX_TOTAL, "a simulated extract changes nothing");
        ItemStack taken = handler.extractItem(0, 7, false);
        helper.assertTrue(taken.getCount() == 7, "a real extract returns 7, got " + taken.getCount());
        helper.assertTrue(WeaponCrateBlockEntity.isStorable(taken), "extracted stacks stay box items");
        helper.assertTrue(crate.totalCount() == StorageRules.MAX_TOTAL - 7,
                "extraction updates the stored total, got " + crate.totalCount());

        // 500 / 1000 items -> ceil(500 * 15 / 1000) = 8.
        while (crate.totalCount() > 500) {
            handler.extractItem(0, Math.min(64, crate.totalCount() - 500), false);
        }
        helper.assertTrue(comparatorSignal(helper, pos) == 8,
                "a half-full crate emits signal 8, got " + comparatorSignal(helper, pos));

        // Hopper path (WorldlyContainer): a slot reports at most one stack, so
        // vanilla's "take the whole slot" can never swallow the entry, and the
        // merge write-back ("reported + 1") adds exactly one item.
        helper.assertTrue(crate.getContainerSize() == WeaponCrateMenu.GRID_SIZE,
                "the crate reports 54 container slots, got " + crate.getContainerSize());
        helper.assertTrue(crate.getSlotsForFace(null).length == WeaponCrateMenu.GRID_SIZE,
                "every slot is reachable from every face");
        helper.assertTrue(crate.getItem(0).getCount() == 16,
                "a slot reports one max stack, got " + crate.getItem(0).getCount());
        helper.assertTrue(crate.getItem(1).isEmpty(), "slots past the stored kinds are empty");
        helper.assertTrue(crate.canPlaceItem(0, boxStack(PLAIN_ID)), "boxes may be inserted through a face");
        helper.assertTrue(!crate.canPlaceItem(0, new ItemStack(Items.STONE, 1)), "non-boxes may not");
        helper.assertTrue(crate.canTakeItemThroughFace(0, crate.getItem(0), net.minecraft.core.Direction.DOWN),
                "the stored entry may be taken through a face");
        helper.assertTrue(!crate.canTakeItemThroughFace(1, crate.getItem(1), net.minecraft.core.Direction.DOWN),
                "an empty slot yields nothing");

        int beforeHopper = crate.totalCount();
        ItemStack merged = crate.getItem(0).copy();
        merged.setCount(merged.getCount() + 1);
        crate.setItem(0, merged);
        helper.assertTrue(crate.totalCount() == beforeHopper + 1,
                "the merge write-back adds exactly one item, got " + (crate.totalCount() - beforeHopper));
        ItemStack hopperTake = crate.removeItem(0, crate.getItem(0).getCount());
        helper.assertTrue(hopperTake.getCount() == 16,
                "the hopper takes one stack, got " + hopperTake.getCount());
        helper.assertTrue(crate.totalCount() == beforeHopper + 1 - 16,
                "the entry keeps everything else, got " + crate.totalCount());
        helper.succeed();
    }

    /** Comparator reading straight off the placed block at a relative pos. */
    private static int comparatorSignal(GameTestHelper helper, BlockPos pos) {
        BlockState state = helper.getBlockState(pos);
        return ((WeaponCrateBlock) state.getBlock())
                .getAnalogOutputSignal(state, helper.getLevel(), helper.absolutePos(pos));
    }

    /** Cost/result item identities of one offer. Counts are deliberately
     *  omitted — dynamic pricing re-samples within ±fluctuation per build,
     *  the item identities (and thus the pool gating) may not move. */
    private static String offerSignature(MerchantOffer offer) {
        String sig = offer.getCostA().getItem() + "->" + offer.getResult().getItem();
        return offer.getCostB().isEmpty() ? sig : sig + "+" + offer.getCostB().getItem();
    }

    /** How many of the level's mineral buys are active for this trader seed. */
    private static int activeMinerals(long seed, int level, boolean poolEnabled) {
        List<String> pool = MINERAL_POOLS.get(level);
        if (pool == null) {
            return 0;
        }
        int active = 0;
        for (String mineral : pool) {
            if (VillagerTradePool.isActive(seed, level, mineral, poolEnabled)) {
                active++;
            }
        }
        return active;
    }

    /** The always-present sale listings per level (the box/terminal pair only
     *  resolves while {@code box_sell_ratio} keeps the sale pool on; the
     *  fixture boxes always qualify — priced, enabled, requirement-free). */
    private static int fixedSaleCount(int level, boolean salesEnabled) {
        return switch (level) {
            case 1 -> 0;
            case 2 -> salesEnabled ? 1 : 0; // box sale
            case 3 -> 1;                    // points → key0
            case 4 -> salesEnabled ? 2 : 1; // key1 + terminal sale
            case 5 -> 1;                    // points+diamond → key2
            default -> 0;
        };
    }

    /** Shape assertions, dispatched by RESULT item: mineral buys pay a
     *  payable points stack for a pool-active mineral; box/terminal sales
     *  carry a registered, enabled box id of the right type; key sales use
     *  the points(+change) two-input convention. */
    private static void assertLevelOfferShapes(GameTestHelper helper, int level,
                                               List<MerchantOffer> offers, long seed,
                                               VillagerPricingConfig cfg) {
        Item point = ModItems.ITEM_ARMORY_POINT.get();
        Set<Item> mineralItems = new HashSet<>();
        int boxOffers = 0;
        int terminalOffers = 0;
        for (MerchantOffer offer : offers) {
            ItemStack costA = offer.getCostA();
            ItemStack costB = offer.getCostB();
            ItemStack result = offer.getResult();
            helper.assertTrue(!costA.isEmpty() && costA.getCount() >= 1,
                    "level " + level + " offer must cost at least one item");
            helper.assertTrue(!result.isEmpty(), "level " + level + " offer must grant a result");
            helper.assertTrue(costB.isEmpty() || costB.getCount() >= 1,
                    "level " + level + " second input must be empty or positive");

            Item resultItem = result.getItem();
            if (resultItem == ModItems.ITEM_CSGOBOX.get()) {
                boxOffers++;
                helper.assertTrue(costA.getItem() == point,
                        "the box/terminal sale must cost armory points");
                ResourceLocation boxId = ItemCsgoBox.getBoxId(result);
                helper.assertTrue(boxId != null, "the sold stack must carry its box id");
                BoxDefinition def = boxId == null ? null : BoxRegistry.get(boxId);
                helper.assertTrue(def != null, "the sold box must be registered: " + boxId);
                if (def != null) {
                    helper.assertTrue(def.enabled(), "the sold box must be enabled: " + boxId);
                    helper.assertTrue(!def.isTerminal(),
                            "the plain box sale must not carry a terminal definition: " + boxId);
                }
            } else if (resultItem == ModItems.ITEM_TERMINAL.get()) {
                terminalOffers++;
                helper.assertTrue(level == 4, "the terminal sale belongs at level 4");
                helper.assertTrue(costA.getItem() == point,
                        "the terminal sale must cost armory points");
                helper.assertTrue(costB.isEmpty(), "the terminal sale must be a one-input offer");
                ResourceLocation boxId = ItemCsgoBox.getBoxId(result);
                helper.assertTrue(boxId != null, "the sold terminal must carry its box id");
                BoxDefinition def = boxId == null ? null : BoxRegistry.get(boxId);
                helper.assertTrue(def != null, "the sold terminal box must be registered: " + boxId);
                if (def != null) {
                    helper.assertTrue(def.enabled(), "the sold terminal box must be enabled: " + boxId);
                    helper.assertTrue(def.isTerminal(),
                            "the terminal sale must carry a terminal definition: " + boxId);
                }
            } else if (resultItem == ModItems.ITEM_CSGO_KEY0.get()) {
                helper.assertTrue(level == 3, "the key0 sale belongs at level 3");
                helper.assertTrue(costA.getItem() == point && costB.isEmpty(),
                        "the key0 sale must cost one points stack");
            } else if (resultItem == ModItems.ITEM_CSGO_KEY1.get()) {
                helper.assertTrue(level == 4, "the key1 sale belongs at level 4");
                helper.assertTrue(costA.getItem() == point,
                        "the key1 sale must start with armory points");
                helper.assertTrue(costB.is(Items.GOLD_INGOT) && costB.getCount() >= 1,
                        "the key1 change must be at least one gold ingot");
            } else if (resultItem == ModItems.ITEM_CSGO_KEY2.get()) {
                helper.assertTrue(level == 5, "the key2 sale belongs at level 5");
                helper.assertTrue(costA.getItem() == point,
                        "the key2 sale must start with armory points");
                helper.assertTrue(costB.is(Items.DIAMOND) && costB.getCount() >= 1,
                        "the key2 change must be at least one diamond");
            } else if (resultItem == point) {
                String mineralId = mineralIdOf(costA.getItem());
                helper.assertTrue(mineralId != null,
                        "a mineral buy must cost a pool mineral, got " + costA.getItem());
                if (mineralId != null) {
                    helper.assertTrue(
                            VillagerTradePool.isActive(seed, level, mineralId, cfg.poolEnabled()),
                            "only pool-active minerals may resolve offers, got " + mineralId
                                    + " at level " + level);
                }
                helper.assertTrue(result.getCount() >= 1
                                && result.getCount() <= VillagerPricing.POINT_STACK_LIMIT,
                        "a mineral buy must pay a payable points stack, got " + result.getCount());
                helper.assertTrue(costB.isEmpty(), "a mineral buy must be a one-input offer");
                mineralItems.add(costA.getItem());
            } else {
                helper.assertTrue(false, "level " + level + " offer has an unexpected result: "
                        + result + " (cost " + costA + ")");
            }
        }
        helper.assertTrue(mineralItems.size() == activeMinerals(seed, level, cfg.poolEnabled()),
                "every active mineral must resolve exactly one offer at level " + level
                        + ": " + mineralItems);
        if (level == 2 || level == 4) {
            int expectedSales = cfg.boxSellRatio() > 0 ? 1 : 0;
            helper.assertTrue(boxOffers + terminalOffers == expectedSales,
                    "level " + level + " must carry exactly one box/terminal sale offer");
            helper.assertTrue(boxOffers == (level == 2 ? expectedSales : 0)
                            && terminalOffers == (level == 4 ? expectedSales : 0),
                    "level 2 sells a box and level 4 sells a terminal, got boxes=" + boxOffers
                            + " terminals=" + terminalOffers);
        }
    }

    /**
     * Negative/boundary coverage for the storage packets: a hostile or buggy
     * client can send an oversized query, a negative page, or a page size past
     * the 54-cell window. Decode must clamp or reject instead of throwing into
     * the netty thread with an unbounded allocation, and a valid snapshot must
     * preserve per-cell counts far above vanilla's 99 slot-sync limit.
     */
    @GameTest(batch = "gt15", template = "empty5x5", timeoutTicks = 400)
    public static void gametestStoragePacketBounds(GameTestHelper helper) {
        // Server-side constructor clamps hostile view input; PacketStorageView
        // has no accessors by design, so assert the wire shape it emits.
        PacketStorageView view = new PacketStorageView("x".repeat(200), -7);
        FriendlyByteBuf viewBuf = new FriendlyByteBuf(Unpooled.buffer());
        view.encode(viewBuf);
        helper.assertTrue(viewBuf.readUtf(64).length() == 64,
                "the view query clamps to 64 chars before it hits the wire");
        helper.assertTrue(viewBuf.readVarInt() == 0, "a negative page clamps to 0");
        // A well-formed packet must decode without throwing.
        FriendlyByteBuf viewBuf2 = new FriendlyByteBuf(Unpooled.buffer());
        view.encode(viewBuf2);
        new PacketStorageView(viewBuf2);

        // An oversized query on the wire is rejected by the decoder (writeUtf
        // with no bound simulates a hand-crafted packet).
        FriendlyByteBuf evilView = new FriendlyByteBuf(Unpooled.buffer());
        evilView.writeUtf("y".repeat(200));
        evilView.writeVarInt(0);
        helper.assertTrue(throwsOnDecode(() -> new PacketStorageView(evilView)),
                "an oversized query must be rejected on decode");

        // A page size above the 54-cell window must throw before allocating.
        helper.assertTrue(throwsOnDecode(() -> new PacketStorageState(stateBufWithSize(55))),
                "a 55-cell storage page must be rejected");
        // Negative sizes and non-positive sentinel values are rejected too.
        helper.assertTrue(throwsOnDecode(() -> new PacketStorageState(stateBufWithSize(-1))),
                "a negative storage page size must be rejected");

        // Valid snapshot: 54 cells, counts up to 1000, all clamping applied.
        List<ItemStack> stacks = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (int cell = 0; cell < WeaponCrateMenu.GRID_SIZE; cell++) {
            if (cell % 2 == 0) {
                ItemStack stack = boxStack(PLAIN_ID);
                stack.setCount(1);
                stacks.add(stack);
                counts.add(1000);
            } else {
                stacks.add(ItemStack.EMPTY);
                counts.add(0);
            }
        }
        PacketStorageState state = new PacketStorageState(3, "q".repeat(80), -2, 0, -5, stacks, counts);
        helper.assertTrue(state.query().length() == 64, "the state query clamps to 64 chars");
        helper.assertTrue(state.page() == 0 && state.pageCount() == 1 && state.totalStored() == 0,
                "page/pageCount/totalStored clamp to their lower bounds");
        FriendlyByteBuf stateBuf = new FriendlyByteBuf(Unpooled.buffer());
        state.encode(stateBuf);
        PacketStorageState stateRt = new PacketStorageState(stateBuf);
        helper.assertTrue(stateRt.stacks().size() == WeaponCrateMenu.GRID_SIZE,
                "all 54 cells survive the wire round trip, got " + stateRt.stacks().size());
        helper.assertTrue(stateRt.counts().size() == WeaponCrateMenu.GRID_SIZE,
                "all 54 counts survive the wire round trip");
        helper.assertTrue(stateRt.counts().get(0) == 1000,
                "counts far above the 99 slot-sync limit stay exact, got " + stateRt.counts().get(0));
        helper.assertTrue(stateRt.stacks().get(1).isEmpty() && stateRt.counts().get(1) == 0,
                "empty cells stay empty");
        helper.succeed();
    }

    private static FriendlyByteBuf stateBufWithSize(int size) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(0);
        buf.writeUtf("");
        buf.writeVarInt(0);
        buf.writeVarInt(1);
        buf.writeVarInt(0);
        buf.writeVarInt(size);
        return buf;
    }

    private static boolean throwsOnDecode(Runnable decode) {
        try {
            decode.run();
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Reverse lookup: {@link VillagerTradePool} mineral key for a cost item. */
    private static String mineralIdOf(Item item) {
        for (Map.Entry<String, Item> e : POOL_MINERALS.entrySet()) {
            if (e.getValue() == item) {
                return e.getKey();
            }
        }
        return null;
    }

    /** Full-fidelity definition comparison for the wire roundtrip. Record
     *  equals cannot be used as-is: 1.20.1 {@link ItemStack} does not override
     *  {@code equals} ({@link ItemStack#matches} is the item+count+tag
     *  comparison, so a GradeGroup's item list would compare by reference),
     *  and {@link PityPolicy} is a plain class without equals — both get
     *  explicit value comparisons here. MutableComponent.equals is real on
     *  1.20.1, so the name keeps full style fidelity. */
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
