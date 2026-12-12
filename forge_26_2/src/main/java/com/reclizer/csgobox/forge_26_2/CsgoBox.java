package com.reclizer.csgobox.forge_26_2;

import com.mojang.logging.LogUtils;
import com.reclizer.csgobox.box.BoxDefaults;
import com.reclizer.csgobox.box.BoxFileWatcher;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.forge_26_2.box.BoxJsonLoader;
import com.reclizer.csgobox.forge_26_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_26_2.box.WorldIdentity;
import com.reclizer.csgobox.forge_26_2.config.ClothConfigHook;
import com.reclizer.csgobox.forge_26_2.config.CsboxConfig;
import com.reclizer.csgobox.forge_26_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_26_2.item.ItemTerminal;
import com.reclizer.csgobox.forge_26_2.item.ModItems;
import com.reclizer.csgobox.forge_26_2.menu.ModMenus;
import com.reclizer.csgobox.forge_26_2.packet.Networking;
import com.reclizer.csgobox.forge_26_2.advancement.OpenedBoxTrigger;
import com.reclizer.csgobox.forge_26_2.advancement.ModLoadedTrigger;
import com.reclizer.csgobox.forge_26_2.advancement.TerminalBrokeTrigger;
import com.reclizer.csgobox.forge_26_2.advancement.TerminalDealTrigger;
import com.reclizer.csgobox.forge_26_2.packet.PacketCsgoBulkProgress;
import com.reclizer.csgobox.forge_26_2.sounds.ModSounds;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterPictureInPictureRendererEvent;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.registries.RegisterEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

@Mod(CsgoBox.MODID)
public class CsgoBox {

    public static final String MODID = "csgobox";
    public static final Logger LOGGER = LogUtils.getLogger();
    /** Whether a mod with the given id is loaded. Used by the box JSON loader
     *  to tell "item id typo" from "target mod not installed" (v2.0.1). */
    public static boolean isModLoaded(String modId) {
        if (modId == null || modId.isBlank()) {
            return false;
        }
        return net.minecraftforge.fml.ModList.isLoaded(modId);
    }

    /**
     * v2.0.1 permission gate for the {@code permission} box config field.
     * Defaults to allow-all; a modpack wires this to its permission backend
     * (e.g. (player) -> LuckPerms...() ) once at startup. The gate receives the
     * player and the permission node from the box JSON.
     */
    public static java.util.function.BiPredicate<net.minecraft.server.level.ServerPlayer, String> PERMISSION_GATE =
            (player, node) -> true;

    public static final CsboxConfig CONFIG;
    public static final ForgeConfigSpec CONFIG_SPEC;
    public static Stat<Identifier> OPENED_BOXES_STAT;
    public static final Identifier TERMINAL_BUYS_STAT_ID =
            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "terminal_buys");
    public static Stat<Identifier> TERMINAL_BUYS_STAT;

    /** Background pool for {@code PacketCsgoBulkProgress} rolls (2 daemon
     *  threads; further requests queue). Shut down on mod unload. */
    public static final ExecutorService BULK_COMPUTE_POOL = new ThreadPoolExecutor(
            2, 2, 0L, TimeUnit.MILLISECONDS,
            // Bounded work queue (v2.2.0-fix): an unbounded LinkedBlockingQueue
            // let flood requests pile up without limit. Overflow rethrows after
            // logging so CompletableFuture.supplyAsync() surfaces
            // RejectedExecutionException at the submit site, which sends the
            // authoritative rejected packet instead of leaving the future
            // pending forever (catch in PacketCsgoBulkProgress).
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
                throw new java.util.concurrent.RejectedExecutionException("csgo-bulk queue full");
            });

    /** Watches {@code config/csbox/} for JSON changes (debounced reload);
     *  created in {@link #commonSetup}, shut down in {@link #onServerStopping}. */
    private static BoxFileWatcher boxWatcher;

    static {
        var pair = new ForgeConfigSpec.Builder()
                .configure(CsboxConfig::new);
        CONFIG = pair.getLeft();
        CONFIG_SPEC = pair.getRight();
    }

    public CsgoBox(FMLJavaModLoadingContext context) {
        BusGroup modEventBus = context.getModBusGroup();
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, CONFIG_SPEC, "csgobox.toml");

        // Cloth Config GUI (optional client mod). The registration lives in
        // ClothConfigHook: even a dist-guarded lambda compiles into THIS class
        // as a synthetic method whose signature mentions Screen. Isolated there,
        // it cannot be picked up by any future event-bus reflection over this
        // class (issue #2 pattern). The hook class is only loaded on clients.
        ClothConfigHook.registerIfClientWithCloth();

        FMLCommonSetupEvent.getBus(modEventBus).addListener(this::commonSetup);
        Networking.registerMessages();
        FMLCommonSetupEvent.getBus(modEventBus).addListener(this::resolveOpenedBoxesStat);
        FMLCommonSetupEvent.getBus(modEventBus).addListener(this::resolveTerminalBuysStat);
        ModConfigEvent.Reloading.getBus(modEventBus).addListener((ModConfigEvent.Reloading event) -> {
            if (event.getConfig().getSpec() == CONFIG_SPEC) {
                LOGGER.info("CS2 Box config reloaded");
            }
        });
        RegisterEvent.getBus(modEventBus).addListener((RegisterEvent event) -> {
            ResourceKey<?> registryKey = event.getRegistryKey();
            if (registryKey.equals(Registries.CUSTOM_STAT)) {
                event.register(Registries.CUSTOM_STAT, OpenedBoxTrigger.STAT_ID, () -> OpenedBoxTrigger.STAT_ID);
                event.register(Registries.CUSTOM_STAT, TERMINAL_BUYS_STAT_ID, () -> TERMINAL_BUYS_STAT_ID);
            } else if (registryKey.equals(Registries.TRIGGER_TYPE)) {
                event.register(Registries.TRIGGER_TYPE, OpenedBoxTrigger.ID, () -> OpenedBoxTrigger.INSTANCE);
                event.register(Registries.TRIGGER_TYPE, ModLoadedTrigger.ID, () -> ModLoadedTrigger.INSTANCE);
                event.register(Registries.TRIGGER_TYPE, TerminalDealTrigger.ID, () -> TerminalDealTrigger.INSTANCE);
                event.register(Registries.TRIGGER_TYPE, TerminalBrokeTrigger.ID, () -> TerminalBrokeTrigger.INSTANCE);
            }
        });

        ModSounds.SOUNDS.register(modEventBus);
        ItemCsgoBox.registerDataComponents(modEventBus);
        ModItems.register(modEventBus);
        ModItems.registerTab(modEventBus);
        com.reclizer.csgobox.forge_26_2.crafting.ModRecipes.register(modEventBus);
        com.reclizer.csgobox.forge_26_2.block.ModBlocks.register(modEventBus);
        ModMenus.register(modEventBus);
        com.reclizer.csgobox.forge_26_2.villager.ModVillagers.register(modEventBus);

        // Forge's EVENT_BUS validates @SubscribeEvent on every method of a
        // registered object (strict mode); the un-annotated lifecycle handlers
        // would be rejected. Register on the per-event static buses instead.
        ServerStartingEvent.BUS.addListener(this::onServerStarting);
        ServerStoppingEvent.BUS.addListener(this::onServerStopping);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        // Ship a tunable default villager-pricing config on first run (the
        // datapack trades read it lazily through the loot number provider).
        BoxDefaults.writeVillagerPricesIfMissing(FMLPaths.CONFIGDIR.get().resolve("csbox"));
        if (CONFIG.enableHotReload()) {
            event.enqueueWork(this::startBoxWatcher);
        }
        LOGGER.info("CS2 Box initialized successfully");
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

    private void startBoxWatcher() {
        if (boxWatcher != null) {
            return;
        }
        Path boxesDir = FMLPaths.CONFIGDIR.get().resolve("csbox");
        boxWatcher = BoxFileWatcher.start(
                boxesDir,
                () -> {
                    BoxJsonLoader.reloadPreserving();
                    net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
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
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        com.reclizer.csgobox.forge_26_2.packet.PacketSyncBoxDefinitions packet =
                com.reclizer.csgobox.forge_26_2.packet.PacketSyncBoxDefinitions.ofAll();
        for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
            com.reclizer.csgobox.forge_26_2.packet.Networking.sendToPlayer(packet, player);
        }
    }

    /** Broadcasts the examine-text registry ({@code config/csbox/text/}) to
     *  all players so the inspect screen's description block follows server
     *  state after reloads. No-op on the client or without a server. */
    public static void broadcastTextBlocks() {
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        com.reclizer.csgobox.forge_26_2.packet.PacketSyncTextBlocks packet =
                com.reclizer.csgobox.forge_26_2.packet.PacketSyncTextBlocks.ofAll();
        for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
            com.reclizer.csgobox.forge_26_2.packet.Networking.sendToPlayer(packet, player);
        }
    }

    private void resolveOpenedBoxesStat(final FMLCommonSetupEvent event) {
        OPENED_BOXES_STAT = Stats.CUSTOM.get(OpenedBoxTrigger.STAT_ID);
        if (OPENED_BOXES_STAT == null) {
            throw new IllegalStateException(
                    "Custom stat " + OpenedBoxTrigger.STAT_ID + " not registered — CUSTOM_STAT registry missing entry");
        }
        LOGGER.info("Resolved custom stat {} -> {}", OpenedBoxTrigger.STAT_ID, OPENED_BOXES_STAT);
    }

    private void resolveTerminalBuysStat(final FMLCommonSetupEvent event) {
        TERMINAL_BUYS_STAT = Stats.CUSTOM.get(TERMINAL_BUYS_STAT_ID);
        if (TERMINAL_BUYS_STAT == null) {
            throw new IllegalStateException(
                    "Custom stat " + TERMINAL_BUYS_STAT_ID + " not registered — CUSTOM_STAT registry missing entry");
        }
        LOGGER.info("Resolved custom stat {} -> {}", TERMINAL_BUYS_STAT_ID, TERMINAL_BUYS_STAT);
    }

    public static boolean debug() {
        return false;
    }

    // ===== Box items are a compile-time constant (v2.0.1 registry hotfix) =====
    // Up to 2.0.1 every config/csbox/<name>.json was turned into its own item
    // (csgobox:<name>) during RegisterEvent. The item registry is synced over
    // the network and frozen before login, so as soon as the client and server
    // config folders differed (or a `requires` mod was installed on one side
    // only) the registries diverged and joins died with Forge's misleading
    // "Failed to synchronize registry data from server / mod versions do not
    // match" screen.
    //
    // Item registration therefore no longer reads the config folder: the mod
    // ships a fixed item set (see ModItems#fixedBoxItem) and a box's identity
    // lives in the csgobox:box_id data component plus the server-synced
    // BoxRegistry. Consequences (all intended):
    //   * client and server registries are identical whenever the mod version
    //     matches — this failure class cannot come back;
    //   * config/csbox/ may be edited, added to or hot-reloaded freely without
    //     restarting and without syncing folders between players;
    //   * custom boxes are handed out with /csbox give (generic csgo_box /
    //     terminal item + box_id component) instead of a dedicated registry id.
    //
    // The legacy terminal.json migration that used to run here still happens in
    // box/BoxJsonLoader (loadAll / reloadPreserving), which creates
    // config/csbox/ too.

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Scope rules and scoped prices match against this save / server.
        ServerIdentity.bind(WorldIdentity.of(event.getServer()));
        BoxJsonLoader.clearCache();
        if (CONFIG.loadDefaultBoxes()) {
            BoxJsonLoader.loadAll();
        }
        com.reclizer.csgobox.forge_26_2.terminal.TerminalSessionManager.bindServer(event.getServer());
        // RP-09: bind the persisted box stats to this world (load; also clears
        // any previous world's in-memory state — singleplayer re-entry safe).
        com.reclizer.csgobox.forge_26_2.stats.StatsStateStore.bind(event.getServer());
        LOGGER.info("CS2 Box server started with {} box definitions", BoxRegistry.size());
        LOGGER.info("CS2 Box save/server identity keys: {} (configs offered to players are tagged '{}')",
                ServerIdentity.keys(), ServerIdentity.canonicalKey());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        ServerIdentity.unbind();
        com.reclizer.csgobox.forge_26_2.terminal.TerminalSessionManager.saveNow();
        // RP-09: final stats flush + drop the bound world server.
        com.reclizer.csgobox.forge_26_2.stats.StatsStateStore.unbind();
        com.reclizer.csgobox.forge_26_2.terminal.TerminalSessionManager.unbindServer();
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

    @Mod.EventBusSubscriber(modid = MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.BOTH)
    public static class ClientModEvents {

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            LOGGER.info("CS2 Box client setup complete");
                        event.enqueueWork(() ->
                    net.minecraft.client.gui.screens.MenuScreens.register(
                            ModMenus.ARMORY_RECYCLER.get(),
                            com.reclizer.csgobox.forge_26_2.gui.ArmoryRecyclerScreen::new));
        }

        /**
         * Register {@link com.reclizer.csgobox.forge_26_2.gui.pip.Icon3DRenderer}
         * for {@link com.reclizer.csgobox.forge_26_2.gui.pip.Icon3DRenderState};
         * without it the PIP renderer map has no entry and 3D rotation draws
         * nothing.
         */
        @SubscribeEvent
        public static void onRegisterPictureInPictureRenderers(RegisterPictureInPictureRendererEvent event) {
            // 26.2 dropped the BufferSource parameter (the parent class is
            // annotation-only now and owns the BufferSource itself), so we
            // register a no-arg instance.
            event.register(
                    new com.reclizer.csgobox.forge_26_2.gui.pip.Icon3DRenderer());
            // Entity previews (spawn eggs / armor / summon cards / same-id
            // entities) use their own PIP renderer so the drag feel matches
            // the item icon renderer exactly (vanilla GuiEntityRenderer
            // applies no flip and would spin the other way).
            event.register(
                    new com.reclizer.csgobox.forge_26_2.gui.pip.EntityIcon3DRenderer());
        }
    }
}
