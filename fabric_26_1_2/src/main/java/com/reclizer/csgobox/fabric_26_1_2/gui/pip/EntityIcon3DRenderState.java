package com.reclizer.csgobox.fabric_26_1_2.gui.pip;

import com.reclizer.csgobox.utils.Quat;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.jspecify.annotations.Nullable;

/**
 * Custom PIP render state carrying a pre-extracted {@link EntityRenderState}
 * plus the drag rotation/scale settings — the entity mirror of
 * {@link Icon3DRenderState} (spawn eggs, armor stands, summon containers,
 * same-id entities).
 *
 * <p>The rotation field carries the common drag {@link Quat} (user drag +
 * rest pose composed at the dispatch layer) and the renderer consumes it
 * directly — NeoForge's {@code PoseStack.mulPose} takes JOML quaternions, so
 * unlike the forge euler-record variant there is no decomposition here. A
 * dedicated renderer is used instead of vanilla's GuiEntityRenderer so the
 * drag shares the item path's plumbing; the vertical flip itself follows
 * vanilla's {@code rotateZ(PI)} recipe (see {@link EntityIcon3DRenderer}).</p>
 *
 * <p><b>{@code restYawDeg} (2026-11-29):</b> an entity-relative half turn
 * applied inside the re-centred frame, before the entity submit. The PIP
 * chain composes to a negative determinant against the in-world winding
 * (the base {@code scale(s, s, -s)} plus the vanilla {@code rotateZ(PI)}
 * heading and the ortho's y flip), which for a cull-on render type pits the
 * entity's geometric front against the back-face cull and lets its opposite
 * face win: a fresh SOUTH painting showed its planks back instead of the
 * artwork (2026-11-29 forge_26_2 L4 — pre/post pixel-identical, the flip is
 * a visual no-op for that quad layout). Callers pass {@code 180} to turn
 * such an entity around (painting — the artwork then wins the cull while
 * still facing the camera); {@code entityCutout} models don't need it (the
 * 26.x entity cutout pipeline runs with culling disabled) and living
 * previews keep the vanilla {@code bodyRot = 180} recipe, so both stay at
 * {@code 0}.</p>
 *
 * <p><b>Render-rect sizing contract (2026-11-28):</b> {@code targetPixelSize}
 * is the visible preview square the model is fitted to, while {@code x0..y1}
 * is a deliberately <em>padded</em> rectangle (callers add
 * {@code targetPixelSize / 4} per side). Vanilla's
 * {@code PictureInPictureRenderer.prepare} sizes the render target from
 * {@code x0..y1} and hard-clips the 3D render at the target edges, so the pad
 * is the only drag headroom: a diagonal drag projects the model up to its
 * bounding-box space diagonal (~1.7&times; span), far past the 1.22&times;
 * room a square-sized target leaves at the 0.82 fit (2026-11-28 "preview
 * square still hard-clipped" — growing the square alone cannot fix this
 * because the auto-fit scales the model up with it). The pad is invisible:
 * the target is cleared transparent ({@code GuiRenderer.CLEAR_COLOR}) and
 * blitted through the premultiplied-alpha GUI pipeline with no scissor, so
 * extremities just overlap the surrounding UI at extreme angles exactly like
 * the legacy direct-render previews.</p>
 */
public record EntityIcon3DRenderState(
        EntityRenderState entityRenderState,
        Quat rotation,
        float targetPixelSize,
        float modelSpan,
        float modelCenterX,
        float modelCenterY,
        float modelCenterZ,
        float restYawDeg,
        int x0,
        int y0,
        int x1,
        int y1
) implements PictureInPictureRenderState {

    /** Fits the model's largest axis into {@code targetPixelSize} — the
     *  visible preview square the callers pass — with a small margin. The
     *  render rect (x0..y1) is deliberately larger than that square (see the
     *  class doc): the fit is measured against the square so the rest pose
     *  keeps its size while the rotated projection spends the pad as drag
     *  headroom. */
    @Override
    public float scale() {
        return targetPixelSize * 0.82F / Math.max(0.01F, modelSpan);
    }

    @Override
    public @Nullable ScreenRectangle scissorArea() {
        // No scissor: clipping the blit back to the visible square would
        // re-create the hard cut the padded render rect exists to prevent.
        // The PIP target is cleared transparent (GuiRenderer.CLEAR_COLOR)
        // and blitted through the premultiplied-alpha GUI pipeline, so the
        // padding paints nothing — extremities simply overlap the surrounding
        // UI at extreme drag angles, exactly like the legacy direct-render
        // previews (baseline behaviour: overflow freely, never clipped).
        return null;
    }

    @Override
    public @Nullable ScreenRectangle bounds() {
        return new ScreenRectangle(x0, y0, x1 - x0, y1 - y0);
    }
}
