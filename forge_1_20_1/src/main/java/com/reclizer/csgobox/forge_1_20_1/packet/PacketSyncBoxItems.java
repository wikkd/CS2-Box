package com.reclizer.csgobox.forge_1_20_1.packet;

import com.reclizer.csgobox.forge_1_20_1.CsgoBox;
import com.reclizer.csgobox.mcshared.packet.PacketValidation;
import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Supplier;

public class PacketSyncBoxItems {

    /** Preview cap (shared with the PacketRequestBoxItems truncation guard). */
    public static final int MAX_ITEMS = 256;
    /** Per-tier weight wire cap: must cover custom tiers (up to
    * BoxGrades.MAX_GRADES); the client never indexes this list. */
    private static final int MAX_WEIGHTS = com.reclizer.csgobox.box.BoxGrades.MAX_GRADES;
    private static final int MAX_PENDING_RESPONSES = 8;

    private final long requestId;
    private final Optional<ResourceLocation> boxId;
    private final List<ItemStack> items;
    private final List<Integer> grades;
    private final List<Integer> weights;
    private final ItemStack keyItem;
    /** v2.0.2: opens left until the configured pity (保底) force, -1 = no pity. */
    private final int pityRemaining;
    /** v2.1.1: every accepted key id (primary first, any-of extras). */
    private final List<ItemStack> acceptedKeys;

    public PacketSyncBoxItems(long requestId, Optional<ResourceLocation> boxId,
                              List<ItemStack> items, List<Integer> grades,
                              List<Integer> weights, ItemStack keyItem,
                              int pityRemaining, List<ItemStack> acceptedKeys) {
        this.requestId = requestId;
        this.boxId = boxId == null ? Optional.empty() : boxId;
        this.items = items == null ? List.of() : List.copyOf(PacketValidation.copyStacks(items));
        this.grades = grades == null ? List.of() : List.copyOf(PacketValidation.copyClampedInts(grades, 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES, 1));
        this.weights = weights == null ? List.of() : List.copyOf(PacketValidation.copyNonNegativeInts(weights));
        this.keyItem = keyItem == null ? ItemStack.EMPTY : keyItem.copy();
        this.pityRemaining = Math.max(-1, pityRemaining);
        this.acceptedKeys = acceptedKeys == null ? List.of() : List.copyOf(PacketValidation.copyStacks(acceptedKeys));
        PacketValidation.requireSameSize("items", this.items, "grades", this.grades);
        PacketValidation.requireMaxSize("items", this.items, MAX_ITEMS);
        PacketValidation.requireMaxSize("weights", this.weights, MAX_WEIGHTS);
        PacketValidation.requireMaxSize("acceptedKeys", this.acceptedKeys,
                com.reclizer.csgobox.forge_1_20_1.box.BoxDefinition.MAX_KEYS + 1);
    }

    public PacketSyncBoxItems(FriendlyByteBuf buf) {
        this.requestId = buf.readLong();
        this.boxId = buf.readBoolean()
                ? Optional.of(new ResourceLocation(buf.readUtf()))
                : Optional.empty();

        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ITEMS) {
            throw new DecoderException("Invalid synced item count: " + size);
        }
        List<ItemStack> itms = new ArrayList<>(size);
        List<Integer> grds = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            CompoundTag tag = buf.readNbt();
            itms.add(tag == null ? ItemStack.EMPTY : ItemStack.of(tag));
            grds.add(Mth.clamp(buf.readVarInt(), 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES));
        }
        this.items = List.copyOf(itms);
        this.grades = List.copyOf(grds);

        int weightLen = buf.readVarInt();
        if (weightLen < 0 || weightLen > MAX_WEIGHTS) {
            throw new DecoderException("Invalid weight count: " + weightLen);
        }
        List<Integer> w = new ArrayList<>(weightLen);
        for (int i = 0; i < weightLen; i++) {
            w.add(Math.max(0, buf.readVarInt()));
        }
        this.weights = List.copyOf(w);

        CompoundTag kiTag = buf.readNbt();
        this.keyItem = kiTag == null ? ItemStack.EMPTY : ItemStack.of(kiTag);
        // v2.0.2: opens left until the configured pity (保底) force, -1 = no
        // pity configured (drives the screen's pity hint line).
        this.pityRemaining = Math.max(-1, buf.readVarInt());

        int keyLen = buf.readVarInt();
        if (keyLen < 0 || keyLen > com.reclizer.csgobox.forge_1_20_1.box.BoxDefinition.MAX_KEYS + 1) {
            throw new DecoderException("Invalid accepted key count: " + keyLen);
        }
        List<ItemStack> keys = new ArrayList<>(keyLen);
        for (int i = 0; i < keyLen; i++) {
            CompoundTag kTag = buf.readNbt();
            keys.add(kTag == null ? ItemStack.EMPTY : ItemStack.of(kTag));
        }
        this.acceptedKeys = List.copyOf(keys);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeLong(requestId);
        buf.writeBoolean(boxId.isPresent());
        boxId.ifPresent(id -> buf.writeUtf(id.toString()));

        buf.writeVarInt(items.size());
        for (int i = 0; i < items.size(); i++) {
            buf.writeNbt(items.get(i).save(new CompoundTag()));
            buf.writeVarInt(grades.get(i));
        }

        buf.writeVarInt(weights.size());
        for (int weight : weights) {
            buf.writeVarInt(weight);
        }

        buf.writeNbt(keyItem.save(new CompoundTag()));
        buf.writeVarInt(Math.max(-1, pityRemaining));

        // v2.1.1: every accepted key id (primary first, any-of extras) so the
        // client gate/counts match the server's tryConsumeKeys semantics.
        buf.writeVarInt(acceptedKeys.size());
        for (ItemStack key : acceptedKeys) {
            buf.writeNbt(key.save(new CompoundTag()));
        }
    }

    public long getRequestId() { return requestId; }
    public Optional<ResourceLocation> getBoxId() { return boxId; }
    public List<ItemStack> getItems() { return items; }
    public List<Integer> getGrades() { return grades; }

    private static final Queue<BoxData> sPendingResponses = new ArrayDeque<>();

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            PacketValidation.trimQueue(sPendingResponses, MAX_PENDING_RESPONSES);
            sPendingResponses.add(new BoxData(requestId, boxId, items, grades, weights, keyItem, pityRemaining, acceptedKeys));
        });
        ctx.get().setPacketHandled(true);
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
