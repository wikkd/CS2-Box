package com.reclizer.csgobox.fabric_26_1_2.gui;

import com.reclizer.csgobox.utils.GuiRegion;
import com.reclizer.csgobox.utils.ItemDrag3D;
import com.reclizer.csgobox.utils.OverlayColor;
import com.reclizer.csgobox.fabric_26_1_2.utils.AnimRenderOps;
import com.reclizer.csgobox.mcshared26.utils.RenderFontTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.box.BoxOdds;
import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketCsgoBulkProgress;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import com.reclizer.csgobox.mcshared26.gui.UiBackdrop;



/**
 * Total overview for a bulk box open. Shift+right-click the held box to
 * reach this screen; it counts matching boxes+keys client-side, lets the
 * player confirm, then sends the bulk request and opens the progress screen.
 */
public class CsboxBulkOverviewScreen extends Screen {
    private final Player player;
    private final ItemStack templateBox;
    /** Primary key id, kept for the key label display. */
    private final Identifier keyId;
    /** Every accepted key id (primary first, any-of extras); the bulk
     *  key count matches over the whole list like the server does. */
    private final Set<Identifier> acceptedKeyIds;

    private int boxCount;
    private int keyCount;
    private int openableCount;
    private long lastRecountTick = -1;

    /** Armor + offhand slots walked when counting keys (same coverage as the
     *  server's tryConsumeKeys; mirrors CsboxScreen.LOCATION_SLOTS). */
    private static final EquipmentSlot[] LOCATION_SLOTS = new EquipmentSlot[]{
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.OFFHAND};

    private final ItemDrag3D itemDrag = new ItemDrag3D(0, 0);

    public CsboxBulkOverviewScreen() {
        super(Minecraft.getInstance(), Minecraft.getInstance().font, Component.literal("csgo_bulk_overview"));
        this.player = this.minecraft != null ? this.minecraft.player : null;
        this.templateBox = this.player != null ? this.player.getItemInHand(InteractionHand.MAIN_HAND).copy() : ItemStack.EMPTY;
        Identifier resolvedKey = null;
        Set<Identifier> resolvedKeys = Set.of();
        if (this.templateBox.getItem() instanceof ItemCsgoBox) {
            resolvedKey = ItemCsgoBox.getKey(this.templateBox);
            List<Identifier> keyIds = new ArrayList<>();
            for (String acceptedKeyId : ItemCsgoBox.getAcceptedKeys(this.templateBox)) {
                Identifier rl;
                try {
                    rl = Identifier.parse(acceptedKeyId);
                } catch (Exception e) {
                    continue;
                }
                if (!rl.equals(Identifier.parse("minecraft:air"))) {
                    keyIds.add(rl);
                }
            }
            resolvedKeys = Set.copyOf(keyIds);
        }
        this.keyId = resolvedKey;
        this.acceptedKeyIds = resolvedKeys;
        recount();
    }

    private void recount() {
        if (this.player == null) {
            boxCount = 0;
            keyCount = 0;
            openableCount = 0;
            return;
        }
        if (this.minecraft != null && this.minecraft.level != null) {
            long now = this.minecraft.level.getGameTime();
            if (lastRecountTick >= 0 && now - lastRecountTick < 10) {
                return;
            }
            lastRecountTick = now;
        }
        int totalBoxes = 0;
        int totalKeys = 0;
        boolean noKeyRequired = this.acceptedKeyIds.isEmpty();
        for (ItemStack stack : this.player.getInventory().getNonEquipmentItems()) {
            if (stack.getItem() instanceof ItemCsgoBox
                    && ItemStack.isSameItemSameComponents(stack, this.templateBox)) {
                totalBoxes += stack.getCount();
            } else if (!noKeyRequired
                    && this.acceptedKeyIds.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                totalKeys += stack.getCount();
            }
        }
        for (EquipmentSlot slot : LOCATION_SLOTS) {
            ItemStack stack = this.player.getItemBySlot(slot);
            if (!noKeyRequired
                    && this.acceptedKeyIds.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                totalKeys += stack.getCount();
            }
        }
        this.boxCount = totalBoxes;
        this.keyCount = this.player.getAbilities().instabuild
                ? Integer.MAX_VALUE
                : (noKeyRequired ? totalBoxes : totalKeys);
        this.openableCount = Math.min(totalBoxes, this.keyCount);
        // v2.0.1-fix(empty-box bulk): an empty crate (no bound definition or
        // valid items, or all-zero weights) is unopenable — the server refuses
        // it, so never offer a bulk open that would just hang on the progress
        // screen. Mirrors the single-open boxEmpty gate.
        var def = ItemCsgoBox.getDefinition(this.templateBox);
        boolean bulkOpenable = def.isPresent()
                && !def.get().grades().isEmpty()
                && BoxOdds.hasOpenableWeights(def.get().getWeightArray());
        // Mirror the server-enforced bulkOpenCount cap (0 = unlimited) so the
        // UI never promises more than the server will actually open.
        int limit = CsgoBox.CONFIG.bulkOpenCount();
        if (limit > 0) {
            this.openableCount = Math.min(this.openableCount, limit);
        }
        if (!bulkOpenable) {
            this.openableCount = 0;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int buttonWidth() {
        return GuiRegion.actionPair(this.width, this.height, 8)[0].w();
    }

    private int openButtonX() {
        return GuiRegion.actionPair(this.width, this.height, 8)[0].x();
    }

    private int backButtonX() {
        return GuiRegion.actionPair(this.width, this.height, 8)[1].x();
    }

    @Override
    public void tick() {
        super.tick();
        recount();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTicks);
        this.itemDrag.tick();
        if (this.minecraft != null && this.minecraft.level != null) {
            int fill = UiBackdrop.fill();
            AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.width, this.height, fill, fill);
        }
        render3DBox(guiGraphics, mouseX, mouseY);
        renderLabels(guiGraphics);
        renderButtons(guiGraphics, mouseX, mouseY);
    }

    private void render3DBox(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
        if (this.templateBox.isEmpty() || this.player == null) return;

        GuiRegion.Region preview = GuiRegion.preview(this.width, this.height);
        int centerX = preview.centerX();
        int centerY = preview.centerY();
        int textureSize = preview.w();
        float scale = textureSize / 16F;

        // No backdrop card here: the auto-fit preview (AnimRenderOps) shrinks
        // oversized models to 82% of the square, so a panel fill would show as
        // a stray grey frame around the model. Every other screen keeps its 3D
        // preview on the blurred world directly — match that.

        AnimRenderOps.renderItem3D(guiGraphics, this.templateBox, this.player,
                centerX - textureSize / 2, centerY - textureSize / 2,
                this.itemDrag.rotation(), scale);
    }

    // Preview geometry shared by render3DBox and mouseDragged
    private int previewTextureSize() {
        return GuiRegion.preview(this.width, this.height).w();
    }

    private int previewPixelX() {
        return GuiRegion.preview(this.width, this.height).x();
    }

    private int previewPixelY() {
        return GuiRegion.preview(this.width, this.height).y();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x();
        double mouseY = event.y();
        int size = previewTextureSize();
        int x = previewPixelX();
        int y = previewPixelY();
        boolean isInRange = mouseX >= x && mouseX <= x + size
                && mouseY >= y && mouseY <= y + size;
        if (event.button() == 0 && isInRange) {
            this.itemDrag.accumulate(dragX, dragY);
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.itemDrag.release();
        return super.mouseReleased(event);
    }

    private void renderLabels(GuiGraphicsExtractor guiGraphics) {
        Style titleStyle = Style.EMPTY.withBold(true);
        Component title = Component.translatable("gui.csgobox.bulk.title").withStyle(titleStyle);
        float titleScale = 1.6F;
        float titleW = this.font.width(title) * titleScale;
        RenderFontTool.drawString(guiGraphics, this.font, title.getVisualOrderText(),
                (this.width - titleW) * 0.5F, this.height * 0.10F, 0, 0, titleScale, 0xFFFFFFFF);

        // Info rows start below the 3D preview region (GuiRegion.preview).
        // Use a more compact starting position to avoid overlapping with buttons.
        GuiRegion.Region preview = GuiRegion.preview(this.width, this.height);
        int rowY = preview.bottom() + 12;
        int rowSpacing = this.font.lineHeight + 6;
        // Ensure rowY doesn't go below 45% of height to leave room for buttons
        int minRowY = this.height * 45 / 100;
        if (rowY < minRowY) {
            rowY = minRowY;
        }
        Component boxName = this.templateBox.getItem().getName(this.templateBox);
        Style row = Style.EMPTY;
        drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.box_name", boxName.getString()).withStyle(row),
                rowY, 0xFFEFEFEF);
        rowY += rowSpacing * 2;
        drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.box_count", this.boxCount).withStyle(row),
                rowY, 0xFF55FF55);
        rowY += rowSpacing;
        String keyDisplay = (this.keyId == null) ? "—" : keyName(this.keyId);
        if (this.keyId != null && this.player.getAbilities().instabuild) {
            drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.key_count_infinite").withStyle(row),
                    rowY, 0xFF55FF55);
        } else if (this.keyId == null) {
            drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.key_count_no_key", this.boxCount).withStyle(row),
                    rowY, 0xFF55FF55);
        } else {
            drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.key_count", keyDisplay, this.keyCount).withStyle(row),
                    rowY, 0xFF55FF55);
        }
        rowY += rowSpacing;
        drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.openable_count", this.openableCount).withStyle(row.withBold(true)),
                rowY, 0xFFFFD700);

        if (this.openableCount == 0) {
            rowY += rowSpacing * 2;
            drawCentered(guiGraphics, Component.translatable("gui.csgobox.bulk.cannot_open").withStyle(row.withBold(true)),
                    rowY, 0xFFFF4444);
        }
    }

    private void drawCentered(GuiGraphicsExtractor guiGraphics, Component text, int y, int color) {
        FormattedCharSequence seq = text.getVisualOrderText();
        float w = this.font.width(seq);
        RenderFontTool.drawString(guiGraphics, this.font, seq,
                (this.width - w) * 0.5F, y, 0, 0, 1F, color);
    }

    private static String keyName(Identifier keyId) {
        var item = BuiltInRegistries.ITEM.get(keyId).orElse(null);
        if (item == null) return keyId.toString();
        ItemStack sample = item.value().getDefaultInstance();
        return sample.getHoverName().getString();
    }

    private void renderButtons(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
        int btnY = this.height * 78 / 100;
        int btnH = this.height * 5 / 100;
        int openX = openButtonX();
        int backX = backButtonX();
        int w = buttonWidth();
        boolean openHover = isInside(mouseX, mouseY, openX, btnY, w, btnH);
        boolean backHover = isInside(mouseX, mouseY, backX, btnY, w, btnH);
        boolean canOpen = this.openableCount > 0;
        int openFill = canOpen ? (openHover ? 0xFF00CC00 : 0xFF008800) : OverlayColor.panelDisabled();
        int openBorder = canOpen ? (openHover ? 0xFF00FF00 : 0xFF00AA00) : OverlayColor.dividerDim();
        drawButton(guiGraphics, openX, btnY, w, btnH, openFill, openBorder);
        int backFill = backHover ? 0xFFCC4444 : 0xFFAA0000;
        int backBorder = backHover ? 0xFFFF4444 : 0xFFFF0000;
        drawButton(guiGraphics, backX, btnY, w, btnH, backFill, backBorder);

        Style style = Style.EMPTY.withBold(true);
        drawCenteredText(guiGraphics, Component.translatable("gui.csgobox.bulk.confirm").withStyle(style),
                openX, btnY, w, btnH, 0.9F, canOpen ? 0xFFFFFFFF : 0xFFAAAAAA);
        drawCenteredText(guiGraphics, Component.translatable("gui.csgobox.csgo_box.back_box").withStyle(style),
                backX, btnY, w, btnH, 0.9F, 0xFFFFFFFF);
    }

    private void drawButton(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int fillColor, int borderColor) {
        AnimRenderOps.fill(guiGraphics, x, y, x + w, y + h, borderColor);
        AnimRenderOps.fill(guiGraphics, x + 1, y + 1, x + w - 1, y + h - 1, fillColor);
    }

    private void drawCenteredText(GuiGraphicsExtractor guiGraphics, Component text,
                                   int x, int y, int w, int h, float scale, int color) {
        FormattedCharSequence seq = text.getVisualOrderText();
        float textW = this.font.width(seq) * scale;
        float textX = x + (w - textW) / 2.0F;
        float textY = y + (h - this.font.lineHeight * scale) / 2.0F + 1;
        RenderFontTool.drawString(guiGraphics, this.font, seq, textX, textY, 0, 0, scale, color);
    }

    private static boolean isInside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            double mouseX = event.x();
            double mouseY = event.y();
            int btnY = this.height * 78 / 100;
            int btnH = this.height * 5 / 100;
            int openX = openButtonX();
            int backX = backButtonX();
            int w = buttonWidth();
            if (isInside(mouseX, mouseY, openX, btnY, w, btnH) && this.openableCount > 0 && this.player != null) {
                // Directly request the bulk open. The server re-validates
                // inventory and consumption authoritatively; no separate
                // confirmation screen is shown.
                long reqId = ThreadLocalRandom.current().nextLong();
                ClientPacketListener conn = Minecraft.getInstance().getConnection();
                if (conn != null) {
                    conn.send(new ServerboundCustomPayloadPacket(new PacketCsgoBulkProgress(reqId)));
                }
                Minecraft.getInstance().setScreen(new CsboxProgressScreen(this.player, reqId));
                return true;
            }
            if (isInside(mouseX, mouseY, backX, btnY, w, btnH)) {
                this.onClose();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) {
            this.onClose();
            return true;
        }
        return super.keyPressed(event);
    }
}
