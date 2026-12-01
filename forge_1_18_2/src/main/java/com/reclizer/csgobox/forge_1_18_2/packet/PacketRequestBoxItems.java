package com.reclizer.csgobox.forge_1_18_2.packet;

import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public class PacketRequestBoxItems {

    private final long requestId;

    public PacketRequestBoxItems(long requestId) {
        this.requestId = requestId;
    }

    public PacketRequestBoxItems(FriendlyByteBuf buf) {
        this.requestId = buf.readLong();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeLong(requestId);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> handleServer(this, ctx.get()));
        ctx.get().setPacketHandled(true);
    }

    public static void handleServer(final PacketRequestBoxItems message, final NetworkEvent.Context context) {
        var player = context.getSender();
        if (player == null) {
            return;
        }
        var box = player.getMainHandItem();
        if (!(box.getItem() instanceof ItemCsgoBox)) return;

        var itemList = ItemCsgoBox.getItemGroup(box);
        int[] rawWeights = ItemCsgoBox.getRandom(box);
        List<Integer> weights = new ArrayList<>(rawWeights.length);
        for (int w : rawWeights) weights.add(w);

        List<ItemStack> items = new ArrayList<>();
        List<Integer> grades = new ArrayList<>();
        for (var entry : itemList.entrySet()) {
            // Bound the preview payload; past this the packet constructor
            // would throw and the whole preview would fail. Truncate instead
            // so oversized boxes still show a (partial) preview.
            if (items.size() >= PacketSyncBoxItems.MAX_ITEMS) {
                CsgoBox.LOGGER.warn("[csbox-preview] box {} contents exceed {} items; preview truncated",
                        ItemCsgoBox.getBoxId(box), PacketSyncBoxItems.MAX_ITEMS);
                break;
            }
            if (!entry.getKey().isEmpty()) {
                items.add(entry.getKey().copy());
                grades.add(entry.getValue());
            }
        }

        // Resolve every accepted key id (primary first, any-of extras);
        // the client gates/counts over the whole list, the primary stack
        // keeps driving the screen's key label. Unknown ids come back as AIR
        // from the Forge registry default and are skipped.
        ItemStack keyStack = ItemStack.EMPTY;
        List<ItemStack> acceptedKeyStacks = new ArrayList<>();
        for (String acceptedKeyId : ItemCsgoBox.getAcceptedKeys(box)) {
            ResourceLocation keyRl = ResourceLocation.tryParse(acceptedKeyId);
            if (keyRl == null) {
                continue;
            }
            Item keyItem = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(keyRl);
            if (keyItem == null || keyItem == net.minecraft.world.item.Items.AIR) {
                continue;
            }
            acceptedKeyStacks.add(new ItemStack(keyItem));
        }
        if (!acceptedKeyStacks.isEmpty()) {
            keyStack = acceptedKeyStacks.get(0);
        }

        // v2.0.2: pity (保底) hint — how many more opens until the policy
        // forces the target grade; -1 when the box configures no pity.
        int pityRemaining = -1;
        var def = com.reclizer.csgobox.forge_1_18_2.box.BoxRegistry.get(
                ItemCsgoBox.getBoxId(box));
        if (def != null) {
            var policy = def.pity().orElse(null);
            if (policy != null && policy.every() > 0) {
                pityRemaining = Math.max(0, policy.every()
                        - com.reclizer.csgobox.logic.PityTracker.missStreak(
                        player.getStringUUID(), ItemCsgoBox.getBoxId(box).toString()));
            }
        }

        Networking.sendToPlayer(new PacketSyncBoxItems(
                message.requestId,
                Optional.ofNullable(ItemCsgoBox.getBoxId(box)),
                items,
                grades,
                weights,
                keyStack,
                pityRemaining,
                acceptedKeyStacks
        ), (net.minecraft.server.level.ServerPlayer) player);
    }
}
