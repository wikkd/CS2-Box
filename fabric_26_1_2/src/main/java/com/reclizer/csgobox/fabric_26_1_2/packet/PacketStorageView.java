package com.reclizer.csgobox.fabric_26_1_2.packet;

import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.menu.WeaponCrateMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import com.reclizer.csgobox.fabric_26_1_2.net.FabricPayloadContext;

/**
 * Client -> server view state of the storage page: the search query and page
 * index the player is looking at, so the server-side menu maps a clicked grid
 * cell to the right stored entry and replies with the matching page.
 */
public record PacketStorageView(String query, int page) implements CustomPacketPayload {

    private static final int MAX_QUERY = 64;

    public static final Type<PacketStorageView> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "storage_view"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PacketStorageView> STREAM_CODEC =
            StreamCodec.of(PacketStorageView::write, PacketStorageView::read);

    public PacketStorageView {
        String q = query == null ? "" : query;
        query = q.length() > MAX_QUERY ? q.substring(0, MAX_QUERY) : q;
        page = Math.max(0, page);
    }

    private static void write(RegistryFriendlyByteBuf buf, PacketStorageView packet) {
        buf.writeUtf(packet.query(), MAX_QUERY);
        buf.writeVarInt(packet.page());
    }

    private static PacketStorageView read(RegistryFriendlyByteBuf buf) {
        return new PacketStorageView(buf.readUtf(MAX_QUERY), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(final PacketStorageView message, final FabricPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer sp
                    && sp.containerMenu instanceof WeaponCrateMenu menu) {
                menu.applyRemoteView(message.query(), message.page());
                menu.syncTo(sp);
            }
        });
    }
}
