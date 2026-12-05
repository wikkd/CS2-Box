package com.reclizer.csgobox.fabric_26_1_2.gui.pip;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * Bridges {@code submitModel} entity geometry through the custom-geometry
 * feature path: in the 26.x PIP target the {@code ModelFeatureRenderer}
 * model submits rasterize nothing (first proven on forge_26_2 — 2026-11-29
 * L4: the TNT minecart preview showed its carried TNT block and the
 * painting's quads, but the minecart cart body — like every
 * {@code EntityModel} submit: boats, end crystals, tridents, arrows — stayed
 * invisible), while every path that bypasses that feature renderer draws
 * fine in the same frame (painting custom geometry, item frame block model,
 * carried block model, item quads). The bridge wraps the collector handed to
 * the entity dispatcher and replays each model submit as a
 * {@code submitCustomGeometry} lambda that replicates
 * {@code ModelFeatureRenderer.prepareModel}: same captured pose, sprite
 * wrap, {@code setupAnim}/{@code render} on a scratch pose stack. Every
 * other submit kind passes through untouched; exotic part/decal overlays
 * (sheeted decal, foil, destroy stage — never produced by a preview) are
 * forwarded to the vanilla path.
 *
 * <p>26.1.2 interface shape: {@code submitModelPart} is abstract here, so
 * the bridge converts it the same way ({@link ModelPart#render}); the
 * {@code sheeted}/{@code hasFoil} flags have no preview callers and route
 * to the vanilla implementation.</p>
 *
 * <p><b>Ordered sub-views (2026-11-29 compile fix):</b> {@code order(int)}
 * lives on {@link SubmitNodeCollector}, not on
 * {@link OrderedSubmitNodeCollector}, and the entity path does use it —
 * {@code ThrownTridentRenderer} submits its model through {@code order(0)}
 * and the glint through {@code order(1)}. A raw pass-through would leave
 * tridents invisible while every other entity came back, so {@link #order}
 * wraps the storage's per-order collection in {@link OrderedBridge}, which
 * performs the same replays for ordered submits.</p>
 *
 * <p>Note: deliberately omits the {@code @OnlyIn(Dist.CLIENT)} annotation;
 * see {@link Icon3DRenderState} for the rationale.</p>
 */
public final class PipModelBridge implements SubmitNodeCollector {

    private final SubmitNodeCollector delegate;

    private PipModelBridge(SubmitNodeCollector delegate) {
        this.delegate = delegate;
    }

    public static SubmitNodeCollector bridging(SubmitNodeCollector delegate) {
        return new PipModelBridge(delegate);
    }

    @Override
    public OrderedSubmitNodeCollector order(int order) {
        return new OrderedBridge(this.delegate.order(order));
    }

    @Override
    public <S> void submitModel(
            Model<? super S> model,
            S state,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            int tintedColor,
            @Nullable TextureAtlasSprite sprite,
            int outlineColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay
    ) {
        replayModel(this.delegate, model, state, poseStack, renderType, lightCoords, overlayCoords, tintedColor, sprite, outlineColor, crumblingOverlay);
    }

    @Override
    public void submitModelPart(
            ModelPart modelPart,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            @Nullable TextureAtlasSprite sprite,
            boolean sheeted,
            boolean hasFoil,
            int tintedColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay,
            int outlineColor
    ) {
        replayModelPart(this.delegate, modelPart, poseStack, renderType, lightCoords, overlayCoords, sprite, sheeted, hasFoil, tintedColor, crumblingOverlay, outlineColor);
    }

    @Override
    public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        this.delegate.submitShadow(poseStack, radius, pieces);
    }

    @Override
    public void submitNameTag(
            PoseStack poseStack,
            @Nullable Vec3 nameTagAttachment,
            int offset,
            Component name,
            boolean seeThrough,
            int lightCoords,
            double distanceToCameraSq,
            CameraRenderState camera
    ) {
        this.delegate.submitNameTag(poseStack, nameTagAttachment, offset, name, seeThrough, lightCoords, distanceToCameraSq, camera);
    }

    @Override
    public void submitText(
            PoseStack poseStack,
            float x,
            float y,
            FormattedCharSequence string,
            boolean dropShadow,
            Font.DisplayMode displayMode,
            int lightCoords,
            int color,
            int backgroundColor,
            int outlineColor
    ) {
        this.delegate.submitText(poseStack, x, y, string, dropShadow, displayMode, lightCoords, color, backgroundColor, outlineColor);
    }

    @Override
    public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
        this.delegate.submitFlame(poseStack, renderState, rotation);
    }

    @Override
    public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
        this.delegate.submitLeash(poseStack, leashState);
    }

    @Override
    public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState) {
        this.delegate.submitMovingBlock(poseStack, movingBlockRenderState);
    }

    @Override
    public void submitBlockModel(
            PoseStack poseStack,
            RenderType renderType,
            List<BlockStateModelPart> parts,
            int[] tintLayers,
            int lightCoords,
            int overlayCoords,
            int outlineColor
    ) {
        this.delegate.submitBlockModel(poseStack, renderType, parts, tintLayers, lightCoords, overlayCoords, outlineColor);
    }

    @Override
    public void submitBreakingBlockModel(PoseStack poseStack, BlockStateModel model, long seed, int progress) {
        this.delegate.submitBreakingBlockModel(poseStack, model, seed, progress);
    }

    @Override
    public void submitItem(
            PoseStack poseStack,
            ItemDisplayContext displayContext,
            int lightCoords,
            int overlayCoords,
            int outlineColor,
            int[] tintLayers,
            List<BakedQuad> quads,
            ItemStackRenderState.FoilType foilType
    ) {
        this.delegate.submitItem(poseStack, displayContext, lightCoords, overlayCoords, outlineColor, tintLayers, quads, foilType);
    }

    @Override
    public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer customGeometryRenderer) {
        this.delegate.submitCustomGeometry(poseStack, renderType, customGeometryRenderer);
    }

    @Override
    public void submitParticleGroup(SubmitNodeCollector.ParticleGroupRenderer particleGroupRenderer) {
        this.delegate.submitParticleGroup(particleGroupRenderer);
    }

    /** Shared replay: same capture point as the vanilla model submit
     *  ({@code SubmitNodeCollection.submitModel} copies
     *  {@code poseStack.last()}), replayed through the proven
     *  custom-geometry feature path. The destroy-stage overlay keeps the
     *  vanilla path — its crumbling plumbing is feature-renderer internal
     *  and no preview produces one. */
    private static <S> void replayModel(
            OrderedSubmitNodeCollector target,
            Model<? super S> model,
            S state,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            int tintedColor,
            @Nullable TextureAtlasSprite sprite,
            int outlineColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay
    ) {
        if (crumblingOverlay != null) {
            target.submitModel(model, state, poseStack, renderType, lightCoords, overlayCoords, tintedColor, sprite, outlineColor, crumblingOverlay);
            return;
        }
        PoseStack.Pose pose = poseStack.last().copy();
        target.submitCustomGeometry(poseStack, renderType, (poseArg, buffer) -> {
            VertexConsumer wrapped = sprite != null ? sprite.wrap(buffer) : buffer;
            PoseStack frame = new PoseStack();
            frame.last().set(pose);
            model.setupAnim(state);
            model.renderToBuffer(frame, wrapped, lightCoords, overlayCoords, tintedColor);
        });
    }

    /** Part replay ({@code submitModelPart} is its own feature path in
     *  26.1.2). Decal/foil/destroy plumbing lives in the part feature
     *  renderer; no preview produces these — keep the vanilla path. */
    private static void replayModelPart(
            OrderedSubmitNodeCollector target,
            ModelPart modelPart,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            @Nullable TextureAtlasSprite sprite,
            boolean sheeted,
            boolean hasFoil,
            int tintedColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay,
            int outlineColor
    ) {
        if (sheeted || hasFoil || crumblingOverlay != null) {
            target.submitModelPart(modelPart, poseStack, renderType, lightCoords, overlayCoords, sprite, sheeted, hasFoil, tintedColor, crumblingOverlay, outlineColor);
            return;
        }
        PoseStack.Pose pose = poseStack.last().copy();
        target.submitCustomGeometry(poseStack, renderType, (poseArg, buffer) -> {
            VertexConsumer wrapped = sprite != null ? sprite.wrap(buffer) : buffer;
            PoseStack frame = new PoseStack();
            frame.last().set(pose);
            modelPart.render(frame, wrapped, lightCoords, overlayCoords, tintedColor);
        });
    }

    /** Bridged view of one {@code order(n)} bucket: forwards every submit
     *  kind and replays model/part submits exactly like the top-level bridge
     *  (trident threads its model through here). */
    private static final class OrderedBridge implements OrderedSubmitNodeCollector {

        private final OrderedSubmitNodeCollector delegate;

        private OrderedBridge(OrderedSubmitNodeCollector delegate) {
            this.delegate = delegate;
        }

        @Override
        public <S> void submitModel(
                Model<? super S> model,
                S state,
                PoseStack poseStack,
                RenderType renderType,
                int lightCoords,
                int overlayCoords,
                int tintedColor,
                @Nullable TextureAtlasSprite sprite,
                int outlineColor,
                ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay
        ) {
            replayModel(this.delegate, model, state, poseStack, renderType, lightCoords, overlayCoords, tintedColor, sprite, outlineColor, crumblingOverlay);
        }

        @Override
        public void submitModelPart(
                ModelPart modelPart,
                PoseStack poseStack,
                RenderType renderType,
                int lightCoords,
                int overlayCoords,
                @Nullable TextureAtlasSprite sprite,
                boolean sheeted,
                boolean hasFoil,
                int tintedColor,
                ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay,
                int outlineColor
        ) {
            replayModelPart(this.delegate, modelPart, poseStack, renderType, lightCoords, overlayCoords, sprite, sheeted, hasFoil, tintedColor, crumblingOverlay, outlineColor);
        }

        @Override
        public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
            this.delegate.submitShadow(poseStack, radius, pieces);
        }

        @Override
        public void submitNameTag(
                PoseStack poseStack,
                @Nullable Vec3 nameTagAttachment,
                int offset,
                Component name,
                boolean seeThrough,
                int lightCoords,
                double distanceToCameraSq,
                CameraRenderState camera
        ) {
            this.delegate.submitNameTag(poseStack, nameTagAttachment, offset, name, seeThrough, lightCoords, distanceToCameraSq, camera);
        }

        @Override
        public void submitText(
                PoseStack poseStack,
                float x,
                float y,
                FormattedCharSequence string,
                boolean dropShadow,
                Font.DisplayMode displayMode,
                int lightCoords,
                int color,
                int backgroundColor,
                int outlineColor
        ) {
            this.delegate.submitText(poseStack, x, y, string, dropShadow, displayMode, lightCoords, color, backgroundColor, outlineColor);
        }

        @Override
        public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
            this.delegate.submitFlame(poseStack, renderState, rotation);
        }

        @Override
        public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
            this.delegate.submitLeash(poseStack, leashState);
        }

        @Override
        public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState) {
            this.delegate.submitMovingBlock(poseStack, movingBlockRenderState);
        }

        @Override
        public void submitBlockModel(
                PoseStack poseStack,
                RenderType renderType,
                List<BlockStateModelPart> parts,
                int[] tintLayers,
                int lightCoords,
                int overlayCoords,
                int outlineColor
        ) {
            this.delegate.submitBlockModel(poseStack, renderType, parts, tintLayers, lightCoords, overlayCoords, outlineColor);
        }

        @Override
        public void submitBreakingBlockModel(PoseStack poseStack, BlockStateModel model, long seed, int progress) {
            this.delegate.submitBreakingBlockModel(poseStack, model, seed, progress);
        }

        @Override
        public void submitItem(
                PoseStack poseStack,
                ItemDisplayContext displayContext,
                int lightCoords,
                int overlayCoords,
                int outlineColor,
                int[] tintLayers,
                List<BakedQuad> quads,
                ItemStackRenderState.FoilType foilType
        ) {
            this.delegate.submitItem(poseStack, displayContext, lightCoords, overlayCoords, outlineColor, tintLayers, quads, foilType);
        }

        @Override
        public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer customGeometryRenderer) {
            this.delegate.submitCustomGeometry(poseStack, renderType, customGeometryRenderer);
        }

        @Override
        public void submitParticleGroup(SubmitNodeCollector.ParticleGroupRenderer particleGroupRenderer) {
            this.delegate.submitParticleGroup(particleGroupRenderer);
        }
    }
}