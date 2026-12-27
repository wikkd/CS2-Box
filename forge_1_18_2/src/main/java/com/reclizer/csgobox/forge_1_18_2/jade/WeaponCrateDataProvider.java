package com.reclizer.csgobox.forge_1_18_2.jade;

import com.reclizer.csgobox.forge_1_18_2.block.entity.WeaponCrateBlockEntity;
import mcp.mobius.waila.api.IServerDataProvider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Jade server-side data for the storage crate: total stored count, sent on
 * demand when the client hovers the block instead of tagging every update.
 */
public final class WeaponCrateDataProvider implements IServerDataProvider<BlockEntity> {

    public static final String STORED_KEY = "Stored";

    @Override
    public void appendServerData(CompoundTag data, ServerPlayer player, Level level,
                                 BlockEntity target, boolean showDetails) {
        if (target instanceof WeaponCrateBlockEntity be) {
            data.putInt(STORED_KEY, be.totalCount());
        }
    }
}
