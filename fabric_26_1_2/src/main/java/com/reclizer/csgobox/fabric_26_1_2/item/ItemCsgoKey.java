package com.reclizer.csgobox.fabric_26_1_2.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

public class ItemCsgoKey extends Item {
    public ItemCsgoKey(Item.Properties properties) {
        super(properties.rarity(Rarity.COMMON));
    }
}
