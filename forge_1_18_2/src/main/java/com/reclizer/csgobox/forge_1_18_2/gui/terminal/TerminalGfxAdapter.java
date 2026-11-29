package com.reclizer.csgobox.forge_1_18_2.gui.terminal;

import com.reclizer.csgobox.mcshared.gui.terminal.TerminalGfx;
import com.reclizer.csgobox.forge_1_18_2.gui.CsLookItemScreen;
import com.reclizer.csgobox.forge_1_18_2.utils.AnimRenderOps;
import com.reclizer.csgobox.forge_1_18_2.utils.RenderFontTool;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Platform adapter over the shared {@link TerminalGfx} render surface
 * (2026-11-29 terminal-GUI sink): delegates to the era-native
 * {@code AnimRenderOps} / {@code RenderFontTool} and converts the
 * era-neutral texture ids / text of the mcshared terminal regions.
 */
public final class TerminalGfxAdapter implements TerminalGfx {

    private final PoseStack gg;

    public TerminalGfxAdapter(PoseStack gg) {
        this.gg = gg;
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int color) {
        AnimRenderOps.fill(gg, x0, y0, x1, y1, color);
    }

    @Override
    public void fillGradient(int x0, int y0, int x1, int y1, int c0, int c1) {
        AnimRenderOps.fillGradientOp(gg, x0, y0, x1, y1, c0, c1);
    }

    @Override
    public void blitTextured(String tex, int x, int y, int w, int h, int texW, int texH) {
        AnimRenderOps.blitTextured(gg, new ResourceLocation(tex), x, y, w, h, texW, texH);
    }

    @Override
    public void blitTextured(String tex, int x, int y, int w, int h,
                             int u0, int v0, int uw, int vh, int texW, int texH, int tint) {
        AnimRenderOps.blitTextured(gg, new ResourceLocation(tex), x, y, w, h, u0, v0, uw, vh, texW, texH, tint);
    }

    @Override
    public boolean supports3D() {
        return AnimRenderOps.supports3D();
    }

    @Override
    public void renderItem2D(Player player, ItemStack stack, float cx, float cy, float scale) {
        // pre-26 AnimRenderOps anchors the icon box top-left — back out half
        AnimRenderOps.renderItem2D(player, gg, stack, cx - 8F * scale, cy - 8F * scale, scale);
    }

    @Override
    public void renderItem3D(ItemStack stack, Player player, int x, int y,
                             com.reclizer.csgobox.utils.Quat rotation, float scale) {
        AnimRenderOps.renderItem3D(gg, stack, player, x, y, rotation, scale);
    }

    @Override
    public void clearDepth() {
        AnimRenderOps.clearDepth(gg);
    }

    @Override
    public void beginModalLift() {
        gg.pushPose();
        gg.translate(0.0F, 0.0F, 101.0F);
    }

    @Override
    public void endModalLift() {
        gg.popPose();
    }

    @Override
    public void scissor(int x, int y, int w, int h) {
        AnimRenderOps.scissor(gg, x, y, w, h);
    }

    @Override
    public void scissorDisable() {
        AnimRenderOps.scissorDisable(gg);
    }

    @Override
    public void flush() {
        AnimRenderOps.flush(gg);
    }

    @Override
    public int drawSpacedText(Font font, String text, float x, float y,
                              float spacing, float scale, int color) {
        return RenderFontTool.drawSpacedText(gg, font, text, x, y, spacing, scale, color);
    }

    @Override
    public int drawStringClamped(Font font, String text, float x, float y,
                                 int ox, int oy, float scale, int maxW, int color) {
        return RenderFontTool.drawStringClamped(gg, font, text, x, y, ox, oy, scale, maxW, color);
    }

    @Override
    public int drawString(Font font, FormattedCharSequence text, float x, float y,
                          int ox, int oy, float scale, int color) {
        return RenderFontTool.drawString(gg, font, text, x, y, ox, oy, scale, color);
    }

    @Override
    public String text(String key, Object... args) {
        return new TranslatableComponent(key, args).getString();
    }

    @Override
    public void openInspect(ItemStack item, int grade, Screen returnScreen) {
        Minecraft.getInstance().setScreen(new CsLookItemScreen(item, grade, returnScreen));
    }
}
