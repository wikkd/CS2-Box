package com.reclizer.csgobox.mcshared.gui.terminal;

import com.reclizer.csgobox.utils.Quat;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Era-neutral render surface for the mcshared terminal GUI regions
 * (2026-11-29 terminal-GUI sink): one handle per frame, implemented by each
 * platform's {@code TerminalGfxAdapter} over its era-native
 * {@code AnimRenderOps} / {@code RenderFontTool} (26.x
 * {@code GuiGraphicsExtractor} / 1.20+ {@code GuiGraphics} / 1.18.2
 * {@code PoseStack}).
 *
 * <p>Contracts the adapters must normalize:
 * <ul>
 *   <li>{@link #blitTextured(String, int, int, int, int, int, int)} texture
 *       ids are {@code "ns:path"} strings (parsed at the adapter edge);</li>
 *   <li>{@link #renderItem2D} pins the item's VISUAL CENTRE on
 *       {@code (cx, cy)} — 26.x {@code AnimRenderOps} is centre-anchored,
 *       pre-26 back out {@code 8*scale};</li>
 *   <li>{@link #renderItem3D} takes the TOP-LEFT of the preview square
 *       (era-uniform {@code AnimRenderOps} semantics);</li>
 *   <li>{@link #text} applies {@code getString()} — every mcshared region
 *       renders plain strings.</li>
 * </ul>
 */
public interface TerminalGfx {

    // --- fills ---
    void fill(int x0, int y0, int x1, int y1, int color);

    void fillGradient(int x0, int y0, int x1, int y1, int c0, int c1);

    // --- textured blits ---
    void blitTextured(String tex, int x, int y, int w, int h, int texW, int texH);

    void blitTextured(String tex, int x, int y, int w, int h,
                      int u0, int v0, int uw, int vh, int texW, int texH, int tint);

    // --- items ---
    boolean supports3D();

    /** Centre-anchored 2D item render (see class doc). */
    void renderItem2D(Player player, ItemStack stack, float cx, float cy, float scale);

    /** Top-left-anchored 3D item render (see class doc). */
    void renderItem3D(ItemStack stack, Player player, int x, int y, Quat rotation, float scale);

    // --- clipping / batching ---
    /** Modal lift pair (see {@code TerminalConfirmDialog}): legacy depth
     *  pipelines (forge 1.20.1 / 1.18.2) translate 101 z-units so the modal
     *  paints over the terminal drawn before it; draw-order pipelines
     *  (26.x PIP, 1.21.x) no-op both. */
    void beginModalLift();

    void endModalLift();

    /** Clears the depth buffer inside the active clip (legacy PIP path needs
     *  it so later-drawn corner UI paints over the 3D/2D item preview; a
     *  no-op on the 26.x PIP composite). */
    void clearDepth();

    void scissor(int x, int y, int w, int h);

    void scissorDisable();

    void flush();

    // --- fonts ---
    int drawSpacedText(Font font, String text, float x, float y,
                       float spacing, float scale, int color);

    int drawStringClamped(Font font, String text, float x, float y,
                          int ox, int oy, float scale, int maxW, int color);

    int drawString(Font font, FormattedCharSequence text, float x, float y,
                   int ox, int oy, float scale, int color);

    // --- era text ---
    /** Era translatable factory with {@code getString()} applied. */
    String text(String key, Object... args);

    // --- platform inspect showcase ---
    /** Opens the platform {@code CsLookItemScreen} 3D showcase. */
    void openInspect(ItemStack item, int grade, Screen returnScreen);
}
