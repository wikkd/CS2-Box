package com.reclizer.csgobox.mcshared.gui.terminal;

import com.reclizer.csgobox.terminal.DotGridTiling;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.mcshared.gui.terminal.TerminalOfferItems;
import com.reclizer.csgobox.terminal.TerminalAnims;
import com.reclizer.csgobox.terminal.TerminalPalette;
import com.reclizer.csgobox.terminal.WearBands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Region 4+5: dealer chat stream — avatar, bubble lines, system messages,
 * offer cards and the typing indicator. Pure rendering + layout; timing from
 * {@link TerminalAnims}, state from {@link NegotiationModel}. Newest entries
 * at the bottom, only the visible window drawn (≤64 kept).
 *
 * era: decoupled
 */
public final class TerminalChatRegion {

    public static final String TEX_AVATAR = "csgobox:textures/gui/terminal/terminal_avatar.png";
    public static final String TEX_ROUND_RECT = "csgobox:textures/gui/terminal/terminal_round_rect.png";
    public static final String TEX_DOT = "csgobox:textures/gui/terminal/terminal_dot.png";
    public static final String TEX_DOT_TILE = "csgobox:textures/gui/terminal/terminal_dot_tile.png";
    /** Hard-edged white circle (32x32) — perfect pill corners (terminal_circle.png). */
    public static final String TEX_CIRCLE = "csgobox:textures/gui/terminal/terminal_circle.png";

    // HTML prototype px -> gui px (canvas 1356 -> gui 427, k = 427/1356).
    private static final int AVATAR_SIZE = 11;
    private static final int GAP = 3;
    /** Vertical gap between chat entries (TERMINAL-LAYOUT-SPEC §4: .msg
     *  margin-bottom 13px canvas ≈ 4 gui) — the old shared 2px read as
     *  bubbles/cards sticking together (2026-11-25 L4 spacing feedback). */
    private static final int ENTRY_GAP = 4;
    private static final int CARD_W = 82;
    private static final int CARD_THUMB_W = 30;
    private static final int ROW_H = 6; // offer-info line-height 1.55 @12px (TERMINAL-LAYOUT-SPEC §3)
    /** Card height = 4 info rows + vertical padding (design offer-info 87px -> gui 28). */
    private static final int CARD_H = 4 * ROW_H + 4;
    /** Offer-card text column: from the text origin (x+39) to 2px short of
     *  the card's inner edge. Every info row clamps to this so long localized
     *  names / status suffixes stop at an ellipsis instead of spilling over
     *  the card border onto the dotted background. */
    private static final int CARD_TEXT_W = CARD_W - 39 - 2;
    private static final int MAX_ENTRIES = 64;
    /** 13px font × line-height 1.55 (docs/TERMINAL-LAYOUT-SPEC.md §3). */
    private static final int LINE_H = 6;
    /** Chat bubble line pitch (slightly taller than system lines for legibility). */
    private static final int BUBBLE_LINE_H = 7;
    /** Bubble text padding (HTML .bubble padding: 8px 12px). */
    private static final int BUBBLE_PAD_X = 5;
    private static final int BUBBLE_PAD_Y = 4;
    /** Bubble font scale: 13px / 8px glyph base (TERMINAL-LAYOUT-SPEC §1). */
    private static final float BUBBLE_SCALE = 0.54F;
    /** Bubble wrap cap: taller than the old 3-line cap so long dealer quips
     *  stay readable instead of collapsing into an ellipsis. */
    private static final int BUBBLE_MAX_LINES = 5;
    /** Minimum bubble width (typing dots + horizontal padding). */
    private static final int BUBBLE_MIN_W = 24;
    /** System-message wrap cap (HTML .sys-reject stays compact). */
    private static final int SYS_MAX_LINES = 2;
    /** Letter-spacing slack subtracted from the system-message wrap budget:
     *  drawSpacedText adds 0.16px per gap on top of the measured glyph width. */
    private static final int SYS_WRAP_SLACK = 16;
    private static final String ELLIPSIS = "…";

    /** Wheel scroll state: offset in px, clamped to [0, maxScroll] by each render. */
    private int scrollOffset;
    private int maxScroll;
    /** True after the user wheels away from the newest entry (re-armed at the bottom). */
    private boolean userScrolled;

    /** Visible offer-card hit rects for click-to-inspect (CS2 chat cards). */
    private record CardHit(int x, int y, int w, int h, NegotiationModel.Offer offer) {
    }

    private final List<CardHit> cardHits = new ArrayList<>();
    private int clipLeft, clipTop, clipRight, clipBottom;

    /** Bounded cache for wrapped line lists: the height pass and the draw pass
     *  wrap the same 64 entries at the same width every frame, and wrapPlain
     *  does binary-search font.width() + substring() per line. Keying on the
     *  Font instance also invalidates on resource-pack reload (MC rebuilds it). */
    private static final int MAX_WRAP_CACHE = 256;
    private final Map<WrapKey, List<String>> wrapCache = new HashMap<>();

    /** Cached bubble geometry: height and draw passes query each visible line
     *  every frame, so wrap + font.width run only when the localized text,
     *  row width or Font instance changes (resource-pack reload rebuilds Font). */
    private static final int MAX_BUBBLE_CACHE = 128;
    private final Map<BubbleKey, BubbleLayout> bubbleLayouts = new HashMap<>();

    private record BubbleKey(Font font, String text, int availW, boolean typing) {
    }

    private record WrapKey(Font font, String text, int maxPixelWidth, int maxLines,
                           boolean wordAware) {
    }

    private List<String> wrapped(Font font, String text, int maxPixelWidth, int maxLines) {
        return wrapped(font, text, maxPixelWidth, maxLines, false);
    }

    private List<String> wrapped(Font font, String text, int maxPixelWidth, int maxLines,
                                 boolean wordAware) {
        WrapKey key = new WrapKey(font, text, maxPixelWidth, maxLines, wordAware);
        List<String> cached = wrapCache.get(key);
        if (cached != null) {
            return cached;
        }
        List<String> lines = wordAware
                ? wrapWords(font, text, maxPixelWidth, maxLines)
                : wrapPlain(font, text, maxPixelWidth, maxLines);
        if (wrapCache.size() >= MAX_WRAP_CACHE) {
            wrapCache.clear();
        }
        wrapCache.put(key, lines);
        return lines;
    }

    /** 滚轮：scrollY>0 = 上滚（看更早），scrollOffset 向顶部（减小）。 */
    public void scrolled(double scrollY) {
        scrollOffset -= (int) Math.round(scrollY * 6);
        userScrolled = true;
    }

    public void render(TerminalGfx gg, int x0, int y0, int x1, int y1,
                       long nowMs, NegotiationModel model) {
        // panel background: dot grid tiles (24px period, 1 blit per dot)
        int bodyTop = y0 + 9; // below the title strip (28px strip -> gui 9)
        drawDotGrid(gg, x0 + 3, bodyTop + 1, x1 - x0 - 5, y1 - bodyTop - 3);
        // faint arms-dealer logo watermark behind the chat stream (CS2
        // reference). The source texture caps at ~5% alpha; a single pass
        // keeps the silhouette subtle so chat text always reads on top.
        int wmSize = Math.min(x1 - x0 - 16, y1 - bodyTop - 24);
        if (wmSize > 24) {
            int wmX = x0 + (x1 - x0 - wmSize) / 2;
            int wmY = bodyTop + (y1 - bodyTop - wmSize) / 2;
            gg.blitTextured(TerminalOfferRegion.TEX_AVATAR_WM,
                    wmX, wmY, wmSize, wmSize,
                    0, 0, 128, 128, 128, 128, 0xFFDCE6EE);
        }
        // title strip
        Font font = Minecraft.getInstance().font;
        gg.drawSpacedText(font,
                TerminalText.get(gg, "csgobox.terminal.chat.title"),
                x0 + 4, y0 + 2, 0.6F, 0.47F, TerminalPalette.TEXT);

        this.cardHits.clear();
        this.clipLeft = x0;
        this.clipTop = bodyTop;
        this.clipRight = x1;
        this.clipBottom = y1;

        // Top-down stream: newest entries at the bottom; overflow auto-follows
        // the newest. scrollOffset = px scrolled down (0 = top, max = newest).
        List<Object> entries = model.history();
        int start = Math.max(0, entries.size() - MAX_ENTRIES);
        int viewportH = y1 - bodyTop - 1;
        int availW = x1 - x0 - 5;
        // One height pass per frame (the old code measured every entry twice,
        // once with a 3px narrower width than the draw pass — heights must
        // match the width the entry is actually drawn at).
        int count = entries.size() - start;
        int[] heights = new int[count];
        int totalH = 0;
        for (int i = 0; i < count; i++) {
            heights[i] = entryHeight(gg, entries.get(start + i), availW, model);
            totalH += heights[i] + ENTRY_GAP;
        }
        maxScroll = Math.max(0, totalH - viewportH);
        if (!userScrolled || scrollOffset >= maxScroll - 2) {
            scrollOffset = maxScroll; // follow the newest entry
            userScrolled = false;
        } else {
            scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));
        }
        // Entries clip to the panel body: a card straddling the bottom (or
        // top strip) edge must not leak out — its 2D item icon draws at
        // z=2/z=100 and passes the depth test against the later-drawn z=0
        // action bar (2026-11-25 scroll report: a scrolled-out card's gem
        // covered the round counter and the accept capsule). Every icon path
        // flushes its batch in-place (endBatch), so the active scissor clips
        // the icon; the loop's fills/text stay queued and their z=0 spill is
        // covered by the later-drawn same-z panels. The flush BEFORE the
        // scissor emits the queued title text — it sits above the clip rect
        // and would be cut away by the first in-loop flush otherwise.
        gg.flush();
        gg.scissor(x0, bodyTop, x1 - x0, y1 - bodyTop);
        int top = bodyTop + 1 - scrollOffset;
        for (int i = 0; i < count; i++) {
            int h = heights[i];
            if (top + h < bodyTop + 1) { // fully scrolled out above: skip
                top += h + ENTRY_GAP;
                continue;
            }
            if (top >= y1 - 1) {
                break;
            }
            if (entries.get(start + i) instanceof NegotiationModel.OfferEntry
                    && top >= bodyTop + 1 && top + CARD_H <= y1 - 1) {
                // Only fully visible cards get a hit rect so a scrolled-out
                // card can never be clicked through the chat viewport.
                this.cardHits.add(new CardHit(x0 + 3, top, CARD_W, CARD_H,
                        ((NegotiationModel.OfferEntry) entries.get(start + i)).offer()));
            }
            drawEntry(gg, x0 + 3, top, availW, h, nowMs, model, entries.get(start + i));
            top += h + ENTRY_GAP;
        }
        // Emit whatever the loop left queued while the clip is still active —
        // a straddling entry's z=0 fills would otherwise flush unclipped after
        // the disable and paint over the title strip on the top edge (the
        // bottom edge is covered by the later-drawn action bar anyway).
        gg.flush();
        gg.scissorDisable();
    }

    /** Click on a visible offer card opens its 3D inspect showcase (CS2 chat cards). */
    public boolean mouseDown(int mx, int my, Screen returnScreen, TerminalGfx gg) {
        if (mx < clipLeft || mx > clipRight || my < clipTop || my > clipBottom) {
            return false;
        }
        for (int i = cardHits.size() - 1; i >= 0; i--) {
            CardHit hit = cardHits.get(i);
            if (mx >= hit.x() && mx <= hit.x() + hit.w()
                    && my >= hit.y() && my <= hit.y() + hit.h()) {
                ItemStack item = TerminalOfferItems.itemFor(hit.offer());
                if (!item.isEmpty()) {
                    gg.openInspect(item, TerminalOfferItems.gradeFor(hit.offer()), returnScreen);
                    return true;
                }
            }
        }
        return false;
    }

    /** Vertical extent of one chat entry (bubble / offer card). */
    private int entryHeight(TerminalGfx gg, Object e, int availW, NegotiationModel model) {
        if (e instanceof NegotiationModel.LineEntry le) {
            return layoutBubble(le, availW, gg, isTyping(le, model)).height();
        }
        if (e instanceof NegotiationModel.OfferEntry) {
            return CARD_H;
        }
        if (e instanceof NegotiationModel.SystemEntry se) {
            Font font = Minecraft.getInstance().font;
            List<String> lines = wrapped(font, sysText(se, gg), sysWrapBudget(availW), SYS_MAX_LINES);
            return lines.size() * LINE_H + 4;
        }
        return 6;
    }

    private void drawEntry(TerminalGfx gg, int x, int y, int availW, int h,
                           long nowMs, NegotiationModel model, Object e) {
        if (e instanceof NegotiationModel.LineEntry le) {
            drawLine(gg, x, y, availW, nowMs, model, le);
        } else if (e instanceof NegotiationModel.OfferEntry oe) {
            drawOfferCard(gg, x, y, availW, nowMs, oe);
        } else if (e instanceof NegotiationModel.SystemEntry se) {
            drawSystem(gg, x, y, availW, se);
        }
    }

    /** Dealer bubble: avatar + rounded bubble + wrapped text (or typing dots). */
    private void drawLine(TerminalGfx gg, int x, int y, int availW,
                          long nowMs, NegotiationModel model, NegotiationModel.LineEntry le) {
        // avatar
        gg.blitTextured(TEX_AVATAR, x, y, AVATAR_SIZE, AVATAR_SIZE, 64, 64);
        gg.fill(x - 1, y - 1, x + AVATAR_SIZE + 1, y - 1 + 1, 0xFF000000);
        gg.fill(x - 1, y + AVATAR_SIZE, x + AVATAR_SIZE + 1, y + AVATAR_SIZE + 1, 0xFF000000);
        gg.fill(x - 1, y, x, y + AVATAR_SIZE, 0xFF000000);
        gg.fill(x + AVATAR_SIZE, y, x + AVATAR_SIZE + 1, y + AVATAR_SIZE, 0xFF000000);

        boolean typing = isTyping(le, model);
        BubbleLayout layout = layoutBubble(le, availW, gg, typing);
        int bx = x + AVATAR_SIZE + GAP;
        int bw = layout.width();
        drawRounded(gg, bx, y, bw, layout.height(), TerminalPalette.BUBBLE, 0xFF39444C);
        if (typing) {
            // Compact typing bubble with 3 vertically centred animated dots.
            int dotY = y + (layout.height() - 2) / 2 - 1;
            for (int i = 0; i < 3; i++) {
                float a = TerminalAnims.typingDotAlpha(nowMs, i);
                float dy = TerminalAnims.typingDotY(nowMs, i);
                int cx = bx + (bw - 3 * 4 + 2) / 2 + i * 4;
                blitDotAlpha(gg, cx, dotY + (int) dy, a);
            }
        } else {
            Font font = Minecraft.getInstance().font;
            int textW = bw - 2 * BUBBLE_PAD_X;
            for (int i = 0; i < layout.lines().size(); i++) {
                gg.drawStringClamped(font, layout.lines().get(i),
                        bx + BUBBLE_PAD_X, y + BUBBLE_PAD_Y + i * BUBBLE_LINE_H, 0, 0,
                        BUBBLE_SCALE, textW, TerminalPalette.TEXT);
            }
        }
    }

    private static boolean isTyping(NegotiationModel.LineEntry le, NegotiationModel model) {
        return model.status() == NegotiationModel.Status.TYPING
                && le.round() == model.round();
    }

    /** Bubble geometry shared by the height and draw passes so they never drift. */
    private record BubbleLayout(List<String> lines, int width, int height) {
    }

    /** Row width available to the bubble: past the avatar + gap, capped at
     *  the design max-width 82% of the entry row (TERMINAL-LAYOUT-SPEC §4) —
     *  the old flat 95px cap left wide chat panels half empty. */
    private static int bubbleWidth(int availW) {
        return Math.min(availW - AVATAR_SIZE - GAP, Math.round(availW * 0.82F));
    }

    /** Word-aware wrap + shrink-to-fit bubble width, capped at 82% of the row.
     *  The wrap budget is converted from scaled pixels to unscaled glyph units
     *  (font.width), matching drawStringClamped's scale factor. */
    private BubbleLayout layoutBubble(NegotiationModel.LineEntry le, int availW,
                                      TerminalGfx gg, boolean typing) {
        Font font = Minecraft.getInstance().font;
        String text = TerminalText.get(gg, le.textKey());
        BubbleKey key = new BubbleKey(font, text, availW, typing);
        BubbleLayout cached = bubbleLayouts.get(key);
        if (cached != null) {
            return cached;
        }
        int maxW = bubbleWidth(availW);
        int budget = Math.max(8, Math.round((maxW - 2 * BUBBLE_PAD_X) / BUBBLE_SCALE));
        List<String> lines = wrapped(font, text, budget, BUBBLE_MAX_LINES, true);
        int widest = 0;
        for (String line : lines) {
            widest = Math.max(widest, Math.round(font.width(line) * BUBBLE_SCALE));
        }
        int w = Math.min(maxW, Math.max(BUBBLE_MIN_W, widest + 2 * BUBBLE_PAD_X));
        int h = typing ? Math.max(AVATAR_SIZE, 3 * BUBBLE_LINE_H)
                : Math.max(AVATAR_SIZE, lines.size() * BUBBLE_LINE_H + 2 * BUBBLE_PAD_Y);
        BubbleLayout layout = new BubbleLayout(lines, w, h);
        if (bubbleLayouts.size() >= MAX_BUBBLE_CACHE) {
            bubbleLayouts.clear();
        }
        bubbleLayouts.put(key, layout);
        return layout;
    }

    /** Wrap budget (unscaled glyph units) for a centred system message: the
     *  row minus 6px gutters, converted from the 0.43 scale and tightened by
     *  {@link #SYS_WRAP_SLACK} so the per-gap letter-spacing still fits. */
    private static int sysWrapBudget(int availW) {
        return Math.max(8, Math.round((availW - 6) / 0.43F) - SYS_WRAP_SLACK);
    }

    /** Greedy per-character wrap of a plain string, at most maxLines lines;
     *  overflow ellipsizes the last line inside the budget. Char-level breaks
     *  match how the MC splitter handles CJK dealer lines. Measure is
     *  font.width (unscaled glyph units) — callers pass an already-scaled
     *  pixel budget divided by the target font scale. */
    private static List<String> wrapPlain(Font font, String text, int maxPixelWidth, int maxLines) {
        List<String> lines = new ArrayList<>(maxLines);
        int pos = 0;
        final int n = text.length();
        while (pos < n) {
            String rest = text.substring(pos);
            if (font.width(rest) <= maxPixelWidth) {
                lines.add(rest);
                return lines;
            }
            int lo = 1, hi = rest.length(), fit = 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (font.width(rest.substring(0, mid)) <= maxPixelWidth) {
                    fit = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            if (lines.size() == maxLines - 1) {
                // last allowed line: shrink by one glyph at a time until the
                // ellipsis also fits (fit >= 1 by construction)
                String head = rest.substring(0, fit);
                while (fit > 1 && font.width(head + ELLIPSIS) > maxPixelWidth) {
                    fit--;
                    head = rest.substring(0, fit);
                }
                lines.add(head + ELLIPSIS);
                return lines;
            }
            lines.add(rest.substring(0, fit));
            pos += fit;
        }
        return lines;
    }

    /** Word-aware greedy wrap for dealer bubbles: break at whitespace rather
     *  than splitting English words mid-glyph; CJK lines (no spaces) fall back
     *  to character breaks, and a single word wider than the budget is broken
     *  by character so the line always advances. */
    private static List<String> wrapWords(Font font, String text, int maxPixelWidth, int maxLines) {
        List<String> lines = new ArrayList<>(maxLines);
        int pos = 0;
        final int n = text.length();
        while (pos < n) {
            String rest = text.substring(pos);
            if (font.width(rest) <= maxPixelWidth) {
                lines.add(rest);
                return lines;
            }
            int lo = 1, hi = rest.length(), fit = 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (font.width(rest.substring(0, mid)) <= maxPixelWidth) {
                    fit = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            if (fit < rest.length()) {
                if (rest.charAt(fit) == ' ') {
                    fit++; // consume the separator at the line end
                } else {
                    int space = rest.lastIndexOf(' ', fit - 1);
                    if (space > 0) {
                        fit = space; // back up to the last word boundary
                    }
                }
            }
            if (lines.size() == maxLines - 1) {
                String head = rest.substring(0, fit);
                // Prefer truncating on a word boundary so the ellipsis does
                // not cut a word in half either.
                if (font.width(head + ELLIPSIS) > maxPixelWidth) {
                    int space = head.lastIndexOf(' ');
                    if (space > 0 && font.width(head.substring(0, space) + ELLIPSIS) <= maxPixelWidth) {
                        fit = space;
                        head = head.substring(0, fit);
                    }
                }
                while (fit > 1 && font.width(head + ELLIPSIS) > maxPixelWidth) {
                    fit--;
                    head = rest.substring(0, fit);
                }
                lines.add(head + ELLIPSIS);
                return lines;
            }
            lines.add(rest.substring(0, fit));
            pos += fit;
        }
        return lines;
    }

    /** Offer card: dark rounded card + rarity stripe + weapon thumb + 4 rows. */
    private void drawOfferCard(TerminalGfx gg, int x, int y, int availW,
                               long nowMs, NegotiationModel.OfferEntry oe) {
        NegotiationModel.Offer offer = oe.offer();
        boolean finalRound = offer.finalRound();
        // CS2 reference: the pending (active) quote is a white card with a
        // blue hairline border; settled history cards stay dark.
        boolean active = finalRound || oe.status() == NegotiationModel.OFFER_PENDING;
        int cardBg = active ? TerminalPalette.OFFER_WHITE_CARD : TerminalPalette.OFFER_CARD;
        int cardBorder = active ? TerminalPalette.OFFER_ACTIVE_BORDER
                : TerminalPalette.OFFER_CARD_BORDER;
        int textColor = active ? TerminalPalette.TEXT_WHITE_CARD : TerminalPalette.CARD_NAME;
        int dimColor = active ? TerminalPalette.TEXT_WHITE_CARD_DIM : TerminalPalette.META_TEXT;

        drawRounded(gg, x, y, CARD_W, CARD_H, cardBg, cardBorder);

        // thumb: gradient backdrop + item; starts right of the rarity stripe
        gg.fillGradient(x + 4, y + 1, x + 4 + CARD_THUMB_W, y + CARD_H - 1,
                TerminalPalette.THUMB_TOP, TerminalPalette.THUMB_BOTTOM);
        // rarity stripe (3px, left) — tier colour of the actual offered item
        int rarity = rarityColor(offer);
        gg.fill(x + 1, y + 1, x + 4, y + CARD_H - 1, rarity);
        net.minecraft.world.entity.player.Player p = net.minecraft.client.Minecraft.getInstance().player;
        // renderItem2D pins the visual centre on (pX,pY), so pass the thumb
        // centre directly to keep the icon inside the thumb slot. Icons are
        // square, so the scale must fit the thumb cell's SHORTER side
        // (30x26 -> 26px), not its width: the old width-derived 28px icon
        // overhung the 26px-tall cell and painted over the card's 1px border
        // ring top and bottom (full-bleed sprites like alexscaves:dreadbow,
        // 2026-11-25 report on terminal 2D item size).
        float thumbScale = Math.min(CARD_THUMB_W - 2, CARD_H - 2) / 16F;
        gg.renderItem2D(p, TerminalOfferItems.itemFor(offer),
                x + 4 + CARD_THUMB_W / 2F,
                y + 1 + (CARD_H - 2) / 2F,
                thumbScale);

        // 4 info rows, flip-in staggered 90ms (slide + alpha approximation)
        int ix = x + 39;
        int iy = y + 3;
        String head = finalRound
                ? TerminalText.get(gg, "csgobox.terminal.offer.final")
                : gg.text("csgobox.terminal.offer.head", offer.round());
        if (oe.status() == NegotiationModel.OFFER_REJECTED) {
            head += TerminalText.get(gg, "csgobox.terminal.card.rejected");
        } else if (oe.status() == NegotiationModel.OFFER_ACCEPTED) {
            head += TerminalText.get(gg, "csgobox.terminal.card.accepted");
        }
        String name = TerminalOfferItems.nameFor(offer);
        // Wear is rolled per offer (same uniform 0..1 as box opening), so the
        // card shows the ACTUAL tier of this offer's wear value.
        String wear = TerminalText.get(gg,
                WearBands.tierNameKey(WearBands.tierIndex(offer.wearVal())));
        String price = finalRound
                ? gg.text("csgobox.terminal.offer.price.green", offerPrice(offer))
                : gg.text("csgobox.terminal.offer.price", offerPrice(offer));
        Font font = Minecraft.getInstance().font;
        float headAlpha = TerminalAnims.flipAlpha(nowMs, oe.atMs(), 0);
        if (headAlpha > 0F) {
            float headDy = TerminalAnims.flipSlideY(nowMs, oe.atMs(), 0);
            int headColor = active ? dimColor : TerminalPalette.OFFER_HEAD;
            int alphaColor = (headColor & 0x00FFFFFF)
                    | (Math.round(255 * Math.min(1F, headAlpha)) << 24);
            gg.drawStringClamped(font, head, ix, iy + headDy,
                    0, 0, 0.43F, CARD_TEXT_W, alphaColor);
        }
        row(gg, font, name, ix, iy + ROW_H, nowMs, oe.atMs(), 1, 0.47F, CARD_TEXT_W, textColor);
        row(gg, font, wear, ix, iy + 2 * ROW_H, nowMs, oe.atMs(), 2, 0.47F, CARD_TEXT_W, dimColor);
        row(gg, font, price, ix, iy + 3 * ROW_H, nowMs, oe.atMs(), 3, 0.47F, CARD_TEXT_W,
                finalRound ? TerminalPalette.GREEN : TerminalPalette.OFFER_PRICE);
    }

    private void row(TerminalGfx gg, Font font, String text, int x, int y,
                     long nowMs, long startMs, int row, float scale, int maxW, int color) {
        if (TerminalAnims.flipAlpha(nowMs, startMs, row) <= 0F) {
            return;
        }
        float dy = TerminalAnims.flipSlideY(nowMs, startMs, row);
        gg.drawStringClamped(font, text, x, y + dy, 0, 0, scale, maxW, color);
    }

    private String offerPrice(NegotiationModel.Offer offer) {
        return String.valueOf(TerminalOfferItems.priceFor(offer));
    }

    /** System bubble: centred dim text wrapped to at most two rows
     *  (failed => red). Line widths include the 0.16px letter-spacing. */
    private void drawSystem(TerminalGfx gg, int x, int y, int availW,
                            NegotiationModel.SystemEntry se) {
        Font font = Minecraft.getInstance().font;
        int color = se.failed() ? TerminalPalette.SYS_FAILED : TerminalPalette.SYS_MUTED;
        List<String> lines = wrapped(font, sysText(se, gg), sysWrapBudget(availW), SYS_MAX_LINES);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int textW = Math.round(font.width(line) * 0.43F) + Math.round(0.16F * (line.length() - 1));
            gg.drawSpacedText(font, line,
                    x + (availW - textW) / 2F, y + 1 + i * LINE_H, 0.16F, 0.43F, color);
        }
    }

    /** Server-supplied args win; otherwise the local player name fills the single %s. */
    private String sysText(NegotiationModel.SystemEntry se, TerminalGfx gg) {
        String[] args = se.args();
        if (args != null) {
            return gg.text(se.textKey(), (Object[]) args);
        }
        net.minecraft.world.entity.player.Player p = Minecraft.getInstance().player;
        return gg.text(se.textKey(),
                p == null ? "?" : p.getName().getString());
    }

    /** Rounded rectangle, fixed 2px corner radius (a scaled 16x16 membrane
     *  read as a big arc on wide cards); corners from the circle texture. */
    public static void drawRounded(TerminalGfx gg, int x, int y, int w, int h,
                                   int fill, int border) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.max(1, Math.min(2, Math.min(w, h) / 2));
        int d = 2 * r;
        // border ring (1px larger)
        int bd = d + 2;
        gg.blitTextured(TEX_CIRCLE, x - 1, y - 1, bd, bd,
                0, 0, 32, 32, 32, 32, border);
        gg.blitTextured(TEX_CIRCLE, x + w + 1 - bd, y - 1, bd, bd,
                0, 0, 32, 32, 32, 32, border);
        gg.blitTextured(TEX_CIRCLE, x - 1, y + h + 1 - bd, bd, bd,
                0, 0, 32, 32, 32, 32, border);
        gg.blitTextured(TEX_CIRCLE, x + w + 1 - bd, y + h + 1 - bd, bd, bd,
                0, 0, 32, 32, 32, 32, border);
        gg.fill(x + r - 1, y - 1, x + w - r + 1, y + 1, border);
        gg.fill(x + r - 1, y + h - 1, x + w - r + 1, y + h + 1, border);
        gg.fill(x - 1, y + r - 1, x + 1, y + h - r + 1, border);
        gg.fill(x + w - 1, y + r - 1, x + w + 1, y + h - r + 1, border);
        // fill
        gg.blitTextured(TEX_CIRCLE, x, y, d, d,
                0, 0, 32, 32, 32, 32, fill);
        gg.blitTextured(TEX_CIRCLE, x + w - d, y, d, d,
                0, 0, 32, 32, 32, 32, fill);
        gg.blitTextured(TEX_CIRCLE, x, y + h - d, d, d,
                0, 0, 32, 32, 32, 32, fill);
        gg.blitTextured(TEX_CIRCLE, x + w - d, y + h - d, d, d,
                0, 0, 32, 32, 32, 32, fill);
        gg.fill(x + r, y, x + w - r, y + h, fill);
        gg.fill(x, y + r, x + w, y + h - r, fill);
    }

    /** Pill: rectangle body + two semicircle ends from the circle texture —
     *  no corner stair-stepping at large sizes. Border drawn 1px larger. */
    public static void drawPill(TerminalGfx gg, int x, int y, int w, int h,
                                int fill, int border) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.max(1, h / 2);
        int d = 2 * r;
        // Border caps d+2, concentric with fill caps so the 1px ring is
        // uniform; odd heights get a flat bottom strip instead of a bulge.
        int bd = d + 2;
        gg.blitTextured(TEX_CIRCLE, x - 1, y - 1, bd, bd,
                0, 0, 32, 32, 32, 32, border);
        gg.blitTextured(TEX_CIRCLE, x + w + 1 - bd, y - 1, bd, bd,
                0, 0, 32, 32, 32, 32, border);
        gg.fill(x + r, y - 1, x + w - r, y + h + 1, border);
        // fill (radius r)
        gg.blitTextured(TEX_CIRCLE, x, y, d, d,
                0, 0, 32, 32, 32, 32, fill);
        gg.blitTextured(TEX_CIRCLE, x + w - d, y, d, d,
                0, 0, 32, 32, 32, 32, fill);
        gg.fill(x + r, y, x + w - r, y + h, fill);
    }

    /** Typing dot with alpha via the tint channel (dot.png is #9aa4ad). */
    private void blitDotAlpha(TerminalGfx gg, int x, int y, float alpha) {
        int a = (int) (255 * Math.max(0F, Math.min(1F, alpha)));
        int tint = (a << 24) | 0x9AA4AD;
        gg.blitTextured(TEX_DOT, x, y, 2, 2,
                0, 0, 6, 6, 6, 6, tint);
    }

    /** Dot grid: one UV-windowed blit per chunk (one blit for the whole chat
     *  panel) instead of one blit per 8px cell; the 24px dot phase stays locked
     *  to global GUI coordinates. */
    public static void drawDotGrid(TerminalGfx gg, int x0, int y0, int w, int h) {
        for (DotGridTiling.Window win : DotGridTiling.windows(x0, y0, w, h)) {
            gg.blitTextured(TEX_DOT_TILE, win.x(), win.y(), win.w(), win.h(),
                    win.u0(), win.v0(), win.uw(), win.vh(),
                    DotGridTiling.TEXTURE_SIZE, DotGridTiling.TEXTURE_SIZE, 0xFFFFFFFF);
        }
    }

    /** Rarity stripe colour for the offer's actual item (tier by grade). */
    public static int rarityColor(NegotiationModel.Offer offer) {
        return TerminalPalette.rarityColorForGrade(TerminalOfferItems.gradeFor(offer));
    }
}
