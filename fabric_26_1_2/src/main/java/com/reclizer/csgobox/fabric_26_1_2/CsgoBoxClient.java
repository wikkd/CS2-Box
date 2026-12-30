package com.reclizer.csgobox.fabric_26_1_2;

import com.reclizer.csgobox.fabric_26_1_2.gui.BoxScreenOpener;
import com.reclizer.csgobox.fabric_26_1_2.villager.ModVillagers;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;

import com.reclizer.csgobox.fabric_26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.fabric_26_1_2.event.ClickEvent;
import com.reclizer.csgobox.fabric_26_1_2.event.ScreenBlurBoost;
import com.reclizer.csgobox.fabric_26_1_2.gui.ArmoryRecyclerScreen;
import com.reclizer.csgobox.fabric_26_1_2.gui.WeaponCrateScreen;
import com.reclizer.csgobox.fabric_26_1_2.menu.ModMenus;
import com.reclizer.csgobox.fabric_26_1_2.net.FabricPayloadContext;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxBulkResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxOpenResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketStorageState;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxItems;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncTextBlocks;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalBuyResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalState;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncConfigFiles;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.MenuScreens;

/**
 * Fabric client entry point: client packet receivers, menu screen binding and
 * the client event wiring. (No TACZ FP inspect handler here — TaCZ:
 * Refabricated has no 26.1.2 line, same degradation as the NeoForge module.)
 */
public final class CsgoBoxClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        CsgoBox.LOGGER.info("CS2 Box client setup complete");
        registerPictureInPictureRenderers();
        // The client's only box load. The eager loads in the main and client
        // entrypoints are gone on 26.x: item data components bind only after
        // fabric's startClient hook (both entrypoints run inside
        // Minecraft.<init>), so an ItemStack built there throws "Components
        // not bound yet". CLIENT_STARTED itself still races the bind on
        // 26.1.2 (2026-12-05 boot: one machine lost every item of the pass
        // to the unbound NPE, an earlier boot parsed clean), so the load
        // waits for the bind instead: poll from the first client tick with
        // a canary ItemStack — "Components not bound yet" re-probes next
        // tick and the first clean probe fires exactly one loadAll. By tick
        // time the first resource load is also done: '#tag' entries can
        // expand and other mods' items resolve. Error-carrying parses are
        // never cache-reused (BoxJsonLoader), so this parse is always fresh.
        ClientTickEvents.END_CLIENT_TICK.register(client -> pollClientBoxLoad());

        // Map the recycler {@code MenuType} to its screen.
        MenuScreens.register(ModMenus.ARMORY_RECYCLER.get(), ArmoryRecyclerScreen::new);
        MenuScreens.register(ModMenus.WEAPON_CRATE.get(), WeaponCrateScreen::new);

        registerClientReceivers();
        registerClientEvents();
    }

    /**
     * Register the 3D preview PIP renderers via fabric-rendering-v1 (the
     * Fabric counterpart of NeoForge's RegisterPictureInPictureRenderersEvent).
     * Without them the PIP renderer map has no entry and 3D rotation draws
     * nothing. 26.1.2's PIP renderer constructor takes a BufferSource; 26.2
     * dropped it for a Supplier-based signature.
     */
    private static void registerPictureInPictureRenderers() {
        net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(
                ctx -> new com.reclizer.csgobox.fabric_26_1_2.gui.pip.Icon3DRenderer(ctx.bufferSource()));
        // Entity previews (spawn eggs / armor / summon cards / same-id
        // entities) use their own PIP renderer so the drag feel matches
        // the item icon renderer exactly (vanilla GuiEntityRenderer
        // applies no flip and would spin the other way).
        net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(
                ctx -> new com.reclizer.csgobox.fabric_26_1_2.gui.pip.EntityIcon3DRenderer(ctx.bufferSource()));
    }

    private static void registerClientReceivers() {
        ClientPlayNetworking.registerGlobalReceiver(PacketBoxOpenResult.TYPE,
                (payload, ctx) -> PacketBoxOpenResult.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketBoxBulkResult.TYPE,
                (payload, ctx) -> PacketBoxBulkResult.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketSyncBoxItems.TYPE,
                (payload, ctx) -> PacketSyncBoxItems.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketTerminalBuyResult.TYPE,
                (payload, ctx) -> PacketTerminalBuyResult.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketTerminalState.TYPE,
                (payload, ctx) -> PacketTerminalState.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketSyncBoxDefinitions.TYPE,
                (payload, ctx) -> PacketSyncBoxDefinitions.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketSyncTextBlocks.TYPE,
                (payload, ctx) -> PacketSyncTextBlocks.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketSyncConfigFiles.TYPE,
                (payload, ctx) -> PacketSyncConfigFiles.handle(payload, new FabricPayloadContext(ctx)));
        ClientPlayNetworking.registerGlobalReceiver(PacketStorageState.TYPE,
                (payload, ctx) -> PacketStorageState.handle(payload, new FabricPayloadContext(ctx)));
    }

    private static void registerClientEvents() {
        ClickEvent.register();
        ScreenBlurBoost.register();
        // Right-clicking an arms-dealer villager opens the terminal-style
        // negotiation screen; sneak-right-click returns PASS so the vanilla
        // trade list stays reachable. FAIL cancels further client processing
        // without sending a vanilla interact packet — the screen itself
        // sends PacketTerminalOpen carrying the villager entity id.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
            if (player.isShiftKeyDown()) {
                return InteractionResult.PASS;
            }
            if (!(entity instanceof Villager villager) || !ModVillagers.isArmsDealer(villager)) {
                return InteractionResult.PASS;
            }
            BoxScreenOpener.openVillagerTerminal(villager);
            return InteractionResult.FAIL;
        });
    }

    /** -1 = not started probing; 0..200 = ticks since the first probe;
     *  -2 = done (loaded or gave up). */
    private static int boxLoadPoll = -1;

    /** Per-tick probe for the 26.x item-component bind (see the
     *  registration comment above): a canary ItemStack throws "Components
     *  not bound yet" until vanilla binds the item components, and the
     *  first clean construction fires exactly one {@code loadAll()}. */
    private static void pollClientBoxLoad() {
        if (boxLoadPoll == -2) {
            return;
        }
        try {
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE);
        } catch (Throwable notBoundYet) {
            if (boxLoadPoll < 0) {
                boxLoadPoll = 0;
            } else if (++boxLoadPoll > 200) {
                boxLoadPoll = -2;
                CsgoBox.LOGGER.warn("Item components never bound within 10s of ticking; skipping the client box load");
            }
            return;
        }
        boxLoadPoll = -2;
        CsgoBox.LOGGER.info("Item components bound; loading boxes on the client");
        BoxJsonLoader.loadAll();
    }
}
