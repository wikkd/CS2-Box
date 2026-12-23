package com.reclizer.csgobox.forge_1_20_1.utils;

import com.reclizer.csgobox.utils.Quat;
import net.minecraftforge.fml.ModList;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Neutral gate in front of the TACZ preview runtime. Contains no
 * com.tacz type references: the JVM verifier eagerly resolves
 * cross-type assignability when a class is linked, so a TACZ-typed
 * signature in a hot class breaks clients without the mod. The TACZ
 * implementation lives in {@link TaczPreviewImpl} and is loaded only
 * after {@link #isLoaded()} passes.
 */
final class TaczPreview {

    private TaczPreview() {
    }

    static final String TACZ_MOD_ID = "tacz";

    static boolean isLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(TACZ_MOD_ID);
    }

    static boolean matches(ItemStack stack) {
        return isLoaded() && TaczPreviewImpl.matches(stack);
    }

    static void render3D(GuiGraphics gg, ItemStack stack, LivingEntity player,
                         int cx, int cy, Quat rotation, float scale) {
        if (!isLoaded()) {
            return;
        }
        TaczPreviewImpl.render3D(gg, stack, player, cx, cy, rotation, scale);
    }

    static boolean render2D(LivingEntity entity, GuiGraphics gg, ItemStack stack,
                            float x, float y, float scale) {
        if (!isLoaded()) {
            return false;
        }
        return TaczPreviewImpl.render2D(entity, gg, stack, x, y, scale);
    }
}
