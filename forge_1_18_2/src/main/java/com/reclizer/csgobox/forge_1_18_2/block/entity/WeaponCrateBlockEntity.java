package com.reclizer.csgobox.forge_1_18_2.block.entity;

import com.reclizer.csgobox.forge_1_18_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemTerminal;
import com.reclizer.csgobox.forge_1_18_2.menu.WeaponCrateMenu;
import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.forge_1_18_2.block.ModBlocks;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The inventory storage component's block entity: an ordered list of stored
 * box / terminal kinds, each holding an unlimited count of ONE kind (same
 * item, same box id, same tags; terminals merge per box definition with their
 * uid/owner NBT tags stripped). Total capped at 1000.
 *
 * <p>Mirror of {@code forge_1_20_1.block.entity.WeaponCrateBlockEntity};
 * 1.18.2 is the pre-component NBT era: terminal identity lives in
 * {@code ItemCsgoBox.TAG_TERMINAL_UID}/{@code TAG_TERMINAL_OWNER} string tags
 * and stack persistence uses {@code stack.save(tag)}/{@code ItemStack.of(tag)}
 * with no registry provider. Manual persistence keeps counts above 99.</p>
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

    public static boolean isStorable(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof ItemCsgoBox;
    }

    public static boolean isTerminal(ItemStack stack) {
        if (stack.getItem() instanceof ItemTerminal) {
            return true;
        }
        return ItemCsgoBox.getDefinition(stack).map(BoxDefinition::isTerminal).orElse(false);
    }

    public static ItemStack normalize(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.setCount(1);
        if (isTerminal(copy)) {
            CompoundTag tag = copy.getTag();
            if (tag != null) {
                tag.remove(ItemCsgoBox.TAG_TERMINAL_UID);
                tag.remove(ItemCsgoBox.TAG_TERMINAL_OWNER);
                if (tag.isEmpty()) {
                    copy.setTag(null);
                }
            }
        }
        return copy;
    }

    public static boolean sameKind(ItemStack normalizedA, ItemStack normalizedB) {
        return ItemStack.isSameItemSameTags(normalizedA, normalizedB);
    }

    // ---- reads ------------------------------------------------------------

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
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
        return new net.minecraft.network.chat.TranslatableComponent("block.csgobox.weapon_crate");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new WeaponCrateMenu(containerId, inventory, this);
    }

    // ---- Persistence (manual NBT; counts up to 1000) -----------------------

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ListTag list = new ListTag();
        for (Entry e : entries) {
            CompoundTag entry = new CompoundTag();
            entry.put("Stack", e.stack.save(new CompoundTag()));
            entry.putInt("Count", e.count);
            list.add(entry);
        }
        tag.put("Entries", list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        entries.clear();
        cachedTotal = 0;
        ListTag list = tag.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entryTag = list.getCompound(i);
            int count = entryTag.getInt("Count");
            if (count <= 0 || !entryTag.contains("Stack", Tag.TAG_COMPOUND)) {
                continue;
            }
            ItemStack stack = ItemStack.of(entryTag.getCompound("Stack"));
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

    // ---- Automation compat (Create arms/funnels, hoppers, modded pipes) -----

    private final LazyOptional<IItemHandler> crateHandler = LazyOptional.of(() -> new CrateHandler(this));

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
        if (cap == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return crateHandler.cast();
        }
        return super.getCapability(cap, side);
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        crateHandler.invalidate();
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
