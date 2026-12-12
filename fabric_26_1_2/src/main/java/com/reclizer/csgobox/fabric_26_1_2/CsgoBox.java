package com.reclizer.csgobox.fabric_26_1_2;

import com.mojang.logging.LogUtils;
import com.reclizer.csgobox.box.BoxDefaults;
import com.reclizer.csgobox.box.BoxFileWatcher;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.fabric_26_1_2.advancement.ModLoadedTrigger;
import com.reclizer.csgobox.fabric_26_1_2.advancement.OpenedBoxTrigger;
import com.reclizer.csgobox.fabric_26_1_2.advancement.TerminalBrokeTrigger;
import com.reclizer.csgobox.fabric_26_1_2.advancement.TerminalDealTrigger;
import com.reclizer.csgobox.fabric_26_1_2.block.ModBlocks;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.fabric_26_1_2.box.WorldIdentity;
import com.reclizer.csgobox.fabric_26_1_2.command.CsboxCommand;
import com.reclizer.csgobox.fabric_26_1_2.command.EditorCommand;
import com.reclizer.csgobox.fabric_26_1_2.config.CsboxConfig;
import com.reclizer.csgobox.fabric_26_1_2.event.ModEvents;
import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.item.ModItems;
import com.reclizer.csgobox.fabric_26_1_2.menu.ModMenus;
import com.reclizer.csgobox.fabric_26_1_2.net.Networking;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncTextBlocks;
import com.reclizer.csgobox.fabric_26_1_2.sounds.ModSounds;
import com.reclizer.csgobox.fabric_26_1_2.villager.ModVillagers;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fabric entry point. Registration happens directly in {@link #onInitialize()}
 * (Fabric has no mod event bus); the memoized suppliers in the Mod* classes
 * keep the same call-site shape as the other platforms. The 3D preview PIP
 * renderers register from the client entrypoint ({@link CsgoBoxClient}) via
 * fabric-rendering-v1's PictureInPictureRendererRegistry.
 */
public class CsgoBox implements ModInitializer {

    public static final String MODID = "csgobox";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** Whether a mod with the given id is loaded. Used by the box JSON loader
     *  to tell "item id typo" from "target mod not installed" (v2.0.1). */
    public static boolean isModLoaded(String modId) {
        if (modId == null || modId.isBlank()) {
            return false;
        }
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    /**
     * v2.0.1 permission gate for the {@code permission} box config field.
     * Defaults to allow-all; a modpack wires this to its permission backend
     * once at startup. The gate receives the player and the permission node
     * from the box JSON.
     */
    public static java.util.function.BiPredicate<ServerPlayer, String> PERMISSION_GATE =
            (player, node) -> true;

    public static final CsboxConfig CONFIG = new CsboxConfig();
    public static Stat<Identifier> OPENED_BOXES_STAT;
    public static final Identifier TERMINAL_BUYS_STAT_ID =
            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "terminal_buys");
    public static Stat<Identifier> TERMINAL_BUYS_STAT;

    /** Background pool for {@code PacketCsgoBulkProgress} rolls (2 daemon
     *  threads; further requests queue). Same shape as the other platforms. */
    public static final ExecutorService BULK_COMPUTE_POOL = new ThreadPoolExecutor(
            2, 2, 0L, TimeUnit.MILLISECONDS,
            // Bounded work queue (v2.2.0-fix): overflow rethrows after logging
            // so CompletableFuture.supplyAsync() surfaces
            // RejectedExecutionException at the submit site.
            new ArrayBlockingQueue<>(64),
            new ThreadFactory() {
                private final AtomicInteger counter = new AtomicInteger();

                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "csgobox-bulk-compute-" + counter.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                }
            },
            (r, e) -> {
                LOGGER.warn("[csgo-bulk] bulk compute queue full (64); batch rejected");
                throw new RejectedExecutionException("csgo-bulk queue full");
            });

    /** Watches {@code config/csbox/} for JSON changes (debounced reload);
     *  created in {@link #onInitialize()}, shut down in {@link #onServerStopping()}. */
    private static BoxFileWatcher boxWatcher;

    /** Current server — the Fabric stand-in for NeoForge's
     *  {@code ServerLifecycleHooks.getCurrentServer()}. */
    private static volatile MinecraftServer currentServer;

    public static MinecraftServer currentServer() {
        return currentServer;
    }

    @Override
    public void onInitialize() {

        registerCustomStatsAndTriggers();
        ModSounds.register();
        ItemCsgoBox.registerDataComponents();
        ModItems.register();
        ModItems.registerTab();
        com.reclizer.csgobox.fabric_26_1_2.crafting.ModRecipes.register();
        ModBlocks.register();
        ModMenus.register();
        ModVillagers.register();

        Networking.register();

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            currentServer = server;
            onServerStarting(server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> onServerStopping());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> currentServer = null);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            CsboxCommand.register(dispatcher);
            EditorCommand.register(dispatcher);
        });

        ModEvents.registerListeners();

        // commonSetup equivalent: ship a tunable default villager-pricing
        // config on first run (the datapack trades read it lazily through the
        // loot number provider), then load box definitions after our own
        // items are registered so the creative tab is populated.
        // onServerStarting re-runs loadAll() per world (idempotent). On the
        // dedicated server the init-time load parses fine; on the CLIENT,
        // 26.x binds item data components only after fabric's startClient
        // hook (both entrypoints fire inside Minecraft.<init>), so an
        // ItemStack built here throws "Components not bound yet" and the
        // whole pass would just spray NPEs — the client's real first load is
        // CsgoBoxClient's CLIENT_STARTED rescan, with tags and other mods'
        // items already bound.
        BoxDefaults.writeVillagerPricesIfMissing(FabricLoader.getInstance().getConfigDir().resolve("csbox"));
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER) {
            BoxJsonLoader.loadAll();
        }
        if (CONFIG.enableHotReload()) {
            startBoxWatcher();
        }
        LOGGER.info("CS2 Box initialized successfully (Fabric)");
    }

    /** Persists {@code config/csgobox.json} — the Cloth Config screen's
     *  saving runnable calls this (Fabric has no CONFIG_SPEC to save). */
    public static void saveConfig() {
        CONFIG.save();
    }

    private static void registerCustomStatsAndTriggers() {
        Registry.register(BuiltInRegistries.CUSTOM_STAT, OpenedBoxTrigger.STAT_ID, OpenedBoxTrigger.STAT_ID);
        Registry.register(BuiltInRegistries.CUSTOM_STAT, TERMINAL_BUYS_STAT_ID, TERMINAL_BUYS_STAT_ID);
        Registry.register(BuiltInRegistries.TRIGGER_TYPES, OpenedBoxTrigger.ID, OpenedBoxTrigger.INSTANCE);
        Registry.register(BuiltInRegistries.TRIGGER_TYPES, ModLoadedTrigger.ID, ModLoadedTrigger.INSTANCE);
        Registry.register(BuiltInRegistries.TRIGGER_TYPES, TerminalDealTrigger.ID, TerminalDealTrigger.INSTANCE);
        Registry.register(BuiltInRegistries.TRIGGER_TYPES, TerminalBrokeTrigger.ID, TerminalBrokeTrigger.INSTANCE);
        OPENED_BOXES_STAT = Stats.CUSTOM.get(OpenedBoxTrigger.STAT_ID);
        TERMINAL_BUYS_STAT = Stats.CUSTOM.get(TERMINAL_BUYS_STAT_ID);
        LOGGER.info("Resolved custom stats {} / {}", OPENED_BOXES_STAT, TERMINAL_BUYS_STAT);
    }

    private static void onServerStarting(MinecraftServer server) {
        // Scope rules and scoped prices match against this save / server.
        ServerIdentity.bind(WorldIdentity.of(server));
        BoxJsonLoader.clearCache();
        if (CONFIG.loadDefaultBoxes()) {
            BoxJsonLoader.loadAll();
        }
        com.reclizer.csgobox.fabric_26_1_2.terminal.TerminalSessionManager.bindServer(server);
        // RP-09: bind the persisted box stats to this world (load; also clears
        // any previous world's in-memory state — singleplayer re-entry safe).
        com.reclizer.csgobox.fabric_26_1_2.stats.StatsStateStore.bind(server);
        LOGGER.info("CS2 Box server started with {} box definitions", BoxRegistry.size());
        LOGGER.info("CS2 Box save/server identity keys: {} (configs offered to players are tagged '{}')",
                ServerIdentity.keys(), ServerIdentity.canonicalKey());
    }

    private static void onServerStopping() {
        ServerIdentity.unbind();
        com.reclizer.csgobox.fabric_26_1_2.terminal.TerminalSessionManager.saveNow();
        // RP-09: final stats flush + drop the bound world server.
        com.reclizer.csgobox.fabric_26_1_2.stats.StatsStateStore.unbind();
        com.reclizer.csgobox.fabric_26_1_2.terminal.TerminalSessionManager.unbindServer();
        BoxJsonLoader.clearCache();
        com.reclizer.csgobox.logic.BoxConstraintTracker.reset();
        com.reclizer.csgobox.logic.PityTracker.reset();
        com.reclizer.csgobox.terminal.TerminalStockManager.reset();
        com.reclizer.csgobox.logic.OpenBlockGuard.reset();
        if (boxWatcher != null) {
            boxWatcher.stop();
            boxWatcher = null;
        }
    }

    /** Runs {@code task} with the config file watcher's reload suppressed —
     *  for JSON writes the mod itself makes behind the watcher's back (the
     *  configs a server hands out on login). Without a watcher the task just
     *  runs. See {@link BoxFileWatcher#runSuppressed}. */
    public static void runWithWatcherSuppressed(Runnable task) {
        BoxFileWatcher watcher = boxWatcher;
        if (watcher == null) {
            task.run();
        } else {
            watcher.runSuppressed(task);
        }
    }

    private static void startBoxWatcher() {
        if (boxWatcher != null) {
            return;
        }
        Path boxesDir = FabricLoader.getInstance().getConfigDir().resolve("csbox");
        boxWatcher = BoxFileWatcher.start(
                boxesDir,
                () -> {
                    BoxJsonLoader.reloadPreserving();
                    var server = currentServer;
                    if (server != null) {
                        server.execute(CsgoBox::broadcastBoxDefinitions);
                        server.execute(CsgoBox::broadcastTextBlocks);
                    }
                },
                msg -> LOGGER.info("[BoxFileWatcher] {}", msg),
                (msg, err) -> LOGGER.error("[BoxFileWatcher] {}", msg, err));
    }

    /** Broadcasts the box registry to all players so client registries follow
     *  server state after reloads. No-op on the client or without a server. */
    public static void broadcastBoxDefinitions() {
        var server = currentServer;
        if (server == null) {
            return;
        }
        PacketSyncBoxDefinitions packet = PacketSyncBoxDefinitions.ofAll();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, packet);
        }
    }

    /** Broadcasts the examine-text registry ({@code config/csbox/text/}) to
     *  all players so the inspect screen's description block follows server
     *  state after reloads. No-op on the client or without a server. */
    public static void broadcastTextBlocks() {
        var server = currentServer;
        if (server == null) {
            return;
        }
        PacketSyncTextBlocks packet = PacketSyncTextBlocks.ofAll();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, packet);
        }
    }

    public static boolean debug() {
        return false;
    }
}
