package com.reclizer.csgobox.v1_21_1.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import com.reclizer.csgobox.v1_21_1.compat.TaczInspectViewport;
import com.reclizer.csgobox.v1_21_1.event.FirstPersonInspectHandler;
import com.reclizer.csgobox.v1_21_1.sounds.ModSounds;
import com.reclizer.csgobox.utils.ColorTools;
import com.reclizer.csgobox.box.text.TextBlocksRegistry;
import com.reclizer.csgobox.box.text.TextLine;
import com.reclizer.csgobox.box.text.TextStyle;
import com.reclizer.csgobox.utils.Easing;
import com.reclizer.csgobox.utils.ItemDrag3D;
import com.reclizer.csgobox.v1_21_1.utils.AnimRenderOps;
import com.reclizer.csgobox.v1_21_1.utils.InspectAudio;
import com.reclizer.csgobox.v1_21_1.utils.MaidSlabPreview;
import com.reclizer.csgobox.v1_21_1.utils.RenderFontTool;
import com.reclizer.csgobox.v1_21_1.utils.EpicFightInspect;
import com.reclizer.csgobox.v1_21_1.utils.SlashBladePreview;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.BoxOdds;
import com.reclizer.csgobox.v1_21_1.box.BoxDefinition;
import com.reclizer.csgobox.v1_21_1.box.BoxRegistry;
import com.reclizer.csgobox.v1_21_1.box.GradeGroup;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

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
    private final float wearValue;
    private final int patternSeed;
    private final int skinId;
    private final int skinStyleIndex;

    private static final ResourceLocation ICON_INSPECT =
            ResourceLocation.parse("csgobox:textures/gui/toolbar/inspect.png");
    private static final ResourceLocation ICON_FIRST_PERSON =
            ResourceLocation.parse("csgobox:textures/gui/toolbar/gloves.png");
    private static final ResourceLocation ICON_PERSON =
            ResourceLocation.parse("csgobox:textures/gui/toolbar/model.png");
    private static final ResourceLocation ICON_INFO =
            ResourceLocation.parse("csgobox:textures/gui/toolbar/info.png");
    private static final ResourceLocation ICON_STICKER =
            ResourceLocation.parse("csgobox:textures/gui/toolbar/sticker.png");
    private static final ResourceLocation ICON_MORE =
            ResourceLocation.parse("csgobox:textures/gui/toolbar/more.png");


    /** Content bounding boxes (px in the 32x32 texture) per toolbar slot,
     *  kept in sync with the artwork: inspect 30x29, info 26x26,
     *  sticker 30x23, more 5x21. One row per layout — the compact layout
     *  holds different icons than shipment at the same slot (sticker is
     *  slot 1 compact but slot 2 shipment), so the layouts cannot share
     *  positional arrays. */
    private static final int[][] SHIPMENT_CONTENT = {{30, 29}, {28, 30}, {26, 26}, {30, 23}, {5, 21}};
    private static final int[][] COMPACT_CONTENT = {{30, 29}, {28, 30}, {30, 23}, {5, 21}};
    /** The armed first-person slot (TACZ weapons) inserts the gloves glyph
     *  (30x20 in the 32x32 texture) at index 1 and shifts every later slot. */
    private static final int[][] SHIPMENT_CONTENT_FP = {{30, 29}, {30, 20}, {28, 30}, {26, 26}, {30, 23}, {5, 21}};
    private static final int[][] COMPACT_CONTENT_FP = {{30, 29}, {30, 20}, {28, 30}, {30, 23}, {5, 21}};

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
    /** Tooltip keys with the armed first-person slot at index 1. */
    private static final String[] TOOLTIP_KEYS_FP = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.first_person",
            "gui.csgobox.csgo_box.toolbar.person",
            "gui.csgobox.csgo_box.toolbar.info",
            "gui.csgobox.csgo_box.toolbar.sticker",
            "gui.csgobox.csgo_box.toolbar.more"
    };
    private static final String[] TOOLTIP_KEYS_INSPECT_FP = {
            "gui.csgobox.csgo_box.toolbar.inspect",
            "gui.csgobox.csgo_box.toolbar.first_person",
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

    /** Info panel label keys (translated once per screen). */
    private static final String[] INFO_LABEL_KEYS = {
            "gui.csgobox.csgo_box.info.skin_style",
            "gui.csgobox.csgo_box.info.skin_id",
            "gui.csgobox.csgo_box.info.pattern",
            "gui.csgobox.csgo_box.info.wear_rating",
            "gui.csgobox.csgo_box.info.exterior"
    };
    /** Lazily laid-out info panel rows: skin/pattern/wear are fixed for the
     *  screen's lifetime, so translate + measure them once. */
    private FormattedCharSequence[] infoLabelTexts;
    private FormattedCharSequence[] infoValueTexts;
    private int infoMaxRowW = -1;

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

    /** Inspect-button position in a blade's cycle (rack pose flip → combo
     *  motion → stop). Reset whenever the screen opens or closes. */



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
        this(item, grade, null, -1F, null);
    }

    /**
     * Same screen but opened from the right-click "检视" context menu to inspect
     * an item from a preview page: silent (no entry chime) and returns to
     * {@code previousScreen} on close instead of closing to the world.
     */
    public CsLookItemScreen(ItemStack item, int grade, Screen previousScreen) {
        this(item, grade, previousScreen, -1F, null);
    }

    /** Grid-inspect entry: carries the source box id so the more panel can
     *  show the item's exact drop chance from the client-synced registry. */
    public CsLookItemScreen(ItemStack item, int grade, Screen previousScreen, ResourceLocation boxId) {
        this(item, grade, previousScreen, -1F, boxId);
    }

    /** Post-buy showcase: shows the bought item with the terminal offer's exact
     *  wear value (works for items without a durability bar too) and closes to
     *  the world on Esc / the close button. */
    public CsLookItemScreen(ItemStack item, int grade, float wearValue) {
        this(item, grade, null, wearValue, null);
    }

    private CsLookItemScreen(ItemStack item, int grade, Screen previousScreen, float forcedWear, ResourceLocation boxId) {
        super(Component.literal("look_item"));
        this.player = Minecraft.getInstance().player;
        this.openItem = item == null ? ItemStack.EMPTY : item.copy();
        this.grade = grade;
        this.previousScreen = previousScreen;
        this.boxId = boxId;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        if (forcedWear >= 0F) {
            this.wearValue = Math.max(0F, Math.min(1F, forcedWear));
        } else if (!this.openItem.isEmpty() && this.openItem.isDamageableItem() && this.openItem.getDamageValue() > 0) {
            int maxDamage = this.openItem.getMaxDamage();
            this.wearValue = maxDamage > 0 ? (float) this.openItem.getDamageValue() / maxDamage : rnd.nextFloat();
        } else {
            this.wearValue = rnd.nextFloat();
        }
        this.patternSeed = rnd.nextInt(1000);
        this.skinId = rnd.nextInt(100, 1301);
        this.skinStyleIndex = rnd.nextInt(SKIN_STYLES.length);
        // Inspect entry is silent: the unboxing chime belongs to the reward flow.
        boolean silent = quietReopen || previousScreen != null;
        quietReopen = false;
        if (this.player != null && !this.openItem.isEmpty() && !silent) {
            float vol = 1.0F;
            if (vol > 0) {
                player.playSound(ModSounds.CS_FINSH.get(), vol * 10F, 1F);
            }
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
        return Math.max(8, 8 + index * (toolbarButtonSize() * 7 / 5));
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        super.render(guiGraphics, mouseX, mouseY, partialTicks);
        this.itemDrag.tick();
        renderLookBackground(guiGraphics);
        renderBg(guiGraphics, mouseX, mouseY, partialTicks);
        renderLabels(guiGraphics, mouseX, mouseY);
        // Keep the pre-swap end-of-frame state: blend must stay enabled while
        // renderLabels draws (RenderFontTool.drawString does not manage blend),
        // so the disable that used to end renderBg now ends render() instead.
        RenderSystem.disableBlend();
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
        int fadeAlpha = (int) (0xFF * (1F - enterE())) & 0xFF;
        if (fadeAlpha > 0) {
            AnimRenderOps.fill(guiGraphics, 0, 0, this.width, this.height,
                    (fadeAlpha << 24) | 0x000000);
        }

        int frameWidth = showcaseSquareSize();
        float scale = (frameWidth / 16F) * (0.9F + 0.1F * enterE());
        int dividerY = this.height - 18 - toolbarButtonSize();
        AnimRenderOps.fill(guiGraphics, this.width * 25 / 100, dividerY,
                this.width * 75 / 100, dividerY + 1, 0xFFD3D3D3);
        renderGradeBar(guiGraphics);
        // TACZ guns use our own 3D render path (AnimRenderOps.renderItem3D
        // -> renderGunModel3D), which supports drag rotation; the native TACZ
        // inspect plays first-person via the inspect toolbar button.
        {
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
                AnimRenderOps.renderItem3D(guiGraphics, openItem, this.player,
                        showcasePixelX(), showcasePixelY(), this.itemDrag.rotation(), scale * this.itemDrag.zoom());
            }
        }

        renderTextBlock(guiGraphics);

        int btnX = backButtonX();
        int btnY = backButtonY();
        int btnW = backButtonWidth();
        int btnH = this.height * 5 / 100;
        boolean hoverButton = isInside(mouseX, mouseY, btnX, btnY, btnW, btnH);
        int outerColor = hoverButton ? 0xFFFF4444 : 0xFFFF0000;
        int innerColor = hoverButton ? 0xFFCC4444 : 0xFFAA0000;
        AnimRenderOps.fill(guiGraphics, btnX, btnY, btnX + btnW, btnY + btnH, outerColor);
        AnimRenderOps.fill(guiGraphics, btnX + 1, btnY + 1, btnX + btnW - 1, btnY + btnH - 1, innerColor);

        renderInfoPanel(guiGraphics);
        renderEnchantPanel(guiGraphics);
        renderToolbar(guiGraphics, mouseX, mouseY);
    }

    /** True while the TACZ first-person inspect button is armed (gloves
     *  slot at index 1); it shifts the person/info/sticker/more slots by
     *  one and is absent for every non-TACZ item. */
    private boolean firstPersonArmed() {
        return TaczInspectViewport.isAvailable(this.openItem);
    }

    /** Toolbar slot of the person button (shifted when the first-person
     *  inspect button is armed). */
    private int personSlot() {
        return firstPersonArmed() ? 2 : 1;
    }

    private void renderToolbar(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int size = toolbarButtonSize();
        int y = toolbarButtonY();
        float anim = this.infoPanelAnim;
        // The wear (ⓘ) button ships only in shipment flows; the inspect
        // toolbar is compact [inspect, sticker, more] with no dead slot.
        // The first-person inspect button (TACZ weapons) rides slot 1 when
        // armed and shifts every later slot by one.
        boolean shipment = this.showsShipment();
        boolean fpArmed = TaczInspectViewport.isAvailable(this.openItem);
        int personSlot = fpArmed ? 2 : 1;
        int infoSlot = shipment ? personSlot + 1 : -1;
        int moreSlot = (shipment ? personSlot + 2 : personSlot + 1) + 1;
        ResourceLocation[] icons;
        String[] tooltips;
        int[][] contents;
        if (fpArmed) {
            icons = shipment
                    ? new ResourceLocation[]{ICON_INSPECT, ICON_FIRST_PERSON, ICON_PERSON, ICON_INFO, ICON_STICKER, ICON_MORE}
                    : new ResourceLocation[]{ICON_INSPECT, ICON_FIRST_PERSON, ICON_PERSON, ICON_STICKER, ICON_MORE};
            tooltips = shipment ? TOOLTIP_KEYS_FP : TOOLTIP_KEYS_INSPECT_FP;
            contents = shipment ? SHIPMENT_CONTENT_FP : COMPACT_CONTENT_FP;
        } else {
            icons = shipment
                    ? new ResourceLocation[]{ICON_INSPECT, ICON_PERSON, ICON_INFO, ICON_STICKER, ICON_MORE}
                    : new ResourceLocation[]{ICON_INSPECT, ICON_PERSON, ICON_STICKER, ICON_MORE};
            tooltips = shipment ? TOOLTIP_KEYS : TOOLTIP_KEYS_INSPECT;
            contents = shipment ? SHIPMENT_CONTENT : COMPACT_CONTENT;
        }
        this.hoveredButton = -1;
        for (int i = 0; i < icons.length; i++) {
            int x = toolbarButtonX(i);
            int by = y + toolbarEnterRise(i);
            int alpha = (int) (0xFF * toolbarEnterEase(i));

            boolean hover = isInside(mouseX, mouseY, x, by, size, size);
            if (hover) {
                this.hoveredButton = i;
            }
            // Inspect (index 0) owns the default mode and keeps the white
            // square unless person mode takes it. The EF battle inspect
            // moved under the person button: it shares the square handover
            // with person mode and lights the green edge on that slot.
            boolean efInspect = EpicFightInspect.isActive();
            boolean active = (i == 0 && !this.personMode)
                    || (i == personSlot && (this.personMode || efInspect))
                    || (i == infoSlot && this.showInfoPanel)
                    || (i == icons.length - 1 && this.showEnchantPanel);
            if (hover && !active) {
                AnimRenderOps.fill(guiGraphics, x, by, x + size, by + size,
                        (((alpha * 0x26) >> 8) << 24) | 0xFFFFFF);
            }
            if (active) {
                AnimRenderOps.fill(guiGraphics, x, by, x + size, by + size, (alpha << 24) | 0xFFFFFF);
                if (i == personSlot && efInspect) {
                    AnimRenderOps.fill(guiGraphics, x + 2, by + size - 2, x + size - 2, by + size,
                            (alpha << 24) | 0x54FF54);
                }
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
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(((iconColor >> 16) & 0xFF) / 255F,
                    ((iconColor >> 8) & 0xFF) / 255F, (iconColor & 0xFF) / 255F, ((iconColor >> 24) & 0xFF) / 255F);
            AnimRenderOps.blitTextured(guiGraphics, icons[i], iconX, iconY, screenW, screenH, u, v,
                    contents[i][0], contents[i][1], 32, 32, iconColor);

            RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        }
        renderToolbarTooltip(guiGraphics, mouseX, mouseY, tooltips);
    }


    private void renderToolbarTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY, String[] tooltips) {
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

    private void renderInfoPanel(GuiGraphics guiGraphics) {
        if (this.infoPanelAnim < 0.02F || openItem.isEmpty()) return;
        float anim = this.infoPanelAnim;
        int textAlpha = (int) (0xFF * anim) & 0xFF;
        int cardAlpha = (int) (0xE0 * anim) & 0xFF;
        float scale = 0.7F;
        int rowH = 13;
        if (this.infoLabelTexts == null) {
            Component[] labels = new Component[INFO_LABEL_KEYS.length];
            for (int i = 0; i < INFO_LABEL_KEYS.length; i++) {
                labels[i] = Component.translatable(INFO_LABEL_KEYS[i]);
            }
            Component[] values = {
                    Component.translatable("gui.csgobox.csgo_box.style." + SKIN_STYLES[this.skinStyleIndex]),
                    Component.literal(String.valueOf(this.skinId)),
                    Component.literal(String.valueOf(this.patternSeed)),
                    Component.literal(formatWear()),
                    Component.translatable(wearTierKey())
            };
            int gap = 8;
            this.infoLabelTexts = new FormattedCharSequence[labels.length];
            this.infoValueTexts = new FormattedCharSequence[values.length];
            int maxRowW = 0;
            for (int i = 0; i < labels.length; i++) {
                this.infoLabelTexts[i] = labels[i].getVisualOrderText();
                this.infoValueTexts[i] = values[i].getVisualOrderText();
                maxRowW = Math.max(maxRowW,
                        (int) (this.font.width(this.infoLabelTexts[i]) * scale)
                                + gap + (int) (this.font.width(this.infoValueTexts[i]) * scale));
            }
            this.infoMaxRowW = maxRowW;
        }
        int padX = 8;
        int padY = 6;
        int cardW = this.infoMaxRowW + padX * 2;
        int cardH = INFO_LABEL_KEYS.length * rowH + padY * 2;
        int anchorX = toolbarButtonX(personSlot() + 1) + toolbarButtonSize() / 2;
        int cardX = anchorX - cardW / 2;
        cardX = Math.max(2, Math.min(cardX, this.width - cardW - 2));
        int cardBottom = toolbarButtonY() - 8;
        int cardY = cardBottom - cardH + Math.round(8F * (1F - anim));
        renderRoundedRect(guiGraphics, cardX, cardY, cardW, cardH, 4, (cardAlpha << 24) | 0x101014);
        int textY = cardY + padY;
        for (int i = 0; i < INFO_LABEL_KEYS.length; i++) {
            drawInfoRow(guiGraphics, cardX + padX, cardX + cardW - padX, textY + i * rowH, scale,
                    this.infoLabelTexts[i], this.infoValueTexts[i], textAlpha);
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
            AnimRenderOps.fill(guiGraphics, x + cut, y + dy, x + w - cut, y + dy + 1, color);
        }
    }

    private void drawInfoRow(GuiGraphics guiGraphics, int labelX, int valueRight, int y, float scale,
                             FormattedCharSequence labelText, FormattedCharSequence valueText, int textAlpha) {
        renderText(guiGraphics, labelText, labelX, y, scale,
                (textAlpha << 24) | 0x9A9A9A);
        float valueWidth = this.font.width(valueText) * scale;
        RenderFontTool.drawString(guiGraphics, this.font, valueText,
                valueRight - valueWidth, y, 0, 0, scale, (textAlpha << 24) | 0xFFFFFF);
    }

    /** Enchant panel (the more button's card): one row per enchantment, in
     *  the tooltip's own styling — names in their default colour, curses in
     *  red. Anchored above the more button, the same card language as the
     *  wear panel above the info button. */
    private void renderEnchantPanel(GuiGraphics guiGraphics) {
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
        int moreSlot = this.showsShipment() ? personSlot() + 3 : personSlot() + 2;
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

    private static void appendEnchantRows(List<FormattedCharSequence> rows, ItemEnchantments enchants) {
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchants.entrySet()) {
            rows.add(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getVisualOrderText());
        }
    }

    /** Lore rows in the tooltip's own styling (vanilla gray), capped at
     *  {@link #MAX_LORE_ROWS} so huge lore blocks cannot swamp the model. */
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
        return Math.max(64, limit - this.height * 30 / 100);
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
        int titleAlpha = (int) (0xFF * enterE()) & 0xFF;
        int titleMaxWidth = Math.round(this.width * 54F / 100F);
        // Short-window guard: the gap to the subtitle is proportional
        // (5.5%H) but the 1.6F title font is not - shrink the scale on
        // low logical heights so the subtitle stays clear (full 1.6F
        // on taller pages).
        float titleScale = Math.min(1.6F,
                (this.height * 5.5F / 100F - 3F) / this.font.lineHeight);
        float titleX = (this.width - Math.min(this.font.width(openItem.getItem().getName(openItem)) * titleScale,
                titleMaxWidth)) / 2.0F;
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
        float subtitleX = (this.width - this.font.width(subtitle.getVisualOrderText()) * 0.8F) / 2.0F;
        renderText(guiGraphics, subtitle.getVisualOrderText(),
                subtitleX, this.height * 10.5F / 100F, 0.8F, (titleAlpha << 24) | 0xFFCCCCCC);
        renderCenteredText(guiGraphics,
                Component.translatable("gui.csgobox.csgo_box.close").withStyle(style).getVisualOrderText(),
                backButtonX(), backButtonY(), backButtonWidth(), this.height * 5 / 100, 0.8F);
    }

    private void renderText(GuiGraphics guiGraphics, FormattedCharSequence text, float x, float y, float scale) {
        renderText(guiGraphics, text, x, y, scale, 0xFFFFFFFF);
    }

    private void renderText(GuiGraphics guiGraphics, FormattedCharSequence text, float x, float y,
                            float scale, int color) {
        RenderFontTool.drawString(guiGraphics, this.font, text, x, y, 0, 0, scale, color);
    }

    private void renderCenteredText(GuiGraphics guiGraphics, FormattedCharSequence text,
                                    int x, int y, int w, int h, float scale) {
        float textX = x + (w - this.font.width(text) * scale) / 2.0F;
        float textY = y + (h - this.font.lineHeight * scale) / 2.0F + 1;
        RenderFontTool.drawString(guiGraphics, this.font, text, textX, textY, 0, 0, scale, 0xFFFFFFFF);
    }

    /** Preview frame: big and centred for person mode (CS2 agent-inspect
     *  style); otherwise the legacy item square. */
    private int showcaseSquareSize() {
        if (this.personMode) {
            // The entity fit chain adds SBW_FIT_BOOST (1.3): the drawn body
            // lands ~1.07x the square, so a 56%H square means a ~60%H figure.
            return clampTextSquare(Math.min(this.height * 56 / 100, this.width * 40 / 100));
        }
        return clampTextSquare(this.width * 26 / 100);
    }

    private int showcasePixelX() {
        return this.width * 37 / 100;
    }

    private int showcasePixelY() {
        return this.personMode
                ? Math.round(this.height * 52F / 100F) - showcaseSquareSize() / 2
                : this.height * 30 / 100;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        // EF battle inspect: the widget handles its own camera drag inside
        // its rect; the item drag stays parked while it owns the preview.
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseDragged(mouseX, mouseY, button, dragX, dragY)) {
            return true;
        }
        float frameWidth = showcaseSquareSize();
        float itemCenterX = showcasePixelX() + frameWidth * 0.5F;
        float itemCenterY = showcasePixelY() + frameWidth * 0.5F;
        float range = frameWidth * 0.7F;
        boolean isInRange = mouseX >= itemCenterX - range && mouseX <= itemCenterX + range
                && mouseY >= itemCenterY - range && mouseY <= itemCenterY + range;
        if (button == 0 && isInRange && !this.personMode) {
            this.itemDrag.accumulate(dragX, dragY);
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseReleased(mouseX, mouseY, button)) {
            return true;
        }
        this.itemDrag.release();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // EF battle inspect zoom lives inside the widget; outside stays vanilla.
        if (EpicFightInspect.isActive() && EpicFightInspect.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) {
            return true;
        }
        // Item tab wheel zoom (CS2 examine scope); the drag state smooths it.
        // CS2 examine text block: the wheel belongs to the description
        // region whenever the cursor is over it (scrolls when it overflows,
        // is consumed otherwise) - the model only zooms outside the region.
        if (scrollY != 0 && inTextRegion(mouseX, mouseY)) {
            int max = textMaxScroll();
            if (max > 0) {
                this.textScrollTgt = Math.max(-TEXT_OVERSCROLL,
                        Math.min((float) max + TEXT_OVERSCROLL,
                                this.textScrollTgt - (float) (scrollY * 30)));
            }
            return true;
        }
        if (scrollY != 0 && !this.personMode) {
            this.itemDrag.zoomBy(scrollY > 0 ? 1.1F : 1F / 1.1F);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {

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
        int btnH = this.height * 5 / 100;
        if (button == 0 && isInside(mouseX, mouseY, btnX, btnY, btnW, btnH)) {
            this.onClose();
            return true;
        }
        int infoSize = toolbarButtonSize();
        int inspectX = toolbarButtonX(0);
        int inspectY = toolbarButtonY() + toolbarEnterRise(0);
        if (button == 0 && isInside(mouseX, mouseY, inspectX, inspectY, infoSize, infoSize)) {
            // Item tab (CS2): the first button is rigidly bound to the plain
            // item 3D drag preview — it never enters a special mode itself;
            // clicking it only leaves the other modes.
            this.personMode = false;
            EpicFightInspect.stop(); // EF rides the person button
            return true;
        }
        // First-person inspect (TACZ weapons, gloves slot): close the GUI,
        // then let TACZ play its native first-person inspect behind a
        // transparent input-lock screen; FirstPersonInspectHandler reopens
        // this screen when the animation finishes or the player presses Esc.
        if (firstPersonArmed() && button == 0 && this.minecraft != null
                && this.minecraft.player != null
                && isInside(mouseX, mouseY, toolbarButtonX(1),
                        toolbarButtonY() + toolbarEnterRise(1), infoSize, infoSize)) {
            this.onClose();
            FirstPersonInspectHandler.start(this.minecraft.player, this.openItem, this.grade,
                    null, null, this.reopenSnapshot());
            return true;
        }
        // Person button (slot 1): CS2 agent-style inspect of the viewer's own
        // character holding the item. Creature-backed items are excluded —
        // the item tab's 3D preview already renders their entity model.
        int personX = toolbarButtonX(personSlot());
        int personY = toolbarButtonY() + toolbarEnterRise(1);
        if (button == 0 && !AnimRenderOps.hasPreviewMobInstance()
                && isInside(mouseX, mouseY, personX, personY, infoSize, infoSize)) {
            // Epic Fight battle inspect rides this button: for EF-inspectable
            // weapons the person button opens the EF-animated version of the
            // character inspect (the viewer's own skin in EF battle pose);
            // everything else keeps the vanilla character preview. The two
            // modes are exclusive — a second click closes whichever is on.
            if (EpicFightInspect.availableFor(this.openItem)) {
                this.personMode = false;
                this.toggleEpicFightInspect();
            } else {
                this.personMode = !this.personMode;
                if (this.personMode) {
                    this.showInfoPanel = false;
                    this.showEnchantPanel = false;
                }
            }
            return true;
        }
        // Wear (ⓘ, slot 2) exists in shipment flows only: the inspect flow
        // (previousScreen set) confirms nothing, so wear stays unviewable.
        if (this.showsShipment()) {
            int infoX = toolbarButtonX(personSlot() + 1);
            int infoY = toolbarButtonY() + toolbarEnterRise(2);
            if (button == 0 && isInside(mouseX, mouseY, infoX, infoY, infoSize, infoSize)) {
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
        if (button == 0 && isInside(mouseX, mouseY, stickerX, stickerY, infoSize, infoSize)) {
            this.randomizeScenery();
            return true;
        }
        // More (last slot): enchanted items toggle the enchant panel; the
        // cards are mutually exclusive so the two anchors never overlap.
        int moreSlot = this.showsShipment() ? personSlot() + 3 : personSlot() + 2;
        int moreX = toolbarButtonX(moreSlot);
        int moreY = toolbarButtonY() + toolbarEnterRise(moreSlot);
        if (button == 0 && isInside(mouseX, mouseY, moreX, moreY, infoSize, infoSize)) {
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
    /** Toggles the Epic Fight battle inspect: starts their own previewer
     *  widget over the preview area (figure wearing the player's skin,
     *  holding the weapon) or tears it down again. Reflection failures leave
     *  the screen untouched. */
    private void toggleEpicFightInspect() {
        if (EpicFightInspect.isActive()) {
            EpicFightInspect.stop();
            return;
        }
        ResourceLocation skin = null;
        if (this.minecraft != null && this.minecraft.player instanceof AbstractClientPlayer viewer) {
            skin = viewer.getSkin().texture();
        }
        // The figure takes the whole room above the toolbar instead of the
        // item square: its framing has to hold the weapon's whole swing
        // (see EpicFightInspect). The item square's side (width * 26 / 100,
        // the renderBg frame) is passed along as the size the figure must
        // not exceed — the size it had before the swing fit.
        int buttonsTop = Math.min(toolbarButtonY(), backButtonY());
        EpicFightInspect.start(0, 0, this.width, Math.max(1, buttonsTop - 2),
                this.openItem, skin, this.width * 26 / 100);
    }

    @Override
    public void init() {
        super.init();
        AnimRenderOps.clearPreviewMobInstance();
        SlashBladePreview.clearPreviewBlade();
        MaidSlabPreview.clearPreviewPick();
        EpicFightInspect.clear();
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

    /** Creates the client-side-only camera rig (a marker entity, which never
     *  renders and has no AI) and registers it into the client level. */
    private Entity createSceneryRig() {
        ClientLevel level = this.minecraft.level;
        Entity rig = EntityType.MARKER.create(level);
        if (rig == null) {
            return null;
        }
        rig.setId(-1_900_000_000 - sceneryRigIdCounter++);
        rig.moveTo(this.player.getX(), this.player.getEyeY(), this.player.getZ(),
                this.player.getYRot(), this.player.getXRot());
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

    /** Surface height at the target block, with an unloaded-chunk fallback
     *  (heightmaps answer the world floor for missing chunks). */
    private double scenerySurfaceY(double x, double z) {
        ClientLevel level = this.minecraft.level;
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, (int) Math.floor(x), (int) Math.floor(z));
        if (surface <= level.getMinBuildHeight()) {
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

    private static boolean isInside(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    /** CS2 inspect hotkeys: F = inspect (first-person when armed, else
     *  the item tab's plain 3D preview), Left/Right = browse walk. */
    private boolean handleInspectHotkey(int key) {
        if (key == 70) { // F: inspect
            if (firstPersonArmed() && this.minecraft != null && this.minecraft.player != null) {
                this.onClose();
                FirstPersonInspectHandler.start(this.minecraft.player, this.openItem, this.grade,
                        null, null, this.reopenSnapshot());
                return true;
            }
            // Item tab: leave every other mode for the plain 3D preview.
            this.personMode = false;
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
    public boolean keyPressed(int key, int b, int c) {
        if (key == 256) {
            this.onClose();
            return true;
        }
        if (this.handleInspectHotkey(key)) {
            return true;
        }
        return super.keyPressed(key, b, c);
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
        EpicFightInspect.clear();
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
        EpicFightInspect.tick();
        if (!this.minecraft.player.isAlive() || this.minecraft.player.isRemoved()) {
            this.onClose();
        }
    }
}
