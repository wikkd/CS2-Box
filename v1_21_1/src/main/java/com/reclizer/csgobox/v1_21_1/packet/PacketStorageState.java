package com.reclizer.csgobox.v1_21_1.packet;

import com.reclizer.csgobox.v1_21_1.CsgoBox;
import com.reclizer.csgobox.v1_21_1.menu.WeaponCrateMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> client authoritative snapshot of the storage page: current query,
 * page index, page count, total stored count, and the 54 display cells
 * (count-1 representative stacks + real stored counts). Sent when the page
 * opens, after every mutation and after every view change; the screen draws
 * this snapshot so counts far above vanilla's 99 slot sync limit stay exact.
 */
public record PacketStorageState(int containerId, String query, int page, int pageCount, int totalStored,
                                 List<ItemStack> stacks, List<Integer> counts) implements CustomPacketPayload {

    private static final int GRID_SIZE = WeaponCrateMenu.GRID_SIZE;
    private static final int MAX_QUERY = 64;

    public PacketStorageState {
        String q = query == null ? "" : query;
        query = q.length() > MAX_QUERY ? q.substring(0, MAX_QUERY) : q;
        page = Math.max(0, page);
        pageCount = Math.max(1, pageCount);
        totalStored = Math.max(0, totalStored);
        stacks = stacks == null ? List.of() : List.copyOf(stacks);
        counts = counts == null ? List.of() : List.copyOf(counts);
    }

    public static final Type<PacketStorageState> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "storage_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PacketStorageState> STREAM_CODEC =
            StreamCodec.of(PacketStorageState::write, PacketStorageState::read);

    /** Builds the state of the menu's current view (server side only). */
    public static PacketStorageState of(WeaponCrateMenu menu) {
        List<ItemStack> s = new ArrayList<>(GRID_SIZE);
        List<Integer> c = new ArrayList<>(GRID_SIZE);
        for (int cell = 0; cell < GRID_SIZE; cell++) {
            ItemStack stack = menu.storedStack(cell);
            int count = menu.storedCount(cell);
            if (!stack.isEmpty() && count > 0) {
                ItemStack copy = stack.copy();
                copy.setCount(1);
                s.add(copy);
                c.add(count);
            } else {
                s.add(ItemStack.EMPTY);
                c.add(0);
            }
        }
        return new PacketStorageState(menu.containerId, menu.viewQuery(), menu.viewPage(),
                menu.pageCount(), menu.totalStored(), s, c);
    }

    private static void write(RegistryFriendlyByteBuf buf, PacketStorageState packet) {
        buf.writeVarInt(packet.containerId());
        buf.writeUtf(packet.query(), MAX_QUERY);
        buf.writeVarInt(packet.page());
        buf.writeVarInt(packet.pageCount());
        buf.writeVarInt(packet.totalStored());
        buf.writeVarInt(packet.stacks().size());
        for (int i = 0; i < packet.stacks().size(); i++) {
            ItemStack stack = packet.stacks().get(i);
            if (stack.isEmpty()) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, ItemStack.EMPTY);
            } else {
                ItemStack copy = stack.copy();
                copy.setCount(1);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, copy);
            }
            buf.writeVarInt(i < packet.counts().size() ? packet.counts().get(i) : 0);
        }
    }

    private static PacketStorageState read(RegistryFriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        String query = buf.readUtf(MAX_QUERY);
        int page = buf.readVarInt();
        int pageCount = buf.readVarInt();
        int totalStored = buf.readVarInt();
        int n = buf.readVarInt();
        if (n < 0 || n > GRID_SIZE) {
            throw new IllegalArgumentException("Invalid storage page size: " + n);
        }
        List<ItemStack> s = new ArrayList<>(n);
        List<Integer> c = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ItemStack stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            s.add(stack == null ? ItemStack.EMPTY : stack);
            c.add(buf.readVarInt());
        }
        return new PacketStorageState(containerId, query, page, pageCount, totalStored, s, c);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(final PacketStorageState message, final IPayloadContext context) {
        context.enqueueWork(() -> com.reclizer.csgobox.v1_21_1.gui.WeaponCrateScreen.applyState(message));
    }
}
