package com.reclizer.csgobox.fabric_26_1_2.net;

import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxBulkResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxOpenResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketCsgoBulkProgress;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketCsgoProgress;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketRequestBoxItems;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxItems;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncTextBlocks;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalBuy;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalBuyResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalClose;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalOpen;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalReject;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketTerminalState;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketStorageState;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketStorageView;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncConfigFiles;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/**
 * Payload + receiver registration (Fabric edition of the NeoForge
 * {@code RegisterPayloadHandlersEvent} wiring).
 *
 * <p>Both directions' codecs register in common init (Fabric requires the S2C
 * codec on the client and the C2S codec on the server; registering both on
 * both sides is the documented pattern). Server-side receivers live here;
 * client-side receivers are registered from {@code CsgoBoxClient} so the
 * client-only networking classes never load on a dedicated server.</p>
 */
public final class Networking {

    private Networking() {
    }

    public static void register() {
        // ---- codec registration (both directions, both sides) ----
        PayloadTypeRegistry.serverboundPlay().register(PacketCsgoProgress.TYPE, PacketCsgoProgress.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketCsgoBulkProgress.TYPE, PacketCsgoBulkProgress.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketRequestBoxItems.TYPE, PacketRequestBoxItems.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketTerminalBuy.TYPE, PacketTerminalBuy.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketTerminalOpen.TYPE, PacketTerminalOpen.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketTerminalReject.TYPE, PacketTerminalReject.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketTerminalClose.TYPE, PacketTerminalClose.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PacketStorageView.TYPE, PacketStorageView.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketStorageState.TYPE, PacketStorageState.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketBoxOpenResult.TYPE, PacketBoxOpenResult.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketBoxBulkResult.TYPE, PacketBoxBulkResult.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketSyncBoxItems.TYPE, PacketSyncBoxItems.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketTerminalBuyResult.TYPE, PacketTerminalBuyResult.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketTerminalState.TYPE, PacketTerminalState.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketSyncBoxDefinitions.TYPE, PacketSyncBoxDefinitions.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketSyncTextBlocks.TYPE, PacketSyncTextBlocks.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PacketSyncConfigFiles.TYPE, PacketSyncConfigFiles.STREAM_CODEC);

        // ---- server-side receivers ----
        ServerPlayNetworking.registerGlobalReceiver(PacketCsgoProgress.TYPE,
                (payload, ctx) -> PacketCsgoProgress.handleServer(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketCsgoBulkProgress.TYPE,
                (payload, ctx) -> PacketCsgoBulkProgress.handleServer(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketRequestBoxItems.TYPE,
                (payload, ctx) -> PacketRequestBoxItems.handle(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketTerminalBuy.TYPE,
                (payload, ctx) -> PacketTerminalBuy.handleServer(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketTerminalOpen.TYPE,
                (payload, ctx) -> PacketTerminalOpen.handleServer(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketTerminalReject.TYPE,
                (payload, ctx) -> PacketTerminalReject.handleServer(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketTerminalClose.TYPE,
                (payload, ctx) -> PacketTerminalClose.handleServer(payload, new FabricPayloadContext(ctx)));
        ServerPlayNetworking.registerGlobalReceiver(PacketStorageView.TYPE,
                (payload, ctx) -> PacketStorageView.handleServer(payload, new FabricPayloadContext(ctx)));
    }
}
