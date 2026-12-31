package com.reclizer.csgobox.v26_2.gui;

import com.reclizer.csgobox.utils.Easing;
import com.reclizer.csgobox.utils.ItemDrag3D;
import com.reclizer.csgobox.utils.GuiRegion;
import com.reclizer.csgobox.utils.OverlayColor;
import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.QuoteCaps;
import com.reclizer.csgobox.terminal.TerminalBootFooter;
import com.reclizer.csgobox.v26_2.CsgoBox;
import com.reclizer.csgobox.v26_2.box.BoxDefinition;
import com.reclizer.csgobox.mcshared26.box.GradeGroup;
import com.reclizer.csgobox.v26_2.item.ItemCsgoBox;
import com.reclizer.csgobox.v26_2.sounds.ModSounds;
import com.reclizer.csgobox.v26_2.utils.AnimRenderOps;
import com.reclizer.csgobox.v26_2.utils.ButtonPalette;
import com.reclizer.csgobox.v26_2.utils.GuiItemMove;
import com.reclizer.csgobox.v26_2.utils.IconListTools;
import com.reclizer.csgobox.mcshared26.utils.RenderFontTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import com.reclizer.csgobox.mcshared26.gui.UiBackdrop;

/**
 * Terminal boot screen — the pre-open step before the full terminal UI.
 * A pixel-for-pixel replica of the crate's pre-open screen (CsboxScreen):
 * big title, box name, item grade grid with names, gold slot, key counter,
 * page scroll and bottom action pills — with the 3D crate swapped for the
 * terminal model. Opening hands off to {@link TerminalScreen}.
 *
 * era: decoupled
 */
public class TerminalBootScreen extends Screen {

    private final ItemStack terminalStack;
    private final boolean boxEmpty;
    private final Component boxName;
    private final List<ItemStack> itemsList = new ArrayList<>();
    private final List<Integer> gradeList = new ArrayList<>();
    private int page;
    private final TerminalBootFooter capPicker = new TerminalBootFooter();
    private int enterTicks = 0;

    private final ItemDrag3D itemDrag = new ItemDrag3D(-0.35F, 0.5F);

    private static final int ITEMS_PER_PAGE = 20;
    private static final int ENTER_TICKS = 6;
    private static final int OPEN_FADE_TICKS = 10;

    /** Fade-to-black transition started (open button pressed). */
    private boolean opening;
    private int openingTicks;

    public TerminalBootScreen(ItemStack terminalStack) {
        super(Component.translatable("gui.csgobox.terminal.title"));
        this.terminalStack = terminalStack;
        BoxDefinition def = ItemCsgoBox.getDefinition(terminalStack).orElse(null);
        if (def != null) {
            this.boxName = def.name();
            List<ItemStack> items = new ArrayList<>();
            List<Integer> grades = new ArrayList<>();
            List<GradeGroup> tiers = def.grades();
            for (int i = 0; i < tiers.size(); i++) {
                int lvl = BoxGrades.levelAt(tiers.size(), i);
                for (ItemStack stack : tiers.get(i).items()) {
                    items.add(stack);
                    grades.add(lvl);
                }
            }
            // stable sort by grade ascending — same ordering the crate screen
            // derives from its server sync (grade 1 first, gold last).
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                order.add(i);
            }
            order.sort((a, b) -> Integer.compare(grades.get(a), grades.get(b)));
            for (int idx : order) {
                itemsList.add(items.get(idx));
                gradeList.add(grades.get(idx));
            }
            this.boxEmpty = itemsList.isEmpty();
        } else {
            this.boxName = terminalStack.getHoverName();
            this.boxEmpty = true;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- geometry (same preview band & buttons as CsboxScreen) ----
    private int previewTextureSize() {
        int containerTop = this.height * 12 / 100;
        int containerBottom = this.height * 53 / 100;
        int containerHeight = containerBottom - containerTop;
        return Math.max(128, Math.min(this.width * 24 / 100, containerHeight * 82 / 100));
    }

    private int previewPixelX() {
        return (this.width - previewTextureSize()) / 2;
    }

    private int previewPixelY() {
        int containerTop = this.height * 12 / 100;
        int containerBottom = this.height * 53 / 100;
        return (containerTop + containerBottom - previewTextureSize()) / 2;
    }

    private int actionButtonWidth() {
        return Math.max(72, this.width * 8 / 100);
    }

    private int openButtonX() {
        return Math.max(8, this.width - actionButtonWidth() * 2 - 20);
    }

    private int closeButtonX() {
        return openButtonX() + actionButtonWidth() + 8;
    }

    private int buttonY() {
        return this.height * 94 / 100;
    }

    private int buttonHeight() {
        return Math.max(18, this.height * 5 / 100);
    }

    // ---- pagination (mirrors CsboxScreen) ----
    private int renderableCount() {
        int count = 0;
        for (int i = 0; i < itemsList.size(); i++) {
            if (gradeList.get(i) > 4) {
                break;
            }
            count++;
        }
        // Mirror CsboxScreen: the gold slot needs a grid cell of its own, or a
        // exactly-full last page paints the slot over the last item.
        if (!gradeList.isEmpty() && gradeList.get(gradeList.size() - 1) > 4) {
            count++;
        }
        return count;
    }

    private int pageCount() {
        int n = renderableCount();
        return Math.max(1, (n + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.opening) {
            this.openingTicks++;
            if (this.openingTicks >= OPEN_FADE_TICKS) {
                this.opening = false;
                Minecraft.getInstance().setScreenAndShow(new TerminalScreen(this.terminalStack, capPicker.cap()));
            }
        }
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        if (this.enterTicks < ENTER_TICKS) {
            this.enterTicks++;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gg, int mouseX, int mouseY, float partialTicks) {
        super.extractRenderState(gg, mouseX, mouseY, partialTicks);
        this.itemDrag.tick();
        renderBg(gg, partialTicks, mouseX, mouseY);
        renderLabels(gg, mouseX, mouseY);
        renderFadeOverlay(gg);
    }

    /** Black overlay covering the whole screen while opening fades out. */
    private void renderFadeOverlay(GuiGraphicsExtractor gg) {
        if (!this.opening) {
            return;
        }
        float p = Easing.smoothstep(0F, 1F, Math.min(1F, this.openingTicks / (float) OPEN_FADE_TICKS));
        int alpha = Math.round(255F * p);
        if (alpha <= 0) {
            return;
        }
        AnimRenderOps.fill(gg, 0, 0, this.width, this.height, com.reclizer.csgobox.utils.ColorTools.withAlpha(0xFF000000, alpha));
    }

    protected void renderBg(GuiGraphicsExtractor gg, float partialTicks, int gx, int gy) {
        if (this.minecraft != null && this.minecraft.level != null) {
            int fill = UiBackdrop.fill();
            AnimRenderOps.fillGradient(gg, 0, 0, this.width, this.height, fill, fill);
        }
        GuiRegion.Region listArea = GuiRegion.list(this.width, this.height);
                // List divider drawn in two segments around the centred CS2 caption
        // ("open and receive one of the following"); renderLabels draws the
        // text itself. Falls back to no gap when the caption overflows.
        int lineY = listArea.y();
        float capW = this.font.width(Component.translatable(
                "gui.csgobox.csgo_box.label_items").getVisualOrderText()) * 0.8F;
        float capX = (this.width - capW) / 2.0F;
        int leftEnd = Math.max(listArea.x(), (int) (capX - 10));
        int rightStart = Math.min(listArea.right(), (int) (capX + capW + 10));
        if (leftEnd > listArea.x()) {
            AnimRenderOps.fill(gg, listArea.x(), lineY, leftEnd, lineY + 1, OverlayColor.divider());
        }
        if (rightStart < listArea.right()) {
            AnimRenderOps.fill(gg, rightStart, lineY, listArea.right(), lineY + 1, OverlayColor.divider());
        }
        GuiRegion.Region footer = GuiRegion.fullWidthRow(this.width, this.height, 92, 1);
        AnimRenderOps.fill(gg, footer.x(), footer.y(), footer.right(), footer.bottom(),
                OverlayColor.divider());

        Player player = this.minecraft != null ? this.minecraft.player : null;
        // Skip the 3D model when the terminal has no configured loot — the
        // warning banner (renderLabels) occupies that band instead.
        if (!boxEmpty && player != null) {
            float scale = previewTextureSize() / 16F;
            GuiItemMove.renderItemInInventoryFollowsMouse(gg, previewPixelX(), previewPixelY(),
                    this.itemDrag.rotation(), this.terminalStack, player, scale);
        }

        renderGrid(gg, player);

        drawOpenButton(gg, gx, gy);
        drawCloseButton(gg, gx, gy);
        renderBootFooter(gg, gx, gy);
    }

    private void renderGrid(GuiGraphicsExtractor gg, Player player) {
        if (player == null) {
            return;
        }
        GuiRegion.Region listArea = GuiRegion.list(this.width, this.height);
        float enterE = Easing.easeOutCubic(Math.min(1F, this.enterTicks / (float) ENTER_TICKS));
        int gridOffsetY = Math.round(8F * (1F - enterE));
        int gridAlpha = (int) (255F * enterE);
        int x = 0;
        int y = 0;
        int startIdx = this.page * ITEMS_PER_PAGE;
        for (int i = startIdx; i < Math.min(itemsList.size(), startIdx + ITEMS_PER_PAGE); i++) {
            int py = 55;
            int px = i - startIdx;
            if (px > 9) {
                py = 73;
                px -= 10;
            }
            ItemStack stack = itemsList.get(i);
            int grade = gradeList.get(i);
            x = px;
            y = py;
            if (grade > 4) {
                break;
            }
            IconListTools.renderItemFrame(player, gg, stack,
                    listArea.x() + px * GuiRegion.pctW(this.width, 9),
                    GuiRegion.pctH(this.height, py) + gridOffsetY,
                    this.width, this.height, grade, gridAlpha);
        }
        if (!gradeList.isEmpty() && gradeList.get(gradeList.size() - 1) > 4
                && this.page == pageCount() - 1) {
            IconListTools.renderItemFrame(player, gg, ItemStack.EMPTY,
                    listArea.x() + x * GuiRegion.pctW(this.width, 9),
                    GuiRegion.pctH(this.height, y) + gridOffsetY,
                    this.width, this.height, 5, gridAlpha);
        }
    }

    protected void renderLabels(GuiGraphicsExtractor gg, int mouseX, int mouseY) {
        Style style = Style.EMPTY.withBold(true);
        boolean showNames = true;

        int x = 0;
        int y = 0;
        int startIdx = this.page * ITEMS_PER_PAGE;
        for (int i = startIdx; i < Math.min(itemsList.size(), startIdx + ITEMS_PER_PAGE); i++) {
            int py = 67;
            int px = i - startIdx;
            if (px > 9) {
                py = 85;
                px -= 10;
            }
            ItemStack stack = itemsList.get(i);
            int grade = gradeList.get(i);
            x = px;
            y = py;
            if (grade > 4) {
                break;
            }
            if (showNames) {
                Component component = stack.getItem().getName(stack);
                int slotVisualWidth = Math.round(this.width * 9F / 100F);
                RenderFontTool.drawStringClamped(gg, this.font, component,
                        this.width * 4F / 100 + px * this.width * 9F / 100,
                        this.height * py / 100F, 0, 0, 0.6F,
                        slotVisualWidth, 0xFFD3D3D3);
            }
        }
        if (showNames && !gradeList.isEmpty() && gradeList.get(gradeList.size() - 1) > 4
                && this.page == pageCount() - 1) {
            // CS2 centres the special-item caption on its slot cell; the old
            // left-edge alignment showed once the caption outgrew the cell.
            Component goldText = Component.translatable("gui.csgobox.csgo_box.label_gold");
            renderText(gg, goldText.getVisualOrderText(),
                    this.width * 4 / 100F + x * this.width * 9 / 100F
                            + (this.width * 9F / 100F - this.font.width(goldText) * 0.6F) / 2F,
                    this.height * y / 100F, 0.6F);
        }
        if (pageCount() > 1) {
            // The page counter rides the list header line ("items" caption),
            // flush right with the list divider. The old spot sat inside the
            // last grid column a hair above the frames, so it read as a stray
            // label crossing the divider and clipping the frame top.
            String pageText = (this.page + 1) + "/" + pageCount();
            float pageScale = 0.6F;
            renderText(gg, Component.literal(pageText).getVisualOrderText(),
                    GuiRegion.list(this.width, this.height).right() - this.font.width(pageText) * pageScale,
                    this.height * 50.3F / 100F, pageScale);
        }

        // terminal display name with its box-definition colour, centred title
        int boxNameMaxWidth = Math.round(this.width * 54F / 100F);
        float boxNameScale = 0.8F;
        float boxNameX = centeredTextX(boxName.getString(), boxNameScale, boxNameMaxWidth);
        int titleColor = 0xFFD3D3D3;
        TextColor tc = boxName.getStyle().getColor();
        if (tc != null) {
            titleColor = 0xFF000000 | (tc.getValue() & 0xFFFFFF);
        }
        RenderFontTool.drawStringClamped(gg, this.font, boxName,
                boxNameX, this.height * 13F / 100F, 0, 0, boxNameScale,
                boxNameMaxWidth, titleColor);

        renderText(gg, Component.translatable("gui.csgobox.csgo_box.label_items").withStyle(style).getVisualOrderText(),
                (this.width - this.font.width(Component.translatable(
                        "gui.csgobox.csgo_box.label_items").getVisualOrderText()) * 0.8F) / 2.0F,
                this.height * 50.3F / 100F, 0.8F);

        // Short-window guard: the gap to the box name is proportional
        // (7.1%H) but the 2F title font is not - shrink the scale on low
        // logical heights so the name stays clear (full 2F on taller pages).
        float titleScale = Math.min(2F, (this.height * 7.1F / 100F - 3F) / this.font.lineHeight);
        renderText(gg, Component.translatable("gui.csgobox.terminal.boot_title").withStyle(style).getVisualOrderText(),
                middleOf(I18n.get("gui.csgobox.terminal.boot_title"), titleScale),
                this.height * 5.9F / 100F, titleScale);

        if (boxEmpty) {
            Component warnText = Component.translatable("gui.csgobox.csgo_box.label_not_configured");
            FormattedCharSequence warnSeq = warnText.getVisualOrderText();
            float warnWidth = this.font.width(warnSeq) * 1.2F;
            int bgX0 = Math.max(8, (int) ((this.width - warnWidth) / 2.0F) - 8);
            int bgX1 = Math.min(this.width - 8, (int) ((this.width + warnWidth) / 2.0F) + 8);
            int bgY0 = this.height * 32 / 100 - 6;
            int bgY1 = bgY0 + (int) (this.font.lineHeight * 1.2F) + 10;
            AnimRenderOps.fill(gg, bgX0, bgY0, bgX1, bgY1, OverlayColor.panel());
            RenderFontTool.drawString(gg, this.font, warnSeq,
                    (this.width - warnWidth) / 2.0F, bgY0 + 5, 0, 0, 1.2F, 0xFFFF4444);
        }

        renderCenteredText(gg, Component.translatable("gui.csgobox.terminal.open").withStyle(style).getVisualOrderText(),
                openButtonX(), buttonY(), actionButtonWidth(), buttonHeight(), 0.8F,
                buttonTextColor(mouseX, mouseY, openButtonX(), buttonY(),
                        actionButtonWidth(), buttonHeight(), ButtonPalette.OPEN));
        renderCenteredText(gg, Component.translatable("gui.csgobox.terminal.cancel").withStyle(style).getVisualOrderText(),
                closeButtonX(), buttonY(), actionButtonWidth(), buttonHeight(), 0.8F,
                buttonTextColor(mouseX, mouseY, closeButtonX(), buttonY(),
                        actionButtonWidth(), buttonHeight(), ButtonPalette.CLOSE));
    }

    /** Pre-open quote cap selector, inspect affordance and cap hint (CS2 boot row). */
    private void renderBootFooter(GuiGraphicsExtractor gg, int mouseX, int mouseY) {
        TerminalBootFooter.Layout f = TerminalBootFooter.layout(this.width, this.height);
        int[] options = TerminalBootFooter.capOptions();
        boolean capHover = mouseX >= f.capX() && mouseX <= f.capX() + f.capW()
                && mouseY >= f.capY() && mouseY <= f.capY() + f.capH();
        drawBootControl(gg, f.capX(), f.capY(), f.capW(), f.capH(), capHover);
        String capLabel = I18n.get("gui.csgobox.terminal.boot.cap", capText(capPicker.cap()))
                + (capPicker.isCapOpen() ? " \u25B4" : " \u25BE");
        RenderFontTool.drawStringClamped(gg, this.font, capLabel,
                f.capX() + 3, f.capY() + (f.capH() - this.font.lineHeight * 0.6F) / 2F,
                0, 0, 0.6F, f.capW() - 6, 0xFFE6EAEE);

        if (capPicker.isCapOpen()) {
            int menuH = options.length * f.menuRowH();
            AnimRenderOps.fill(gg, f.menuX(), f.menuY(), f.menuX() + f.menuW(), f.menuY() + menuH,
                    0xFF1B2026);
            AnimRenderOps.fill(gg, f.menuX(), f.menuY(), f.menuX() + f.menuW(), f.menuY() + 1,
                    0xFF6C7680);
            AnimRenderOps.fill(gg, f.menuX(), f.menuY() + menuH - 1, f.menuX() + f.menuW(),
                    f.menuY() + menuH, 0xFF6C7680);
            AnimRenderOps.fill(gg, f.menuX(), f.menuY(), f.menuX() + 1, f.menuY() + menuH,
                    0xFF6C7680);
            AnimRenderOps.fill(gg, f.menuX() + f.menuW() - 1, f.menuY(), f.menuX() + f.menuW(),
                    f.menuY() + menuH, 0xFF6C7680);
            for (int i = 0; i < options.length; i++) {
                int rowY = f.menuY() + i * f.menuRowH();
                boolean hover = mouseX >= f.menuX() && mouseX <= f.menuX() + f.menuW()
                        && mouseY >= rowY && mouseY < rowY + f.menuRowH();
                if (hover) {
                    AnimRenderOps.fill(gg, f.menuX() + 1, rowY, f.menuX() + f.menuW() - 1,
                            rowY + f.menuRowH(), 0xFF34404A);
                }
                RenderFontTool.drawStringClamped(gg, this.font, capText(options[i]),
                        f.menuX() + 3, rowY + 1, 0, 0, 0.6F, f.menuW() - 6,
                        options[i] == capPicker.cap() ? 0xFF7FE3A0 : 0xFFD3D3D3);
            }
        }

        boolean insHover = mouseX >= f.inspectX() && mouseX <= f.inspectX() + f.inspectW()
                && mouseY >= f.inspectY() && mouseY <= f.inspectY() + f.inspectH();
        drawBootControl(gg, f.inspectX(), f.inspectY(), f.inspectW(), f.inspectH(), insHover);
        RenderFontTool.drawStringClamped(gg, this.font,
                I18n.get("gui.csgobox.terminal.boot.inspect"),
                f.inspectX() + 3, f.inspectY() + (f.inspectH() - this.font.lineHeight * 0.6F) / 2F,
                0, 0, 0.6F, f.inspectW() - 6, insHover ? 0xFFFFFFFF : 0xFFD3D3D3);

        if (f.descMaxW() > 24) {
            RenderFontTool.drawStringClamped(gg, this.font,
                    I18n.get("gui.csgobox.terminal.boot.cap_tip"),
                    f.descX(), f.descY(), 0, 0, 0.6F, f.descMaxW(), 0xFFAEB8C0);
        }
    }

    private void drawBootControl(GuiGraphicsExtractor gg, int x, int y, int w, int h, boolean hover) {
        AnimRenderOps.fill(gg, x, y, x + w, y + h, hover ? 0xFF3A4148 : 0xFF262C33);
        int border = hover ? 0xFF8B96A0 : 0xFF6C7680;
        AnimRenderOps.fill(gg, x, y, x + w, y + 1, border);
        AnimRenderOps.fill(gg, x, y + h - 1, x + w, y + h, border);
        AnimRenderOps.fill(gg, x, y, x + 1, y + h, border);
        AnimRenderOps.fill(gg, x + w - 1, y, x + w, y + h, border);
    }

    private static String capText(int cap) {
        return cap == QuoteCaps.UNLIMITED
                ? I18n.get("csgobox.terminal.cap.unlimited") : String.valueOf(cap);
    }

    private int firstInspectableItem() {
        for (int i = 0; i < itemsList.size(); i++) {
            if (i < gradeList.size() && gradeList.get(i) <= 4 && !itemsList.get(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    private void openInspectItem(int idx) {
        if (idx < 0 || idx >= itemsList.size() || this.minecraft == null) {
            return;
        }
        ItemStack stack = itemsList.get(idx);
        if (stack.isEmpty()) {
            return;
        }
        int grade = idx < gradeList.size() ? gradeList.get(idx) : 1;
        Minecraft.getInstance().setScreenAndShow(new CsLookItemScreen(stack, grade, this));
    }

    private void drawOpenButton(GuiGraphicsExtractor gg, int mouseX, int mouseY) {
        boolean hover = ButtonPalette.isInside(mouseX, mouseY, openButtonX(), buttonY(),
                actionButtonWidth(), buttonHeight());
        ButtonPalette.drawButton(gg, ButtonPalette.OPEN, openButtonX(), buttonY(),
                actionButtonWidth(), buttonHeight(), hover);
    }

    private void drawCloseButton(GuiGraphicsExtractor gg, int mouseX, int mouseY) {
        boolean hover = ButtonPalette.isInside(mouseX, mouseY, closeButtonX(), buttonY(),
                actionButtonWidth(), buttonHeight());
        ButtonPalette.drawButton(gg, ButtonPalette.CLOSE, closeButtonX(), buttonY(),
                actionButtonWidth(), buttonHeight(), hover);
    }

    private int buttonTextColor(int mouseX, int mouseY, int x, int y, int w, int h, ButtonPalette.Style style) {
        boolean hover = ButtonPalette.isInside(mouseX, mouseY, x, y, w, h);
        return hover ? style.textColorHover() : style.textColor();
    }

    private float middleOf(String text, float scale) {
        return (this.width - font.width(text) * scale) * 0.5F;
    }

    private float centeredTextX(String text, float scale, int maxWidth) {
        float renderedWidth = Math.min(this.font.width(text) * scale, maxWidth);
        return (this.width - renderedWidth) / 2.0F;
    }

    private void renderText(GuiGraphicsExtractor gg, FormattedCharSequence text, float px, float py, float scale) {
        RenderFontTool.drawString(gg, this.font, text, px, py, 0, 0, scale, 0xFFD3D3D3);
    }

    private void renderCenteredText(GuiGraphicsExtractor gg, FormattedCharSequence text,
                                    int x, int y, int w, int h, float scale, int color) {
        float textW = this.font.width(text) * scale;
        float textX = x + (w - textW) / 2.0F;
        float textY = y + (h - this.font.lineHeight * scale) / 2.0F + 1;
        RenderFontTool.drawString(gg, this.font, text, textX, textY, 0, 0, scale, color);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double pDragX, double pDragY) {
        double pMouseX = event.x();
        double pMouseY = event.y();
        int size = previewTextureSize();
        int x = previewPixelX();
        int y = previewPixelY();
        boolean isInRange = (pMouseX >= x && pMouseX <= x + size)
                && (pMouseY >= y && pMouseY <= y + size);
        if (event.button() == 0 && isInRange) {
            this.itemDrag.accumulate(pDragX, pDragY);
        }
        return super.mouseDragged(event, pDragX, pDragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.itemDrag.release();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0 && pageCount() > 1) {
            int target = this.page + (scrollY > 0 ? -1 : 1);
            if (target >= 0 && target < pageCount()) {
                this.page = target;
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            if (handleBootFooterClick((int) event.x(), (int) event.y())) {
                return true;
            }
            if (!this.opening && ButtonPalette.isInside(event.x(), event.y(), openButtonX(), buttonY(),
                    actionButtonWidth(), buttonHeight())) {
                playOpenButtonSound();
                this.opening = true;
                this.openingTicks = 0;
                return true;
            }
            if (ButtonPalette.isInside(event.x(), event.y(), closeButtonX(), buttonY(),
                    actionButtonWidth(), buttonHeight())) {
                onClose();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    /** Cap dropdown, inspect button and item-grid click; returns true when consumed. */
    private boolean handleBootFooterClick(int mx, int my) {
        TerminalBootFooter.Layout f = TerminalBootFooter.layout(this.width, this.height);
        if (capPicker.mouseDown(mx, my, f)) {
            return true;
        }
        if (mx >= f.inspectX() && mx <= f.inspectX() + f.inspectW()
                && my >= f.inspectY() && my <= f.inspectY() + f.inspectH()) {
            int idx = TerminalBootFooter.gridItemAt(mx, my, this.width, this.height,
                    this.page, itemsList.size());
            if (idx < 0 || idx >= itemsList.size() || gradeList.get(idx) > 4) {
                idx = firstInspectableItem();
            }
            openInspectItem(idx);
            return true;
        }
        int idx = TerminalBootFooter.gridItemAt(mx, my, this.width, this.height,
                this.page, itemsList.size());
        if (idx >= 0 && idx < itemsList.size() && gradeList.get(idx) <= 4) {
            openInspectItem(idx);
            return true;
        }
        return false;
    }

    /** "开启" button feedback — respects the open sound volume knob. */
    private void playOpenButtonSound() {
        if (this.minecraft != null && this.minecraft.player != null) {
            float vol = 1.0F;
            if (vol > 0) {
                this.minecraft.player.playSound(ModSounds.TERMINAL_BUTTON_OPEN.get(), vol * 10F, 1F);
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.closeContainer();
        }
        super.onClose();
    }
}
