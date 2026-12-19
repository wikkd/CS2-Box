package com.reclizer.csgobox.fabric_26_1_2.menu;

import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.fabric_26_1_2.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketStorageState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The inventory storage component's container menu: 54 display cells (6x9)
 * plus the player inventory. Paged, searchable window over the block entity's
 * entries; the page is pushed server-to-client via {@code PacketStorageState}.
 *
 * <p>26.x: {@code clicked(int, int, ContainerInput, Player)} replaces the
 * 1.20/1.21 {@code ClickType} signature; the rest of the display-only grid
 * core is shared with the legacy platform menus.</p>
 */
public class WeaponCrateMenu extends AbstractContainerMenu {

    public static final int GRID_COLS = 9;
    public static final int GRID_ROWS = 6;
    public static final int GRID_SIZE = GRID_COLS * GRID_ROWS;
    public static final int GRID_X = 8;
    public static final int GRID_Y = 18;
    public static final int CELL_PITCH = 18;
    private static final int PLAYER_GAP = 13;

    @Nullable
    private final WeaponCrateBlockEntity blockEntity;
    private final ItemStack[] clientStacks = new ItemStack[GRID_SIZE];
    private final int[] clientCounts = new int[GRID_SIZE];
    private int clientPageCount = 1;
    private int clientTotalStored;
    private String viewQuery = "";
    private int viewPage = 0;

    public WeaponCrateMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, null);
    }

    public WeaponCrateMenu(int containerId, Inventory playerInventory, @Nullable WeaponCrateBlockEntity blockEntity) {
        super(ModMenus.WEAPON_CRATE.get(), containerId);
        this.blockEntity = blockEntity;
        Arrays.fill(clientStacks, ItemStack.EMPTY);
        addSlots(playerInventory);
    }

    private void addSlots(Inventory playerInventory) {
        for (int row = 0; row < GRID_ROWS; row++) {
            for (int col = 0; col < GRID_COLS; col++) {
                final int cell = col + row * GRID_COLS;
                addSlot(new Slot(new net.minecraft.world.SimpleContainer(GRID_SIZE), cell,
                        GRID_X + col * CELL_PITCH, GRID_Y + row * CELL_PITCH) {
                    @Override
                    public ItemStack getItem() {
                        return clientStacks[cell];
                    }

                    @Override
                    public boolean hasItem() {
                        return !clientStacks[cell].isEmpty();
                    }

                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return false;
                    }

                    @Override
                    public boolean mayPickup(Player player) {
                        return false;
                    }

                    @Override
                    public void set(ItemStack stack) {
                    }

                    @Override
                    public ItemStack remove(int amount) {
                        return ItemStack.EMPTY;
                    }
                });
            }
        }
        int playerY = GRID_Y + GRID_ROWS * CELL_PITCH + PLAYER_GAP;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, col + row * 9 + 9,
                        GRID_X + col * CELL_PITCH, playerY + row * CELL_PITCH));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, GRID_X + col * CELL_PITCH, playerY + 58));
        }
    }

    public String viewQuery() {
        return viewQuery;
    }

    public int viewPage() {
        return viewPage;
    }

    public int pageCount() {
        return blockEntity != null ? serverPageCount() : Math.max(1, clientPageCount);
    }

    public int totalStored() {
        return blockEntity != null ? blockEntity.totalCount() : clientTotalStored;
    }

    public int storedCount(int cell) {
        if (cell < 0 || cell >= GRID_SIZE) {
            return 0;
        }
        if (blockEntity != null) {
            int entry = cellEntryIndex(cell);
            return entry >= 0 ? blockEntity.entries().get(entry).count() : 0;
        }
        return clientCounts[cell];
    }

    public ItemStack storedStack(int cell) {
        if (cell < 0 || cell >= GRID_SIZE) {
            return ItemStack.EMPTY;
        }
        if (blockEntity != null) {
            int entry = cellEntryIndex(cell);
            return entry >= 0 ? blockEntity.entries().get(entry).stack() : ItemStack.EMPTY;
        }
        return clientStacks[cell];
    }

    public void applyRemoteView(String query, int page) {
        String q = query == null ? "" : query;
        if (q.length() > 64) {
            q = q.substring(0, 64);
        }
        viewQuery = q;
        int pages = serverPageCount();
        viewPage = Math.max(0, Math.min(page, pages - 1));
    }

    public void applyClientState(String query, int page, int pageCount, int totalStored,
                                 List<ItemStack> stacks, List<Integer> counts) {
        viewQuery = query == null ? "" : query;
        int pages = Math.max(1, pageCount);
        viewPage = Math.max(0, Math.min(page, pages - 1));
        clientPageCount = pages;
        clientTotalStored = Math.max(0, totalStored);
        for (int i = 0; i < GRID_SIZE; i++) {
            ItemStack stack = i < stacks.size() ? stacks.get(i) : ItemStack.EMPTY;
            int count = i < counts.size() ? counts.get(i) : 0;
            if (!stack.isEmpty() && count > 0) {
                ItemStack display = stack.copy();
                display.setCount(1);
                clientStacks[i] = display;
                clientCounts[i] = count;
            } else {
                clientStacks[i] = ItemStack.EMPTY;
                clientCounts[i] = 0;
            }
        }
    }

    public List<Integer> filteredEntries() {
        List<Integer> out = new ArrayList<>();
        if (blockEntity == null) {
            return out;
        }
        String normalized = StorageRules.normalizeQuery(viewQuery);
        List<WeaponCrateBlockEntity.Entry> entries = blockEntity.entries();
        for (int i = 0; i < entries.size(); i++) {
            if (StorageRules.matchesName(entries.get(i).stack().getHoverName().getString(), normalized)) {
                out.add(i);
            }
        }
        return out;
    }

    public int serverPageCount() {
        if (blockEntity == null) {
            return 1;
        }
        return Math.max(1, (filteredEntries().size() + GRID_SIZE - 1) / GRID_SIZE);
    }

    public int cellEntryIndex(int cell) {
        if (blockEntity == null || cell < 0 || cell >= GRID_SIZE) {
            return -1;
        }
        List<Integer> visible = filteredEntries();
        int index = viewPage * GRID_SIZE + cell;
        return index < visible.size() ? visible.get(index) : -1;
    }

    public static boolean isGridSlot(int slotIndex) {
        return slotIndex >= 0 && slotIndex < GRID_SIZE;
    }

    public void syncTo(Player player) {
        if (blockEntity != null && player instanceof ServerPlayer sp) {
            ServerPlayNetworking.send(sp, PacketStorageState.of(this));
        }
    }

    @Override
    public void clicked(int slotIndex, int button, ContainerInput containerInput, Player player) {
        if (isGridSlot(slotIndex)) {
            if (blockEntity == null) {
                return;
            }
            if (containerInput == ContainerInput.PICKUP && (button == 0 || button == 1)) {
                handleGridClick(slotIndex, button == 1, player);
                syncTo(player);
                return;
            }
            if (containerInput == ContainerInput.QUICK_MOVE) {
                int entryIndex = cellEntryIndex(slotIndex);
                if (entryIndex >= 0) {
                    blockEntity.withdrawToInventory(entryIndex, player.getInventory());
                }
                syncTo(player);
                return;
            }
            return;
        }
        super.clicked(slotIndex, button, containerInput, player);
    }

    private void handleGridClick(int cell, boolean secondary, Player player) {
        ItemStack carried = getCarried();
        int entryIndex = cellEntryIndex(cell);
        boolean occupied = entryIndex >= 0;

        if (WeaponCrateBlockEntity.isStorable(carried)) {
            ItemStack norm = WeaponCrateBlockEntity.normalize(carried);
            int match = blockEntity.findEntry(norm);
            if (match >= 0) {
                int deposited = blockEntity.insert(carried, carried.getCount(), -1);
                if (deposited > 0) {
                    setCarried(carried);
                }
            } else if (!occupied) {
                int insertAt = viewQuery.isEmpty()
                        ? viewPage * GRID_SIZE + cell
                        : blockEntity.entries().size();
                int deposited = blockEntity.insert(carried, carried.getCount(), Math.min(insertAt, blockEntity.entries().size()));
                if (deposited > 0) {
                    setCarried(carried);
                }
            }
            return;
        }

        if (!carried.isEmpty()) {
            return;
        }

        if (!occupied) {
            return;
        }

        int maxStack = Math.max(1, blockEntity.entries().get(entryIndex).stack().getMaxStackSize());
        int amount = maxStack;
        if (secondary) {
            int total = blockEntity.entries().get(entryIndex).count();
            amount = Math.max(1, Math.min(maxStack, (total + 1) / 2));
        }
        ItemStack taken = blockEntity.take(entryIndex, amount);
        if (!taken.isEmpty()) {
            setCarried(taken);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        if (blockEntity == null) {
            return ItemStack.EMPTY;
        }
        if (isGridSlot(slotIndex)) {
            int entryIndex = cellEntryIndex(slotIndex);
            if (entryIndex >= 0) {
                blockEntity.withdrawToInventory(entryIndex, player.getInventory());
                syncTo(player);
            }
            return ItemStack.EMPTY;
        }
        if (slotIndex >= 0 && slotIndex < slots.size()) {
            Slot slot = getSlot(slotIndex);
            ItemStack stack = slot.getItem();
            if (!stack.isEmpty() && WeaponCrateBlockEntity.isStorable(stack)) {
                ItemStack copy = stack.copy();
                int deposited = blockEntity.insert(copy, copy.getCount(), -1);
                if (deposited > 0) {
                    slot.setByPlayer(copy);
                    slot.setChanged();
                }
                syncTo(player);
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return blockEntity == null || blockEntity.stillValid(player);
    }
}
