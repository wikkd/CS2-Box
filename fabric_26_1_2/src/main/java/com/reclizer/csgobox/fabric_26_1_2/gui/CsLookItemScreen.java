package com.reclizer.csgobox.fabric_26_1_2.gui;

import com.reclizer.csgobox.fabric_26_1_2.sounds.ModSounds;
import com.reclizer.csgobox.fabric_26_1_2.utils.ButtonPalette;
import com.reclizer.csgobox.utils.ColorTools;
import com.reclizer.csgobox.box.text.TextBlocksRegistry;
import com.reclizer.csgobox.box.text.TextLine;
import com.reclizer.csgobox.box.text.TextStyle;
import com.reclizer.csgobox.utils.Easing;
import com.reclizer.csgobox.utils.ItemDrag3D;
import com.reclizer.csgobox.fabric_26_1_2.utils.AnimRenderOps;
import com.reclizer.csgobox.fabric_26_1_2.utils.InspectAudio;
import com.reclizer.csgobox.mcshared26.utils.RenderFontTool;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.BoxOdds;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.mcshared26.box.GradeGroup;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import com.reclizer.csgobox.mcshared26.gui.UiBackdrop;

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
    /** Info panel open/close animation: 0 = closed, 1 = open. */
    private float infoPanelAnim = 0F;
    /** Enchant panel visibility, toggled by the more toolbar button; the
     *  button is only armed when the item actually carries enchantments. */
    private boolean showEnchantPanel = false;
    /** Enchant panel open/close animation: 0 = closed, 1 = open. */
    private float enchantPanelAnim = 0F;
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
    private final Identifier boxId;
    private String oddsText;
    /** Browse mode (the CS2-style "inspect items" entry): the box's full
     *  content list with per-item grades and the current index; null =
     *  single inspect (reward / right-click flows). */
    private List<ItemStack> browseItems;
    private List<Integer> browseGrades;
    private int browseIndex = -1;
    /** Box display name for the browse header ("Inspecting <box> i/n"). */
    private Component browseBoxName;
    private final float wearValue;
    private final int patternSeed;
    private final int skinId;
    private final int skinStyleIndex;

    private static final Identifier ICON_INSPECT =
            Identifier.parse("csgobox:textures/gui/toolbar/inspect.png");
    private static final Identifier ICON_PERSON =
            Identifier.parse("csgobox:textures/gui/toolbar/model.png");
    private static final Identifier ICON_INFO =
            Identifier.parse("csgobox:textures/gui/toolbar/info.png");
    private static final Identifier ICON_STICKER =
            Identifier.parse("csgobox:textures/gui/toolbar/sticker.png");
    private static final Identifier ICON_MORE =
            Identifier.parse("csgobox:textures/gui/toolbar/more.png");


    /** Content bounding boxes (px in the 32x32 texture) per toolbar slot,
     *  kept in sync with the artwork: inspect 30x29, info 26x26,
     *  sticker 30x23, more 5x21. One row per layout — the compact layout
     *  holds different icons than shipment at the same slot (sticker is
     *  slot 1 compact but slot 2 shipment), so the layouts cannot share
     *  positional arrays. */
    private static final int[][] SHIPMENT_CONTENT = {{30, 29}, {28, 30}, {26, 26}, {30, 23}, {5, 21}};
    private static final int[][] COMPACT_CONTENT = {{30, 29}, {28, 30}, {30, 23}, {5, 21}};

    /** Tooltip lang keys per toolbar button (shipment toolbar, with wear). */
    private static final String[] TOOLTIP_KEYS = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.info",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };
    /** Tooltip keys for the compact inspect toolbar (no wear button: the
     *  right-click inspect flow confirms nothing about an item's wear). */
    private static final String[] TOOLTIP_KEYS_INSPECT = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };

    /** Toolbar hover state: index of hovered button (-1 = none) and 0..1 glow. */
    private int hoveredButton = -1;
    private float toolbarGlow = 0F;
    private int screenTicks = 0;
    /** Ticks since the last drag input, for the idle spin delay. */
    private int idleSpinTicks;

    /** Decorative finish styles, mirrored in lang (style.custom_paint etc). */
    private static final String[] SKIN_STYLES = {
            "custom_paint", "gunsmith", "patina", "hydrographic", "spray_paint", "anodized"
    };

    /** Random scenery (picture toolbar button): pitch band around the horizon
     *  in degrees; yaw is a full random circle. */
    private static final float SCENERY_PITCH_RANGE_DEG = 30.0F;
    /** Flight duration in client ticks: a slow cinematic glide (instant-replay
     *  style camera move). */
    private static final int SCENERY_GLIDE_TICKS = 60;
    /** Background panorama spin: continuous slow yaw drift while the screen
     *  is open, in degrees per client tick — the vanilla main-menu pace
     *  (PanoramaRenderer adds deltaTicks * panoramaSpeed * 0.1, i.e. 2 deg/s
     *  at the default 100% panorama speed). */
    private static final float SCENERY_SPIN_DEG_PER_TICK = 0.1F;
    /** Mount parking spot: this far in front of the player's face (along the
     *  view direction), so the camera starts outside the head model. */
    private static final double SCENERY_MOUNT_FORWARD = 0.5;
    /** Scenery flight: distance range from the player (blocks) and the
     *  clearance above the surface heightmap the camera parks at. */
    private static final double SCENERY_DIST_MIN = 8.0;
    private static final double SCENERY_DIST_RANGE = 12.0;
    private static final double SCENERY_SURFACE_CLEARANCE = 2.0;
    /** Client-side rig entity id seed (negative: never collides with server
     *  entity ids, which count up from zero). */
    private static int sceneryRigIdCounter;

    /** Scenery camera rig: a client-side-only marker entity the render camera
     *  rides via {@link Minecraft#setCameraEntity} (the vanilla spectator
     *  camera mechanism, no mixins). Markers never render and have no AI, and
     *  the player's own view is never touched. */
    private Entity sceneryRig;
    private Entity sceneryOriginalCamera;
    /** Flight animation state: pose to fly from, target pose, and tick
     *  progress within SCENERY_GLIDE_TICKS (-1 = not flying). */
    private double sceneryFromX;
    private double sceneryFromY;
    private double sceneryFromZ;
    private float sceneryFromYaw;
    private float sceneryFromPitch;
    private double sceneryToX;
    private double sceneryToY;
    private double sceneryToZ;
    private float sceneryToYaw;
    private float sceneryToPitch;
    private int sceneryAnimTick = -1;
    /** Guards the screen-open camera mount so window resizes don't re-mount. */
    private boolean sceneryAutoStarted;
    /** True while we hid the local player model for the panorama mount
     *  (skipped when already invisible, e.g. an invisibility potion). */
    private boolean sceneryPlayerHidden;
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
    private static final Identifier ICON_CHEVRON =
            Identifier.parse("csgobox:textures/gui/toolbar/chevron.png");
    /** True while the agent dropdown panel is expanded above the label. */
    private boolean agentDropdownOpen = false;

    /** Scroll offset (top visible row) of the open panel, so long server
     *  player lists stay inside the screen; reset when the panel opens. */
    private int agentDropdownScroll = 0;

    /** Eased 0..1 squeeze of the agent area (CS2): 0 = compact row, 1 =
     *  the agent label + chevron + divider fully pushed the right-hand
     *  buttons away. See updateAgentShiftEase / agentShiftPx. */
    private float agentShiftEase = 0F;



    /** CS2-style browse entry ("inspect items"): walks the box's whole
     *  content list; the side arrows cycle previous / next. */
    public CsLookItemScreen(List<ItemStack> browseItems, List<Integer> browseGrades, int startIndex,
                            Screen previousScreen, Identifier boxId, Component boxName) {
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
    public CsLookItemScreen(ItemStack item, int grade, Screen previousScreen, Identifier boxId) {
        super(Minecraft.getInstance(), Minecraft.getInstance().font, Component.literal("look_item"));
        this.player = Minecraft.getInstance().player;
        this.openItem = item == null ? ItemStack.EMPTY : item.copy();
        this.grade = grade;
        this.previousScreen = previousScreen;
        this.boxId = boxId;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        if (!this.openItem.isEmpty() && this.openItem.isDamageableItem() && this.openItem.getDamageValue() > 0) {
            int maxDamage = this.openItem.getMaxDamage();
            this.wearValue = maxDamage > 0 ? (float) this.openItem.getDamageValue() / maxDamage : rnd.nextFloat();
        } else {
            this.wearValue = rnd.nextFloat();
        }
        this.patternSeed = rnd.nextInt(1000);
        this.skinId = rnd.nextInt(100, 1301);
        this.skinStyleIndex = rnd.nextInt(SKIN_STYLES.length);
        // Inspect entry is silent: the unboxing chime belongs to the reward flow.
        if (previousScreen == null && this.player != null && !this.openItem.isEmpty()) {
            float vol = 1.0F;
            if (vol > 0) {
                player.playSound(ModSounds.CS_FINSH.get(), vol * 10F, 1F);
            }
        }
    }

    /** True when this screen presents a confirmed shipment (unboxing result
     *  or terminal post-buy showcase): only then is wear viewable — the wear
     *  panel's skin/pattern/wear card is the drop's own generated metadata.
     *  The right-click inspect flow ({@code previousScreen} set) confirms
     *  nothing about an item's wear, so the wear button is hidden there. */
    private boolean showsShipment() {
        return this.previousScreen == null;
    }

    private int backButtonWidth() {
        return Math.max(64, this.width * 7 / 100);
    }

    private int backButtonX() {
        return Math.max(8, this.width - backButtonWidth() - 16);
    }

    private int backButtonY() {
        return this.height - 8 - this.height * 5 / 100;
    }

    private int toolbarButtonSize() {
        return Math.max(17, this.height * 35 / 1000);
    }

    private int toolbarButtonX(int index) {
        int x = Math.max(8, 8 + index * (toolbarButtonSize() * 7 / 5));
        // CS2 squeeze: person mode expands the agent area between the
        // person button and the wear/sticker/more cluster (no gloves slot on this line: the person button sits at slot 1) —
        // slots right of it ride the expand ease (see renderAgentRow).
        if (index > 1) {
            x += this.agentShiftPx();
        }
        return x;
    }

    private int toolbarButtonY() {
        return this.height - 8 - toolbarButtonSize();
    }

    private float toolbarEnterEase(int index) {
        float enterT = Math.max(0F, Math.min(1F, (this.screenTicks - index * 0.8F) / 3F));
        return 1F - (1F - enterT) * (1F - enterT);
    }

    private int toolbarEnterRise(int index) {
        return (int) (8F * (1F - toolbarEnterEase(index)));
    }

    /** Enter transition progress: 0 at screen open, 1 after 300ms (6 ticks). */
    private float enterE() {
        return Easing.easeOutCubic(Math.min(1F, this.screenTicks / 6F));
    }

    private String wearTierKey() {
        float w = this.wearValue;
        if (w < 0.07F) return "gui.csgobox.csgo_box.wear_fn";
        if (w < 0.15F) return "gui.csgobox.csgo_box.wear_mw";
        if (w < 0.38F) return "gui.csgobox.csgo_box.wear_ft";
        if (w < 0.45F) return "gui.csgobox.csgo_box.wear_ww";
        return "gui.csgobox.csgo_box.wear_bs";
    }

    private String formatWear() {
        return String.format(Locale.ROOT, "%.9f", this.wearValue);
    }

    // Preview geometry shared by renderBg (positions the PIP render state)
    // and mouseDragged (keeps the drag-detection rectangle in lock-step with
    // what the user actually sees). Mirrors CsboxScreen's helper trio so the
    // result screen and the box-opening screen render the same held item at
    // the same on-screen pixel size.
    private int previewTextureSize() {
        int containerTop = this.height * 22 / 100;
        int containerBottom = this.height * 88 / 100;
        int containerHeight = containerBottom - containerTop;
        // The PIP target/scissor hard-clips at this square and the 0.82 rest
        // fit leaves only ~1.22 spans of room — a diagonally dragged model
        // projects up to ~1.4+ spans and its extremities got cut (2026-11-28
        // "display area too small"). 88% of the container band gives the
        // rotated model that headroom while the square still stays inside
        // the grade bar / divider band.
        return Math.max(144, Math.min(this.width * 34 / 100, containerHeight * 88 / 100));
    }

    private int previewPixelX() {
        return (this.width - previewTextureSize()) / 2;
    }

    private int previewPixelY() {
        // Container = vertical band between the grade bar and the divider
        // above the button. Centre the crate within it so the result focus
        // sits in the visual middle of the screen.
        int containerTop = this.height * 22 / 100;
        int containerBottom = this.height * 88 / 100;
        return (containerTop + containerBottom - previewTextureSize()) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTicks);
        this.itemDrag.tick();
        renderLookBackground(guiGraphics);
        // renderBg before renderLabels: button rectangle must be drawn first,
        // then the centered button text on top. Reversed order (the previous
        // behaviour) caused the text to be hidden behind the rectangle.
        // Title (y=5%) and grade label (y=11%) sit in their own band, so
        // swapping the two render calls has no other z-order side-effects.
        renderBg(guiGraphics, mouseX, mouseY);
        renderLabels(guiGraphics, mouseX, mouseY);
    }

    private void renderLookBackground(GuiGraphicsExtractor guiGraphics) {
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
        var pose = guiGraphics.pose();
        pose.pushMatrix();
        pose.translate(0, this.height);
        pose.rotate(-(float) Math.PI / 2);
        AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.height, sideBand, edge, 0);
        pose.popMatrix();
        pose.pushMatrix();
        pose.translate(this.width, 0);
        pose.rotate((float) Math.PI / 2);
        AnimRenderOps.fillGradient(guiGraphics, 0, 0, this.height, sideBand, edge, 0);
        pose.popMatrix();
    }

    private void renderBg(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
        if (this.minecraft != null) {
            this.minecraft.options.hideGui = true;
        }
        if (openItem.isEmpty()) return;

        // Enter transition: the strip screen's dark backdrop fades out while
        // the item scales up from 0.9 to 1.0 over 300ms (6 ticks).
        int fadeAlpha = (int) (0xFF * (1F - enterE())) & 0xFF;
        if (fadeAlpha > 0) {
            AnimRenderOps.fill(guiGraphics, 0, 0, this.width, this.height,
                    (fadeAlpha << 24) | 0x000000);
        }

        float scale = (showcaseSquareSize() / 16F) * (0.9F + 0.1F * enterE());
        int dividerY = this.height - 18 - toolbarButtonSize();
        AnimRenderOps.fill(guiGraphics, this.width * 25 / 100, dividerY,
                this.width * 75 / 100, dividerY + 1, 0xFFD3D3D3);
        renderGradeBar(guiGraphics);
        // Centre the result preview in the available band; mouseDragged below
        // uses the same showcase square so drag-detection matches what
        // the user sees.
        if (this.personMode) {
            // CS2 agent-style: the viewer's own character holding the item,
            // posture following the cursor (vanilla-inventory style).
            AnimRenderOps.renderPersonHeldPreview(guiGraphics, openItem, this.player,
                    showcasePixelX(), showcasePixelY(), mouseX, mouseY, scale);
        } else {
            AnimRenderOps.renderItem3DUnclipped(guiGraphics, openItem, this.player,
                    showcasePixelX(), showcasePixelY(),
                    this.itemDrag.rotation(), scale);
        }

        renderTextBlock(guiGraphics);

        int btnX = backButtonX();
        int btnY = backButtonY();
        int btnW = backButtonWidth();
        int btnH = this.height * 5 / 100;
        boolean hoverButton = ButtonPalette.isInside(mouseX, mouseY, btnX, btnY, btnW, btnH);
        ButtonPalette.drawButton(guiGraphics, ButtonPalette.DANGER, btnX, btnY, btnW, btnH, hoverButton);

        renderInfoPanel(guiGraphics);
        renderEnchantPanel(guiGraphics);
        updateAgentShiftEase();
        renderToolbar(guiGraphics, mouseX, mouseY);
        renderAgentRow(guiGraphics, mouseX, mouseY);
        renderAgentPanel(guiGraphics, mouseX, mouseY);
    }

    private void renderToolbar(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
        int size = toolbarButtonSize();
        int y = toolbarButtonY();
        float anim = this.infoPanelAnim;
        // The wear (ⓘ) button ships only in shipment flows; the inspect
        // toolbar is compact [inspect, sticker, more] with no dead slot.
        boolean shipment = this.showsShipment();
        Identifier[] icons = shipment
                ? new Identifier[]{ICON_INSPECT, ICON_PERSON, ICON_INFO, ICON_STICKER, ICON_MORE}
                : new Identifier[]{ICON_INSPECT, ICON_PERSON, ICON_STICKER, ICON_MORE};
        String[] tooltips = shipment ? TOOLTIP_KEYS : TOOLTIP_KEYS_INSPECT;
        int[][] contents = shipment ? SHIPMENT_CONTENT : COMPACT_CONTENT;
        this.hoveredButton = -1;
        for (int i = 0; i < icons.length; i++) {
            int x = toolbarButtonX(i);
            int by = y + toolbarEnterRise(i);
            int alpha = (int) (0xFF * toolbarEnterEase(i));

            boolean hover = ButtonPalette.isInside(mouseX, mouseY, x, by, size, size);
            if (hover) {
                this.hoveredButton = i;
            }
            // Inspect (index 0) owns the default mode and keeps the white
            // square unless person mode takes it.
            boolean active = (i == 0 && !this.personMode) || (i == 1 && this.personMode)
                    || (i == 2 && shipment && this.showInfoPanel)
                    || (i == icons.length - 1 && this.showEnchantPanel);
            if (hover && !active) {
                AnimRenderOps.fill(guiGraphics, x, by, x + size, by + size,
                        (((alpha * 0x26) >> 8) << 24) | 0xFFFFFF);
            }
            if (active) {
                AnimRenderOps.fill(guiGraphics, x, by, x + size, by + size, (alpha << 24) | 0xFFFFFF);
            }
            int iconSize = Math.max(12, Math.min(64, size * 3 / 4));
            int maxEdge = Math.max(contents[i][0], contents[i][1]);
            int screenW = iconSize * contents[i][0] / maxEdge;
            int screenH = iconSize * contents[i][1] / maxEdge;
            int iconX = x + (size - screenW) / 2;
            int iconY = by + (size - screenH) / 2;
            int u = (32 - contents[i][0]) / 2;
            int v = (32 - contents[i][1]) / 2;
            int iconColor;
            if (active) {
                iconColor = 0xFF1D1D22; // dark icon knocked out of the white square
            } else {
                float b = i == this.hoveredButton ? 1F : 0.9F;
                iconColor = 0xFF000000 | ((int) (0xFF * b) << 16) | ((int) (0xFF * b) << 8) | (int) (0xFF * b);
            }
            iconColor = (alpha << 24) | (iconColor & 0xFFFFFF);
            AnimRenderOps.blitTextured(guiGraphics, icons[i],
                iconX, iconY, screenW, screenH, u, v,
                contents[i][0], contents[i][1], 32, 32, iconColor);
        }
        renderToolbarTooltip(guiGraphics, mouseX, mouseY, tooltips);
    }


    private void renderToolbarTooltip(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, String[] tooltips) {
        if (this.hoveredButton < 0 || this.toolbarGlow < 0.05F) return;
        int size = toolbarButtonSize();
        int x = toolbarButtonX(this.hoveredButton);
        int y = toolbarButtonY() + toolbarEnterRise(this.hoveredButton);
        int textW = this.font.width(Component.translatable(tooltips[this.hoveredButton]).getVisualOrderText());
        int tooltipW = (int) (textW * 0.7F) + 8;
        int tooltipH = (int) (this.font.lineHeight * 0.7F) + 4;
        int tipX = x + (size - tooltipW) / 2;
        int tipY = y - tooltipH - 6;
        tipX = Math.max(2, Math.min(tipX, this.width - tooltipW - 2));
        tipY = Math.max(2, tipY);
        int alpha = (int) (0xCC * this.toolbarGlow * toolbarEnterEase(this.hoveredButton));
        AnimRenderOps.fill(guiGraphics, tipX, tipY, tipX + tooltipW, tipY + tooltipH, (alpha << 24) | 0x101014);
        int textAlpha = (int) (0xFF * this.toolbarGlow * toolbarEnterEase(this.hoveredButton));
        renderText(guiGraphics,
                Component.translatable(tooltips[this.hoveredButton]).getVisualOrderText(),
                tipX + 4, tipY + 2, 0.7F, (textAlpha << 24) | 0xCCCCCC);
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
     *  shows: person mode on. */
    private boolean agentRowVisible() {
        return this.personMode;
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
                if (players.get(i).getProfile().id().equals(picked)) {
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
                if (!info.getProfile().id().equals(self)) {
                    players.add(info);
                }
            }
            players.sort(Comparator.comparing(
                    info -> info.getProfile().name().toLowerCase(Locale.ROOT)));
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
            return Component.literal(players.get(i).getProfile().name());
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
        AnimRenderOps.setPersonPreviewPlayer(info.getProfile().id(),
                info.getProfile().name(), info.getSkin());
    }

    /** CS2 agent row: the label opens the agent area right of the person
     *  button (slot 1 — no gloves slot on this line); the chevron and the
     *  vertical divider close it (the area squeezes the wear/sticker/more
     *  buttons rightward as it expands). */
    private int agentLabelX() {
        return toolbarButtonX(1) + toolbarButtonSize() + toolbarButtonSize() * 2 / 5;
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

    private void renderAgentRow(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
        if (!this.agentRowVisible() && this.agentShiftEase <= 0.02F) {
            return;
        }
        int alpha = (int) (0xFF * toolbarEnterEase(this.showsShipment() ? 4 : 3) * this.agentShiftEase) & 0xFF;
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

    private void renderAgentPanel(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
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

    private void renderInfoPanel(GuiGraphicsExtractor guiGraphics) {
        if (this.infoPanelAnim < 0.02F || openItem.isEmpty()) return;
        float anim = this.infoPanelAnim;
        int textAlpha = (int) (0xFF * anim) & 0xFF;
        int cardAlpha = (int) (0xE0 * anim) & 0xFF;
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
                Component.translatable("gui.csgobox.csgo_box.style." + SKIN_STYLES[this.skinStyleIndex]),
                Component.literal(String.valueOf(this.skinId)),
                Component.literal(String.valueOf(this.patternSeed)),
                Component.literal(formatWear()),
                Component.translatable(wearTierKey())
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
        int anchorX = toolbarButtonX(2) + toolbarButtonSize() / 2;
        int cardX = anchorX - cardW / 2;
        cardX = Math.max(2, Math.min(cardX, this.width - cardW - 2));
        int cardBottom = toolbarButtonY() - 8;
        int cardY = cardBottom - cardH + Math.round(8F * (1F - anim));
        renderRoundedRect(guiGraphics, cardX, cardY, cardW, cardH, 4, (cardAlpha << 24) | 0x101014);
        int textY = cardY + padY;
        for (int i = 0; i < labelKeys.length; i++) {
            drawInfoRow(guiGraphics, cardX + padX, cardX + cardW - padX, textY + i * rowH, scale,
                    labelKeys[i], valueTexts[i], textAlpha);
        }
    }

    private void renderRoundedRect(GuiGraphicsExtractor guiGraphics, int x, int y, int w, int h, int r, int color) {
        for (int dy = 0; dy < h; dy++) {
            int cut = 0;
            if (dy < r) {
                cut = r - (int) Math.sqrt((double) (r * r - (r - 1 - dy) * (r - 1 - dy)));
            } else if (dy > h - r - 1) {
                int t = h - 1 - dy;
                cut = r - (int) Math.sqrt((double) (r * r - (r - 1 - t) * (r - 1 - t)));
            }
            AnimRenderOps.fill(guiGraphics, x + cut, y + dy, x + w - cut, y + dy + 1, color);
        }
    }

    private void drawInfoRow(GuiGraphicsExtractor guiGraphics, int labelX, int valueRight, int y, float scale,
                             String labelKey, Component value, int textAlpha) {
        renderText(guiGraphics, Component.translatable(labelKey).getVisualOrderText(), labelX, y, scale,
                (textAlpha << 24) | 0x9A9A9A);
        float valueWidth = this.font.width(value.getVisualOrderText()) * scale;
        RenderFontTool.drawString(guiGraphics, this.font, value.getVisualOrderText(),
                valueRight - valueWidth, y, 0, 0, scale, (textAlpha << 24) | 0xFFFFFF);
    }

    /** Enchant panel (the more button's card): one row per enchantment, in
     *  the tooltip's own styling — names in their default colour, curses in
     *  red. Anchored above the more button, the same card language as the
     *  wear panel above the info button. */
    private void renderEnchantPanel(GuiGraphicsExtractor guiGraphics) {
        if (this.enchantPanelAnim < 0.02F || openItem.isEmpty()) return;
        float anim = this.enchantPanelAnim;
        if (this.enchantRows == null) {
            this.enchantRows = collectEnchantRows();
        }
        if (this.oddsText == null) {
            this.oddsText = oddsLine();
        }
        int textAlpha = (int) (0xFF * anim) & 0xFF;
        int cardAlpha = (int) (0xE0 * anim) & 0xFF;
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
        int moreSlot = this.showsShipment() ? 4 : 3;
        int anchorX = toolbarButtonX(moreSlot) + toolbarButtonSize() / 2;
        int cardX = anchorX - cardW / 2;
        cardX = Math.max(2, Math.min(cardX, this.width - cardW - 2));
        int cardBottom = toolbarButtonY() - 8;
        int cardY = cardBottom - cardH + Math.round(8F * (1F - anim));
        renderRoundedRect(guiGraphics, cardX, cardY, cardW, cardH, 4, (cardAlpha << 24) | 0x101014);
        int textY = cardY + padY;
        for (FormattedCharSequence row : this.enchantRows) {
            renderText(guiGraphics, row, cardX + padX, textY, scale, (textAlpha << 24) | 0xD8D8D8);
            textY += rowH;
        }
        if (this.oddsText != null) {
            renderText(guiGraphics, Component.literal(this.oddsText).getVisualOrderText(),
                    cardX + padX, textY, scale, (textAlpha << 24) | 0x9A9A9A);
        }
    }

    /** Enchant name rows for the inspected item, one per enchantment in
     *  component order (the order the item tooltip shows them): the item's
     *  own enchantments first, then an enchanted book's stored ones - books
     *  keep their enchantments in a separate component the crafting getter
     *  never reads. */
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
        appendEnchantRows(rows, EnchantmentHelper.getEnchantmentsForCrafting(openItem));
        appendEnchantRows(rows,
                openItem.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY));
        return rows;
    }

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
    private void renderGradeBar(GuiGraphicsExtractor guiGraphics) {
        int alpha = (int) (0xFF * enterE()) & 0xFF;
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

    /** Lore rows in the tooltip's own styling (vanilla gray), capped at
     *  {@link #MAX_LORE_ROWS} so huge lore blocks cannot swamp the model. */
    private List<FormattedCharSequence> collectLoreRows() {
        ItemLore lore = openItem.get(DataComponents.LORE);
        if (lore == null || lore.styledLines().isEmpty()) {
            return List.of();
        }
        List<FormattedCharSequence> rows = new ArrayList<>();
        for (Component line : lore.styledLines()) {
            if (rows.size() >= MAX_LORE_ROWS) {
                break;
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
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(openItem.getItem()).toString();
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
        return this.height - 18 - toolbarButtonSize();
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
    private void renderTextBlock(GuiGraphicsExtractor recv) {
        if (openItem.isEmpty()) return;
        ensureTextRows();
        if (this.textRows.isEmpty()) return;
        int alpha = (int) (0xFF * enterE()) & 0xFF;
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

    private static void appendEnchantRows(List<FormattedCharSequence> rows, ItemEnchantments enchants) {
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            rows.add(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getVisualOrderText());
        }
    }

    /** True when the inspected item carries at least one enchantment; the
     *  more button only opens the panel then (enchanted books count - their
     *  stored enchantments live in a separate component). */
    private boolean hasEnchantments() {
        if (openItem.isEmpty()) {
            return false;
        }
        if (!EnchantmentHelper.getEnchantmentsForCrafting(openItem).isEmpty()) {
            return true;
        }
        return !openItem.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty();
    }


    private void renderLabels(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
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
        int titleAlpha = (int) (0xFF * enterE()) & 0xFF;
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
                titleMaxWidth, (titleAlpha << 24) | 0xFFFFFF);
        // CS2 subtitle: source box over the grade tier, centred under the title.
        Component gradeName = grade >= 1 && grade <= 5
                ? Component.translatable("gui.csgobox.csgo_box.grade" + grade)
                : Component.translatable("gui.csgobox.csgo_box.grade_n", grade);
        String boxLabel = subtitleBoxLabel();
        Component subtitle = boxLabel != null
                ? Component.literal(boxLabel + " · " + gradeName.getString()) : gradeName;
        float subtitleX = centeredTextX(subtitle.getString(), 0.8F, Math.round(this.width * 54F / 100F));
        renderText(guiGraphics, subtitle.getVisualOrderText(),
                subtitleX, this.height * 10.5F / 100F, 0.8F, (titleAlpha << 24) | 0xFFCCCCCC);
        // Button text colour tracks the panel painted in renderBg: hovered
        // button -> textColorHover, otherwise -> textColor. The previous
        // implementation used a constant white that clashed with the warm
        // danger fill.
        int bx = backButtonX();
        int by = backButtonY();
        int bw = backButtonWidth();
        int bh = this.height * 5 / 100;
        boolean backHover = ButtonPalette.isInside(mouseX, mouseY, bx, by, bw, bh);
        int backText = backHover ? ButtonPalette.DANGER.textColorHover() : ButtonPalette.DANGER.textColor();
        renderCenteredText(guiGraphics,
                Component.translatable("gui.csgobox.csgo_box.close").withStyle(style).getVisualOrderText(),
                bx, by, bw, bh, 0.8F, backText);
    }

    private void renderText(GuiGraphicsExtractor guiGraphics, FormattedCharSequence text, float x, float y, float scale) {
        renderText(guiGraphics, text, x, y, scale, 0xFFFFFFFF);
    }

    private void renderText(GuiGraphicsExtractor guiGraphics, FormattedCharSequence text, float x, float y,
                            float scale, int color) {
        RenderFontTool.drawString(guiGraphics, this.font, text, x, y, 0, 0, scale, color);
    }

    private float centeredTextX(String text, float scale, int maxWidth) {
        float renderedWidth = Math.min(this.font.width(text) * scale, maxWidth);
        return (this.width - renderedWidth) / 2.0F;
    }

    private void renderCenteredText(GuiGraphicsExtractor guiGraphics, FormattedCharSequence text,
                                    int x, int y, int w, int h, float scale, int color) {
        float textX = x + (w - this.font.width(text) * scale) / 2.0F;
        float textY = y + (h - this.font.lineHeight * scale) / 2.0F + 1;
        RenderFontTool.drawString(guiGraphics, this.font, text, textX, textY, 0, 0, scale, color);
    }

    /** Preview frame: big and centred for person mode (CS2 agent-inspect
     *  style); otherwise the normal item square. */
    private int showcaseSquareSize() {
        return clampTextSquare(this.personMode
                ? Math.min(this.height * 73 / 100, this.width * 50 / 100)
                : previewTextureSize());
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
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x();
        double mouseY = event.y();
        // Match the actual rendered crate rectangle (centred horizontally
        // and vertically inside the 16%–92% container). The previous code
        // used width*37% + frameWidth as the centre of an upper-left
        // rectangle, which no longer matched the centred draw site.
        int size = showcaseSquareSize();
        int x = showcasePixelX();
        int y = showcasePixelY();
        boolean isInRange = mouseX >= x && mouseX <= x + size
                && mouseY >= y && mouseY <= y + size;
        if (event.button() == 0 && isInRange && !this.personMode) {
            this.itemDrag.accumulate(dragX, dragY);
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.itemDrag.release();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {

        // Agent dropdown (person mode): a row click picks the character,
        // and the first click anywhere else only closes the panel — the
        // open dropdown owns the whole screen like the other CS2 menus.
        if (this.agentDropdownOpen && event.button() == 0) {
            int[] panel = this.agentPanelRect();
            if (ButtonPalette.isInside(event.x(), event.y(), panel[0], panel[1], panel[2], panel[3])) {
                int rows = (panel[3] - AGENT_ROW_PAD_Y * 2) / this.agentRowHeight();
                int row = (int) ((event.y() - panel[1] - AGENT_ROW_PAD_Y) / this.agentRowHeight());
                if (row >= 0 && row < rows) {
                    this.agentApply(row + this.agentDropdownScroll);
                }
                this.agentDropdownOpen = false;
                return true;
            }
            this.agentDropdownOpen = false;
            return true;
        }
        if (event.button() == 0 && this.agentRowVisible()) {
            int[] chevron = this.agentChevronRect();
            if (ButtonPalette.isInside(event.x(), event.y(), chevron[0], chevron[1], chevron[2], chevron[3])) {
                this.agentDropdownOpen = !this.agentDropdownOpen;
                this.agentDropdownScroll = 0;
                return true;
            }
        }

        // Browse arrows: previous / next item in the box's content list.
        if (isBrowsing() && event.button() == 0) {
            double cx = event.x();
            double cy = event.y();
            int[] prevRect = browseArrowRect(-1);
            int[] nextRect = browseArrowRect(1);
            if (cx >= prevRect[0] && cx <= prevRect[2] && cy >= prevRect[1] && cy <= prevRect[3]) {
                switchTo((this.browseIndex - 1 + this.browseItems.size()) % this.browseItems.size());
                return true;
            }
            if (cx >= nextRect[0] && cx <= nextRect[2] && cy >= nextRect[1] && cy <= nextRect[3]) {
                switchTo((this.browseIndex + 1) % this.browseItems.size());
                return true;
            }
        }
        int btnX = backButtonX();
        int btnY = backButtonY();
        int btnW = backButtonWidth();
        int btnH = this.height * 5 / 100;
        if (event.button() == 0 && ButtonPalette.isInside(event.x(), event.y(), btnX, btnY, btnW, btnH)) {
            this.onClose();
            return true;
        }
        int infoSize = toolbarButtonSize();
        int inspectX = toolbarButtonX(0);
        int inspectY = toolbarButtonY() + toolbarEnterRise(0);
        if (event.button() == 0 && ButtonPalette.isInside(event.x(), event.y(), inspectX, inspectY, infoSize, infoSize)) {
            // Item tab (CS2): the first button is rigidly bound to the plain
            // item 3D drag preview — it never enters a special mode itself;
            // clicking it only leaves the other modes.
            this.personMode = false;
            this.agentDropdownOpen = false;
            return true;
        }
        // Person button (slot 1): CS2 agent-style inspect of the viewer's own
        // character holding the item. Creature-backed items are excluded —
        // the item tab's 3D preview already renders their entity model.
        int personX = toolbarButtonX(1);
        int personY = toolbarButtonY() + toolbarEnterRise(1);
        if (event.button() == 0 && !AnimRenderOps.hasPreviewMobInstance()
                && ButtonPalette.isInside(event.x(), event.y(), personX, personY, infoSize, infoSize)) {
            // Buttons select pages instead of toggling them (CS2): a click on
            // the page you are already on keeps it; leave via the item tab.
            if (!this.personMode) {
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
            int infoX = toolbarButtonX(2);
            int infoY = toolbarButtonY() + toolbarEnterRise(2);
            if (event.button() == 0 && ButtonPalette.isInside(event.x(), event.y(), infoX, infoY, infoSize, infoSize)) {
                this.showInfoPanel = !this.showInfoPanel;
                if (this.showInfoPanel) {
                    this.showEnchantPanel = false;
                }
                return true;
            }
        }
        int stickerSlot = this.showsShipment() ? 3 : 2;
        int stickerX = toolbarButtonX(stickerSlot);
        int stickerY = toolbarButtonY() + toolbarEnterRise(stickerSlot);
        if (event.button() == 0 && ButtonPalette.isInside(event.x(), event.y(), stickerX, stickerY, infoSize, infoSize)) {
            this.randomizeScenery();
            return true;
        }
        // More (last slot): enchanted items toggle the enchant panel; the
        // cards are mutually exclusive so the two anchors never overlap.
        int moreSlot = this.showsShipment() ? 4 : 3;
        int moreX = toolbarButtonX(moreSlot);
        int moreY = toolbarButtonY() + toolbarEnterRise(moreSlot);
        if (event.button() == 0 && ButtonPalette.isInside(event.x(), event.y(), moreX, moreY, infoSize, infoSize)) {
            if (this.hasMoreDetails()) {
                this.showEnchantPanel = !this.showEnchantPanel;
                if (this.showEnchantPanel) {
                    this.showInfoPanel = false;
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    /** Screen-open camera mount: the background rides the scenery rig like
     *  the main-menu panorama (continuous slow spin; the position never
     *  changes until a "change scenery" click). */
    @Override
    public void init() {
        super.init();
        AnimRenderOps.clearPreviewMobInstance();
        if (!this.sceneryAutoStarted) {
            this.sceneryAutoStarted = true;
            this.beginSceneryPanorama();
        }
    }

    /** Mounts the render camera onto a rig parked at the player's eye so the
     *  backdrop spins slowly from the player's own view (main-menu panorama
     *  style). No flight: the rig stays put until a "change scenery" click. */
    private void beginSceneryPanorama() {
        if (this.minecraft == null || this.minecraft.level == null || this.player == null) {
            return;
        }
        if (this.sceneryRig != null) {
            return;
        }
        this.sceneryRig = this.createSceneryRig();
        if (this.sceneryRig == null) {
            return;
        }
        this.sceneryOriginalCamera = this.minecraft.getCameraEntity();
        this.minecraft.setCameraEntity(this.sceneryRig);
        // The panorama shows the world, not the player: hide the local model
        // while mounted (mid-spin the head would otherwise sweep through the
        // close-up frame). Restored in removed().
        if (!this.player.isInvisible()) {
            this.player.setInvisible(true);
            this.sceneryPlayerHidden = true;
        }
    }

    /** True while the scenery rig owns the render camera (panorama mount);
     *  read by the render-cancel handler in the event package. */
    public boolean isSceneryRigMounted() {
        return this.sceneryRig != null;
    }

    /** Scenery toolbar button (index 4): fly the render camera to a random
     *  nearby spot so the live world backdrop behind the item changes, while
     *  the player's own view is never touched. The camera rides a client-side
     *  marker entity (vanilla spectator camera mechanism), mounted when the
     *  screen opens and later flying from wherever it currently is.
     *  {@link #removed()} hands the camera back and discards the rig. */
    private void randomizeScenery() {
        if (this.minecraft == null || this.minecraft.level == null || this.player == null) {
            return;
        }
        if (this.sceneryRig == null) {
            this.sceneryRig = this.createSceneryRig();
            if (this.sceneryRig == null) {
                return;
            }
            this.sceneryOriginalCamera = this.minecraft.getCameraEntity();
            this.minecraft.setCameraEntity(this.sceneryRig);
            this.sceneryFromX = this.sceneryRig.getX();
            this.sceneryFromY = this.sceneryRig.getY();
            this.sceneryFromZ = this.sceneryRig.getZ();
            this.sceneryFromYaw = this.sceneryRig.getYRot();
            this.sceneryFromPitch = this.sceneryRig.getXRot();
        } else {
            this.sceneryFromX = this.sceneryRig.getX();
            this.sceneryFromY = this.sceneryRig.getY();
            this.sceneryFromZ = this.sceneryRig.getZ();
            this.sceneryFromYaw = this.sceneryRig.getYRot();
            this.sceneryFromPitch = this.sceneryRig.getXRot();
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double angle = rnd.nextDouble() * Math.PI * 2.0;
        double dist = SCENERY_DIST_MIN + rnd.nextDouble() * SCENERY_DIST_RANGE;
        // Glide the short way around the circle: wrap the delta, not the target.
        this.sceneryToX = this.player.getX() + Math.cos(angle) * dist;
        this.sceneryToY = this.scenerySurfaceY(this.sceneryToX, this.player.getZ() + Math.sin(angle) * dist);
        this.sceneryToZ = this.player.getZ() + Math.sin(angle) * dist;
        this.sceneryToYaw = this.sceneryFromYaw + wrapDegrees(rnd.nextFloat() * 360.0F - this.sceneryFromYaw);
        this.sceneryToPitch = (rnd.nextFloat() * 2.0F - 1.0F) * SCENERY_PITCH_RANGE_DEG;
        this.sceneryAnimTick = 0;

    }

    /** Surface height at the target block, with an unloaded-chunk fallback
     *  (heightmaps answer the world floor for missing chunks). */
    private double scenerySurfaceY(double x, double z) {
        ClientLevel level = this.minecraft.level;
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, (int) Math.floor(x), (int) Math.floor(z));
        if (surface <= level.getMinY()) {
            return this.player.getY() + 4.0;
        }
        return surface + SCENERY_SURFACE_CLEARANCE;
    }

    /** Advances the scenery camera: between flights it spins the rig yaw
     *  slowly and continuously (main-menu panorama pace); during a flight it
     *  eases the rig (and thus the render camera) from the pose the click
     *  started at toward the random target over SCENERY_GLIDE_TICKS client
     *  ticks. Old-position bookkeeping feeds the vanilla per-frame
     *  interpolation, so both stay smooth at frame rate. */
    private void advanceSceneryGlide() {
        if (this.sceneryRig == null) {
            return;
        }
        if (this.sceneryAnimTick < 0) {
            // Panorama spin: slow continuous yaw drift, position untouched.
            this.sceneryRig.yRotO = this.sceneryRig.getYRot();
            this.sceneryRig.setYRot(wrapDegrees(this.sceneryRig.getYRot() + SCENERY_SPIN_DEG_PER_TICK));
            return;
        }
        this.sceneryAnimTick++;
        float t = Math.min(1.0F, (float) this.sceneryAnimTick / (float) SCENERY_GLIDE_TICKS);
        float e = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t); // easeOutCubic
        this.sceneryRig.xo = this.sceneryRig.getX();
        this.sceneryRig.yo = this.sceneryRig.getY();
        this.sceneryRig.zo = this.sceneryRig.getZ();
        this.sceneryRig.yRotO = this.sceneryRig.getYRot();
        this.sceneryRig.xRotO = this.sceneryRig.getXRot();
        this.sceneryRig.setPos(this.sceneryFromX + (this.sceneryToX - this.sceneryFromX) * e,
                this.sceneryFromY + (this.sceneryToY - this.sceneryFromY) * e,
                this.sceneryFromZ + (this.sceneryToZ - this.sceneryFromZ) * e);
        this.sceneryRig.setYRot(this.sceneryFromYaw + (this.sceneryToYaw - this.sceneryFromYaw) * e);
        this.sceneryRig.setXRot(this.sceneryFromPitch + (this.sceneryToPitch - this.sceneryFromPitch) * e);
        if (t >= 1.0F) {
            this.sceneryAnimTick = -1;
        }
    }
    /** Creates the client-side-only camera rig (a marker entity, which never
     *  renders and has no AI) and registers it into the client level. */
    private Entity createSceneryRig() {
        ClientLevel level = this.minecraft.level;
        Entity rig = EntityType.MARKER.create(level, EntitySpawnReason.COMMAND);
        if (rig == null) {
            return null;
        }
        rig.setId(-1_900_000_000 - sceneryRigIdCounter++);
        rig.setPos(this.player.getX(), this.player.getEyeY(), this.player.getZ());
        rig.setYRot(this.player.getYRot());
        rig.setXRot(this.player.getXRot());
        // Park in front of the face (along the view direction) so the camera
        // starts outside the head model instead of sitting inside it.
        double lookYaw = Math.toRadians(this.player.getYRot());
        double lookPitch = Math.toRadians(this.player.getXRot());
        rig.setPos(rig.getX() - Math.sin(lookYaw) * Math.cos(lookPitch) * SCENERY_MOUNT_FORWARD,
                rig.getY() - Math.sin(lookPitch) * SCENERY_MOUNT_FORWARD,
                rig.getZ() + Math.cos(lookYaw) * Math.cos(lookPitch) * SCENERY_MOUNT_FORWARD);
        rig.xo = rig.getX();
        rig.yo = rig.getY();
        rig.zo = rig.getZ();
        rig.yRotO = rig.getYRot();
        rig.xRotO = rig.getXRot();
        level.addEntity(rig);
        return rig;
    }

    /** Wraps an angle delta to [-180, 180). */
    private static float wrapDegrees(float deg) {
        deg %= 360.0F;
        if (deg >= 180.0F) {
            deg -= 360.0F;
        }
        if (deg < -180.0F) {
            deg += 360.0F;
        }
        return deg;
    }

    /** CS2 inspect hotkeys: F = inspect (first-person when armed, else
     *  the item tab's plain 3D preview), Left/Right = browse walk. */
    private boolean handleInspectHotkey(int key) {
        if (key == 70) { // F: back to the item tab's plain 3D preview
            this.personMode = false;
            this.agentDropdownOpen = false;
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
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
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
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256 && this.agentDropdownOpen) {
            // Esc first closes the agent dropdown, like CS2.
            this.agentDropdownOpen = false;
            return true;
        }
        if (event.key() == 256) {
            this.onClose();
            return true;
        }
        if (this.handleInspectHotkey(event.key())) {
            return true;
        }
        return super.keyPressed(event);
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
        InspectAudio.stop();
        if (this.sceneryRig != null) {
            // Hand the render camera back to the player and drop the rig.
            if (this.minecraft != null && this.minecraft.getCameraEntity() == this.sceneryRig) {
                this.minecraft.setCameraEntity(this.sceneryOriginalCamera != null
                        ? this.sceneryOriginalCamera : this.player);
            }
            this.sceneryRig.discard();
            this.sceneryRig = null;
            this.sceneryAnimTick = -1;
            this.sceneryAutoStarted = false;
        }
        this.personMode = false;
        this.agentDropdownOpen = false;
        if (this.sceneryPlayerHidden) {
            if (this.player != null) {
                this.player.setInvisible(false);
            }
            this.sceneryPlayerHidden = false;
        }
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
        float glowTarget = this.hoveredButton >= 0 ? 1F : 0F;
        this.toolbarGlow += (glowTarget - this.toolbarGlow) * 0.5F;
        float panelTarget = this.showInfoPanel ? 1F : 0F;
        this.infoPanelAnim += (panelTarget - this.infoPanelAnim) * 0.35F;
        if (Math.abs(this.infoPanelAnim - panelTarget) < 0.005F) {
            this.infoPanelAnim = panelTarget;
        }
        float enchantTarget = this.showEnchantPanel ? 1F : 0F;
        this.enchantPanelAnim += (enchantTarget - this.enchantPanelAnim) * 0.35F;
        if (Math.abs(this.enchantPanelAnim - enchantTarget) < 0.005F) {
            this.enchantPanelAnim = enchantTarget;
        }
        if (this.minecraft == null || this.minecraft.player == null) return;
        this.advanceSceneryGlide();
        if (!this.minecraft.player.isAlive() || this.minecraft.player.isRemoved()) {
            this.onClose();
        }
    }
}
