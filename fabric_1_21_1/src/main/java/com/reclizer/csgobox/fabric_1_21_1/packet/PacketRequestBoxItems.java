package com.reclizer.csgobox.fabric_1_21_1.packet;

import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import com.reclizer.csgobox.fabric_1_21_1.item.ItemCsgoBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import com.reclizer.csgobox.fabric_1_21_1.net.FabricPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Client-to-server request for the server's current box preview data.
 */
public record PacketRequestBoxItems(long requestId) implements CustomPacketPayload {

    public static final Type<PacketRequestBoxItems> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "request_box_items"));

    public static final StreamCodec<FriendlyByteBuf, PacketRequestBoxItems> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> buf.writeLong(packet.requestId),
            buf -> new PacketRequestBoxItems(buf.readLong())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(final PacketRequestBoxItems message, final FabricPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            var box = player.getMainHandItem();
            if (!(box.getItem() instanceof ItemCsgoBox)) return;

            var itemList = ItemCsgoBox.getItemGroup(box);
            int[] rawWeights = ItemCsgoBox.getRandom(box);
            List<Integer> weights = new ArrayList<>(rawWeights.length);
            for (int w : rawWeights) weights.add(w);

            List<ItemStack> items = new ArrayList<>();
            List<Integer> grades = new ArrayList<>();
            for (var entry : itemList.entrySet()) {
                if (entry.getKey().isEmpty()) {
                    continue;
                }
                // Bound the preview payload; past this the packet constructor
                // would throw and the whole preview would fail. Truncate instead
                // so oversized boxes still show a (partial) preview.
                if (items.size() >= PacketSyncBoxItems.MAX_ITEMS) {
                    CsgoBox.LOGGER.warn("[csbox-preview] box {} contents exceed {} items; preview truncated",
                            ItemCsgoBox.getBoxId(box), PacketSyncBoxItems.MAX_ITEMS);
                    break;
                }
                items.add(entry.getKey().copy());
                grades.add(entry.getValue());
            }

            // Resolve every accepted key id (primary first, any-of extras);
            // the client gates/counts over the whole list, the primary stack
            // keeps driving the screen's key label. Unknown ids resolve to AIR
            // in the defaulted item registry and are skipped.
            ItemStack keyStack = ItemStack.EMPTY;
            List<ItemStack> acceptedKeyStacks = new ArrayList<>();
            for (String acceptedKeyId : ItemCsgoBox.getAcceptedKeys(box)) {
                ResourceLocation keyRl = ResourceLocation.tryParse(acceptedKeyId);
                if (keyRl == null) {
                    continue;
                }
                Item keyItem = BuiltInRegistries.ITEM.get(keyRl);
                if (keyItem == null || keyItem == net.minecraft.world.item.Items.AIR) {
                    continue;
                }
                acceptedKeyStacks.add(new ItemStack(keyItem));
            }
            if (!acceptedKeyStacks.isEmpty()) {
                keyStack = acceptedKeyStacks.get(0);
            }

            // v2.0.2: pity (保底) hint - how many more opens until the policy
            // forces the target grade; -1 when the box configures no pity.
            int pityRemaining = -1;
            var def = com.reclizer.csgobox.fabric_1_21_1.box.BoxRegistry.get(
                    ItemCsgoBox.getBoxId(box));
            if (def != null) {
                var policy = def.pity().orElse(null);
                if (policy != null && policy.every() > 0) {
                    pityRemaining = Math.max(0, policy.every()
                            - com.reclizer.csgobox.logic.PityTracker.missStreak(
                            player.getStringUUID(), ItemCsgoBox.getBoxId(box).toString()));
                }
            }

            if (player instanceof ServerPlayer sp) {
                ServerPlayNetworking.send(sp, new PacketSyncBoxItems(
                        message.requestId(),
                        Optional.ofNullable(ItemCsgoBox.getBoxId(box)),
                        items,
                        grades,
                        weights,
                        keyStack,
                        pityRemaining,
                        acceptedKeyStacks
                ));
            }
        });
    }
}
