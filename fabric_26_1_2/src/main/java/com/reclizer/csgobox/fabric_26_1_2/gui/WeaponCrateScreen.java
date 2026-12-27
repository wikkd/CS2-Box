package com.reclizer.csgobox.fabric_26_1_2.gui;

import com.reclizer.csgobox.mcshared26.utils.RenderFontTool;
import com.reclizer.csgobox.storage.StorageCountFormat;
import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.fabric_26_1_2.menu.WeaponCrateMenu;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketStorageState;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketStorageView;
import com.reclizer.csgobox.fabric_26_1_2.utils.AnimRenderOps;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Large-chest style page for the inventory storage component: 6x9 grid,
 * search box, page arrows and wheel paging, abbreviated counts with
 * auto-shrink. 26.x screen: textures draw in {@link #extractBackground},
 * labels in {@link #extractLabels}, overlays in {@link #extractContents};
 * input arrives as {@link MouseButtonEvent}/{@link KeyEvent} records.
 */
public class WeaponCrateScreen extends AbstractContainerScreen<WeaponCrateMenu> {

    private static final Identifier CONTAINER_BACKGROUND =
            Identifier.withDefaultNamespace("textures/gui/container/generic_54.png");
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
    /** Pending debounced search query (60 ms) to avoid one full snapshot per keystroke. */
    private String pendingQuery;
    private long queryDeadline;

    /** Precomputed cell count labels: the client menu only changes when
     *  PacketStorageState arrives, so render() needs no formatting/width work. */
    private static final class CountLabel {
        final FormattedCharSequence text;
        final float scale;
        final int dx;
        final int dy;

        CountLabel(String label, float scale, int dx, int dy) {
            this.text = FormattedCharSequence.forward(label, Style.EMPTY);
            this.scale = scale;
            this.dx = dx;
            this.dy = dy;
        }
    }

    private final CountLabel[] countLabels = new CountLabel[WeaponCrateMenu.GRID_SIZE];
    private FormattedCharSequence pageLabel = FormattedCharSequence.forward("1/1", Style.EMPTY);
    private int pageWidth = 3;
    private float pageScale = 1.0F;
    private FormattedCharSequence capLabel = FormattedCharSequence.forward("0/" + StorageRules.MAX_TOTAL, Style.EMPTY);
    private int capWidth = 5;
    private float capScale = 1.0F;

    public WeaponCrateScreen(WeaponCrateMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 222);
        this.inventoryLabelY = this.imageHeight - 94;
    }

    @Override
    protected void init() {
        super.init();
        searchBox = new EditBox(this.font, leftPos + SEARCH_X, topPos + SEARCH_Y, SEARCH_W, SEARCH_H,
                Component.translatable("gui.csgobox.weapon_crate.search"));
        searchBox.setMaxLength(64);
        searchBox.setBordered(true);
        searchBox.setTextColor(LABEL_COLOR);
        searchBox.setHint(Component.translatable("gui.csgobox.weapon_crate.search"));
        suppressResponder = true;
        searchBox.setValue(query);
        suppressResponder = false;
        searchBox.setResponder(text -> {
            if (suppressResponder || text.equals(query)) {
                return;
            }
            query = text;
            pendingQuery = text;
            queryDeadline = System.nanoTime() + 60_000_000L;
        });
        addRenderableWidget(searchBox);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (pendingQuery != null && System.nanoTime() >= queryDeadline) {
            String q = pendingQuery;
            pendingQuery = null;
            sendToServer(new PacketStorageView(q, 0));
        }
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
        if (pendingQuery != null) {
            query = pendingQuery;
        }
        page = packet.page();
        if (searchBox != null && !query.equals(searchBox.getValue())) {
            suppressResponder = true;
            searchBox.setValue(query);
            suppressResponder = false;
        }
        rebuildLabels();
    }

    /** Recompute the per-cell count labels and page strip once per server snapshot. */
    private void rebuildLabels() {
        if (font == null) {
            return;
        }
        for (int cell = 0; cell < countLabels.length; cell++) {
            int count = menu.storedCount(cell);
            if (count <= 0) {
                countLabels[cell] = null;
                continue;
            }
            String text = StorageCountFormat.format(count);
            int w = font.width(text);
            float scale = w > 15 ? 15.0F / w : 1.0F;
            countLabels[cell] = new CountLabel(text, scale,
                    17 - Math.round(w * scale), 9 + Math.round(8.0F * (1.0F - scale)));
        }
        int pages = Math.max(1, menu.pageCount());
        int current = Math.max(0, Math.min(page, pages - 1));
        String pageText = (current + 1) + "/" + pages;
        pageLabel = fcs(pageText);
        pageWidth = font.width(pageText);
        pageScale = Math.min(0.85F, 16.0F / Math.max(1, pageWidth));
        String cap = menu.totalStored() + "/" + StorageRules.MAX_TOTAL;
        capLabel = fcs(cap);
        capWidth = font.width(cap);
        capScale = Math.min(0.85F, 36.0F / Math.max(1, capWidth));
    }

    private static void sendToServer(PacketStorageView packet) {
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            conn.send(new ServerboundCustomPayloadPacket(packet));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor gg, int mouseX, int mouseY, float partialTicks) {
        super.extractBackground(gg, mouseX, mouseY, partialTicks);
        AnimRenderOps.blitTextured(gg, CONTAINER_BACKGROUND, leftPos, topPos,
                imageWidth, 125, 0, 0, 176, 125, TEXTURE_WIDTH, TEXTURE_HEIGHT, 0xFFFFFFFF);
        AnimRenderOps.blitTextured(gg, CONTAINER_BACKGROUND, leftPos, topPos + 125,
                imageWidth, 96, 0, 126, 176, 96, TEXTURE_WIDTH, TEXTURE_HEIGHT, 0xFFFFFFFF);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor gg, int mouseX, int mouseY) {
        RenderFontTool.drawStringClamped(gg, font, title.getString(), 8, 6, 0, 0, 1.0F, TITLE_MAX_W, LABEL_COLOR);
        RenderFontTool.drawString(gg, font, fcs(playerInventoryTitle.getString()),
                8, imageHeight - 94, 0, 0, 1.0F, LABEL_COLOR);
    }

    @Override
    public void extractContents(GuiGraphicsExtractor gg, int mouseX, int mouseY, float partialTicks) {
        super.extractContents(gg, mouseX, mouseY, partialTicks);
        // Overlays sit above the slot items (drawn by super) and below the
        // carried item / tooltip, which AbstractContainerScreen renders after
        // extractContents.
        renderCountOverlay(gg);
        renderPageRow(gg, mouseX, mouseY);
    }

    /** Abbreviated stored count on each occupied grid cell. */
    private void renderCountOverlay(GuiGraphicsExtractor gg) {
        gg.pose().pushMatrix();
        gg.pose().translate((float) leftPos, (float) topPos);
        for (int cell = 0; cell < countLabels.length; cell++) {
            CountLabel label = countLabels[cell];
            if (label == null) {
                continue;
            }
            int col = cell % WeaponCrateMenu.GRID_COLS;
            int row = cell / WeaponCrateMenu.GRID_COLS;
            int tx = WeaponCrateMenu.GRID_X + col * WeaponCrateMenu.CELL_PITCH + label.dx;
            int ty = WeaponCrateMenu.GRID_Y + row * WeaponCrateMenu.CELL_PITCH + label.dy;
            RenderFontTool.drawString(gg, font, label.text, tx + 1, ty + 1, 0, 0, label.scale, 0xFF404040);
            RenderFontTool.drawString(gg, font, label.text, tx, ty, 0, 0, label.scale, 0xFFFFFFFF);
        }
        gg.pose().popMatrix();
    }

    /** Page arrows, page indicator and total capacity usage. */
    private void renderPageRow(GuiGraphicsExtractor gg, int mouseX, int mouseY) {
        int bandY = topPos + BAND_Y;
        int pages = Math.max(1, menu.pageCount());
        int current = Math.max(0, Math.min(page, pages - 1));

        boolean prevHover = isInside(mouseX, mouseY, leftPos + PREV_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H);
        boolean nextHover = isInside(mouseX, mouseY, leftPos + NEXT_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H);
        boolean canPrev = current > 0;
        boolean canNext = current + 1 < pages;

        RenderFontTool.drawString(gg, font, fcs("<"), leftPos + PREV_X + 4, bandY + 1, 0, 0, 1.0F,
                canPrev ? (prevHover ? 0xFF101010 : LABEL_COLOR) : 0xFF9A9A9A);
        RenderFontTool.drawString(gg, font, fcs(">"), leftPos + NEXT_X + 4, bandY + 1, 0, 0, 1.0F,
                canNext ? (nextHover ? 0xFF101010 : LABEL_COLOR) : 0xFF9A9A9A);

        RenderFontTool.drawString(gg, font, pageLabel,
                leftPos + PAGE_TEXT_CX - Math.round(pageWidth * pageScale) / 2.0F, bandY + 1, 0, 0, pageScale, LABEL_COLOR);
        RenderFontTool.drawString(gg, font, capLabel,
                leftPos + CAP_RIGHT - Math.round(capWidth * capScale), bandY + 1, 0, 0, capScale, LABEL_COLOR);
    }

    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = new ArrayList<>(super.getTooltipFromContainerItem(stack));
        if (hoveredSlot != null && WeaponCrateMenu.isGridSlot(hoveredSlot.index)) {
            int count = menu.storedCount(hoveredSlot.index);
            if (count > 0) {
                lines.add(Component.translatable("gui.csgobox.weapon_crate.stored", String.valueOf(count))
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        return lines;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            int bandY = topPos + BAND_Y;
            if (isInside(event.x(), event.y(), leftPos + PREV_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H)) {
                requestPage(page - 1);
                return true;
            }
            if (isInside(event.x(), event.y(), leftPos + NEXT_X, bandY - 1, PAGE_BTN_W, PAGE_BTN_H)) {
                requestPage(page + 1);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isOverGrid(mouseX, mouseY)) {
            requestPage(page + (scrollY < 0 ? 1 : -1));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (searchBox != null) {
            if (searchBox.keyPressed(event)) {
                return true;
            }
            if (searchBox.isFocused() && event.key() != 256) {
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private void requestPage(int requested) {
        int pages = Math.max(1, menu.pageCount());
        int clamped = Math.max(0, Math.min(requested, pages - 1));
        if (clamped == page) {
            return;
        }
        sendToServer(new PacketStorageView(query, clamped));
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
