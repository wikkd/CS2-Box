package com.reclizer.csgobox.fabric_26_1_2;

import com.reclizer.csgobox.fabric_26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.fabric_26_1_2.event.ClickEvent;
import com.reclizer.csgobox.fabric_26_1_2.event.ScreenBlurBoost;
import com.reclizer.csgobox.fabric_26_1_2.gui.ArmoryRecyclerScreen;
import com.reclizer.csgobox.fabric_26_1_2.menu.ModMenus;
import com.reclizer.csgobox.fabric_26_1_2.net.FabricPayloadContext;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxBulkResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxOpenResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxItems;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalBuyResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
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
        // Load once more now that EVERY mod's main init has run (Fabric runs
        // all client entrypoints after all main entrypoints): other mods'
        // items are registered by now, so id validation sees them.
        BoxJsonLoader.loadAll();
        // '#tag' entries cannot expand yet — item tags are only bound during
        // the client's first resource load, well after every entrypoint.
        // CLIENT_STARTED fires once that load (and the tag bind) is done;
        // rescanning there lets tag entries finally expand. Error-carrying
        // parses are never cache-reused (BoxJsonLoader), so this rescan
        // re-parses instead of serving the early tag-less result.
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> BoxJsonLoader.loadAll());

        // Map the recycler {@code MenuType} to its screen.
        MenuScreens.register(ModMenus.ARMORY_RECYCLER.get(), ArmoryRecyclerScreen::new);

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
    }

    private static void registerClientEvents() {
        ClickEvent.register();
        ScreenBlurBoost.register();
    }
}
