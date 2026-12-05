package com.reclizer.csgobox.fabric_26_1_2.gui.pip;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.reclizer.csgobox.utils.Quat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Renders an {@link EntityIcon3DRenderState} into the GUI's per-PIP render
 * target using a full 3D PoseStack — the entity mirror of
 * {@link Icon3DRenderer}, so spawn eggs, armor stands, summon containers and
 * same-id entities spin with exactly the drag feel the item previews use.
 *
 * <p>Point order (PoseStack post-multiplies: code-first runs last on points):
 * {@code translate(-centre)} -&gt; drag rotation -&gt; {@code rotateZ(PI)}.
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
 */
public class EntityIcon3DRenderer extends PictureInPictureRenderer<EntityIcon3DRenderState> {

    /** One-shot guard for the temporary [inspect-pip] probe line. */
    private static final java.util.Set<String> PIP_LOGGED = new java.util.HashSet<>();


    public EntityIcon3DRenderer(MultiBufferSource.BufferSource bufferSource) {
        super(bufferSource);
    }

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
    protected void renderToTexture(EntityIcon3DRenderState renderState, PoseStack poseStack) {
        // TEMPORARY inspect-route probe (strip with AnimRenderOps's set).
        if (PIP_LOGGED.add(renderState.entityRenderState().getClass().getSimpleName())) {
            com.reclizer.csgobox.fabric_26_1_2.CsgoBox.LOGGER.info(
                    "[inspect-pip] entity PIP render for {}", renderState.entityRenderState().getClass().getSimpleName());
        }
        // Vanilla's vertical flip, applied to points LAST (code-first =
        // outermost rotation): see the class doc for why this is rotateZ(PI)
        // and not a scale — vanilla heads its inventory-preview drag
        // quaternion with this same rotation and leaves the entity's own
        // yaw alone (living only gets bodyRot = 180 on the render state),
        // which is exactly the state the preview factory hands over.
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));

        // User-driven rotation (the state ferries the common Quat), same
        // outermost-flip slot as the forge euler variant: the drag runs on
        // points after the re-centre and before the flip, in the model's
        // world frame (Y up), pivoting on the model centre. The Quat's X and
        // Z components are negated (a Ry(PI) conjugation): this path's
        // vanilla flip Rz(PI) conjugates X to -X while the item path's
        // Rx(PI) flip keeps X (and the other way round for Z), so negating
        // those two makes the relative drag identical to the item previews'
        // — yaw needs no compensation, both flips send Y to -Y (2026-11-28
        // drag-feel parity).
        Quat q = renderState.rotation();
        poseStack.mulPose(new Quaternionf(-q.x(), q.y(), -q.z(), q.w()).normalize());

        // Re-centre (points-first): entity states stand on y=0, so the
        // vertical centre is the AABB mid; putting it on the posestack origin
        // makes the drag pivot the model centre — the same slot the item
        // path's translate(-centre) fills.
        poseStack.translate(
                -renderState.modelCenterX(),
                -renderState.modelCenterY(),
                -renderState.modelCenterZ());

        // Rest yaw (2026-11-29, see the state's field doc): a half turn of
        // the entity itself about its vertical centre axis, inside the
        // re-centred frame (the drag above runs on points before this, so
        // the drag feel is unchanged). The PIP ortho's y flip inverts the
        // window winding once and the vanilla Rz(PI) + the base's negative
        // z scale leave the net determinant negative, so a cull-on quad
        // that geometrically faces the camera still loses the cull to its
        // opposite face — the fresh SOUTH painting showed its planks back.
        // Turning the painting around puts the artwork quad on the winning
        // side of the cull while it keeps facing the camera.
        if (renderState.restYawDeg() != 0.0F) {
            poseStack.mulPose(Axis.YP.rotationDegrees(renderState.restYawDeg()));
        }

        // Entity-in-UI lighting (vanilla GuiEntityRenderer's choice).
        Minecraft.getInstance().gameRenderer.getLighting()
                .setupFor(Lighting.Entry.ENTITY_IN_UI);

        FeatureRenderDispatcher dispatcher =
                Minecraft.getInstance().gameRenderer.getFeatureRenderDispatcher();
        EntityRenderDispatcher entityDispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        // Identity camera: the preview entity carries vanilla's rest pose
        // (fresh yaw, living bodyRot 180) and faces the viewer through the
        // same state vanilla's inventory preview renders. The storage is
        // bridged so entity models reach the custom-geometry feature path
        // (model submits rasterize nothing in this PIP target — see
        // PipModelBridge).
        entityDispatcher.submit(renderState.entityRenderState(), new CameraRenderState(),
                0.0D, 0.0D, 0.0D, poseStack, PipModelBridge.bridging(dispatcher.getSubmitNodeStorage()));
        dispatcher.renderAllFeatures();
    }
}
