package com.reclizer.csgobox.forge_1_20_1.packet;

import com.reclizer.csgobox.forge_1_20_1.menu.WeaponCrateMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server -> client authoritative snapshot of the storage page: current query,
 * page index, page count, total stored count, and the 54 display cells
 * (count-1 representative stacks + real stored counts). Sent when the page
 * opens, after every mutation and after every view change; the screen draws
 * this snapshot so counts far above vanilla's 99 slot sync limit stay exact.
 */
public class PacketStorageState {

    private static final int GRID_SIZE = WeaponCrateMenu.GRID_SIZE;
    private static final int MAX_QUERY = 64;

    private final int containerId;
    private final String query;
    private final int page;
    private final int pageCount;
    private final int totalStored;
    private final List<ItemStack> stacks;
    private final List<Integer> counts;

    public PacketStorageState(int containerId, String query, int page, int pageCount, int totalStored,
                              List<ItemStack> stacks, List<Integer> counts) {
        this.containerId = containerId;
        String q = query == null ? "" : query;
        this.query = q.length() > MAX_QUERY ? q.substring(0, MAX_QUERY) : q;
        this.page = Math.max(0, page);
        this.pageCount = Math.max(1, pageCount);
        this.totalStored = Math.max(0, totalStored);
        this.stacks = stacks == null ? List.of() : List.copyOf(stacks);
        this.counts = counts == null ? List.of() : List.copyOf(counts);
    }

    public PacketStorageState(FriendlyByteBuf buf) {
        this.containerId = buf.readVarInt();
        this.query = buf.readUtf(MAX_QUERY);
        this.page = buf.readVarInt();
        this.pageCount = buf.readVarInt();
        this.totalStored = buf.readVarInt();
        int n = buf.readVarInt();
        if (n < 0 || n > GRID_SIZE) {
            throw new IllegalArgumentException("Invalid storage page size: " + n);
        }
        List<ItemStack> s = new ArrayList<>(n);
        List<Integer> c = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ItemStack stack = buf.readItem();
            s.add(stack == null ? ItemStack.EMPTY : stack);
            c.add(buf.readVarInt());
        }
        this.stacks = s;
        this.counts = c;
    }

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

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeUtf(query, MAX_QUERY);
        buf.writeVarInt(page);
        buf.writeVarInt(pageCount);
        buf.writeVarInt(totalStored);
        buf.writeVarInt(stacks.size());
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (stack.isEmpty()) {
                buf.writeItem(ItemStack.EMPTY);
            } else {
                ItemStack copy = stack.copy();
                copy.setCount(1);
                buf.writeItem(copy);
            }
            buf.writeVarInt(i < counts.size() ? counts.get(i) : 0);
        }
    }

    public int containerId() {
        return containerId;
    }

    public String query() {
        return query;
    }

    public int page() {
        return page;
    }

    public int pageCount() {
        return pageCount;
    }

    public int totalStored() {
        return totalStored;
    }

    public List<ItemStack> stacks() {
        return stacks;
    }

    public List<Integer> counts() {
        return counts;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    com.reclizer.csgobox.forge_1_20_1.gui.WeaponCrateScreen.applyState(this));
        });
        ctx.get().setPacketHandled(true);
    }
}
