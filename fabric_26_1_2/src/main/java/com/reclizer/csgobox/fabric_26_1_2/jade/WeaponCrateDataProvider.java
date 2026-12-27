package com.reclizer.csgobox.fabric_26_1_2.jade;

import com.reclizer.csgobox.fabric_26_1_2.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import net.minecraft.resources.Identifier;
import net.minecraft.nbt.CompoundTag;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IServerDataProvider;

/**
 * Jade server-side data for the storage crate: total stored count, sent on
 * demand when the client hovers the block instead of tagging every update.
 */
public final class WeaponCrateDataProvider implements IServerDataProvider<BlockAccessor> {

    private static final Identifier UID = Identifier.fromNamespaceAndPath(CsgoBox.MODID, "weapon_crate");

    @Override
    public Identifier getUid() {
        return UID;
    }

    public static final String STORED_KEY = "Stored";

    @Override
    public void appendServerData(CompoundTag data, BlockAccessor accessor) {
        if (accessor.getBlockEntity() instanceof WeaponCrateBlockEntity be) {
            data.putInt(STORED_KEY, be.totalCount());
        }
    }
}
