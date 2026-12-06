package com.reclizer.csgobox.forge_26_2.utils;

import com.reclizer.csgobox.utils.Quat;
import com.reclizer.csgobox.forge_26_2.CsgoBox;
import com.reclizer.csgobox.forge_26_2.gui.pip.EntityGeometryProbe;
import com.reclizer.csgobox.forge_26_2.gui.pip.EntityIcon3DRenderState;
import com.reclizer.csgobox.forge_26_2.gui.pip.Icon3DRenderState;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.decoration.painting.PaintingVariant;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.fml.ModList;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Single per-platform adaptation point for animation rendering primitives.
 * Screens and logic helpers (IconListTools / GuiItemMove) must call ONLY
 * through this class; version-varying render API lives here and nowhere else.
 * era: decoupled
 */
public final class AnimRenderOps {

    /** Set once the first supports3D() call has logged the render environment. */
    private static boolean logged3DEnvironment;

    private AnimRenderOps() {
    }

    // --- Perf: cache per-item model geometry so the open-box animation does
    // not re-resolve the item model every frame. updateForLiving() is the
    // expensive call; the bounding box it yields is pure geometry and static
    // for a given (item, component set), so caching is safe. The key excludes
    // item count (getComponentsPatch() does not carry count), so two stacks of
    // the same item with different counts share one entry. The client render
    // thread is single-threaded, so no locking is needed.
    private record ModelKey(net.minecraft.world.item.Item item, int componentHash) {
    }

    private record CachedModel(float offsetX, float offsetY,
                               TrackingItemStackRenderState trackedState,
                               float span, float cx, float cy, float cz) {
    }

    private static final int MODEL_CACHE_CAP = 256;
    private static final LinkedHashMap<ModelKey, CachedModel> MODEL_CACHE = new LinkedHashMap<>(MODEL_CACHE_CAP + 1, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<ModelKey, CachedModel> eldest) {
            return size() > MODEL_CACHE_CAP;
        }
    };

    private static final ResourceManagerReloadListener MODEL_CACHE_CLEARER = new ResourceManagerReloadListener() {
        @Override
        public void onResourceManagerReload(ResourceManager resourceManager) {
            clearModelCache();
        }
    };

    private static volatile boolean modelCacheClearerRegistered = false;

    private static ModelKey modelKey(ItemStack stack) {
        return new ModelKey(stack.getItem(), stack.getComponentsPatch().hashCode());
    }

    /** Clears cached model geometry (e.g. after a resource-pack / model reload). */
    private static void clearModelCache() {
        MODEL_CACHE.clear();
        FLAT_ITEM_MODELS.clear();
        EntityGeometryProbe.clear();
    }

    private static void ensureModelCacheClearer() {
        if (!modelCacheClearerRegistered) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                ((ReloadableResourceManager) mc.getResourceManager()).registerReloadListener(MODEL_CACHE_CLEARER);
                modelCacheClearerRegistered = true;
            }
        }
    }

    /** RenderPipelines carry their own blend state — no flush/state juggling
     *  (GuiGraphicsExtractor has no flush() in 26.1.2). */
    public static void blitTextured(GuiGraphicsExtractor gg, Identifier tex, int x, int y, int w, int h) {
        blitTextured(gg, tex, x, y, w, h, w, h);
    }

    /** Variant carrying the texture's real pixel size: the convenience blit
     *  treats the source UV window as w×h, so an enlarged draw (gold_item.png
     *  32x24 at ~169x127) would push UV past 1.0. The 12-arg overload keeps
     *  UV = [0,1] and uses width/height as the free-form target size. */
    public static void blitTextured(GuiGraphicsExtractor gg, Identifier tex, int x, int y, int w, int h, int texW, int texH) {
        gg.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0F, 0F, w, h, texW, texH, texW, texH);
    }

    /** Sprite-sheet variant: draws a UV window (u,v,uw,vh) of a texW x texH
     *  texture with an ARGB tint (26.x blit takes the tint as its last arg;
     *  the decoupled pipeline carries the blend state itself). */
    public static void blitTextured(GuiGraphicsExtractor gg, Identifier tex, int x, int y, int w, int h,
                                    int u, int v, int uw, int vh, int texW, int texH, int tint) {
        gg.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, u, v, w, h, uw, vh, texW, texH, tint);
    }

    public static void fill(GuiGraphicsExtractor gg, int x0, int y0, int x1, int y1, int color) {
        gg.fill(x0, y0, x1, y1, color);
    }

    public static void fillGradient(GuiGraphicsExtractor gg, int x0, int y0, int x1, int y1, int c0, int c1) {
        gg.fillGradient(x0, y0, x1, y1, c0, c1);
    }

    public static void scissor(GuiGraphicsExtractor gg, int x, int y, int w, int h) {
        gg.enableScissor(x, y, x + w, y + h);
    }

    public static void scissorDisable(GuiGraphicsExtractor gg) {
        gg.disableScissor();
    }

    /** No-op: decoupled pipelines own their blend state. */
    public static void setBlendNormal(GuiGraphicsExtractor gg) {
    }

    /** No-op: GuiGraphicsExtractor has no flush() in 26.1.2. */
    public static void flush(GuiGraphicsExtractor gg) {
    }

    /** 26.x previews composite through the PIP pipeline, clipped to their
     *  own rect (the offer preview can never spill onto the corner UI), so
     *  there is no in-frame preview depth to clear. Documented no-op so the
     *  cross-platform op set stays aligned with the legacy eras. */
    public static void clearDepth(GuiGraphicsExtractor gg) {
    }

    /** 26.1.2 screens blur via the extractBlurredBackground stratum hook;
     *  the facade forwards to it. */
    public static void renderBlurredBackground(GuiGraphicsExtractor gg) {
        gg.blurBeforeThisStratum();
    }

    /** 2D item icon centred at (x, y), scaled (16px per block unit), with
     *  per-item model-bounds centering (mirrors IconListTools.renderGuiItem). */
    public static void renderItem2D(LivingEntity entity, GuiGraphicsExtractor guiGraphics, ItemStack itemStack,
                                    float pX, float pY, float scale) {
        if (itemStack == null || itemStack.isEmpty() || entity == null) return;
        int seed = (int) (entity.getUUID().getLeastSignificantBits() & 0x7FFFFFFFL);
        // Measure the model's true extents and offset the draw so every
        // item's visual centre lands on the same pixel.
        Minecraft mc = Minecraft.getInstance();
        float offsetX = 0;
        float offsetY = 0;
        if (mc != null) {
            ensureModelCacheClearer();
            ModelKey key = modelKey(itemStack);
            CachedModel cached = MODEL_CACHE.get(key);
            if (cached != null) {
                offsetX = cached.offsetX();
                offsetY = cached.offsetY();
            } else {
                try {
                    TrackingItemStackRenderState tracked = new TrackingItemStackRenderState();
                    mc.getItemModelResolver().updateForLiving(tracked, itemStack, ItemDisplayContext.GUI, entity);
                    AABB bounds = tracked.getModelBoundingBox();
                    float ox, oy;
                    if (bounds != null) {
                        // The 16x16 GUI icon pins the model origin at (8,8) with
                        // 1 block unit = 16px, so the visual centre lands at
                        // (8 + 16*centreX, 8 + 16*centreY); negate to pin (pX,pY).
                        ox = -16F * (float) ((bounds.minX + bounds.maxX) * 0.5D) - 8F;
                        oy = -16F * (float) ((bounds.minY + bounds.maxY) * 0.5D) - 8F;
                    } else {
                        // Some flat items (armour leggings etc.) report no bounds;
                        // centre the top-left-anchored 16px GUI draw instead of
                        // letting it float to the bottom-right of the target.
                        ox = -8F;
                        oy = -8F;
                    }
                    offsetX = ox;
                    offsetY = oy;
                    // The 2D draw resolves its own (glint-animated) state via
                    // guiGraphics.item(); store the REAL geometry alongside so
                    // the 3D path can reuse this cache entry without mis-fitting
                    // (span/center measured per bounds, defaults when absent).
                    float span = (bounds != null)
                            ? (float) Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize()))
                            : 1.0F;
                    float cx = (bounds != null) ? (float) ((bounds.minX + bounds.maxX) * 0.5D) : 0.0F;
                    float cy = (bounds != null) ? (float) ((bounds.minY + bounds.maxY) * 0.5D) : 0.0F;
                    float cz = (bounds != null) ? (float) ((bounds.minZ + bounds.maxZ) * 0.5D) : 0.0F;
                    MODEL_CACHE.put(key, new CachedModel(ox, oy, tracked, span, cx, cy, cz));
                } catch (Throwable ignored) {
                    // Best-effort measurement; centre so icons never drift bottom-right.
                    offsetX = -8F;
                    offsetY = -8F;
                }
            }
        }
        // Anchor-relative scale: translate to the target pixel first, then
        // apply the scale so that drawing at (0,0) lands at the original (pX,pY).
        guiGraphics.pose().pushMatrix();
        guiGraphics.pose().translate(pX, pY);
        if (scale != 1.0F) guiGraphics.pose().scale(scale, scale);
        guiGraphics.pose().translate(offsetX, offsetY);
        guiGraphics.item(entity, itemStack, 0, 0, seed);
        guiGraphics.pose().popMatrix();
    }

    /** 3D rotating item preview (drag-to-rotate). The raw quaternion from
     *  {@link ItemDrag3D} passes through unchanged — the drag scheme works in
     *  quaternion space. Decoupled path re-routes through the PIP renderer
     *  (Icon3DRenderState) to restore 1.21.1's drag-to-spin. */
    public static void renderItem3D(GuiGraphicsExtractor guiGraphics, ItemStack item, LivingEntity player,
                                    int cx, int cy, Quat rotation, float scale) {
        renderItem3D(guiGraphics, item, player, cx, cy, rotation, scale, false);
    }

    /** renderItem3D without the bordered-cell clip: the inspect screen's big
     *  preview. Same PIP pipeline, but the render target gets a quarter-square
     *  pad per side (a 1.5x target covers the sqrt(3) worst-case diagonal
     *  projection — the entity previews use the same pad) and the scissor
     *  opts out, so diagonal-drag extremities overlap the surrounding UI
     *  instead of being cut at the square edge (2026-11-29 "inspect screen
     *  preview square still hard-clipped"). */
    public static void renderItem3DUnclipped(GuiGraphicsExtractor guiGraphics, ItemStack item, LivingEntity player,
                                             int cx, int cy, Quat rotation, float scale) {
        renderItem3D(guiGraphics, item, player, cx, cy, rotation, scale, true);
    }

    private static void renderItem3D(GuiGraphicsExtractor guiGraphics, ItemStack item, LivingEntity player,
                                     int cx, int cy, Quat rotation, float scale, boolean unclipped) {
        if (item == null || item.isEmpty() || player == null) {
            return;
        }
        // Shader-mod fallback (Iris/Oculus): their shader packs ignore custom
        // rendering paths; degrade to the 2D icon so the preview never renders
        // black/blank under shaders (see docs/SHADER-COMPAT.md).
        if (!supports3D()) {
            renderItem2D(player, guiGraphics, item, cx, cy, scale);
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }

        // Vanilla-class preview conventions (Forge 26.x carries no
        // mod-specific strategies — the mod-version matrix admits no built
        // mods here; the same-id entity rule further down covers any
        // convention-following mod generically). Spawn eggs first (26.x
        // getType is static), then humanoid armor on the shared player
        // carrier, then generic summon containers. All degrade to the flat
        // icon when their render state produces nothing usable.
        if (item.getItem() instanceof SpawnEggItem) {
            EntityType<?> eggType = null;
            try {
                eggType = SpawnEggItem.getType(item);
            } catch (Throwable ignored) {
                eggType = null;
            }
            if (eggType != null) {
                renderEntityPreviewForType(guiGraphics, item, player, cx, cy, rotation, scale,
                        eggType, entityDataOf(item));
                return;
            }
        }
        Equippable equippable = item.get(DataComponents.EQUIPPABLE);
        if (equippable != null && HUMANOID_ARMOR_SLOTS.contains(equippable.slot())) {
            renderArmorPlayerPreview(guiGraphics, item, player, cx, cy, rotation, scale, equippable.slot());
            return;
        }
        EntityType<?> summon = summonContainerEntityType(item);
        if (summon != null) {
            renderEntityPreviewForType(guiGraphics, item, player, cx, cy, rotation, scale, summon, null);
            return;
        }

        int textureSize = Math.max(1, Math.round(16.0F * scale));

        ensureModelCacheClearer();
        ModelKey key = modelKey(item);
        CachedModel cached = MODEL_CACHE.get(key);
        TrackingItemStackRenderState trackedState;
        float modelSpan;
        float modelCenterX;
        float modelCenterY;
        float modelCenterZ;
        if (cached != null && cached.trackedState() != null) {
            // Reuse cached geometry + render state. The bounding box is static
            // for a given item+components; reusing trackedState may freeze the
            // glint phase on the dragged 3D preview (cosmetic trade-off).
            trackedState = cached.trackedState();
            modelSpan = cached.span();
            modelCenterX = cached.cx();
            modelCenterY = cached.cy();
            modelCenterZ = cached.cz();
        } else {
            // TrackingItemStackRenderState registers a model identity so the PIP
            // renderer caches the texture across frames (matches OversizedItemRenderer).
            trackedState = new TrackingItemStackRenderState();
            ItemModelResolver resolver = mc.getItemModelResolver();
            resolver.updateForLiving(trackedState, item, ItemDisplayContext.GUI, player);
            AABB bounds = trackedState.getModelBoundingBox();
            if (bounds != null) {
                modelSpan = (float) Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize()));
                modelCenterX = (float) ((bounds.minX + bounds.maxX) * 0.5D);
                modelCenterY = (float) ((bounds.minY + bounds.maxY) * 0.5D);
                modelCenterZ = (float) ((bounds.minZ + bounds.maxZ) * 0.5D);
            } else {
                // Flat items may report no bounds; a unit model keeps them centred.
                modelSpan = 1.0F;
                modelCenterX = 0.0F;
                modelCenterY = 0.0F;
                modelCenterZ = 0.0F;
            }
            if (cached == null) {
                float ox = (bounds != null) ? (-16F * (float) ((bounds.minX + bounds.maxX) * 0.5D) - 8F) : -8F;
                float oy = (bounds != null) ? (-16F * (float) ((bounds.minY + bounds.maxY) * 0.5D) - 8F) : -8F;
                MODEL_CACHE.put(key, new CachedModel(ox, oy, trackedState, modelSpan, modelCenterX, modelCenterY, modelCenterZ));
            }
        }

        // Same-id entity convention (generic, no per-mod code): a flat-sprite
        // item whose registry id is also an entity type draws the entity —
        // vanilla kin (minecarts, armor stand, end crystal, item frames,
        // painting, trident) and modded summonables. Food items never match:
        // raw food ids collide with their animal entities (raw
        // chicken/chicken) and the item is the truth.
        EntityType<?> convention = conventionEntityType(item);
        boolean flatSprite = isFlatSpriteItem(mc, item, player);
        if (convention != null && flatSprite) {
            renderEntityPreviewForType(guiGraphics, item, player, cx, cy, rotation, scale, convention, null);
            return;
        }

        // (cx, cy) is the TOP-LEFT of the preview square (all 26.x callers
        // pass top-left; the PIP renderer centres the model inside it).
        // Forge's Icon3DRenderState carries Euler angles (degrees) instead of
        // the common Quat; decompose in the same XYZ order the PIP renderer
        // applies (mulPose X, then Y, then Z) so the visual matches the
        // decoupled reference.
        Quaternionf jq = new Quaternionf(rotation.x(), rotation.y(), rotation.z(), rotation.w()).normalize();
        Vector3f euler = jq.getEulerAnglesXYZ(new Vector3f());
        float rotXDeg = euler.x * (180.0F / (float) Math.PI);
        float rotYDeg = euler.y * (180.0F / (float) Math.PI);
        float rotZDeg = euler.z * (180.0F / (float) Math.PI);

        // Unclipped (inspect-screen) builds get the same quarter-square pad
        // per side the entity previews use: the pad stays invisible because
        // the target clears transparent and the blit is premultiplied alpha
        // with no scissor (clipped=false below) — overflow overlaps the
        // surrounding UI instead of being cut at the square edge.
        int pad = unclipped ? textureSize / 4 : 0;
        Icon3DRenderState pipState = new Icon3DRenderState(
                trackedState,
                rotXDeg,
                rotYDeg,
                rotZDeg,
                textureSize,
                modelSpan,
                modelCenterX,
                modelCenterY,
                modelCenterZ,
                cx - pad,
                cy - pad,
                cx + textureSize + pad,
                cy + textureSize + pad,
                !unclipped);

        guiGraphics.getRenderState().addPicturesInPictureState(pipState);
    }

    /** Whether 3D item previews (PIP / drag-to-rotate / TACZ guns) can render
     *  in this client. Only shader-pack mods (Iris/Oculus) force the 2D
     *  fallback; Modern UI (modernui) deliberately does NOT: it officially
     *  renders vanilla-GUI-system mods unchanged, so 3D previews stay 3D
     *  under it. If a future Modern UI release is proven to break the 3D
     *  path, add it to isShaderModActive() (docs/MODERN-UI-COMPAT.md). */
    public static boolean supports3D() {
        if (!logged3DEnvironment) {
            logged3DEnvironment = true;
            CsgoBox.LOGGER.info("[csgobox] 3D preview env: supports3D={} iris={} oculus={} modernui={}",
                    !isShaderModActive(), ModList.isLoaded("iris"),
                    ModList.isLoaded("oculus"), ModList.isLoaded("modernui"));
        }
        return !isShaderModActive();
    }

    /** True when Iris (NeoForge/Fabric) or Oculus (Forge) is installed: their
     *  shader packs intercept/ignore custom GUI 3D paths, so 3D previews
     *  degrade to 2D for correctness (probabilities/gameplay unaffected).
     *  Modern UI is intentionally excluded — see supports3D(). */
    private static boolean isShaderModActive() {
        return ModList.isLoaded("iris") || ModList.isLoaded("oculus");
    }

    // ============= Generic entity previews (spawn eggs / armor / summon cards / same-id entities) =============

    /** Humanoid equipment slots the armor-stand preview covers; animal armor
     *  (BODY slot) keeps its own renderer and is not covered. */
    private static final Set<EquipmentSlot> HUMANOID_ARMOR_SLOTS =
            Set.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    /** Item ids whose same-named entity must never become the 3D preview:
     *  escape hatch for convention collisions (L4 finds one, add its
     *  {@code namespace:path} item id). Empty today. */
    private static final Set<String> ENTITY_CONVENTION_DENYLIST = Set.of();

    /** Parked client-side preview entities, cached per entity-type id (the
     *  model resources are heavy and renderers animate against the entity).
     *  Not added to the client world — the PIP renderer submits their render
     *  state explicitly. */
    // Strong map on purpose: a WeakHashMap keyed by the freshly-built registry-id
    // string drops every entry on the next GC, and the next frame then silently
    // recreates a fresh entity (default pose = static), so the inspect animation
    // drove an instance that was no longer the rendered one. Bounded by the
    // number of entity types ever previewed; stale-level entries are replaced on
    // first use after a world change (see entityPreviewInstance).
    private static final Map<String, Entity> ENTITY_PREVIEW_INSTANCES = new HashMap<>();

    /** 26.2 hard-throws on {@code Entity.getId()} for a zero id ("Tried to
     *  access entity ID before ID assignment"): {@code Level.getNextEntityId}
     *  is a server-only stub returning 0 on the client, and preview carriers
     *  are never added to the world (real client ids arrive over the network),
     *  so every carrier must be assigned one explicitly before extraction —
     *  {@code LivingEntityRenderer.extractRenderState} reads it unconditionally
     *  through {@code ItemModelResolver.updateForLiving}. Without this, every
     *  living preview degrades to the flat icon, which the inspect screen then
     *  blows up to the preview-square scale (2026-11-29 "giant villager face").
     *  Base 1_000_000 keeps the ids clear of real network-assigned ids;
     *  render-thread only, no atomics needed. */
    private static int PREVIEW_ENTITY_IDS = 1_000_000;

    /** Flat-sprite verdict per cached model key. 26.x bakes display
     *  transforms inside the item model resolver, so the probe runs on a
     *  FIXED-context render state (identity transform for generated sprites).
     *  Verdict = the 2026-11-14 four-platform "whole-model Z-slab" test: a
     *  vanilla {@code item/generated} sprite bakes a 1/16-thick extruded
     *  plate (z 7.5..8.5 px), so a single-axis zero-thickness test never
     *  fired; the extruded plate is the only thin-Z shape — slab on Z within
     *  1/16 + epsilon and at least one of x/y wider than 1/16 (cubes have a
     *  z-span of 1; 1/16 degenerate cubes fail the wide-axis guard). Cleared
     *  on resource reloads together with {@link #MODEL_CACHE}. */
    private static final Map<ModelKey, Boolean> FLAT_ITEM_MODELS = new HashMap<>();

    private static boolean isFlatSpriteItem(Minecraft mc, ItemStack item, LivingEntity player) {
        ensureModelCacheClearer();
        ModelKey key = modelKey(item);
        Boolean cached = FLAT_ITEM_MODELS.get(key);
        if (cached != null) {
            return cached;
        }
        boolean flat;
        try {
            TrackingItemStackRenderState state = new TrackingItemStackRenderState();
            mc.getItemModelResolver().updateForLiving(state, item, ItemDisplayContext.FIXED, player);
            AABB bounds = state.getModelBoundingBox();
            flat = bounds != null
                    && bounds.getZsize() <= 1.0E-3F + 1.0F / 16.0F
                    && (bounds.getXsize() > 1.0F / 16.0F || bounds.getYsize() > 1.0F / 16.0F);
        } catch (Throwable ignored) {
            flat = false;
        }
        FLAT_ITEM_MODELS.put(key, flat);
        return flat;
    }

    /** Resolves the same-id entity convention: an entity type sharing the
     *  flat-sprite item's registry id means the 3D form lives on the entity
     *  (modded summonables and vanilla kin: minecarts, armor stand, end
     *  crystal, item frames, painting, trident). Food items never match (raw
     *  chicken vs. the chicken entity — the food item is the truth), and the
     *  denylist overrides everything. Null when the convention does not
     *  apply. */
    private static EntityType<?> conventionEntityType(ItemStack item) {
        Identifier itemId = BuiltInRegistries.ITEM.getKey(item.getItem());
        if (ENTITY_CONVENTION_DENYLIST.contains(itemId.toString())
                || item.get(DataComponents.FOOD) != null) {
            return null;
        }
        return BuiltInRegistries.ENTITY_TYPE.containsKey(itemId)
                ? BuiltInRegistries.ENTITY_TYPE.getValue(itemId) : null;
    }

    /** Generic summon-container convention: any item whose
     *  {@code minecraft:block_entity_data} stores an {@code EntityType}
     *  string that resolves to a registered entity (the Superb Warfare
     *  summon-crate convention; SBW itself has no Forge 26.x build, but the
     *  convention stays generic for anything reusing it under any
     *  namespace). Type-only — the block entity tag is deliberately not
     *  loaded onto the preview entity (block-entity fields are not entity
     *  save data). Null when the convention does not apply. */
    static EntityType<?> summonContainerEntityType(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        try {
            TypedEntityData<net.minecraft.world.level.block.entity.BlockEntityType<?>> data =
                    stack.get(DataComponents.BLOCK_ENTITY_DATA);
            if (data == null || !data.contains("EntityType")) {
                return null;
            }
            Identifier typeId = data.getUnsafe().getString("EntityType")
                    .map(Identifier::tryParse)
                    .orElse(null);
            return typeId != null && BuiltInRegistries.ENTITY_TYPE.containsKey(typeId)
                    ? BuiltInRegistries.ENTITY_TYPE.getValue(typeId) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Spawn-egg entity data ({@code minecraft:entity_data}); applied onto
     *  the shared preview instance every frame so variants (sheep colour,
     *  villager profession) render like the spawned mob. */
    private static TypedEntityData<EntityType<?>> entityDataOf(ItemStack stack) {
        try {
            return stack.get(DataComponents.ENTITY_DATA);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The parked client-side preview entity for an entity type, or null on
     *  failure. Cached per entity type: the model resources are heavy and
     *  the renderer animates against the entity, so a per-frame allocation
     *  would reload/replay every frame. Not added to the client world — it
     *  is rendered via the dispatcher's render-state path. Parked at the
     *  origin facing the viewer; the entity stays fully visible (invisible
     *  starves LivingEntity renderers to an empty render state) and the PIP
     *  render target has no ground plane, so there is no shadow pass to
     *  suppress. */
    private static Entity entityPreviewInstance(EntityType<?> type, Level level) {
        String cacheKey = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        Entity cached = ENTITY_PREVIEW_INSTANCES.get(cacheKey);
        if (cached != null && cached.level() == level) {
            return cached;
        }
        try {
            Entity entity = type.create(level, EntitySpawnReason.COMMAND);
            if (entity == null) {
                return null;
            }
            // See PREVIEW_ENTITY_IDS: 26.2 client-built entities carry id 0
            // (Level.getNextEntityId is a server-only stub) and the render
            // state extraction hard-throws on it.
            entity.setId(PREVIEW_ENTITY_IDS++);
            entity.setPos(0.0D, 0.0D, 0.0D);
            entity.setXRot(0.0F);
            // The entity's own yaw stays untouched: vanilla's inventory
            // preview (InventoryScreen.renderEntityInInventoryFollowsAngle)
            // rewrites only the render state and only for living (bodyRot =
            // 180 + mouse yaw, yRot = 0) — a fresh non-living entity keeps
            // yaw 0. Parking yaw 180 here flipped every yaw-driven
            // non-living renderer to its far side (item frame / painting
            // read Entity.getDirection() = Direction.fromYRot(yRot), boats
            // and minecarts rotate by yRot too) — 2026-11-28 wood-back
            // previews.
            // Unticked previews never run the tick pipeline that folds yRot
            // into the body/head rotation fields, and ArmorStand is excluded
            // from the preview-mob animation driver — set the facing fields
            // directly to vanilla's rest pose (bodyRot 180) so every living
            // carrier faces the viewer (the mob previews get this from the
            // animation driver; this covers the rest, e.g. the armor stand,
            // whose renderer reads yBodyRot directly and otherwise parks
            // facing away).
            if (entity instanceof LivingEntity living) {
                living.yBodyRot = 180.0F;
                living.yBodyRotO = 180.0F;
                living.yHeadRot = 180.0F;
                living.yHeadRotO = 180.0F;
            }
            ENTITY_PREVIEW_INSTANCES.put(cacheKey, entity);
            return entity;
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Entity preview instance creation failed for {}",
                    BuiltInRegistries.ENTITY_TYPE.getKey(type), t);
            return null;
        }
    }

    /** Entity-based 3D preview through the entity PIP renderer: extract the
     *  render state, fit the entity's AABB into the preview square with the
     *  shared 0.82 rule, and degrade to the flat icon when the entity or its
     *  render state produces nothing usable. {@code spawnData} (spawn-egg
     *  {@code entity_data}) is re-applied every frame — the instance is
     *  reused per type, so per-frame application keeps two variants of one
     *  type from bleeding into each other. The AABB stands in for the
     *  v1_21_1-style vertex probe: the submit-node renderer exposes no
     *  vertex funnel, and entity AABBs match their model extents. Rotation
     *  goes through the same Quat-to-Euler decomposition the item state
     *  uses (Forge's PIP consumes degrees, see the item branch). */
    private static void renderEntityPreviewForType(GuiGraphicsExtractor gg, ItemStack stack, LivingEntity player,
                                                   int cx, int cy, Quat rotation, float scale, EntityType<?> type,
                                                   TypedEntityData<EntityType<?>> spawnData) {
        Entity entity = entityPreviewInstance(type, player.level());
        markPreviewMob(entity);
        if (entity == null) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        // Entity.load resets yHeadRot/yBodyRot on every call; identical
        // spawn data must not be re-applied per frame or it wipes the
        // inspect animation state (see previewSpawnDataChanged).
        if (spawnData != null
                && previewSpawnDataChanged(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), stack)) {
            try {
                spawnData.loadInto(entity);
                // loadInto may carry Pos/Rotation from the save tag; put the
                // carrier back on the origin and restore the vanilla rest
                // facing (fresh yaw stays, living bodyRot 180) so the
                // preview never drifts.
                entity.setPos(0.0D, 0.0D, 0.0D);
                entity.setXRot(0.0F);
                if (entity instanceof LivingEntity living) {
                    living.yBodyRot = 180.0F;
                    living.yBodyRotO = 180.0F;
                    living.yHeadRot = 180.0F;
                    living.yHeadRotO = 180.0F;
                }
            } catch (Throwable t) {
                CsgoBox.LOGGER.warn("Entity preview: applying the spawn tag failed; keeping the default look", t);
            }
        }
        AABB bounds = entity.getBoundingBox();
        // Renderer-shifted stand-ins: the AABB is the stand-in for the
        // v1_21_1-style vertex probe (the submit-node renderer exposes no
        // vertex funnel), but a handful of vanilla renderers draw their
        // model away from the AABB — the end crystal hangs below its
        // origin, arrow shafts outrun the box, thrown-item billboards are
        // twice the 0.25 cube, frames/paintings mount at their wall plane.
        // Rebuild the box (auto-fit span) AND the vertical re-centre from
        // the decompiled renderer+model math; everything below is for the
        // fresh rest pose the preview factory parks entities in (yaw/pitch
        // 0, default SOUTH direction). 2026-11-29 "arrow/bottle/frame
        // centre off" batch — see each entry for the derivation.
        float previewCenterY = (float) bounds.getYsize() * 0.5F;
        try {
            if (entity instanceof EndCrystal crystal) {
                // EndCrystalRenderer.submit: scale 2 + translate(0,-0.5) in
                // the scaled frame (-1.0 world); base 0..4px, glass 20..28px
                // on a 24px pivot bobbed by getY(age)*8px in setupAnim
                // (+y-up — 26.2 non-living submits carry no model flip).
                float crystalBob = EndCrystalRenderer.getY(crystal.time + 1.0F);
                float crystalTop = 2.5F + crystalBob;
                bounds = new AABB(-0.75D, -1.0D, -0.75D, 0.75D, crystalTop, 0.75D);
                previewCenterY = (crystalTop - 1.0F) * 0.5F;
            } else if (entity instanceof Painting painting) {
                // PaintingRenderer centres the variant quads on the origin
                // (renderPainting offsets -width/2/-height/2); the entity
                // AABB hangs off atCenterOf(blockPos) instead, putting the
                // pivot h/2 over a ground-level painting.
                PaintingVariant paintingVariant = painting.getVariant().value();
                bounds = new AABB(-paintingVariant.width() * 0.5D, -paintingVariant.height() * 0.5D, -0.03125D,
                        paintingVariant.width() * 0.5D, paintingVariant.height() * 0.5D, 0.03125D);
                previewCenterY = 0.0F;
            } else if (entity instanceof ItemFrame) {
                // ItemFrameRenderer: getRenderOffset y -0.25 negates to a
                // +0.25 lift and the 1x1 frame panel centres on the origin —
                // the face spans y -0.25..+0.75, 1.0 across (the 0.75
                // map-free AABB undersized it and floated it h/2 high).
                bounds = new AABB(-0.5D, -0.25D, -0.34D, 0.5D, 0.75D, 0.67D);
                previewCenterY = 0.25F;
            } else if (entity instanceof ThrownTrident) {
                // ThrownTridentRenderer: Y(yRot-90)*Z(xRot+90) — fresh
                // zeroes park the pole (y -4..27px) along -Z: z -1.6875..0.25,
                // x/y thin (the 0.5 cube cut the shaft in half).
                bounds = new AABB(-0.03125D, -0.15625D, -1.6875D, 0.03125D, 0.09375D, 0.25D);
                previewCenterY = -0.03125F;
            } else if (entity instanceof AbstractArrow) {
                // ArrowRenderer: Y(yRot-90)*Z(xRot) — the 0.9-scaled cross
                // model (shaft x -12..4px, 45-degree quads, fletching at
                // -11px) lands at z -0.675..0.225, x/y +-0.16, centred on
                // the origin.
                bounds = new AABB(-0.16D, -0.16D, -0.675D, 0.16D, 0.16D, 0.225D);
                previewCenterY = 0.0F;
            } else if (entity instanceof AbstractMinecart) {
                // AbstractMinecartRenderer oldRender lifts +0.375 and flips
                // y: the cart model (y -8..8px, wheels to +-8px in z, body
                // 20px wide) spans y -0.125..0.875 and the carried block
                // (TNT etc.) stays inside it.
                bounds = new AABB(-0.625D, -0.125D, -0.5D, 0.625D, 0.875D, 0.5D);
                previewCenterY = 0.375F;
            } else if (entity instanceof WindCharge) {
                // WindChargeRenderer submits the disc model as-is: x/z +-4px,
                // y +-2px around the origin — the 0.3125 AABB blew it up ~1.6x.
                bounds = new AABB(-0.25D, -0.125D, -0.25D, 0.25D, 0.125D, 0.25D);
                previewCenterY = 0.0F;
            } else if (entity instanceof ThrowableItemProjectile) {
                // ThrownItemRenderer: the item billboard (GROUND context,
                // scale 1.0, camera-facing) is 0.5 across, twice the 0.25
                // cube AABB — egg / snowball / ender pearl / XP bottle all
                // rendered at 2x (the "giant bottle").
                bounds = new AABB(-0.25D, -0.25D, -0.25D, 0.25D, 0.25D, 0.25D);
                previewCenterY = 0.0F;
            }
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Entity preview bounds correction failed; keeping the AABB stand-in", t);
            bounds = entity.getBoundingBox();
            previewCenterY = (float) bounds.getYsize() * 0.5F;
        }
        EntityRenderState state;
        try {
            state = sanitizeEntityPreviewState(
                    Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(entity, 1.0F));
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Entity preview render state extraction failed; degrading to the flat icon", t);
            state = null;
        }
        if (state == null) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        // Measured-geometry refinement (2026-11-29 "Immersive Aircraft hard
        // clipping"): modded vehicles draw far outside their entity AABB
        // (quadrocopter AABB 1.5 vs model 3.5 blocks, warship 13), and no
        // fixed pad covers an arbitrary model/AABB mismatch. Probe the
        // submitted geometry once per entity type (model space) and let the
        // fit use it when it is clearly bigger than the AABB stand-in —
        // vanilla previews keep their hand-tuned corrections.
        float previewCenterX = 0.0F;
        float previewCenterZ = 0.0F;
        AABB measured = EntityGeometryProbe.measure(
                Minecraft.getInstance().getEntityRenderDispatcher(), state);
        if (measured != null && span(measured) > span(bounds) * 1.25F) {
            bounds = bounds.minmax(measured);
            previewCenterX = (float) ((bounds.minX + bounds.maxX) * 0.5D);
            previewCenterY = (float) ((bounds.minY + bounds.maxY) * 0.5D);
            previewCenterZ = (float) ((bounds.minZ + bounds.maxZ) * 0.5D);
        }
        float span = span(bounds);
        if (span <= 0.0F) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        int textureSize = Math.max(1, Math.round(16.0F * scale));
        Quaternionf jq = new Quaternionf(rotation.x(), rotation.y(), rotation.z(), rotation.w()).normalize();
        Vector3f euler = jq.getEulerAnglesXYZ(new Vector3f());
        // The PIP render target is built from x0..y1 and hard-clips the 3D
        // render at its edges, while scale() fits the model to the visible
        // square (textureSize). A diagonal drag projects up to the bbox
        // space diagonal (~1.7x span) — 1.42x the 0.82-fit rest extent — so
        // a square-sized target always cut the extremities (2026-11-28
        // "preview square still hard-clipped"; growing the square alone
        // cannot help because the auto-fit scales the model with it). Pad
        // the rect a quarter square per side: a 1.5x target covers the
        // sqrt(3) worst case, and the pad stays invisible because the target
        // clears transparent and the blit is premultiplied alpha with no
        // scissor — overflow overlaps the surrounding UI like the legacy
        // direct-render previews instead of being clipped.
        int pad = textureSize / 4;
        // Rest yaw (2026-11-29, see the state's field doc): the fresh
        // painting hangs SOUTH and its artwork quad (cull-on
        // entitySolidZOffsetForward) loses the PIP winding cull to its
        // planks back — the L4 preview showed plain planks. A half turn
        // about the model centre puts the artwork on the winning side of
        // the cull while it keeps facing the camera (framebuffer shoelace
        // check: the turned artwork quad lands CCW/front-facing). Cutout
        // models run cull-off and living keeps the vanilla recipe, so
        // everything else stays at 0.
        float restYawDeg = entity instanceof Painting ? 180.0F : 0.0F;
        gg.getRenderState().addPicturesInPictureState(new EntityIcon3DRenderState(
                state,
                euler.x * (180.0F / (float) Math.PI),
                euler.y * (180.0F / (float) Math.PI),
                euler.z * (180.0F / (float) Math.PI),
                textureSize, span,
                previewCenterX, previewCenterY, previewCenterZ, restYawDeg,
                cx - pad, cy - pad, cx + textureSize + pad, cy + textureSize + pad));
    }

    /** Largest AABB axis — the auto-fit span. */
    private static float span(AABB box) {
        return (float) Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize()));
    }

    /** Post-extraction cleanup mirroring the vanilla inventory-entity preview
     *  ({@code InventoryScreen.extractRenderState}): a world-extracted render
     *  state still carries the entity's ground shadow pieces (they render as
     *  a stray flat quad inside the PIP target), an outline colour and the
     *  entity's own scale factor — the vanilla path clears the first two,
     *  normalizes the scale into the bounding box (forcing 1.0 so the PIP
     *  scale is the only zoom) and pins the light coords to the full-bright
     *  UI value. Hand-built preview entities skipped the world tick pipeline,
     *  so the normalization doubles as the guard against non-initialized
     *  attribute scale. */
    private static EntityRenderState sanitizeEntityPreviewState(EntityRenderState state) {
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.lightCoords = 15728880;
        if (state instanceof LivingEntityRenderState living) {
            living.boundingBoxWidth = living.boundingBoxWidth / living.scale;
            living.boundingBoxHeight = living.boundingBoxHeight / living.scale;
            living.scale = 1.0F;
        }
        return state;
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
            if (PREVIEW_MOB_MARK_LOG.add(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString())) {
                CsgoBox.LOGGER.info("[csgobox] preview mob armed: type={}",
                        BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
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
            CsgoBox.LOGGER.warn("[csgobox] preview mob: spellcaster casting call unreachable, the action degrades", t);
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
            CsgoBox.LOGGER.warn("[csgobox] preview mob: spell constant {} unreachable, the action degrades", name);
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
            CsgoBox.LOGGER.warn("[csgobox] preview mob: {}.{} unreachable, its special action degrades",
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
            if (PREVIEW_MOB_DRIVE_LOG.add(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString())) {
                CsgoBox.LOGGER.info("[csgobox] preview mob anim: type={} (first drive)",
                        BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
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
            living.walkAnimation.stop();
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
        living.walkAnimation.update(phase == 0 ? PREVIEW_MOB_WALK_TARGET : 0.0F, 0.4F, living.isBaby() ? 3.0F : 1.0F);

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
     *  {@code EQUIPPABLE} slot) and render the player wearing it — the worn
     *  look on the viewer's own skin (2026-11-28: replaced the invisible
     *  armor stand, mirroring the 2026-11-22 v1_21_1 rework; equipment
     *  layers registered on the player renderer come along). Unlike the
     *  probed legacy path there is no emptiness detection: pieces whose
     *  equipment assets render nothing degrade visually to a bare player
     *  (acceptable — Forge 26.x armor is vanilla-class today). Animal armor
     *  (wolf/horse) is filtered out by the humanoid-slot gate at the call
     *  site. */
    private static void renderArmorPlayerPreview(GuiGraphicsExtractor gg, ItemStack stack, LivingEntity player,
                                                 int cx, int cy, Quat rotation, float scale, EquipmentSlot slot) {
        LivingEntity carrier = previewPlayerInstance(player.level());
        if (carrier == null || !armorInstallOnPreview(carrier, stack, slot)) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        AABB bounds = carrier.getBoundingBox();
        float span = (float) Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize()));
        if (span <= 0.0F) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        EntityRenderState state;
        try {
            state = sanitizeEntityPreviewState(
                    Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(carrier, 1.0F));
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Armor preview render state extraction failed; degrading to the flat icon", t);
            state = null;
        }
        if (state == null) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        int textureSize = Math.max(1, Math.round(16.0F * scale));
        Quaternionf jq = new Quaternionf(rotation.x(), rotation.y(), rotation.z(), rotation.w()).normalize();
        Vector3f euler = jq.getEulerAnglesXYZ(new Vector3f());
        // The PIP render target is built from x0..y1 and hard-clips the 3D
        // render at its edges, while scale() fits the model to the visible
        // square (textureSize). A diagonal drag projects up to the bbox
        // space diagonal (~1.7x span) — 1.42x the 0.82-fit rest extent — so
        // a square-sized target always cut the extremities (2026-11-28
        // "preview square still hard-clipped"; growing the square alone
        // cannot help because the auto-fit scales the model with it). Pad
        // the rect a quarter square per side: a 1.5x target covers the
        // sqrt(3) worst case, and the pad stays invisible because the target
        // clears transparent and the blit is premultiplied alpha with no
        // scissor — overflow overlaps the surrounding UI like the legacy
        // direct-render previews instead of being clipped.
        int pad = textureSize / 4;
        gg.getRenderState().addPicturesInPictureState(new EntityIcon3DRenderState(
                state,
                euler.x * (180.0F / (float) Math.PI),
                euler.y * (180.0F / (float) Math.PI),
                euler.z * (180.0F / (float) Math.PI),
                textureSize, span,
                0.0F, (float) bounds.getYsize() * 0.5F, 0.0F,
                0.0F, // living carrier keeps the vanilla bodyRot-180 recipe — no rest yaw
                cx - pad, cy - pad, cx + textureSize + pad, cy + textureSize + pad));
    }

    /** Equips {@code stack} into {@code slot} on the shared carrier: every
     *  equipment slot is wiped first (the carrier is shared across
     *  inspections — stale pieces must not linger). */
    private static boolean armorInstallOnPreview(LivingEntity carrier, ItemStack stack, EquipmentSlot slot) {
        try {
            for (EquipmentSlot clearSlot : EquipmentSlot.values()) {
                carrier.setItemSlot(clearSlot, ItemStack.EMPTY);
            }
            carrier.setItemSlot(slot, stack);
            return true;
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Armor preview install failed for {}",
                    BuiltInRegistries.ITEM.getKey(stack.getItem()), t);
            return false;
        }
    }

    public static void renderPersonHeldPreview(GuiGraphicsExtractor gg, ItemStack stack, LivingEntity player,
                                               int cx, int cy, float mouseX, float mouseY, float scale) {
        LivingEntity carrier = previewPlayerInstance(player.level());
        if (carrier == null || player == null || !personInstallOnPreview(carrier, stack, player)) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        AABB bounds = carrier.getBoundingBox();
        float span = (float) Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize()));
        if (span <= 0.0F) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        // CS2 agent posture: body yaw and head pitch track the cursor the
        // way the vanilla inventory body does (O-fields too, or the
        // interpolator smears the pose across frames). Applied before
        // extractEntity snapshots the render state.
        float centreX = cx + 8F * scale;
        float centreY = cy + 8F * scale;
        float yawOff = Math.max(-35F, Math.min(35F, (centreX - mouseX) * 0.6F));
        float pitchOff = Math.max(-25F, Math.min(25F, (mouseY - centreY) * 0.4F));
        carrier.yBodyRot = 180F + yawOff;
        carrier.yBodyRotO = carrier.yBodyRot;
        carrier.yHeadRot = 180F + yawOff;
        carrier.yHeadRotO = carrier.yHeadRot;
        carrier.setXRot(pitchOff);
        carrier.xRotO = pitchOff;
        EntityRenderState state;
        try {
            state = sanitizeEntityPreviewState(
                    Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(carrier, 1.0F));
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Person preview render state extraction failed; degrading to the flat icon", t);
            state = null;
        }
        if (state == null) {
            renderItem2D(player, gg, stack, cx, cy, scale);
            return;
        }
        int textureSize = Math.max(1, Math.round(16.0F * scale));
        int pad = textureSize / 4;
        gg.getRenderState().addPicturesInPictureState(new EntityIcon3DRenderState(
                state,
                0.0F, 0.0F, 0.0F,
                textureSize, span,
                0.0F, (float) bounds.getYsize() * 0.5F, 0.0F,
                0.0F,
                cx - pad, cy - pad, cx + textureSize + pad, cy + textureSize + pad));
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
            CsgoBox.LOGGER.warn("Person preview install failed for {}",
                    BuiltInRegistries.ITEM.getKey(stack.getItem()), t);
            return false;
        }
    }

    /** Shared client-side player carrier for the armor preview: built from
     *  the local player's game profile so the preview shows the viewer's own
     *  skin, cached like the other preview entities. Never armed for the
     *  mob-inspect animation (this path does not call markPreviewMob). */
    private static final String PREVIEW_PLAYER_CACHE_KEY = "csgobox:preview_player";

    private static LivingEntity previewPlayerInstance(Level level) {
        Entity cached = ENTITY_PREVIEW_INSTANCES.get(PREVIEW_PLAYER_CACHE_KEY);
        if (cached instanceof LivingEntity living && cached.level() == level) {
            return living;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(level instanceof ClientLevel clientLevel)) {
            return null;
        }
        try {
            PreviewPlayer carrier = new PreviewPlayer(clientLevel, mc.player.getGameProfile());
            // See PREVIEW_ENTITY_IDS: same 26.2 zero-id guard as above.
            carrier.setId(PREVIEW_ENTITY_IDS++);
            carrier.setPos(0.0D, 0.0D, 0.0D);
            carrier.setXRot(0.0F);
            // Living rest facing = bodyRot 180, same init as
            // entityPreviewInstance below — NOT setYRot: the player model's
            // facing is read off the body/head rotation fields, which a
            // fresh Player initializes from the constructor yaw (0) and
            // setYRot never touches, so this carrier parked back-to-camera
            // (2026-11-29 armor inspect report). Entity yaw itself stays
            // untouched (see the yaw note in entityPreviewInstance).
            carrier.yBodyRot = 180.0F;
            carrier.yBodyRotO = 180.0F;
            carrier.yHeadRot = 180.0F;
            carrier.yHeadRotO = 180.0F;
            ENTITY_PREVIEW_INSTANCES.put(PREVIEW_PLAYER_CACHE_KEY, carrier);
            CsgoBox.LOGGER.info("[csgobox] armor preview: player carrier ready");
            return carrier;
        } catch (Throwable t) {
            CsgoBox.LOGGER.warn("Armor preview player creation failed", t);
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

    /** Fixed profile id for the vanilla default character: DefaultPlayerSkin
     *  .get resolves DEFAULT_SKINS[floorMod(hashCode, 18)] (9 slim + 9 wide),
     *  so this id lands on wide steve (slot 15) — the same mapping and slot
     *  order as 1.21.1. The slim default (alex, slot 0) would be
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
     *  via the PreviewPlayer override. The PLAYER entry goes through
     *  {@link #setPersonPreviewPlayer} instead. */
    public static void setPersonPreviewSkin(PersonPreviewSkin skin) {
        if (skin == null || skin == PersonPreviewSkin.PLAYER) {
            return;
        }
        personPreviewSkin = skin;
        personPreviewPlayerUuid = null;
        personPreviewPlayerName = "";
        personPreviewPlayerSkin = null;
    }

    /** Online player carried by the preview in PLAYER mode. The look is
     *  read live from the connection's player list every frame (this also
     *  follows async skin swaps, e.g. CustomSkinLoader's late loads); the
     *  click-time snapshot here is only the offline fallback. */
    private static PlayerSkin personPreviewPlayerSkin;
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

    /** Shows a specific online player's resolved skin (the server-mode
     *  entries of the inspect screen's agent dropdown). */
    public static void setPersonPreviewPlayer(UUID uuid, String name, PlayerSkin skin) {
        if (uuid == null || skin == null) {
            return;
        }
        personPreviewSkin = PersonPreviewSkin.PLAYER;
        personPreviewPlayerUuid = uuid;
        personPreviewPlayerName = name == null ? "" : name;
        personPreviewPlayerSkin = skin;
    }

    /** Live re-read of the PLAYER target's skin: PlayerInfo updates in
     *  place when skins resolve asynchronously (vanilla's first fetch and
     *  skin mods like CustomSkinLoader both land there), so reading per
     *  frame follows the look instead of freezing the click-time copy.
     *  The snapshot is refreshed along the way, so the offline fallback
     *  keeps the last seen look. Null while the target is offline. */
    private static PlayerSkin livePersonPreviewPlayerSkin() {
        if (personPreviewSkin != PersonPreviewSkin.PLAYER || personPreviewPlayerUuid == null) {
            return null;
        }
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        PlayerInfo info = connection == null
                ? null : connection.getPlayerInfo(personPreviewPlayerUuid);
        if (info == null) {
            return null;
        }
        PlayerSkin skin = info.getSkin();
        if (skin != null) {
            personPreviewPlayerSkin = skin;
        }
        return skin;
    }

    /** Name-plate-less RemotePlayer: the shared armor preview carrier. */
    private static final class PreviewPlayer extends RemotePlayer {
        private PreviewPlayer(ClientLevel level, GameProfile profile) {
            super(level, profile);
        }

        @Override
        public boolean shouldShowName() {
            return false;
        }

        /** The agent dropdown's chosen character: SELF keeps the viewer's
         *  own skin, DEFAULT resolves through {@link DefaultPlayerSkin}
         *  so texture, slim arms, cape and elytra switch together (the
         *  default skins carry no cape, which drops the viewer's own cape
         *  while one is shown — CS2 agents have no capes either), and
         *  PLAYER follows the picked online player's live look. */
        @Override
        public PlayerSkin getSkin() {
            switch (personPreviewSkin) {
                case DEFAULT:
                    return DefaultPlayerSkin.get(SKIN_DEFAULT_UUID);
                case PLAYER: {
                    PlayerSkin live = livePersonPreviewPlayerSkin();
                    if (live != null) {
                        return live;
                    }
                    return personPreviewPlayerSkin != null
                            ? personPreviewPlayerSkin : super.getSkin();
                }
                default:
                    return super.getSkin();
            }
        }
    }
}
