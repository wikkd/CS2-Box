package com.reclizer.csgobox.forge_1_20_1.packet;

import com.reclizer.csgobox.forge_1_20_1.menu.WeaponCrateMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client -> server view state of the storage page: the search query and page
 * index the player is looking at, so the server-side menu maps a clicked grid
 * cell to the right stored entry and replies with the matching page.
 */
public class PacketStorageView {

    private static final int MAX_QUERY = 64;

    private final String query;
    private final int page;

    public PacketStorageView(String query, int page) {
        String q = query == null ? "" : query;
        this.query = q.length() > MAX_QUERY ? q.substring(0, MAX_QUERY) : q;
        this.page = Math.max(0, page);
    }

    public PacketStorageView(FriendlyByteBuf buf) {
        this.query = buf.readUtf(MAX_QUERY);
        this.page = buf.readVarInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(query, MAX_QUERY);
        buf.writeVarInt(page);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sp = ctx.get().getSender();
            if (sp != null && sp.containerMenu instanceof WeaponCrateMenu menu) {
                menu.applyRemoteView(query, page);
                menu.syncTo(sp);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
