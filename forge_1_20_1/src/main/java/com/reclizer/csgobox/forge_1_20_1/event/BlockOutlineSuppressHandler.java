package com.reclizer.csgobox.forge_1_20_1.event;

import com.reclizer.csgobox.forge_1_20_1.CsgoBox;
import com.reclizer.csgobox.forge_1_20_1.gui.CsLookItemScreen;
import com.reclizer.csgobox.forge_1_20_1.gui.CsboxBulkOverviewScreen;
import com.reclizer.csgobox.forge_1_20_1.gui.CsboxBulkResultScreen;
import com.reclizer.csgobox.forge_1_20_1.gui.CsboxProgressScreen;
import com.reclizer.csgobox.forge_1_20_1.gui.CsboxScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.RenderHighlightEvent;

/**
 * While a csgobox translucent-background screen is open, the vanilla
 * block-selection outline of whatever block the pointer is on (usually the
 * box block itself) bleeds through the backdrop into the UI. Cancelling the
 * outline for as long as a mod screen is up keeps the backdrop clean; eras
 * without a cancelable highlight event (1.18.2) and Fabric (no such event)
 * rely on the backdrop dim instead.
 */
@Mod.EventBusSubscriber(value = Dist.CLIENT, modid = CsgoBox.MODID)
public final class BlockOutlineSuppressHandler {

    private BlockOutlineSuppressHandler() {
    }

    @SubscribeEvent
    public static void onBlockOutline(RenderHighlightEvent.Block event) {
        if (isModScreen(Minecraft.getInstance().screen)) {
            event.setCanceled(true);
        }
    }

    private static boolean isModScreen(Screen screen) {
        return screen instanceof CsboxScreen
                || screen instanceof CsboxProgressScreen
                || screen instanceof CsboxBulkOverviewScreen
                || screen instanceof CsboxBulkResultScreen
                || screen instanceof CsLookItemScreen;
    }
}