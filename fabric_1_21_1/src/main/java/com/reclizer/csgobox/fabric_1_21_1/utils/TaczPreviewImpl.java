package com.reclizer.csgobox.fabric_1_21_1.utils;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.reclizer.csgobox.utils.Quat;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.index.ClientAmmoIndex;
import com.tacz.guns.client.resource.pojo.model.BonesItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Matrix4fStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * TACZ preview runtime: every {@code com.tacz.*} reference in the preview
 * system lives here — never in {@link AnimRenderOps} or
 * {@link ItemPreviewStrategies}, whose classes load on every screen and
 * whose verification must not resolve TACZ types when the mod is absent.
 * Reached only through the neutral {@link TaczPreview} gate, so this
 * class is not loaded at all without TACZ.
 */
final class TaczPreviewImpl {

    private TaczPreviewImpl() {
    }

    /** Cached model-space centre of each TACZ bedrock model's default-pose
     *  bounding box (block units). Displays are singletons per id and are
     *  replaced on resource reload, so a WeakHashMap lets old models go.
     *  Keyed on the bedrock base class: guns, ammo and attachment models
     *  share the same walk since the 2026-11-25 preview extension. */
    private static final Map<BedrockModel, Vector3f> GUN_MODEL_CENTERS = new WeakHashMap<>();
    /** Cached largest-axis span (block units) of each TACZ bedrock model,
     *  keyed and lifecycle-managed like {@link #GUN_MODEL_CENTERS}. */
    private static final Map<BedrockModel, Float> GUN_MODEL_SPANS = new WeakHashMap<>();
    /** Staging subtrees pruned from each model's bounds walk (2026-11-25):
     *  bones parked far off the model by its authors, which TACZ's own
     *  renders keep out of sight only by running their animation state
     *  machine. Our preview draws the default pose, so these parts are
     *  hidden around the render — otherwise the mg338 belt copy would float
     *  mid-air beside the fitted gun. Lifecycle like the other maps. */
    private static final Map<BedrockModel, List<BedrockPart>> GUN_MODEL_STAGING = new WeakHashMap<>();
    /** One-shot INFO per gun id (2026-11-22 fabric centre report): the
     *  computed envelope centre/span of the first preview of each gun, so a
     *  wrong-centre runtime report carries hard numbers to compare with the
     *  offline model walk. */
    private static final Set<String> GUN_PREVIEW_LOGGED = new HashSet<>();

    static boolean matches(ItemStack stack) {
        return stack.getItem() instanceof IGun
                || stack.getItem() instanceof IAmmo
                || stack.getItem() instanceof IAttachment;
    }

    /** Fallback for TACZ stacks whose pack ships no bedrock model/uv texture
     *  (default-pack extended magazines are slot-only): draw the inventory
     *  icon the way TACZ's own renderer does, so a 3D preview is never blank.
     *  One INFO line per stack kind/id keeps the diagnosis visible without
     *  spamming the frame loop. Package-private: called from the TACZ preview
     *  strategy, whose render body lives here. */
    private static final java.util.Set<String> TACZ_FLAT_ICON_LOGGED = new java.util.HashSet<>();

    static void drawTaczFlatIcon(LivingEntity player, GuiGraphics gg, ItemStack item,
                                 int cx, int cy, float scale, String kind, Object id) {
        if (TACZ_FLAT_ICON_LOGGED.add(kind + ":" + id)) {
            AnimRenderOps.LOGGER.info("[csgobox] TACZ {} '{}' ships no bedrock model; preview uses the slot icon",
                    kind, id);
        }
        AnimRenderOps.renderItem2DFlat(player, gg, item, cx, cy, scale);
    }

    static void render3D(GuiGraphics gg, ItemStack stack, LivingEntity player,
                         int cx, int cy, Quat rotation, float scale) {
        if (stack.getItem() instanceof IGun) {
            Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(stack);
            // No loaded display -> nothing to draw (TACZ would fall back
            // to the missing-texture slot icon, painting a magenta
            // checkerboard).
            if (display.isEmpty() || display.get().getGunModel() == null) {
                return;
            }
            renderGunModel3D(gg, stack, cx, cy, rotation, scale,
                    display.get().getGunModel(), display.get());
            return;
        }
        if (stack.getItem() instanceof IAmmo) {
            IAmmo api = IAmmo.getIAmmoOrNull(stack);
            ResourceLocation ammoId = api == null ? null : api.getAmmoId(stack);
            Optional<ClientAmmoIndex> index = ammoId == null
                    ? Optional.empty() : TimelessAPI.getClientAmmoIndex(ammoId);
            if (index.isEmpty()) {
                // Index still loading: the icon draw could hit the
                // missing-texture checkerboard; stay blank.
                return;
            }
            if (index.get().getAmmoModel() == null
                    || index.get().getModelTextureLocation() == null) {
                // No bedrock model in the pack: TACZ's own renderer falls
                // back to the flat slot icon (it does so for ammo even in
                // GUI). Draw the same icon instead of a blank preview.
                drawTaczFlatIcon(player, gg, stack, cx, cy, scale, "ammo", ammoId);
                return;
            }
            renderBedrockModel3D(gg, stack, cx, cy, rotation, scale,
                    index.get().getAmmoModel(), index.get().getModelTextureLocation(),
                    false, index.get().getAmmoModel().getFixedOriginPath());
            return;
        }
        IAttachment api = IAttachment.getIAttachmentOrNull(stack);
        ResourceLocation attachmentId = api == null ? null : api.getAttachmentId(stack);
        Optional<ClientAttachmentIndex> index = attachmentId == null
                ? Optional.empty() : TimelessAPI.getClientAttachmentIndex(attachmentId);
        if (index.isEmpty()) {
            // Index still loading: same checkerboard guard as ammo.
            return;
        }
        if (index.get().getAttachmentModel() == null
                || index.get().getModelTexture() == null) {
            // Attachments may ship only a slot texture (default-pack
            // extended magazines have no bedrock model at all).
            // TACZ's own renderer draws a flat slot quad for those;
            // draw the same icon so the preview is not blank.
            drawTaczFlatIcon(player, gg, stack, cx, cy, scale,
                    "attachment", attachmentId);
            return;
        }
        // No fixed origin path on attachment models: TACZ's own renderer
        // keeps them in the raw mesh pose outside the GUI/slot contexts.
        renderBedrockModel3D(gg, stack, cx, cy, rotation, scale,
                index.get().getAttachmentModel(), index.get().getModelTexture(),
                false, null);
    }

    static boolean render2D(LivingEntity entity, GuiGraphics gg, ItemStack stack,
                            float x, float y, float scale) {
        // Without a loaded display/index the custom renderer paints the
        // missing-texture checkerboard across the card (guns) or nothing;
        // suppress the draw so the card frame alone shows until the
        // content is available.
        if (!slotIconAvailable(stack)) {
            return true;
        }
        // Degrade to the inventory-style flat slot icon (2026-11-20
        // preview-page report) — the fitted identity-rotation model reads
        // as a tiny stick at cell scale, while the flat icon is exactly
        // what vanilla inventories show (TACZ's GUI branch draws the
        // pack's slot texture for all three item kinds) and needs no
        // per-model rotation tuning. The real 3D model stays on the 3D
        // drag preview, which renders it with a proper rotation.
        AnimRenderOps.renderItem2DFlat(entity, gg, stack, x, y, scale);
        return true;
    }

    private static boolean slotIconAvailable(ItemStack stack) {
        if (stack.getItem() instanceof IGun) {
            Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(stack);
            return display.isPresent() && display.get().getGunModel() != null;
        }
        if (stack.getItem() instanceof IAmmo) {
            IAmmo api = IAmmo.getIAmmoOrNull(stack);
            return api != null && api.getAmmoId(stack) != null
                    && TimelessAPI.getClientAmmoIndex(api.getAmmoId(stack)).isPresent();
        }
        if (stack.getItem() instanceof IAttachment) {
            IAttachment api = IAttachment.getIAttachmentOrNull(stack);
            return api != null && api.getAttachmentId(stack) != null
                    && TimelessAPI.getClientAttachmentIndex(api.getAttachmentId(stack)).isPresent();
        }
        return false;
    }

    /** TACZ gun 3D render: same pose convention as the vanilla branch, but
     *  the model is a {@link BedrockGunModel} drawn on an identity stack via
     *  RenderSystem's model-view matrix — the vanilla ItemRenderer path only
     *  draws the flat slot texture. Package-private: the TACZ gun preview
     *  strategy's 3D body. */
    static void renderGunModel3D(GuiGraphics gg, ItemStack item, int cx, int cy,
                                         Quat rotation, float scale,
                                         BedrockGunModel gunModel, GunDisplayInstance display) {
        // One-shot INFO per gun id (2026-11-22 fabric centre report): the
        // computed envelope of the first preview of each gun, so a wrong
        // centre/scale runtime report carries hard numbers to compare with
        // the offline model walk. Measured on the cleaned pose — the clean
        // must precede any measure, see renderBedrockModel3D.
        gunModel.cleanAnimationTransform();
        IGun gunApi = IGun.getIGunOrNull(item);
        String gunId = gunApi != null && gunApi.getGunId(item) != null
                ? gunApi.getGunId(item).toString() : "unknown";
        if (GUN_PREVIEW_LOGGED.add(gunId)) {
            Vector3f logCenter = bedrockModelCenter(gunModel);
            AnimRenderOps.LOGGER.info("[csgobox] tacz gun preview: gun={} center=({}, {}, {}) span={} fitScale={}",
                    gunId,
                    String.format("%.3f", logCenter.x), String.format("%.3f", logCenter.y),
                    String.format("%.3f", logCenter.z),
                    String.format("%.3f", bedrockModelSpan(gunModel)),
                    String.format("%.3f", AnimRenderOps.fitScaleFor(bedrockModelSpan(gunModel), scale)));
        }
        renderBedrockModel3D(gg, item, cx, cy, rotation, scale, gunModel,
                display.getModelTexture(), display.enablesTransparency(),
                gunModel.getFixedOriginPath());
    }

    /** Shared 3D preview body for every TACZ bedrock model — guns, ammo and
     *  attachments (2026-11-25 Daffa's Arsenal terminal report: ammo and
     *  attachment stacks are not {@code IGun}, so they fell to the generic
     *  BEWLR reroute whose FIXED probe TACZ's global-bufferSource renderers
     *  bypass, and drew at native model scale — the ammo box overflowed the
     *  preview square several times over). Auto-fit and centring come from
     *  {@link #bedrockBounds}, so off-model staging bones cannot inflate the
     *  fit (mg338 parks its belt-link copy 24 blocks from the gun); {@code
     *  fixedOriginPath} stacks the FIXED/item-frame positioning-node bone
     *  rotations (gun and ammo models carry one, attachment models none).
     *  Gun models keep their item-aware render overload (TACZ functional
     *  renderers: shells, text shows); ammo/attachment models render their
     *  static mesh through the base overload. */
    static void renderBedrockModel3D(GuiGraphics gg, ItemStack item, int cx, int cy,
                                     Quat rotation, float scale, BedrockModel model,
                                     ResourceLocation texture, boolean translucent,
                                     List<BedrockPart> fixedOriginPath) {
        // The bedrock model is a singleton shared with TACZ's own renderers
        // (hand, ground, TACZ UI): their animation state machine writes bone
        // offsets/quaternions/scales in place and only resets them after each
        // of its own renders. Measuring or drawing on such a residue caches a
        // posed centre that then disagrees with every later frame (our
        // renders run on the cleaned state and re-clean after drawing; 2026-
        // 11-22 fabric report). Reset to the default pose first. Ammo models
        // are never animated (plain BedrockModel), so only animated bases
        // need the clean.
        if (model instanceof BedrockAnimatedModel animated) {
            animated.cleanAnimationTransform();
        }
        // Auto-fit: gun-pack models routinely span 2-3 blocks; shrink so the
        // largest axis stays inside the preview square (normal items keep
        // their tuned look via the same PREVIEW_FILL rule as vanilla items).
        float fitScale = AnimRenderOps.fitScaleFor(bedrockModelSpan(model), scale);
        PoseStack pose = gg.pose();
        pose.pushPose();
        pose.translate(cx + 8.0F * scale, cy + 8.0F * scale, 100.0F);
        pose.scale(1.0F, -1.0F, 1.0F);
        // Mirror-conjugated drag (negate the quat's x/z components) to pair
        // with the cancelling flip below: without it every drag would spin
        // the model inverted relative to every other preview item.
        AnimRenderOps.SCRATCH_QUAT.set(-rotation.x(), rotation.y(), -rotation.z(), rotation.w()).normalize();
        pose.mulPose(AnimRenderOps.SCRATCH_QUAT);
        // Cancel the GUI y-flip for the bedrock mesh. Vanilla-baked item quads
        // and entity models arrive pre-flipped for the GUI convention, but
        // TACZ's bedrock content does not — the outer flip alone rendered the
        // vertical mirror of TACZ's item-frame pose (grip up, 2026-11-21
        // report). With the flip pair the net image is exactly the walk's own
        // result: grip down, item-frame orientation.
        pose.scale(1.0F, -1.0F, 1.0F);
        // TACZ lays the model out per display context with a "positioning
        // node" bone path inside the bedrock model: its renderers walk that
        // path (leaf -> root) stacking its rotations for the FIXED/item-frame
        // perspective — that is what makes guns sit horizontal in item
        // frames. Drawing the model directly skips it, so the preview would
        // show the raw authored pose (muzzle up, 2026-11-20 report).
        // Replicate the same rotation walk under the drag rotation; the
        // walk's translations and the display's fixed scale are skipped —
        // this preview re-centres on the envelope centre and rescales via
        // fitScaleFor, so only the orientation matters (a translation never
        // contributes rotation, and the uniform fixed scale is absorbed by
        // the fit).
        applyOriginPathRotation(pose, fixedOriginPath);
        pose.scale(16.0F * fitScale, 16.0F * fitScale, 16.0F * fitScale);
        // Rotate around the model's geometric centre, not the model origin:
        // the root node sits far from its geometry, so a pivot at the origin
        // would swing the model around a point outside the model.
        Vector3f center = bedrockModelCenter(model);
        pose.translate(-center.x, -center.y, -center.z);
        Lighting.setupForEntityInInventory();
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.mul(pose.last().pose());
        RenderSystem.applyModelViewMatrix();
        AnimRenderOps.REUSABLE_POSE_STACK.setIdentity();
        // Hide the pruned staging parts around the draw (mg338's 24-block
        // belt park would float mid-air beside the fitted gun): TACZ's own
        // renders keep them off-camera only by running its animation state
        // machine, which this preview does not. Render-thread flag save/
        // restore, always restored in the finally.
        List<BedrockPart> staging = bedrockStaging(model);
        boolean[] savedVisibility = null;
        if (!staging.isEmpty()) {
            savedVisibility = new boolean[staging.size()];
            for (int i = 0; i < staging.size(); i++) {
                savedVisibility[i] = staging.get(i).visible;
                staging.get(i).visible = false;
            }
        }
        RenderType renderType = translucent
                ? RenderType.entityTranslucent(texture)
                : RenderType.entityCutout(texture);
        try {
            if (model instanceof BedrockGunModel gun) {
                gun.render(AnimRenderOps.REUSABLE_POSE_STACK, item, ItemDisplayContext.GUI, renderType,
                        0xF000F0, OverlayTexture.NO_OVERLAY);
            } else {
                model.render(AnimRenderOps.REUSABLE_POSE_STACK, ItemDisplayContext.GUI, renderType,
                        0xF000F0, OverlayTexture.NO_OVERLAY);
            }
            if (model instanceof BedrockAnimatedModel animated) {
                animated.cleanAnimationTransform();
            }
            Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        } catch (Throwable t) {
            AnimRenderOps.LOGGER.warn("TACZ bedrock model render failed in 3D preview", t);
        } finally {
            if (savedVisibility != null) {
                for (int i = 0; i < staging.size(); i++) {
                    staging.get(i).visible = savedVisibility[i];
                }
            }
            modelViewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.enableDepthTest();
            pose.popPose();
        }
    }

    /** Stacks the model's FIXED-context positioning-node bone rotations
     *  (leaf -> root, negative-axis quaternions) exactly like TACZ's own
     *  renderers' {@code applyPositioningNodeTransform} does for the
     *  item-frame perspective. The walk's translations are skipped: they
     *  only place the model relative to the node origin, which this preview
     *  replaces with its own envelope-centre centring — and a translation
     *  never contributes rotation. Models whose bedrock content defines no
     *  positioning node ({@code null} path — attachments) keep the raw
     *  authored pose (same as TACZ's own null guard). */
    private static void applyOriginPathRotation(PoseStack pose, List<BedrockPart> originPath) {
        if (originPath == null) {
            return;
        }
        for (int i = originPath.size() - 1; i >= 0; i--) {
            BedrockPart bone = originPath.get(i);
            pose.mulPose(Axis.XN.rotation(bone.xRot));
            pose.mulPose(Axis.YN.rotation(bone.yRot));
            pose.mulPose(Axis.ZN.rotation(bone.zRot));
        }
    }

    static Vector3f bedrockModelCenter(BedrockModel model) {
        return bedrockBounds(model).center();
    }

    /** Largest-axis span (block units) of a TACZ bedrock model's
     *  default-pose bounding box, used by {@link #fitScaleFor} to auto-shrink
     *  oversized models so they stay inside the preview square. */
    static float bedrockModelSpan(BedrockModel model) {
        return bedrockBounds(model).span();
    }

    /** Parent→child transformed-pivot distance above which a bone subtree is
     *  excluded from the envelope: gun-pack authors park staging copies of
     *  animated parts far off the model (Daffa's Arsenal mg338 keeps its
     *  belt-link copy at z=388.5px = 24.3 blocks, and 43 of its 57 guns
     *  carry such bones), and TACZ's own renders keep them off-camera only
     *  through animation state. Every legit bone in the checked packs stays
     *  within ~1.5 blocks of its parent pivot, so 4 gives both sides margin.
     *  Only the bounds prune — the render still draws whatever the model
     *  draws; pruned geometry lands far outside the fitted preview square. */
    private static final float STAGING_BONE_STEP = 4.0F;

    /** Centre + span of a TACZ bedrock model's default-pose bounding box,
     *  computed once per model by walking the bone tree with the base bone
     *  rotations ({@code cleanAnimationTransform} does not reset these).
     *  Walk roots are reconstructed from the bone index instead of a root
     *  node: gun/attachment models expose {@code getRootNode}, but the ammo
     *  models (plain BedrockModel) do not, and a single named root would
     *  also miss sibling subtrees. Bones parked beyond {@link
     *  #STAGING_BONE_STEP} from their parent are pruned and remembered in
     *  {@link #GUN_MODEL_STAGING} so the preview render can hide them. */
    private static AnimRenderOps.ModelBounds bedrockBounds(BedrockModel model) {
        Vector3f cached = GUN_MODEL_CENTERS.get(model);
        if (cached instanceof Vector3f) {
            return AnimRenderOps.ModelBounds.of(cached, GUN_MODEL_SPANS.getOrDefault(model, 1.0F));
        }
        float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
        float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        Map<String, BonesItem> bones = model.getIndexBones();
        List<BedrockPart> staging = null;
        for (Map.Entry<String, BonesItem> bone : bones.entrySet()) {
            String parent = bone.getValue().getParent();
            if (parent != null && bones.containsKey(parent)) {
                continue; // reached through its parent
            }
            BedrockPart part = model.getNode(bone.getKey());
            if (part != null) {
                staging = collectPartBounds(part, new Matrix4f(), min, max, staging);
            }
        }
        AnimRenderOps.ModelBounds bounds;
        if (min[0] == Float.MAX_VALUE) {
            bounds = AnimRenderOps.NO_BOUNDS;
        } else {
            bounds = AnimRenderOps.ModelBounds.of(
                    new Vector3f((min[0] + max[0]) / 2, (min[1] + max[1]) / 2, (min[2] + max[2]) / 2),
                    Math.max(max[0] - min[0], Math.max(max[1] - min[1], max[2] - min[2])));
        }
        GUN_MODEL_CENTERS.put(model, bounds.center());
        GUN_MODEL_SPANS.put(model, bounds.span());
        GUN_MODEL_STAGING.put(model, staging == null ? List.of() : staging);
        return bounds;
    }

    /** Pruned staging parts of a model, per {@link #bedrockBounds}. */
    private static List<BedrockPart> bedrockStaging(BedrockModel model) {
        return GUN_MODEL_STAGING.getOrDefault(model, List.of());
    }

    /** Accumulates {@code part}'s default-pose envelope into {@code min}/
     *  {@code max}, recursing the subtree; prunes staging subtrees ({@link
     *  #STAGING_BONE_STEP}) into {@code staging} instead of measuring them. */
    private static List<BedrockPart> collectPartBounds(BedrockPart part, Matrix4f parent,
                                                       float[] min, float[] max,
                                                       List<BedrockPart> staging) {
        if (!part.visible) {
            return staging;
        }
        // Mirrors BedrockPart.translateAndRotateAndScale with the animation
        // state cleared (offset/quaternion/scales are identity by default).
        Matrix4f m = new Matrix4f(parent);
        // Two consecutive translates compose into one; /16 is exact (power of
        // two), so pre-division is lossless.
        m.translate(part.offsetX + part.x / 16.0F,
                part.offsetY + part.y / 16.0F,
                part.offsetZ + part.z / 16.0F);
        if (part.zRot != 0.0F) {
            m.rotateZ(part.zRot);
        }
        if (part.yRot != 0.0F) {
            m.rotateY(part.yRot);
        }
        if (part.xRot != 0.0F) {
            m.rotateX(part.xRot);
        }
        // JOML 1.10.5 Matrix4f.rotate has no identity short-circuit and always
        // builds a quat->matrix product; the quaternion is identity in every
        // default-pose model (constructor and cleanAnimationTransform reset
        // it), so skip the full multiply when it is.
        if (part.additionalQuaternion.w != 1.0F || part.additionalQuaternion.x != 0.0F
                || part.additionalQuaternion.y != 0.0F || part.additionalQuaternion.z != 0.0F) {
            m.rotate(part.additionalQuaternion);
        }
        m.scale(part.xScale, part.yScale, part.zScale);
        // Staging-bone pruning ({@link #STAGING_BONE_STEP}): the matrix
        // translation is the bone's transformed pivot (rotations never move
        // it), so the jump from the parent pivot is a plain distance check.
        // The whole subtree goes with it — the park position is per assembly.
        Vector3f pivot = new Vector3f();
        m.getTranslation(pivot);
        Vector3f parentPivot = new Vector3f();
        parent.getTranslation(parentPivot);
        if (pivot.distance(parentPivot) > STAGING_BONE_STEP) {
            if (staging == null) {
                staging = new ArrayList<>();
            }
            addStagingSubtree(part, staging);
            return staging;
        }
        for (BedrockCube cube : part.cubes) {
            // Cube coordinates are in 1/16-block pixels; all 8 corners are
            // needed because the base bone rotations turn boxes into OBBs.
            if (cube instanceof BedrockCubeBox box) {
                addBoxCorners(m, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, min, max);
            } else if (cube instanceof BedrockCubePerFace face) {
                addBoxCorners(m, face.minX, face.minY, face.minZ, face.maxX, face.maxY, face.maxZ, min, max);
            }
        }
        for (BedrockPart child : part.children) {
            staging = collectPartBounds(child, m, min, max, staging);
        }
        return staging;
    }

    private static void addStagingSubtree(BedrockPart root, List<BedrockPart> out) {
        out.add(root);
        for (BedrockPart child : root.children) {
            addStagingSubtree(child, out);
        }
    }

    private static void addBoxCorners(Matrix4f m, float minX, float minY, float minZ,
                                      float maxX, float maxY, float maxZ, float[] min, float[] max) {
        float mnX = minX / 16.0F, mnY = minY / 16.0F, mnZ = minZ / 16.0F;
        float mxX = maxX / 16.0F, mxY = maxY / 16.0F, mxZ = maxZ / 16.0F;
        Vector4f v = new Vector4f();
        addCorner(m, mnX, mnY, mnZ, v, min, max);
        addCorner(m, mnX, mnY, mxZ, v, min, max);
        addCorner(m, mnX, mxY, mnZ, v, min, max);
        addCorner(m, mnX, mxY, mxZ, v, min, max);
        addCorner(m, mxX, mnY, mnZ, v, min, max);
        addCorner(m, mxX, mnY, mxZ, v, min, max);
        addCorner(m, mxX, mxY, mnZ, v, min, max);
        addCorner(m, mxX, mxY, mxZ, v, min, max);
    }

    private static void addCorner(Matrix4f m, float x, float y, float z, Vector4f v, float[] min, float[] max) {
        v.set(x, y, z, 1.0F);
        m.transform(v);
        if (v.x < min[0]) min[0] = v.x;
        if (v.y < min[1]) min[1] = v.y;
        if (v.z < min[2]) min[2] = v.z;
        if (v.x > max[0]) max[0] = v.x;
        if (v.y > max[1]) max[1] = v.y;
        if (v.z > max[2]) max[2] = v.z;
    }
}
