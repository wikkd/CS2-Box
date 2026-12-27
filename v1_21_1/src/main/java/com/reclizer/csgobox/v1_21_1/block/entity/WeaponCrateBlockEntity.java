package com.reclizer.csgobox.v1_21_1.block.entity;

import com.reclizer.csgobox.v1_21_1.block.ModBlocks;
import com.reclizer.csgobox.v1_21_1.box.BoxDefinition;
import com.reclizer.csgobox.v1_21_1.item.ItemCsgoBox;
import com.reclizer.csgobox.v1_21_1.item.ItemTerminal;
import com.reclizer.csgobox.v1_21_1.menu.WeaponCrateMenu;
import com.reclizer.csgobox.storage.StorageRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponentMap;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The inventory storage component's block entity: an ordered list of stored
 * box / terminal kinds, each holding an unlimited count of ONE kind (same
 * item, same box id, same components; terminals merge per box definition with
 * their uid/owner components stripped). The sum of every entry's count is
 * capped at {@link StorageRules#MAX_TOTAL} (1000).
 *
 * <p>Persistence is manual on purpose: vanilla container helpers would encode
 * counts as NBT bytes and lose everything above 99. Each entry is stored as
 * its representative {@code Stack} (count 1) plus an int {@code Count}.</p>
 *
 * <p>Mirror of {@code forge_1_20_1.block.entity.WeaponCrateBlockEntity};
 * 1.21.1 keeps box identity and terminal uid/owner in data components
 * ({@code ItemCsgoBox.TERMINAL_UID}/{@code TERMINAL_OWNER}) and uses the
 * registry-aware NBT API ({@code saveAdditional}/{@code loadAdditional} with
 * {@link HolderLookup.Provider}).</p>
 */
public class WeaponCrateBlockEntity extends BlockEntity implements MenuProvider, WorldlyContainer {

    public static final class Entry {
        private final ItemStack stack;
        private int count;

        Entry(ItemStack stack, int count) {
            this.stack = stack;
            this.count = count;
        }

        /** Representative stack, always count 1. */
        public ItemStack stack() {
            return stack;
        }

        public int count() {
            return count;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    /** Incremented on every mutation so the menu can cache its filtered view. */
    private int revision;
    /** Cached sum of all entry counts, maintained on every mutation. */
    private int cachedTotal;

    public int revision() {
        return revision;
    }

    @Override
    public void setChanged() {
        super.setChanged();
        revision++;
    }

    public WeaponCrateBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.WEAPON_CRATE_BE.get(), pos, state);
    }

    // ---- kind rules -------------------------------------------------------

    /** Anything that is a box or terminal item can be stored. */
    public static boolean isStorable(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof ItemCsgoBox;
    }

    /** Whether the stack is a terminal-type box (per definition or item class). */
    public static boolean isTerminal(ItemStack stack) {
        if (stack.getItem() instanceof ItemTerminal) {
            return true;
        }
        return ItemCsgoBox.getDefinition(stack).map(BoxDefinition::isTerminal).orElse(false);
    }

    /**
     * Storage identity of a stack: a count-1 copy with a terminal's uid and
     * owner components removed so terminals of the same box definition merge.
     */
    public static ItemStack normalize(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.setCount(1);
        if (isTerminal(copy)) {
            copy.remove(ItemCsgoBox.TERMINAL_UID.get());
            copy.remove(ItemCsgoBox.TERMINAL_OWNER.get());
        }
        return copy;
    }

    /** Same stored kind: item + components of the normalized stack. */
    public static boolean sameKind(ItemStack normalizedA, ItemStack normalizedB) {
        return ItemStack.isSameItemSameComponents(normalizedA, normalizedB);
    }

    // ---- reads ------------------------------------------------------------

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    /** Shulker-box style: expose the stored entries through BLOCK_ENTITY_DATA so
     *  the block loot table's {@code copy_components} copies them onto the drop. */
    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder builder) {
        super.collectImplicitComponents(builder);
        if (!entries.isEmpty() && level != null) {
            CompoundTag tag = new CompoundTag();
            saveAdditional(tag, level.registryAccess());
            // CustomData.CODEC_WITH_ID requires the block entity type id;
            // mirror BlockItem.setBlockEntityData.
            BlockEntity.addEntityType(tag, getType());
            builder.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(tag));
        }
    }

    public int totalCount() {
        return cachedTotal;
    }

    public int findEntry(ItemStack normalized) {
        for (int i = 0; i < entries.size(); i++) {
            if (sameKind(entries.get(i).stack, normalized)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean stillValid(Player player) {
        if (level == null || level.getBlockEntity(worldPosition) != this) {
            return false;
        }
        return player.distanceToSqr(worldPosition.getX() + 0.5D,
                worldPosition.getY() + 0.5D, worldPosition.getZ() + 0.5D) <= 64.0D;
    }

    // ---- mutations --------------------------------------------------------

    /**
     * Inserts up to {@code requested} items taken from {@code carried} (which
     * is shrunk by the amount stored). Merges into an existing same-kind
     * entry; a brand new kind is inserted at {@code insertIndex} (clamped to
     * the entry list) when {@code insertIndex >= 0}, or refused when it is -1
     * (clicking an occupied cell of another kind). Respects the 1000-item
     * total capacity.
     *
     * @return number of items actually stored
     */
    public int insert(ItemStack carried, int requested, int insertIndex) {
        if (!isStorable(carried) || requested <= 0) {
            return 0;
        }
        return insertNormalized(carried, normalize(carried), requested, insertIndex);
    }

    /** Insert path taking an already-normalized kind, so automation never
     *  normalizes the same stack twice. */
    int insertNormalized(ItemStack carried, ItemStack norm, int requested, int insertIndex) {
        int room = StorageRules.remaining(cachedTotal);
        int moved = Math.min(requested, room);
        if (moved <= 0) {
            return 0;
        }
        int match = findEntry(norm);
        if (match >= 0) {
            entries.get(match).count += moved;
        } else if (insertIndex >= 0 && StorageRules.canAddKind(entries.size())) {
            int at = Math.min(insertIndex, entries.size());
            entries.add(at, new Entry(norm, moved));
        } else {
            return 0;
        }
        cachedTotal += moved;
        carried.shrink(moved);
        setChanged();
        return moved;
    }

    /**
     * Removes up to {@code requested} items of the entry at {@code entryIndex}
     * and returns them as a new stack.
     */
    public ItemStack take(int entryIndex, int requested) {
        if (entryIndex < 0 || entryIndex >= entries.size() || requested <= 0) {
            return ItemStack.EMPTY;
        }
        Entry entry = entries.get(entryIndex);
        int amount = Math.min(requested, entry.count);
        if (amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack out = entry.stack.copy();
        out.setCount(amount);
        entry.count -= amount;
        cachedTotal -= amount;
        if (entry.count <= 0) {
            entries.remove(entryIndex);
        }
        setChanged();
        return out;
    }

    /**
     * Moves as many items of the entry into the player inventory as fit,
     * splitting into stack-sized chunks. Returns the total moved.
     */
    public int withdrawToInventory(int entryIndex, Inventory inventory) {
        if (entryIndex < 0 || entryIndex >= entries.size()) {
            return 0;
        }
        Entry entry = entries.get(entryIndex);
        int maxStack = Math.max(1, entry.stack.getMaxStackSize());
        int movedTotal = 0;
        while (entry.count > 0) {
            ItemStack out = entry.stack.copy();
            out.setCount(Math.min(entry.count, maxStack));
            int before = out.getCount();
            inventory.add(out);
            int added = before - out.getCount();
            if (added <= 0) {
                break;
            }
            entry.count -= added;
            movedTotal += added;
        }
        if (movedTotal > 0) {
            cachedTotal -= movedTotal;
            if (entry.count <= 0) {
                entries.remove(entryIndex);
            }
            setChanged();
        }
        return movedTotal;
    }

    // ---- Container / hopper compat ----------------------------------------

    /**
     * Vanilla automation (hoppers, droppers, dispensers) reaches the crate
     * through {@link WorldlyContainer}: 54 slots = entry indices, each one
     * reporting at most a single stack so a vanilla "take the whole slot" move
     * can never swallow a 1000-item entry. {@link #setItem} is a delta against
     * the reported count — the hopper's merge path writes "reported + 1" back,
     * which must add exactly one item instead of replacing the entry.
     */
    private static final int[] ALL_SLOTS = allSlots();

    private static int[] allSlots() {
        int[] slots = new int[WeaponCrateMenu.GRID_SIZE];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = i;
        }
        return slots;
    }

    @Override
    public int getContainerSize() {
        return WeaponCrateMenu.GRID_SIZE;
    }

    @Override
    public boolean isEmpty() {
        return totalCount() == 0;
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot < 0 || slot >= entries.size()) {
            return ItemStack.EMPTY;
        }
        Entry entry = entries.get(slot);
        ItemStack out = entry.stack.copy();
        out.setCount(Math.min(entry.count, Math.max(1, out.getMaxStackSize())));
        return out;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        return take(slot, amount);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return take(slot, getItem(slot).getCount());
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        int reported = getItem(slot).getCount();
        int incoming = stack.isEmpty() ? 0 : stack.getCount();
        int delta = incoming - reported;
        if (delta > 0) {
            if (!isStorable(stack)) {
                return;
            }
            int room = StorageRules.remaining(cachedTotal);
            if (room <= 0) {
                return;
            }
            ItemStack norm = normalize(stack);
            if (findEntry(norm) < 0 && !StorageRules.canAddKind(entries.size())) {
                return;
            }
            insertNormalized(stack.copy(), norm, Math.min(delta, room), entries.size());
        } else if (delta < 0 && slot >= 0 && slot < entries.size()) {
            take(slot, -delta);
        }
    }

    @Override
    public void clearContent() {
        entries.clear();
        cachedTotal = 0;
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (!isStorable(stack) || StorageRules.remaining(cachedTotal) <= 0) {
            return false;
        }
        return findEntry(normalize(stack)) >= 0 || StorageRules.canAddKind(entries.size());
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return ALL_SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) {
        return canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return slot >= 0 && slot < entries.size();
    }

    // ---- MenuProvider ------------------------------------------------------

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.csgobox.weapon_crate");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new WeaponCrateMenu(containerId, inventory, this);
    }

    // ---- Persistence (counts up to 1000; never vanilla container helpers) --

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (Entry e : entries) {
            CompoundTag entry = new CompoundTag();
            entry.put("Stack", e.stack.save(registries));
            entry.putInt("Count", e.count);
            list.add(entry);
        }
        tag.put("Entries", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        entries.clear();
        cachedTotal = 0;
        ListTag list = tag.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entryTag = list.getCompound(i);
            int count = entryTag.getInt("Count");
            if (count <= 0 || !entryTag.contains("Stack", Tag.TAG_COMPOUND)) {
                continue;
            }
            ItemStack stack = ItemStack.parse(registries, entryTag.getCompound("Stack")).orElse(ItemStack.EMPTY);
            if (!isStorable(stack)) {
                continue;
            }
            ItemStack norm = normalize(stack);
            int room = StorageRules.remaining(cachedTotal);
            int amount = Math.min(count, room);
            if (amount <= 0) {
                continue;
            }
            int match = findEntry(norm);
            if (match >= 0) {
                entries.get(match).count += amount;
                cachedTotal += amount;
            } else if (StorageRules.canAddKind(entries.size())) {
                entries.add(new Entry(norm, amount));
                cachedTotal += amount;
            }
        }
        revision++;
    }

    /**
     * Item-handler face for automation: a fixed 54-slot window over the entry
     * list (slot = entry index). Insertion only accepts boxes/terminals, merges
     * same-kind entries and clamps to the {@link StorageRules#MAX_TOTAL} cap;
     * extraction pulls from the referenced entry. Both directions honour
     * {@code simulate}, so pipes and mechanical arms never void items.
     */
    public static final class CrateHandler implements IItemHandler {
        private final WeaponCrateBlockEntity be;

        public CrateHandler(WeaponCrateBlockEntity be) {
            this.be = be;
        }

        @Override
        public int getSlots() {
            return WeaponCrateMenu.GRID_SIZE;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            List<Entry> stored = be.entries();
            if (slot < 0 || slot >= stored.size()) {
                return ItemStack.EMPTY;
            }
            Entry entry = stored.get(slot);
            ItemStack out = entry.stack().copy();
            out.setCount(Math.min(entry.count(), Math.max(1, out.getMaxStackSize())));
            return out;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!isStorable(stack)) {
                return stack;
            }
            int room = StorageRules.remaining(be.totalCount());
            int move = Math.min(stack.getCount(), room);
            if (move <= 0) {
                return stack;
            }
            ItemStack norm = normalize(stack);
            if (be.findEntry(norm) < 0 && !StorageRules.canAddKind(be.entries().size())) {
                return stack; // no free kind slot left
            }
            ItemStack rest = stack.copy();
            if (simulate) {
                rest.shrink(move);
            } else {
                be.insertNormalized(rest, norm, move, be.entries().size());
            }
            return rest;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            List<Entry> stored = be.entries();
            if (slot < 0 || slot >= stored.size() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            Entry entry = stored.get(slot);
            int take = Math.min(amount, entry.count());
            if (take <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack out = entry.stack().copy();
            out.setCount(take);
            if (!simulate) {
                be.take(slot, take);
            }
            return out;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return isStorable(stack);
        }
    }
}
