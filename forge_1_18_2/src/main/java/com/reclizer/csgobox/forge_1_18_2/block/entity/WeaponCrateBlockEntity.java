package com.reclizer.csgobox.forge_1_18_2.block.entity;

import com.reclizer.csgobox.forge_1_18_2.block.ModBlocks;
import com.reclizer.csgobox.forge_1_18_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemTerminal;
import com.reclizer.csgobox.forge_1_18_2.menu.WeaponCrateMenu;
import com.reclizer.csgobox.storage.StorageRules;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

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
public class WeaponCrateBlockEntity extends BlockEntity implements MenuProvider {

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
        int total = 0;
        for (Entry e : entries) {
            total += e.count;
        }
        return total;
    }

    public int findEntry(ItemStack normalized) {
        for (int i = 0; i < entries.size(); i++) {
            if (sameKind(entries.get(i).stack, normalized)) {
                return i;
            }
        }
        return -1;
    }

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
        int room = StorageRules.remaining(totalCount());
        int moved = Math.min(requested, room);
        if (moved <= 0) {
            return 0;
        }
        ItemStack norm = normalize(carried);
        int match = findEntry(norm);
        if (match >= 0) {
            entries.get(match).count += moved;
        } else if (insertIndex >= 0) {
            int at = Math.min(insertIndex, entries.size());
            entries.add(at, new Entry(norm, moved));
        } else {
            return 0;
        }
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
            if (entry.count <= 0) {
                entries.remove(entryIndex);
            }
            setChanged();
        }
        return movedTotal;
    }

    public void dropAllContents(Level level, BlockPos pos) {
        if (level == null || level.isClientSide() || entries.isEmpty()) {
            return;
        }
        for (Entry e : entries) {
            int maxStack = Math.max(1, e.stack.getMaxStackSize());
            int remaining = e.count;
            while (remaining > 0) {
                ItemStack out = e.stack.copy();
                out.setCount(Math.min(remaining, maxStack));
                Block.popResource(level, pos, out);
                remaining -= out.getCount();
            }
        }
        entries.clear();
        setChanged();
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
            ItemStack stack = e.stack.copy();
            stack.setCount(1);
            entry.put("Stack", stack.save(new CompoundTag()));
            entry.putInt("Count", e.count);
            list.add(entry);
        }
        tag.put("Entries", list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        entries.clear();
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
            int room = StorageRules.remaining(totalCount());
            int amount = Math.min(count, room);
            if (amount <= 0) {
                continue;
            }
            int match = findEntry(norm);
            if (match >= 0) {
                entries.get(match).count += amount;
            } else {
                entries.add(new Entry(norm, amount));
            }
        }
    }
}
