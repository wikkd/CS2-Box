package com.reclizer.csgobox.forge_1_18_2.jade;

import com.reclizer.csgobox.storage.StorageRules;
import mcp.mobius.waila.api.BlockAccessor;
import mcp.mobius.waila.api.IComponentProvider;
import mcp.mobius.waila.api.ITooltip;
import mcp.mobius.waila.api.config.IPluginConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;

/**
 * Jade provider for the storage crate: a 10-cell progress bar with the stored
 * count over StorageRules.MAX_TOTAL, read from the server data sent on hover.
 * Missing data (e.g. Jade did not get a response) renders nothing.
 */
public final class WeaponCrateBlockProvider implements IComponentProvider {
    private static final int BARS = 10;

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        CompoundTag data = accessor.getServerData();
        if (data == null || !data.contains(WeaponCrateDataProvider.STORED_KEY)) {
            return;
        }
        int stored = Math.max(0, data.getInt(WeaponCrateDataProvider.STORED_KEY));
        tooltip.add(new TranslatableComponent("jade.csgobox.weapon_crate.progress", bar(stored))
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
