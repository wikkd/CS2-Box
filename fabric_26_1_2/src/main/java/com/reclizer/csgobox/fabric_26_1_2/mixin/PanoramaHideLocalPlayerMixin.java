package com.reclizer.csgobox.fabric_26_1_2.mixin;

import com.reclizer.csgobox.fabric_26_1_2.gui.CsLookItemScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * While the look screen owns the render camera (panorama background), the
 * local player's entity render is canceled entirely. Invisibility alone only
 * skips the body model — vanilla still submits the equipment layers (held
 * item, armor), which would float in the panorama view.
 *
 * <p><b>26.x retarget:</b> the 1.21.1 hook ({@code LivingEntityRenderer.render})
 * is gone — the submit-era renderer only receives render states ({@code
 * LivingEntityRenderer.submit(S, ...)}) with no entity reference, and {@code
 * extractEntity}'s result feeds {@code LevelRenderState.entityRenderStates}
 * unchecked ({@code List.add} straight from the call site), so nulling it
 * would NPE downstream. The clean entity-bearing seam is the culling entry
 * {@code shouldRender}: returning false here drops the entity from the frame
 * before extraction ever runs. Fabric has no render-cancellation event, so
 * this is the one place a mixin is needed; the camera rig mechanism itself
 * stays mixin-free.</p>
 */
@Environment(EnvType.CLIENT)
@Mixin(EntityRenderDispatcher.class)
public abstract class PanoramaHideLocalPlayerMixin {
    @Inject(
            method = "shouldRender",
            at = @At("HEAD"),
            cancellable = true
    )
    private <T extends Entity> void csgobox$hideLocalPlayerInPanorama(
            T entity, Frustum frustum, double camX, double camY, double camZ,
            CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof CsLookItemScreen screen && screen.isSceneryRigMounted()
                && entity == mc.player) {
            cir.setReturnValue(false);
        }
    }
}
