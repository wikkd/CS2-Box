package com.reclizer.csgobox.fabric_1_21_1.packet;

import com.reclizer.csgobox.box.NetworkLimits;
import com.reclizer.csgobox.mcshared.packet.PacketValidation;
import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import com.reclizer.csgobox.fabric_1_21_1.net.FabricPayloadContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Queue;

/**
 * Server-to-client box preview data response.
 */
public record PacketSyncBoxItems(
        long requestId,
        Optional<ResourceLocation> boxId,
        List<ItemStack> items,
        List<Integer> grades,
        List<Integer> weights,
        ItemStack keyItem,
        int pityRemaining,
        List<ItemStack> acceptedKeys
) implements CustomPacketPayload {

    public static final int MAX_ITEMS = NetworkLimits.MAX_ITEMS;
    /** Per-tier weight wire cap: must cover custom tiers (up to
    * BoxGrades.MAX_GRADES); the client never indexes this list. */
    private static final int MAX_WEIGHTS = com.reclizer.csgobox.box.BoxGrades.MAX_GRADES;
    private static final int MAX_PENDING_RESPONSES = 8;

    public static final Type<PacketSyncBoxItems> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "sync_box_items"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PacketSyncBoxItems> STREAM_CODEC = StreamCodec.of(
            PacketSyncBoxItems::write,
            PacketSyncBoxItems::read
    );

    public PacketSyncBoxItems {
        boxId = boxId == null ? Optional.empty() : boxId;
        if (items == null) {
            items = List.of();
        }
        if (grades == null) {
            grades = List.of();
        }
        if (weights == null) {
            weights = List.of();
        }
        keyItem = keyItem == null ? ItemStack.EMPTY : keyItem.copy();
        if (acceptedKeys == null) {
            acceptedKeys = List.of();
        }

        PacketValidation.requireMaxSize("acceptedKeys", acceptedKeys,
                com.reclizer.csgobox.fabric_1_21_1.box.BoxDefinition.MAX_KEYS + 1);
        acceptedKeys = PacketValidation.copyStacks(acceptedKeys);

        PacketValidation.requireSameSize("items", items, "grades", grades);
        PacketValidation.requireMaxSize("items", items, MAX_ITEMS);
        PacketValidation.requireMaxSize("weights", weights, MAX_WEIGHTS);
        items = PacketValidation.copyStacks(items);
        grades = PacketValidation.copyClampedInts(grades, 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES, 1);
        weights = PacketValidation.copyNonNegativeInts(weights);
    }

    private static void write(RegistryFriendlyByteBuf buf, PacketSyncBoxItems packet) {
        buf.writeLong(packet.requestId);
        buf.writeBoolean(packet.boxId.isPresent());
        packet.boxId.ifPresent(id -> ResourceLocation.STREAM_CODEC.encode(buf, id));

        buf.writeVarInt(packet.items.size());
        for (int i = 0; i < packet.items.size(); i++) {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, packet.items.get(i));
            buf.writeVarInt(packet.grades.get(i));
        }

        buf.writeVarInt(packet.weights.size());
        for (int weight : packet.weights) {
            buf.writeVarInt(weight);
        }

        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, packet.keyItem);
        // v2.0.2: opens left until the configured pity (保底) force, -1 = no
        // pity configured (drives the screen's pity hint line).
        buf.writeVarInt(Math.max(-1, packet.pityRemaining));

        // v2.1.1: every accepted key id (primary first, any-of extras) so the
        // client gate/counts match the server's tryConsumeKeys semantics.
        buf.writeVarInt(packet.acceptedKeys.size());
        for (ItemStack key : packet.acceptedKeys) {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, key);
        }
    }

    private static PacketSyncBoxItems read(RegistryFriendlyByteBuf buf) {
        long requestId = buf.readLong();
        Optional<ResourceLocation> boxId = buf.readBoolean()
                ? Optional.of(ResourceLocation.STREAM_CODEC.decode(buf))
                : Optional.empty();

        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ITEMS) {
            throw new DecoderException("Invalid synced item count: " + size);
        }
        List<ItemStack> items = new ArrayList<>(size);
        List<Integer> grades = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            items.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
            grades.add(Mth.clamp(buf.readVarInt(), 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES));
        }

        int weightLen = buf.readVarInt();
        if (weightLen < 0 || weightLen > MAX_WEIGHTS) {
            throw new DecoderException("Invalid weight count: " + weightLen);
        }
        List<Integer> weights = new ArrayList<>(weightLen);
        for (int i = 0; i < weightLen; i++) {
            weights.add(Math.max(0, buf.readVarInt()));
        }

        ItemStack keyItem = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        int pityRemaining = Math.max(-1, buf.readVarInt());

        int keyLen = buf.readVarInt();
        if (keyLen < 0 || keyLen > com.reclizer.csgobox.fabric_1_21_1.box.BoxDefinition.MAX_KEYS + 1) {
            throw new DecoderException("Invalid accepted key count: " + keyLen);
        }
        List<ItemStack> acceptedKeys = new ArrayList<>(keyLen);
        for (int i = 0; i < keyLen; i++) {
            acceptedKeys.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        }
        return new PacketSyncBoxItems(requestId, boxId, items, grades, weights, keyItem, pityRemaining, acceptedKeys);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static final Queue<BoxData> sPendingResponses = new ArrayDeque<>();

    public static void handle(final PacketSyncBoxItems message, final FabricPayloadContext context) {
        context.enqueueWork(() -> {
            PacketValidation.trimQueue(sPendingResponses, MAX_PENDING_RESPONSES);
            sPendingResponses.add(new BoxData(
                    message.requestId,
                    message.boxId,
                    message.items,
                    message.grades,
                    message.weights,
                    message.keyItem,
                    message.pityRemaining,
                    message.acceptedKeys
            ));
        });
    }

    public static BoxData consumeMatching(long requestId, Optional<ResourceLocation> expectedBoxId) {
        Optional<ResourceLocation> normalizedBoxId = expectedBoxId == null ? Optional.empty() : expectedBoxId;
        Iterator<BoxData> iterator = sPendingResponses.iterator();
        while (iterator.hasNext()) {
            BoxData data = iterator.next();
            if (data.requestId() == requestId && data.boxId().equals(normalizedBoxId)) {
                iterator.remove();
                return data;
            }
        }
        return null;
    }

    public record BoxData(
            long requestId,
            Optional<ResourceLocation> boxId,
            List<ItemStack> items,
            List<Integer> grades,
            List<Integer> weights,
            ItemStack keyItem,
            int pityRemaining,
            List<ItemStack> acceptedKeys
    ) {}
}
