package com.reclizer.csgobox.fabric_1_21_1.jade;

import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import com.reclizer.csgobox.storage.StorageRules;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

/**
 * Jade provider for the storage crate: a 10-cell progress bar with the stored
 * count over StorageRules.MAX_TOTAL, read from the server data sent on hover.
 * Missing data (e.g. Jade did not get a response) renders nothing.
 */
public final class WeaponCrateBlockProvider implements IBlockComponentProvider {
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "weapon_crate");

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    private static final int BARS = 10;

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        CompoundTag data = accessor.getServerData();
        if (data == null || !data.contains(WeaponCrateDataProvider.STORED_KEY)) {
            return;
        }
        int stored = Math.max(0, data.getInt(WeaponCrateDataProvider.STORED_KEY));
        tooltip.add(Component.translatable("jade.csgobox.weapon_crate.progress", bar(stored))
                .withStyle(ChatFormatting.GRAY));
    }

    private static String bar(int stored) {
        int filled = (stored * BARS + StorageRules.MAX_TOTAL - 1) / StorageRules.MAX_TOTAL;
        StringBuilder out = new StringBuilder(BARS + 16);
        out.append('[');
        for (int i = 0; i < BARS; i++) {
            out.append(i < filled ? '#' : '-');
        }
        return out.append("] ").append(stored).append('/').append(StorageRules.MAX_TOTAL).toString();
    }
}
