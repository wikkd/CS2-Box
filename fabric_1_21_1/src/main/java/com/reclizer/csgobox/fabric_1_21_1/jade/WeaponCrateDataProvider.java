package com.reclizer.csgobox.fabric_1_21_1.jade;

import com.reclizer.csgobox.fabric_1_21_1.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IServerDataProvider;

/**
 * Jade server-side data for the storage crate: total stored count, sent on
 * demand when the client hovers the block instead of tagging every update.
 */
public final class WeaponCrateDataProvider implements IServerDataProvider<BlockAccessor> {

    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "weapon_crate");

    @Override
    public ResourceLocation getUid() {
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
