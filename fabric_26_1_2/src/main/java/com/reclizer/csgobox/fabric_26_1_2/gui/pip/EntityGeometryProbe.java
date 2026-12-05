package com.reclizer.csgobox.fabric_26_1_2.gui.pip;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * Measures the geometry an entity actually submits, once per entity type.
 *
 * <p><b>Why (2026-11-29 "Immersive Aircraft hard clipping"):</b> the entity
 * preview fits the model to its entity AABB and pads the render target by a
 * quarter square per side. That is enough for vanilla renderers, whose
 * models roughly match their collision boxes, but not for modded vehicles:
 * Immersive Aircraft's quadrocopter AABB is 1.5 blocks while the BB model is
 * 3.5 blocks wide (gyrodyne 5, warship 13), so the model is projected far
 * past the 1.5x target and hard-clipped at its edge. No fixed pad can cover
 * an arbitrary model/AABB mismatch, and the render state exposes no model
 * bounds, so the geometry is measured directly.</p>
 *
 * <p><b>How:</b> re-submit the already-extracted render state through the
 * model bridge on an identity pose stack — the dispatcher's own translate is
 * zero, so every submitted vertex lands in model space — with a collector
 * that executes custom geometry immediately into an extent-recording
 * consumer instead of deferring it to the feature pass. The bridge turns
 * model submits into custom geometry, so both vanilla models and modded
 * custom-geometry renderers (Immersive Aircraft records its BB model into a
 * deferred buffer and submits it as custom geometry) are covered. The result
 * is cached per entity type and cleared with the model caches on resource
 * reloads.</p>
 *
 * <p>Runs at most once per entity type (subsequent previews hit the cache),
 * and only feeds the fit when the measured span clearly exceeds the AABB
 * stand-in — the hand-tuned per-renderer corrections stay in charge for the
 * vanilla previews that already passed L4.</p>
 */
public final class EntityGeometryProbe {

    /** Measured model-space bounds per entity type id. */
    private static final Map<String, AABB> MEASURED = new HashMap<>();

    /** Types whose probe produced no usable geometry — never retried until
     *  the next model-cache clear (renderers that submit nothing through
     *  custom geometry, e.g. billboard-only preview states). */
    private static final Set<String> UNMEASURABLE = new HashSet<>();

    private EntityGeometryProbe() {
    }

    /** Drops every measurement (resource reloads rebake entity models). */
    public static void clear() {
        MEASURED.clear();
        UNMEASURABLE.clear();
    }

    /** The measured model-space bounds of {@code state}'s entity type, or
     *  null when the renderer submits no measurable custom geometry. */
    public static @Nullable AABB measure(EntityRenderDispatcher dispatcher, EntityRenderState state) {
        String key = BuiltInRegistries.ENTITY_TYPE.getKey(state.entityType).toString();
        AABB cached = MEASURED.get(key);
        if (cached != null) {
            return cached;
        }
        if (UNMEASURABLE.contains(key)) {
            return null;
        }
        try {
            ExtentConsumer consumer = new ExtentConsumer();
            SubmitNodeCollector probe = PipModelBridge.bridging(new RecordingCollector(consumer));
            dispatcher.submit(state, new CameraRenderState(), 0.0D, 0.0D, 0.0D, new PoseStack(), probe);
            AABB box = consumer.bounds();
            if (box == null) {
                UNMEASURABLE.add(key);
            } else {
                MEASURED.put(key, box);
            }
            return box;
        } catch (Throwable t) {
            UNMEASURABLE.add(key);
            return null;
        }
    }

    /** Executes submitted custom geometry against the extent consumer right
     *  away; every other submit kind is inert for a measurement pass. The
     *  model bridge routes model/part submits here as custom geometry, so no
     *  model-specific override is needed. */
    private static final class RecordingCollector implements SubmitNodeCollector {

        private final ExtentConsumer consumer;

        private RecordingCollector(ExtentConsumer consumer) {
            this.consumer = consumer;
        }

        @Override
        public OrderedSubmitNodeCollector order(int order) {
            // Order buckets only sequence the real feature pass; a probe has
            // no ordering semantics, so every bucket records into the same
            // extents (trident threads its model through order(0)).
            return this;
        }

        @Override
        public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer customGeometryRenderer) {
            customGeometryRenderer.render(poseStack.last().copy(), this.consumer);
        }

        @Override
        public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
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
        }

        @Override
        public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
        }

        @Override
        public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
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
        }

        @Override
        public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState) {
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
        }

        @Override
        public void submitBreakingBlockModel(PoseStack poseStack, BlockStateModel model, long seed, int progress) {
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
        }

        @Override
        public void submitParticleGroup(SubmitNodeCollector.ParticleGroupRenderer particleGroupRenderer) {
        }
    }

    /** Records every emitted vertex position and ignores all other vertex
     *  attributes. The interface's default pose overloads funnel through
     *  {@link #addVertex(float, float, float)} after applying the pose, so
     *  the recorded points are exactly what the real render would draw. */
    private static final class ExtentConsumer implements VertexConsumer {

        private double minX = Double.POSITIVE_INFINITY;
        private double minY = Double.POSITIVE_INFINITY;
        private double minZ = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxY = Double.NEGATIVE_INFINITY;
        private double maxZ = Double.NEGATIVE_INFINITY;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z)) {
                this.minX = Math.min(this.minX, x);
                this.minY = Math.min(this.minY, y);
                this.minZ = Math.min(this.minZ, z);
                this.maxX = Math.max(this.maxX, x);
                this.maxY = Math.max(this.maxY, y);
                this.maxZ = Math.max(this.maxZ, z);
            }
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int color) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            return this;
        }

        private @Nullable AABB bounds() {
            if (this.minX > this.maxX) {
                return null;
            }
            return new AABB(this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ);
        }
    }
}