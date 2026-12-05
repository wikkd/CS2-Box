package com.reclizer.csgobox.forge_26_1_2.packet;

import com.reclizer.csgobox.box.RemoteConfigStore;
import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import com.reclizer.csgobox.forge_26_1_2.box.BoxJsonLoader;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraftforge.event.network.CustomPayloadEvent;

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

public record PacketSyncConfigFiles(int streamId, String serverKey, int kind, String fileName,
                                    int index, int count, String text) implements CustomPacketPayload {

    public static final Type<PacketSyncConfigFiles> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "sync_config_files"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PacketSyncConfigFiles> STREAM_CODEC =
            StreamCodec.of(PacketSyncConfigFiles::write, PacketSyncConfigFiles::read);

    private static void write(RegistryFriendlyByteBuf buf, PacketSyncConfigFiles packet) {
        buf.writeVarInt(packet.streamId());
        buf.writeUtf(packet.serverKey(), RemoteConfigStore.MAX_NAME_LENGTH);
        buf.writeVarInt(packet.kind());
        buf.writeUtf(packet.fileName(), RemoteConfigStore.MAX_NAME_LENGTH);
        buf.writeVarInt(packet.index());
        buf.writeVarInt(packet.count());
        buf.writeUtf(packet.text(), RemoteConfigStore.CHUNK_CHARS);
    }

    private static PacketSyncConfigFiles read(RegistryFriendlyByteBuf buf) {
        return new PacketSyncConfigFiles(buf.readVarInt(),
                buf.readUtf(RemoteConfigStore.MAX_NAME_LENGTH), buf.readVarInt(),
                buf.readUtf(RemoteConfigStore.MAX_NAME_LENGTH), buf.readVarInt(), buf.readVarInt(),
                buf.readUtf(RemoteConfigStore.CHUNK_CHARS));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-side reassembly of the current stream; a new stream id restarts it. */
    private static final RemoteConfigStore.Receiver RECEIVER = new RemoteConfigStore.Receiver(CsgoBox.LOGGER);

    public static void handle(final PacketSyncConfigFiles message, final CustomPayloadEvent.Context context) {
        context.enqueueWork(() -> land(message));
    }

    /** Client side: once the whole stream is in, store it behind the file
     *  watcher's back and tell the player — only if anything was written. */
    private static void land(PacketSyncConfigFiles message) {
        RemoteConfigStore.Pull pull = RECEIVER.accept(message.streamId(), message.serverKey(), message.kind(),
                message.fileName(), message.index(), message.count(), message.text());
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
