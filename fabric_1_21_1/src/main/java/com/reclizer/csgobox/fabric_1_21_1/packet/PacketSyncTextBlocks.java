package com.reclizer.csgobox.fabric_1_21_1.packet;

import com.reclizer.csgobox.box.text.TextBlocksCore;
import com.reclizer.csgobox.box.text.TextStyle;
import com.reclizer.csgobox.box.text.TextBlocksRegistry;
import com.reclizer.csgobox.box.text.TextLine;
import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import com.reclizer.csgobox.fabric_1_21_1.net.FabricPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Server -> client broadcast of the examine-text namespace
 * ({@code config/csbox/text/*.json}): the compiled CS2-style description
 * blocks shown below the inspect screen's 3D model. Sent on player join,
 * after {@code /csbox reload} and after file hot reloads, so the client
 * {@link TextBlocksRegistry} stays authoritative even on dedicated-server
 * clients, which never load the config folder themselves.
 */
public record PacketSyncTextBlocks(List<TextBlocksCore.Compiled> blocks) implements CustomPacketPayload {

    public static final Type<PacketSyncTextBlocks> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "sync_text_blocks"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PacketSyncTextBlocks> STREAM_CODEC =
            StreamCodec.of(PacketSyncTextBlocks::write, PacketSyncTextBlocks::read);

    public static PacketSyncTextBlocks ofAll() {
        return new PacketSyncTextBlocks(List.copyOf(TextBlocksRegistry.get().blocks()));
    }

    /** One block above this is pathological and is skipped on sync. */
    private static final int MAX_BLOCK_BYTES = 64 * 1024;

    /** Total encoded budget, kept under the 1 MiB clientbound custom-payload
     *  limit (breaching it disconnects the client). */
    private static final int TOTAL_SYNC_BUDGET = 256 * 1024;

    /** Decode-side caps mirroring the config-side limits: a crafted count
     *  must never drive a huge preallocation before validation. */
    private static final int MAX_SYNC_BLOCKS = 1000;
    private static final int MAX_LINES_PER_BLOCK = 64;
    private static final int MAX_LIST_ENTRIES = 256;
    private static final int MAX_TEXT_LENGTH = 512;

    private static void write(RegistryFriendlyByteBuf buf, PacketSyncTextBlocks packet) {
        RegistryFriendlyByteBuf scratch = new RegistryFriendlyByteBuf(
                io.netty.buffer.Unpooled.buffer(), buf.registryAccess());
        int total = 0;
        int sent = 0;
        for (TextBlocksCore.Compiled block : packet.blocks) {
            int start = scratch.writerIndex();
            writeBlock(scratch, block);
            int size = scratch.writerIndex() - start;
            if (size > MAX_BLOCK_BYTES) {
                CsgoBox.LOGGER.error("[csbox-sync] text block {} is {} bytes, above the {} byte cap - NOT synced",
                        sent, size, MAX_BLOCK_BYTES);
                scratch.writerIndex(start);
                continue;
            }
            if (total + size > TOTAL_SYNC_BUDGET) {
                CsgoBox.LOGGER.error(
                        "[csbox-sync] text blocks too large for one sync packet: sent {} of {} ({} KiB budget)",
                        sent, packet.blocks.size(), TOTAL_SYNC_BUDGET / 1024);
                scratch.writerIndex(start);
                break;
            }
            total += size;
            sent++;
        }
        buf.writeVarInt(sent);
        buf.writeBytes(scratch);
    }

    private static void writeBlock(RegistryFriendlyByteBuf buf, TextBlocksCore.Compiled block) {
        writeStringList(buf, block.when().items());
        writeStringList(buf, block.when().boxes());
        List<Integer> grades = block.when().grades();
        buf.writeVarInt(grades.size());
        for (Integer grade : grades) {
            buf.writeVarInt(grade);
        }
        List<TextLine> lines = block.lines();
        buf.writeVarInt(lines.size());
        for (TextLine line : lines) {
            buf.writeUtf(line.text(), MAX_TEXT_LENGTH);
            buf.writeInt(line.style().argb());
            int flags = (line.style().bold() ? 1 : 0) | (line.style().italic() ? 2 : 0);
            buf.writeByte(flags);
            buf.writeFloat(line.style().scale());
        }
    }

    private static void writeStringList(RegistryFriendlyByteBuf buf, List<String> values) {
        buf.writeVarInt(values.size());
        for (String value : values) {
            buf.writeUtf(value, 128);
        }
    }

    private static PacketSyncTextBlocks read(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_SYNC_BLOCKS) {
            throw new DecoderException("Invalid synced text-block count: " + count);
        }
        List<TextBlocksCore.Compiled> blocks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            blocks.add(readBlock(buf));
        }
        return new PacketSyncTextBlocks(List.copyOf(blocks));
    }

    private static TextBlocksCore.Compiled readBlock(RegistryFriendlyByteBuf buf) {
        TextMatcherProbe probe = new TextMatcherProbe();
        probe.items = readStringList(buf);
        probe.boxes = readStringList(buf);
        int gradeCount = buf.readVarInt();
        if (gradeCount < 0 || gradeCount > MAX_LIST_ENTRIES) {
            throw new DecoderException("Invalid synced matcher grade count: " + gradeCount);
        }
        List<Integer> grades = new ArrayList<>(gradeCount);
        for (int i = 0; i < gradeCount; i++) {
            grades.add(buf.readVarInt());
        }
        probe.grades = grades;
        int lineCount = buf.readVarInt();
        if (lineCount < 0 || lineCount > MAX_LINES_PER_BLOCK) {
            throw new DecoderException("Invalid synced text-line count: " + lineCount);
        }
        List<TextLine> lines = new ArrayList<>(lineCount);
        for (int i = 0; i < lineCount; i++) {
            String text = buf.readUtf(MAX_TEXT_LENGTH);
            int argb = buf.readInt();
            int flags = buf.readByte();
            float scale = buf.readFloat();
            lines.add(new TextLine(text, new TextStyle(argb,
                    (flags & 1) != 0, (flags & 2) != 0, scale)));
        }
        return new TextBlocksCore.Compiled(probe.build(), List.copyOf(lines));
    }

    /** Read-side matcher holder (the wire order must match writeBlock). */
    private static final class TextMatcherProbe {
        List<String> items = List.of();
        List<String> boxes = List.of();
        List<Integer> grades = List.of();

        TextMatcherProbe() {
        }

        com.reclizer.csgobox.box.text.TextMatcher build() {
            return new com.reclizer.csgobox.box.text.TextMatcher(this.items, this.boxes, this.grades);
        }
    }

    private static List<String> readStringList(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_LIST_ENTRIES) {
            throw new DecoderException("Invalid synced matcher list count: " + count);
        }
        List<String> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(buf.readUtf(128));
        }
        return values;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(final PacketSyncTextBlocks message, final FabricPayloadContext context) {
        context.enqueueWork(() -> {
            TextBlocksRegistry.set(new TextBlocksCore.Merged(Map.of(), message.blocks()));
        });
    }
}
