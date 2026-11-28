package com.reclizer.csgobox.forge_26_2.gui.pip;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;

/**
 * Renders an {@link EntityIcon3DRenderState} into the GUI's per-PIP render
 * target using a full 3D PoseStack — the entity mirror of
 * {@link Icon3DRenderer}, so spawn eggs, armor stands, summon containers and
 * same-id entities spin with exactly the drag feel the item previews use.
 *
 * <p>Point order (PoseStack post-multiplies: code-first runs last on points):
 * {@code translate(-centre)} -&gt; drag rotations -&gt; {@code rotateZ(PI)}.
 * Entity render states are world-space Y-up models while the PIP target
 * renders GUI y-down space (the base ortho's {@code invertY} and the
 * V-inverted blit cancel each other), so the model must be mirrored into the
 * GUI frame or it draws upside-down — vanilla does exactly that with the
 * {@code rotateZ(PI)} heading its drag quaternion
 * ({@code InventoryScreen.renderEntityInInventoryFollowsAngle}); the base
 * renderer's {@code scale(s, s, -s)} only negates Z and never touches Y
 * (2026-11-28 upside-down preview root cause). With the flip outermost the
 * rest pose is vanilla-preview-identical by construction: the preview
 * entities carry vanilla's rest state (fresh non-living yaw, living
 * {@code bodyRot = 180} — see AnimRenderOps' preview factory), and the drag
 * runs in the model's world frame about the re-centred origin — the same
 * frame and pivot the item path uses.</p>
 *
 * <p>The entity itself is submitted through the vanilla
 * {@link EntityRenderDispatcher#submit} state path with a default (identity)
 * camera — preview entities carry vanilla's rest pose (fresh yaw, living
 * bodyRot 180) and stay fully visible (invisible starves LivingEntity
 * renderers; the PIP target has no ground plane, so no shadow pass to
 * suppress).</p>
 *
 * <p>Note: deliberately omits the {@code @OnlyIn(Dist.CLIENT)} annotation;
 * see {@link Icon3DRenderState} for the rationale.</p>
 */
public class EntityIcon3DRenderer extends PictureInPictureRenderer<EntityIcon3DRenderState> {

    @Override
    public Class<EntityIcon3DRenderState> getRenderStateClass() {
        return EntityIcon3DRenderState.class;
    }

    /** Same rationale as {@link Icon3DRenderer#getTranslateY}: origin at the
     *  texture centre, matching the item renderer and the 1.21.1 reference
     *  path. */
    @Override
    protected float getTranslateY(int height, int guiScale) {
        return height / 2.0F;
    }

    @Override
    protected String getTextureLabel() {
        return "csgo-box-entity-3d-icon";
    }

    @Override
    protected void renderToTexture(EntityIcon3DRenderState renderState, PoseStack poseStack, SubmitNodeCollector submitNodeCollector) {
        // Vanilla's vertical flip, applied to points LAST (code-first =
        // outermost rotation): see the class doc for why this is rotateZ(PI)
        // and not a scale — vanilla heads its inventory-preview drag
        // quaternion with this same rotation and leaves the entity's own
        // yaw alone (living only gets bodyRot = 180 on the render state),
        // which is exactly the state the preview factory hands over.
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));

        // User-driven rotation, same XYZ order the item state decomposes the
        // common Quat into (mulPose X, then Y, then Z), with the X and Z
        // angles negated: this path's vanilla flip Rz(PI) conjugates X to -X
        // while the item path's Rx(PI) flip keeps X (and the other way round
        // for Z), so negating those two makes the relative drag identical to
        // the item previews' — Rx(x)·Ry(-y)·Rz(-z) falls out of both flips.
        // Yaw needs no compensation: both flips send Y to -Y (2026-11-28
        // drag-feel parity). Runs on points after the re-centre and before
        // the flip: the model's world frame (Y up), pivoting on the model
        // centre.
        if (renderState.rotXDeg() != 0.0F) {
            poseStack.mulPose(Axis.XP.rotationDegrees(-renderState.rotXDeg()));
        }
        if (renderState.rotYDeg() != 0.0F) {
            poseStack.mulPose(Axis.YP.rotationDegrees(renderState.rotYDeg()));
        }
        if (renderState.rotZDeg() != 0.0F) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(-renderState.rotZDeg()));
        }

        // Re-centre (points-first): entity states stand on y=0, so the
        // vertical centre is the AABB mid; putting it on the posestack origin
        // makes the drag pivot the model centre — the same slot the item
        // path's translate(-centre) fills.
        poseStack.translate(
                -renderState.modelCenterX(),
                -renderState.modelCenterY(),
                -renderState.modelCenterZ());

        // Entity-in-UI lighting (vanilla GuiEntityRenderer's choice).
        Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);

        // 26.2 API: the parent PictureInPictureRenderer owns the
        //    SubmitNodeStorage and calls renderAllFeatures() on the
        //    FeatureRenderDispatcher itself after this method returns.
        //    We just submit into the collector supplied as parameter.
        EntityRenderDispatcher entityDispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        // Identity camera: the preview entity carries vanilla's rest pose
        // (fresh yaw, living bodyRot 180) and faces the viewer through the
        // same state vanilla's inventory preview renders.
        entityDispatcher.submit(renderState.entityRenderState(), new CameraRenderState(),
                0.0D, 0.0D, 0.0D, poseStack, submitNodeCollector);
    }
}
