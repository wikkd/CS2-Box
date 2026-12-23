package com.reclizer.csgobox.forge_1_20_1.utils;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import com.reclizer.csgobox.utils.Quat;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Neutral facade for the optional Curios (饰品栏) integration: every entry
 * point checks {@link ModList#isLoaded} before delegating to
 * {@link CuriosPreviewImpl}, and the Curios-only code lives in that impl.
 *
 * <p>JVM class verification resolves cross-type assignability eagerly —
 * passing a {@code BedrockGunModel} where a {@code BedrockModel} is expected
 * threw {@code NoClassDefFoundError} at class-load time in 2.1.0 even though
 * the branch was gated. The same discipline therefore applies to every
 * compileOnly optional mod: the always-loaded hot classes
 * ({@link AnimRenderOps}, {@link ItemPreviewStrategies}) must never carry a
 * {@code top.theillusivec4.curios.*} type in a signature, field or method
 * body — {@link CuriosPreview} is the only bridge, and the Curios types are
 * resolved only after the mod gate.
 */
final class CuriosPreview {

    private CuriosPreview() {
    }

    private static final String CURIOS_MOD_ID = "curios";

    private static boolean isLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(CURIOS_MOD_ID);
    }

    /** True when the stack is a curios the player would visibly wear. The
     *  probe body touches Curios classes directly, so this stays behind the
     *  mod gate — callers no longer need their own gate. */
    static boolean isBodyWearable(ItemStack stack) {
        if (!isLoaded()) {
            return false;
        }
        return CuriosPreviewImpl.isBodyWearable(stack);
    }

    /** Wipes every curios slot on a shared preview carrier. Safe to call
     *  unconditionally: it is a no-op without Curios. */
    static void clearWearables(LivingEntity carrier) {
        if (!isLoaded()) {
            return;
        }
        CuriosPreviewImpl.clearWearables(carrier);
    }

    /** The shared preview player carrier. Always creatable — the carrier is
     *  used by the armor / person-held previews too — while the Curios slot
     *  handlers are only assembled when Curios is loaded (see the impl). */
    static LivingEntity playerCarrier(Level level) {
        return CuriosPreviewImpl.playerCarrier(level);
    }

    static void render3D(GuiGraphics gg, ItemStack stack, LivingEntity player,
                         int cx, int cy, Quat rotation, float scale) {
        if (!isLoaded()) {
            return;
        }
        CuriosPreviewImpl.render3D(gg, stack, player, cx, cy, rotation, scale);
    }
}
