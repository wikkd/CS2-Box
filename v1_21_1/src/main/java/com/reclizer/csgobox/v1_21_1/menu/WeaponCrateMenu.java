package com.reclizer.csgobox.v1_21_1.menu;

import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.v1_21_1.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.v1_21_1.packet.PacketStorageState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The inventory storage component's container menu: a large-chest style page
 * (54 display cells, 6 rows of 9) plus the player inventory below. The grid
 * is a paged, searchable window over the block entity's entry list; the page
 * content is pushed from server to client via {@code PacketStorageState}.
 *
 * <p>Because stored entries hold up to 1000 items per kind (far beyond
 * vanilla's 1..99 slot sync), grid cells are display-only: each cell holds a
 * count-1 representative stack and its real count lives in a side array, and
 * every cell click is shaped server-side in {@link #clicked} against the block
 * entity. The client never predicts storage mutations; it renders the page
 * the server pushed.</p>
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
    /** Client-side page pushed by {@code PacketStorageState}. */
    private final ItemStack[] clientStacks = new ItemStack[GRID_SIZE];
    private final int[] clientCounts = new int[GRID_SIZE];
    private int clientPageCount = 1;
    private int clientTotalStored;
    /** Server-side view state (updated by PacketStorageView). */
    private String viewQuery = "";
    private int viewPage = 0;
    /** Cached filtered entry indices, invalidated by query or block revision. */
    private List<Integer> cachedFiltered;
    private String cachedQuery = "";
    private int cachedRevision = -1;

    /** Client-side dummy path (MenuType factory). */
    public WeaponCrateMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, null);
    }

    /** Server path uses the block entity. */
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
                        // display-only: never let vanilla sync mutate the cell view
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

    // ---- state access -------------------------------------------------------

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

    /** Server: apply the view state reported by the client. */
    public void applyRemoteView(String query, int page) {
        String q = query == null ? "" : query;
        if (q.length() > 64) {
            q = q.substring(0, 64);
        }
        viewQuery = q;
        int pages = serverPageCount();
        viewPage = Math.max(0, Math.min(page, pages - 1));
    }

    /** Client: apply the authoritative page pushed by the server. */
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

    // ---- server filtering + paging -----------------------------------------

    /** Stored entry indices matching the current query, in stored order.
     *  Cached by (normalized query, block revision): a 54-cell snapshot calls
     *  this over 100 times, and every call used to rebuild hover names for
     *  every stored entry. Page changes reuse the same filtered list. */
    public List<Integer> filteredEntries() {
        if (blockEntity == null) {
            return List.of();
        }
        String normalized = StorageRules.normalizeQuery(viewQuery);
        int revision = blockEntity.revision();
        if (cachedFiltered != null && cachedRevision == revision && normalized.equals(cachedQuery)) {
            return cachedFiltered;
        }
        List<Integer> out = new ArrayList<>();
        List<WeaponCrateBlockEntity.Entry> entries = blockEntity.entries();
        if (normalized.isEmpty()) {
            for (int i = 0; i < entries.size(); i++) {
                out.add(i);
            }
        } else {
            for (int i = 0; i < entries.size(); i++) {
                if (StorageRules.matchesName(entries.get(i).stack().getHoverName().getString(), normalized)) {
                    out.add(i);
                }
            }
        }
        cachedFiltered = List.copyOf(out);
        cachedQuery = normalized;
        cachedRevision = revision;
        return cachedFiltered;
    }

    public int serverPageCount() {
        if (blockEntity == null) {
            return 1;
        }
        return Math.max(1, (filteredEntries().size() + GRID_SIZE - 1) / GRID_SIZE);
    }

    /** Server: stored entry index shown at a grid cell of the current page. */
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

    /** Builds the state for the current view and pushes it to the player. */
    public void syncTo(Player player) {
        if (blockEntity != null && player instanceof ServerPlayer sp) {
            PacketDistributor.sendToPlayer(sp, PacketStorageState.of(this));
        }
    }

    // ---- clicks ------------------------------------------------------------

    @Override
    public void clicked(int slotIndex, int button, ClickType clickType, Player player) {
        if (isGridSlot(slotIndex)) {
            if (blockEntity == null) {
                // Client never predicts storage clicks; wait for the pushed page.
                return;
            }
            if (clickType == ClickType.PICKUP && (button == 0 || button == 1)) {
                handleGridClick(slotIndex, button == 1, player);
                syncTo(player);
                return;
            }
            if (clickType == ClickType.QUICK_MOVE) {
                int entryIndex = cellEntryIndex(slotIndex);
                if (entryIndex >= 0) {
                    blockEntity.withdrawToInventory(entryIndex, player.getInventory());
                }
                syncTo(player);
                return;
            }
            if (clickType == ClickType.SWAP && (button >= 0 && button < 9 || button == 40)) {
                handleGridSwap(slotIndex, button, player);
                syncTo(player);
                return;
            }
            if (clickType == ClickType.CLONE && button == 0) {
                handleGridClone(slotIndex, player);
                syncTo(player);
                return;
            }
            if (clickType == ClickType.THROW && (button == 0 || button == 1)) {
                handleGridThrow(slotIndex, button == 1, player);
                syncTo(player);
                return;
            }
            // QUICK_CRAFT on display cells: not supported.
            return;
        }
        super.clicked(slotIndex, button, clickType, player);
    }

    /**
     * Vanilla number-key (1..9) / offhand (F) swap over a display cell.
     * The server performs the whole operation: the client never predicts it
     * and relies on the pushed state plus vanilla's slot sync for the hotbar.
     */
    private void handleGridSwap(int cell, int hotbarSlot, Player player) {
        Inventory inv = player.getInventory();
        ItemStack hot = inv.getItem(hotbarSlot);
        int entryIndex = cellEntryIndex(cell);
        if (hot.isEmpty()) {
            if (entryIndex >= 0) {
                int maxStack = Math.max(1, blockEntity.entries().get(entryIndex).stack().getMaxStackSize());
                ItemStack taken = blockEntity.take(entryIndex, maxStack);
                if (!taken.isEmpty()) {
                    inv.setItem(hotbarSlot, taken);
                }
            }
            return;
        }
        if (!WeaponCrateBlockEntity.isStorable(hot)) {
            return;
        }
        ItemStack norm = WeaponCrateBlockEntity.normalize(hot);
        int match = blockEntity.findEntry(norm);
        // Whole-stack swap only: never swallow part of a hotbar stack into a full crate.
        if (hot.getCount() > StorageRules.remaining(blockEntity.totalCount())
                || (match < 0 && !StorageRules.canAddKind(blockEntity.entries().size()))) {
            return;
        }
        ItemStack prevKind = entryIndex >= 0 ? blockEntity.entries().get(entryIndex).stack().copy() : null;
        int insertAt = viewQuery.isEmpty() ? viewPage * GRID_SIZE + cell : blockEntity.entries().size();
        // Insert the live hotbar stack so the deposited count is consumed from
        // the slot (inserting a copy left the hotbar stack intact and stored a
        // duplicate whenever the target cell was empty).
        int originalCount = hot.getCount();
        int deposited = blockEntity.insert(hot, originalCount, insertAt);
        if (deposited <= 0) {
            return;
        }
        if (deposited < originalCount) {
            // Partial deposit (defensive; the capacity pre-check should prevent it):
            // keep the remainder on the hotbar and leave the cell entry alone.
            inv.setItem(hotbarSlot, hot);
            return;
        }
        if (prevKind == null) {
            inv.setItem(hotbarSlot, ItemStack.EMPTY);
            return;
        }
        // Stored first; re-locate the previous entry afterwards because adding a
        // new kind at insertAt can shift its index.
        int target = blockEntity.findEntry(prevKind);
        int maxStack = Math.max(1, prevKind.getMaxStackSize());
        inv.setItem(hotbarSlot, target >= 0 ? blockEntity.take(target, maxStack) : ItemStack.EMPTY);
    }

    /** Vanilla middle-click clone from a display cell (creative only, like vanilla). */
    private void handleGridClone(int cell, Player player) {
        if (!player.isCreative() || !getCarried().isEmpty()) {
            return;
        }
        int entryIndex = cellEntryIndex(cell);
        if (entryIndex < 0) {
            return;
        }
        int maxStack = Math.max(1, blockEntity.entries().get(entryIndex).stack().getMaxStackSize());
        ItemStack taken = blockEntity.take(entryIndex, maxStack);
        if (!taken.isEmpty()) {
            setCarried(taken);
        }
    }

    /** Vanilla Q / Ctrl+Q drop from a display cell. */
    private void handleGridThrow(int cell, boolean wholeStack, Player player) {
        int entryIndex = cellEntryIndex(cell);
        if (entryIndex < 0) {
            return;
        }
        int maxStack = Math.max(1, blockEntity.entries().get(entryIndex).stack().getMaxStackSize());
        ItemStack taken = blockEntity.take(entryIndex, wholeStack ? maxStack : 1);
        if (!taken.isEmpty()) {
            player.drop(taken, true);
        }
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
                // Empty cell: create the new kind at this position.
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
            // Carrying an unrelated item over a cell: leave both sides untouched.
            return;
        }

        if (!occupied) {
            return;
        }

        // Empty cursor: withdraw one stack (left) or half a stack (right).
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
                // Allow new kinds too: -1 would only merge into an existing entry,
                // so Shift+clicking a box kind not yet stored did nothing.
                int deposited = blockEntity.insert(copy, copy.getCount(), blockEntity.entries().size());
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
