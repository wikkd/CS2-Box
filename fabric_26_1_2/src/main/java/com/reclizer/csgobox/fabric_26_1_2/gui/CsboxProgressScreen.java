package com.reclizer.csgobox.fabric_26_1_2.gui;

import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxBulkResult;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketBoxOpenResult;
import com.reclizer.csgobox.fabric_26_1_2.sounds.ModSounds;
import com.reclizer.csgobox.utils.ColorTools;
import com.reclizer.csgobox.utils.Easing;
import com.reclizer.csgobox.fabric_26_1_2.utils.AnimRenderOps;
import com.reclizer.csgobox.fabric_26_1_2.utils.IconListTools;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.loader.api.FabricLoader;
import com.reclizer.csgobox.fabric_26_1_2.utils.RenderFontTool;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Box opening animation screen. The displayed item strip is supplied by the
 * server result packet, so the animation and the final reward share the same
 * authoritative data.
 */
public class CsboxProgressScreen extends Screen {
    private static final int MAX_WAIT_TICKS = 200;
    /**
     * After the strip finishes we drain bulk result chunks for a few extra
     * ticks (they may not arrive in the same frame), then show the
     * consolidated result; falls back to the single-item popup otherwise.
     */
    private static final int MAX_BULK_WAIT_TICKS = 100;

    // Per-frame texture lookups resolved once (was Identifier.parse() every frame).
    private static final Identifier SPOT_GLOW = Identifier.parse("csgobox:textures/screens/spot_glow.png");
    private static final Identifier LENS_VIGNETTE = Identifier.parse("csgobox:textures/screens/lens_vignette.png");

    private final Player player;
    private final long expectedRequestId;
    private final float randomWidth;
    private final int totalTicks;

    private final List<ItemStack> itemInput = new ArrayList<>();
    private final List<Integer> gradeInput = new ArrayList<>();

    private float startWidth;
    private boolean startSwitch = true;
    private int startTime = 0;
    private int openTime = 0;
    private float velocityLerp = 0;
    private float lastRenderWidth = 0F;
    private float renderWidthAdd = 0F;
    private float targetScroll = 0F;
    private float soundWidthAdd = 0;

    // Hard cap on tick-sound playback rate. The pixel-accumulator trigger
    // (soundWidthAdd > soundThreshold) gives the scroll its audible rhythm,
    // but at peak velocity it can fire every 1-2 ticks, which exceeds the
    // 8-channel OpenAL pool and floods the log with "Maximum sound pool
    // size reached" warnings. Wall-clock throttle (not game-time — game-time
    // is not monotonic across pause/unpause) keeps playback under ~8 Hz
    // while preserving the per-icon click the user hears.
    private static final long MIN_TICK_SOUND_INTERVAL_MS = 120L;
    private long lastTickSoundMs = 0L;

    private Integer serverWinningIndex = null;
    private ItemStack resultItem = ItemStack.EMPTY;
    private int resultGrade = 0;
    private int waitingTicks = 0;

    // Rejected opens (cooldown, missing key, dead player) arrive as an empty
    // result; show a brief message instead of silently closing the screen.
    private static final int REJECT_CLOSE_TICKS = 40;
    private boolean rejected = false;
    private int rejectedTicks = 0;

    // Bulk-result aggregation state. waitingBulkTicks < 0 means we are not in
    // the drain phase yet; while draining, every chunk with our request id is
    // consumed and the finish fires after two quiet ticks or the hard cap.
    private int waitingBulkTicks = -1;
    private int quietBulkTicks = 0;
    private List<ItemStack> bulkItems = List.of();
    private List<Integer> bulkGrades = List.of();

    /**
     * ESC-skip: while the scroll is playing, pressing ESC jumps straight to
     * the reveal instead of closing the screen. The box is already opened
     * server-side; this only skips the decorative rolling strip.
     */
    private boolean skipRequested = false;

    public CsboxProgressScreen(Player player, long requestId) {
        super(Minecraft.getInstance(), Minecraft.getInstance().font, Component.literal("cs_progress"));
        this.player = player;
        this.expectedRequestId = requestId;
        this.randomWidth = ThreadLocalRandom.current().nextFloat() * (111F - 93.5F) + 93.5F;
        this.totalTicks = readAnimationTicks();
    }

    @Override
    protected void init() {
        super.init();
        this.startWidth = this.width;
    }

    private float easedScroll(float progressTick, float totalTicks, float totalDistance) {
        float rampFrac = 5F / Math.max(1F, totalTicks - 1F);
        float t = progressTick / Math.max(1F, totalTicks - 1F);
        if (t < rampFrac) {
            // Ramp: cubic segment with zero start velocity, C1-continuous
            // with easeOutCubic at t = rampFrac (solves the strip starting
            // at full speed; the old curve has its max slope at t=0).
            float u = t / rampFrac;
            float sr = 1F - (1F - rampFrac) * (1F - rampFrac) * (1F - rampFrac);
            float dr = 3F * (1F - rampFrac) * (1F - rampFrac) * rampFrac;
            float a = dr - 2F * sr;
            float b = 3F * sr - dr;
            return (a * u * u * u + b * u * u) * totalDistance;
        }
        return totalDistance * Easing.easeOutCubic(t);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTicks);
        renderBg(guiGraphics, partialTicks);
    }

    /**
     * CS2-style depth-of-field backdrop: always blur the live world regardless
     * of the blurriness option. This hook runs once per frame (blurring again
     * in renderBg throws "Can only blur once per frame"). With the Blur mod
     * loaded, defer to vanilla so the mod's mixins keep driving the radius.
     */
    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor guiGraphics) {
        if (FabricLoader.getInstance().isModLoaded("blur")) {
            super.extractBlurredBackground(guiGraphics);
        } else {
            AnimRenderOps.renderBlurredBackground(guiGraphics);
        }
    }

    /**
     * Top-right "ESC 跳过" hint shown while the opening scroll is running and
     * skippable (the server result has arrived and the strip has not yet
     * reached the reveal). A small slate keycap with "ESC" plus the localised
     * skip label, so the player knows they can press ESC to skip.
     */
    private void renderSkipHint(GuiGraphicsExtractor guiGraphics) {
        if (this.serverWinningIndex == null || this.startTime >= this.totalTicks) {
            return;
        }
        Component label = Component.translatable("gui.csgobox.progress.skip");
        String key = "ESC";
        float labelScale = 0.7F;
        float keyScale = 0.6F;
        int keyH = 18;
        int keyW = Math.round(this.font.width(key) * keyScale) + 12;
        int marginRight = 14;
        int marginTop = 12;

        int keyX = this.width - marginRight - keyW;
        int keyY = marginTop;

        // Localised label sits to the left of the keycap, vertically centred.
        int labelW = Math.round(this.font.width(label) * labelScale);
        int labelX = keyX - 8 - labelW;
        int labelY = keyY + Math.round((keyH - this.font.lineHeight * labelScale) / 2.0F);
        RenderFontTool.drawString(guiGraphics, this.font, label.getVisualOrderText(),
                labelX, labelY, 0, 0, labelScale, 0xFFE6EAEE);

        // Keycap: slate border + inner fill (ButtonPalette.CLOSE family).
        AnimRenderOps.fill(guiGraphics, keyX, keyY, keyX + keyW, keyY + keyH, 0xFF6C7680);
        AnimRenderOps.fill(guiGraphics, keyX + 1, keyY + 1, keyX + keyW - 1, keyY + keyH - 1, 0xFF3A4148);
        float textX = keyX + (keyW - this.font.width(key) * keyScale) / 2.0F;
        float textY = keyY + (keyH - this.font.lineHeight * keyScale) / 2.0F + 1;
        RenderFontTool.drawString(guiGraphics, this.font,
                net.minecraft.network.chat.Component.literal(key).getVisualOrderText(),
                textX, textY, 0, 0, keyScale, 0xFFE6EAEE);
    }

    private void renderBg(GuiGraphicsExtractor guiGraphics, float partialTicks) {
        if (this.minecraft == null) return;
        this.minecraft.options.hideGui = true;

        // CS2-style backdrop: the blur is applied by extractBlurredBackground;
        // here we only dim the blurred world (24% black — keep the blur visible).
        AnimRenderOps.fill(guiGraphics, 0, 0, this.width, this.height, 0x3C000000);

        if (rejected) {
            Component msg = Component.translatable("gui.csgobox.progress.rejected");
            float scale = 1.0F;
            float w = this.font.width(msg) * scale;
            RenderFontTool.drawString(guiGraphics, this.font, msg.getVisualOrderText(),
                    (this.width - w) / 2.0F, this.height * 40 / 100, 0, 0, scale, 0xFFFF5555);
        }

        // Top-right "ESC 跳过" hint while the scroll is running.
        renderSkipHint(guiGraphics);

        if (openTime < 5) return;

        // Compute the resize-adjusted render position separately from the
        // lastRenderWidth we keep for next-tick interpolation. lastRenderWidth
        // must hold the raw tick value so a window resize mid-animation does
        // not produce a one-frame snap when the lerp runs on the next tick.
        float renderWidthNow = renderWidthAdd;
        if (this.width != startWidth) {
            renderWidthNow *= this.width / startWidth;
        }

        float progress = Mth.clamp(partialTicks, 0.0F, 1.0F);
        int count = Math.min(itemInput.size(), gradeInput.size());
        float scrollNow = Mth.lerp(progress, lastRenderWidth, renderWidthNow);
        // CS2-style spotlight centred on the golden line: a soft lamp glow
        // behind the strip plus per-card brightness falloff (fully lit at the
        // line, smoothly dimmed outside the spotlight radius).
        float spacing = this.width * 20F / 100F;
        float lineX = this.width / 2F;
        float stripStartX = this.width * randomWidth / 100F;
        float lensTop = this.height * 37F / 100F;
        float cellWidth = this.width * 18F / 100F;
        float cellHeight = this.height * 25F / 100F;
        float spotRadius = this.width * 30F / 100F;
        float spotCX = lineX;
        float spotCY = lensTop + cellHeight / 2F;

        // Soft lamp glow behind the strip - a clean radial gradient with a
        // transparent rim (the old lens_vignette.png baked in a black ring).
        int glowR = (int) (this.height * 45F / 100F);
        AnimRenderOps.blitTextured(guiGraphics,
                SPOT_GLOW,
                (int) spotCX - glowR, (int) spotCY - glowR,
                glowR * 2, glowR * 2);

        // Strip pass: cards keep their raw size; brightness falls off with
        // distance from the golden line (smoothstep), like the original.
        for (int i = count - 1; i >= 0; i--) {
            ItemStack itemStack = itemInput.get(i);
            if (itemStack.isEmpty()) continue;
            float itemX = stripStartX + i * spacing - scrollNow;
            if (itemX > this.width + cellWidth || itemX + cellWidth < -cellWidth) continue;
            IconListTools.renderItemProgress(player, guiGraphics, itemStack,
                    itemX, lensTop, this.width, this.height, gradeInput.get(i));
            float nx = (itemX + cellWidth / 2F - spotCX) / spotRadius;
            float t = Math.min(nx * nx, 1.0F);
            float smooth = t * t * (3F - 2F * t);
            int dim = (int) (0x99 * smooth);
            if (dim > 0) {
                AnimRenderOps.fill(guiGraphics, (int) itemX, (int) lensTop, (int) (itemX + cellWidth),
                        (int) (lensTop + cellHeight) + 2, dim << 24);
            }
        }

        lastRenderWidth = renderWidthAdd;

        // CS2Deck-style magnifier lens: a fixed circular viewport that the
        // passing strip zooms through (whole strip rendered again scaled about
        // the lens centre, so the same card stays aligned). The magnified
        // strip is clipped to the disc itself (slice scissors) - a true
        // magnifier bounded by the circular filter edge, not a single-card
        // "focus" animation.
        float lensCX = this.width / 2F;
        float lensCY = this.height / 2F;
        float lensScale = IconListTools.FOCUS_PEAK_SCALE;
        float lensR = this.width * 20F / 100F;
        int lensMinX = (int) (lensCX - lensR);
        int lensMinY = (int) (lensCY - lensR);
        int lensW = (int) (lensR * 2F);
        float magnifiedTop = lensCY + (lensTop - lensCY) * lensScale;
        float magnifiedBottom = magnifiedTop + cellHeight * lensScale;
        float cardScale = cellWidth * lensScale;
        // Only cards whose magnified rect reaches the lens bbox can ever show
        // in a slice - resolve that index window once instead of scanning the
        // whole strip for every slice.
        int iMin = count;
        int iMax = -1;
        for (int i = 0; i < count; i++) {
            float itemX = stripStartX + i * spacing - scrollNow;
            float pX = lensCX + (itemX - lensCX) * lensScale;
            if (pX + cardScale <= lensMinX) continue;
            if (pX >= lensMinX + lensW) break;
            if (iMin == count) iMin = i;
            iMax = i;
        }
        // Real-time magnification bounded by the circular lens edge. Scissor
        // only supports rectangles, so the magnified strip is drawn in
        // horizontal slices whose rects are inscribed in the disc (far edge
        // from the centre; height adapts to the arc slope) so nothing spills
        // outside the circle. Adjacent slices with identical clip rects merge
        // into one band so the per-card redraw runs once per band.
        int yMin = Math.max(lensMinY, (int) Math.ceil(magnifiedTop));
        int yMax = Math.min(lensMinY + lensW, (int) Math.floor(magnifiedBottom));
        int maxBands = yMax - yMin + 1;
        int[] bands = new int[maxBands * 4];
        int bandCount = 0;
        int y = yMin;
        int curY = yMin, curH = 0, curX0 = 0, curX1 = 0;
        boolean curOpen = false;
        while (y <= yMax) {
            float farDist = Math.max(Math.abs(y - lensCY), Math.abs(y + 1 - lensCY));
            float slope = farDist / (float) Math.sqrt(Math.max(lensR * lensR - farDist * farDist, 1.0F));
            int h = Math.max(1, Math.min(16, (int) Math.ceil(0.5F / Math.max(slope, 0.03F))));
            h = Math.min(h, yMax - y + 1);
            float farDy = Math.max(Math.abs(y - lensCY), Math.abs(y + h - lensCY));
            float halfW2 = lensR * lensR - farDy * farDy;
            if (halfW2 > 0F) {
                float halfW = (float) Math.sqrt(halfW2);
                int x0 = (int) (lensCX - halfW);
                int x1 = (int) (lensCX + halfW) + 1;
                if (!curOpen || x0 != curX0 || x1 != curX1) {
                    if (curOpen) {
                        int o = bandCount++ * 4;
                        bands[o] = curY; bands[o + 1] = curH; bands[o + 2] = curX0; bands[o + 3] = curX1;
                    }
                    curY = y; curH = h; curX0 = x0; curX1 = x1; curOpen = true;
                } else {
                    curH += h;
                }
            } else if (curOpen) {
                int o = bandCount++ * 4;
                bands[o] = curY; bands[o + 1] = curH; bands[o + 2] = curX0; bands[o + 3] = curX1;
                curOpen = false;
            }
            y += h;
        }
        if (curOpen) {
            int o = bandCount++ * 4;
            bands[o] = curY; bands[o + 1] = curH; bands[o + 2] = curX0; bands[o + 3] = curX1;
        }
        for (int b = 0; b < bandCount; b++) {
            int o = b * 4;
            int by = bands[o], bh = bands[o + 1], x0 = bands[o + 2], x1 = bands[o + 3];
            // Opaque lens backing: the vignette's glass centre is fully
            // transparent, so without this the raw 1x strip drawn in the
            // strip pass would bleed through the disc and double up with
            // the magnified view. Fill the whole band first - the raw
            // residue is sealed under a neutral glass-colour plate.
            float backingDy = Math.min(Math.abs(by - lensCY), Math.abs(by + bh - lensCY));
            float backingHalfW2 = lensR * lensR - backingDy * backingDy;
            int backingX0 = x0;
            int backingX1 = x1;
            if (backingHalfW2 > 0F) {
                float backingHalfW = (float) Math.sqrt(backingHalfW2);
                backingX0 = (int) (lensCX - backingHalfW);
                backingX1 = (int) (lensCX + backingHalfW) + 1;
            }
            AnimRenderOps.fill(guiGraphics, backingX0, by, backingX1, by + bh, 0xFF545454);
            AnimRenderOps.scissor(guiGraphics, x0, by, x1 - x0, bh);
            for (int i = iMax; i >= iMin; i--) {
                ItemStack itemStack = itemInput.get(i);
                if (itemStack.isEmpty()) continue;
                float itemX = stripStartX + i * spacing - scrollNow;
                float pX = lensCX + (itemX - lensCX) * lensScale;
                if (pX > x1 + cardScale || pX + cardScale < x0) continue;
                IconListTools.renderItemProgressFocus(player, guiGraphics, itemStack,
                        pX, magnifiedTop, this.width, this.height, gradeInput.get(i), lensScale);
            }
            AnimRenderOps.scissorDisable(guiGraphics);
        }

        // Circular backing mask: transparent center (magnified strip shows
        // through) and transparent outside the disc too (the four corners of
        // the blit square stay see-through), only a soft rim shade around the
        // glass edge marks the lens silhouette.
        AnimRenderOps.blitTextured(guiGraphics,
                LENS_VIGNETTE,
                lensMinX, lensMinY,
                lensW, lensW);


        // Bright golden marker line, like the original. Height matches the
        // card as shown at the line: the lens centre is the golden line
        // itself, so the stopped card is the magnified strip card
        // (magnifiedTop..magnifiedBottom), not the raw 1x strip cell.
        // Freeze frame (CS2 reveal): the golden line dyes to the winner's
        // grade color and a soft bloom of the same color settles along it.
        float settle = Math.max(0F, Math.min(1F, this.waitingBulkTicks / 6F));
        if (settle > 0F) {
            drawRevealBloom(guiGraphics, (int) lineX, (int) magnifiedTop,
                    (int) lineX + 2, (int) magnifiedBottom, settle);
        }
        AnimRenderOps.fill(guiGraphics, (int) lineX, (int) magnifiedTop, (int) lineX + 2, (int) magnifiedBottom,
                revealLineColor(settle));

    }

    /** The marker line's color: gold while the strip rolls, blending
     *  into the winning grade's color once the strip settles. */
    private int revealLineColor(float settle) {
        if (settle <= 0F) {
            return ColorTools.argbColor(230, 255, 215, 0);
        }
        int gradeRgb = ColorTools.colorItems(this.resultGrade) & 0xFFFFFF;
        return blendRgb(ColorTools.argbColor(230, 255, 215, 0), 0xE6000000 | gradeRgb, settle);
    }

    /** Soft bloom along the settled marker line: two nested vertical
     *  gradient bands fading out above and below the stopped card. */
    private void drawRevealBloom(GuiGraphicsExtractor guiGraphics, int x0, int top, int x1, int bottom, float settle) {
        int gradeRgb = ColorTools.colorItems(this.resultGrade) & 0xFFFFFF;
        int core = ((int) (0x30 * settle)) << 24 | gradeRgb;
        int halo = ((int) (0x16 * settle)) << 24 | gradeRgb;
        int half = (int) Math.max(12, (bottom - top) * 0.45F);
        AnimRenderOps.fillGradient(guiGraphics, x0 - 26, top - half, x1 + 26, top, gradeRgb, halo);
        AnimRenderOps.fillGradient(guiGraphics, x0 - 26, bottom, x1 + 26, bottom + half, halo, gradeRgb);
        AnimRenderOps.fillGradient(guiGraphics, x0 - 10, top - half, x1 + 10, top, gradeRgb, core);
        AnimRenderOps.fillGradient(guiGraphics, x0 - 10, bottom, x1 + 10, bottom + half, core, gradeRgb);
    }

    /** Linear blend between two ARGB colors (t = 0..1; alpha from from). */
    private static int blendRgb(int from, int to, float t) {
        int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (from & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    @Override
    public void tick() {
        super.tick();

        if (rejected) {
            rejectedTicks++;
            if (rejectedTicks >= REJECT_CLOSE_TICKS) {
                this.onClose();
            }
            return;
        }

        if (serverWinningIndex == null) {
            waitingTicks++;
            if (waitingTicks > MAX_WAIT_TICKS) {
                this.onClose();
                return;
            }

            var result = PacketBoxOpenResult.consumeMatching(expectedRequestId);
            if (result == null) {
                return;
            }
            if (result.animationItems().isEmpty()) {
                this.rejected = true;
                return;
            }

            this.serverWinningIndex = result.winningIndex();
            this.itemInput.clear();
            this.itemInput.addAll(result.animationItems());
            this.gradeInput.clear();
            this.gradeInput.addAll(result.animationGrades());
            this.resultGrade = result.grade();
            int winningIndex = Mth.clamp(this.serverWinningIndex, 0, Math.max(0, this.itemInput.size() - 1));
            // The winning strip entry carried full data components (the decoy
            // entries travel component-free), so it is the granted item itself.
            this.resultItem = this.itemInput.get(winningIndex).copy();
            return;
        }

        openTime++;
        if (openTime < 2) return;

        if (startSwitch) {
            startSwitch = false;
            this.startWidth = this.width;

            int winningIndex = Mth.clamp(serverWinningIndex, 0, Math.max(0, itemInput.size() - 1));
            float itemSpacing = startWidth * 20.0F / 100.0F;
            float startX = startWidth * randomWidth / 100.0F;
            float goldenLine = startWidth / 2.0F;
            float cellWidth = startWidth * 18.0F / 100.0F;
            this.targetScroll = startX + winningIndex * itemSpacing - goldenLine + cellWidth / 2.0F;
        }

        if (openTime < 5) return;

        if (startTime < totalTicks) {
            startTime++;
        }

        if (startTime >= totalTicks) {
            if (waitingBulkTicks < 0) {
                waitingBulkTicks = 0;
                quietBulkTicks = 0;
                bulkItems = new ArrayList<>();
                bulkGrades = new ArrayList<>();
            }
            waitingBulkTicks++;
            drainBulkChunks();
            if (waitingBulkTicks >= MAX_BULK_WAIT_TICKS
                    || (waitingBulkTicks >= 10 && quietBulkTicks >= 2)) {
                finishAndShowResult();
            }
            return;
        }

        float progress = (float) startTime;
        renderWidthAdd = easedScroll(progress, totalTicks, targetScroll);

        float prevProgress = (float) Math.max(0, startTime - 1);
        velocityLerp = (easedScroll(progress, totalTicks, targetScroll)
                - easedScroll(prevProgress, totalTicks, targetScroll)) / 35F;

        float thresholdStart = startWidth * randomWidth / 100F - startWidth / 2;
        float thresholdEnd = thresholdStart + startWidth * 20F * 35 / 100F;
        float soundThreshold = (renderWidthAdd >= thresholdEnd)
                ? startWidth * 10F / 100F
                : startWidth * 20F / 100F;

        float velocity = velocityLerp * 35F;
        soundWidthAdd += startWidth / 173F * velocity;
        if (soundWidthAdd > soundThreshold) {
            soundWidthAdd = 0;
            float tickVol = 0.5F;
            if (tickVol > 0) {
                long nowMs = System.currentTimeMillis();
                if (nowMs - lastTickSoundMs >= MIN_TICK_SOUND_INTERVAL_MS) {
                    lastTickSoundMs = nowMs;
                    player.level().playSound(player, player.getX(), player.getY(), player.getZ(),
                            ModSounds.CS_DITA.get(), SoundSource.NEUTRAL, tickVol * 10F, 1F);
                }
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) {
            if (this.serverWinningIndex != null) {
                // ESC during the scroll → skip straight to the reveal.
                this.requestSkip();
            } else {
                // Result not in yet — nothing to reveal, close as before.
                this.onClose();
            }
            return true;
        }
        return super.keyPressed(event);
    }

    /**
     * ESC-skip: end the scroll immediately and reveal the result. The server
     * result has already arrived (guarded by {@link #serverWinningIndex}), so
     * we jump the strip to its final position and finish after one more bulk
     * drain pass, so in-flight bulk chunks are still collected.
     */
    private void requestSkip() {
        if (this.serverWinningIndex == null) {
            return;
        }
        this.skipRequested = true;
        this.startTime = this.totalTicks;
        if (this.waitingBulkTicks < 0) {
            this.waitingBulkTicks = 0;
            this.quietBulkTicks = 0;
            this.bulkItems = new ArrayList<>();
            this.bulkGrades = new ArrayList<>();
        }
        // Reveal on the next tick after one more drain pass.
        this.waitingBulkTicks = MAX_BULK_WAIT_TICKS - 1;
    }

    /** Drains every pending bulk chunk matching this screen's request id. */
    private void drainBulkChunks() {
        boolean got = false;
        PacketBoxBulkResult chunk;
        while ((chunk = PacketBoxBulkResult.consumeMatching(this.expectedRequestId)) != null) {
            this.bulkItems.addAll(chunk.items());
            this.bulkGrades.addAll(chunk.grades());
            got = true;
        }
        this.quietBulkTicks = got ? 0 : this.quietBulkTicks + 1;
    }

    /** Shows the consolidated bulk result (single-item popup if none arrived). */
    private void finishAndShowResult() {
        // restore hideGui BEFORE setScreen — Minecraft.setScreen calls
        // Screen.removed() (not onClose()), so the onClose hideGui=false
        // reset below would never run otherwise, leaving the HUD hidden
        // after bulk open completes.
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = false;
        }
        if (!this.bulkItems.isEmpty()) {
            List<ItemStack> allItems = new ArrayList<>();
            List<Integer> allGrades = new ArrayList<>();
            if (!this.resultItem.isEmpty()) {
                allItems.add(this.resultItem.copy());
                allGrades.add(this.resultGrade);
            }
            allItems.addAll(this.bulkItems);
            allGrades.addAll(this.bulkGrades);
            Minecraft.getInstance().setScreen(new CsboxBulkResultScreen(this.player, allItems, allGrades));
        } else if (!this.resultItem.isEmpty()) {
            Minecraft.getInstance().setScreen(new CsLookItemScreen(this.resultItem, this.resultGrade));
        } else {
            this.onClose();
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = false;
        }
        super.onClose();
    }

    @Override
    public void removed() {
        // Death/respawn or any external setScreen() replacement only calls
        // Screen.removed() (never onClose()), so restore the HUD here too —
        // otherwise dying mid-animation leaves hideGui=true and the HUD
        // (health bar / hotbar / crosshair) disappears permanently after
        // respawn.
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = false;
        }
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static int readAnimationTicks() {
        return 145;
    }
}
