package com.reclizer.csgobox.forge_1_18_2.gui;

import com.reclizer.csgobox.forge_1_18_2.menu.WeaponCrateMenu;
import com.reclizer.csgobox.forge_1_18_2.packet.Networking;
import com.reclizer.csgobox.forge_1_18_2.packet.PacketStorageState;
import com.reclizer.csgobox.forge_1_18_2.packet.PacketStorageView;
import com.reclizer.csgobox.forge_1_18_2.utils.AnimRenderOps;
import com.reclizer.csgobox.forge_1_18_2.utils.RenderFontTool;
import com.reclizer.csgobox.storage.StorageCountFormat;
import com.reclizer.csgobox.storage.StorageRules;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Large-chest style page for the inventory storage component: 6x9 grid,
 * search box, page arrows and wheel paging, abbreviated counts with
 * auto-shrink. Mirror of {@code forge_1_20_1.gui.WeaponCrateScreen} on the
 * 1.18.2 {@link PoseStack}-based screen API (EditBox uses {@code setFocus},
 * scroll is a single-delta method, and the stored-count tooltip line is
 * appended when rendering the hovered grid cell's tooltip).
 */
public class WeaponCrateScreen extends AbstractContainerScreen<WeaponCrateMenu> {

    private static final ResourceLocation CONTAINER_BACKGROUND =
            new ResourceLocation("minecraft", "textures/gui/container/generic_54.png");
    private static final int TEXTURE_WIDTH = 256;
    private static final int TEXTURE_HEIGHT = 256;
    private static final int LABEL_COLOR = 0xFF404040;

    private static final int TITLE_MAX_W = 54;
    private static final int SEARCH_X = 66;
    private static final int SEARCH_Y = 2;
    private static final int SEARCH_W = 106;
    private static final int SEARCH_H = 13;

    private static final int BAND_Y = 128;
    private static final int PREV_X = 84;
    private static final int NEXT_X = 114;
    private static final int PAGE_BTN_W = 12;
    private static final int PAGE_BTN_H = 12;
    private static final int PAGE_TEXT_CX = 105;
    private static final int CAP_RIGHT = 168;

    private EditBox searchBox;
    private String query = "";
    private int page = 0;
    private boolean suppressResponder;

    public WeaponCrateScreen(WeaponCrateMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 222;
        this.inventoryLabelY = this.imageHeight - 94;
    }

    @Override
    protected void init() {
        super.init();
        searchBox = new EditBox(this.font, leftPos + SEARCH_X, topPos + SEARCH_Y, SEARCH_W, SEARCH_H,
                new net.minecraft.network.chat.TranslatableComponent("gui.csgobox.weapon_crate.search"));
        searchBox.setMaxLength(64);
        searchBox.setBordered(true);
        searchBox.setTextColor(LABEL_COLOR);
        suppressResponder = true;
        searchBox.setValue(query);
        suppressResponder = false;
        searchBox.setResponder(text -> {
            if (suppressResponder || text.equals(query)) {
                return;
            }
            query = text;
            Networking.sendToServer(new PacketStorageView(query, 0));
        });
        addRenderableWidget(searchBox);
    }

    /** Called client-side by {@link PacketStorageState}. */
    public static void applyState(PacketStorageState packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.screen instanceof WeaponCrateScreen screen
                && screen.getMenu().containerId == packet.containerId()) {
            screen.onState(packet);
        }
    }

    private void onState(PacketStorageState packet) {
        menu.applyClientState(packet.query(), packet.page(), packet.pageCount(),
                packet.totalStored(), packet.stacks(), packet.counts());
        query = packet.query();
        page = packet.page();
        if (searchBox != null && !query.equals(searchBox.getValue())) {
            suppressResponder = true;
            searchBox.setValue(query);
            suppressResponder = false;
        }
    }

    @Override
    protected void renderBg(PoseStack pose, float partialTicks, int mouseX, int mouseY) {
        AnimRenderOps.blitTextured(pose, CONTAINER_BACKGROUND, leftPos, topPos,
                imageWidth, 125, 0, 0, 176, 125, TEXTURE_WIDTH, TEXTURE_HEIGHT, 0xFFFFFFFF);
        AnimRenderOps.blitTextured(pose, CONTAINER_BACKGROUND, leftPos, topPos + 125,
                imageWidth, 96, 0, 126, 176, 96, TEXTURE_WIDTH, TEXTURE_HEIGHT, 0xFFFFFFFF);
    }

    @Override
    protected void renderLabels(PoseStack pose, int mouseX, int mouseY) {
        RenderFontTool.drawStringClamped(pose, font, title.getString(), 8, 6, 0, 0, 1.0F, TITLE_MAX_W, LABEL_COLOR);
        RenderFontTool.drawString(pose, font, fcs(playerInventoryTitle.getString()),
                8, imageHeight - 94, 0, 0, 1.0F, LABEL_COLOR);
    }

    @Override
    public void render(PoseStack pose, int mouseX, int mouseY, float partialTicks) {
        super.render(pose, mouseX, mouseY, partialTicks);
        renderCountOverlay(pose);
        renderPageRow(pose, mouseX, mouseY);
        renderStoredTooltip(pose, mouseX, mouseY);
    }

    /** Abbreviated stored count on each occupied grid cell. */
    private void renderCountOverlay(PoseStack pose) {
        pose.pushPose();
        // Vanilla draws slot items at z 150 on top of the slot's own +100
        // (GuiGraphics.renderItem), and draws its stack counts at +300. A
        // lower overlay depth put the digits *inside* the 3D box model, which
        // occluded them down to a few stray pixels ("quantity display looks
        // broken", 2026-12-21).
        pose.translate(0.0F, 0.0F, 300.0F);
        for (int cell = 0; cell < WeaponCrateMenu.GRID_SIZE; cell++) {
            int count = menu.storedCount(cell);
            if (count <= 0) {
                continue;
            }
            String text = StorageCountFormat.format(count);
            int col = cell % WeaponCrateMenu.GRID_COLS;
            int row = cell / WeaponCrateMenu.GRID_COLS;
            int sx = leftPos + WeaponCrateMenu.GRID_X + col * WeaponCrateMenu.CELL_PITCH;
            int sy = topPos + WeaponCrateMenu.GRID_Y + row * WeaponCrateMenu.CELL_PITCH;
            int w = font.width(text);
            float scale = w > 15 ? 15.0F / w : 1.0F;
            int tx = sx + 17 - Math.round(w * scale);
            int ty = sy + 9 + Math.round(8.0F * (1.0F - scale));
            RenderFontTool.drawString(pose, font, fcs(text), tx + 1, ty + 1, 0, 0, scale, 0xFF404040);
            RenderFontTool.drawString(pose, font, fcs(text), tx, ty, 0, 0, scale, 0xFFFFFFFF);
        }
        pose.popPose();
    }

    private void renderPageRow(PoseStack pose, int mouseX, int mouseY) {
        int bandY = topPos + BAND_Y;
        int pages = Math.max(1, menu.pageCount());
        int current = Math.max(0, Math.min(page, pages - 1));

        boolean prevHover = isInside(mouseX, mouseY, leftPos + PREV_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H);
        boolean nextHover = isInside(mouseX, mouseY, leftPos + NEXT_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H);
        boolean canPrev = current > 0;
        boolean canNext = current + 1 < pages;

        RenderFontTool.drawString(pose, font, fcs("<"), leftPos + PREV_X + 4, bandY + 1, 0, 0, 1.0F,
                canPrev ? (prevHover ? 0xFF101010 : LABEL_COLOR) : 0xFF9A9A9A);
        RenderFontTool.drawString(pose, font, fcs(">"), leftPos + NEXT_X + 4, bandY + 1, 0, 0, 1.0F,
                canNext ? (nextHover ? 0xFF101010 : LABEL_COLOR) : 0xFF9A9A9A);

        String pageText = (current + 1) + "/" + pages;
        int pw = font.width(pageText);
        float ps = Math.min(0.85F, 16.0F / Math.max(1, pw));
        RenderFontTool.drawString(pose, font, fcs(pageText),
                leftPos + PAGE_TEXT_CX - Math.round(pw * ps) / 2.0F, bandY + 1, 0, 0, ps, LABEL_COLOR);

        String cap = menu.totalStored() + "/" + StorageRules.MAX_TOTAL;
        int cw = font.width(cap);
        float cs = Math.min(0.85F, 36.0F / Math.max(1, cw));
        RenderFontTool.drawString(pose, font, fcs(cap),
                leftPos + CAP_RIGHT - Math.round(cw * cs), bandY + 1, 0, 0, cs, LABEL_COLOR);
    }

    /**
     * 1.18.2 has no overridable {@code getTooltipFromContainerItem}; instead
     * extend the hovered grid slot's tooltip with the exact stored count
     * here (and draw it manually, since the base renderTooltip is final in
     * this era's ACS path).
     */
    private void renderStoredTooltip(PoseStack pose, int mouseX, int mouseY) {
        if (menu.getCarried().isEmpty() && hoveredSlot != null && hoveredSlot.hasItem()) {
            ItemStack stack = hoveredSlot.getItem();
            List<Component> lines = new ArrayList<>(getTooltipFromItem(stack));
            if (WeaponCrateMenu.isGridSlot(hoveredSlot.index)) {
                int count = menu.storedCount(hoveredSlot.index);
                if (count > 0) {
                    lines.add(new net.minecraft.network.chat.TranslatableComponent("gui.csgobox.weapon_crate.stored", String.valueOf(count))
                            .withStyle(ChatFormatting.GRAY));
                }
            }
            renderTooltip(pose, lines, stack.getTooltipImage(), mouseX, mouseY, stack);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int bandY = topPos + BAND_Y;
            if (isInside(mouseX, mouseY, leftPos + PREV_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H)) {
                requestPage(page - 1);
                return true;
            }
            if (isInside(mouseX, mouseY, leftPos + NEXT_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H)) {
                requestPage(page + 1);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (isOverGrid(mouseX, mouseY)) {
            requestPage(page + (delta < 0 ? 1 : -1));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null) {
            if (searchBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            if (searchBox.isFocused() && keyCode != 256) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void requestPage(int requested) {
        int pages = Math.max(1, menu.pageCount());
        int clamped = Math.max(0, Math.min(requested, pages - 1));
        if (clamped == page) {
            return;
        }
        Networking.sendToServer(new PacketStorageView(query, clamped));
    }

    private boolean isOverGrid(double mouseX, double mouseY) {
        return mouseX >= leftPos + WeaponCrateMenu.GRID_X
                && mouseX < leftPos + WeaponCrateMenu.GRID_X + 9 * WeaponCrateMenu.CELL_PITCH
                && mouseY >= topPos + WeaponCrateMenu.GRID_Y
                && mouseY < topPos + WeaponCrateMenu.GRID_Y + 6 * WeaponCrateMenu.CELL_PITCH;
    }

    private static boolean isInside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private static FormattedCharSequence fcs(String text) {
        return FormattedCharSequence.forward(text, Style.EMPTY);
    }
}
