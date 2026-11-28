package com.tacz.guns.api.client.gameplay;

import com.tacz.guns.client.gameplay.LocalPlayerDataHolder;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * COMPILE-ONLY API STUB (see com.tacz.guns.api.TimelessAPI for the rationale).
 * Client gun-operator surface used by the first-person inspect flow;
 * signatures verified by javap against the deployed TACZ 1.18.2
 * 1.1.4-hotfix2 jar. Bodies never run.
 */
public interface IClientPlayerGunOperator {
    static IClientPlayerGunOperator fromLocalPlayer(LocalPlayer player) {
        return null;
    }

    void draw(ItemStack stack);

    void inspect();

    LocalPlayerDataHolder getDataHolder();
}
