package com.reclizer.csgobox.forge_1_18_2.utils;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.reclizer.csgobox.utils.Quat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.SpellcasterIllager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import com.mojang.math.Matrix4f;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;
import com.mojang.math.Vector4f;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import org.slf4j.Logger;

import it.unimi.dsi.fastutil.floats.FloatArrayList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Single per-platform adaptation point for animation rendering primitives.
 * 1.18.2 edition: MC has no GuiGraphics — everything is PoseStack-based, and
 * the model-view stack is a PoseStack (pushPose/mulPoseMatrix) instead of the
 * 1.20.1+ Matrix4fStack. era: legacy
 *
 * <p>1.18.2 notes: menu blur does not exist yet ({@link #renderBlurredBackground}
 * is a no-op); TACZ gun 3D render branches are not ported (TACZ 1.1.4's client
 * model API differs from 1.1.8 — box stacks fall back to the vanilla path,
 * identical to every platform without TACZ); scissor uses RenderSystem with
 * explicit GUI-to-framebuffer coordinate conversion.</p>
 */
public final class AnimRenderOps extends net.minecraft.client.gui.GuiComponent {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Set once the first supports3D() call has logged the render environment. */
    private static boolean logged3DEnvironment;
    private static final PoseStack REUSABLE_POSE_STACK = new PoseStack();
    private static final Quaternion SCRATCH_QUAT = new Quaternion(0, 0, 0, 1);
    private static final Object NO_CENTER = new Object();
    private static final float PREVIEW_FILL = 0.82F;

    private record ModelBounds(Vector3f center, float span) {
    }

    private static final Map<BakedModel, Object> ITEM_MODEL_BOUNDS = new WeakHashMap<>();

    private AnimRenderOps() {
    }

    /** Immediate-mode blit: 1.18.2 has no texture-carrying blit — bind first. */
    public static void blitTextured(PoseStack pose, ResourceLocation tex, int x, int y, int w, int h) {
        RenderSystem.setShaderTexture(0, tex);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
        blit(pose, x, y, w, h, 0F, 0F, w, h, w, h);
    }

    public static void blitTextured(PoseStack pose, ResourceLocation tex, int x, int y, int w, int h, int texW, int texH) {
        RenderSystem.setShaderTexture(0, tex);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
        blit(pose, x, y, w, h, 0F, 0F, texW, texH, texW, texH);
    }

    public static void blitTextured(PoseStack pose, ResourceLocation tex, int x, int y, int w, int h,
                                    int u, int v, int uw, int vh, int texW, int texH, int tint) {
        RenderSystem.setShaderTexture(0, tex);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
        RenderSystem.setShaderColor(((tint >> 16) & 0xFF) / 255F,
                ((tint >> 8) & 0xFF) / 255F, (tint & 0xFF) / 255F, ((tint >> 24) & 0xFF) / 255F);
        blit(pose, x, y, w, h, u, v, uw, vh, texW, texH);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    /** 1.18.2 has no GuiGraphics.enableScissor — convert GUI coords to the
     *  framebuffer window ourselves (GUI y grows down, GL y grows up). */
    /** 1.18.2: GuiComponent.fillGradient is protected — the facade re-exposes
     *  it under a distinct name (inherited via the GuiComponent base class). */
    public static void fillGradientOp(PoseStack pose, int x0, int y0, int x1, int y1, int c0, int c1) {
        fillGradient(pose, x0, y0, x1, y1, c0, c1, 0);
    }

    public static void scissor(PoseStack pose, int x, int y, int w, int h) {
        Window window = Minecraft.getInstance().getWindow();
        double scale = window.getGuiScale();
        int fbY = window.getHeight() - (int) Math.round((y + h) * scale);
        RenderSystem.enableScissor(
                (int) Math.round(x * scale), fbY,
                (int) Math.round(w * scale), (int) Math.round(h * scale));
    }

    public static void scissorDisable(PoseStack pose) {
        RenderSystem.disableScissor();
    }

    public static void setBlendNormal(PoseStack pose) {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
    }

    /** 1.18.2 renders in immediate mode — nothing to flush. */
    public static void flush(PoseStack pose) {
    }

    /** Clears the depth buffer so UI drawn after a 3D preview paints over
     *  it: in-frame 3D previews write real depth (z>0), and every later
     *  z=0 fill/text fails the depth test against those pixels (2026-11-19
     *  terminal report: the tilted offer item covered the wear bar and the
     *  inspect capsule). 1.18.2's flat fills draw immediately, but the item
     *  preview paths go through the shared buffer source — end it first so
     *  the clear lands between the preview's pixels and the overlay. */
    public static void clearDepth(PoseStack pose) {
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        RenderSystem.clear(GlConst.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** MC 1.18.2 has no menu blur (added in 1.20.2+) — silent no-op. */
    public static void renderBlurredBackground(PoseStack pose) {
    }

    /** 2D item icon centred at (x, y), scaled (16px per block unit). */
    public static void renderItem2D(LivingEntity entity, PoseStack pose, ItemStack stack, float x, float y, float scale) {
        BakedModel model = Minecraft.getInstance().getItemRenderer()
                .getModel(stack, entity.level, entity, 0);
        pose.pushPose();
        pose.translate(x, y, 2F);
        pose.translate(8.0F * scale, 8.0F * scale, 0.0F);
        // Depth restored (v1_21_1 renderItem2DFlat carries the full note): a
        // Z scale of 0 collapsed every face onto one depth plane, so hollow
        // open-front models baked their backplate over the front shelving.
        // Z=1 keeps a thin slab around the z=2 layer — card fills (z=0) stay
        // under the icon, big 3D previews (z=100+) stay over it.
        pose.scale(1.0F, -1.0F, 1F);
        pose.scale(16.0F * scale, 16.0F * scale, 1F);
        MultiBufferSource.BufferSource bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
        boolean flat = !model.usesBlockLight();
        if (flat) Lighting.setupForFlatItems();
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        modelViewStack.mulPoseMatrix(pose.last().pose());
        RenderSystem.applyModelViewMatrix();
        PoseStack renderStack = REUSABLE_POSE_STACK;
        renderStack.setIdentity();
        Minecraft.getInstance().getItemRenderer().render(stack,
                ItemTransforms.TransformType.GUI, false,
                renderStack, bufferSource, 15728880, OverlayTexture.NO_OVERLAY, model);
        bufferSource.endBatch();
        RenderSystem.enableDepthTest();
        if (flat) Lighting.setupFor3DItems();
        pose.popPose();
        modelViewStack.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /** 3D rotating item preview (drag-to-rotate). */
    public static void renderItem3D(PoseStack pose, ItemStack item, LivingEntity player,
                                    int cx, int cy, Quat rotation, float scale) {
        if (item == null || item.isEmpty() || player == null) return;
        // Shader-mod fallback (Iris/Oculus): degrade 3D previews to the 2D icon
        // (see docs/SHADER-COMPAT.md).
        if (!supports3D()) {
            renderItem2D(player, pose, item, cx, cy, scale);
            return;
        }
        // Vanilla + modded spawn eggs: the egg's mob model via the shared
        // entity preview path (the egg's EntityTag variant is re-applied
        // every frame, so sheep colours / villager professions render like
        // the spawned mob).
        if (item.getItem() instanceof SpawnEggItem) {
            EntityType<?> eggType = null;
            try {
                // 1.18.2 getType reads the egg's EntityTag directly (null =
                // the egg item's default mob).
                eggType = ((SpawnEggItem) item.getItem()).getType(spawnEntityTag(item));
            } catch (Throwable t) {
                eggType = null;
            }
            if (eggType != null) {
                renderEntityPreviewForType(pose, item, player, cx, cy, rotation, scale, eggType, spawnEntityTag(item));
                return;
            }
        }
        // Armor pieces: humanoid slots on the shared preview player — the
        // worn model lives in the humanoid armor layers on the player
        // renderer (2026-11-27: replaced the retired invisible armor stand;
        // mod armors registered as player layers now come along).
        if (item.getItem() instanceof ArmorItem) {
            renderArmorPlayerPreview(pose, item, player, cx, cy, rotation, scale);
            return;
        }
        // Generic summon-container convention: any item whose
        // tag.BlockEntityTag carries a resolvable EntityType string (the SBW
        // summon-crate shape; SBW itself has no 1.18.2 build per the
        // mod-version matrix, but the convention stays generic).
        EntityType<?> summon = summonContainerEntityType(item);
        if (summon != null) {
            renderEntityPreviewForType(pose, item, player, cx, cy, rotation, scale, summon, null);
            return;
        }
        // TACZ items (guns / ammo / attachments, all builtin/entity BEWLR):
        // render the bedrock model directly — TACZ's own renderers draw
        // through the global bufferSource, so the generic BEWLR reroute's
        // probe sees nothing and the items drew at native model scale
        // (2026-11-27 L4 report, same failure the 1.20.1 strategy fixed).
        if (renderTaczPreview(pose, item, player, cx, cy, rotation, scale)) {
            return;
        }
        BakedModel model = Minecraft.getInstance().getItemRenderer()
                .getModel(item, player.level, player, 0);
        // Block-backed flat sprites (mod food plates and the like): the item
        // model is a generated plane while the real 3D form only exists on
        // the placed block, so the preview renders the block's model instead.
        BakedModel renderModel = blockBackedModel(item, model);
        // Same-id entity convention (generic, no per-mod code): a flat-sprite
        // item whose registry id is also an entity type draws the entity —
        // vanilla kin (minecarts, armor stand, end crystal, item frames,
        // painting, trident) and modded summonables. Food items never match:
        // raw food ids collide with their animal entities and the item is
        // the truth there.
        if (renderModel == model && isFlatSpriteModel(model)) {
            EntityType<?> convention = conventionEntityType(item);
            if (convention != null) {
                renderEntityPreviewForType(pose, item, player, cx, cy, rotation, scale, convention, null);
                return;
            }
        }
        float fitScale = fitScaleFor(itemModelSpan(renderModel), scale);
        pose.pushPose();
        pose.translate(cx, cy, 100.0F);
        pose.translate(8.0F * scale, 8.0F * scale, 0.0F);
        pose.scale(1.0F, -1.0F, 1.0F);
        // 1.18.2 Quaternion has no value accessors — normalize via the common
        // Quat components before constructing the Mojang instance.
        float qx = rotation.x(), qy = rotation.y(), qz = rotation.z(), qw = rotation.w();
        float qlen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qlen > 1.0E-6F) {
            qx /= qlen; qy /= qlen; qz /= qlen; qw /= qlen;
        }
        pose.mulPose(new Quaternion(qx, qy, qz, qw));
        Lighting.setupForEntityInInventory();
        pose.scale(16.0F * fitScale, 16.0F * fitScale, 16.0F * fitScale);
        Vector3f center = previewPivot(renderModel, renderModel != model);
        if (center != null) {
            pose.translate(-center.x(), -center.y(), -center.z());
        }
        MultiBufferSource.BufferSource bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
        boolean flat = !renderModel.usesBlockLight();
        if (flat) Lighting.setupForFlatItems();
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        modelViewStack.mulPoseMatrix(pose.last().pose());
        RenderSystem.applyModelViewMatrix();
        PoseStack renderStack = REUSABLE_POSE_STACK;
        renderStack.setIdentity();
        // GUI is the only preview perspective: the 2026-11-14 display-probe
        // (render FIXED when the model defines display.fixed) was withdrawn
        // after L4 — hand-made Blockbench exports (our box/terminal) and
        // every block.json chain carry display.fixed for item frames, so the
        // probe flipped them to the frame perspective, oversized and
        // unrotated. Frame context stays with the dedicated strategy branches
        // (SBW gun, BEWLR reroute), which probe in the context they render.
        Minecraft.getInstance().getItemRenderer().render(item,
                ItemTransforms.TransformType.GUI, false,
                renderStack, bufferSource, 15728880, OverlayTexture.NO_OVERLAY, renderModel);
        bufferSource.endBatch();
        RenderSystem.enableDepthTest();
        if (flat) Lighting.setupFor3DItems();
        pose.popPose();
        modelViewStack.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    private static Vector3f itemModelCenter(BakedModel model) {
        return modelBounds(model).center();
    }

    private static float itemModelSpan(BakedModel model) {
        return modelBounds(model).span();
    }

    /** Pivot policy of the default 3D path, by measured model kind:
     *  block-backed previews (mod food plates) pivot on the base-footprint
     *  cuboid ({@link #blockBackedCenter}), generated-sprite slabs pivot on
     *  the vanilla slab's own cuboid centre ({@link #spriteCenter}), and
     *  real 3D models keep the vertex median ({@link #itemModelCenter}).
     *  Null when the model has no measurable geometry. */
    private static Vector3f previewPivot(BakedModel model, boolean blockBacked) {
        if (blockBacked) {
            return blockBackedCenter(model);
        }
        if (isFlatSpriteModel(model)) {
            return spriteCenter(model);
        }
        return itemModelCenter(model);
    }

    /** Pivot of a generated-sprite slab. The vanilla extrusion is the FULL
     *  0..1 plate — front/back span the whole canvas (transparent texels are
     *  simply not drawn) and the side quads sit on the silhouette — so the
     *  slab's own cuboid centre is the constant cube centre (0.5, 0.5, 0.5)
     *  regardless of the sprite, mapped through the same renderer matrix as
     *  every other pivot. Vertex statistics are wrong here: the side quads
     *  sit on the silhouette, so their counts skew the per-axis medians off
     *  the visual centre (offline span simulation, 2026-11-14:
     *  create:electron_tube lands 6 px above the sprite centre). The cube
     *  centre is also the vanilla-consistent pivot — it keeps the sprite at
     *  its icon position instead of re-centring the opaque pixels. */
    private static Vector3f spriteCenter(BakedModel model) {
        Vector3f center = new Vector3f(0.5F, 0.5F, 0.5F);
        transformPoint(guiRenderMatrix(model), center);
        return center;
    }

    /** Per-model cache of {@link #blockBackedCenter} pivots — the cuboid
     *  rule needs a full vertex pass, computed once per baked block model
     *  (same lifetime model as {@link #ITEM_MODEL_BOUNDS}). */
    private static final Map<BakedModel, Object> BLOCK_BACKED_CENTERS = new WeakHashMap<>();

    /** Base-layer membership bound for {@link #blockBackedCenter}: the
     *  lowest vertex plane is exact in the baked quads, so the epsilon only
     *  absorbs float noise. */
    private static final float BASE_LAYER_EPSILON = 1.0E-3F;

    /** Pivot of a block-backed preview (mod food plates and the like): the
     *  model body is a complex food pile whose vertex statistics swing with
     *  the serving, but the base is a fixed-size plate — so the pivot is the
     *  centre of the bounding cuboid: X/Z from the base layer's footprint
     *  (the vertices at the lowest Y), Y from the midpoint of the full
     *  height. Vertex medians land inside the food pile (offline bake of
     *  kaleidoscope_cookery:zongzi_plate servings=4: 16 rotated food cubes
     *  contribute 384 vertices against the plate's 24, dragging the median
     *  ~1.5 px off the plate centre); the cuboid rides on the plate
     *  regardless of the food arrangement. Raw-space measure mapped through
     *  the same renderer matrix as {@link #modelBounds}; cached per model.
     *  Per axis, the footprint yields to the full-extent midpoint when the
     *  base covers under half that axis's extent (contact line: tavern
     *  stepladder/tap/brass_heart/holder, 2.6-7.4 px skew) or sits over
     *  1.5 px off it (overhang the base cannot represent:
     *  clay_pot_milk_tea, cold_roasted_meat); plates keep the footprint
     *  rule unchanged. */
    private static Vector3f blockBackedCenter(BakedModel model) {
        Object cached = BLOCK_BACKED_CENTERS.get(model);
        if (cached instanceof Vector3f center) {
            return center;
        }
        if (cached == NO_CENTER) {
            return null;
        }
        FloatArrayList xs = new FloatArrayList();
        FloatArrayList ys = new FloatArrayList();
        FloatArrayList zs = new FloatArrayList();
        collectRawVertices(model, xs, ys, zs);
        if (xs.isEmpty()) {
            BLOCK_BACKED_CENTERS.put(model, NO_CENTER);
            return null;
        }
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < ys.size(); i++) {
            float x = xs.getFloat(i);
            float y = ys.getFloat(i);
            float z = zs.getFloat(i);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        float baseMinX = Float.MAX_VALUE, baseMaxX = -Float.MAX_VALUE;
        float baseMinZ = Float.MAX_VALUE, baseMaxZ = -Float.MAX_VALUE;
        for (int i = 0; i < ys.size(); i++) {
            if (ys.getFloat(i) <= minY + BASE_LAYER_EPSILON) {
                baseMinX = Math.min(baseMinX, xs.getFloat(i));
                baseMaxX = Math.max(baseMaxX, xs.getFloat(i));
                baseMinZ = Math.min(baseMinZ, zs.getFloat(i));
                baseMaxZ = Math.max(baseMaxZ, zs.getFloat(i));
            }
        }
        // The base plane is the visual footprint only along axes it actually
        // spans AND when it sits under the visual mass. Two fallback triggers
        // per axis (2026-11-16 catalog sweep of the whole Kaleidoscope
        // family): (1) the base covers under half the model's extent —
        // wall-leaning contact lines (tavern stepladder leans at z 14..16
        // against a z 0..16 body, 7.4 px skew; tap 3.8 px; brass_heart
        // pedestal 3.2 px; holder 2.6 px; blaze_lamb_chop z 0.17); (2) the
        // base midpoint sits over 1.5 px off the full-extent midpoint —
        // overhanging parts the base cannot represent (clay_pot_milk_tea
        // spout pulls the body 2.5 px left of its foot; cold_roasted_meat
        // bone 1.6 px). Plates and furniture bases span the model under the
        // mass and keep the footprint rule unchanged.
        float centerX = (baseMaxX - baseMinX) >= (maxX - minX) * 0.5F
                && Math.abs((baseMinX + baseMaxX) * 0.5F - (minX + maxX) * 0.5F) <= 1.5F / 16F
                ? (baseMinX + baseMaxX) * 0.5F : (minX + maxX) * 0.5F;
        float centerZ = (baseMaxZ - baseMinZ) >= (maxZ - minZ) * 0.5F
                && Math.abs((baseMinZ + baseMaxZ) * 0.5F - (minZ + maxZ) * 0.5F) <= 1.5F / 16F
                ? (baseMinZ + baseMaxZ) * 0.5F : (minZ + maxZ) * 0.5F;
        Vector3f center = new Vector3f(centerX,
                (minY + maxY) * 0.5F, centerZ);
        transformPoint(guiRenderMatrix(model), center);
        BLOCK_BACKED_CENTERS.put(model, center);
        return center;
    }

    private static float fitScaleFor(float modelSpan, float scale) {
        if (modelSpan <= 1.0F || modelSpan <= 0.0F) {
            return scale;
        }
        return scale * PREVIEW_FILL / modelSpan;
    }

    private static final ModelBounds NO_BOUNDS = new ModelBounds(new Vector3f(), 1.0F);

    /** The exact model matrix {@code ItemRenderer.render} applies for the GUI
     *  context: the model's gui {@link ItemTransform} (translate(translation)
     *  -> rotationXYZ -> scale) plus the renderer's {@code -0.5,-0.5,-0.5}
     *  shift, so 0..1 block geometry centres at origin. Shared by the pivot
     *  measures ({@link #modelBounds}, {@link #spriteCenter},
     *  {@link #blockBackedCenter}) — a pivot is only meaningful in the same
     *  space the geometry is drawn in. */
    private static Matrix4f guiRenderMatrix(BakedModel model) {
        ItemTransform gui = model.getTransforms().gui;
        Matrix4f renderer = new Matrix4f();
        if (gui != ItemTransform.NO_TRANSFORM) {
            renderer.multiply(Matrix4f.createTranslateMatrix(
                    gui.translation.x(), gui.translation.y(), gui.translation.z()));
            renderer.multiply(Quaternion.fromXYZ(
                    (float) Math.toRadians(gui.rotation.x()),
                    (float) Math.toRadians(gui.rotation.y()),
                    (float) Math.toRadians(gui.rotation.z())));
            renderer.multiply(Matrix4f.createScaleMatrix(
                    gui.scale.x(), gui.scale.y(), gui.scale.z()));
        }
        renderer.multiply(Matrix4f.createTranslateMatrix(-0.5F, -0.5F, -0.5F));
        return renderer;
    }

    /** Drag pivot + largest-axis span of the model's rendered geometry. The
     *  pivot is the raw-vertex-extent box centre mapped through the same
     *  transform chain — a transformed AABB midpoint drifts off the visual
     *  centre once the GUI isometric rotation mixes asymmetric axes
     *  (2026-11-14 aeronautics:wooden_propeller ~0.1 block off-hub orbit;
     *  2026-11-16 Kaleidoscope Cookery: the interim vertex median is
     *  density-sensitive, see the modelBounds comment). */
    private static ModelBounds modelBounds(BakedModel model) {
        Object cached = ITEM_MODEL_BOUNDS.get(model);
        if (cached instanceof ModelBounds bounds) {
            return bounds;
        }
        if (cached == NO_CENTER) {
            return NO_BOUNDS;
        }
        if (model.isCustomRenderer()) {
            ITEM_MODEL_BOUNDS.put(model, NO_CENTER);
            return NO_BOUNDS;
        }
        Matrix4f renderer = guiRenderMatrix(model);
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        Vector3f p = new Vector3f();
        // Raw vertex coordinates feed the pivot box centre below: the
        // transformed AABB midpoint drifts off the visual centre for models
        // whose geometry is asymmetric about their origin — the GUI isometric
        // rotation mixes the uneven axes (2026-11-14:
        // aeronautics:wooden_propeller). 2026-11-16 (Kaleidoscope Cookery
        // pack): the interim per-axis vertex MEDIAN is density-sensitive —
        // decorative zero-thickness planes (trash_can handle and inner
        // panels) and piled servings skew it 2-5 px off the visual centre
        // (trash_can z median 5.0 vs box centre 8.0), and hand models list
        // arbitrary face subsets so the skew is not predictable. The
        // raw-vertex-extent box centre is density-independent, equals the
        // midpoint for symmetric models, and rides the hub for the propeller
        // (its blade extents bracket the hub symmetrically).
        FloatArrayList rawX = new FloatArrayList();
        FloatArrayList rawY = new FloatArrayList();
        FloatArrayList rawZ = new FloatArrayList();
        collectRawVertices(model, rawX, rawY, rawZ);
        float rMinX = Float.MAX_VALUE, rMinY = Float.MAX_VALUE, rMinZ = Float.MAX_VALUE;
        float rMaxX = -Float.MAX_VALUE, rMaxY = -Float.MAX_VALUE, rMaxZ = -Float.MAX_VALUE;
        for (int i = 0; i < rawX.size(); i++) {
            float rx = rawX.getFloat(i), ry = rawY.getFloat(i), rz = rawZ.getFloat(i);
            rMinX = Math.min(rMinX, rx);
            rMinY = Math.min(rMinY, ry);
            rMinZ = Math.min(rMinZ, rz);
            rMaxX = Math.max(rMaxX, rx);
            rMaxY = Math.max(rMaxY, ry);
            rMaxZ = Math.max(rMaxZ, rz);
            p.set(rx, ry, rz);
            transformPoint(renderer, p);
            minX = Math.min(minX, p.x());
            minY = Math.min(minY, p.y());
            minZ = Math.min(minZ, p.z());
            maxX = Math.max(maxX, p.x());
            maxY = Math.max(maxY, p.y());
            maxZ = Math.max(maxZ, p.z());
        }
        if (rawX.isEmpty() || !(minX < maxX && minY < maxY && minZ < maxZ)) {
            ITEM_MODEL_BOUNDS.put(model, NO_CENTER);
            return NO_BOUNDS;
        }
        // Pivot on the raw-vertex-extent box centre (see above); largest axis
        // of the rendered bounding box stays the auto-fit metric (block units).
        Vector3f center = new Vector3f((rMinX + rMaxX) * 0.5F,
                (rMinY + rMaxY) * 0.5F, (rMinZ + rMaxZ) * 0.5F);
        transformPoint(renderer, center);
        ModelBounds bounds = new ModelBounds(center,
                Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
        ITEM_MODEL_BOUNDS.put(model, bounds);
        return bounds;
    }

    /** Collects every quad vertex position of the model into per-axis lists
     *  (raw baked coords; block-format quads: 8 ints per vertex, position in
     *  slots 0-2). */
    private static void collectRawVertices(BakedModel model, FloatArrayList xs,
                                           FloatArrayList ys, FloatArrayList zs) {
        Random random = new Random();
        for (Direction direction : Direction.values()) {
            collectQuadVertices(model.getQuads(null, direction, random), xs, ys, zs);
        }
        collectQuadVertices(model.getQuads(null, null, random), xs, ys, zs);
    }

    private static void collectQuadVertices(List<BakedQuad> quads, FloatArrayList xs,
                                            FloatArrayList ys, FloatArrayList zs) {
        for (BakedQuad quad : quads) {
            int[] vertices = quad.getVertices();
            for (int i = 0; i < 4; i++) {
                xs.add(Float.intBitsToFloat(vertices[i * 8]));
                ys.add(Float.intBitsToFloat(vertices[i * 8 + 1]));
                zs.add(Float.intBitsToFloat(vertices[i * 8 + 2]));
            }
        }
    }

    /** 1.18.2 Matrix4f has no point-transform method — multiply manually via
     *  store(FloatBuffer) (GL column-major: translation lands at indices
     *  12/13/14, rows are 4 elements apart). */
    private static void transformPoint(Matrix4f m, Vector3f p) {
        java.nio.FloatBuffer buf = java.nio.ByteBuffer.allocateDirect(16 * 4).asFloatBuffer();
        m.store(buf);
        float x = p.x(), y = p.y(), z = p.z();
        float nx = buf.get(0) * x + buf.get(4) * y + buf.get(8) * z + buf.get(12);
        float ny = buf.get(1) * x + buf.get(5) * y + buf.get(9) * z + buf.get(13);
        float nz = buf.get(2) * x + buf.get(6) * y + buf.get(10) * z + buf.get(14);
        p.set(nx, ny, nz);
    }

    /** Whether 3D item previews can render in this client (Iris/Oculus force
     *  the 2D fallback; Modern UI deliberately does NOT — see
     *  docs/MODERN-UI-COMPAT.md). */
    public static boolean supports3D() {
        if (!logged3DEnvironment) {
            logged3DEnvironment = true;
            LOGGER.info("[csgobox] 3D preview env: supports3D={} iris={} oculus={} modernui={}",
                    !isShaderModActive(), ModList.get().isLoaded("iris"),
                    ModList.get().isLoaded("oculus"), ModList.get().isLoaded("modernui"));
        }
        return !isShaderModActive();
    }

    private static boolean isShaderModActive() {
        return ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
    }

    // ============= Generic entity previews (spawn eggs / armor / summon cards / same-id entities) =============

    /** Item ids whose same-named entity must never become the 3D preview:
     *  escape hatch for convention collisions (L4 finds one, add its
     *  {@code namespace:path} item id). Empty today. */
    private static final Set<String> ENTITY_CONVENTION_DENYLIST = Set.of();

    /** Parked client-side preview entities, cached per entity-type id (the
     *  model resources are heavy and renderers animate against the entity).
     *  Not added to the client world — rendered explicitly via the
     *  dispatcher. */
    // Strong map on purpose: a WeakHashMap keyed by the freshly-built registry-id
    // string drops every entry on the next GC, and the next frame then silently
    // recreates a fresh entity (default pose = static), so the inspect animation
    // drove an instance that was no longer the rendered one. Bounded by the
    // number of entity types ever previewed; stale-level entries are replaced on
    // first use after a world change (see entityPreviewInstance).
    private static final Map<String, Entity> ENTITY_PREVIEW_INSTANCES = new HashMap<>();

    /** Flat-sprite verdict per baked item model: true when the model's raw
     *  geometry is a 1/16-thick slab extruded along Z — the generated
     *  {@code item/generated} sprite shape at any layer count — versus real
     *  3D geometry that spans beyond the slab. 2026-11-14: the earlier
     *  "zero-thickness" and "one shared normal axis" tests never fired (the
     *  generator bakes an extruded silhouette with edge faces); see
     *  {@code measureFlatSprite}. */
    private static final Map<BakedModel, Boolean> FLAT_ITEM_MODELS = new WeakHashMap<>();

    private static boolean isFlatSpriteModel(BakedModel model) {
        if (model.isCustomRenderer()) {
            return false;
        }
        return FLAT_ITEM_MODELS.computeIfAbsent(model, AnimRenderOps::measureFlatSprite);
    }

    /** Whole-model slab shape of the model (raw, pre-display-transform):
     *  true when the entire geometry lies inside a 1/16-thick slab extruded
     *  along Z — the vanilla {@code item/generated} sprite shape. The
     *  generator ({@code ItemModelGenerator}) bakes every sprite layer as an
     *  EXTRUDED silhouette: front/back faces at z 7.5/8.5 (MIN_Z/MAX_Z
     *  bytecode constants) plus per-span edge faces on X/Y planes
     *  ({@code createSideElements}) — so both a zero-thickness test AND a
     *  "all quads share one normal axis" test misfire (the edge faces poison
     *  the shared axis; 2026-11-14 L4 logs: warship/zinc_ingot flat=false
     *  with per-quad verdict). The slab verdict is stable: the extrusion
     *  axis is always Z, edge faces never exceed the slab, and real 3D
     *  models (cubes: z span 1; propeller: z span >0.8) overshoot the
     *  1/16 bound. The wide-axis guard keeps a degenerate 1/16 cube from
     *  counting as a sprite. */
    private static boolean measureFlatSprite(BakedModel model) {
        Random random = new Random();
        float[] minMax = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        boolean any = false;
        for (Direction direction : Direction.values()) {
            for (BakedQuad quad : model.getQuads(null, direction, random)) {
                accumulateQuad(quad.getVertices(), minMax);
                any = true;
            }
        }
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            accumulateQuad(quad.getVertices(), minMax);
            any = true;
        }
        if (!any) {
            return false;
        }
        float spanX = minMax[3] - minMax[0];
        float spanY = minMax[4] - minMax[1];
        float spanZ = minMax[5] - minMax[2];
        return spanZ <= SPRITE_SLAB_MAX && (spanX > SPRITE_SLAB_MAX || spanY > SPRITE_SLAB_MAX);
    }

    /** The generated-sprite slab thickness bound: the vanilla extrusion is
     *  exactly 1/16 (z 7.5 to 8.5) with a little float headroom. */
    private static final float SPRITE_SLAB_MAX = 1.0F / 16F + 1.0E-3F;

    /** Merge one quad's four vertex positions into the shared
     *  {minX,minY,minZ,maxX,maxY,maxZ} accumulator (block-format quads: 8
     *  ints per vertex, position in slots 0-2). */
    private static void accumulateQuad(int[] vertices, float[] minMax) {
        for (int i = 0; i < 4; i++) {
            float x = Float.intBitsToFloat(vertices[i * 8]);
            float y = Float.intBitsToFloat(vertices[i * 8 + 1]);
            float z = Float.intBitsToFloat(vertices[i * 8 + 2]);
            minMax[0] = Math.min(minMax[0], x);
            minMax[3] = Math.max(minMax[3], x);
            minMax[1] = Math.min(minMax[1], y);
            minMax[4] = Math.max(minMax[4], y);
            minMax[2] = Math.min(minMax[2], z);
            minMax[5] = Math.max(minMax[5], z);
        }
    }

    /** Block-model fallback for flat-sprite block items: when the item is a
     *  {@link BlockItem} whose item model is a generated plane, its 3D form
     *  exists only on the placed block — return the block model so previews
     *  match the placed look. Portion-counter integer properties
     *  — amount-style integer properties are maxed, {@code bites} (bites
     *  taken) is reset to the fresh state — so the preview shows the
     *  full/served state. The original model is returned unchanged when the
     *  item is not block-backed, its model is not flat, or the block has no
     *  measurable geometry. */
    private static BakedModel blockBackedModel(ItemStack item, BakedModel fallback) {
        if (!(item.getItem() instanceof BlockItem blockItem) || !isFlatSpriteModel(fallback)) {
            return fallback;
        }
        try {
            net.minecraft.world.level.block.state.BlockState state =
                    blockItem.getBlock().defaultBlockState();
            for (Property<?> property : state.getProperties()) {
                if (property instanceof IntegerProperty intProperty) {
                    List<Integer> values = List.copyOf(intProperty.getPossibleValues());
                    // Fullness semantics from the Kaleidoscope Cookery pack
                    // (2026-11-16): amount counters peak at max, but {@code
                    // bites} counts bites TAKEN (vanilla cake convention) —
                    // max shows the nearly-eaten dish (candied_potato_3: 1
                    // element vs _0's 16) and its sparse geometry then fed
                    // the pivot. Amount props go max, bites goes back to the
                    // fresh state.
                    state = state.setValue(intProperty, property.getName().equals("bites")
                            ? values.get(0) : values.get(values.size() - 1));
                }
            }
            BakedModel blockModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            if (blockModel == null || blockModel.isCustomRenderer()
                    || modelBounds(blockModel) == NO_BOUNDS) {
                return fallback;
            }
            return blockModel;
        } catch (Throwable t) {
            LOGGER.warn("Block-backed 3D preview fallback failed for {}",
                    ForgeRegistries.ITEMS.getKey(item.getItem()), t);
            return fallback;
        }
    }

    /** Resolves the same-id entity convention: an entity type sharing the
     *  flat-sprite item's registry id means the 3D form lives on the entity
     *  (modded summonables and vanilla kin: minecarts, armor stand, end
     *  crystal, item frames, painting, trident). Food items never match (raw
     *  chicken vs. the chicken entity — the food item is the truth), and the
     *  denylist overrides everything. Null when the convention does not
     *  apply. */
    private static EntityType<?> conventionEntityType(ItemStack item) {
        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(item.getItem());
        if (itemId == null || ENTITY_CONVENTION_DENYLIST.contains(itemId.toString())
                || item.getItem().isEdible()) {
            return null;
        }
        return ForgeRegistries.ENTITIES.containsKey(itemId)
                ? ForgeRegistries.ENTITIES.getValue(itemId) : null;
    }

    /** Generic summon-container convention: any item whose
     *  {@code tag.BlockEntityTag} (Forge's BlockItem BE data storage) stores
     *  an {@code EntityType} string that resolves to a registered entity.
     *  Type-only — the block entity tag is deliberately not loaded onto the
     *  preview entity. Null when the convention does not apply. */
    private static EntityType<?> summonContainerEntityType(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) {
            return null;
        }
        try {
            CompoundTag beTag = stack.getTag().getCompound("BlockEntityTag");
            if (beTag.isEmpty() || !beTag.contains("EntityType", 8)) {
                return null;
            }
            ResourceLocation typeId = ResourceLocation.tryParse(beTag.getString("EntityType"));
            return typeId != null && ForgeRegistries.ENTITIES.containsKey(typeId)
                    ? ForgeRegistries.ENTITIES.getValue(typeId) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Spawn-egg {@code EntityTag} (NBT storage of the egg's mob and its
     *  variant data); re-applied onto the shared preview instance every
     *  frame so two variants of one type never bleed into each other. */
    private static CompoundTag spawnEntityTag(ItemStack stack) {
        try {
            if (stack.hasTag() && stack.getTag().contains("EntityTag", 10)) {
                CompoundTag tag = stack.getTag().getCompound("EntityTag");
                return tag.isEmpty() ? null : tag;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }


    /** The parked client-side preview entity for an entity type, or null on
     *  failure. Cached per entity type; not added to the client world. The
     *  entity stays fully visible: LivingEntity renderers skip the whole
     *  model for invisible entities, which starved the probe to zero
     *  vertices on every vanilla mob — the shadow pass is suppressed per
     *  render instead (see {@link #renderPreviewEntity}). */
    private static Entity entityPreviewInstance(EntityType<?> type, Level level) {
        String cacheKey = ForgeRegistries.ENTITIES.getKey(type).toString();
        Entity cached = ENTITY_PREVIEW_INSTANCES.get(cacheKey);
        if (cached != null && cached.level == level) {
            return cached;
        }
        try {
            Entity entity = type.create(level);
            if (entity == null) {
                return null;
            }
            entity.setPos(0.0D, 64.0D, 0.0D);
            entity.setYRot(180.0F);
            entity.setXRot(0.0F);
            ENTITY_PREVIEW_INSTANCES.put(cacheKey, entity);
            return entity;
        } catch (Throwable t) {
            LOGGER.warn("Entity preview instance creation failed for {}",
                    ForgeRegistries.ENTITIES.getKey(type), t);
            return null;
        }
    }

    /** Entity bounds from the entity's own AABB (centre relative to the
     *  parked position + largest-axis span). The submit-node vertex probe of
     *  the newer platforms does not exist on 1.18.2; entity AABBs match
     *  their model extents, which makes this exact for vanilla-class
     *  preview entities (mobs, armor stands, vehicles-free 1.18.2). */
    private static ModelBounds entityAabbBounds(Entity entity) {
        AABB bb = entity.getBoundingBox();
        float span = (float) Math.max(bb.getXsize(), Math.max(bb.getYsize(), bb.getZsize()));
        if (span <= 0.0F) {
            return NO_BOUNDS;
        }
        return new ModelBounds(
                new Vector3f(
                        (float) ((bb.minX + bb.maxX) * 0.5D - entity.getX()),
                        (float) ((bb.minY + bb.maxY) * 0.5D - entity.getY()),
                        (float) ((bb.minZ + bb.maxZ) * 0.5D - entity.getZ())),
                span);
    }

    /** Entity-based 3D preview for an arbitrary EntityType (spawn eggs,
     *  summon cards, same-id entities): park a shared client entity, apply
     *  {@code spawnTag} every frame, fit the entity AABB into the preview
     *  square, draw, and degrade to the flat icon when the entity produces
     *  nothing usable or the render fails. */
    private static void renderEntityPreviewForType(PoseStack pose, ItemStack stack, LivingEntity player,
                                                   int cx, int cy, Quat rotation, float scale, EntityType<?> type,
                                                   CompoundTag spawnTag) {
        Entity entity = entityPreviewInstance(type, player.level);
        markPreviewMob(entity);
        if (entity != null) {
        // Entity.load resets yHeadRot/yBodyRot on every call; identical
        // spawn data must not be re-applied per frame or it wipes the
        // inspect animation state (see previewSpawnDataChanged).
            if (spawnTag != null
                    && previewSpawnDataChanged(ForgeRegistries.ENTITIES.getKey(type).toString(), stack)) {
                try {
                    entity.load(spawnTag);
                    // load() may carry Pos/Rotation from the save tag; keep
                    // the parked pose so the preview never drifts.
                    entity.setPos(0.0D, 64.0D, 0.0D);
                    entity.setYRot(180.0F);
                    entity.setXRot(0.0F);
                } catch (Throwable t) {
                    LOGGER.warn("Entity preview: applying the spawn tag failed; keeping the default look", t);
                }
            }
            ModelBounds bounds = entityPreviewBounds(entity);
            if (bounds != NO_BOUNDS && renderEntityPreview(pose, entity, bounds, cx, cy, rotation, scale)) {
                return;
            }
        }
        renderItem2D(player, pose, stack, cx, cy, scale);
    }

    /** Probe-based bounds for a preview entity, cached per entity type id.
     *  The vertex envelope matches the rendered geometry exactly, which the
     *  AABB only approximates for decoration entities (painting / item
     *  frame: 2026-11-27 L4 off-centre report). An empty probe (renderer
     *  drew nothing or threw) falls back to the entity's own AABB. */
    private static final java.util.Map<String, Object> ENTITY_PROBE_BOUNDS = new java.util.HashMap<>();

    private static ModelBounds entityPreviewBounds(Entity entity) {
        String cacheKey = ForgeRegistries.ENTITIES.getKey(entity.getType()).toString();
        Object cached = ENTITY_PROBE_BOUNDS.get(cacheKey);
        if (cached instanceof ModelBounds bounds) {
            return bounds == NO_BOUNDS ? entityAabbBounds(entity) : bounds;
        }
        ModelBounds probed = probeEntityBounds(entity);
        if (probed != NO_BOUNDS) {
            LOGGER.info("[csgobox] entity preview probe: type={} span={}",
                    cacheKey, String.format("%.3f", probed.span()));
        }
        ENTITY_PROBE_BOUNDS.put(cacheKey, probed);
        return probed == NO_BOUNDS ? entityAabbBounds(entity) : probed;
    }

    /** Raw (uncached) probe of an entity's rendered geometry into the shared
     *  vertex recorder — one probe render on a throwaway stack, nothing is
     *  drawn and no shared GPU batch is touched. */
    private static ModelBounds probeEntityBounds(Entity entity) {
        FIXED_CONTEXT_PROBE.reset();
        boolean rendered = true;
        try {
            PoseStack probeStack = new PoseStack();
            renderPreviewEntity(entity, probeStack, FIXED_CONTEXT_PROBE);
        } catch (Throwable t) {
            LOGGER.warn("Entity preview size probe failed; keeping the AABB approximation", t);
            rendered = false;
        }
        if (rendered && FIXED_CONTEXT_PROBE.any) {
            return new ModelBounds(
                    new Vector3f((FIXED_CONTEXT_PROBE.minX + FIXED_CONTEXT_PROBE.maxX) * 0.5F,
                            (FIXED_CONTEXT_PROBE.minY + FIXED_CONTEXT_PROBE.maxY) * 0.5F,
                            (FIXED_CONTEXT_PROBE.minZ + FIXED_CONTEXT_PROBE.maxZ) * 0.5F),
                    Math.max(FIXED_CONTEXT_PROBE.maxX - FIXED_CONTEXT_PROBE.minX,
                            Math.max(FIXED_CONTEXT_PROBE.maxY - FIXED_CONTEXT_PROBE.minY,
                                    FIXED_CONTEXT_PROBE.maxZ - FIXED_CONTEXT_PROBE.minZ)));
        }
        return NO_BOUNDS;
    }

    /** Offline probe sink for entity previews (the 1.20.1-era FixedContextProbe):
     *  hands the probe render one vertex recorder regardless of render type and
     *  discards everything else. A fresh sibling view per getBuffer call keeps
     *  VertexMultiConsumer compositing (held-item glint paths) from throwing
     *  "Duplicate delegates"; every view records into the primary's cloud. */
    private static final class FixedContextProbe implements MultiBufferSource, VertexConsumer {
        private float minX, minY, minZ, maxX, maxY, maxZ;
        private boolean any;
        private final FixedContextProbe shared;

        private FixedContextProbe() {
            this.shared = null;
        }

        private FixedContextProbe(FixedContextProbe shared) {
            this.shared = shared;
        }

        void reset() {
            minX = minY = minZ = Float.MAX_VALUE;
            maxX = maxY = maxZ = -Float.MAX_VALUE;
            any = false;
        }

        @Override
        public VertexConsumer getBuffer(RenderType renderType) {
            if (shared != null) {
                return shared.getBuffer(renderType);
            }
            return new FixedContextProbe(this);
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            if (shared != null) {
                return shared.vertex(x, y, z);
            }
            float fx = (float) x, fy = (float) y, fz = (float) z;
            minX = Math.min(minX, fx);
            minY = Math.min(minY, fy);
            minZ = Math.min(minZ, fz);
            maxX = Math.max(maxX, fx);
            maxY = Math.max(maxY, fy);
            maxZ = Math.max(maxZ, fz);
            any = true;
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        @Override
        public void endVertex() {
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }

    private static final FixedContextProbe FIXED_CONTEXT_PROBE = new FixedContextProbe();

    /** A light-forcing view over the real buffer source: every VertexConsumer
     *  handed out reports the full-bright light map ({@code uv2(240, 240)} =
     *  {@code 0xF000F0}) no matter what the renderer packed. Self-lighting
     *  renderers (vanilla {@code PaintingRenderer} samples the world at the
     *  parked position) are the target; every other renderer already emits
     *  the passed packed light, so their output is unchanged. */
    private static MultiBufferSource fullbrightView(MultiBufferSource source) {
        return renderType -> new FullbrightConsumer(source.getBuffer(renderType));
    }

    private static final class FullbrightConsumer implements VertexConsumer {
        private final VertexConsumer inner;

        private FullbrightConsumer(VertexConsumer inner) {
            this.inner = inner;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            inner.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            inner.color(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            inner.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            inner.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            inner.uv2(240, 240);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            inner.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            inner.endVertex();
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            inner.defaultColor(red, green, blue, alpha);
        }

        @Override
        public void unsetDefaultColor() {
            inner.unsetDefaultColor();
        }
    }

    /** The real 3D entity draw: same pose convention as every other 3D
     *  branch (cell top-left origin, drag quaternion, centre pivot), scaled
     *  by the AABB bounds so oversized entities stay inside the preview
     *  square. Returns false when the render throws, so the caller can
     *  degrade to the flat icon. */
    private static boolean renderEntityPreview(PoseStack pose, Entity entity, ModelBounds bounds,
                                               int cx, int cy, Quat rotation, float scale) {
        float fitScale = fitScaleFor(bounds.span(), scale);
        pose.pushPose();
        pose.translate(cx, cy, 100.0F);
        pose.translate(8.0F * scale, 8.0F * scale, 0.0F);
        pose.scale(1.0F, -1.0F, 1.0F);
        // 1.18.2 Quaternion has no value accessors — normalize via the common
        // Quat components before constructing the Mojang instance (same as
        // the item branch).
        float qx = rotation.x(), qy = rotation.y(), qz = rotation.z(), qw = rotation.w();
        float qlen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qlen > 1.0E-6F) {
            qx /= qlen; qy /= qlen; qz /= qlen; qw /= qlen;
        }
        pose.mulPose(new Quaternion(qx, qy, qz, qw));
        Lighting.setupForEntityInInventory();
        pose.scale(16.0F * fitScale, 16.0F * fitScale, 16.0F * fitScale);
        Vector3f center = bounds.center();
        pose.translate(-center.x(), -center.y(), -center.z());
        MultiBufferSource.BufferSource bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
        // Self-lighting renderers ignore the dispatcher's packed-light param
        // and sample the world at the parked position instead (vanilla
        // PaintingRenderer is the known case) — a night scene painted the
        // preview black (2026-11-27 L4). The wrapper forces the light-map
        // coordinate back to full bright on every vertex; renderers that
        // already use the param emit exactly the same value, so nothing
        // else changes visually.
        MultiBufferSource fullbrightSource = fullbrightView(bufferSource);
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        modelViewStack.mulPoseMatrix(pose.last().pose());
        RenderSystem.applyModelViewMatrix();
        PoseStack renderStack = REUSABLE_POSE_STACK;
        renderStack.setIdentity();
        try {
            renderPreviewEntity(entity, renderStack, fullbrightSource);
            bufferSource.endBatch();
            return true;
        } catch (Throwable t) {
            LOGGER.warn("Entity 3D preview render failed; degrading to the icon path", t);
            return false;
        } finally {
            modelViewStack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.enableDepthTest();
            pose.popPose();
        }
    }

    // ===================== Living-entity preview animation (inspect) =====================

    /** Walk stride the living previews step at while the inspect animation
     *  is on: vanilla feeds min(distance * 4, 1) as the target walk speed,
     *  so 0.6 reads as a steady stroll (1.0 is the renderer's clamp). */
    private static final float PREVIEW_MOB_WALK_TARGET = 0.6F;

    /** Walk/attack alternation: segments last 3-7 s (client ticks) and
     *  alternate walking and attacking, starting with a walk segment. */
    private static final int PREVIEW_MOB_PHASE_BASE = 60;
    private static final int PREVIEW_MOB_PHASE_SPREAD = 81;
    /** Vanilla swing duration for a fresh entity (6 ticks at the default
     *  attack speed; getCurrentSwingDuration() is private on 1.18.2/1.20.1,
     *  hence the constant). */
    private static final int PREVIEW_MOB_SWING_DURATION = 6;
    /** Head lunge depth while swinging (degrees, downward dip) - the
     *  visible attack for quadrupeds whose model has no arm-swing pose. */
    private static final float PREVIEW_MOB_LUNGE_DEG = 30.0F;

    /** The living entity the current look-item screen's drop renders as
     *  (null = none): set by the entity preview path on every render and
     *  cleared when a screen opens, so the inspect button only arms for mob
     *  drops. Armor stands stay posed (equipment display) and vehicles are
     *  not living, so neither arms it. */
    private static LivingEntity previewMobInstance;

    /** True while the inspect-button animation mode is on. */
    private static boolean previewMobAnim;

    /** Remembers the screen's living-entity preview (no-op otherwise). */
    private static void markPreviewMob(Entity entity) {
        if (entity instanceof LivingEntity living && !(entity instanceof ArmorStand)) {
            if (PREVIEW_MOB_MARK_LOG.add(ForgeRegistries.ENTITIES.getKey(entity.getType()).toString())) {
                LOGGER.info("[csgobox] preview mob armed: type={}",
                        ForgeRegistries.ENTITIES.getKey(entity.getType()));
            }
            previewMobInstance = living;
        }
    }

    /** True when the screen's current item renders as a living entity. */
    public static boolean hasPreviewMobInstance() {
        return previewMobInstance != null;
    }

    /** Drops the marker; called when a look-item screen opens so a previous
     *  screen's mob can never arm the button for a non-mob item. */
    public static void clearPreviewMobInstance() {
        previewMobInstance = null;
    }

    /** The spawn-data payload last applied to a shared instance, per entity
     *  type id (see {@link #previewSpawnDataChanged}). */
    private static final Map<String, ItemStack> ENTITY_PREVIEW_LOADED = new HashMap<>();

    /** One-shot INFO log guards for the inspect-animation diagnostics. */
    private static final Set<String> PREVIEW_MOB_MARK_LOG = new HashSet<>();
    private static final Set<String> PREVIEW_MOB_DRIVE_LOG = new HashSet<>();

    /** True when {@code stack}'s spawn data differs from the payload last
     *  applied to the shared instance of this entity type (and records the
     *  new one). Vanilla {@code Entity.load} resets the head/body rotation
     *  from the tag's Rotation on every call, so re-applying identical data
     *  per frame would wipe the inspect animation state; identical stacks
     *  skip the reload. Different stacks (two variants of one type in one
     *  frame) still reload, keeping the per-frame variant correctness. */
    private static boolean previewSpawnDataChanged(String typeKey, ItemStack stack) {
        ItemStack loaded = ENTITY_PREVIEW_LOADED.get(typeKey);
        if (loaded != null && ItemStack.matches(loaded, stack)) {
            return false;
        }
        ENTITY_PREVIEW_LOADED.put(typeKey, stack.copy());
        return true;
    }

    /** One-shot resolve of the private per-mob animation state fields (sheep
     *  graze clock, creeper swell pair); null on failure and the action
     *  degrades to a standing pause. The enderman stare drives public API
     *  only. The IllagerSpell enum is protected on this era too: the
     *  spellcaster casting call and its two constants resolve reflectively
     *  (degrading silently in production where the names remap away). */
    private static final Field SHEEP_EAT_TICK = resolveField(Sheep.class, "eatAnimationTick");
    private static final Field CREEPER_SWELL = resolveField(Creeper.class, "swell");
    private static final Field CREEPER_OLD_SWELL = resolveField(Creeper.class, "oldSwell");
    private static final Method SPELL_CAST_METHOD = resolveSpellCastMethod();
    private static final Object SPELL_FANGS = resolveSpellConstant("FANGS");
    private static final Object SPELL_NONE = resolveSpellConstant("NONE");

    /** The IllagerSpell enum is protected on this era: the spellcaster
     *  casting call and its two constants resolve reflectively (degrading
     *  silently in production where the names remap away). */
    private static Method resolveSpellCastMethod() {
        try {
            for (Method method : SpellcasterIllager.class.getDeclaredMethods()) {
                if (method.getName().equals("setIsCastingSpell") && method.getParameterCount() == 1
                        && method.getParameterTypes()[0].isEnum()) {
                    method.setAccessible(true);
                    return method;
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[csgobox] preview mob: spellcaster casting call unreachable, the action degrades", t);
        }
        return null;
    }

    /** Enum constant by name off the casting method's parameter type. */
    private static Object resolveSpellConstant(String name) {
        Method method = SPELL_CAST_METHOD;
        if (method == null) {
            return null;
        }
        try {
            for (Object constant : method.getParameterTypes()[0].getEnumConstants()) {
                if (constant instanceof Enum<?> enumConstant && enumConstant.name().equals(name)) {
                    return constant;
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[csgobox] preview mob: spell constant {} unreachable, the action degrades", name);
        }
        return null;
    }

    /** Reflection call of setIsCastingSpell; silent on a failed resolve. */
    private static void setSpellQuietly(SpellcasterIllager illager, Object spell) {
        Method method = SPELL_CAST_METHOD;
        if (method != null && spell != null) {
            try {
                method.invoke(illager, spell);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Special per-mob action ids for the phase pool. */
    private static final int PREVIEW_SPECIAL_GRAZE = 1;
    private static final int PREVIEW_SPECIAL_SWELL = 2;
    private static final int PREVIEW_SPECIAL_STARE = 3;
    private static final int PREVIEW_SPECIAL_SPELL = 4;

    /** Resolves a private field once for the preview drives; null on
     *  failure, never throws. */
    private static Field resolveField(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (Throwable t) {
            LOGGER.warn("[csgobox] preview mob: {}.{} unreachable, its special action degrades",
                    owner.getSimpleName(), name);
            return null;
        }
    }

    /** Reflection write for the private animation-state fields; silent on a
     *  failed resolve (the action then just does not play). */
    private static void setIntQuietly(Field field, LivingEntity living, int value) {
        if (field != null) {
            try {
                field.setInt(living, value);
            } catch (Throwable ignored) {
            }
        }
    }

    /** The mob-specific special action this instance can play (0 = none):
     *  walk/attack stay universal, the special joins the phase pool per mob
     *  class. */
    private static int previewMobSpecial(LivingEntity living) {
        if (living instanceof Sheep) {
            return SHEEP_EAT_TICK != null ? PREVIEW_SPECIAL_GRAZE : 0;
        }
        if (living instanceof Creeper) {
            return CREEPER_SWELL != null && CREEPER_OLD_SWELL != null ? PREVIEW_SPECIAL_SWELL : 0;
        }
        if (living instanceof EnderMan) {
            return PREVIEW_SPECIAL_STARE;
        }
        if (living instanceof SpellcasterIllager) {
            return PREVIEW_SPECIAL_SPELL;
        }
        return 0;
    }

    /** The mainstream entity-animation libraries (GeckoLib, AzureLib): their
     *  entities override swing() to fire their own named attack animations
     *  (triggerAnim), so the attack segment calls the public vanilla swing()
     *  on them instead of driving the swing fields directly. Walk/idle need
     *  no bridge at all: GeoEntityRenderer reads walkAnimation and GeoEntity
     *  reads tickCount (both bytecode-verified), which the drive advances. */
    private static final Class<?> GECKOLIB_ANIMATABLE =
            resolveAnimatableClass("software.bernie.geckolib.animatable.GeoAnimatable");
    private static final Class<?> AZURELIB_ANIMATABLE =
            resolveAnimatableClass("mod.azure.azurelib.animatable.GeoAnimatable");

    /** Quietly resolves an animation-library marker class; null when the
     *  library is absent (the normal case - no log noise). */
    private static Class<?> resolveAnimatableClass(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** True for entities from the mainstream animation libraries. */
    private static boolean isAnimatableEntity(LivingEntity living) {
        return (GECKOLIB_ANIMATABLE != null && GECKOLIB_ANIMATABLE.isInstance(living))
                || (AZURELIB_ANIMATABLE != null && AZURELIB_ANIMATABLE.isInstance(living));
    }

    /** The creeper swell ramp for a position in its segment: rise to 24
     *  (0.86 of the fuse threshold), hold, fall - the scale pump and the
     *  white overlay read it through getSwelling(); no explosion, ever. */
    private static int previewMobSwellCurve(int pos, int len) {
        if (pos < 20) {
            return pos * 24 / 20;
        }
        if (len - pos < 20) {
            return (len - pos) * 24 / 20;
        }
        return 24;
    }

    /** Inspect-button animation tick, driven by the look-item screen: every
     *  cached living preview instance walks in place (the same easing the
     *  vanilla movement code applies), slowly looks around with its head and
     *  advances its age so breathing/idle cycles run; modded animatable
     *  models keyed on tickCount keep playing too. The entity itself is
     *  never ticked: only these render-consumed fields change, so no AI,
     *  particles or sounds can leak out of a GUI preview. */
    public static void tickPreviewMobAnimations(boolean enabled) {
        previewMobAnim = enabled;
        if (!enabled) {
            return;
        }
        for (Entity entity : ENTITY_PREVIEW_INSTANCES.values()) {
            if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand) {
                continue;
            }
            if (PREVIEW_MOB_DRIVE_LOG.add(ForgeRegistries.ENTITIES.getKey(entity.getType()).toString())) {
                LOGGER.info("[csgobox] preview mob anim: type={} (first drive)",
                        ForgeRegistries.ENTITIES.getKey(entity.getType()));
            }
            drivePreviewMobAnimation(living);
        }
    }

    /** Parks the living previews again (look-item screen closed): stop the
     *  stride and drop the head to neutral so the next screen opens on the
     *  frozen statue instead of a mid-step frame. */
    public static void resetPreviewMobAnimation() {
        previewMobAnim = false;
        for (Entity entity : ENTITY_PREVIEW_INSTANCES.values()) {
            if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand) {
                continue;
            }
            living.animationSpeed = 0.0F;
            living.animationSpeedOld = 0.0F;
            living.swinging = false;
            living.swingTime = 0;
            living.oAttackAnim = 0.0F;
            living.attackAnim = 0.0F;
        // clear the per-mob special states (frozen poses would persist)
        if (living instanceof Sheep) {
            setIntQuietly(SHEEP_EAT_TICK, living, 0);
        } else if (living instanceof Creeper) {
            setIntQuietly(CREEPER_OLD_SWELL, living, 0);
            setIntQuietly(CREEPER_SWELL, living, 0);
        } else if (living instanceof EnderMan enderman) {
            enderman.setTarget(null);
        } else if (living instanceof SpellcasterIllager spellcaster) {
            setSpellQuietly(spellcaster, SPELL_NONE);
        }

            living.yHeadRotO = living.yBodyRot;
            living.yHeadRot = living.yBodyRot;
            living.xRotO = 0.0F;
            living.setXRot(0.0F);
        }
    }

    /** Irregular but stateless schedule source: an integer mix (golden-ratio
     *  seed + xorshift rounds) that is deterministic per segment index, so
     *  the walk/attack alternation stores no schedule state. */
    private static int previewMobMix(int seed) {
        int h = seed * -1640531527;
        h ^= h >>> 16;
        h *= 0x85EBCA6B;
        h ^= h >>> 13;
        return h & 0x7FFFFFFF;
    }

    /** One client tick of the inspect animation for a preview instance:
     *  variable-length segments (3-7 s) alternate walking (stride + head
     *  wander) and attacking (planted stance, vanilla swing state machine,
     *  head lunge). The phase is derived from the entity's own tick count,
     *  so no schedule state is stored; the entity is still never ticked. */
    private static void drivePreviewMobAnimation(LivingEntity living) {
        int t = living.tickCount;
        int seg = 0;
        int len;
        while (true) {
            len = PREVIEW_MOB_PHASE_BASE + previewMobMix(seg) % PREVIEW_MOB_PHASE_SPREAD;
            if (t < len) {
                break;
            }
            t -= len;
            seg++;
        }
        int special = previewMobSpecial(living);
        int roll = previewMobMix(seg) % 10;
        int phase = special == 0
                ? (roll < 5 ? 0 : 1)
                : (roll < 3 ? 0 : roll < 6 ? 1 : special);
        boolean attacking = phase == 1;
        int posInSeg = t;

        // Vanilla swing state machine, mirrored from LivingEntity.tick (the
        // preview entity is never ticked, so this is the only driver): the
        // attackAnim ramp 0 -> 5/6 -> 0 is what the humanoid attack pose and
        // the held-item layers consume.
        living.oAttackAnim = living.attackAnim;
        if (living.swinging) {
            living.swingTime++;
            if (living.swingTime >= PREVIEW_MOB_SWING_DURATION) {
                living.swingTime = 0;
                living.swinging = false;
            }
        } else {
            living.swingTime = 0;
        }
        living.attackAnim = (float) living.swingTime / (float) PREVIEW_MOB_SWING_DURATION;

        living.tickCount++;
        float clock = (float) living.tickCount * 0.03F;
        float walkTarget = phase == 0 ? PREVIEW_MOB_WALK_TARGET : 0.0F;
        living.animationSpeedOld = living.animationSpeed;
        living.animationSpeed += (walkTarget - living.animationSpeed) * 0.4F;
        living.animationPosition += living.animationSpeed;


        if (phase == 1) {
            // Attack segment: plant the stance, face the viewer, and swing at
            // a per-segment cadence. The head dips with each swing - the only
            // visible attack for quadrupeds (no arm-swing pose in vanilla).
            int cadence = 9 + previewMobMix(seg * 31 + 7) % 6;
            if (posInSeg % cadence == 0) {
                if (isAnimatableEntity(living)) {
                    // GeckoLib/AzureLib entities override swing() to fire
                    // their own named attack animations (triggerAnim) - the
                    // public vanilla call reaches the override with no
                    // per-mod code; vanilla mobs keep the field drive.
                    living.swing(InteractionHand.MAIN_HAND);
                } else if (!living.swinging || living.swingTime >= PREVIEW_MOB_SWING_DURATION / 2) {
                    living.swingTime = -1;
                    living.swinging = true;
                    living.swingingArm = InteractionHand.MAIN_HAND;
                }
            }
            living.yHeadRotO = living.yHeadRot;
            living.yHeadRot = living.yBodyRot;
            living.xRotO = living.getXRot();
            living.setXRot(PREVIEW_MOB_LUNGE_DEG * (float) Math.sin((double) living.attackAnim * Math.PI));
        } else if (phase == 0) {
            living.yHeadRotO = living.yHeadRot;
            living.yHeadRot = living.yBodyRot
                    + (float) Math.sin((double) clock) * 35.0F
                    + (float) Math.sin((double) clock * 2.7D + 1.3D) * 12.0F;
            living.xRotO = living.getXRot();
            living.setXRot((float) Math.sin((double) clock * 1.6D + 0.7D) * 12.0F);
        } else {
            // Special segment: planted stance and a neutral head; each action
            // drives its own state (sheep graze clock, creeper swell pair,
            // enderman stare flag, spellcaster casting spell).
            living.yHeadRotO = living.yHeadRot;
            living.yHeadRot = living.yBodyRot;
            living.xRotO = living.getXRot();
            living.setXRot(0.0F);
            if (phase == PREVIEW_SPECIAL_GRAZE) {
                // SheepModel sinks the head off getHeadEatPositionScale (the
                // fur layer mirrors it): ramp in 40 -> 36, hold the pose, and
                // ramp out to 0 - vanilla EatGrassGoal values, stateless.
                int eat = posInSeg < 4 ? 40 - posInSeg
                        : posInSeg < len - 4 ? 36
                        : Math.max(0, len - 1 - posInSeg);
                setIntQuietly(SHEEP_EAT_TICK, living, eat);
            } else if (phase == PREVIEW_SPECIAL_SWELL) {
                // CreeperRenderer pumps the scale and flashes the white
                // overlay off getSwelling(): rise, hold, fall - no fuse.
                setIntQuietly(CREEPER_OLD_SWELL, living, previewMobSwellCurve(Math.max(0, posInSeg - 1), len));
                setIntQuietly(CREEPER_SWELL, living, previewMobSwellCurve(posInSeg, len));
            } else if (phase == PREVIEW_SPECIAL_STARE && living instanceof EnderMan enderman) {
                // The stare pose reads model.creepy, which EndermanRenderer
                // copies from isCreepy(): the public setTarget sets the synced
                // flag (null clears it); no ticking, so no scream sound.
                enderman.setTarget(Minecraft.getInstance().player);
            } else if (phase == PREVIEW_SPECIAL_SPELL && living instanceof SpellcasterIllager spellcaster) {
                // SPELLCASTING arm pose reads isCastingSpell() from the synced
                // data; the call goes through reflection (the enum is protected).
                setSpellQuietly(spellcaster, SPELL_FANGS);
            }
        }
        // Transition-based flags clear outside their windows (idempotent
        // writes; a mob matches at most one special).
        if (living instanceof EnderMan enderman && phase != PREVIEW_SPECIAL_STARE) {
            enderman.setTarget(null);
        } else if (living instanceof SpellcasterIllager spellcaster && phase != PREVIEW_SPECIAL_SPELL) {
            setSpellQuietly(spellcaster, SPELL_NONE);
        }
    }

    /** Armor preview on the shared preview player: equip the piece (its
     *  {@code ArmorItem} slot) and render the player wearing it — the worn
     *  look on the viewer's own skin (2026-11-27: replaced the retired
     *  invisible armor stand; armor layers registered on the player
     *  renderer, the common shape for modded armors, now come along).
     *  Degrades to the flat icon when the carrier or the install fails.
     *  Animal armor (wolf/horse) is not an {@code ArmorItem} and stays
     *  uncovered. */
    private static void renderArmorPlayerPreview(PoseStack pose, ItemStack stack, LivingEntity player,
                                                 int cx, int cy, Quat rotation, float scale) {
        LivingEntity carrier = armorPlayerInstance(player.level);
        if (carrier != null && armorInstallOnPreview(carrier, stack)) {
            ModelBounds bounds = armorPreviewBounds(stack, carrier);
            if (bounds != NO_BOUNDS && renderEntityPreview(pose, carrier, bounds, cx, cy, rotation, scale)) {
                return;
            }
        }
        renderItem2D(player, pose, stack, cx, cy, scale);
    }

    /** Cache key slot for the armor player carrier inside its own holder
     *  (not {@link #ENTITY_PREVIEW_INSTANCES} — the animation tick must
     *  never drive the carrier: it would strut in place behind armor). */
    private static RemotePlayer armorPlayerCarrier;
    private static Level armorPlayerCarrierLevel;

    /** The shared preview player (viewer's own skin), parked at y=64 facing
     *  the camera; rebuilt when the world changes. */
    private static LivingEntity armorPlayerInstance(Level level) {
        if (armorPlayerCarrier != null && armorPlayerCarrierLevel == level) {
            return armorPlayerCarrier;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(level instanceof ClientLevel clientLevel)) {
            return null;
        }
        try {
            RemotePlayer carrier = new PreviewPlayer(clientLevel, mc.player.getGameProfile());
            carrier.setPos(0.0D, 64.0D, 0.0D);
            carrier.setYRot(180.0F);
            carrier.setXRot(0.0F);
            armorPlayerCarrier = carrier;
            armorPlayerCarrierLevel = level;
            LOGGER.info("[csgobox] armor preview: player carrier ready");
            return carrier;
        } catch (Throwable t) {
            LOGGER.warn("Armor preview player creation failed", t);
            return null;
        }
    }

    // ===================== Person-view character (agent dropdown) =====================

    /** Character worn by the shared preview player: the viewer's own skin
     *  (SELF), the vanilla default character (DEFAULT) or another online
     *  player's skin (PLAYER, server mode), chosen from the CS2-style
     *  agent dropdown on the inspect screen's person view. */
    public enum PersonPreviewSkin {
        SELF,
        DEFAULT,
        PLAYER
    }

    /** Fixed profile id for the vanilla default character: on this line
     *  DefaultPlayerSkin.getDefaultSkin(UUID) picks steve/alex by
     *  floorMod(hashCode, 18) == 0 (alex) or not (steve), so this id
     *  resolves steve (the legacy lines share the exact rule and method
     *  names). The slim default (alex) would be
     *  00000012-0000-0000-0000-000000000000 if a second default character
     *  is ever wanted. */
    private static final UUID SKIN_DEFAULT_UUID = UUID.fromString("0000000f-0000-0000-0000-000000000000");

    /** Current person-view character. Static on purpose: the preview player
     *  is a shared cached instance and CS2 keeps the picked agent across
     *  screens; set only from the inspect screen's dropdown. */
    private static PersonPreviewSkin personPreviewSkin = PersonPreviewSkin.SELF;

    /** The character picked in the inspect screen's agent dropdown. */
    public static PersonPreviewSkin personPreviewSkin() {
        return personPreviewSkin;
    }

    /** Switches the person-view character between the fixed entries; the
     *  shared carrier needs no rebuild since the skin is read per frame
     *  via the PreviewPlayer overrides. The PLAYER entry goes through
     *  {@link #setPersonPreviewPlayer} instead. */
    public static void setPersonPreviewSkin(PersonPreviewSkin skin) {
        if (skin == null || skin == PersonPreviewSkin.PLAYER) {
            return;
        }
        personPreviewSkin = skin;
        personPreviewPlayerUuid = null;
        personPreviewPlayerName = "";
        personPreviewPlayerSkin = null;
        personPreviewPlayerModel = null;
        personPreviewPlayerCape = null;
    }

    /** Online player carried by the preview in PLAYER mode. Texture, model
     *  name and cape are read live from the connection's player list every
     *  frame (this also follows async skin swaps, e.g. CustomSkinLoader's
     *  late loads); the click-time snapshot here is only the offline
     *  fallback. */
    private static ResourceLocation personPreviewPlayerSkin;
    private static String personPreviewPlayerModel;
    private static ResourceLocation personPreviewPlayerCape;
    /** The PLAYER target's profile id and name; the name keeps the toolbar
     *  label stable while the target is offline. */
    private static UUID personPreviewPlayerUuid;
    private static String personPreviewPlayerName = "";

    /** The PLAYER target's profile id (null on the fixed entries). */
    public static UUID personPreviewPlayerUuid() {
        return personPreviewPlayerUuid;
    }

    /** The PLAYER target's name ("" outside PLAYER mode). */
    public static String personPreviewPlayerName() {
        return personPreviewPlayerName;
    }

    /** Shows a specific online player's resolved look (the server-mode
     *  entries of the inspect screen's agent dropdown). */
    public static void setPersonPreviewPlayer(UUID uuid, String name,
            ResourceLocation skin, String model, ResourceLocation cape) {
        if (uuid == null || skin == null || model == null) {
            return;
        }
        personPreviewSkin = PersonPreviewSkin.PLAYER;
        personPreviewPlayerUuid = uuid;
        personPreviewPlayerName = name == null ? "" : name;
        personPreviewPlayerSkin = skin;
        personPreviewPlayerModel = model;
        personPreviewPlayerCape = cape;
    }

    /** The PLAYER target's live PlayerInfo: reading per frame follows
     *  asynchronous skin swaps (vanilla's first fetch and skin mods like
     *  CustomSkinLoader both land there) instead of freezing the
     *  click-time copy; the snapshot fields are refreshed along the way
     *  so the offline fallback keeps the last seen look. Null while the
     *  target is offline. */
    private static PlayerInfo livePersonPreviewPlayerInfo() {
        if (personPreviewSkin != PersonPreviewSkin.PLAYER || personPreviewPlayerUuid == null) {
            return null;
        }
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        PlayerInfo info = connection == null
                ? null : connection.getPlayerInfo(personPreviewPlayerUuid);
        if (info != null) {
            personPreviewPlayerSkin = info.getSkinLocation();
            personPreviewPlayerModel = info.getModelName();
            personPreviewPlayerCape = info.getCapeLocation();
        }
        return info;
    }

    /** RemotePlayer subclass so modded player layers run untouched; the
     *  name plate is suppressed at the entity level. */
    private static final class PreviewPlayer extends RemotePlayer {
        private PreviewPlayer(ClientLevel level, GameProfile profile) {
            super(level, profile);
        }

        @Override
        public boolean shouldShowName() {
            return false;
        }

        /** The agent dropdown's chosen character (no PlayerSkin record on
         *  this line, so texture, model name and cloak are overridden
         *  separately; the default skin carries no cape, which drops the
         *  viewer's own cape while it is shown — CS2 agents have no capes
         *  either, while PLAYER keeps the picked player's own). */
        @Override
        public ResourceLocation getSkinTextureLocation() {
            switch (personPreviewSkin) {
                case DEFAULT:
                    return DefaultPlayerSkin.getDefaultSkin(SKIN_DEFAULT_UUID);
                case PLAYER: {
                    PlayerInfo info = livePersonPreviewPlayerInfo();
                    if (info != null) {
                        return info.getSkinLocation();
                    }
                    return personPreviewPlayerSkin != null
                            ? personPreviewPlayerSkin : super.getSkinTextureLocation();
                }
                default:
                    return super.getSkinTextureLocation();
            }
        }

        /** The dispatcher bakes one renderer per model name, so this and the
         *  texture override switch together. */
        @Override
        public String getModelName() {
            switch (personPreviewSkin) {
                case DEFAULT:
                    return DefaultPlayerSkin.getSkinModelName(SKIN_DEFAULT_UUID);
                case PLAYER: {
                    PlayerInfo info = livePersonPreviewPlayerInfo();
                    if (info != null) {
                        return info.getModelName();
                    }
                    return personPreviewPlayerModel != null
                            ? personPreviewPlayerModel : super.getModelName();
                }
                default:
                    return super.getModelName();
            }
        }

        @Override
        public ResourceLocation getCloakTextureLocation() {
            if (personPreviewSkin == PersonPreviewSkin.SELF) {
                return super.getCloakTextureLocation();
            }
            // PLAYER shows the picked player's cape (null = none, read
            // live so CustomSkinLoader capes follow), DEFAULT drops the
            // viewer's own because the default skins carry none.
            if (personPreviewSkin == PersonPreviewSkin.PLAYER) {
                PlayerInfo info = livePersonPreviewPlayerInfo();
                return info != null ? info.getCapeLocation() : personPreviewPlayerCape;
            }
            return null;
        }
    }

    /** Equips {@code stack} into its {@code ArmorItem} slot on the shared
     *  carrier: every equipment slot is wiped first (the carrier is shared
     *  across inspections — stale pieces must not linger). */
    private static boolean armorInstallOnPreview(LivingEntity carrier, ItemStack stack) {
        try {
            EquipmentSlot slot = ((ArmorItem) stack.getItem()).getSlot();
            for (EquipmentSlot clearSlot : EquipmentSlot.values()) {
                carrier.setItemSlot(clearSlot, ItemStack.EMPTY);
            }
            carrier.setItemSlot(slot, stack);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("Armor preview install failed for {}",
                    ForgeRegistries.ITEMS.getKey(stack.getItem()), t);
            return false;
        }
    }

    /** Bounds of an armor piece worn by the shared preview player, cached
     *  per item id (the carrier is constant but its worn model varies per
     *  piece). The carrier must already be equipped when probing. */
    private static final java.util.Map<String, Object> ARMOR_PROBE_BOUNDS = new java.util.HashMap<>();

    private static ModelBounds armorPreviewBounds(ItemStack stack, Entity carrier) {
        String cacheKey = ForgeRegistries.ITEMS.getKey(stack.getItem()).toString();
        Object cached = ARMOR_PROBE_BOUNDS.get(cacheKey);
        if (cached instanceof ModelBounds bounds) {
            return bounds;
        }
        ModelBounds bounds = probeEntityBounds(carrier);
        if (bounds == NO_BOUNDS) {
            LOGGER.info("[csgobox] armor preview: {} probe empty; staying on the flat icon", cacheKey);
        } else {
            LOGGER.info("[csgobox] armor preview: {} span={} (player-carrier fit)", cacheKey, bounds.span());
        }
        ARMOR_PROBE_BOUNDS.put(cacheKey, bounds);
        return bounds;
    }

    public static void renderPersonHeldPreview(PoseStack pose, ItemStack stack, LivingEntity player,
                                               int cx, int cy, float mouseX, float mouseY, float scale) {
        LivingEntity carrier = armorPlayerInstance(player.level);
        if (carrier != null && player != null && personInstallOnPreview(carrier, stack, player)) {
            ModelBounds bounds = personPreviewBounds(stack, carrier);
            if (bounds != NO_BOUNDS) {
                float centreX = cx + 8F * scale;
                float centreY = cy + 8F * scale;
                float yawOff = Math.max(-35F, Math.min(35F, (centreX - mouseX) * 0.6F));
                float pitchOff = Math.max(-25F, Math.min(25F, (mouseY - centreY) * 0.4F));
                carrier.yBodyRot = yawOff;
                carrier.yBodyRotO = carrier.yBodyRot;
                carrier.yHeadRot = yawOff;
                carrier.yHeadRotO = carrier.yHeadRot;
                carrier.setXRot(pitchOff);
                carrier.xRotO = pitchOff;
                if (renderEntityPreview(pose, carrier, bounds, cx, cy,
                        Quat.fromAxisAngle(0F, 1F, 0F, 0F), scale)) {
                    return;
                }
            }
        }
        renderItem2D(player, pose, stack, cx, cy, scale);
    }

    /** Equips the shared carrier as "the viewer right now": armor and
     *  offhand copied from the viewer, main hand replaced by the inspected
     *  item. Every equipment slot is wiped first (shared-carrier
     *  discipline). */
    private static boolean personInstallOnPreview(LivingEntity carrier, ItemStack stack, LivingEntity viewer) {
        try {
            for (EquipmentSlot clearSlot : EquipmentSlot.values()) {
                carrier.setItemSlot(clearSlot, ItemStack.EMPTY);
            }
            carrier.setItemSlot(EquipmentSlot.HEAD, viewer.getItemBySlot(EquipmentSlot.HEAD));
            carrier.setItemSlot(EquipmentSlot.CHEST, viewer.getItemBySlot(EquipmentSlot.CHEST));
            carrier.setItemSlot(EquipmentSlot.LEGS, viewer.getItemBySlot(EquipmentSlot.LEGS));
            carrier.setItemSlot(EquipmentSlot.FEET, viewer.getItemBySlot(EquipmentSlot.FEET));
            carrier.setItemSlot(EquipmentSlot.OFFHAND, viewer.getItemBySlot(EquipmentSlot.OFFHAND));
            carrier.setItemSlot(EquipmentSlot.MAINHAND, stack);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("Person preview install failed for {}",
                    ForgeRegistries.ITEMS.getKey(stack.getItem()), t);
            return false;
        }
    }

    /** Bounds of the person-held carrier, cached per item id (the span
     *  of a player model barely moves with armor; probing every frame
     *  is waste). The carrier must already be equipped when probing. */
    private static final java.util.Map<String, Object> PERSON_PROBE_BOUNDS = new java.util.HashMap<>();

    private static ModelBounds personPreviewBounds(ItemStack stack, Entity carrier) {
        String cacheKey = "person:" + ForgeRegistries.ITEMS.getKey(stack.getItem()).toString();
        Object cached = PERSON_PROBE_BOUNDS.get(cacheKey);
        if (cached instanceof ModelBounds bounds) {
            return bounds;
        }
        ModelBounds bounds = probeEntityBounds(carrier);
        if (bounds == NO_BOUNDS) {
            LOGGER.info("[csgobox] person preview: {} probe empty; staying on the flat icon", cacheKey);
        } else {
            LOGGER.info("[csgobox] person preview: {} span={} (player-carrier fit)", cacheKey, bounds.span());
        }
        PERSON_PROBE_BOUNDS.put(cacheKey, bounds);
        return bounds;
    }

    /** The dispatcher's private shadow switch ({@code shouldRenderShadow}),
     *  resolved once via reflection. The shadow pass must be suppressed
     *  around preview renders because the preview entities are fully
     *  visible; null when reflection fails — previews then keep the shadow
     *  pass (cosmetic only). */
    private static final Field ENTITY_SHADOW_FLAG = resolveEntityShadowFlag();

    private static Field resolveEntityShadowFlag() {
        try {
            Field field = EntityRenderDispatcher.class.getDeclaredField("shouldRenderShadow");
            field.setAccessible(true);
            return field;
        } catch (Throwable t) {
            LOGGER.warn("Entity preview: cannot reach the dispatcher shadow flag; previews keep the shadow pass", t);
            return null;
        }
    }

    /** Renders a preview entity through the entity dispatcher with the shadow
     *  pass temporarily disabled (save/restore around the call, render thread
     *  only — the dispatcher is a global singleton). */
    private static void renderPreviewEntity(Entity entity, PoseStack stack, MultiBufferSource source) {
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        boolean saved = true;
        boolean toggled = false;
        if (ENTITY_SHADOW_FLAG != null) {
            try {
                saved = ENTITY_SHADOW_FLAG.getBoolean(dispatcher);
                ENTITY_SHADOW_FLAG.setBoolean(dispatcher, false);
                toggled = true;
            } catch (Throwable ignored) {
                toggled = false;
            }
        }
        try {
            dispatcher.render(entity, 0.0D, 0.0D, 0.0D, 0.0F, 1.0F, stack, source, 15728880);
        } finally {
            if (toggled) {
                try {
                    ENTITY_SHADOW_FLAG.setBoolean(dispatcher, saved);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ===================== TACZ bedrock preview (zero compile refs) =====================

    /** TACZ item namespace — the namespace check alone proves the mod is
     *  loaded (same gate style as the SBW previews); the client classes
     *  below resolve only after the gate, so nothing TACZ is ever touched
     *  without the mod. */
    private static final String TACZ_MOD_ID = "tacz";

    private static final Class<?> TACZ_TIMELESS_API = resolveTaczClass("com.tacz.guns.api.TimelessAPI");
    private static final Class<?> TACZ_GUN_API = resolveTaczClass("com.tacz.guns.api.item.IGun");
    private static final Class<?> TACZ_AMMO_API = resolveTaczClass("com.tacz.guns.api.item.IAmmo");
    private static final Class<?> TACZ_ATTACHMENT_API = resolveTaczClass("com.tacz.guns.api.item.IAttachment");
    private static final Class<?> TACZ_ANIMATED_MODEL =
            resolveTaczClass("com.tacz.guns.client.model.BedrockAnimatedModel");
    private static final Class<?> TACZ_CUBE_BOX =
            resolveTaczClass("com.tacz.guns.client.model.bedrock.BedrockCubeBox");
    private static final Class<?> TACZ_CUBE_PER_FACE =
            resolveTaczClass("com.tacz.guns.client.model.bedrock.BedrockCubePerFace");

    private static Class<?> resolveTaczClass(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Reflection accessor caches (all members are public on TACZ 1.1.4;
     *  javap-verified 2026-11-27). */
    private static final java.util.Map<String, Field> TACZ_FIELDS = new java.util.HashMap<>();
    private static final java.util.Map<String, Method> TACZ_METHODS = new java.util.HashMap<>();

    private static Field taczField(Class<?> owner, String name) {
        String key = owner.getName() + '#' + name;
        Field cached = TACZ_FIELDS.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            Field field = owner.getField(name);
            field.setAccessible(true);
            TACZ_FIELDS.put(key, field);
            return field;
        } catch (Throwable t) {
            TACZ_FIELDS.put(key, null);
            return null;
        }
    }

    private static Method taczMethod(Class<?> owner, String name, Class<?>... params) {
        String key = owner.getName() + '#' + name + Arrays.toString(params);
        Method cached = TACZ_METHODS.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            Method method = owner.getMethod(name, params);
            method.setAccessible(true);
            TACZ_METHODS.put(key, method);
            return method;
        } catch (Throwable t) {
            TACZ_METHODS.put(key, null);
            return null;
        }
    }

    private static float floatField(Object obj, String name) {
        Field field = obj == null ? null : taczField(obj.getClass(), name);
        if (field == null) {
            return 0.0F;
        }
        try {
            return field.getFloat(obj);
        } catch (Throwable t) {
            return 0.0F;
        }
    }

    private static boolean boolField(Object obj, String name) {
        Field field = obj == null ? null : taczField(obj.getClass(), name);
        if (field == null) {
            return false;
        }
        try {
            return field.getBoolean(obj);
        } catch (Throwable t) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T objectField(Object obj, String name) {
        Field field = obj == null ? null : taczField(obj.getClass(), name);
        if (field == null) {
            return null;
        }
        try {
            return (T) field.get(obj);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Fallback for TACZ stacks whose pack ships no bedrock model/uv texture
     *  (default-pack extended magazines are slot-only): draw the inventory
     *  icon the way TACZ's own renderer does, so a 3D preview is never blank.
     *  One INFO line per stack kind/id keeps the diagnosis visible without
     *  spamming the frame loop. */
    private static final java.util.Set<String> TACZ_FLAT_ICON_LOGGED = new java.util.HashSet<>();

    private static void drawTaczFlatIcon(LivingEntity player, PoseStack pose, ItemStack item,
                                         int cx, int cy, float scale, String kind, Object id) {
        if (TACZ_FLAT_ICON_LOGGED.add(kind + ":" + id)) {
            LOGGER.info("[csgobox] TACZ {} '{}' ships no bedrock model; preview uses the slot icon",
                    kind, id);
        }
        renderItem2D(player, pose, item, cx, cy, scale);
    }

    /** The 3D pass for TACZ items. Returns true when the item is a TACZ
     *  gun/ammo/attachment and the preview handled it (possibly drawing
     *  nothing while the gun pack content is still loading — the generic
     *  path would paint the missing-texture checkerboard); false falls
     *  through to the vanilla flow (non-gun TACZ items like workbenches
     *  render there). */
    static boolean renderTaczPreview(PoseStack pose, ItemStack item, LivingEntity player,
                                     int cx, int cy, Quat rotation, float scale) {
        if (TACZ_TIMELESS_API == null
                || !TACZ_MOD_ID.equals(item.getItem().getRegistryName().getNamespace())) {
            return false;
        }
        try {
            if (TACZ_GUN_API != null && TACZ_GUN_API.isInstance(item.getItem())) {
                Object gunApi = taczMethod(TACZ_GUN_API, "getIGunOrNull", ItemStack.class)
                        .invoke(null, item);
                Object gunId = gunApi == null ? null
                        : taczMethod(TACZ_GUN_API, "getGunId", ItemStack.class).invoke(gunApi, item);
                if (gunId == null) {
                    return true;
                }
                java.util.Optional<?> index = (java.util.Optional<?>) taczMethod(
                        TACZ_TIMELESS_API, "getClientGunIndex", ResourceLocation.class).invoke(null, gunId);
                if (index.isEmpty()) {
                    return true;
                }
                Object display = taczMethod(index.get().getClass(), "getDefaultDisplay").invoke(index.get());
                Object model = display == null ? null
                        : taczMethod(display.getClass(), "getGunModel").invoke(display);
                Object texture = display == null ? null
                        : taczMethod(display.getClass(), "getModelTexture").invoke(display);
                if (model == null || texture == null) {
                    return true;
                }
                renderTaczBedrockModel3D(pose, item, cx, cy, rotation, scale, model,
                        (ResourceLocation) texture,
                        (List<Object>) taczMethod(model.getClass(), "getFixedOriginPath").invoke(model),
                        true);
                return true;
            }
            Object api;
            Object id;
            if (TACZ_AMMO_API != null && TACZ_AMMO_API.isInstance(item.getItem())) {
                api = taczMethod(TACZ_AMMO_API, "getIAmmoOrNull", ItemStack.class).invoke(null, item);
                id = api == null ? null
                        : taczMethod(TACZ_AMMO_API, "getAmmoId", ItemStack.class).invoke(api, item);
                if (id == null) {
                    return true;
                }
                java.util.Optional<?> index = (java.util.Optional<?>) taczMethod(
                        TACZ_TIMELESS_API, "getClientAmmoIndex", ResourceLocation.class).invoke(null, id);
                if (index.isEmpty()) {
                    return true;
                }
                Object model = taczMethod(index.get().getClass(), "getAmmoModel").invoke(index.get());
                Object texture = taczMethod(index.get().getClass(), "getModelTextureLocation").invoke(index.get());
                if (model == null || texture == null) {
                    // No bedrock model in the pack: TACZ's own renderer falls
                    // back to the flat slot icon (it does so for ammo even in
                    // GUI). Draw the same icon instead of a blank preview.
                    drawTaczFlatIcon(player, pose, item, cx, cy, scale, "ammo", id);
                    return true;
                }
                renderTaczBedrockModel3D(pose, item, cx, cy, rotation, scale, model,
                        (ResourceLocation) texture,
                        (List<Object>) taczMethod(model.getClass(), "getFixedOriginPath").invoke(model),
                        false);
                return true;
            }
            if (TACZ_ATTACHMENT_API != null && TACZ_ATTACHMENT_API.isInstance(item.getItem())) {
                api = taczMethod(TACZ_ATTACHMENT_API, "getIAttachmentOrNull", ItemStack.class).invoke(null, item);
                id = api == null ? null
                        : taczMethod(TACZ_ATTACHMENT_API, "getAttachmentId", ItemStack.class).invoke(api, item);
                if (id == null) {
                    return true;
                }
                java.util.Optional<?> index = (java.util.Optional<?>) taczMethod(
                        TACZ_TIMELESS_API, "getClientAttachmentIndex", ResourceLocation.class).invoke(null, id);
                if (index.isEmpty()) {
                    return true;
                }
                Object model = taczMethod(index.get().getClass(), "getAttachmentModel").invoke(index.get());
                Object texture = taczMethod(index.get().getClass(), "getModelTexture").invoke(index.get());
                if (model == null || texture == null) {
                    // Attachments may ship only a slot texture (default-pack
                    // extended magazines have no bedrock model at all).
                    // TACZ's own renderer draws a flat slot quad for those;
                    // draw the same icon so the preview is not blank.
                    drawTaczFlatIcon(player, pose, item, cx, cy, scale, "attachment", id);
                    return true;
                }
                // Attachment models define no positioning node (null path —
                // same as TACZ's own renderer guard): raw authored pose.
                renderTaczBedrockModel3D(pose, item, cx, cy, rotation, scale, model,
                        (ResourceLocation) texture, null, false);
                return true;
            }
        } catch (Throwable t) {
            LOGGER.warn("TACZ preview render failed; falling through to the generic path", t);
        }
        return false;
    }

    /** Shared 3D body for every TACZ bedrock model (1.20.1-era strategy
     *  port, reflection edition): walk-based auto-fit with staging-bone
     *  pruning, the FIXED positioning-node rotation walk, envelope-centre
     *  pivoting and the mirror-conjugated drag. */
    private static void renderTaczBedrockModel3D(PoseStack pose, ItemStack item, int cx, int cy,
                                                 Quat rotation, float scale, Object model,
                                                 ResourceLocation texture, List<Object> fixedOriginPath,
                                                 boolean gunOverload) {
        if (TACZ_ANIMATED_MODEL != null && TACZ_ANIMATED_MODEL.isInstance(model)) {
            try {
                taczMethod(model.getClass(), "cleanAnimationTransform").invoke(model);
            } catch (Throwable ignored) {
            }
        }
        ModelBounds bounds = bedrockBoundsReflect(model);
        float fitScale = fitScaleFor(bounds.span(), scale);
        pose.pushPose();
        pose.translate(cx + 8.0F * scale, cy + 8.0F * scale, 100.0F);
        pose.scale(1.0F, -1.0F, 1.0F);
        // Mirror-conjugated drag to pair with the cancelling flip below
        // (same convention as the 1.20.1 strategy — 2026-11-21 grip-up report).
        float qx = rotation.x(), qy = rotation.y(), qz = rotation.z(), qw = rotation.w();
        float qlen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qlen > 1.0E-6F) {
            qx /= qlen; qy /= qlen; qz /= qlen; qw /= qlen;
        }
        pose.mulPose(new Quaternion(-qx, qy, -qz, qw));
        // Cancel the GUI y-flip: TACZ's bedrock content arrives unflipped and
        // the outer flip alone rendered the vertical mirror of the item-frame
        // pose (grip up).
        pose.scale(1.0F, -1.0F, 1.0F);
        applyOriginPathRotation(pose, fixedOriginPath);
        pose.scale(16.0F * fitScale, 16.0F * fitScale, 16.0F * fitScale);
        Vector3f center = bounds.center();
        pose.translate(-center.x(), -center.y(), -center.z());
        Lighting.setupForEntityInInventory();
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        modelViewStack.mulPoseMatrix(pose.last().pose());
        RenderSystem.applyModelViewMatrix();
        PoseStack renderStack = REUSABLE_POSE_STACK;
        renderStack.setIdentity();
        // Hide the pruned staging bones around the draw (parked belt-link
        // copies would float mid-air beside the fitted gun).
        List<Object> staging = bedrockStagingReflect(model);
        boolean[] savedVisibility = null;
        if (!staging.isEmpty()) {
            savedVisibility = new boolean[staging.size()];
            for (int i = 0; i < staging.size(); i++) {
                savedVisibility[i] = boolField(staging.get(i), "visible");
                try {
                    taczField(staging.get(i).getClass(), "visible").set(staging.get(i), false);
                } catch (Throwable ignored) {
                }
            }
        }
        RenderType renderType = RenderType.entityCutout(texture);
        try {
            if (gunOverload) {
                taczMethod(model.getClass(), "render", PoseStack.class, ItemStack.class,
                        ItemTransforms.TransformType.class, RenderType.class, int.class, int.class)
                        .invoke(model, renderStack, item, ItemTransforms.TransformType.GUI,
                                renderType, 0xF000F0, OverlayTexture.NO_OVERLAY);
            } else {
                taczMethod(model.getClass(), "render", PoseStack.class,
                        ItemTransforms.TransformType.class, RenderType.class, int.class, int.class)
                        .invoke(model, renderStack, ItemTransforms.TransformType.GUI,
                                renderType, 0xF000F0, OverlayTexture.NO_OVERLAY);
            }
            if (TACZ_ANIMATED_MODEL != null && TACZ_ANIMATED_MODEL.isInstance(model)) {
                try {
                    taczMethod(model.getClass(), "cleanAnimationTransform").invoke(model);
                } catch (Throwable ignored) {
                }
            }
            Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        } catch (Throwable t) {
            LOGGER.warn("TACZ bedrock model render failed in 3D preview", t);
        } finally {
            if (savedVisibility != null) {
                for (int i = 0; i < staging.size(); i++) {
                    try {
                        taczField(staging.get(i).getClass(), "visible").set(staging.get(i), savedVisibility[i]);
                    } catch (Throwable ignored) {
                    }
                }
            }
            modelViewStack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.enableDepthTest();
            pose.popPose();
        }
    }

    private static void applyOriginPathRotation(PoseStack pose, List<Object> originPath) {
        if (originPath == null) {
            return;
        }
        for (int i = originPath.size() - 1; i >= 0; i--) {
            Object bone = originPath.get(i);
            pose.mulPose(Vector3f.XN.rotation(floatField(bone, "xRot")));
            pose.mulPose(Vector3f.YN.rotation(floatField(bone, "yRot")));
            pose.mulPose(Vector3f.ZN.rotation(floatField(bone, "zRot")));
        }
    }

    /** Parent→child transformed-pivot distance above which a bone subtree is
     *  excluded from the envelope (staging copies parked far off the model;
     *  same constant as the 1.20.1 walk). */
    private static final float STAGING_BONE_STEP = 4.0F;

    private static final java.util.Map<Object, ModelBounds> TACZ_MODEL_BOUNDS = new java.util.HashMap<>();
    private static final java.util.Map<Object, List<Object>> TACZ_MODEL_STAGING = new java.util.HashMap<>();

    /** Centre + span of a TACZ bedrock model's default-pose bounding box
     *  (block units), walked once per model via the bone index with base
     *  bone rotations. Cache keyed by the model singleton itself. */
    private static ModelBounds bedrockBoundsReflect(Object model) {
        Object cached = TACZ_MODEL_BOUNDS.get(model);
        if (cached instanceof ModelBounds bounds) {
            return bounds;
        }
        float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
        float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        List<Object> staging = null;
        try {
            java.util.Map<String, Object> indexBones =
                    (java.util.Map<String, Object>) taczMethod(model.getClass(), "getIndexBones").invoke(model);
            if (indexBones != null) {
                for (java.util.Map.Entry<String, Object> bone : indexBones.entrySet()) {
                    String parent = (String) taczMethod(bone.getValue().getClass(), "getParent")
                            .invoke(bone.getValue());
                    if (parent != null && indexBones.containsKey(parent)) {
                        continue; // reached through its parent
                    }
                    Object part = taczMethod(model.getClass(), "getNode", String.class)
                            .invoke(model, bone.getKey());
                    if (part != null) {
                        staging = collectPartBoundsReflect(part, new PoseStack(), new Vector3f(0.0F, 0.0F, 0.0F),
                                min, max, staging);
                    }
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("TACZ bedrock model walk failed for {}", model.getClass().getSimpleName(), t);
        }
        ModelBounds bounds;
        if (min[0] == Float.MAX_VALUE) {
            bounds = NO_BOUNDS;
        } else {
            bounds = new ModelBounds(
                    new Vector3f((min[0] + max[0]) / 2.0F, (min[1] + max[1]) / 2.0F, (min[2] + max[2]) / 2.0F),
                    Math.max(max[0] - min[0], Math.max(max[1] - min[1], max[2] - min[2])));
        }
        TACZ_MODEL_BOUNDS.put(model, bounds);
        TACZ_MODEL_STAGING.put(model, staging == null ? java.util.List.of() : staging);
        return bounds;
    }

    private static List<Object> bedrockStagingReflect(Object model) {
        List<Object> staging = TACZ_MODEL_STAGING.get(model);
        return staging == null ? java.util.List.of() : staging;
    }

    /** Accumulates {@code part}'s default-pose envelope (PoseStack-era walk:
     *  the 1.18.2 Matrix4f has no per-axis rotate, so the recursion carries a
     *  PoseStack and mirrors BedrockPart.translateAndRotateAndScale with the
     *  animation state cleared); prunes staging subtrees instead of
     *  measuring them. {@code parentPivot} is the caller's transformed pivot
     *  (block units, walk space). */
    private static List<Object> collectPartBoundsReflect(Object part, PoseStack walk, Vector3f parentPivot,
                                                         float[] min, float[] max,
                                                         List<Object> staging) {
        if (!boolField(part, "visible")) {
            return staging;
        }
        walk.pushPose();
        walk.translate(floatField(part, "offsetX") + floatField(part, "x") / 16.0F,
                floatField(part, "offsetY") + floatField(part, "y") / 16.0F,
                floatField(part, "offsetZ") + floatField(part, "z") / 16.0F);
        float zRot = floatField(part, "zRot");
        float yRot = floatField(part, "yRot");
        float xRot = floatField(part, "xRot");
        if (zRot != 0.0F) {
            walk.mulPose(Vector3f.ZP.rotation(zRot));
        }
        if (yRot != 0.0F) {
            walk.mulPose(Vector3f.YP.rotation(yRot));
        }
        if (xRot != 0.0F) {
            walk.mulPose(Vector3f.XP.rotation(xRot));
        }
        Quaternion addQuat = objectField(part, "additionalQuaternion");
        if (addQuat != null && (addQuat.r() != 1.0F || addQuat.i() != 0.0F
                || addQuat.j() != 0.0F || addQuat.k() != 0.0F)) {
            walk.mulPose(addQuat);
        }
        walk.scale(floatField(part, "xScale"), floatField(part, "yScale"), floatField(part, "zScale"));
        Vector3f pivot = new Vector3f(0.0F, 0.0F, 0.0F);
        transformPoint(walk.last().pose(), pivot);
        float dx = pivot.x() - parentPivot.x();
        float dy = pivot.y() - parentPivot.y();
        float dz = pivot.z() - parentPivot.z();
        if ((float) Math.sqrt(dx * dx + dy * dy + dz * dz) > STAGING_BONE_STEP) {
            staging = addStagingSubtreeReflect(part, staging);
            walk.popPose();
            return staging;
        }
        List<Object> cubes = objectField(part, "cubes");
        if (cubes != null) {
            Matrix4f poseMatrix = walk.last().pose();
            for (Object cube : cubes) {
                addBoxCornersReflect(poseMatrix,
                        floatField(cube, "minX") / 16.0F, floatField(cube, "minY") / 16.0F,
                        floatField(cube, "minZ") / 16.0F,
                        floatField(cube, "maxX") / 16.0F, floatField(cube, "maxY") / 16.0F,
                        floatField(cube, "maxZ") / 16.0F, min, max);
            }
        }
        List<Object> children = objectField(part, "children");
        if (children != null) {
            for (Object child : children) {
                staging = collectPartBoundsReflect(child, walk, pivot, min, max, staging);
            }
        }
        walk.popPose();
        return staging;
    }

    private static List<Object> addStagingSubtreeReflect(Object root, List<Object> out) {
        if (out == null) {
            out = new java.util.ArrayList<>();
        }
        out.add(root);
        List<Object> children = objectField(root, "children");
        if (children != null) {
            for (Object child : children) {
                addStagingSubtreeReflect(child, out);
            }
        }
        return out;
    }

    private static void addBoxCornersReflect(Matrix4f m, float mnX, float mnY, float mnZ,
                                             float mxX, float mxY, float mxZ,
                                             float[] min, float[] max) {
        Vector3f v = new Vector3f(0.0F, 0.0F, 0.0F);
        v.set(mnX, mnY, mnZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mnX, mnY, mxZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mnX, mxY, mnZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mnX, mxY, mxZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mxX, mnY, mnZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mxX, mnY, mxZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mxX, mxY, mnZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
        v.set(mxX, mxY, mxZ);
        transformPoint(m, v);
        accumulateCorner(v, min, max);
    }

    private static void accumulateCorner(Vector3f v, float[] min, float[] max) {
        min[0] = Math.min(min[0], v.x());
        min[1] = Math.min(min[1], v.y());
        min[2] = Math.min(min[2], v.z());
        max[0] = Math.max(max[0], v.x());
        max[1] = Math.max(max[1], v.y());
        max[2] = Math.max(max[2], v.z());
    }
}
