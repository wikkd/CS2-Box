package com.reclizer.csgobox.forge_1_18_2.utils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

public final class RenderFontTool {
    private RenderFontTool() {
    }

    public static int drawString(PoseStack pose, Font pFont, FormattedCharSequence pText, float pX, float pY, int ox, int oy, float scale, int pColor) {
        Font font = pFont != null ? pFont : Minecraft.getInstance().font;
        if (font == null) {
            return 0;
        }
        pose.pushPose();
        pose.translate(pX - ox, pY - oy, 0);
        if (scale != 1.0F) {
            pose.scale(scale, scale, 1.0F);
        }
        font.drawShadow(pose, pText, 0, 0, pColor);
        pose.popPose();
        return font.width(pText);
    }

    public static int drawSpacedText(PoseStack pose, Font pFont, String text,
                                     float pX, float pY, float spacingPx, float scale, int pColor) {
        Font font = pFont != null ? pFont : Minecraft.getInstance().font;
        if (font == null || text == null || text.isEmpty()) {
            return 0;
        }
        // One pose push for the whole run — the old loop called drawString
        // per glyph, each pushing/popping a PoseStack entry (hundreds of
        // matrix copies + allocations per frame across the terminal text).
        // The cursor advances in scaled space via pose.translate; per-char
        // advance is rounded in SCREEN pixels first so both the glyph
        // positions and the returned width match the old behaviour exactly.
        pose.pushPose();
        pose.translate(pX, pY, 0);
        pose.scale(scale, scale, 1.0F);
        float x = 0;
        for (int i = 0; i < text.length(); i++) {
            String c = String.valueOf(text.charAt(i));
            font.drawShadow(pose, FormattedCharSequence.forward(c, Style.EMPTY), 0, 0, pColor);
            int advance = Math.round(font.width(c) * scale);
            float gap = i < text.length() - 1 ? spacingPx : 0;
            pose.translate((advance + gap) / scale, 0, 0);
            x += advance + gap;
        }
        pose.popPose();
        return Math.round(x);
    }

    public static int drawStringClamped(PoseStack pose, Font pFont, String text,
                                        float pX, float pY, int ox, int oy, float scale,
                                        int maxPixelWidth, int pColor) {
        Font font = pFont != null ? pFont : Minecraft.getInstance().font;
        if (font == null || text == null || text.isEmpty()) {
            return 0;
        }
        int scaledWidth = Math.round(font.width(text) * scale);
        if (scaledWidth <= maxPixelWidth) {
            return drawString(pose, font, FormattedCharSequence.forward(text, Style.EMPTY),
                    pX, pY, ox, oy, scale, pColor);
        }
        String ellipsis = "\u2026";
        int ellipsisScaled = Math.round(font.width(ellipsis) * scale);
        int availableScaled = maxPixelWidth - ellipsisScaled;
        if (availableScaled <= 0) {
            return drawString(pose, font, FormattedCharSequence.forward(ellipsis, Style.EMPTY),
                    pX, pY, ox, oy, scale, pColor);
        }
        int bestLen = 0;
        int low = 0;
        int high = text.length();
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int w = Math.round(font.width(text.substring(0, mid)) * scale);
            if (w <= availableScaled) {
                bestLen = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        String truncated = text.substring(0, bestLen) + ellipsis;
        return drawString(pose, font, FormattedCharSequence.forward(truncated, Style.EMPTY),
                pX, pY, ox, oy, scale, pColor);
    }

    public static int drawStringClamped(PoseStack pose, Font pFont, Component text,
                                        float pX, float pY, int ox, int oy, float scale,
                                        int maxPixelWidth, int pColor) {
        if (text == null) {
            return 0;
        }
        return drawStringClamped(pose, pFont, text.getString(),
                pX, pY, ox, oy, scale, maxPixelWidth, pColor);
    }
}
