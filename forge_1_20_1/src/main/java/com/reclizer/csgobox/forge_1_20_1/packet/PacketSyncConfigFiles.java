package com.reclizer.csgobox.forge_1_20_1.packet;

import com.reclizer.csgobox.box.RemoteConfigStore;
import com.reclizer.csgobox.forge_1_20_1.CsgoBox;
import com.reclizer.csgobox.forge_1_20_1.box.BoxJsonLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -> client: this server's box and price config files, streamed in
 * chunks when a player joins, so the client keeps a copy tagged with the
 * server's scope ({@link RemoteConfigStore} — what is written, what is never
 * touched). Dedicated servers only: on an integrated server the client's
 * files are the server's files. One packet is one chunk of one file; the
 * client reassembles the stream and lands it in one go when the
 * {@link RemoteConfigStore#KIND_END} packet arrives.
 *
 * @param streamId   identifies the stream; a new one restarts the receiver
 * @param serverKey  identity key the server's configs are scoped to
 * @param kind       {@code RemoteConfigStore.KIND_BOX / KIND_PRICES / KIND_END}
 * @param fileName   a box file name ({@code weapon_supply_box.json}); empty otherwise
 * @param index      chunk index within the file, from 0
 * @param count      chunks in the file
 * @param text       the chunk (at most {@link RemoteConfigStore#CHUNK_CHARS} characters)
 */

public class PacketSyncConfigFiles {

    private final int streamId;
    private final String serverKey;
    private final int kind;
    private final String fileName;
    private final int index;
    private final int count;
    private final String text;

    public PacketSyncConfigFiles(int streamId, String serverKey, int kind, String fileName,
                                 int index, int count, String text) {
        this.streamId = streamId;
        this.serverKey = serverKey;
        this.kind = kind;
        this.fileName = fileName;
        this.index = index;
        this.count = count;
        this.text = text;
    }

    public PacketSyncConfigFiles(FriendlyByteBuf buf) {
        this.streamId = buf.readVarInt();
        this.serverKey = buf.readUtf(RemoteConfigStore.MAX_NAME_LENGTH);
        this.kind = buf.readVarInt();
        this.fileName = buf.readUtf(RemoteConfigStore.MAX_NAME_LENGTH);
        this.index = buf.readVarInt();
        this.count = buf.readVarInt();
        this.text = buf.readUtf(RemoteConfigStore.CHUNK_CHARS);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(streamId);
        buf.writeUtf(serverKey, RemoteConfigStore.MAX_NAME_LENGTH);
        buf.writeVarInt(kind);
        buf.writeUtf(fileName, RemoteConfigStore.MAX_NAME_LENGTH);
        buf.writeVarInt(index);
        buf.writeVarInt(count);
        buf.writeUtf(text, RemoteConfigStore.CHUNK_CHARS);
    }

    /** Client-side reassembly of the current stream; a new stream id restarts it. */
    private static final RemoteConfigStore.Receiver RECEIVER = new RemoteConfigStore.Receiver(CsgoBox.LOGGER);

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> land(this));
        ctx.get().setPacketHandled(true);
    }

    /** Client side: once the whole stream is in, store it behind the file
     *  watcher's back and tell the player — only if anything was written. */
    private static void land(PacketSyncConfigFiles message) {
        RemoteConfigStore.Pull pull = RECEIVER.accept(message.streamId, message.serverKey, message.kind,
                message.fileName, message.index, message.count, message.text);
        if (pull == null) {
            return;
        }
        CsgoBox.runWithWatcherSuppressed(() -> {
            RemoteConfigStore.Result result = RemoteConfigStore.apply(BoxJsonLoader.boxesDir(),
                    pull.serverKey(), pull.boxes(), pull.prices());
            CsgoBox.LOGGER.info("[csbox-sync] config files from '{}': stored {} box file(s) and {} price(s),"
                            + " left {} local box file(s) and {} local price(s) alone",
                    pull.serverKey(), result.boxes(), result.prices(), result.boxesSkipped(), result.pricesSkipped());
            if (result.wroteAnything()) {
                ClientChat.stored(pull.serverKey(), result.boxes(), result.prices());
            }
        });
    }

    /** The summary line for the player, in a class of its own: a dedicated
     *  server loads this packet class to send it, and must not be made to
     *  link a client-only class — only the client ever runs this one. */
    private static final class ClientChat {
        static void stored(String serverKey, int boxes, int prices) {
            var player = net.minecraft.client.Minecraft.getInstance().player;
            if (player != null) {
                player.sendSystemMessage(Component.translatable("csgobox.config_sync.stored",
                        serverKey, boxes, prices));
            }
        }
    }
}
