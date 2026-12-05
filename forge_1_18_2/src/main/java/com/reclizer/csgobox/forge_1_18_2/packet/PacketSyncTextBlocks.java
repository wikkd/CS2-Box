package com.reclizer.csgobox.forge_1_18_2.packet;

import com.reclizer.csgobox.box.text.TextBlocksCore;
import com.reclizer.csgobox.box.text.TextBlocksRegistry;
import com.reclizer.csgobox.box.text.TextLine;
import com.reclizer.csgobox.box.text.TextMatcher;
import com.reclizer.csgobox.box.text.TextStyle;
import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Server -> client broadcast of the examine-text namespace
 * ({@code config/csbox/text/*.json}): the compiled CS2-style description
 * blocks shown below the inspect screen's 3D model. Sent on player join,
 * after {@code /csbox reload} and after file hot reloads, so the client
 * {@link TextBlocksRegistry} stays authoritative even on dedicated-server
 * clients, which never load the config folder themselves.
 */
public class PacketSyncTextBlocks {

    private static final int MAX_BLOCKS = 1000;
    private static final int MAX_LINES_PER_BLOCK = 64;
    private static final int MAX_LIST_ENTRIES = 256;
    private static final int MAX_TEXT_LENGTH = 512;
    /** Total encoded budget, kept under the vanilla server -> client packet
     *  limit (breaching it disconnects the client). */
    private static final int TOTAL_SYNC_BUDGET = 256 * 1024;
    private static final int MAX_BLOCK_BYTES = 64 * 1024;

    private final List<TextBlocksCore.Compiled> blocks;

    public PacketSyncTextBlocks(List<TextBlocksCore.Compiled> blocks) {
        this.blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }

    public PacketSyncTextBlocks(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_BLOCKS) {
            throw new DecoderException("Invalid synced text-block count: " + count);
        }
        List<TextBlocksCore.Compiled> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(readBlock(buf));
        }
        this.blocks = List.copyOf(list);
    }

    public static PacketSyncTextBlocks ofAll() {
        return new PacketSyncTextBlocks(List.copyOf(TextBlocksRegistry.get().blocks()));
    }

    public void encode(FriendlyByteBuf buf) {
        FriendlyByteBuf scratch = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        int total = 0;
        int sent = 0;
        for (TextBlocksCore.Compiled block : blocks) {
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
                        sent, blocks.size(), TOTAL_SYNC_BUDGET / 1024);
                scratch.writerIndex(start);
                break;
            }
            total += size;
            sent++;
        }
        buf.writeVarInt(sent);
        buf.writeBytes(scratch);
    }

    private static void writeBlock(FriendlyByteBuf buf, TextBlocksCore.Compiled block) {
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

    private static void writeStringList(FriendlyByteBuf buf, List<String> values) {
        buf.writeVarInt(values.size());
        for (String value : values) {
            buf.writeUtf(value, 128);
        }
    }

    private static TextBlocksCore.Compiled readBlock(FriendlyByteBuf buf) {
        List<String> items = readStringList(buf);
        List<String> boxes = readStringList(buf);
        int gradeCount = buf.readVarInt();
        if (gradeCount < 0 || gradeCount > MAX_LIST_ENTRIES) {
            throw new DecoderException("Invalid synced matcher grade count: " + gradeCount);
        }
        List<Integer> grades = new ArrayList<>(gradeCount);
        for (int i = 0; i < gradeCount; i++) {
            grades.add(buf.readVarInt());
        }
        TextMatcher when = new TextMatcher(items, boxes, grades);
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
        return new TextBlocksCore.Compiled(when, List.copyOf(lines));
    }

    private static List<String> readStringList(FriendlyByteBuf buf) {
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

    /** Wire accessors mirroring the NeoForge record accessors. */
    public List<TextBlocksCore.Compiled> blocks() {
        return blocks;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            TextBlocksRegistry.set(new TextBlocksCore.Merged(Map.of(), blocks));
        });
        ctx.get().setPacketHandled(true);
    }
}
