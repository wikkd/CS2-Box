package com.csbox.livebridge.universal.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.File;
import java.lang.reflect.Array;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static com.csbox.livebridge.universal.core.Reflect.MISSING;
import static com.csbox.livebridge.universal.core.Reflect.boolEl;
import static com.csbox.livebridge.universal.core.Reflect.boolVal;
import static com.csbox.livebridge.universal.core.Reflect.brief;
import static com.csbox.livebridge.universal.core.Reflect.call;
import static com.csbox.livebridge.universal.core.Reflect.callT;
import static com.csbox.livebridge.universal.core.Reflect.doubleVal;
import static com.csbox.livebridge.universal.core.Reflect.dumpFields;
import static com.csbox.livebridge.universal.core.Reflect.enumName;
import static com.csbox.livebridge.universal.core.Reflect.field;
import static com.csbox.livebridge.universal.core.Reflect.floatVal;
import static com.csbox.livebridge.universal.core.Reflect.intVal;
import static com.csbox.livebridge.universal.core.Reflect.loadClass;
import static com.csbox.livebridge.universal.core.Reflect.longVal;
import static com.csbox.livebridge.universal.core.Reflect.num;
import static com.csbox.livebridge.universal.core.Reflect.staticCallT;
import static com.csbox.livebridge.universal.core.Reflect.staticField;
import static com.csbox.livebridge.universal.core.Reflect.str;
import static com.csbox.livebridge.universal.core.Reflect.strings;
import static com.csbox.livebridge.universal.core.Reflect.textOf;

/**
 * Collects the full client-side state snapshot returned by GET /state.
 * Runs on the Minecraft client thread (submitted through Minecraft#submit).
 *
 * <p>Everything is read reflectively and tolerantly: missing fields/methods on
 * a given MC version simply produce null, and serious access errors are listed
 * in the per-object errors arrays / csgobox.errors. The JSON shape mirrors the
 * 1.21.1 reference bridge so the same livecheck scenarios can consume it.</p>
 */
final class StateCollector {

    private static final String[] KNOWN_SCREENS = {
            "CsboxScreen", "TerminalScreen", "WeaponCrateScreen", "CsboxBulkOverviewScreen",
            "CsboxBulkResultScreen", "CsboxProgressScreen", "TerminalBootScreen",
            "ArmoryRecyclerScreen", "CsLookItemScreen", "FirstPersonInspectScreen"
    };

    private StateCollector() {
    }

    static JsonObject collect(Object mc) {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        root.addProperty("timestamp_ms", System.currentTimeMillis());
        root.addProperty("port", BridgeCore.port());
        root.addProperty("mod_version", BridgeCore.VERSION);
        root.addProperty("module", BridgeCore.module());
        root.addProperty("loader", BridgeCore.loader());
        String startErr = BridgeCore.startError();
        if (startErr != null) {
            root.addProperty("bridge_start_error", startErr);
        }
        Object fps = call(mc, "getFps");
        if (fps instanceof Number n) {
            root.addProperty("fps", n.intValue());
        } else {
            root.add("fps", JsonNull.INSTANCE);
        }
        Object running = call(mc, "isRunning");
        root.addProperty("mc_running", running instanceof Boolean b && b);

        JsonObject win = windowInfo(mc);
        for (Map.Entry<String, JsonElement> e : win.entrySet()) {
            root.add(e.getKey(), e.getValue());
        }

        Object screen = BridgeCore.currentScreen(mc);
        String screenType = screen != null ? screenType(screen) : null;
        root.addProperty("screen_open", screen != null);
        root.addProperty("screen_class", screen != null ? screen.getClass().getName() : null);
        root.addProperty("screen_simple_class", screen != null ? screen.getClass().getSimpleName() : null);
        root.addProperty("screen_type", screenType);
        String title = null;
        if (screen != null) {
            try {
                title = textOf(call(screen, "getTitle"));
                if (title == null) {
                    title = "";
                }
            } catch (Throwable t) {
                title = "";
            }
        }
        root.addProperty("screen_title", title);
        if (screen != null) {
            Integer sw = intVal(field(screen, "width"));
            Integer sh = intVal(field(screen, "height"));
            root.add("screen_width", num(sw));
            root.add("screen_height", num(sh));
        } else {
            root.add("screen_width", JsonNull.INSTANCE);
            root.add("screen_height", JsonNull.INSTANCE);
        }

        JsonElement snap;
        if (screen == null) {
            snap = JsonNull.INSTANCE;
        } else {
            try {
                snap = screenSnapshot(screen, screenType);
            } catch (Throwable t) {
                JsonObject eo = new JsonObject();
                eo.addProperty("type", screenType);
                eo.addProperty("error", brief(t));
                snap = eo;
            }
        }
        root.add("screen_snapshot", snap);

        addPlayer(mc, root);
        root.add("csgobox", csgoboxInfo(mc));

        JsonArray modsArr = new JsonArray();
        String modsError = collectMods(modsArr);
        root.add("mods", modsArr);
        root.addProperty("mod_count", modsArr.size());
        if (modsError != null) {
            root.addProperty("mods_error", modsError);
        }

        root.addProperty("lastError", BridgeCore.lastError());
        JsonObject la = BridgeCore.lastAction();
        root.add("last_action", la != null ? la.deepCopy() : JsonNull.INSTANCE);
        return root;
    }

    // ------------------------------------------------------------------
    // Window
    // ------------------------------------------------------------------

    private static JsonObject windowInfo(Object mc) {
        JsonObject o = new JsonObject();
        Object win = call(mc, "getWindow");
        if (win == null || win == MISSING) {
            for (String k : new String[]{"guiScale", "guiWidth", "guiHeight", "fbWidth", "fbHeight",
                    "window_screen_width", "window_screen_height", "window_x", "window_y", "window_width", "window_height"}) {
                o.add(k, JsonNull.INSTANCE);
            }
            return o;
        }
        o.add("guiScale", num(doubleVal(call(win, "getGuiScale"))));
        o.add("guiWidth", num(intVal(call(win, "getGuiScaledWidth"))));
        o.add("guiHeight", num(intVal(call(win, "getGuiScaledHeight"))));
        // 1.21.1 reference maps fbWidth/fbHeight to Window#getWidth/Height.
        o.add("fbWidth", num(intVal(call(win, "getWidth"))));
        o.add("fbHeight", num(intVal(call(win, "getHeight"))));
        Integer screenW = intVal(call(win, "getScreenWidth"));
        Integer screenH = intVal(call(win, "getScreenHeight"));
        o.add("window_screen_width", num(screenW));
        o.add("window_screen_height", num(screenH));
        // window_x/y come from Window#getX/getY on every supported version; the OS
        // window client size is the same screen-coordinate size as getScreenWidth/Height.
        o.add("window_x", num(intVal(call(win, "getX"))));
        o.add("window_y", num(intVal(call(win, "getY"))));
        o.add("window_width", num(screenW));
        o.add("window_height", num(screenH));
        return o;
    }

    // ------------------------------------------------------------------
    // Player / inventory
    // ------------------------------------------------------------------

    private static void addPlayer(Object mc, JsonObject root) {
        Object p = field(mc, "player");
        Object level = field(mc, "level");
        boolean hasPlayer = p != null && p != MISSING;
        boolean hasLevel = level != null && level != MISSING;
        if (!hasPlayer) {
            root.addProperty("inWorld", false);
            root.addProperty("dimension", (String) null);
            root.add("gameTime", JsonNull.INSTANCE);
            root.add("dayTime", JsonNull.INSTANCE);
            root.add("player", JsonNull.INSTANCE);
            root.add("hotbar", new JsonArray());
            root.add("inventory", new JsonArray());
            root.add("armor", new JsonArray());
            root.add("offhandItems", new JsonArray());
            JsonObject sum = new JsonObject();
            sum.addProperty("occupiedSlots", 0);
            sum.addProperty("totalItems", 0);
            sum.add("counts", new JsonObject());
            sum.add("items", new JsonArray());
            root.add("inventorySummary", sum);
            return;
        }
        root.addProperty("inWorld", hasPlayer && hasLevel);
        String dim = null;
        Long gameTime = null;
        Long dayTime = null;
        if (hasLevel) {
            try {
                Object dk = call(level, "dimension");
                if (dk != null && dk != MISSING) {
                    Object loc = call(dk, "location");
                    if (loc == null || loc == MISSING) {
                        loc = call(dk, "identifier"); // 26.x renamed ResourceLocation -> Identifier
                    }
                    if (loc != null && loc != MISSING) {
                        dim = String.valueOf(loc);
                    }
                }
            } catch (Throwable ignored) {
            }
            gameTime = longVal(call(level, "getGameTime"));
            dayTime = longVal(call(level, "getDayTime"));
        }
        root.addProperty("dimension", dim);
        root.add("gameTime", num(gameTime));
        root.add("dayTime", num(dayTime));

        JsonObject po = new JsonObject();
        String pname = str(call(p, "getScoreboardName"));
        if (pname == null) {
            Object gp = call(p, "getGameProfile");
            if (gp != null && gp != MISSING) {
                Object n = call(gp, "name");
                if (n == null || n == MISSING) {
                    n = call(gp, "getName");
                }
                pname = str(n);
            }
        }
        po.addProperty("name", pname);
        Object uuid = call(p, "getUUID");
        po.addProperty("uuid", uuid != null && uuid != MISSING ? String.valueOf(uuid) : null);
        po.add("x", num(doubleVal(call(p, "getX"))));
        po.add("y", num(doubleVal(call(p, "getY"))));
        po.add("z", num(doubleVal(call(p, "getZ"))));
        po.add("yaw", num(doubleVal(call(p, "getYRot"))));
        po.add("pitch", num(doubleVal(call(p, "getXRot"))));

        String gm = null;
        Object gameMode = field(mc, "gameMode");
        if (gameMode != null && gameMode != MISSING) {
            Object gt = call(gameMode, "getPlayerMode");
            if (gt != null && gt != MISSING) {
                Object nm = call(gt, "getName");
                if (nm instanceof CharSequence cs) {
                    gm = cs.toString();
                } else {
                    String en = enumName(gt);
                    gm = en != null ? en.toLowerCase(java.util.Locale.ROOT) : null;
                }
            }
        }
        if (gm == null) {
            Boolean creative = boolVal(call(p, "isCreative"));
            Boolean spectator = boolVal(call(p, "isSpectator"));
            gm = Boolean.TRUE.equals(creative) ? "creative" : (Boolean.TRUE.equals(spectator) ? "spectator" : "survival");
        }
        po.addProperty("gamemode", gm);
        Object creative = call(p, "isCreative");
        if (creative instanceof Boolean b) {
            po.addProperty("creative", b);
        }
        Object spectator = call(p, "isSpectator");
        if (spectator instanceof Boolean b) {
            po.addProperty("spectator", b);
        }

        Object inv = call(p, "getInventory");
        int selected = -1;
        if (inv != null && inv != MISSING) {
            Integer s = intVal(field(inv, "selected"));
            if (s == null) {
                s = intVal(call(inv, "getSelectedSlot"));
            }
            if (s != null) {
                selected = s;
            }
        }
        po.addProperty("selectedSlot", selected);

        Object hp = call(p, "getHealth");
        if (hp instanceof Number n) {
            po.addProperty("health", n.doubleValue());
        }
        Object mhp = call(p, "getMaxHealth");
        if (mhp instanceof Number n) {
            po.addProperty("maxHealth", n.doubleValue());
        }
        Object fd = call(p, "getFoodData");
        if (fd != null && fd != MISSING) {
            Object fl = call(fd, "getFoodLevel");
            if (fl instanceof Number n) {
                po.addProperty("foodLevel", n.intValue());
            }
        }
        Integer xp = intVal(field(p, "experienceLevel"));
        if (xp != null) {
            po.addProperty("experienceLevel", xp);
        }
        Object og = call(p, "onGround");
        if (og instanceof Boolean b) {
            po.addProperty("onGround", b);
        }
        Object mainHand = call(p, "getMainHandItem");
        po.add("mainHand", ItemSummary.of(mainHand == MISSING ? null : mainHand));
        Object offHand = call(p, "getOffhandItem");
        po.add("offhand", ItemSummary.of(offHand == MISSING ? null : offHand));
        root.add("player", po);

        JsonArray hotbar = new JsonArray();
        JsonArray inventory = new JsonArray();
        JsonArray armor = new JsonArray();
        JsonArray offhandItems = new JsonArray();
        JsonObject counts = new JsonObject();
        JsonArray nonEmpty = new JsonArray();
        int occupied = 0;
        long totalItems = 0;

        List<?> items = invItems(inv);
        for (int i = 0; i < 36; i++) {
            Object st = (i < items.size()) ? items.get(i) : null;
            if (st == MISSING) {
                st = null;
            }
            JsonObject io = ItemSummary.of(st);
            io.addProperty("slot", i);
            inventory.add(io);
            if (i < 9) {
                JsonObject ho = io.deepCopy();
                ho.addProperty("hotbarSlot", i);
                hotbar.add(ho);
            }
            if (!stackIsEmpty(st)) {
                occupied++;
                long cnt = countOf(st);
                totalItems += cnt;
                String id = io.get("id").getAsString();
                int prev = counts.has(id) ? counts.get(id).getAsInt() : 0;
                counts.addProperty(id, prev + (int) cnt);
                JsonObject ne = io.deepCopy();
                ne.addProperty("area", i < 9 ? "hotbar" : "inventory");
                nonEmpty.add(ne);
            }
        }

        // armor / offhand exist on 1.18.2-1.21.1 (and are absent on 26.x, whose
        // Inventory keeps equipment separately); absent fields simply yield [].
        List<?> armorList = invFieldList(inv, "armor");
        for (int i = 0; i < armorList.size() && i < 8; i++) {
            Object st = armorList.get(i);
            JsonObject ao = ItemSummary.of(st);
            ao.addProperty("armorSlot", i);
            armor.add(ao);
            if (!stackIsEmpty(st)) {
                occupied++;
                long cnt = countOf(st);
                totalItems += cnt;
                String id = ao.get("id").getAsString();
                int prev = counts.has(id) ? counts.get(id).getAsInt() : 0;
                counts.addProperty(id, prev + (int) cnt);
                JsonObject ne = ao.deepCopy();
                ne.addProperty("slot", "armor:" + i);
                ne.addProperty("area", "armor");
                nonEmpty.add(ne);
            }
        }
        List<?> offhandList = invFieldList(inv, "offhand");
        for (int i = 0; i < offhandList.size() && i < 4; i++) {
            Object st = offhandList.get(i);
            JsonObject oo = ItemSummary.of(st);
            oo.addProperty("offhandSlot", i);
            offhandItems.add(oo);
            if (!stackIsEmpty(st)) {
                occupied++;
                long cnt = countOf(st);
                totalItems += cnt;
                String id = oo.get("id").getAsString();
                int prev = counts.has(id) ? counts.get(id).getAsInt() : 0;
                counts.addProperty(id, prev + (int) cnt);
                JsonObject ne = oo.deepCopy();
                ne.addProperty("slot", "offhand:" + i);
                ne.addProperty("area", "offhand");
                nonEmpty.add(ne);
            }
        }

        root.add("hotbar", hotbar);
        root.add("inventory", inventory);
        root.add("armor", armor);
        root.add("offhandItems", offhandItems);
        JsonObject sum = new JsonObject();
        sum.addProperty("occupiedSlots", occupied);
        sum.addProperty("totalItems", totalItems);
        sum.add("counts", counts);
        sum.add("items", nonEmpty);
        root.add("inventorySummary", sum);
    }

    /** Inventory items: 1.18.2-1.21.1 public field items; 26.x getNonEquipmentItems() (field is private). */
    private static List<?> invItems(Object inv) {
        if (inv == null || inv == MISSING) {
            return List.of();
        }
        Object fromField = field(inv, "items");
        if (fromField instanceof List<?> l) {
            return l;
        }
        if (fromField instanceof Collection<?> c) {
            return new ArrayList<>(c);
        }
        Object ne = call(inv, "getNonEquipmentItems");
        if (ne instanceof Collection<?> c) {
            return new ArrayList<>(c);
        }
        return List.of();
    }

    private static List<?> invFieldList(Object inv, String name) {
        if (inv == null || inv == MISSING) {
            return List.of();
        }
        Object v = field(inv, name);
        if (v instanceof List<?> l) {
            return l;
        }
        if (v instanceof Collection<?> c) {
            return new ArrayList<>(c);
        }
        return List.of();
    }

    static boolean stackIsEmpty(Object st) {
        if (st == null || st == MISSING) {
            return true;
        }
        Object e = call(st, "isEmpty");
        if (e instanceof Boolean b) {
            return b;
        }
        Object c = call(st, "getCount");
        if (c instanceof Number n) {
            return n.intValue() <= 0;
        }
        return true;
    }

    private static long countOf(Object st) {
        Object c = call(st, "getCount");
        if (c instanceof Number n) {
            return n.longValue();
        }
        return 0;
    }

    // ------------------------------------------------------------------
    // Screen dispatch
    // ------------------------------------------------------------------

    private static String screenType(Object s) {
        for (Class<?> c = s.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getSimpleName();
            for (String known : KNOWN_SCREENS) {
                if (known.equals(n)) {
                    return known;
                }
            }
        }
        return s.getClass().getSimpleName();
    }

    private static JsonElement screenSnapshot(Object s, String type) {
        if (type == null) {
            type = screenType(s);
        }
        switch (type) {
            case "CsboxScreen":
                return snapshotCsbox(s);
            case "TerminalScreen":
                return snapshotTerminal(s);
            case "WeaponCrateScreen":
                return snapshotWeaponCrate(s);
            case "CsboxBulkOverviewScreen":
                return snapshotBulkOverview(s);
            case "CsboxBulkResultScreen":
                return snapshotBulkResult(s);
            case "CsboxProgressScreen":
                return snapshotProgress(s);
            case "TerminalBootScreen":
                return snapshotTerminalBoot(s);
            default:
                return snapshotGeneric(s, type);
        }
    }

    private static JsonObject snapshotGeneric(Object s, String type) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("class", s.getClass().getName());
        Object menu = field(s, "menu");
        if (menu != null && menu != MISSING) {
            o.addProperty("menu_class", menu.getClass().getName());
            Integer cid = intVal(field(menu, "containerId"));
            if (cid != null) {
                o.addProperty("containerId", cid);
            }
        }
        return o;
    }

    // ------------------------------------------------------------------
    // CsboxScreen
    // ------------------------------------------------------------------

    private static JsonObject snapshotCsbox(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "CsboxScreen");
        List<String> errs = new ArrayList<>();
        o.add("syncRequestId", num(longVal(field(s, "syncRequestId", errs))));
        Object expected = field(s, "expectedBoxId", errs);
        String expectedStr = null;
        if (expected instanceof Optional<?> opt) {
            expectedStr = opt.map(String::valueOf).orElse(null);
        } else if (expected != null && expected != MISSING) {
            expectedStr = String.valueOf(expected);
        }
        o.addProperty("expectedBoxId", expectedStr);
        o.addProperty("hasExpectedBoxId", expectedStr != null);
        o.addProperty("openClicked", boolVal(field(s, "openClicked", errs)));
        o.addProperty("boxEmpty", boolVal(field(s, "boxEmpty", errs)));
        o.addProperty("hint", textOf(field(s, "hint", errs)));
        o.addProperty("hintTicks", intVal(field(s, "hintTicks", errs)));
        o.addProperty("page", intVal(field(s, "page", errs)));
        o.addProperty("boxKeyCount", intVal(field(s, "boxKeyCount", errs)));
        o.addProperty("pityRemaining", intVal(field(s, "pityRemaining", errs)));
        Object itemGroup = field(s, "itemGroup", errs);
        if (itemGroup instanceof Map<?, ?> m) {
            o.addProperty("itemGroupSize", m.size());
        } else {
            o.add("itemGroupSize", JsonNull.INSTANCE);
        }
        // Prefer the screen's own helpers (same as the render path); fall back to cached fields.
        Integer rCount = intVal(callT(s, "renderableCount", errs));
        if (rCount == null) {
            rCount = intVal(field(s, "cachedRenderableCount", errs));
        }
        Integer pCount = intVal(callT(s, "pageCount", errs));
        if (pCount == null) {
            pCount = intVal(field(s, "cachedPageCount", errs));
        }
        o.add("renderableCount", num(rCount));
        o.add("pageCount", num(pCount));
        o.add("cachedRenderableCount", num(intVal(field(s, "cachedRenderableCount", errs))));
        o.add("cachedPageCount", num(intVal(field(s, "cachedPageCount", errs))));

        Object itemsObj = field(s, "itemsList", errs);
        Object gradesObj = field(s, "gradeList", errs);
        List<?> items = asList(itemsObj);
        List<?> grades = asList(gradesObj);
        JsonArray itemsArr = stackGradeItems(items, grades);
        JsonArray gradesArr = new JsonArray();
        for (int i = 0; i < grades.size(); i++) {
            Integer g = intVal(grades.get(i));
            if (g != null) {
                gradesArr.add(g);
            }
        }
        o.add("itemsList", itemsArr);
        o.add("gradeList", gradesArr);
        o.addProperty("itemCount", itemsArr.size());

        Object menu = field(s, "inspectMenu", errs);
        if (menu != null && menu != MISSING) {
            JsonObject mo = new JsonObject();
            mo.addProperty("open", boolVal(field(menu, "open", errs)));
            mo.addProperty("x", intVal(field(menu, "x", errs)));
            mo.addProperty("y", intVal(field(menu, "y", errs)));
            mo.addProperty("w", intVal(field(menu, "w", errs)));
            mo.addProperty("h", intVal(field(menu, "h", errs)));
            Object isOpen = call(menu, "isOpen");
            if (isOpen instanceof Boolean b) {
                mo.addProperty("isOpen", b);
            }
            o.add("inspectMenu", mo);
        } else {
            o.add("inspectMenu", JsonNull.INSTANCE);
        }
        Object rc = field(s, "rightClickedItem", errs);
        o.add("rightClickedItem", stackIsEmpty(rc) ? JsonNull.INSTANCE : ItemSummary.of(rc));
        o.addProperty("rightClickedGrade", intVal(field(s, "rightClickedGrade", errs)));
        o.addProperty("hoverCell", intVal(field(s, "hoverCell", errs)));
        o.addProperty("hoverSoundCell", intVal(field(s, "hoverSoundCell", errs)));
        Object keys = field(s, "acceptedKeyRls", errs);
        o.add("acceptedKeys", keys instanceof Collection<?> c ? strings(c) : new JsonArray());
        Object itemMenu = field(s, "itemMenu", errs);
        o.add("itemMenu", stackIsEmpty(itemMenu) ? JsonNull.INSTANCE : ItemSummary.of(itemMenu));
        Object itemKey = field(s, "itemKey", errs);
        o.add("itemKey", stackIsEmpty(itemKey) ? JsonNull.INSTANCE : ItemSummary.of(itemKey));
        o.addProperty("animFromPage", intVal(field(s, "animFromPage", errs)));
        o.addProperty("animToPage", intVal(field(s, "animToPage", errs)));
        o.addProperty("animTicks", intVal(field(s, "animTicks", errs)));
        o.addProperty("animDir", intVal(field(s, "animDir", errs)));
        o.addProperty("enterTicks", intVal(field(s, "enterTicks", errs)));
        addErrors(o, errs);
        return o;
    }

    // ------------------------------------------------------------------
    // TerminalScreen
    // ------------------------------------------------------------------

    private static JsonObject snapshotTerminal(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "TerminalScreen");
        List<String> errs = new ArrayList<>();
        o.addProperty("stateReceived", boolVal(field(s, "stateReceived", errs)));
        o.addProperty("terminalUid", str(field(s, "terminalUid", errs)));
        o.addProperty("closeSynced", boolVal(field(s, "closeSynced", errs)));
        o.add("requestId", num(longVal(field(s, "requestId", errs))));
        o.add("nowMs", num(longVal(field(s, "nowMs", errs))));
        o.addProperty("offerEntryCount", intVal(field(s, "offerEntryCount", errs)));
        o.addProperty("pendingBuyWear", floatVal(field(s, "pendingBuyWear", errs)));
        o.add("buyRequestId", num(longVal(field(s, "buyRequestId", errs))));
        o.add("buySentAtMs", num(longVal(field(s, "buySentAtMs", errs))));
        o.add("openSentAtMs", num(longVal(field(s, "openSentAtMs", errs))));
        o.addProperty("rearmOnShow", boolVal(field(s, "rearmOnShow", errs)));
        Object terminalStack = field(s, "terminalStack", errs);
        o.add("terminalStack", stackIsEmpty(terminalStack) ? JsonNull.INSTANCE : ItemSummary.of(terminalStack));

        Object model = field(s, "model", errs);
        JsonObject pj = null;
        if (model != null && model != MISSING) {
            JsonObject m = new JsonObject();
            String status = enumName(callT(model, "status", errs));
            Integer round = intVal(callT(model, "round", errs));
            Integer cap = intVal(callT(model, "cap", errs));
            m.addProperty("status", status);
            m.addProperty("round", round);
            m.addProperty("cap", cap);
            pj = pendingJson(callT(model, "pending", errs));
            m.add("pending", pj != null ? pj : JsonNull.INSTANCE);
            m.add("countdownDeadlineMs", num(longVal(callT(model, "countdownDeadlineMs", errs))));
            m.add("roundStartMs", num(longVal(callT(model, "roundStartMs", errs))));
            m.add("generation", num(longVal(callT(model, "generation", errs))));
            m.addProperty("roundCap", intVal(field(model, "roundCap", errs)));
            m.add("timeoutMs", num(longVal(field(model, "timeoutMs", errs))));
            Object hist = callT(model, "history", errs);
            if (hist instanceof Collection<?> hc) {
                m.addProperty("historySize", hc.size());
            } else {
                m.add("historySize", JsonNull.INSTANCE);
            }
            Object lastOffer = callT(model, "lastOfferEntry", errs);
            if (lastOffer != null && lastOffer != MISSING) {
                JsonObject lo = new JsonObject();
                Object loRound = call(lastOffer, "round");
                if (loRound == MISSING) {
                    Object offer = call(lastOffer, "offer");
                    if (offer != null && offer != MISSING) {
                        loRound = call(offer, "round");
                    }
                }
                lo.add("round", num(intVal(loRound)));
                lo.addProperty("textKey", str(call(lastOffer, "textKey")));
                lo.add("atMs", num(longVal(call(lastOffer, "atMs"))));
                lo.addProperty("status", intVal(call(lastOffer, "status")));
                m.add("lastOfferEntry", lo);
            } else {
                m.add("lastOfferEntry", JsonNull.INSTANCE);
            }
            o.add("model", m);
            o.addProperty("status", status);
            o.addProperty("round", round);
            o.addProperty("cap", cap);
            o.add("pending", pj != null ? pj : JsonNull.INSTANCE);
        } else {
            o.add("model", JsonNull.INSTANCE);
            o.addProperty("status", (String) null);
            o.add("round", JsonNull.INSTANCE);
            o.add("cap", JsonNull.INSTANCE);
            o.add("pending", JsonNull.INSTANCE);
        }

        Object ab = field(s, "actionBar", errs);
        if (ab != null && ab != MISSING) {
            JsonObject a = new JsonObject();
            for (String f : new String[]{"acceptX", "acceptY", "acceptW", "acceptH",
                    "rejectX", "rejectY", "rejectW", "rejectH",
                    "capX", "capY", "capW", "capH", "infoX", "infoY"}) {
                a.addProperty(f, intVal(field(ab, f, errs)));
            }
            Object pill = field(ab, "pressPill", errs);
            a.addProperty("pressPill", pill == null || pill == MISSING ? null : enumName(pill));
            a.addProperty("capOpen", boolVal(field(ab, "capOpen", errs)));
            Object open = callT(ab, "isOpen", errs);
            if (open instanceof Boolean b) {
                a.addProperty("dropdownOpen", b);
            }
            a.add("pressStartMs", num(longVal(field(ab, "pressStartMs", errs))));
            a.addProperty("lastCounterText", str(field(ab, "lastCounterText", errs)));
            a.add("counterFlipAtMs", num(longVal(field(ab, "counterFlipAtMs", errs))));
            o.add("actionBar", a);
        } else {
            o.add("actionBar", JsonNull.INSTANCE);
        }

        Object cr = field(s, "chatRegion", errs);
        if (cr != null && cr != MISSING) {
            JsonObject c = new JsonObject();
            c.addProperty("scrollOffset", intVal(field(cr, "scrollOffset", errs)));
            c.addProperty("maxScroll", intVal(field(cr, "maxScroll", errs)));
            c.addProperty("userScrolled", boolVal(field(cr, "userScrolled", errs)));
            o.add("chatRegion", c);
        } else {
            o.add("chatRegion", JsonNull.INSTANCE);
        }

        o.add("offerRegion", dumpFields(field(s, "offerRegion", errs), 2, errs));
        o.add("bottomRow", dumpFields(field(s, "bottomRow", errs), 2, errs));

        Object cd = field(s, "confirmDialog", errs);
        if (cd != null && cd != MISSING) {
            JsonObject c = new JsonObject();
            Object io = callT(cd, "isOpen", errs);
            if (io instanceof Boolean b) {
                c.addProperty("open", b);
            } else {
                c.add("open", JsonNull.INSTANCE);
            }
            Object iw = callT(cd, "isWaiting", errs);
            if (iw instanceof Boolean b) {
                c.addProperty("waiting", b);
            } else {
                c.add("waiting", JsonNull.INSTANCE);
            }
            c.addProperty("state", enumName(field(cd, "state", errs)));
            for (String f : new String[]{"confirmX", "confirmY", "confirmW", "confirmH",
                    "cancelX", "cancelY", "cancelW", "cancelH", "price", "basePrice"}) {
                c.addProperty(f, intVal(field(cd, f, errs)));
            }
            c.addProperty("wearVal", floatVal(field(cd, "wearVal", errs)));
            Object stack = field(cd, "itemStack", errs);
            if (!stackIsEmpty(stack)) {
                c.add("itemStack", ItemSummary.of(stack));
            }
            o.add("confirmDialog", c);
        } else {
            o.add("confirmDialog", JsonNull.INSTANCE);
        }
        addErrors(o, errs);
        return o;
    }

    private static JsonObject pendingJson(Object pending) {
        if (pending == null || pending == MISSING) {
            return null;
        }
        JsonObject p = new JsonObject();
        p.addProperty("round", intVal(call(pending, "round")));
        p.addProperty("skinIdx", intVal(call(pending, "skinIdx")));
        p.addProperty("wearVal", floatVal(call(pending, "wearVal")));
        p.addProperty("style", intVal(call(pending, "style")));
        p.addProperty("no", intVal(call(pending, "no")));
        p.addProperty("pattern", intVal(call(pending, "pattern")));
        p.addProperty("finalRound", boolVal(call(pending, "finalRound")));
        return p;
    }

    // ------------------------------------------------------------------
    // WeaponCrateScreen
    // ------------------------------------------------------------------

    private static JsonObject snapshotWeaponCrate(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "WeaponCrateScreen");
        List<String> errs = new ArrayList<>();
        o.addProperty("query", str(field(s, "query", errs)));
        o.addProperty("page", intVal(field(s, "page", errs)));
        o.addProperty("suppressResponder", boolVal(field(s, "suppressResponder", errs)));
        Object sb = field(s, "searchBox", errs);
        if (sb != null && sb != MISSING) {
            Object v = callT(sb, "getValue", errs);
            if (v instanceof CharSequence cs) {
                o.addProperty("searchBoxValue", cs.toString());
            } else {
                o.add("searchBoxValue", JsonNull.INSTANCE);
            }
        } else {
            o.add("searchBoxValue", JsonNull.INSTANCE);
        }
        Object menu = field(s, "menu", errs);
        if (menu == null || menu == MISSING) {
            menu = callT(s, "getMenu", errs);
        }
        if (menu != null && menu != MISSING) {
            JsonObject m = new JsonObject();
            m.addProperty("class", menu.getClass().getName());
            m.addProperty("containerId", intVal(field(menu, "containerId", errs)));
            m.addProperty("clientTotalStored", intVal(field(menu, "clientTotalStored", errs)));
            m.addProperty("clientPageCount", intVal(field(menu, "clientPageCount", errs)));
            m.addProperty("viewQuery", str(field(menu, "viewQuery", errs)));
            m.addProperty("viewPage", intVal(field(menu, "viewPage", errs)));
            Object stacks = field(menu, "clientStacks", errs);
            JsonArray sa = new JsonArray();
            int nonEmpty = 0;
            for (int i = 0; i < lengthOf(stacks); i++) {
                Object st = elementAt(stacks, i);
                JsonObject io = ItemSummary.of(st);
                io.addProperty("slot", i);
                if (!stackIsEmpty(st)) {
                    nonEmpty++;
                }
                sa.add(io);
            }
            m.add("clientStacks", sa);
            m.addProperty("clientStackCount", sa.size());
            m.addProperty("clientStacksNonEmpty", nonEmpty);
            Object counts = field(menu, "clientCounts", errs);
            JsonArray ca = new JsonArray();
            for (int i = 0; i < lengthOf(counts); i++) {
                Integer v = intVal(elementAt(counts, i));
                if (v != null) {
                    ca.add(v);
                }
            }
            m.add("clientCounts", ca);
            o.add("menu", m);
        } else {
            o.add("menu", JsonNull.INSTANCE);
        }
        addErrors(o, errs);
        return o;
    }

    // ------------------------------------------------------------------
    // Bulk screens
    // ------------------------------------------------------------------

    private static JsonObject snapshotBulkOverview(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "CsboxBulkOverviewScreen");
        List<String> errs = new ArrayList<>();
        o.addProperty("boxCount", intVal(field(s, "boxCount", errs)));
        o.addProperty("keyCount", intVal(field(s, "keyCount", errs)));
        o.addProperty("openableCount", intVal(field(s, "openableCount", errs)));
        o.add("lastRecountTick", num(longVal(field(s, "lastRecountTick", errs))));
        o.addProperty("keyId", str(field(s, "keyId", errs)));
        Object keys = field(s, "acceptedKeyIds", errs);
        o.add("acceptedKeyIds", keys instanceof Collection<?> c ? strings(c) : new JsonArray());
        Object tb = field(s, "templateBox", errs);
        o.add("templateBox", stackIsEmpty(tb) ? JsonNull.INSTANCE : ItemSummary.of(tb));
        o.addProperty("cachedKeyName", str(field(s, "cachedKeyName", errs)));
        o.addProperty("cachedBoxName", textOf(field(s, "cachedBoxName", errs)));
        addErrors(o, errs);
        return o;
    }

    private static JsonObject snapshotBulkResult(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "CsboxBulkResultScreen");
        List<String> errs = new ArrayList<>();
        Object itemsObj = field(s, "allItems", errs);
        Object gradesObj = field(s, "allGrades", errs);
        List<?> items = asList(itemsObj);
        List<?> grades = asList(gradesObj);
        JsonArray itemsArr = stackGradeItems(items, grades);
        JsonArray gradesArr = new JsonArray();
        for (int i = 0; i < grades.size(); i++) {
            Integer g = intVal(grades.get(i));
            if (g != null) {
                gradesArr.add(g);
            }
        }
        o.add("allItems", itemsArr);
        o.add("allGrades", gradesArr);
        o.addProperty("itemCount", itemsArr.size());
        Object visible = field(s, "visible", errs);
        if (visible instanceof Collection<?> c) {
            o.addProperty("visibleSize", c.size());
        } else {
            o.add("visibleSize", JsonNull.INSTANCE);
        }
        o.addProperty("cursor", intVal(field(s, "cursor", errs)));
        o.addProperty("showAllItems", boolVal(field(s, "showAllItems", errs)));
        o.addProperty("showAllTick", intVal(field(s, "showAllTick", errs)));
        o.addProperty("gridScroll", intVal(field(s, "gridScroll", errs)));
        o.addProperty("gridCacheBuilt", boolVal(field(s, "gridCacheBuilt", errs)));
        o.add("gridConsolidated", itemMapArray(field(s, "gridConsolidated", errs)));
        o.add("gridGradeMap", itemGradeArray(field(s, "gridGradeMap", errs)));
        o.add("gridOrdered", itemEntryArray(field(s, "gridOrdered", errs)));
        addErrors(o, errs);
        return o;
    }

    private static JsonArray itemMapArray(Object obj) {
        JsonArray arr = new JsonArray();
        if (obj instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (isItemStack(e.getKey())) {
                    JsonObject io = ItemSummary.of(e.getKey());
                    Integer agg = intVal(e.getValue());
                    if (agg != null) {
                        io.addProperty("aggregatedCount", agg);
                        io.addProperty("count", agg);
                    }
                    arr.add(io);
                }
            }
        }
        return arr;
    }

    private static JsonArray itemGradeArray(Object obj) {
        JsonArray arr = new JsonArray();
        if (obj instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (isItemStack(e.getKey())) {
                    JsonObject io = ItemSummary.of(e.getKey());
                    io.addProperty("grade", intVal(e.getValue()));
                    arr.add(io);
                }
            }
        }
        return arr;
    }

    private static JsonArray itemEntryArray(Object obj) {
        JsonArray arr = new JsonArray();
        if (obj instanceof Collection<?> col) {
            for (Object o : col) {
                if (o instanceof Map.Entry<?, ?> e && isItemStack(e.getKey())) {
                    JsonObject io = ItemSummary.of(e.getKey());
                    Integer agg = intVal(e.getValue());
                    if (agg != null) {
                        io.addProperty("aggregatedCount", agg);
                    }
                    arr.add(io);
                }
            }
        }
        return arr;
    }

    private static boolean isItemStack(Object o) {
        return o != null && o != MISSING && "ItemStack".equals(o.getClass().getSimpleName());
    }

    // ------------------------------------------------------------------
    // Progress / boot screens
    // ------------------------------------------------------------------

    private static JsonObject snapshotProgress(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "CsboxProgressScreen");
        List<String> errs = new ArrayList<>();
        for (String k : new String[]{"expectedRequestId", "startTime", "openTime", "lastTickSoundMs"}) {
            o.add(k, num(longVal(field(s, k, errs))));
        }
        for (String k : new String[]{"totalTicks", "startSwitch", "startWidth", "targetScroll",
                "serverWinningIndex", "resultGrade", "waitingTicks", "rejectedTicks",
                "waitingBulkTicks", "quietBulkTicks"}) {
            o.addProperty(k, intVal(field(s, k, errs)));
        }
        o.addProperty("startSwitchBool", boolVal(field(s, "startSwitch", errs)));
        o.addProperty("rejected", boolVal(field(s, "rejected", errs)));
        o.addProperty("skipRequested", boolVal(field(s, "skipRequested", errs)));
        Object ri = field(s, "resultItem", errs);
        o.add("resultItem", stackIsEmpty(ri) ? JsonNull.INSTANCE : ItemSummary.of(ri));
        JsonArray bi = stackGradeItems(asList(field(s, "bulkItems", errs)), asList(field(s, "bulkGrades", errs)));
        o.add("bulkItems", bi);
        o.addProperty("bulkItemCount", bi.size());
        List<?> itemInput = asList(field(s, "itemInput", errs));
        JsonArray ii = new JsonArray();
        for (Object it : itemInput) {
            if (!stackIsEmpty(it)) {
                ii.add(ItemSummary.of(it));
            }
        }
        o.add("itemInput", ii);
        o.addProperty("itemInputCount", ii.size());
        addErrors(o, errs);
        return o;
    }

    private static JsonObject snapshotTerminalBoot(Object s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "TerminalBootScreen");
        List<String> errs = new ArrayList<>();
        o.addProperty("boxEmpty", boolVal(field(s, "boxEmpty", errs)));
        o.addProperty("boxName", textOf(field(s, "boxName", errs)));
        o.addProperty("page", intVal(field(s, "page", errs)));
        o.addProperty("enterTicks", intVal(field(s, "enterTicks", errs)));
        JsonArray itemsArr = stackGradeItems(asList(field(s, "itemsList", errs)), asList(field(s, "gradeList", errs)));
        JsonArray gradesArr = new JsonArray();
        List<?> grades = asList(field(s, "gradeList", errs));
        for (int i = 0; i < grades.size(); i++) {
            Integer g = intVal(grades.get(i));
            if (g != null) {
                gradesArr.add(g);
            }
        }
        o.add("itemsList", itemsArr);
        o.add("gradeList", gradesArr);
        o.addProperty("itemCount", itemsArr.size());
        Object ts = field(s, "terminalStack", errs);
        o.add("terminalStack", stackIsEmpty(ts) ? JsonNull.INSTANCE : ItemSummary.of(ts));
        addErrors(o, errs);
        return o;
    }

    // ------------------------------------------------------------------
    // csgobox registries + config files (reflective)
    // ------------------------------------------------------------------

    private static JsonObject csgoboxInfo(Object mc) {
        JsonObject cg = new JsonObject();
        List<String> errs = new ArrayList<>();
        String module = BridgeCore.module();
        String moduleLabel = module != null ? module : "<module>";

        // ---- BoxRegistry ----
        JsonArray boxes = new JsonArray();
        try {
            Class<?> br = BridgeCore.csboxClass("box.BoxRegistry");
            if (br == null) {
                errs.add("BoxRegistry: class not found (com.reclizer.csgobox." + moduleLabel + ".box.BoxRegistry)");
            } else {
                List<String> sub = new ArrayList<>();
                Object all = staticCallT(br, "getAll", sub);
                errs.addAll(sub);
                if (all instanceof Collection<?> col) {
                    for (Object def : col) {
                        if (def == null) {
                            continue;
                        }
                        JsonObject b = new JsonObject();
                        b.addProperty("id", str(call(def, "id")));
                        b.addProperty("name", textOf(call(def, "name")));
                        b.addProperty("type", str(call(def, "type")));
                        String key = str(call(def, "keyItem"));
                        if (key != null) {
                            b.addProperty("keyItem", key);
                        }
                        Object term = call(def, "isTerminal");
                        if (term instanceof Boolean bo) {
                            b.addProperty("terminal", bo);
                        }
                        Object en = call(def, "enabled");
                        if (en instanceof Boolean bo) {
                            b.addProperty("enabled", bo);
                        }
                        Object grades = call(def, "grades");
                        if (grades instanceof Collection<?> gc) {
                            b.addProperty("gradeCount", gc.size());
                        }
                        boxes.add(b);
                    }
                } else if (all == MISSING) {
                    errs.add("BoxRegistry.getAll(): missing or failed");
                }
            }
        } catch (Throwable t) {
            errs.add("BoxRegistry: " + brief(t));
        }
        cg.add("boxes", boxes);
        cg.addProperty("boxCount", boxes.size());

        // ---- PriceTableRegistry (common, loader-neutral package) ----
        try {
            Class<?> ptr = loadClass("com.reclizer.csgobox.box.PriceTableRegistry");
            if (ptr == null) {
                errs.add("PriceTableRegistry: class not found (com.reclizer.csgobox.box.PriceTableRegistry)");
                cg.addProperty("priceCount", 0);
                cg.addProperty("priceHash", "");
                cg.add("quoteCaps", new JsonArray());
                cg.add("priceEntries", new JsonObject());
                cg.addProperty("priceEntryCount", 0);
            } else {
                List<String> sub = new ArrayList<>();
                Object table = staticCallT(ptr, "get", sub);
                errs.addAll(sub);
                int priceCount = 0;
                String priceHash = "";
                JsonObject prices = new JsonObject();
                if (table != null && table != MISSING) {
                    Integer sz = intVal(call(table, "size"));
                    priceCount = sz != null ? sz : 0;
                    String h = str(call(table, "hash"));
                    priceHash = h != null ? h : "";
                    Object entriesObj = callT(table, "entries", sub);
                    if (entriesObj instanceof Map<?, ?> em) {
                        for (Map.Entry<?, ?> e : em.entrySet()) {
                            Object range = e.getValue();
                            JsonObject pr = new JsonObject();
                            if (range != null && range != MISSING) {
                                pr.add("min", num(intVal(call(range, "min"))));
                                pr.add("max", num(intVal(call(range, "max"))));
                                pr.add("unpriced", boolEl(boolVal(call(range, "isUnpriced"))));
                                String disp = str(call(range, "toDisplayString"));
                                if (disp != null) {
                                    pr.addProperty("display", disp);
                                }
                            }
                            prices.add(String.valueOf(e.getKey()), pr);
                        }
                    }
                    errs.addAll(sub);
                } else if (table == MISSING) {
                    errs.add("PriceTableRegistry.get(): missing or failed");
                }
                Object caps = staticCallT(ptr, "quoteCaps", sub);
                errs.addAll(sub);
                int[] capsArr = caps instanceof int[] ia ? ia : new int[0];
                cg.addProperty("priceCount", priceCount);
                cg.addProperty("priceHash", priceHash);
                cg.add("quoteCaps", Reflect.ints(capsArr));
                cg.add("priceEntries", prices);
                cg.addProperty("priceEntryCount", prices.size());
            }
        } catch (Throwable t) {
            errs.add("PriceTableRegistry: " + brief(t));
            cg.addProperty("priceCount", 0);
            cg.addProperty("priceHash", "");
            cg.add("quoteCaps", new JsonArray());
            cg.add("priceEntries", new JsonObject());
            cg.addProperty("priceEntryCount", 0);
        }

        // ---- TextBlocksRegistry (common, loader-neutral package) ----
        JsonArray textBlocks = new JsonArray();
        try {
            Class<?> tbr = loadClass("com.reclizer.csgobox.box.text.TextBlocksRegistry");
            if (tbr == null) {
                errs.add("TextBlocksRegistry: class not found (com.reclizer.csgobox.box.text.TextBlocksRegistry)");
            } else {
                List<String> sub = new ArrayList<>();
                Object merged = staticCallT(tbr, "get", sub);
                errs.addAll(sub);
                if (merged != null && merged != MISSING) {
                    Object blocks = callT(merged, "blocks", sub);
                    errs.addAll(sub);
                    if (blocks instanceof List<?> bl) {
                        for (Object compiled : bl) {
                            if (compiled == null) {
                                continue;
                            }
                            JsonObject bo = new JsonObject();
                            Object when = call(compiled, "when");
                            if (when != null && when != MISSING) {
                                JsonObject wo = new JsonObject();
                                Object wi = call(when, "items");
                                wo.add("items", wi instanceof Collection<?> c ? strings(c) : new JsonArray());
                                Object wb = call(when, "boxes");
                                wo.add("boxes", wb instanceof Collection<?> c ? strings(c) : new JsonArray());
                                JsonArray wg = new JsonArray();
                                Object gradesObj = call(when, "grades");
                                if (gradesObj instanceof Collection<?> c) {
                                    for (Object g : c) {
                                        Integer gi = intVal(g);
                                        if (gi != null) {
                                            wg.add(gi);
                                        }
                                    }
                                }
                                wo.add("grades", wg);
                                bo.add("when", wo);
                            }
                            JsonArray lines = new JsonArray();
                            Object linesObj = call(compiled, "lines");
                            if (linesObj instanceof List<?> ll) {
                                for (Object line : ll) {
                                    if (line == null) {
                                        continue;
                                    }
                                    JsonObject lo = new JsonObject();
                                    String text = str(call(line, "text"));
                                    lo.addProperty("text", text != null ? text : "");
                                    Object style = call(line, "style");
                                    if (style != null && style != MISSING) {
                                        JsonObject so = new JsonObject();
                                        so.add("argb", num(intVal(call(style, "argb"))));
                                        so.addProperty("bold", boolVal(call(style, "bold")));
                                        so.addProperty("italic", boolVal(call(style, "italic")));
                                        so.addProperty("scale", floatVal(call(style, "scale")));
                                        lo.add("style", so);
                                    }
                                    lines.add(lo);
                                }
                            }
                            bo.add("lines", lines);
                            textBlocks.add(bo);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            errs.add("TextBlocksRegistry: " + brief(t));
        }
        cg.add("textBlocks", textBlocks);
        cg.addProperty("textBlockCount", textBlocks.size());

        // ---- config/csbox file listing ----
        File cfgRoot = null;
        try {
            cfgRoot = configDir(mc);
        } catch (Throwable t) {
            errs.add("configDir: " + brief(t));
        }
        File csboxDir = cfgRoot != null ? new File(cfgRoot, "csbox") : null;
        cg.addProperty("configDir", cfgRoot != null ? cfgRoot.getPath() : null);
        cg.addProperty("csboxConfigDir", csboxDir != null ? csboxDir.getPath() : null);
        JsonArray cfgFiles = new JsonArray();
        JsonArray cfgDetails = new JsonArray();
        boolean dirExists = false;
        if (csboxDir != null) {
            try {
                dirExists = csboxDir.isDirectory();
            } catch (Throwable ignored) {
            }
            if (dirExists) {
                try (Stream<Path> st = Files.walk(csboxDir.toPath())) {
                    List<Path> list = new ArrayList<>();
                    st.filter(Files::isRegularFile).forEach(list::add);
                    list.sort(Comparator.comparing(p -> csboxDir.toPath().relativize(p).toString().replace('\\', '/')));
                    for (Path p : list) {
                        String rel = csboxDir.toPath().relativize(p).toString().replace('\\', '/');
                        cfgFiles.add(rel);
                        JsonObject d = new JsonObject();
                        d.addProperty("path", rel);
                        try {
                            d.addProperty("size", Files.size(p));
                            d.addProperty("modifiedMs", Files.getLastModifiedTime(p).toMillis());
                        } catch (Throwable ignored) {
                        }
                        cfgDetails.add(d);
                    }
                } catch (Throwable t) {
                    errs.add("configFiles: " + brief(t));
                }
            }
        }
        cg.addProperty("csboxConfigDirExists", dirExists);
        cg.add("configFiles", cfgFiles);
        cg.addProperty("configFileCount", cfgFiles.size());
        cg.add("configFileDetails", cfgDetails);

        if (errs.isEmpty()) {
            cg.add("error", JsonNull.INSTANCE);
            cg.add("errors", new JsonArray());
        } else {
            cg.addProperty("error", String.join("; ", errs));
            JsonArray ea = new JsonArray();
            for (String e : errs) {
                ea.add(e);
            }
            cg.add("errors", ea);
        }
        return cg;
    }

    /** config dir: mc.gameDirectory/config first, then the loader's config dir as fallback. */
    private static File configDir(Object mc) {
        Object gameDir = field(mc, "gameDirectory");
        if (gameDir instanceof File f) {
            return new File(f, "config");
        }
        Class<?> fmlPaths = loadClass("net.neoforged.fml.loading.FMLPaths");
        if (fmlPaths == null) {
            fmlPaths = loadClass("net.minecraftforge.fml.loading.FMLPaths");
        }
        if (fmlPaths != null) {
            Object cfg = staticField(fmlPaths, "CONFIGDIR");
            if (cfg != null && cfg != MISSING) {
                Object p = call(cfg, "get");
                if (p instanceof Path path) {
                    return path.toFile();
                }
            }
        }
        Class<?> fl = loadClass("net.fabricmc.loader.api.FabricLoader");
        if (fl != null) {
            Object inst = Reflect.staticCall(fl, "getInstance");
            if (inst != null && inst != MISSING) {
                Object p = call(inst, "getConfigDir");
                if (p instanceof Path path) {
                    return path.toFile();
                }
            }
        }
        return null;
    }

    /** Returns null on success, or a short error string. Fills the array with mod ids. */
    private static String collectMods(JsonArray arr) {
        try {
            Class<?> ml = loadClass("net.neoforged.fml.ModList");
            if (ml == null) {
                ml = loadClass("net.minecraftforge.fml.ModList");
            }
            if (ml != null) {
                Object inst = Reflect.staticCall(ml, "get");
                if (inst != null && inst != MISSING) {
                    Object mods = call(inst, "getMods");
                    if (mods instanceof Collection<?> c) {
                        for (Object mi : c) {
                            Object id = call(mi, "getModId");
                            if (id instanceof CharSequence cs) {
                                arr.add(cs.toString());
                            }
                        }
                        return null;
                    }
                }
            }
            Class<?> fl = loadClass("net.fabricmc.loader.api.FabricLoader");
            if (fl != null) {
                Object inst = Reflect.staticCall(fl, "getInstance");
                if (inst != null && inst != MISSING) {
                    Object mods = call(inst, "getAllMods");
                    if (mods instanceof Collection<?> c) {
                        for (Object mc : c) {
                            Object meta = call(mc, "getMetadata");
                            if (meta != null && meta != MISSING) {
                                Object id = call(meta, "getId");
                                if (id instanceof CharSequence cs) {
                                    arr.add(cs.toString());
                                }
                            }
                        }
                        return null;
                    }
                }
            }
        } catch (Throwable t) {
            return brief(t);
        }
        return "mod list unavailable (no ModList / FabricLoader found)";
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static JsonArray stackGradeItems(List<?> items, List<?> grades) {
        JsonArray arr = new JsonArray();
        for (int i = 0; i < items.size(); i++) {
            Object it = items.get(i);
            Integer g = i < grades.size() ? intVal(grades.get(i)) : null;
            if (it == null || it == MISSING) {
                continue;
            }
            JsonObject io;
            if ("ItemStack".equals(it.getClass().getSimpleName())) {
                io = ItemSummary.of(it, g);
                io.addProperty("slot", i);
                arr.add(io);
            } else {
                io = new JsonObject();
                io.addProperty("raw", str(it));
                if (g != null) {
                    io.addProperty("grade", g);
                }
                io.addProperty("slot", i);
                arr.add(io);
            }
        }
        return arr;
    }

    private static List<?> asList(Object obj) {
        if (obj instanceof List<?> l) {
            return l;
        }
        if (obj instanceof Collection<?> c) {
            return new ArrayList<>(c);
        }
        if (obj != null && obj != MISSING && obj.getClass().isArray()) {
            int n = Array.getLength(obj);
            List<Object> l = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                l.add(Array.get(obj, i));
            }
            return l;
        }
        return List.of();
    }

    private static int lengthOf(Object arr) {
        if (arr == null || arr == MISSING) {
            return 0;
        }
        if (arr.getClass().isArray()) {
            return Array.getLength(arr);
        }
        if (arr instanceof Collection<?> c) {
            return c.size();
        }
        return 0;
    }

    private static Object elementAt(Object arr, int i) {
        if (arr == null || arr == MISSING) {
            return null;
        }
        if (arr.getClass().isArray()) {
            return Array.get(arr, i);
        }
        if (arr instanceof List<?> l && i < l.size()) {
            return l.get(i);
        }
        if (arr instanceof Collection<?> c) {
            int j = 0;
            for (Object o : c) {
                if (j++ == i) {
                    return o;
                }
            }
        }
        return null;
    }

    private static void addErrors(JsonObject o, List<String> errs) {
        if (errs != null && !errs.isEmpty()) {
            JsonArray ea = new JsonArray();
            for (String e : errs) {
                ea.add(e);
            }
            o.add("errors", ea);
        }
    }
}
