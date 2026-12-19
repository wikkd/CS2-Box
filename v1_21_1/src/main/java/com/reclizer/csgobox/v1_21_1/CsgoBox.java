package com.reclizer.csgobox.v1_21_1;

import com.mojang.logging.LogUtils;
import com.reclizer.csgobox.box.BoxFileWatcher;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.v1_21_1.box.BoxJsonLoader;
import com.reclizer.csgobox.v1_21_1.box.BoxRegistry;
import com.reclizer.csgobox.mcshared.box.WorldIdentity;
import com.reclizer.csgobox.v1_21_1.config.ClothConfigHook;
import com.reclizer.csgobox.v1_21_1.config.CsboxConfig;
import com.reclizer.csgobox.v1_21_1.item.ItemCsgoBox;
import com.reclizer.csgobox.v1_21_1.item.ItemTerminal;
import com.reclizer.csgobox.v1_21_1.item.ModItems;
import com.reclizer.csgobox.v1_21_1.menu.ModMenus;
import com.reclizer.csgobox.v1_21_1.advancement.OpenedBoxTrigger;
import com.reclizer.csgobox.v1_21_1.advancement.ModLoadedTrigger;
import com.reclizer.csgobox.v1_21_1.advancement.TerminalBrokeTrigger;
import com.reclizer.csgobox.v1_21_1.advancement.TerminalDealTrigger;
import com.reclizer.csgobox.v1_21_1.block.ModBlocks;
import com.reclizer.csgobox.v1_21_1.villager.ModVillagers;
import com.reclizer.csgobox.v1_21_1.packet.PacketBoxBulkResult;
import com.reclizer.csgobox.v1_21_1.packet.PacketBoxOpenResult;
import com.reclizer.csgobox.v1_21_1.packet.PacketCsgoBulkProgress;
import com.reclizer.csgobox.v1_21_1.packet.PacketCsgoProgress;
import com.reclizer.csgobox.v1_21_1.packet.PacketRequestBoxItems;
import com.reclizer.csgobox.v1_21_1.packet.PacketStorageState;
import com.reclizer.csgobox.v1_21_1.packet.PacketStorageView;
import com.reclizer.csgobox.v1_21_1.packet.PacketSyncBoxItems;
import com.reclizer.csgobox.v1_21_1.packet.PacketTerminalBuy;
import com.reclizer.csgobox.v1_21_1.packet.PacketTerminalBuyResult;
import com.reclizer.csgobox.v1_21_1.packet.PacketTerminalClose;
import com.reclizer.csgobox.v1_21_1.packet.PacketTerminalOpen;
import com.reclizer.csgobox.v1_21_1.packet.PacketTerminalReject;
import com.reclizer.csgobox.v1_21_1.packet.PacketTerminalState;
import com.reclizer.csgobox.v1_21_1.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.v1_21_1.packet.PacketSyncTextBlocks;
import com.reclizer.csgobox.v1_21_1.packet.PacketSyncTextBlocks;
import com.reclizer.csgobox.v1_21_1.packet.PacketSyncConfigFiles;
import com.reclizer.csgobox.v1_21_1.sounds.ModSounds;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Set;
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

    /** Whether a mod with the given id is loaded (v2.0.1: box JSON missing-mod
     *  detection). NeoForge 1.21.1 uses {@code ModList.get().isLoaded}. */
    public static boolean isModLoaded(String modId) {
        if (modId == null || modId.isBlank()) {
            return false;
        }
        return net.neoforged.fml.ModList.get().isLoaded(modId);
    }

    /** v2.0.1 permission gate for the {@code permission} box config field.
     *  Defaults to allow-all; a modpack wires a permission backend at startup. */
    public static java.util.function.BiPredicate<net.minecraft.server.level.ServerPlayer, String> PERMISSION_GATE =
            (player, node) -> true;

    public static final CsboxConfig CONFIG;
    public static final ModConfigSpec CONFIG_SPEC;
    public static Stat<ResourceLocation> OPENED_BOXES_STAT;
    public static final ResourceLocation TERMINAL_BUYS_STAT_ID =
            ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "terminal_buys");
    public static Stat<ResourceLocation> TERMINAL_BUYS_STAT;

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
        var pair = new ModConfigSpec.Builder()
                .configure(CsboxConfig::new);
        CONFIG = pair.getLeft();
        CONFIG_SPEC = pair.getRight();
    }

    public CsgoBox(IEventBus modEventBus) {
        ModLoadingContext.get().getActiveContainer().registerConfig(ModConfig.Type.COMMON, CONFIG_SPEC, "csgobox.toml");

        // Cloth Config GUI (optional client mod). The registration lives in
        // ClothConfigHook: even a dist-guarded lambda compiles into THIS class
        // as a synthetic method whose signature mentions Screen, and the game
        // event bus below reflects over every declared method — on a dedicated
        // server that resolves the client-only Screen class and crashes
        // (issue #2). The hook class is only loaded on clients.
        ClothConfigHook.registerIfClientWithCloth();

        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::registerPayloads);
        modEventBus.addListener(this::resolveOpenedBoxesStat);
        modEventBus.addListener(this::resolveTerminalBuysStat);
        modEventBus.addListener((ModConfigEvent.Reloading event) -> {
            if (event.getConfig().getSpec() == CONFIG_SPEC) {
                LOGGER.info("CS2 Box config reloaded");
            }
        });
        modEventBus.addListener((RegisterEvent event) -> {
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
        com.reclizer.csgobox.v1_21_1.crafting.ModRecipes.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModMenus.register(modEventBus);
        ModVillagers.register(modEventBus);

        NeoForge.EVENT_BUS.register(this);
    }

    private void registerPayloads(final RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(MODID);
        registrar.playToServer(PacketCsgoProgress.TYPE, PacketCsgoProgress.STREAM_CODEC, PacketCsgoProgress::handleServer);
        registrar.playToServer(PacketCsgoBulkProgress.TYPE, PacketCsgoBulkProgress.STREAM_CODEC, PacketCsgoBulkProgress::handleServer);
        registrar.playToClient(PacketBoxOpenResult.TYPE, PacketBoxOpenResult.STREAM_CODEC, PacketBoxOpenResult::handle);
        registrar.playToClient(PacketBoxBulkResult.TYPE, PacketBoxBulkResult.STREAM_CODEC, PacketBoxBulkResult::handle);
        registrar.playToServer(PacketRequestBoxItems.TYPE, PacketRequestBoxItems.STREAM_CODEC, PacketRequestBoxItems::handle);
        registrar.playToClient(PacketSyncBoxItems.TYPE, PacketSyncBoxItems.STREAM_CODEC, PacketSyncBoxItems::handle);
        registrar.playToServer(PacketTerminalBuy.TYPE, PacketTerminalBuy.STREAM_CODEC, PacketTerminalBuy::handleServer);
        registrar.playToClient(PacketTerminalBuyResult.TYPE, PacketTerminalBuyResult.STREAM_CODEC, PacketTerminalBuyResult::handle);
        registrar.playToServer(PacketTerminalOpen.TYPE, PacketTerminalOpen.STREAM_CODEC, PacketTerminalOpen::handleServer);
        registrar.playToClient(PacketTerminalState.TYPE, PacketTerminalState.STREAM_CODEC, PacketTerminalState::handle);
        registrar.playToServer(PacketTerminalReject.TYPE, PacketTerminalReject.STREAM_CODEC, PacketTerminalReject::handleServer);
        registrar.playToServer(PacketTerminalClose.TYPE, PacketTerminalClose.STREAM_CODEC, PacketTerminalClose::handleServer);
        registrar.playToServer(PacketStorageView.TYPE, PacketStorageView.STREAM_CODEC, PacketStorageView::handleServer);
        registrar.playToClient(PacketStorageState.TYPE, PacketStorageState.STREAM_CODEC, PacketStorageState::handle);
        registrar.playToClient(PacketSyncBoxDefinitions.TYPE, PacketSyncBoxDefinitions.STREAM_CODEC, PacketSyncBoxDefinitions::handle);
        registrar.playToClient(PacketSyncTextBlocks.TYPE, PacketSyncTextBlocks.STREAM_CODEC, PacketSyncTextBlocks::handle);
        registrar.playToClient(PacketSyncConfigFiles.TYPE, PacketSyncConfigFiles.STREAM_CODEC, PacketSyncConfigFiles::handle);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            // Load box definitions early (registry phase is done, all items —
            // including TACZ guns — are registered). This populates BoxRegistry
            // before the creative tab is first built, so dynamic boxes always
            // appear there even before a server/world has started. onServerStarting
            // re-runs loadAll() per world, which is idempotent (re-register).
            BoxJsonLoader.loadAll();
            if (CONFIG.enableHotReload()) {
                startBoxWatcher();
            }
            // Optional: register the The One Probe providers through TOP's IMC
            // entry point. The call itself must be guarded: merely loading
            // CsgoBoxTopPlugin for the call pulls in the TOP provider classes
            // during class verification, so without this guard an uninstalled
            // TOP throws NoClassDefFoundError (see 2.0.1 crash reports).
            if (isModLoaded("theoneprobe")) {
                com.reclizer.csgobox.v1_21_1.top.CsgoBoxTopPlugin.registerIfLoaded();
            }
            // Create deployer integration. The listener class imports Create
            // types, so it must never be registered (or class-loaded) without
            // Create present — the guard decides before the class loads.
            if (isModLoaded("create")) {
                com.reclizer.csgobox.v1_21_1.create.DeployerBoxOpenRecipeSearch.register();
            }
        });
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
                    var server = ServerLifecycleHooks.getCurrentServer();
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
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        PacketSyncBoxDefinitions packet = PacketSyncBoxDefinitions.ofAll();
        for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    /** Broadcasts the examine-text registry ({@code config/csbox/text/}) to
     *  all players so the inspect screen's description block follows server
     *  state after reloads. No-op on the client or without a server. */
    public static void broadcastTextBlocks() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        PacketSyncTextBlocks packet = PacketSyncTextBlocks.ofAll();
        for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, packet);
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
    // only) the registries diverged and joins died with NeoForge's misleading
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
    // The two side effects the old scanner performed are already covered by
    // BoxJsonLoader.loadAll()/reloadPreserving(): it creates config/csbox/ when
    // missing and runs BoxDefaults.upgradeLegacyTerminalConfig(...).

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Scope rules and scoped prices match against this save / server.
        ServerIdentity.bind(WorldIdentity.of(event.getServer()));
        BoxJsonLoader.clearCache();
        if (CONFIG.loadDefaultBoxes()) {
            BoxJsonLoader.loadAll();
        }
        com.reclizer.csgobox.v1_21_1.terminal.TerminalSessionManager.bindServer(event.getServer());
        LOGGER.info("CS2 Box server started with {} box definitions", BoxRegistry.size());
        LOGGER.info("CS2 Box save/server identity keys: {} (configs offered to players are tagged '{}')",
                ServerIdentity.keys(), ServerIdentity.canonicalKey());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        ServerIdentity.unbind();
        com.reclizer.csgobox.v1_21_1.terminal.TerminalSessionManager.saveNow();
        com.reclizer.csgobox.v1_21_1.terminal.TerminalSessionManager.unbindServer();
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

    @EventBusSubscriber(modid = MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            LOGGER.info("CS2 Box client setup complete");
                    }

        /**
         * Dynamic box items have no model file, so vanilla bakes them to the
         * missing model. 1.21.1 has no per-stack ITEM_MODEL component (a 26.x
         * API), so remap csgobox items stuck with the missing model to the
         * baked csgo_box model; terminal-type items (ItemTerminal) go to the
         * terminal model instead so every terminal config file renders as a
         * terminal. Static items keep their real model.
         *
         * <p>The fixed compile-time items (ammo/attachment/gun/normal_crate,
         * tacz_terminal) have no {@code models/item/<id>.json} either — 26.x
         * resolves them via {@code items/<id>.json} pointing back at the shared
         * model, an API 1.21.1 lacks. Their failed bake is not always detectable
         * through the particle-icon heuristic (issue surfaced 2026-11-12: the
         * TACZ terminal rendered invisible in GUIs), so they are remapped
         * explicitly by item identity.</p>
         */
        @SubscribeEvent
        public static void onModelBaking(ModelEvent.ModifyBakingResult event) {
            Map<ModelResourceLocation, BakedModel> models = event.getModels();
            ModelResourceLocation base = new ModelResourceLocation(
                    ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "csgo_box"), "inventory");
            ModelResourceLocation terminalLoc = new ModelResourceLocation(
                    ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "terminal"), "inventory");
            BakedModel baseModel = models.get(base);
            BakedModel terminalModel = models.get(terminalLoc);
            if (baseModel == null) {
                return;
            }
            ResourceLocation missingSprite = MissingTextureAtlasSprite.getLocation();
            for (ResourceLocation itemId : BuiltInRegistries.ITEM.keySet()) {
                if (!CsgoBox.MODID.equals(itemId.getNamespace())) {
                    continue;
                }
                ModelResourceLocation loc = new ModelResourceLocation(itemId, "inventory");
                BakedModel current = models.get(loc);
                Item item = BuiltInRegistries.ITEM.get(itemId);
                boolean isTerminalItem = item instanceof ItemTerminal;
                // Fixed items without a 1.21.1 model file: always remap (they
                // share the generic model by design, mirroring 26.x items/).
                boolean fixedWithoutModel = FIXED_ITEMS_WITHOUT_MODEL.contains(itemId.getPath());
                // Swap missing-model dynamic boxes to the csgo_box model
                // (terminals to the terminal model); items with a real model
                // are left untouched.
                boolean needsRemap = current == null
                        || fixedWithoutModel
                        || current.getParticleIcon().contents().name().equals(missingSprite);
                if (needsRemap) {
                    BakedModel replacement = isTerminalItem && terminalModel != null
                            ? terminalModel : baseModel;
                    models.put(loc, replacement);
                }
            }
        }

        /** Compile-time items that ship without their own 1.21.1 model file and
         *  render through the shared csgo_box/terminal models (26.x resolves
         *  them via {@code assets/csgobox/items/<id>.json}; 1.21.1 has no such
         *  indirection, so the remap below substitutes for it). */
        private static final Set<String> FIXED_ITEMS_WITHOUT_MODEL = Set.of(
                "ammo_crate", "attachment_crate", "gun_crate", "normal_crate",
                "tacz_terminal");

        /**
         * Map the recycler {@code MenuType} to its screen. Fired by
         * {@code MenuScreens.init()} on the mod bus at client start.
         */
        @SubscribeEvent
        public static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
            event.register(com.reclizer.csgobox.v1_21_1.menu.ModMenus.ARMORY_RECYCLER.get(),
                    com.reclizer.csgobox.v1_21_1.gui.ArmoryRecyclerScreen::new);
            event.register(com.reclizer.csgobox.v1_21_1.menu.ModMenus.WEAPON_CRATE.get(),
                    com.reclizer.csgobox.v1_21_1.gui.WeaponCrateScreen::new);
        }
    }
}
