package com.reclizer.csgobox.forge_1_20_1.gui;

import com.reclizer.csgobox.forge_1_20_1.compat.TaczInspectViewport;
import com.mojang.math.Axis;
import com.reclizer.csgobox.forge_1_20_1.event.FirstPersonInspectHandler;
import net.minecraft.util.FormattedCharSequence;
import com.reclizer.csgobox.forge_1_20_1.sounds.ModSounds;
import com.reclizer.csgobox.forge_1_20_1.utils.ButtonPalette;
import com.reclizer.csgobox.utils.ColorTools;
import com.reclizer.csgobox.box.text.TextBlocksRegistry;
import com.reclizer.csgobox.box.text.TextLine;
import com.reclizer.csgobox.box.text.TextStyle;
import com.reclizer.csgobox.utils.ItemDrag3D;
import com.reclizer.csgobox.forge_1_20_1.utils.AnimRenderOps;
import com.reclizer.csgobox.forge_1_20_1.utils.InspectAudio;
import com.reclizer.csgobox.forge_1_20_1.utils.EpicFightInspect;
import com.reclizer.csgobox.forge_1_20_1.utils.GuiItemMove;
import com.reclizer.csgobox.forge_1_20_1.utils.MaidSlabPreview;
import com.reclizer.csgobox.forge_1_20_1.utils.SlashBladePreview;
import com.reclizer.csgobox.forge_1_20_1.utils.RenderFontTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.BoxOdds;
import com.reclizer.csgobox.forge_1_20_1.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_20_1.box.BoxRegistry;
import com.reclizer.csgobox.forge_1_20_1.box.GradeGroup;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The look screen: the big centred preview of one item (unboxing reward or
 * right-click inspect) over a live world backdrop. This class is only the
 * orchestrator — the pieces live in their own collaborators:
 * {@link LookLayout} (rects/easing), {@link LookToolbar} (icon row),
 * {@link LookWearCard} (shipment wear metadata), {@link LookSceneryRig}
 * (panorama camera), and the preview strategies in utils (EF battle
 * inspect, mob animation, SlashBlade rack, TACZ first-person, music).
 */
public class CsLookItemScreen extends Screen {
    private final Player player;
    private ItemStack openItem;
    private int grade;
    /** Screen to return to on close; {@code null} in the unboxing flow (the
     *  screen then closes to the world). Non-null when opened from the
     *  right-click "检视" context menu to inspect an item from a preview page. */
    private final Screen previousScreen;
    private final ItemDrag3D itemDrag = new ItemDrag3D(0, 0);

    /** Wear panel visibility, toggled by the info (ⓘ) toolbar button. */
    private boolean showInfoPanel = false;
    /** Enchant panel visibility, toggled by the more toolbar button; the
     *  button is only armed when the item actually carries enchantments. */
    private boolean showEnchantPanel = false;
    /** Enchant name rows (tooltip styling: curses render red), built once —
     *  the inspected item never changes while the screen is open. */
    private List<FormattedCharSequence> enchantRows;
    /** Item lore rows (tooltip styling), built once. CS2 shows flavour text
     *  under the model; we render up to {@link #MAX_LORE_ROWS} lines centred
     *  above the bottom divider. */
    private List<FormattedCharSequence> loreRows;
    private static final int MAX_LORE_ROWS = 6;
    /** One rendered line of the lower text block: content plus draw style. */
    private record TextRow(FormattedCharSequence seq, int argb, float scale) {
    }
    /** Compiled lower text block: examine-text lines resolved from
     *  {@code config/csbox/text/} (blue mechanic / orange value / white
     *  flavour, CS2-style) with the item's own lore appended as white
     *  lines. Null until first built; cleared on browse switches. */
    private List<TextRow> textRows;
    /** Total drawn height of {@link #textRows} in px (scroll extent). */
    private int textRowsHeight;
    /** Smoothed scroll offset for the lower text block (target follows wheel). */
    private float textScroll;
    private float textScrollTgt;
    /** How far past either scroll end the wheel may drag the target before
     *  the rubber-band spring in {@link #renderTextBlock} pulls it back. */
    private static final float TEXT_OVERSCROLL = 26F;
    /** Source box id for grid-inspect entries (null elsewhere); feeds the
     *  more panel's drop-chance line. */
    private final ResourceLocation boxId;
    private String oddsText;
    /** Browse mode (the CS2-style "inspect items" entry): the box's full
     *  content list with per-item grades and the current index; null =
     *  single inspect (reward / right-click flows). */
    private List<ItemStack> browseItems;
    private List<Integer> browseGrades;
    private int browseIndex = -1;
    /** Box display name for the browse header ("Inspecting <box> i/n"). */
    private Component browseBoxName;
    /** Skips the entry finish chime when the screen is reopened by
     *  {@link #openQuietly} right after a first-person inspect finishes. */
    private static boolean quietReopen = false;
    private final LookWearCard wearCard;

    /** Toolbar hover/glow state and drawing. */
    private final LookToolbar toolbar = new LookToolbar();
    /** Panorama camera rig behind the live world backdrop. */
    private final LookSceneryRig sceneryRig = new LookSceneryRig();
    private int screenTicks = 0;
    /** Ticks since the last drag input, for the idle spin delay. */
    private int idleSpinTicks;

    /** Inspect-button animation mode: cached living-entity previews (mob
     *  drops) walk in place while on; toggled by the inspect toolbar button
     *  (index 0, the single inspect entry), armed only when the current item
     *  renders as a living entity. */

    /** CS2 agent-style inspect: show the viewer's own character (skin +
     *  worn armor + offhand) holding the inspected item. Armed by the
     *  person toolbar button; not available for creature-backed items. */
    private boolean personMode = false;

    /** Agent dropdown entries (CS2): the viewer's own skin plus the
     *  vanilla default character, backed by
     *  {@link AnimRenderOps.PersonPreviewSkin}; names are lang keys.
     *  Server mode appends one entry per other online player. */
    private static final String[] AGENT_KEYS = {"self", "default"};
    private static final AnimRenderOps.PersonPreviewSkin[] AGENT_SKINS = {
            AnimRenderOps.PersonPreviewSkin.SELF,
            AnimRenderOps.PersonPreviewSkin.DEFAULT
    };
    private static final float AGENT_TEXT_SCALE = 0.7F;
    private static final int AGENT_ROW_PAD_X = 8;
    private static final int AGENT_ROW_PAD_Y = 6;
    /** Agent-dropdown chevron: cell 0 = chevron-down (closed), cell 1 =
     *  chevron-up (open), each glyph centred in its 32x32 cell. */
    private static final ResourceLocation ICON_CHEVRON =
            new ResourceLocation("csgobox", "textures/gui/toolbar/chevron.png");
    /** True while the agent dropdown panel is expanded above the label. */
    private boolean agentDropdownOpen = false;

    /** Scroll offset (top visible row) of the open panel, so long server
     *  player lists stay inside the screen; reset when the panel opens. */
    private int agentDropdownScroll = 0;

    /** Eased 0..1 squeeze of the agent area (CS2): 0 = compact row, 1 =
     *  the agent label + chevron + divider fully pushed the right-hand
     *  buttons away. See updateAgentShiftEase / agentShiftPx. */
    private float agentShiftEase = 0F;

    /** Inspect-button position in a blade's cycle (rack pose flip → combo
     *  motion → stop): set once the pose has been flipped, so the next
     *  click starts the combo motion instead. Reset whenever the screen
     *  (re)opens. */


    /** CS2-style browse entry ("inspect items"): walks the box's whole
     *  content list; the side arrows cycle previous / next. */
    public CsLookItemScreen(List<ItemStack> browseItems, List<Integer> browseGrades, int startIndex,
                            Screen previousScreen, ResourceLocation boxId, Component boxName) {
        this(browseItems.get(startIndex), browseGrades.get(startIndex), previousScreen, boxId);
        this.browseItems = List.copyOf(browseItems);
        this.browseGrades = List.copyOf(browseGrades);
        this.browseIndex = startIndex;
        this.browseBoxName = boxName;
    }

    /** Displays the server-authoritative reward after the progress animation completes. */
    public CsLookItemScreen(ItemStack item, int grade) {
        this(item, grade, null);
    }

    /**
     * Same screen but opened from the right-click "检视" context menu to inspect
     * an item from a preview page: silent (no entry chime) and returns to
     * {@code previousScreen} on close instead of closing to the world.
     */
    public CsLookItemScreen(ItemStack item, int grade, Screen previousScreen) {
        this(item, grade, previousScreen, null);
    }

    /** Grid-inspect entry: carries the source box id so the more panel can
     *  show the item's exact drop chance from the client-synced registry. */
    public CsLookItemScreen(ItemStack item, int grade, Screen previousScreen, ResourceLocation boxId) {
        super(Component.literal("look_item"));
        this.player = Minecraft.getInstance().player;
        this.openItem = item == null ? ItemStack.EMPTY : item.copy();
        this.grade = grade;
        this.previousScreen = previousScreen;
        this.boxId = boxId;
        this.wearCard = new LookWearCard(this.openItem, ThreadLocalRandom.current());
        // Inspect entry is silent: the unboxing chime belongs to the reward flow.
        boolean silent = quietReopen || previousScreen != null;
        quietReopen = false;
        if (this.player != null && !this.openItem.isEmpty() && !silent) {
            player.playSound(ModSounds.CS_FINSH.get(), 10F, 1F);
        }
    }

    /**
     * Reopen this screen without the entry finish chime, used after a
     * first-person inspect finishes so the return doesn't replay the chime.
     * {@code previousScreen} carries the inspect context through the session
     * (null in shipment flows) so the reopen shows the same toolbar.
     */
    public static void openQuietly(ItemStack item, int grade, Screen previousScreen, Minecraft mc) {
        quietReopen = true;
        mc.setScreen(new CsLookItemScreen(item, grade, previousScreen));
    }

    /** Everything a quiet reopen must restore after a first-person inspect:
     *  the browse position (list, grades, index), the box context and the
     *  inspect entry point — captured when the session starts, replayed by
     *  {@link #reopenQuietly} when the animation finishes. */
    public record QuietReopen(ItemStack item, int grade, Screen previousScreen,
                              ResourceLocation boxId, Component boxName,
                              List<ItemStack> browseItems, List<Integer> browseGrades,
                              int browseIndex) {
    }

    /** Captures this screen's reopen state (browse position included). */
    public QuietReopen reopenSnapshot() {
        return new QuietReopen(this.openItem, this.grade, this.previousScreen, this.boxId,
                this.browseBoxName, this.browseItems, this.browseGrades, this.browseIndex);
    }

    /** Rebuilds a screen from a {@link QuietReopen} snapshot: a browsed
     *  session comes back on the same item of the same box walk, a
     *  grid-inspect keeps its box id, everything else reopens plainly. */
    public static void reopenQuietly(QuietReopen snap, Minecraft mc) {
        quietReopen = true;
        CsLookItemScreen screen;
        if (snap.browseItems() != null && snap.browseIndex() >= 0
                && snap.browseIndex() < snap.browseItems().size()) {
            screen = new CsLookItemScreen(snap.browseItems(), snap.browseGrades(),
                    snap.browseIndex(), snap.previousScreen, snap.boxId, snap.boxName);
        } else if (snap.boxId() != null) {
            screen = new CsLookItemScreen(snap.item(), snap.grade(), snap.previousScreen(),
                    snap.boxId());
        } else {
            screen = new CsLookItemScreen(snap.item(), snap.grade(), snap.previousScreen());
        }
        mc.setScreen(screen);
    }

    /** True when this screen presents a confirmed shipment (unboxing result or
     *  terminal post-buy showcase): only then is wear viewable — the wear
     *  panel's skin/pattern/wear card is the drop's own generated metadata.
     *  The right-click inspect flow ({@code previousScreen} set) confirms
     *  nothing about an item's wear, so the wear button is hidden there. */
    private boolean showsShipment() {
        return this.previousScreen == null;
    }

    // Thin layout wrappers (the math lives in LookLayout; these keep the
    // call sites in this file short).

    private int backButtonWidth() {
        return LookLayout.backButtonWidth(this.width);
    }

    private int backButtonX() {
        return LookLayout.backButtonX(this.width);
    }

    private int backButtonY() {
        return LookLayout.backButtonY(this.height);
    }

    private int toolbarButtonSize() {
        return LookLayout.toolbarButtonSize(this.height);
    }

    private int toolbarButtonX(int index) {
        int x = LookLayout.toolbarButtonX(index, this.height);
        // CS2 squeeze: person mode expands the agent area between the
        // person button and the wear/sticker/more cluster — slots right
        // of it ride the expand ease (see renderAgentRow).
        if (index > personSlot()) {
            x += this.agentShiftPx();
        }
        return x;
    }

    private int toolbarButtonY() {
        return LookLayout.toolbarButtonY(this.height);
    }

    private int toolbarEnterRise(int index) {
        return LookLayout.toolbarEnterRise(this.screenTicks, index);
    }

    private int previewTextureSize() {
        return LookLayout.previewTextureSize(this.width, this.height);
    }

    private int previewPixelX() {
        return LookLayout.previewPixelX(this.width, this.height);
    }

    private int previewPixelY() {
        return LookLayout.previewPixelY(this.width, this.height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        super.render(guiGraphics, mouseX, mouseY, partialTicks);
        this.itemDrag.tick();
        renderLookBackground(guiGraphics);
        // renderBg before renderLabels: button rectangle must be drawn first,
        // then the centered button text on top. Reversed order (the previous
        // behaviour) caused the text to be hidden behind the rectangle.
        // Title (y=5%) and grade label (y=11%) sit in their own band, so
        // swapping the two render calls has no other z-order side-effects.
        renderBg(guiGraphics, mouseX, mouseY, partialTicks);
        renderLabels(guiGraphics, mouseX, mouseY);
    }

    private void renderLookBackground(GuiGraphics guiGraphics) {
        if (this.minecraft != null && this.minecraft.level != null) {
            int fill = UiBackdrop.fill();
            AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.width, this.height, fill, fill);
        }
        // CS2 examine stage light: soft black bands fall away from the
        // item band so the model reads as the lit centre of the page.
        // Side bands reuse the vertical gradient through a quarter turn.
        int edge = 0x42000000;
        int topBand = this.height * 32 / 100;
        int botBand = this.height * 66 / 100;
        int sideBand = this.width * 20 / 100;
        AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.width, topBand, edge, 0);
        AnimRenderOps.fillGradient(guiGraphics, 0, botBand, this.width, this.height, 0, edge);
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0, this.height, 0);
        guiGraphics.pose().mulPose(Axis.ZP.rotationDegrees(-90));
        AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.height, sideBand, edge, 0);
        guiGraphics.pose().popPose();
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(this.width, 0, 0);
        guiGraphics.pose().mulPose(Axis.ZP.rotationDegrees(90));
        AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.height, sideBand, edge, 0);
        guiGraphics.pose().popPose();
    }

    private void renderBg(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = true;
        }
        if (openItem.isEmpty()) return;

        // Enter transition: the strip screen's dark backdrop fades out while
        // the item scales up from 0.9 to 1.0 over 300ms (6 ticks).
        int fadeAlpha = (int) (0xFF * (1F - LookLayout.enterEase(this.screenTicks))) & 0xFF;
        if (fadeAlpha > 0) {
            AnimRenderOps.fill(guiGraphics, 0, 0, this.width, this.height,
                    (fadeAlpha << 24) | 0x000000);
        }

        float scale = (showcaseSquareSize() / 16F) * (0.9F + 0.1F * LookLayout.enterEase(this.screenTicks));
        int dividerY = LookLayout.dividerY(this.height);
        AnimRenderOps.fill(guiGraphics, this.width * 25 / 100, dividerY,
                this.width * 75 / 100, dividerY + 1, 0xFFD3D3D3);
        renderGradeBar(guiGraphics);
        // Centre the result preview in the available band; mouseDragged below
        // uses the same showcase square so drag-detection matches what
        // the user sees.
        // TACZ guns use our own 3D render path (AnimRenderOps.renderItem3D
        // -> renderGunModel3D), which supports drag rotation; the native TACZ
        // inspect plays first-person via the inspect toolbar button.
        if (EpicFightInspect.isActive()) {
            // Epic Fight battle inspect owns the preview area: its own
            // rigged-figure widget (with camera controls) replaces the
            // flat item render for EF weapons.
            EpicFightInspect.render(guiGraphics, mouseX, mouseY, partialTicks);
        } else if (this.personMode) {
            // CS2 agent-style: the viewer's own character holding the item,
            // posture following the cursor (vanilla-inventory style).
            AnimRenderOps.renderPersonHeldPreview(guiGraphics, openItem, this.player,
                    showcasePixelX(), showcasePixelY(), mouseX, mouseY, scale);
        } else {
            // 检视页方块特效（BE 动画 + 粒子，2026-11-20）：begin/end 只包住
            // 本页的 3D 渲染调用——拖拽页/网格/终端机路径不设标志，行为不变。
            GuiItemMove.beginInspectEffects(openItem);
            try {
                GuiItemMove.renderItemInInventoryFollowsMouse(guiGraphics,
                        showcasePixelX(), showcasePixelY(),
                        this.itemDrag.rotation(), openItem, this.player, scale);
            } finally {
                GuiItemMove.endInspectEffects();
            }
        }

        int btnX = backButtonX();
        int btnY = backButtonY();
        int btnW = backButtonWidth();
        int btnH = LookLayout.backButtonHeight(this.height);
        boolean hoverButton = ButtonPalette.isInside(mouseX, mouseY, btnX, btnY, btnW, btnH);
        ButtonPalette.drawButton(guiGraphics, ButtonPalette.DANGER, btnX, btnY, btnW, btnH, hoverButton);

        renderTextBlock(guiGraphics);
        renderInfoPanel(guiGraphics);
        renderEnchantPanel(guiGraphics);
        updateAgentShiftEase();
        renderToolbar(guiGraphics, mouseX, mouseY);
        renderAgentRow(guiGraphics, mouseX, mouseY);
        renderAgentPanel(guiGraphics, mouseX, mouseY);
    }

    /** True when the inspected item can play the TACZ first-person inspect
     *  (the gloves slot itself is permanent in the toolbar for every item;
     *  non-TACZ clicks fall back to the item tab's plain 3D preview). */
    private boolean firstPersonArmed() {
        return TaczInspectViewport.isAvailable(this.openItem);
    }

    /** Toolbar slot of the person button (the permanent first-person
     *  gloves slot at index 1 shifts it by one). */
    private int personSlot() {
        return 2;
    }

    private void renderToolbar(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        // EF battle inspect moved under the person button: it shares the
        // white-square handover with person mode and lights the green edge
        // on that slot.
        boolean efInspect = EpicFightInspect.isActive();
        this.toolbar.render(guiGraphics, this.font, this.width, this.height,
                mouseX, mouseY, this.screenTicks, this.agentShiftPx(), showsShipment(),
                this.personMode || efInspect, efInspect,
                this.showInfoPanel, this.showEnchantPanel);
    }

    // ===================== CS2 agent row (person-view character) =====================

    /** CS2 squeeze animation: eased 0..1 progress of the agent area
     *  pushing the wear/sticker/more buttons rightward (a person-mode
     *  exit eases it back). Advanced once per frame before the toolbar
     *  renders so geometry, hover and clicks stay consistent. */
    private void updateAgentShiftEase() {
        float target = this.agentRowVisible() ? 1F : 0F;
        if (Math.abs(target - this.agentShiftEase) < 0.03F) {
            this.agentShiftEase = target;
        } else {
            this.agentShiftEase += (target - this.agentShiftEase) * 0.25F;
        }
    }

    /** True when the agent row (person-view character label + chevron)
     *  shows: person mode on and the Epic Fight battle inspect not riding
     *  the same button (the EF battle figure has no agent variant). */
    private boolean agentRowVisible() {
        return this.personMode && !EpicFightInspect.isActive();
    }

    /** "·<name>" label for the current person-view character. */
    private Component agentLabel() {
        Component name;
        int idx = this.agentSelectedIndex();
        if (idx >= 0 && idx < AGENT_KEYS.length) {
            name = Component.translatable(
                    "gui.csgobox.csgo_box.inspect.agent." + AGENT_KEYS[idx]);
        } else {
            // a PLAYER target that went offline keeps its cached name
            name = Component.literal(AnimRenderOps.personPreviewPlayerName());
        }
        return Component.literal("· ").append(name);
    }

    /** Active entry index across the fixed entries plus the online
     *  players, or -1 while a PLAYER target is offline (its cached look
     *  and name still render). */
    private int agentSelectedIndex() {
        AnimRenderOps.PersonPreviewSkin current = AnimRenderOps.personPreviewSkin();
        for (int i = 0; i < AGENT_SKINS.length; i++) {
            if (AGENT_SKINS[i] == current) {
                return i;
            }
        }
        if (current == AnimRenderOps.PersonPreviewSkin.PLAYER) {
            UUID picked = AnimRenderOps.personPreviewPlayerUuid();
            List<PlayerInfo> players = this.agentPlayerEntries();
            for (int i = 0; i < players.size(); i++) {
                if (players.get(i).getProfile().getId().equals(picked)) {
                    return AGENT_KEYS.length + i;
                }
            }
        }
        return -1;
    }

    /** Other online players as extra agent entries (server mode): sorted
     *  by name, the viewer excluded (the "self" entry already shows their
     *  own look). Empty in singleplayer — nobody else to pick. */
    private List<PlayerInfo> agentPlayerEntries() {
        List<PlayerInfo> players = new ArrayList<>();
        if (this.minecraft != null && this.minecraft.level != null
                && this.minecraft.player != null && this.minecraft.getConnection() != null) {
            UUID self = this.minecraft.player.getUUID();
            for (PlayerInfo info : this.minecraft.getConnection().getOnlinePlayers()) {
                if (!info.getProfile().getId().equals(self)) {
                    players.add(info);
                }
            }
            players.sort(Comparator.comparing(
                    info -> info.getProfile().getName().toLowerCase(Locale.ROOT)));
        }
        return players;
    }

    /** Total agent entries: the two fixed ones plus the online players. */
    private int agentEntryCount() {
        return AGENT_KEYS.length + this.agentPlayerEntries().size();
    }

    /** Display name of entry {@code index}: the fixed entries use lang
     *  keys, the rest are online player names; a PLAYER target that went
     *  offline keeps its cached name. */
    private Component agentEntryName(int index) {
        if (index >= 0 && index < AGENT_KEYS.length) {
            return Component.translatable(
                    "gui.csgobox.csgo_box.inspect.agent." + AGENT_KEYS[index]);
        }
        List<PlayerInfo> players = this.agentPlayerEntries();
        int i = index - AGENT_KEYS.length;
        if (i >= 0 && i < players.size()) {
            return Component.literal(players.get(i).getProfile().getName());
        }
        return Component.literal(AnimRenderOps.personPreviewPlayerName());
    }

    /** Applies entry {@code index}: a fixed skin, or the picked online
     *  player's resolved look cached on the shared preview carrier. */
    private void agentApply(int index) {
        if (index >= 0 && index < AGENT_KEYS.length) {
            AnimRenderOps.setPersonPreviewSkin(AGENT_SKINS[index]);
            return;
        }
        List<PlayerInfo> players = this.agentPlayerEntries();
        int i = index - AGENT_KEYS.length;
        if (i < 0 || i >= players.size()) {
            return;
        }
        PlayerInfo info = players.get(i);
        AnimRenderOps.setPersonPreviewPlayer(info.getProfile().getId(),
                info.getProfile().getName(), info.getSkinLocation(),
                info.getModelName(), info.getCapeLocation());
    }

    /** CS2 agent row: the label opens the agent area right of the person
     *  button; the chevron and the vertical divider close it (the area
     *  squeezes the wear/sticker/more buttons rightward as it expands). */
    private int agentLabelX() {
        return toolbarButtonX(personSlot()) + toolbarButtonSize() + toolbarButtonSize() * 2 / 5;
    }

    /** Width of the chevron hit/draw box. */
    private int agentChevronBox() {
        return Math.max(12, toolbarButtonSize() * 3 / 8);
    }

    /** Scaled pixel width of the current "·<name>" label. */
    private int agentLabelWidth() {
        return (int) (this.font.width(this.agentLabel().getVisualOrderText()) * AGENT_TEXT_SCALE);
    }

    /** Full agent-area width: label + chevron + the gaps around the
     *  divider — exactly how far the right-hand buttons get squeezed. */
    private int agentAreaWidth() {
        int gap = toolbarButtonSize() * 2 / 5;
        return this.agentLabelWidth() + this.agentChevronBox() + gap * 2;
    }

    /** How far slots right of the person button are pushed right now. */
    private int agentShiftPx() {
        return Math.round(this.agentAreaWidth() * this.agentShiftEase);
    }

    /** Vertical separator (CS2) between the agent area and the squeezed
     *  buttons; slides right with the expand ease. */
    private int agentDividerX() {
        return this.agentLabelX() + this.agentShiftPx() - toolbarButtonSize() * 2 / 5;
    }

    private int[] agentChevronRect() {
        int box = this.agentChevronBox();
        int x = this.agentDividerX() - toolbarButtonSize() * 2 / 5 - box;
        int y = toolbarButtonY() + (toolbarButtonSize() - box) / 2;
        return new int[]{x, y, box, box};
    }

    private int agentRowHeight() {
        return (int) (this.font.lineHeight * AGENT_TEXT_SCALE) + 8;
    }

    /** The character panel opens upward from the toolbar (CS2 style),
     *  left-aligned with the label; rows clamp to the space above the
     *  toolbar, the rest is reached with the wheel (server player lists). */
    private int[] agentPanelRect() {
        int w = 0;
        for (int i = 0; i < this.agentEntryCount(); i++) {
            w = Math.max(w, (int) (this.font.width(this.agentEntryName(i).getVisualOrderText())
                    * AGENT_TEXT_SCALE));
        }
        w += AGENT_ROW_PAD_X * 2 + 14; // +14 for the selection bullet column
        int rowH = this.agentRowHeight();
        int maxRows = Math.max(1, (toolbarButtonY() - 16 - AGENT_ROW_PAD_Y * 2) / rowH);
        int rows = Math.min(this.agentEntryCount(), maxRows);
        int h = rows * rowH + AGENT_ROW_PAD_Y * 2;
        int x = Math.max(2, Math.min(this.agentLabelX(), this.width - w - 2));
        return new int[]{x, toolbarButtonY() - 8 - h, w, h};
    }

    private void renderAgentRow(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (!this.agentRowVisible() && this.agentShiftEase <= 0.02F) {
            return;
        }
        int alpha = (int) (0xFF * LookLayout.toolbarEnterEase(this.screenTicks,
                this.showsShipment() ? 5 : 4) * this.agentShiftEase) & 0xFF;
        if (alpha <= 0) {
            return;
        }
        int textY = toolbarButtonY() + (toolbarButtonSize()
                - (int) (this.font.lineHeight * AGENT_TEXT_SCALE)) / 2 + 1;
        renderText(guiGraphics, this.agentLabel().getVisualOrderText(),
                this.agentLabelX(), textY, AGENT_TEXT_SCALE, (alpha << 24) | 0xCCCCCC);
        int[] chevron = this.agentChevronRect();
        boolean hover = ButtonPalette.isInside(mouseX, mouseY, chevron[0], chevron[1], chevron[2], chevron[3]);
        int bright = hover || this.agentDropdownOpen ? 0xFF : (int) (0xFF * 0.9F);
        int argb = (alpha << 24) | 0xFF000000 | (bright << 16) | (bright << 8) | bright;
        // cell 0 = chevron-down while closed, cell 1 = chevron-up while open
        AnimRenderOps.blitTextured(guiGraphics, ICON_CHEVRON,
                chevron[0], chevron[1], chevron[2], chevron[3],
                0, this.agentDropdownOpen ? 32 : 0, 32, 32, 32, 64, argb);
        // CS2 vertical separator: closes the agent area, the squeezed
        // buttons sit right of it.
        int divX = this.agentDividerX();
        int divA = (int) (0x59 * this.agentShiftEase) & 0xFF;
        AnimRenderOps.fill(guiGraphics, divX, toolbarButtonY() + 2,
                divX + 1, toolbarButtonY() + toolbarButtonSize() - 2, (divA << 24) | 0x8A8A8A);
    }

    private void renderAgentPanel(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (!this.agentDropdownOpen || !this.agentRowVisible()) {
            return;
        }
        int[] panel = this.agentPanelRect();
        renderRoundedRect(guiGraphics, panel[0], panel[1], panel[2], panel[3], 4, 0xE0101014);
        int rowH = this.agentRowHeight();
        int rowY = panel[1] + AGENT_ROW_PAD_Y;
        int selected = this.agentSelectedIndex();
        int rows = (panel[3] - AGENT_ROW_PAD_Y * 2) / rowH;
        for (int r = 0; r < rows && r + this.agentDropdownScroll < this.agentEntryCount(); r++) {
            int i = r + this.agentDropdownScroll;
            if (ButtonPalette.isInside(mouseX, mouseY, panel[0], rowY, panel[2], rowH)) {
                AnimRenderOps.fill(guiGraphics, panel[0] + 2, rowY,
                        panel[0] + panel[2] - 2, rowY + rowH, 0x26FFFFFF);
            }
            Component entry = this.agentEntryName(i);
            // the selected row carries the same bullet as the toolbar label
            FormattedCharSequence seq = (i == selected
                    ? Component.literal("· ").append(entry)
                    : Component.literal("   ").append(entry)).getVisualOrderText();
            renderText(guiGraphics, seq, panel[0] + AGENT_ROW_PAD_X, rowY + 4,
                    AGENT_TEXT_SCALE, (0xFF << 24) | (i == selected ? 0xFFFFFF : 0xCCCCCC));
            rowY += rowH;
        }
    }

    private void renderInfoPanel(GuiGraphics guiGraphics) {
        if (!this.showInfoPanel || openItem.isEmpty()) return;
        float scale = 0.7F;
        int rowH = 13;
        String[] labelKeys = {
                "gui.csgobox.csgo_box.info.skin_style",
                "gui.csgobox.csgo_box.info.skin_id",
                "gui.csgobox.csgo_box.info.pattern",
                "gui.csgobox.csgo_box.info.wear_rating",
                "gui.csgobox.csgo_box.info.exterior"
        };
        Component[] valueTexts = {
                Component.translatable(this.wearCard.skinStyleKey()),
                Component.literal(String.valueOf(this.wearCard.skinId())),
                Component.literal(String.valueOf(this.wearCard.patternSeed())),
                Component.literal(this.wearCard.formatWear()),
                Component.translatable(this.wearCard.wearTierKey())
        };
        int gap = 8;
        int padX = 8;
        int padY = 6;
        int maxRowW = 0;
        for (int i = 0; i < labelKeys.length; i++) {
            maxRowW = Math.max(maxRowW,
                    (int) (this.font.width(Component.translatable(labelKeys[i]).getVisualOrderText()) * scale)
                            + gap + (int) (this.font.width(valueTexts[i].getVisualOrderText()) * scale));
        }
        int cardW = maxRowW + padX * 2;
        int cardH = labelKeys.length * rowH + padY * 2;
        int anchorX = toolbarButtonX(personSlot() + 1) + toolbarButtonSize() / 2;
        int cardX = anchorX - cardW / 2;
        cardX = Math.max(2, Math.min(cardX, this.width - cardW - 2));
        int cardBottom = toolbarButtonY() - 8;
        int cardY = cardBottom - cardH;
        renderRoundedRect(guiGraphics, cardX, cardY, cardW, cardH, 4, 0xE0101014);
        int textY = cardY + padY;
        for (int i = 0; i < labelKeys.length; i++) {
            drawInfoRow(guiGraphics, cardX + padX, cardX + cardW - padX, textY + i * rowH, scale,
                    labelKeys[i], valueTexts[i]);
        }
    }

    private void renderRoundedRect(GuiGraphics guiGraphics, int x, int y, int w, int h, int r, int color) {
        for (int dy = 0; dy < h; dy++) {
            int cut = 0;
            if (dy < r) {
                cut = r - (int) Math.sqrt((double) (r * r - (r - 1 - dy) * (r - 1 - dy)));
            } else if (dy > h - r - 1) {
                int t = h - 1 - dy;
                cut = r - (int) Math.sqrt((double) (r * r - (r - 1 - t) * (r - 1 - t)));
            }
            guiGraphics.fill(x + cut, y + dy, x + w - cut, y + dy + 1, color);
        }
    }

    private void drawInfoRow(GuiGraphics guiGraphics, int labelX, int valueRight, int y, float scale,
                             String labelKey, Component value) {
        renderText(guiGraphics, Component.translatable(labelKey).getVisualOrderText(), labelX, y, scale,
                0xFF9A9A9A);
        float valueWidth = this.font.width(value.getVisualOrderText()) * scale;
        RenderFontTool.drawString(guiGraphics, this.font, value.getVisualOrderText(),
                valueRight - valueWidth, y, 0, 0, scale, 0xFFFFFFFF);
    }

    /** Enchant panel (the more button's card): one row per enchantment, in
     *  the tooltip's own styling — names in their default colour, curses in
     *  red. Anchored above the more button, the same card language as the
     *  wear panel above the info button. */
    private void renderEnchantPanel(GuiGraphics guiGraphics) {
        if (!this.showEnchantPanel || openItem.isEmpty()) return;
        if (this.enchantRows == null) {
            this.enchantRows = collectEnchantRows();
        }
        if (this.oddsText == null) {
            this.oddsText = oddsLine();
        }
        float scale = 0.7F;
        int rowH = 13;
        int padX = 8;
        int padY = 6;
        int maxRowW = 0;
        for (FormattedCharSequence row : this.enchantRows) {
            maxRowW = Math.max(maxRowW, (int) (this.font.width(row) * scale));
        }
        int cardW = maxRowW + padX * 2;
        int cardH = (this.enchantRows.size() + (this.oddsText != null ? 1 : 0)) * rowH + padY * 2;
        int moreSlot = showsShipment() ? personSlot() + 3 : personSlot() + 2;
        int anchorX = toolbarButtonX(moreSlot) + toolbarButtonSize() / 2;
        int cardX = anchorX - cardW / 2;
        cardX = Math.max(2, Math.min(cardX, this.width - cardW - 2));
        int cardBottom = toolbarButtonY() - 8;
        int cardY = cardBottom - cardH;
        renderRoundedRect(guiGraphics, cardX, cardY, cardW, cardH, 4, 0xE0101014);
        int textY = cardY + padY;
        for (FormattedCharSequence row : this.enchantRows) {
            RenderFontTool.drawString(guiGraphics, this.font, row,
                    cardX + padX, textY, 0, 0, scale, 0xFFD8D8D8);
            textY += rowH;
        }
        if (this.oddsText != null) {
            RenderFontTool.drawString(guiGraphics, this.font, Component.literal(this.oddsText).getVisualOrderText(),
                    cardX + padX, textY, 0, 0, scale, 0xFF9A9A9A);
        }
    }

    /** Enchant name rows for the inspected item, one per enchantment in
     *  component order (the order the item tooltip shows them). */
    /** Lore rows from the item's NBT display.Lore (JSON components), capped
     *  at {@link #MAX_LORE_ROWS}; unparseable raw strings render literally. */
    /** True while the screen walks the box's whole content list. */
    private boolean isBrowsing() {
        return this.browseItems != null;
    }

    /** Builds the top-centre browse header ("Inspecting <box> i/n"). */
    private FormattedCharSequence browseHeader() {
        String name = this.browseBoxName != null ? this.browseBoxName.getString() : "";
        String header = I18n.get("gui.csgobox.inspect.browsing", name)
                + "  " + (this.browseIndex + 1) + "/" + this.browseItems.size();
        return Component.literal(header).getVisualOrderText();
    }

    /** Switches the browsed item: rebuilds the per-item lazy state (lore,
     *  enchant rows, odds), closes the panels and ticks the UI. */
    private void switchTo(int newIndex) {
        if (newIndex < 0 || newIndex >= this.browseItems.size() || newIndex == this.browseIndex) {
            return;
        }
        this.browseIndex = newIndex;
        this.openItem = this.browseItems.get(newIndex);
        this.grade = this.browseGrades.get(newIndex);
        this.loreRows = null;
        this.textRows = null;
        this.textScroll = 0;
        this.textScrollTgt = 0;
        this.enchantRows = null;
        this.oddsText = null;
        this.showInfoPanel = false;
        this.showEnchantPanel = false;
        this.personMode = false;
        this.agentDropdownOpen = false;
        InspectAudio.stop();
        // Browse-away ends the battle inspect too: the EF widget is
        // bound to the weapon it was opened for, so keeping it alive
        // across a switch would pose the previous weapon again.
        EpicFightInspect.stop();
        InspectAudio.play(this.openItem);
        if (this.player != null) {
            this.player.playSound(ModSounds.CS_DITA.get(), 0.4F, 1.7F);
        }
    }

    /** Hit box {x0, y0, x1, y1} of a browse arrow: side -1 = previous, 1 = next. */
    private int[] browseArrowRect(int side) {
        int w = 44;
        int edge = Math.max(6, this.width * 3 / 100);
        int x0 = side < 0 ? edge : this.width - edge - w;
        int y0 = this.height * 4 / 100;
        return new int[]{x0, y0, x0 + w, y0 + this.height * 10 / 100};
    }

    /** CS2 reveal grade bar: one segment per box tier in its config colour,
     *  the item's own tier bright and raised - reads where this drop landed
     *  in the box's grade table. No box context collapses to a plain
     *  rarity-coloured strip under the title. */
    private void renderGradeBar(GuiGraphics guiGraphics) {
        int alpha = (int) (0xFF * LookLayout.enterEase(this.screenTicks)) & 0xFF;
        int left = this.width * 25 / 100;
        int right = this.width * 75 / 100;
        // keep the grade strip clear of the subtitle on short windows
        int y = Math.max(this.height * 14 / 100,
                (int) (this.height * 10.5F / 100F + this.font.lineHeight * 0.8F) + 4);
        // CS2 inspect rarity underline: one strip in the item's own
        // grade colour (neutral grey when there is no grade).
        int color = this.grade >= 1 ? gradeColor(this.grade) & 0xFFFFFF : 0xD3D3D3;
        AnimRenderOps.fill(guiGraphics, left, y, right, y + 4,
                (alpha << 24) | color);
    }

    /** Source box label for the CS2 subtitle line: the browse carry-over
     *  name while browsing, else the registry name of the inspected box
     *  id. Null when neither is available (plain right-click inspect). */
    private String subtitleBoxLabel() {
        if (isBrowsing() && this.browseBoxName != null) {
            return this.browseBoxName.getString();
        }
        if (this.boxId != null) {
            BoxDefinition def = BoxRegistry.get(this.boxId);
            if (def != null) {
                return def.name().getString();
            }
        }
        return null;
    }

    /** Tier colour for the browse peeks: configured group colour when the
     *  source box is known, canonical palette otherwise. */
    private int gradeColor(int tier) {
        if (this.boxId != null) {
            BoxDefinition def = BoxRegistry.get(this.boxId);
            if (def != null) {
                List<GradeGroup> groups = def.grades();
                for (int gi = 0; gi < groups.size(); gi++) {
                    if (BoxGrades.levelAt(groups.size(), gi) == tier) {
                        return groups.get(gi).color();
                    }
                }
            }
        }
        return ColorTools.colorItems(tier);
    }

    private List<FormattedCharSequence> collectLoreRows() {
        List<FormattedCharSequence> rows = new ArrayList<>();
        if (openItem.isEmpty() || !openItem.hasTag()) {
            return rows;
        }
        CompoundTag tag = openItem.getTag();
        if (tag == null || !tag.contains("display", Tag.TAG_COMPOUND)) {
            return rows;
        }
        CompoundTag display = tag.getCompound("display");
        if (!display.contains("Lore", Tag.TAG_LIST)) {
            return rows;
        }
        ListTag lore = display.getList("Lore", Tag.TAG_STRING);
        for (int i = 0; i < lore.size() && rows.size() < MAX_LORE_ROWS; i++) {
            String raw = lore.getString(i);
            Component line;
            try {
                line = Component.Serializer.fromJson(raw);
            } catch (Exception e) {
                line = null;
            }
            if (line == null) {
                line = Component.literal(raw);
            }
            rows.add(line.getVisualOrderText());
        }
        return rows;
    }

    /** CS2-style flavour text block: lore lines centred just above the
     *  bottom divider (drawn before the panels, so an open wear/enchant
     *  card covers it the same way it covers the model). Rows keep their
     *  tooltip styling — drawn via the styled drawString like the enchant
     *  card, no flattening. */
    /** Builds the lower text block: examine-text lines resolved from the
     *  text config namespace first, the item's own lore appended as white
     *  lines (CS2 stacks the flavour text last). Long lines word-wrap at
     *  the region width via the vanilla splitter. */
    private void collectTextRows() {
        List<TextRow> rows = new ArrayList<>();
        String itemId = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(openItem.getItem()).toString();
        java.util.Set<String> tags = new java.util.HashSet<>();
        openItem.getItem().builtInRegistryHolder().tags()
                .forEach(tk -> tags.add(tk.location().toString()));
        String boxKey = this.boxId == null ? null : this.boxId.toString();
        for (TextLine line : TextBlocksRegistry.resolve(itemId, tags, boxKey, this.grade)) {
            net.minecraft.network.chat.TextColor color =
                    net.minecraft.network.chat.TextColor.fromRgb(line.style().argb());
            net.minecraft.network.chat.Style style = net.minecraft.network.chat.Style.EMPTY
                    .withColor(color)
                    .withBold(line.style().bold())
                    .withItalic(line.style().italic());
            net.minecraft.network.chat.MutableComponent comp =
                    Component.literal(line.text()).withStyle(style);
            for (FormattedCharSequence part : this.font.split(comp, (int) (textRegionWidth() / line.style().scale()))) {
                rows.add(new TextRow(part, line.style().argb(), line.style().scale()));
            }
        }
        // lore: appended unwrapped, as the old centred block drew them
        for (FormattedCharSequence seq : collectLoreRows()) {
            rows.add(new TextRow(seq, 0xFFE8E8E8, 0.8F));
        }
        int total = 0;
        for (TextRow row : rows) {
            total += rowHeight(row);
        }
        this.textRows = rows;
        this.textRowsHeight = total;
    }

    private static int rowHeight(TextRow row) {
        return Math.max(9, Math.round(12 * row.scale()));
    }

    private void ensureTextRows() {
        if (this.textRows == null) {
            collectTextRows();
        }
    }

    /** True once the text block has rows (drives the model-square clamp). */
    private boolean hasTextBlock() {
        ensureTextRows();
        return !this.textRows.isEmpty();
    }

    private int textRegionWidth() {
        return this.width * 50 / 100;
    }

    /** Top of the free band the text block may use: right below the model
     *  square (which {@link #showcaseSquareSize} clamps while rows exist). */
    private int textRegionTop() {
        return showcasePixelY() + showcaseSquareSize() + 8;
    }

    private int textDividerY() {
        return LookLayout.dividerY(this.height);
    }

    private int textMaxScroll() {
        ensureTextRows();
        return Math.max(0, this.textRowsHeight - (textDividerY() - 8 - textRegionTop()));
    }

    private boolean inTextRegion(double mouseX, double mouseY) {
        int x0 = this.width * 25 / 100;
        int top = textRegionTop();
        return mouseX >= x0 && mouseX < x0 + textRegionWidth()
                && mouseY >= top && mouseY < textDividerY() - 8;
    }

    /** Cap for the model square while the text block is showing: its bottom
     *  must leave the 74%H line free (fixed-top squares clamp directly;
     *  band-centred squares grow half their size past centre). */
    private int textMaxSquareSize() {
        // Absolute-pixel geometry (works at any logical height): the square's
        // bottom must leave a 24px text band above the divider. Percentage
        // caps lose to previewTextureSize's 144px floor in low-res windows,
        // where the square otherwise eats the whole band.
        int limit = textDividerY() - 32;
        if (this.personMode) {
            return Math.max(64, 2 * (limit - Math.round(this.height * 52F / 100F)));
        }
        return Math.max(64, 2 * limit - Math.round(this.height * 110F / 100F));
    }

    /** Applies the text-block clamp to a computed model square. */
    private int clampTextSquare(int size) {
        return hasTextBlock() ? Math.min(size, textMaxSquareSize()) : size;
    }

    /** CS2 examine text block: left-aligned under the model — resolved
     *  examine-text lines first (blue mechanic / orange value / white
     *  flavour), the item's own lore appended as white lines. Scrolls when
     *  the rows exceed the band between the model and the divider; drawn
     *  before the panels so an open wear/enchant card covers it. */
    private void renderTextBlock(GuiGraphics recv) {
        if (openItem.isEmpty()) return;
        ensureTextRows();
        if (this.textRows.isEmpty()) return;
        int alpha = (int) (0xFF * LookLayout.enterEase(this.screenTicks)) & 0xFF;
        int x0 = this.width * 25 / 100;
        int regionTop = textRegionTop();
        int regionBottom = textDividerY() - 8;
        int regionH = Math.max(12, regionBottom - regionTop);
        int maxScroll = Math.max(0, this.textRowsHeight - regionH);
        // Rubber band: the wheel may push the target past either end; the
        // target itself springs back each frame while the drawn offset
        // chases it, so the content tugs at the edge and settles inside.
        if (this.textScrollTgt < 0F) {
            this.textScrollTgt += -this.textScrollTgt * 0.14F;
        } else if (this.textScrollTgt > maxScroll) {
            this.textScrollTgt += (maxScroll - this.textScrollTgt) * 0.14F;
        }
        this.textScroll += (this.textScrollTgt - this.textScroll) * 0.42F;
        if (Math.abs(this.textScrollTgt - this.textScroll) < 0.5F) {
            this.textScroll = this.textScrollTgt;
        }
        AnimRenderOps.scissor(recv, x0, regionTop, textRegionWidth(), regionH);
        // Sub-pixel glide: rows ride the unrounded offset so motion stays
        // continuous instead of stepping whole pixels (drawString keeps the
        // pose fraction).
        float y = regionTop + 4 - this.textScroll;
        for (TextRow row : this.textRows) {
            int rh = rowHeight(row);
            if (y + rh > regionTop && y < regionBottom) {
                RenderFontTool.drawString(recv, this.font, row.seq(), x0, y, 0, 0,
                        row.scale(), (alpha << 24) | (row.argb() & 0xFFFFFF));
            }
            y += rh;
        }
        AnimRenderOps.scissorDisable(recv);
        // CS2-style hairline scrollbar when the rows overflow the band
        if (maxScroll > 0) {
            int trackH = regionH - 2;
            int thumbH = Math.max(12, (int) (trackH * (float) regionH / this.textRowsHeight));
            float frac = Math.max(0F, Math.min(1F, this.textScroll / maxScroll));
            int thumbY = regionTop + 1 + (int) ((trackH - thumbH) * frac);
            int barX = x0 + textRegionWidth() - 3;
            AnimRenderOps.fill(recv, barX, regionTop + 1, barX + 2, regionTop + 1 + trackH, 0x40FFFFFF);
            AnimRenderOps.fill(recv, barX, thumbY, barX + 2, thumbY + thumbH, 0x90FFFFFF);
        }
    }

    /** Odds line for the more panel ("Odds: 5.0%"), or null when the source
     *  box is unknown, hides odds, or cannot roll this item. */
    private String oddsLine() {
        if (this.boxId == null || this.grade < 1) {
            return null;
        }
        BoxDefinition def = BoxRegistry.get(this.boxId);
        if (def == null || def.hideOdds()) {
            return null;
        }
        List<GradeGroup> groups = def.grades();
        GradeGroup group = null;
        for (int gi = 0; gi < groups.size(); gi++) {
            if (BoxGrades.levelAt(groups.size(), gi) == this.grade) {
                group = groups.get(gi);
                break;
            }
        }
        if (group == null) {
            return null;
        }
        double gradeChance = BoxOdds.gradeChance(def.getWeightArray(), this.grade);
        int itemIdx = group.items().indexOf(this.openItem);
        double chance = itemIdx >= 0
                ? BoxOdds.itemChance(gradeChance, group.itemWeightAt(itemIdx),
                        group.items().size(), group.positiveItemWeightSum())
                : BoxOdds.itemChance(gradeChance, group.items().size());
        if (chance <= 0) {
            return null;
        }
        return I18n.get("gui.csgobox.csgo_box.odds_line", BoxOdds.percent(chance));
    }

    /** True when the more button has something to show: enchantments or a
     *  computable drop chance (grid-inspect entries carry the source box). */
    private boolean hasMoreDetails() {
        if (this.enchantRows == null) {
            this.enchantRows = collectEnchantRows();
        }
        return !this.enchantRows.isEmpty() || oddsLine() != null;
    }

    private List<FormattedCharSequence> collectEnchantRows() {
        List<FormattedCharSequence> rows = new ArrayList<>();
        for (Map.Entry<Enchantment, Integer> entry : EnchantmentHelper.getEnchantments(openItem).entrySet()) {
            rows.add(entry.getKey().getFullname(entry.getValue()).getVisualOrderText());
        }
        return rows;
    }

    /** True when the inspected item carries at least one enchantment; the
     *  more button only opens the panel then (enchanted books count — their
     *  stored enchantments come through the same getter). */
    private boolean hasEnchantments() {
        return !openItem.isEmpty() && !EnchantmentHelper.getEnchantments(openItem).isEmpty();
    }


    private void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (openItem.isEmpty()) return;
        // CS2-style browse chrome: header line, side arrows, neighbour peeks.
        if (isBrowsing()) {
            FormattedCharSequence header = browseHeader();
            float headerW = this.font.width(header) * 0.7F;
            RenderFontTool.drawString(guiGraphics, this.font, header,
                    (this.width - headerW) / 2.0F, this.height * 1.5F / 100F, 0, 0, 0.7F, 0xFFCCCCCC);

            int[] prevRect = browseArrowRect(-1);
            int[] nextRect = browseArrowRect(1);
            boolean prevHover = mouseX >= prevRect[0] && mouseX <= prevRect[2]
                    && mouseY >= prevRect[1] && mouseY <= prevRect[3];
            boolean nextHover = mouseX >= nextRect[0] && mouseX <= nextRect[2]
                    && mouseY >= nextRect[1] && mouseY <= nextRect[3];
            RenderFontTool.drawString(guiGraphics, this.font,
                    Component.literal("<").getVisualOrderText(),
                    prevRect[0] + 14, prevRect[1] + 2, 0, 0, 2.2F,
                    prevHover ? 0xFFFFFFFF : 0xFFB0B0B0);
            RenderFontTool.drawString(guiGraphics, this.font,
                    Component.literal(">").getVisualOrderText(),
                    nextRect[0] + 14, nextRect[1] + 2, 0, 0, 2.2F,
                    nextHover ? 0xFFFFFFFF : 0xFFB0B0B0);

            // Neighbour peeks: name + rarity-coloured dot beside each arrow.
            {
                ItemStack prevItem = this.browseItems.get((this.browseIndex - 1 + this.browseItems.size()) % this.browseItems.size());
                Component prevName = prevItem.getItem().getName(prevItem);
                float peekW = this.font.width(prevName.getVisualOrderText()) * 0.6F;
                float peekX = prevRect[0];
                float peekY = prevRect[3] + 6;
                RenderFontTool.drawString(guiGraphics, this.font, prevName.getVisualOrderText(),
                        peekX, peekY, 0, 0, 0.6F, 0xFFAAAAAA);
                AnimRenderOps.fill(guiGraphics, (int) (peekX + peekW + 4), (int) peekY + 2,
                        (int) (peekX + peekW + 8), (int) peekY + 6,
                        0xFF000000 | (gradeColor(this.browseGrades.get((this.browseIndex - 1 + this.browseItems.size()) % this.browseItems.size())) & 0xFFFFFF));
            }
            {
                ItemStack nextItem = this.browseItems.get((this.browseIndex + 1) % this.browseItems.size());
                Component nextName = nextItem.getItem().getName(nextItem);
                float peekW = this.font.width(nextName.getVisualOrderText()) * 0.6F;
                float peekX = nextRect[2] - peekW - 10;
                float peekY = nextRect[3] + 6;
                RenderFontTool.drawString(guiGraphics, this.font, nextName.getVisualOrderText(),
                        peekX, peekY, 0, 0, 0.6F, 0xFFAAAAAA);
                AnimRenderOps.fill(guiGraphics, (int) (peekX + peekW + 4), (int) peekY + 2,
                        (int) (peekX + peekW + 8), (int) peekY + 6,
                        0xFF000000 | (gradeColor(this.browseGrades.get((this.browseIndex + 1) % this.browseItems.size())) & 0xFFFFFF));
            }
        }

        Style style = Style.EMPTY.withBold(true);
        int titleMaxWidth = Math.round(this.width * 54F / 100F);
        // Short-window guard: the gap to the subtitle is proportional
        // (5.5%H) but the 1.6F title font is not - shrink the scale on
        // low logical heights so the subtitle stays clear (full 1.6F
        // on taller pages).
        float titleScale = Math.min(1.6F,
                (this.height * 5.5F / 100F - 3F) / this.font.lineHeight);
        float titleX = centeredTextX(openItem.getItem().getName(openItem).getString(), titleScale, titleMaxWidth);
        RenderFontTool.drawStringClamped(guiGraphics, this.font, openItem.getItem().getName(openItem),
                titleX, this.height * 5F / 100F, 0, 0, titleScale,
                titleMaxWidth, 0xFFFFFFFF);
        // CS2 subtitle: source box over the grade tier, centred under the title.
        Component gradeName = grade >= 1 && grade <= 5
                ? Component.translatable("gui.csgobox.csgo_box.grade" + grade)
                : Component.translatable("gui.csgobox.csgo_box.grade_n", grade);
        String boxLabel = subtitleBoxLabel();
        Component subtitle = boxLabel != null
                ? Component.literal(boxLabel + " · " + gradeName.getString()) : gradeName;
        float subtitleX = centeredTextX(subtitle.getString(), 0.8F, Math.round(this.width * 54F / 100F));
        renderText(guiGraphics, subtitle.getVisualOrderText(),
                subtitleX, this.height * 10.5F / 100F, 0.8F, 0xFFCCCCCC);
        // Button text colour tracks the panel painted in renderBg: hovered
        // button -> textColorHover, otherwise -> textColor. The previous
        // implementation used a constant white that clashed with the warm
        // danger fill.
        int bx = backButtonX();
        int by = backButtonY();
        int bw = backButtonWidth();
        int bh = LookLayout.backButtonHeight(this.height);
        boolean backHover = ButtonPalette.isInside(mouseX, mouseY, bx, by, bw, bh);
        int backText = backHover ? ButtonPalette.DANGER.textColorHover() : ButtonPalette.DANGER.textColor();
        renderCenteredText(guiGraphics,
                Component.translatable("gui.csgobox.csgo_box.close").withStyle(style).getVisualOrderText(),
                bx, by, bw, bh, 0.8F, backText);
    }

    private void renderText(GuiGraphics guiGraphics, FormattedCharSequence text, float x, float y, float scale) {
        renderText(guiGraphics, text, x, y, scale, 0xFFFFFFFF);
    }

    private void renderText(GuiGraphics guiGraphics, FormattedCharSequence text, float x, float y,
                            float scale, int color) {
        RenderFontTool.drawString(guiGraphics, this.font, text, x, y, 0, 0, scale, color);
    }

    private float centeredTextX(String text, float scale, int maxWidth) {
        float renderedWidth = Math.min(this.font.width(text) * scale, maxWidth);
        return (this.width - renderedWidth) / 2.0F;
    }

    private void renderCenteredText(GuiGraphics guiGraphics, FormattedCharSequence text,
                                    int x, int y, int w, int h, float scale, int color) {
        float textX = x + (w - this.font.width(text) * scale) / 2.0F;
        float textY = y + (h - this.font.lineHeight * scale) / 2.0F + 1;
        RenderFontTool.drawString(guiGraphics, this.font, text, textX, textY, 0, 0, scale, color);
    }

    /** Preview frame: big and centred for person mode (CS2 agent-inspect
     *  style); otherwise the normal item square. */
    private int showcaseSquareSize() {
        if (this.personMode) {
            // The entity fit chain adds SBW_FIT_BOOST (1.3): the drawn body
            // lands ~1.07x the square, so a 56%H square means a ~60%H figure.
            return clampTextSquare(Math.min(this.height * 56 / 100, this.width * 40 / 100));
        }
        return clampTextSquare(previewTextureSize());
    }

    private int showcasePixelX() {
        return (this.width - showcaseSquareSize()) / 2;
    }

    private int showcasePixelY() {
        return this.personMode
                ? Math.round(this.height * 52F / 100F) - showcaseSquareSize() / 2
                : previewPixelY();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        // EF battle inspect: the widget handles its own camera drag inside
        // its rect; the item drag stays parked while it owns the preview.
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseDragged(mouseX, mouseY, button, dragX, dragY)) {
            return true;
        }
        // Match the actual rendered crate rectangle (centred horizontally
        // and vertically inside the 16%–92% container). The previous code
        // used width*37% + frameWidth as the centre of an upper-left
        // rectangle, which no longer matched the centred draw site.
        int size = showcaseSquareSize();
        int x = showcasePixelX();
        int y = showcasePixelY();
        boolean isInRange = mouseX >= x && mouseX <= x + size
                && mouseY >= y && mouseY <= y + size;
        if (button == 0 && isInRange && !this.personMode) {
            this.itemDrag.accumulate(dragX, dragY);
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        // EF battle inspect: let the widget finish its own camera drags.
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseReleased(mouseX, mouseY, button)) {
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        // The open agent panel owns the wheel above the toolbar (long
        // server player lists scroll); while open it is consumed.
        if (this.agentDropdownOpen && scrollY != 0) {
            int[] panel = this.agentPanelRect();
            if (ButtonPalette.isInside(mouseX, mouseY, panel[0], panel[1], panel[2], panel[3])) {
                int rows = (panel[3] - AGENT_ROW_PAD_Y * 2) / this.agentRowHeight();
                int maxScroll = Math.max(0, this.agentEntryCount() - rows);
                if (maxScroll > 0) {
                    this.agentDropdownScroll = Math.max(0, Math.min(maxScroll,
                            this.agentDropdownScroll + (scrollY > 0 ? -1 : 1)));
                }
                return true;
            }
        }

        // EF battle inspect zoom lives inside the widget; outside stays vanilla.
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseScrolled(mouseX, mouseY, scrollY)) {
            return true;
        }
        // CS2 examine text block: the wheel belongs to the description
        // region whenever the cursor is over it (scrolls when it overflows,
        // is consumed otherwise); elsewhere the wheel is not consumed.
        if (scrollY != 0 && inTextRegion(mouseX, mouseY)) {
            int max = textMaxScroll();
            if (max > 0) {
                this.textScrollTgt = Math.max(-TEXT_OVERSCROLL,
                        Math.min((float) max + TEXT_OVERSCROLL,
                                this.textScrollTgt - (float) (scrollY * 30)));
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {

        // Agent dropdown (person mode): a row click picks the character,
        // and the first click anywhere else only closes the panel — the
        // open dropdown owns the whole screen like the other CS2 menus.
        if (this.agentDropdownOpen && button == 0) {
            int[] panel = this.agentPanelRect();
            if (ButtonPalette.isInside(mouseX, mouseY, panel[0], panel[1], panel[2], panel[3])) {
                int rows = (panel[3] - AGENT_ROW_PAD_Y * 2) / this.agentRowHeight();
                int row = (int) ((mouseY - panel[1] - AGENT_ROW_PAD_Y) / this.agentRowHeight());
                if (row >= 0 && row < rows) {
                    this.agentApply(row + this.agentDropdownScroll);
                }
                this.agentDropdownOpen = false;
                return true;
            }
            this.agentDropdownOpen = false;
            return true;
        }
        if (button == 0 && this.agentRowVisible()) {
            int[] chevron = this.agentChevronRect();
            if (ButtonPalette.isInside(mouseX, mouseY, chevron[0], chevron[1], chevron[2], chevron[3])) {
                this.agentDropdownOpen = !this.agentDropdownOpen;
                this.agentDropdownScroll = 0;
                return true;
            }
        }

        // Browse arrows: previous / next item in the box's content list.
        if (isBrowsing() && button == 0) {
            int[] prevRect = browseArrowRect(-1);
            int[] nextRect = browseArrowRect(1);
            if (mouseX >= prevRect[0] && mouseX <= prevRect[2] && mouseY >= prevRect[1] && mouseY <= prevRect[3]) {
                switchTo((this.browseIndex - 1 + this.browseItems.size()) % this.browseItems.size());
                return true;
            }
            if (mouseX >= nextRect[0] && mouseX <= nextRect[2] && mouseY >= nextRect[1] && mouseY <= nextRect[3]) {
                switchTo((this.browseIndex + 1) % this.browseItems.size());
                return true;
            }
        }
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        int btnX = backButtonX();
        int btnY = backButtonY();
        int btnW = backButtonWidth();
        int btnH = LookLayout.backButtonHeight(this.height);
        if (button == 0 && ButtonPalette.isInside(mouseX, mouseY, btnX, btnY, btnW, btnH)) {
            this.onClose();
            return true;
        }
        int infoSize = toolbarButtonSize();
        int inspectX = toolbarButtonX(0);
        int inspectY = toolbarButtonY() + toolbarEnterRise(0);
        if (button == 0 && ButtonPalette.isInside(mouseX, mouseY, inspectX, inspectY, infoSize, infoSize)) {
            // Item tab (CS2): the first button is rigidly bound to the plain
            // item 3D drag preview — it never enters a special mode itself;
            // clicking it only leaves the other modes.
            this.personMode = false;
            this.agentDropdownOpen = false;
            EpicFightInspect.stop(); // EF rides the person button
            return true;
        }
        // First-person inspect (gloves slot, permanent): for TACZ weapons
        // close the GUI and let TACZ play its native first-person inspect
        // behind a transparent input-lock screen; FirstPersonInspectHandler
        // reopens this screen when the animation finishes or the player
        // presses Esc. Every other item plays the plain vanilla hold display
        // (no TACZ needed): the item swapped into the main hand client-side,
        // vanilla renders its natural first-person hold behind the same
        // input-lock screen; if that refuses to start (Epic Fight mode
        // stuck), fall back to the item tab's plain 3D preview (same as the
        // F hotkey).
        if (button == 0 && ButtonPalette.isInside(mouseX, mouseY, toolbarButtonX(1),
                toolbarButtonY() + toolbarEnterRise(1), infoSize, infoSize)) {
            if (firstPersonArmed() && this.minecraft != null
                    && this.minecraft.player != null) {
                this.onClose();
                FirstPersonInspectHandler.start(this.minecraft.player, this.openItem, this.grade,
                        null, null, this.reopenSnapshot());
            } else if (this.minecraft != null && this.minecraft.player != null
                    && FirstPersonInspectHandler.startHandInspect(this.minecraft.player,
                            this.openItem, this.grade, this.reopenSnapshot())) {
                // Hand-inspect session running: the look screen comes back
                // when the animation ends (or on click / Esc).
            } else {
                this.personMode = false;
                this.agentDropdownOpen = false;
                EpicFightInspect.stop();
            }
            return true;
        }
        // Person button: CS2 agent-style inspect of the viewer's own
        // character holding the item. Creature-backed items are excluded —
        // the item tab's 3D preview already renders their entity model.
        int personX = toolbarButtonX(personSlot());
        int personY = toolbarButtonY() + toolbarEnterRise(1);
        if (button == 0 && !AnimRenderOps.hasPreviewMobInstance()
                && ButtonPalette.isInside(mouseX, mouseY, personX, personY, infoSize, infoSize)) {
            // Epic Fight battle inspect rides this button: for EF-inspectable
            // weapons the person button opens the EF-animated version of the
            // character inspect (the viewer's own skin in EF battle pose);
            // everything else keeps the vanilla character preview. Buttons
            // select pages instead of toggling them — a click on the page you
            // are already on keeps it; leave via the item tab or Esc.
            if (EpicFightInspect.availableFor(this.openItem)) {
                if (!EpicFightInspect.isActive()) {
                    this.personMode = false;
                    this.agentDropdownOpen = false;
                    this.toggleEpicFightInspect();
                }
            } else if (!this.personMode) {
                this.personMode = true;
                this.agentDropdownOpen = false;
                this.showInfoPanel = false;
                this.showEnchantPanel = false;
            }
            return true;
        }
        // Wear (ⓘ, slot 2) exists in shipment flows only: the inspect flow
        // (previousScreen set) confirms nothing, so wear stays unviewable.
        if (this.showsShipment()) {
            int infoX = toolbarButtonX(personSlot() + 1);
            int infoY = toolbarButtonY() + toolbarEnterRise(2);
            if (button == 0 && ButtonPalette.isInside(mouseX, mouseY, infoX, infoY, infoSize, infoSize)) {
                this.showInfoPanel = !this.showInfoPanel;
                if (this.showInfoPanel) {
                    this.showEnchantPanel = false;
                }
                return true;
            }
        }
        int stickerSlot = this.showsShipment() ? personSlot() + 2 : personSlot() + 1;
        int stickerX = toolbarButtonX(stickerSlot);
        int stickerY = toolbarButtonY() + toolbarEnterRise(stickerSlot);
        if (button == 0 && ButtonPalette.isInside(mouseX, mouseY, stickerX, stickerY, infoSize, infoSize)) {
            this.sceneryRig.randomize(this.minecraft, this.player);
            return true;
        }
        // More (last slot): enchanted items toggle the enchant panel; the
        // cards are mutually exclusive so the two anchors never overlap.
        int moreSlot = this.showsShipment() ? personSlot() + 3 : personSlot() + 2;
        int moreX = toolbarButtonX(moreSlot);
        int moreY = toolbarButtonY() + toolbarEnterRise(moreSlot);
        if (button == 0 && ButtonPalette.isInside(mouseX, mouseY, moreX, moreY, infoSize, infoSize)) {
            if (this.hasMoreDetails()) {
                this.showEnchantPanel = !this.showEnchantPanel;
                if (this.showEnchantPanel) {
                    this.showInfoPanel = false;
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Screen-open camera mount: the background rides the scenery rig like
     *  the main-menu panorama (continuous slow spin; the position never
     *  changes until a "change scenery" click). */
    @Override
    public void init() {
        super.init();
        AnimRenderOps.clearPreviewMobInstance();
        SlashBladePreview.clearPreviewBlade();
        MaidSlabPreview.clearPreviewPick();
        EpicFightInspect.clear();
        this.sceneryRig.beginPanorama(this.minecraft, this.player);
    }

    /** Toggles the Epic Fight battle inspect: starts their own previewer
     *  widget over the room above the toolbar (figure wearing the player's
     *  skin, holding the weapon) or tears it down again. Reflection failures
     *  leave the screen untouched. */
    private void toggleEpicFightInspect() {
        if (EpicFightInspect.isActive()) {
            EpicFightInspect.stop();
            return;
        }
        ResourceLocation skin = null;
        // 1.20.1: Minecraft.player is already a LocalPlayer (an
        // AbstractClientPlayer); a Java 17 instanceof pattern may not
        // widen, so use the player reference directly.
        if (this.minecraft != null && this.minecraft.player != null
                && this.minecraft.getSkinManager() != null) {
            skin = this.minecraft.getSkinManager()
                    .getInsecureSkinLocation(this.minecraft.player.getGameProfile());
        }
        // The figure takes the whole room above the toolbar instead of the
        // item square: its framing has to hold the weapon's whole swing
        // (see EpicFightInspect). The item square's size is passed along as
        // the size the figure must not exceed — the size it had before.
        EpicFightInspect.start(0, 0, this.width, LookLayout.battleInspectHeight(this.height),
                this.openItem, skin, previewTextureSize());
    }

    /** True while the scenery rig owns the render camera (panorama mount);
     *  read by the render-cancel handler in the event package. */
    public boolean isSceneryRigMounted() {
        return this.sceneryRig.mounted();
    }

    /** CS2 inspect hotkeys: F = inspect (first-person: TACZ native when
     *  armed, else our own hand inspect), Left/Right = browse walk. */
    private boolean handleInspectHotkey(int key) {
        if (key == 70) { // F: inspect
            if (firstPersonArmed() && this.minecraft != null && this.minecraft.player != null) {
                this.onClose();
                FirstPersonInspectHandler.start(this.minecraft.player, this.openItem, this.grade,
                        null, null, this.reopenSnapshot());
                return true;
            }
            if (this.minecraft != null && this.minecraft.player != null
                    && FirstPersonInspectHandler.startHandInspect(this.minecraft.player,
                            this.openItem, this.grade, this.reopenSnapshot())) {
                return true;
            }
            // Item tab: leave every other mode for the plain 3D preview.
            this.personMode = false;
            this.agentDropdownOpen = false;
            EpicFightInspect.stop();
            return true;
        }
        if (isBrowsing() && key == 263) { // Left: previous item
            switchTo((this.browseIndex - 1 + this.browseItems.size()) % this.browseItems.size());
            return true;
        }
        if (isBrowsing() && key == 262) { // Right: next item
            switchTo((this.browseIndex + 1) % this.browseItems.size());
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && this.agentDropdownOpen) {
            // Esc first closes the agent dropdown, like CS2.
            this.agentDropdownOpen = false;
            return true;
        }
        if (keyCode == 256) {
            this.onClose();
            return true;
        }
        if (this.handleInspectHotkey(keyCode)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = false;
        }
        if (this.previousScreen != null && this.minecraft != null) {
            this.minecraft.setScreen(this.previousScreen);
        } else {
            super.onClose();
        }
    }

    @Override
    public void removed() {
        // Same protection as onClose(): death/respawn replaces this screen via
        // setScreen() -> Screen.removed(), which would otherwise leave
        // hideGui=true and hide the HUD permanently.
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = false;
        }
        this.sceneryRig.dismount(this.minecraft, this.player);
        InspectAudio.stop();
        this.personMode = false;
        this.agentDropdownOpen = false;
        EpicFightInspect.clear();
        super.removed();
    }

    @Override
    public final void tick() {
        super.tick();
        // Idle showcase spin: once untouched for a beat, keep the model
        // slowly turning (CS2 examine idle); any drag hands control back.
        if (!this.itemDrag.isDragging()) {
            if (++this.idleSpinTicks >= 50) {
                this.itemDrag.spinYaw(0.0085F);
            }
        } else {
            this.idleSpinTicks = 0;
        }
        // CS2 examine entry: one soft UI whoosh as the page settles, plus
        // the item's own inspect audio (SPI / JSON / record) when it has one.
        if (this.screenTicks == 1 && this.player != null) {
            this.player.playSound(ModSounds.TERMINAL_OPEN_UI.get(), 0.6F, 1.0F);
            InspectAudio.play(this.openItem);
        }
        this.screenTicks++;
        this.toolbar.tickGlow();
        if (this.minecraft == null || this.minecraft.player == null) return;
        this.sceneryRig.advance();
        EpicFightInspect.tick();
        if (!this.minecraft.player.isAlive() || this.minecraft.player.isRemoved()) {
            this.onClose();
        }
    }
}
