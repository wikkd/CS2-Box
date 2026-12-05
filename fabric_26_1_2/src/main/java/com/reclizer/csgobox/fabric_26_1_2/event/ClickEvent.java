package com.reclizer.csgobox.fabric_26_1_2.event;

import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Client right-click-with-item hook (Fabric edition of
 * {@code PlayerInteractEvent.RightClickItem}): a box item in the main hand
 * opens its screen. Box kind decides the screen: ItemTerminal opens the
 * terminal boot screen, every other box opens the classic crate UI
 * (Shift → bulk).
 *
 * <p><b>26.x note:</b> the callback returns the {@link InteractionResult}
 * interface (static PASS/SUCCESS instances) — the 1.21.1-era
 * {@code InteractionResultHolder} return type is gone.</p>
 */
public final class ClickEvent {
    private ClickEvent() {
    }

    public static void register() {
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack held = player.getItemInHand(hand);
            if (hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            if (!world.isClientSide() || !(player instanceof LocalPlayer)) {
                return InteractionResult.PASS;
            }
            if (held.getItem() instanceof ItemCsgoBox boxItem) {
                boxItem.openScreen(held);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }
}
