package com.reclizer.csgobox.v1_21_1.block.entity;

import com.reclizer.csgobox.v1_21_1.CsgoBox;
import com.reclizer.csgobox.v1_21_1.block.ModBlocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * Automation compat for the inventory storage component: register the standard
 * item-handler capability so Create mechanical arms/funnels/chutes, hoppers and
 * modded pipes can deposit boxes and terminals into the crate and pull them
 * back out. Mirrors {@link RecyclerAutomation} — the handler itself lives on
 * {@link WeaponCrateBlockEntity.CrateHandler}.
 */
@EventBusSubscriber(modid = CsgoBox.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class CrateAutomation {
    private CrateAutomation() {
    }

    @SubscribeEvent
    public static void registerItemHandler(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlocks.WEAPON_CRATE_BE.get(),
                (be, side) -> new WeaponCrateBlockEntity.CrateHandler(be));
    }
}
