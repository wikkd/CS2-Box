package com.reclizer.csgobox.forge_1_20_1.gui;

import com.reclizer.csgobox.forge_1_20_1.utils.AnimRenderOps;
import com.reclizer.csgobox.forge_1_20_1.utils.ButtonPalette;
import com.reclizer.csgobox.forge_1_20_1.utils.RenderFontTool;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The bottom-left toolbar of the look screen: icon buttons that slide up
 * into place on open, glow while hovered, and show a small caption above.
 * Two layouts — the shipment toolbar carries the wear (ⓘ) button, the
 * compact inspect toolbar replaces it with the sticker button (no dead
 * slot). Render-only state (hover index + glow) lives here; the click
 * handling stays on the screen, which re-derives the same rects from
 * {@link LookLayout}.
 */
public final class LookToolbar {
    /** Content bounding boxes (px in the 32x32 texture) per toolbar slot,
     *  kept in sync with the artwork: inspect 30x29, person 28x30,
     *  info 26x26, sticker 30x23, more 5x21. One row per layout — the
     *  compact layout holds different icons than shipment at the same slot
     *  (sticker is slot 2 compact but slot 3 shipment), so the layouts
     *  cannot share positional arrays. */
    private static final int[][] SHIPMENT_CONTENT = {{30, 29}, {28, 30}, {26, 26}, {30, 23}, {5, 21}};
    private static final int[][] COMPACT_CONTENT = {{30, 29}, {28, 30}, {30, 23}, {5, 21}};
    /** The armed first-person slot (TACZ weapons) inserts the gloves glyph
     *  (30x20 in the 32x32 texture) at index 1 and shifts every later slot. */
    private static final int[][] SHIPMENT_CONTENT_FP = {{30, 29}, {30, 20}, {28, 30}, {26, 26}, {30, 23}, {5, 21}};
    private static final int[][] COMPACT_CONTENT_FP = {{30, 29}, {30, 20}, {28, 30}, {30, 23}, {5, 21}};

    /** Tooltip lang keys per toolbar button (shipment toolbar, with wear). */
    private static final String[] TOOLTIP_KEYS = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.info",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };
    /** Tooltip keys for the compact inspect toolbar (no wear button: the
     *  right-click inspect flow confirms nothing about an item's wear). */
    private static final String[] TOOLTIP_KEYS_INSPECT = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };
    /** Tooltip keys with the armed first-person slot at index 1. */
    private static final String[] TOOLTIP_KEYS_FP = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.first_person",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.info",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };
    private static final String[] TOOLTIP_KEYS_INSPECT_FP = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.first_person",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };

    private static final ResourceLocation ICON_INSPECT =
            new ResourceLocation("csgobox:textures/gui/toolbar/inspect.png");
    private static final ResourceLocation ICON_FIRST_PERSON =
            new ResourceLocation("csgobox:textures/gui/toolbar/gloves.png");
    private static final ResourceLocation ICON_PERSON =
            new ResourceLocation("csgobox:textures/gui/toolbar/model.png");
    private static final ResourceLocation ICON_INFO =
            new ResourceLocation("csgobox:textures/gui/toolbar/info.png");
    private static final ResourceLocation ICON_STICKER =
            new ResourceLocation("csgobox:textures/gui/toolbar/sticker.png");
    private static final ResourceLocation ICON_MORE =
            new ResourceLocation("csgobox:textures/gui/toolbar/more.png");

    /** Toolbar hover state: index of hovered button (-1 = none) and 0..1 glow. */
    private int hoveredButton = -1;
    private float glow = 0F;

    /** Eases the hover glow toward its target (called once per client tick). */
    public void tickGlow() {
        float glowTarget = this.hoveredButton >= 0 ? 1F : 0F;
        this.glow += (glowTarget - this.glow) * 0.5F;
    }

    /** Draws the toolbar row and updates the hover state from the cursor.
     *  {@code firstPersonArmed} inserts the TACZ first-person inspect slot
     *  (gloves glyph) at index 1 and shifts every later slot by one;
     *  {@code specialInspect} lights the inspect button's green edge while
     *  a slot-0 special inspect mode (mob animation / blade combo / music)
     *  is active; {@code efInspect} lights the same edge on the person
     *  button while the Epic Fight battle inspect is active there;
     *  {@code personActive} covers both person mode and the EF battle
     *  inspect (the white square hands over to the person slot);
     *  {@code infoActive} lights the wear button while the info panel
     *  shows; {@code enchantActive} lights the more button while the
     *  enchant panel shows. */
    public void render(GuiGraphics guiGraphics, Font font, int screenW, int screenH,
                       int mouseX, int mouseY, int screenTicks,
                       boolean shipment, boolean firstPersonArmed, boolean specialInspect,
                       boolean personActive, boolean efInspect,
                       boolean infoActive, boolean enchantActive) {
        int size = LookLayout.toolbarButtonSize(screenH);
        int y = LookLayout.toolbarButtonY(screenH);
        // The wear (ⓘ) button ships only in shipment flows; the inspect
        // toolbar is compact [inspect, sticker, more] with no dead slot.
        // The first-person inspect button rides slot 1 when armed and
        // shifts every later slot by one.
        int personSlot = firstPersonArmed ? 2 : 1;
        int infoSlot = shipment ? personSlot + 1 : -1;
        int moreSlot = (shipment ? personSlot + 2 : personSlot + 1) + 1;
        ResourceLocation[] icons;
        String[] tooltips;
        int[][] contents;
        if (firstPersonArmed) {
            icons = shipment
                    ? new ResourceLocation[]{ICON_INSPECT, ICON_FIRST_PERSON, ICON_PERSON, ICON_INFO, ICON_STICKER, ICON_MORE}
                    : new ResourceLocation[]{ICON_INSPECT, ICON_FIRST_PERSON, ICON_PERSON, ICON_STICKER, ICON_MORE};
            tooltips = shipment ? TOOLTIP_KEYS_FP : TOOLTIP_KEYS_INSPECT_FP;
            contents = shipment ? SHIPMENT_CONTENT_FP : COMPACT_CONTENT_FP;
        } else {
            icons = shipment
                    ? new ResourceLocation[]{ICON_INSPECT, ICON_PERSON, ICON_INFO, ICON_STICKER, ICON_MORE}
                    : new ResourceLocation[]{ICON_INSPECT, ICON_PERSON, ICON_STICKER, ICON_MORE};
            tooltips = shipment ? TOOLTIP_KEYS : TOOLTIP_KEYS_INSPECT;
            contents = shipment ? SHIPMENT_CONTENT : COMPACT_CONTENT;
        }
        this.hoveredButton = -1;
        for (int i = 0; i < icons.length; i++) {
            int x = LookLayout.toolbarButtonX(i, screenH);
            int by = y + LookLayout.toolbarEnterRise(screenTicks, i);
            int alpha = (int) (0xFF * LookLayout.toolbarEnterEase(screenTicks, i));

            boolean hover = ButtonPalette.isInside(mouseX, mouseY, x, by, size, size);
            if (hover) {
                this.hoveredButton = i;
            }
            // Inspect (index 0) owns the default mode and keeps the white
            // square unless person mode takes it; its green edge lights only
            // while a special inspect mode (mob animation / EF battle inspect)
            // is active.
            boolean active = (i == 0 && !personActive) || (i == personSlot && personActive)
                    || (i == infoSlot && infoActive)
                    || (i == moreSlot && enchantActive);
            if (hover && !active) {
                guiGraphics.fill(x, by, x + size, by + size,
                        (((alpha * 0x26) >> 8) << 24) | 0xFFFFFF);
            }
            if (active) {
                guiGraphics.fill(x, by, x + size, by + size, (alpha << 24) | 0xFFFFFF);
                if (i == 0 && specialInspect || i == personSlot && efInspect) {
                    guiGraphics.fill(x + 2, by + size - 2, x + size - 2, by + size,
                            (alpha << 24) | 0x54FF54);
                }
            }
            int iconSize = Math.max(12, Math.min(64, size * 3 / 4));
            int maxEdge = Math.max(contents[i][0], contents[i][1]);
            int screenIconW = iconSize * contents[i][0] / maxEdge;
            int screenIconH = iconSize * contents[i][1] / maxEdge;
            int iconX = x + (size - screenIconW) / 2;
            int iconY = by + (size - screenIconH) / 2;
            int u = (32 - contents[i][0]) / 2;
            int v = (32 - contents[i][1]) / 2;
            int iconColor;
            if (active) {
                iconColor = 0xFF1D1D22; // dark icon knocked out of the white square
            } else {
                float b = i == this.hoveredButton ? 1F : 0.9F;
                iconColor = 0xFF000000 | ((int) (0xFF * b) << 16) | ((int) (0xFF * b) << 8) | (int) (0xFF * b);
            }
            iconColor = (alpha << 24) | (iconColor & 0xFFFFFF);
            AnimRenderOps.blitTextured(guiGraphics, icons[i],
                    iconX, iconY, screenIconW, screenIconH, u, v,
                    contents[i][0], contents[i][1], 32, 32, iconColor);
        }
        renderTooltip(guiGraphics, font, screenW, screenH, screenTicks, tooltips);
    }

    private void renderTooltip(GuiGraphics guiGraphics, Font font, int screenW, int screenH,
                               int screenTicks, String[] tooltips) {
        if (this.hoveredButton < 0 || this.glow < 0.05F) {
            return;
        }
        int size = LookLayout.toolbarButtonSize(screenH);
        int x = LookLayout.toolbarButtonX(this.hoveredButton, screenH);
        int y = LookLayout.toolbarButtonY(screenH)
                + LookLayout.toolbarEnterRise(screenTicks, this.hoveredButton);
        int textW = font.width(Component.translatable(tooltips[this.hoveredButton]).getVisualOrderText());
        int tooltipW = (int) (textW * 0.7F) + 8;
        int tooltipH = (int) (font.lineHeight * 0.7F) + 4;
        int tipX = x + (size - tooltipW) / 2;
        int tipY = y - tooltipH - 6;
        tipX = Math.max(2, Math.min(tipX, screenW - tooltipW - 2));
        tipY = Math.max(2, tipY);
        int alpha = (int) (0xCC * this.glow * LookLayout.toolbarEnterEase(screenTicks, this.hoveredButton));
        guiGraphics.fill(tipX, tipY, tipX + tooltipW, tipY + tooltipH, (alpha << 24) | 0x101014);
        int textAlpha = (int) (0xFF * this.glow * LookLayout.toolbarEnterEase(screenTicks, this.hoveredButton));
        RenderFontTool.drawString(guiGraphics, font,
                Component.translatable(tooltips[this.hoveredButton]).getVisualOrderText(),
                tipX + 4, tipY + 2, 0, 0, 0.7F, (textAlpha << 24) | 0xCCCCCC);
    }
}
