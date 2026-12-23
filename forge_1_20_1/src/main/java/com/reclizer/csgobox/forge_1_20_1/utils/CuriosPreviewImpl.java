package com.reclizer.csgobox.forge_1_20_1.utils;

import com.mojang.logging.LogUtils;
import com.reclizer.csgobox.utils.Quat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.client.CuriosRendererRegistry;
import top.theillusivec4.curios.api.type.ISlotType;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Sole home of the Curios (饰品栏) preview code on this platform: this is the
 * only class in {@code utils} that references {@code top.theillusivec4.curios.*}.
 *
 * <p>Optional-dependency discipline (same as {@link TaczPreviewImpl}): the
 * JVM resolves class constants during verification, so a hot class that
 * carries a Curios type in its constant pool can throw
 * {@code NoClassDefFoundError} at link time on a Curios-less client. Every
 * public entry point is reached only through the neutral {@link CuriosPreview}
 * facade, which checks {@code ModList.isLoaded("curios")} first, so the Curios
 * classes are only resolved when the mod is actually installed.
 *
 * <p>The impl leans on the shared pieces of {@link AnimRenderOps} (preview
 * player carrier map, entity probe, player renderer entry points) through its
 * package-private surface — no Curios type ever appears there.
 */
public final class CuriosPreviewImpl {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Cache key for the shared preview player inside
     *  {@link AnimRenderOps#ENTITY_PREVIEW_INSTANCES}. */
    private static final String CURIOS_PLAYER_CACHE_KEY = "csgobox:curios_player";

    /** Items whose curios body renderer is registered — probe result cached
     *  per item id (matching runs every preview frame). Strong map: a weak
     *  one silently rebuilt entries and spawned fresh carriers per GC. */
    private static final Map<String, Boolean> CURIOS_WEARABLE_MATCH = new HashMap<>();

    /** First curios slot slug that accepts an item, cached per item id. */
    private static final Map<String, Object> CURIOS_WEARABLE_SLUG = new HashMap<>();

    /** Player-carrier preview bounds cached per item id (the carrier is
     *  constant but the worn piece varies the envelope). */
    private static final Map<String, Object> CURIOS_PREVIEW_BOUNDS = new HashMap<>();

    /** "Probed, nothing rendered" sentinel — the preview falls back to the
     *  flat icon (same discipline as the entity preview caches). */
    private static final Object NO_CENTER = new Object();

    private CuriosPreviewImpl() {
    }

    static boolean isBodyWearable(ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        Boolean cached = CURIOS_WEARABLE_MATCH.get(id);
        if (cached != null) {
            return cached;
        }
        boolean wearable = curiosProbeWearable(stack);
        CURIOS_WEARABLE_MATCH.put(id, wearable);
        return wearable;
    }

    private static boolean curiosProbeWearable(ItemStack stack) {
        try {
            if (!CuriosApi.getCurio(stack).isPresent()) {
                return false;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                return false;
            }
            Map<String, ISlotType> slots = CuriosApi.getItemStackSlots(stack, mc.level);
            if (slots.isEmpty()) {
                return false;
            }
            return CuriosRendererRegistry.getRenderer(stack.getItem()).isPresent();
        } catch (Throwable t) {
            LOGGER.warn("Curios wearable probe failed for {}",
                    BuiltInRegistries.ITEM.getKey(stack.getItem()), t);
            return false;
        }
    }

    /** 3D preview of a curios wearable: equip the shared preview player and
     *  render it — the worn look, not the floating item. Degrades to the
     *  flat icon when the carrier or the slot install fails. */
    static void render3D(GuiGraphics gg, ItemStack stack, LivingEntity player,
                         int cx, int cy, Quat rotation, float scale) {
        LivingEntity carrier = playerCarrier(player.level());
        String slug = curiosWearableSlug(stack);
        if (carrier == null || slug == null || !curiosInstallOnPreview(carrier, stack, slug)) {
            AnimRenderOps.renderItem2DFlat(player, gg, stack, cx, cy, scale);
            return;
        }
        AnimRenderOps.ModelBounds bounds = curiosPreviewBounds(stack, carrier);
        if (bounds != AnimRenderOps.NO_BOUNDS
                && AnimRenderOps.renderEntityPreview(gg, carrier, bounds, cx, cy, rotation, scale)) {
            return;
        }
        AnimRenderOps.renderItem2DFlat(player, gg, stack, cx, cy, scale);
    }

    /** The shared preview player, cached like the other preview entities.
     *  Built from the local player's game profile so the preview shows the
     *  viewer's own skin; curios slot handlers are built client-side via
     *  {@code reset()} (real players receive them through server sync, a
     *  locally constructed one must assemble them from the slot registry).
     *  Called without a mod gate because the armor / person-held previews
     * share the same carrier; the Curios-only work is the gated
     *  {@code reset()} call below. */
    static LivingEntity playerCarrier(Level level) {
        Entity cached = AnimRenderOps.ENTITY_PREVIEW_INSTANCES.get(CURIOS_PLAYER_CACHE_KEY);
        if (cached instanceof LivingEntity living && cached.level() == level) {
            return living;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(level instanceof ClientLevel clientLevel)) {
            return null;
        }
        try {
            AnimRenderOps.PreviewPlayer carrier =
                    new AnimRenderOps.PreviewPlayer(clientLevel, mc.player.getGameProfile());
            carrier.setPos(0.0D, 64.0D, 0.0D);
            carrier.setYRot(180.0F);
            carrier.setXRot(0.0F);
            if (ModList.get().isLoaded("curios")) {
                CuriosApi.getCuriosInventory(carrier).resolve().ifPresent(ICuriosItemHandler::reset);
            }
            AnimRenderOps.ENTITY_PREVIEW_INSTANCES.put(CURIOS_PLAYER_CACHE_KEY, carrier);
            LOGGER.info("[csgobox] curios preview: player carrier ready");
            return carrier;
        } catch (Throwable t) {
            LOGGER.warn("Curios preview player creation failed", t);
            return null;
        }
    }

    /** Installs {@code stack} at slot 0 of {@code slug}: the carrier is
     *  shared across every inspected item, so every curios slot (functional
     *  and cosmetic) plus all equipment slots are wiped first or the
     *  previous piece keeps rendering alongside the new one. */
    private static boolean curiosInstallOnPreview(LivingEntity carrier, ItemStack stack, String slug) {
        try {
            clearWearables(carrier);
            for (EquipmentSlot clearSlot : EquipmentSlot.values()) {
                carrier.setItemSlot(clearSlot, ItemStack.EMPTY);
            }
            Optional<ICuriosItemHandler> inv = CuriosApi.getCuriosInventory(carrier).resolve();
            if (inv.isEmpty()) {
                return false;
            }
            inv.get().setEquippedCurio(slug, 0, stack);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("Curios preview install failed for slug={}", slug, t);
            return false;
        }
    }

    /** Wipes every curios slot (functional and cosmetic) on the carrier.
     *  Callers arrive through {@link CuriosPreview#clearWearables}, which
     *  applies the mod gate before calling this. */
    static void clearWearables(LivingEntity carrier) {
        Optional<ICuriosItemHandler> inv = CuriosApi.getCuriosInventory(carrier).resolve();
        if (inv.isEmpty()) {
            return;
        }
        for (ICurioStacksHandler stacksHandler : inv.get().getCurios().values()) {
            IDynamicStackHandler stacks = stacksHandler.getStacks();
            for (int i = 0; i < stacks.getSlots(); i++) {
                stacks.setStackInSlot(i, ItemStack.EMPTY);
            }
            IDynamicStackHandler cosmetic = stacksHandler.getCosmeticStacks();
            for (int i = 0; i < cosmetic.getSlots(); i++) {
                cosmetic.setStackInSlot(i, ItemStack.EMPTY);
            }
        }
    }

    /** First curios slot slug that accepts the item (alphabetical for
     *  determinism; multi-slot items preview in their first one). */
    private static String curiosWearableSlug(ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        Object cached = CURIOS_WEARABLE_SLUG.get(id);
        if (cached instanceof String slug) {
            return slug;
        }
        Minecraft mc = Minecraft.getInstance();
        String slug = null;
        if (mc.level != null) {
            Map<String, ISlotType> slots = CuriosApi.getItemStackSlots(stack, mc.level);
            slug = slots.keySet().stream().sorted().findFirst().orElse(null);
        }
        CURIOS_WEARABLE_SLUG.put(id, slug);
        return slug;
    }

    /** Bounds of the player carrier wearing {@code stack}, cached per item
     *  id — a one-shot INFO records the fit the first time each piece is
     *  probed (same diagnostic shape as the entity previews). */
    private static AnimRenderOps.ModelBounds curiosPreviewBounds(ItemStack stack, Entity carrier) {
        String cacheKey = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        Object cached = CURIOS_PREVIEW_BOUNDS.get(cacheKey);
        if (cached instanceof AnimRenderOps.ModelBounds bounds) {
            return bounds;
        }
        if (cached == NO_CENTER) {
            return AnimRenderOps.NO_BOUNDS;
        }
        AnimRenderOps.ModelBounds bounds = AnimRenderOps.probeEntityBounds(carrier);
        if (bounds == AnimRenderOps.NO_BOUNDS) {
            LOGGER.info("[csgobox] curios preview: {} probe empty; staying on the flat icon", cacheKey);
        } else {
            LOGGER.info("[csgobox] curios preview: {} span={} (player-carrier fit)",
                    cacheKey, bounds.span());
        }
        CURIOS_PREVIEW_BOUNDS.put(cacheKey, bounds == AnimRenderOps.NO_BOUNDS ? NO_CENTER : bounds);
        return bounds;
    }
}
