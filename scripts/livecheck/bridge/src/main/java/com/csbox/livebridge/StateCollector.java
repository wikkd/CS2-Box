package com.csbox.livebridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModInfo;

import java.lang.reflect.Method;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static com.csbox.livebridge.Reflect.MISSING;
import static com.csbox.livebridge.Reflect.boolEl;
import static com.csbox.livebridge.Reflect.boolVal;
import static com.csbox.livebridge.Reflect.brief;
import static com.csbox.livebridge.Reflect.call;
import static com.csbox.livebridge.Reflect.callT;
import static com.csbox.livebridge.Reflect.doubleVal;
import static com.csbox.livebridge.Reflect.dumpFields;
import static com.csbox.livebridge.Reflect.enumName;
import static com.csbox.livebridge.Reflect.field;
import static com.csbox.livebridge.Reflect.floatVal;
import static com.csbox.livebridge.Reflect.intVal;
import static com.csbox.livebridge.Reflect.loadClass;
import static com.csbox.livebridge.Reflect.longVal;
import static com.csbox.livebridge.Reflect.num;
import static com.csbox.livebridge.Reflect.staticCallT;
import static com.csbox.livebridge.Reflect.str;
import static com.csbox.livebridge.Reflect.strings;

/**
 * Collects the full client-side state snapshot returned by GET /state.
 * Runs on the Minecraft client thread (submitted through Minecraft#submit).
 *
 * <p>All csgobox access is reflective, so the bridge works with the installed
 * 2.1.0 jar and with newer builds that add classes/fields (text blocks,
 * weapon crate storage, ...). Unavailable pieces degrade to empty values plus
 * an explanation in csgobox.errors / screen_snapshot.errors.</p>
 */
final class StateCollector {

    private StateCollector() {
    }

    static JsonObject collect(Minecraft mc) {
        JsonObject root = new JsonObject();
        root.addProperty("ok", true);
        root.addProperty("timestamp_ms", System.currentTimeMillis());
        root.addProperty("port", LiveBridge.port());
        root.addProperty("mod_version", LiveBridge.VERSION);
        String startErr = LiveBridge.startError();
        if (startErr != null) {
            root.addProperty("bridge_start_error", startErr);
        }
        try {
            root.addProperty("fps", mc.getFps());
        } catch (Throwable t) {
            root.add("fps", JsonNull.INSTANCE);
        }
        root.addProperty("mc_running", mc.isRunning());

        JsonObject win = windowInfo(mc);
        for (Map.Entry<String, JsonElement> e : win.entrySet()) {
            root.add(e.getKey(), e.getValue());
        }

        Screen screen = null;
        try {
            screen = mc.screen;
        } catch (Throwable ignored) {
        }
        String screenType = screen != null ? screenType(screen) : null;
        root.addProperty("screen_open", screen != null);
        root.addProperty("screen_class", screen != null ? screen.getClass().getName() : null);
        root.addProperty("screen_simple_class", screen != null ? screen.getClass().getSimpleName() : null);
        root.addProperty("screen_type", screenType);
        String title = null;
        if (screen != null) {
            try {
                Component c = screen.getTitle();
                title = c != null ? c.getString() : "";
            } catch (Throwable t) {
                title = "";
            }
        }
        root.addProperty("screen_title", title);
        if (screen != null) {
            root.addProperty("screen_width", screen.width);
            root.addProperty("screen_height", screen.height);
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
        root.add("csgobox", csgoboxInfo());

        JsonArray modsArr = new JsonArray();
        try {
            ModList ml = ModList.get();
            if (ml != null) {
                List<IModInfo> mods = ml.getMods();
                if (mods != null) {
                    for (IModInfo mi : mods) {
                        try {
                            modsArr.add(mi.getModId());
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable t) {
            root.addProperty("mods_error", brief(t));
        }
        root.add("mods", modsArr);
        root.addProperty("mod_count", modsArr.size());

        root.addProperty("lastError", LiveBridge.lastError());
        JsonObject la = LiveBridge.lastAction();
        root.add("last_action", la != null ? la.deepCopy() : JsonNull.INSTANCE);
        return root;
    }

    // ------------------------------------------------------------------
    // Window / GLFW
    // ------------------------------------------------------------------

    private static JsonObject windowInfo(Minecraft mc) {
        JsonObject o = new JsonObject();
        Window win = null;
        try {
            win = mc.getWindow();
        } catch (Throwable ignored) {
        }
        if (win == null) {
            for (String k : new String[]{"guiScale", "guiWidth", "guiHeight", "fbWidth", "fbHeight",
                    "window_screen_width", "window_screen_height", "window_x", "window_y", "window_width", "window_height"}) {
                o.add(k, JsonNull.INSTANCE);
            }
            return o;
        }
        double guiScale = 0.0;
        int fbW = 0, fbH = 0, gw = 0, gh = 0, sw = 0, sh = 0;
        try {
            guiScale = win.getGuiScale();
        } catch (Throwable ignored) {
        }
        try {
            fbW = win.getWidth();
            fbH = win.getHeight();
        } catch (Throwable ignored) {
        }
        try {
            gw = win.getGuiScaledWidth();
            gh = win.getGuiScaledHeight();
        } catch (Throwable ignored) {
        }
        try {
            sw = win.getScreenWidth();
            sh = win.getScreenHeight();
        } catch (Throwable ignored) {
        }
        o.addProperty("guiScale", guiScale);
        o.addProperty("guiWidth", gw);
        o.addProperty("guiHeight", gh);
        o.addProperty("fbWidth", fbW);
        o.addProperty("fbHeight", fbH);
        o.addProperty("window_screen_width", sw);
        o.addProperty("window_screen_height", sh);
        int[] pos = glfwWindow(win);
        if (pos != null) {
            o.addProperty("window_x", pos[0]);
            o.addProperty("window_y", pos[1]);
            o.addProperty("window_width", pos[2]);
            o.addProperty("window_height", pos[3]);
        } else {
            o.add("window_x", JsonNull.INSTANCE);
            o.add("window_y", JsonNull.INSTANCE);
            o.add("window_width", JsonNull.INSTANCE);
            o.add("window_height", JsonNull.INSTANCE);
        }
        return o;
    }

    /** Queries GLFW for the native window position/size; null when unavailable. */
    private static int[] glfwWindow(Window win) {
        try {
            long handle = win.getWindow();
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            int[] x = new int[1], y = new int[1], w = new int[1], h = new int[1];
            try {
                Method getPos = glfw.getMethod("glfwGetWindowPos", long.class, int[].class, int[].class);
                Method getSize = glfw.getMethod("glfwGetWindowSize", long.class, int[].class, int[].class);
                getPos.invoke(null, handle, x, y);
                getSize.invoke(null, handle, w, h);
            } catch (NoSuchMethodException nsme) {
                Method getPos = glfw.getMethod("glfwGetWindowPos", long.class, IntBuffer.class, IntBuffer.class);
                Method getSize = glfw.getMethod("glfwGetWindowSize", long.class, IntBuffer.class, IntBuffer.class);
                IntBuffer bx = IntBuffer.allocate(1), by = IntBuffer.allocate(1), bw = IntBuffer.allocate(1), bh = IntBuffer.allocate(1);
                getPos.invoke(null, handle, bx, by);
                getSize.invoke(null, handle, bw, bh);
                x[0] = bx.get(0);
                y[0] = by.get(0);
                w[0] = bw.get(0);
                h[0] = bh.get(0);
            }
            return new int[]{x[0], y[0], w[0], h[0]};
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Player / inventory
    // ------------------------------------------------------------------

    private static void addPlayer(Minecraft mc, JsonObject root) {
        LocalPlayer p = mc.player;
        if (p == null) {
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
        root.addProperty("inWorld", mc.level != null);
        String dim = null;
        Long gameTime = null;
        Long dayTime = null;
        if (mc.level != null) {
            try {
                dim = mc.level.dimension().location().toString();
            } catch (Throwable ignored) {
            }
            try {
                gameTime = mc.level.getGameTime();
            } catch (Throwable ignored) {
            }
            try {
                dayTime = mc.level.getDayTime();
            } catch (Throwable ignored) {
            }
        }
        root.addProperty("dimension", dim);
        root.add("gameTime", num(gameTime));
        root.add("dayTime", num(dayTime));

        JsonObject po = new JsonObject();
        String pname = null;
        try {
            pname = p.getScoreboardName();
        } catch (Throwable t) {
            try {
                Object gp = p.getGameProfile();
                if (gp != null) {
                    Object n = call(gp, "name");
                    pname = n != null && n != MISSING ? String.valueOf(n) : null;
                }
            } catch (Throwable ignored) {
            }
        }
        po.addProperty("name", pname);
        try {
            po.addProperty("uuid", p.getUUID() != null ? p.getUUID().toString() : null);
        } catch (Throwable ignored) {
            po.add("uuid", JsonNull.INSTANCE);
        }
        po.addProperty("x", p.getX());
        po.addProperty("y", p.getY());
        po.addProperty("z", p.getZ());
        po.addProperty("yaw", p.getYRot());
        po.addProperty("pitch", p.getXRot());
        String gm = null;
        try {
            GameType gt = mc.gameMode != null ? mc.gameMode.getPlayerMode() : null;
            if (gt != null) {
                gm = gt.getName();
            }
        } catch (Throwable ignored) {
        }
        if (gm == null) {
            try {
                gm = p.isCreative() ? "creative" : (p.isSpectator() ? "spectator" : "survival");
            } catch (Throwable ignored) {
            }
        }
        po.addProperty("gamemode", gm);
        try {
            po.addProperty("creative", p.isCreative());
            po.addProperty("spectator", p.isSpectator());
        } catch (Throwable ignored) {
        }
        Inventory inv = null;
        try {
            inv = p.getInventory();
        } catch (Throwable ignored) {
        }
        int selected = -1;
        if (inv != null) {
            try {
                selected = inv.selected;
            } catch (Throwable ignored) {
            }
        }
        po.addProperty("selectedSlot", selected);
        try {
            po.addProperty("health", p.getHealth());
            po.addProperty("maxHealth", p.getMaxHealth());
        } catch (Throwable ignored) {
        }
        try {
            po.addProperty("foodLevel", p.getFoodData().getFoodLevel());
        } catch (Throwable ignored) {
        }
        try {
            po.addProperty("experienceLevel", p.experienceLevel);
        } catch (Throwable ignored) {
        }
        try {
            po.addProperty("onGround", p.onGround());
        } catch (Throwable ignored) {
        }
        ItemStack mainHand = ItemStack.EMPTY;
        ItemStack offHand = ItemStack.EMPTY;
        try {
            mainHand = p.getMainHandItem();
            offHand = p.getOffhandItem();
        } catch (Throwable ignored) {
        }
        po.add("mainHand", ItemSummary.of(mainHand));
        po.add("offhand", ItemSummary.of(offHand));
        root.add("player", po);

        JsonArray hotbar = new JsonArray();
        JsonArray inventory = new JsonArray();
        JsonArray armor = new JsonArray();
        JsonArray offhandItems = new JsonArray();
        JsonObject counts = new JsonObject();
        JsonArray nonEmpty = new JsonArray();
        int occupied = 0;
        long totalItems = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = ItemStack.EMPTY;
            try {
                if (inv != null && i < inv.items.size()) {
                    st = inv.items.get(i);
                }
            } catch (Throwable ignored) {
            }
            if (st == null) {
                st = ItemStack.EMPTY;
            }
            JsonObject io = ItemSummary.of(st);
            io.addProperty("slot", i);
            inventory.add(io);
            if (i < 9) {
                JsonObject ho = io.deepCopy();
                ho.addProperty("hotbarSlot", i);
                hotbar.add(ho);
            }
            if (!st.isEmpty()) {
                occupied++;
                totalItems += st.getCount();
                String id = io.get("id").getAsString();
                int prev = counts.has(id) ? counts.get(id).getAsInt() : 0;
                counts.addProperty(id, prev + st.getCount());
                JsonObject ne = io.deepCopy();
                ne.addProperty("area", i < 9 ? "hotbar" : "inventory");
                nonEmpty.add(ne);
            }
        }
        if (inv != null) {
            for (int i = 0; i < 4; i++) {
                ItemStack st = ItemStack.EMPTY;
                try {
                    if (i < inv.armor.size()) {
                        st = inv.armor.get(i);
                    }
                } catch (Throwable ignored) {
                }
                if (st == null) {
                    st = ItemStack.EMPTY;
                }
                JsonObject ao = ItemSummary.of(st);
                ao.addProperty("armorSlot", i);
                armor.add(ao);
                if (!st.isEmpty()) {
                    occupied++;
                    totalItems += st.getCount();
                    String id = ao.get("id").getAsString();
                    int prev = counts.has(id) ? counts.get(id).getAsInt() : 0;
                    counts.addProperty(id, prev + st.getCount());
                    JsonObject ne = ao.deepCopy();
                    ne.addProperty("slot", "armor:" + i);
                    ne.addProperty("area", "armor");
                    nonEmpty.add(ne);
                }
            }
            for (int i = 0; i < 1; i++) {
                ItemStack st = ItemStack.EMPTY;
                try {
                    if (i < inv.offhand.size()) {
                        st = inv.offhand.get(i);
                    }
                } catch (Throwable ignored) {
                }
                if (st == null) {
                    st = ItemStack.EMPTY;
                }
                JsonObject oo = ItemSummary.of(st);
                oo.addProperty("offhandSlot", i);
                offhandItems.add(oo);
                if (!st.isEmpty()) {
                    occupied++;
                    totalItems += st.getCount();
                    String id = oo.get("id").getAsString();
                    int prev = counts.has(id) ? counts.get(id).getAsInt() : 0;
                    counts.addProperty(id, prev + st.getCount());
                    JsonObject ne = oo.deepCopy();
                    ne.addProperty("slot", "offhand:" + i);
                    ne.addProperty("area", "offhand");
                    nonEmpty.add(ne);
                }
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

    // ------------------------------------------------------------------
    // Screen dispatch
    // ------------------------------------------------------------------

    private static String screenType(Screen s) {
        for (Class<?> c = s.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getSimpleName();
            switch (n) {
                case "CsboxScreen":
                    return "CsboxScreen";
                case "TerminalScreen":
                    return "TerminalScreen";
                case "WeaponCrateScreen":
                    return "WeaponCrateScreen";
                case "CsboxBulkOverviewScreen":
                    return "CsboxBulkOverviewScreen";
                case "CsboxBulkResultScreen":
                    return "CsboxBulkResultScreen";
                case "CsboxProgressScreen":
                    return "CsboxProgressScreen";
                case "TerminalBootScreen":
                    return "TerminalBootScreen";
                case "ArmoryRecyclerScreen":
                    return "ArmoryRecyclerScreen";
                case "CsLookItemScreen":
                    return "CsLookItemScreen";
                case "FirstPersonInspectScreen":
                    return "FirstPersonInspectScreen";
                default:
                    break;
            }
        }
        return s.getClass().getSimpleName();
    }

    private static JsonElement screenSnapshot(Screen s, String type) {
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

    private static JsonObject snapshotGeneric(Screen s, String type) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("class", s.getClass().getName());
        Object menu = field(s, "menu");
        if (menu != null && menu != MISSING) {
            o.addProperty("menu_class", menu.getClass().getName());
            Object cid = field(menu, "containerId");
            if (cid instanceof Number n) {
                o.addProperty("containerId", n.intValue());
            }
        }
        return o;
    }

    // ------------------------------------------------------------------
    // CsboxScreen
    // ------------------------------------------------------------------

    private static JsonObject snapshotCsbox(Screen s) {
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
        Object hint = field(s, "hint", errs);
        o.addProperty("hint", componentText(hint));
        o.addProperty("hintTicks", intVal(field(s, "hintTicks", errs)));
        o.addProperty("page", intVal(field(s, "page", errs)));
        o.addProperty("boxKeyCount", intVal(field(s, "boxKeyCount", errs)));
        o.addProperty("pityRemaining", intVal(field(s, "pityRemaining", errs)));
        Object itemGroup = field(s, "itemGroup", errs);
        o.addProperty("itemGroupSize", itemGroup instanceof Map<?, ?> m ? m.size() : null);
        // Compute via the screen's own helpers (cached fields are refreshed as a side effect).
        Integer rCount = intVal(call(s, "renderableCount"));
        Integer pCount = intVal(call(s, "pageCount"));
        o.addProperty("renderableCount", rCount != null ? rCount : intVal(field(s, "cachedRenderableCount", errs)));
        o.addProperty("pageCount", pCount != null ? pCount : intVal(field(s, "cachedPageCount", errs)));
        o.addProperty("cachedRenderableCount", intVal(field(s, "cachedRenderableCount", errs)));
        o.addProperty("cachedPageCount", intVal(field(s, "cachedPageCount", errs)));

        Object itemsObj = field(s, "itemsList", errs);
        Object gradesObj = field(s, "gradeList", errs);
        List<?> items = itemsObj instanceof List<?> l ? l : List.of();
        List<?> grades = gradesObj instanceof List<?> l ? l : List.of();
        JsonArray itemsArr = new JsonArray();
        JsonArray gradesArr = new JsonArray();
        for (int i = 0; i < grades.size(); i++) {
            Integer g = intVal(grades.get(i));
            if (g != null) {
                gradesArr.add(g);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            Object it = items.get(i);
            Integer g = i < grades.size() ? intVal(grades.get(i)) : null;
            JsonObject io;
            if (it instanceof ItemStack st) {
                io = ItemSummary.of(st, g);
            } else {
                io = new JsonObject();
                io.addProperty("raw", str(it));
                if (g != null) {
                    io.addProperty("grade", g);
                }
            }
            io.addProperty("slot", i);
            itemsArr.add(io);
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
        o.add("rightClickedItem", rc instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);
        o.addProperty("rightClickedGrade", intVal(field(s, "rightClickedGrade", errs)));
        o.addProperty("hoverCell", intVal(field(s, "hoverCell", errs)));
        o.addProperty("hoverSoundCell", intVal(field(s, "hoverSoundCell", errs)));
        Object keys = field(s, "acceptedKeyRls", errs);
        o.add("acceptedKeys", keys instanceof Collection<?> c ? strings(c) : new JsonArray());

        Object itemMenu = field(s, "itemMenu", errs);
        o.add("itemMenu", itemMenu instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);
        Object itemKey = field(s, "itemKey", errs);
        o.add("itemKey", itemKey instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);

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

    private static JsonObject snapshotTerminal(Screen s) {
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
        o.add("terminalStack", terminalStack instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);

        Object model = field(s, "model", errs);
        JsonObject pj = null;
        if (model != null && model != MISSING) {
            JsonObject m = new JsonObject();
            String status = enumName(call(model, "status"));
            Integer round = intVal(call(model, "round"));
            Integer cap = intVal(call(model, "cap"));
            m.addProperty("status", status);
            m.addProperty("round", round);
            m.addProperty("cap", cap);
            pj = pendingJson(call(model, "pending"));
            m.add("pending", pj != null ? pj : JsonNull.INSTANCE);
            m.add("countdownDeadlineMs", num(longVal(call(model, "countdownDeadlineMs"))));
            m.add("roundStartMs", num(longVal(call(model, "roundStartMs"))));
            m.add("generation", num(longVal(call(model, "generation"))));
            m.addProperty("roundCap", intVal(field(model, "roundCap")));
            m.add("timeoutMs", num(longVal(field(model, "timeoutMs"))));
            Object hist = call(model, "history");
            m.addProperty("historySize", hist instanceof Collection<?> c ? c.size() : null);
            Object lastOffer = call(model, "lastOfferEntry");
            if (lastOffer != null && lastOffer != MISSING) {
                JsonObject lo = new JsonObject();
                lo.addProperty("round", intVal(call(lastOffer, "round")));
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
            o.addProperty("round", (Integer) null);
            o.addProperty("cap", (Integer) null);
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
            Object open = call(ab, "isOpen");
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
        // confirmDialog: explicit open/waiting flags + button rects, on top of a
        // generic field dump (state, itemStack, price, basePrice, wearVal, ...).
        Object cd = field(s, "confirmDialog", errs);
        if (cd != null && cd != MISSING) {
            JsonObject cdj = new JsonObject();
            JsonElement dumped = dumpFields(cd, 2, errs);
            if (dumped instanceof JsonObject jo) {
                for (Map.Entry<String, JsonElement> en : jo.entrySet()) {
                    cdj.add(en.getKey(), en.getValue());
                }
            }
            Object io = call(cd, "isOpen");
            if (io instanceof Boolean b) {
                cdj.addProperty("open", b);
            }
            Object iw = call(cd, "isWaiting");
            if (iw instanceof Boolean b) {
                cdj.addProperty("waiting", b);
            }
            for (String f : new String[]{"confirmX", "confirmY", "confirmW", "confirmH",
                    "cancelX", "cancelY", "cancelW", "cancelH", "price", "basePrice", "wearVal"}) {
                if (!cdj.has(f)) {
                    if (f.startsWith("wear")) {
                        cdj.addProperty(f, floatVal(field(cd, f, errs)));
                    } else {
                        cdj.addProperty(f, intVal(field(cd, f, errs)));
                    }
                }
            }
            o.add("confirmDialog", cdj);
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

    private static JsonObject snapshotWeaponCrate(Screen s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "WeaponCrateScreen");
        List<String> errs = new ArrayList<>();
        o.addProperty("query", str(field(s, "query", errs)));
        o.addProperty("page", intVal(field(s, "page", errs)));
        o.addProperty("suppressResponder", boolVal(field(s, "suppressResponder", errs)));
        Object sb = field(s, "searchBox", errs);
        if (sb instanceof EditBox eb) {
            try {
                o.addProperty("searchBoxValue", eb.getValue());
            } catch (Throwable t) {
                errs.add("searchBox.getValue: " + brief(t));
            }
        } else {
            o.add("searchBoxValue", JsonNull.INSTANCE);
        }
        Object menu = field(s, "menu", errs);
        if (menu == null || menu == MISSING) {
            try {
                Method gm = s.getClass().getMethod("getMenu");
                menu = gm.invoke(s);
            } catch (Throwable ignored) {
            }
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
            if (stacks instanceof Object[] arr) {
                for (int i = 0; i < arr.length; i++) {
                    ItemStack st = arr[i] instanceof ItemStack x ? x : ItemStack.EMPTY;
                    JsonObject io = ItemSummary.of(st);
                    io.addProperty("slot", i);
                    if (!st.isEmpty()) {
                        nonEmpty++;
                    }
                    sa.add(io);
                }
            }
            m.add("clientStacks", sa);
            m.addProperty("clientStackCount", sa.size());
            m.addProperty("clientStacksNonEmpty", nonEmpty);
            Object counts = field(menu, "clientCounts", errs);
            JsonArray ca = new JsonArray();
            if (counts instanceof int[] ia) {
                for (int v : ia) {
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

    private static JsonObject snapshotBulkOverview(Screen s) {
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
        o.add("templateBox", tb instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);
        o.addProperty("cachedKeyName", str(field(s, "cachedKeyName", errs)));
        o.addProperty("cachedBoxName", componentText(field(s, "cachedBoxName", errs)));
        addErrors(o, errs);
        return o;
    }

    private static JsonObject snapshotBulkResult(Screen s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "CsboxBulkResultScreen");
        List<String> errs = new ArrayList<>();
        Object itemsObj = field(s, "allItems", errs);
        Object gradesObj = field(s, "allGrades", errs);
        List<?> items = itemsObj instanceof List<?> l ? l : List.of();
        List<?> grades = gradesObj instanceof List<?> l ? l : List.of();
        JsonArray itemsArr = new JsonArray();
        JsonArray gradesArr = new JsonArray();
        for (int i = 0; i < grades.size(); i++) {
            Integer g = intVal(grades.get(i));
            if (g != null) {
                gradesArr.add(g);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            Object it = items.get(i);
            Integer g = i < grades.size() ? intVal(grades.get(i)) : null;
            if (it instanceof ItemStack st) {
                JsonObject io = ItemSummary.of(st, g);
                io.addProperty("slot", i);
                itemsArr.add(io);
            }
        }
        o.add("allItems", itemsArr);
        o.add("allGrades", gradesArr);
        o.addProperty("itemCount", itemsArr.size());
        Object visible = field(s, "visible", errs);
        o.addProperty("visibleSize", visible instanceof Collection<?> c ? c.size() : null);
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
                if (e.getKey() instanceof ItemStack st) {
                    JsonObject io = ItemSummary.of(st);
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
                if (e.getKey() instanceof ItemStack st) {
                    JsonObject io = ItemSummary.of(st);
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
                if (o instanceof Map.Entry<?, ?> e && e.getKey() instanceof ItemStack st) {
                    JsonObject io = ItemSummary.of(st);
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

    // ------------------------------------------------------------------
    // Progress / boot screens (bonus snapshots)
    // ------------------------------------------------------------------

    private static JsonObject snapshotProgress(Screen s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "CsboxProgressScreen");
        List<String> errs = new ArrayList<>();
        for (String k : new String[]{"expectedRequestId", "startTime", "openTime", "lastTickSoundMs"}) {
            o.add(k, num(longVal(field(s, k, errs))));
        }
        for (String k : new String[]{"totalTicks", "startSwitch", "velocityLerp", "startWidth", "lastRenderWidth",
                "renderWidthAdd", "targetScroll", "soundWidthAdd", "serverWinningIndex", "resultGrade",
                "waitingTicks", "rejectedTicks", "waitingBulkTicks", "quietBulkTicks"}) {
            o.addProperty(k, intVal(field(s, k, errs)));
        }
        o.addProperty("startSwitchBool", boolVal(field(s, "startSwitch", errs)));
        o.addProperty("rejected", boolVal(field(s, "rejected", errs)));
        o.addProperty("skipRequested", boolVal(field(s, "skipRequested", errs)));
        Object ri = field(s, "resultItem", errs);
        o.add("resultItem", ri instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);
        Object bulkItemsObj = field(s, "bulkItems", errs);
        Object bulkGradesObj = field(s, "bulkGrades", errs);
        List<?> bulkItems = bulkItemsObj instanceof List<?> l ? l : List.of();
        List<?> bulkGrades = bulkGradesObj instanceof List<?> l ? l : List.of();
        JsonArray bi = new JsonArray();
        for (int i = 0; i < bulkItems.size(); i++) {
            if (bulkItems.get(i) instanceof ItemStack st) {
                Integer g = i < bulkGrades.size() ? intVal(bulkGrades.get(i)) : null;
                JsonObject io = ItemSummary.of(st, g);
                io.addProperty("slot", i);
                bi.add(io);
            }
        }
        o.add("bulkItems", bi);
        o.addProperty("bulkItemCount", bi.size());
        Object itemInputObj = field(s, "itemInput", errs);
        List<?> itemInput = itemInputObj instanceof List<?> l ? l : List.of();
        JsonArray ii = new JsonArray();
        for (Object it : itemInput) {
            if (it instanceof ItemStack st) {
                ii.add(ItemSummary.of(st));
            }
        }
        o.add("itemInput", ii);
        o.addProperty("itemInputCount", ii.size());
        addErrors(o, errs);
        return o;
    }

    private static JsonObject snapshotTerminalBoot(Screen s) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "TerminalBootScreen");
        List<String> errs = new ArrayList<>();
        o.addProperty("boxEmpty", boolVal(field(s, "boxEmpty", errs)));
        o.addProperty("boxName", componentText(field(s, "boxName", errs)));
        o.addProperty("page", intVal(field(s, "page", errs)));
        o.addProperty("enterTicks", intVal(field(s, "enterTicks", errs)));
        Object itemsObj = field(s, "itemsList", errs);
        Object gradesObj = field(s, "gradeList", errs);
        List<?> items = itemsObj instanceof List<?> l ? l : List.of();
        List<?> grades = gradesObj instanceof List<?> l ? l : List.of();
        JsonArray itemsArr = new JsonArray();
        JsonArray gradesArr = new JsonArray();
        for (int i = 0; i < grades.size(); i++) {
            Integer g = intVal(grades.get(i));
            if (g != null) {
                gradesArr.add(g);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) instanceof ItemStack st) {
                Integer g = i < grades.size() ? intVal(grades.get(i)) : null;
                JsonObject io = ItemSummary.of(st, g);
                io.addProperty("slot", i);
                itemsArr.add(io);
            }
        }
        o.add("itemsList", itemsArr);
        o.add("gradeList", gradesArr);
        o.addProperty("itemCount", itemsArr.size());
        Object ts = field(s, "terminalStack", errs);
        o.add("terminalStack", ts instanceof ItemStack st && !st.isEmpty() ? ItemSummary.of(st) : JsonNull.INSTANCE);
        addErrors(o, errs);
        return o;
    }

    // ------------------------------------------------------------------
    // csgobox registries + config files (reflective)
    // ------------------------------------------------------------------

    private static JsonObject csgoboxInfo() {
        JsonObject cg = new JsonObject();
        List<String> errs = new ArrayList<>();

        // ---- BoxRegistry ----
        JsonArray boxes = new JsonArray();
        try {
            Class<?> br = loadClass("com.reclizer.csgobox.v1_21_1.box.BoxRegistry");
            if (br == null) {
                errs.add("BoxRegistry: class not found (com.reclizer.csgobox.v1_21_1.box.BoxRegistry)");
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
                        b.addProperty("name", componentText(call(def, "name")));
                        b.addProperty("type", str(call(def, "type")));
                        try {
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
                        } catch (Throwable ignored) {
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

        // ---- PriceTableRegistry ----
        try {
            Class<?> ptr = loadClass("com.reclizer.csgobox.box.PriceTableRegistry");
            if (ptr == null) {
                errs.add("PriceTableRegistry: class not found (com.reclizer.csgobox.box.PriceTableRegistry)");
                cg.addProperty("priceCount", 0);
                cg.addProperty("priceHash", "");
                cg.add("quoteCaps", new JsonArray());
                cg.add("priceEntries", new JsonObject());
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
        }

        // ---- TextBlocksRegistry (only in 2.1.1+ builds) ----
        JsonArray textBlocks = new JsonArray();
        try {
            Class<?> tbr = loadClass("com.reclizer.csgobox.box.text.TextBlocksRegistry");
            if (tbr == null) {
                errs.add("TextBlocksRegistry: class not found (com.reclizer.csgobox.box.text.TextBlocksRegistry; expected only on builds with examine-text support)");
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
        Path cfgRoot = null;
        try {
            cfgRoot = FMLPaths.CONFIGDIR.get();
        } catch (Throwable t) {
            errs.add("FMLPaths.CONFIGDIR: " + brief(t));
        }
        Path csboxDir = cfgRoot != null ? cfgRoot.resolve("csbox") : null;
        cg.addProperty("configDir", cfgRoot != null ? cfgRoot.toString() : null);
        cg.addProperty("csboxConfigDir", csboxDir != null ? csboxDir.toString() : null);
        JsonArray cfgFiles = new JsonArray();
        JsonArray cfgDetails = new JsonArray();
        boolean dirExists = false;
        if (csboxDir != null) {
            try {
                dirExists = Files.isDirectory(csboxDir);
            } catch (Throwable ignored) {
            }
            if (dirExists) {
                try (Stream<Path> st = Files.walk(csboxDir)) {
                    List<Path> list = new ArrayList<>();
                    st.filter(Files::isRegularFile).forEach(list::add);
                    list.sort(Comparator.comparing(p -> csboxDir.relativize(p).toString().replace('\\', '/')));
                    for (Path p : list) {
                        String rel = csboxDir.relativize(p).toString().replace('\\', '/');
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

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static String componentText(Object v) {
        if (v instanceof Component c) {
            try {
                return c.getString();
            } catch (Throwable t) {
                return String.valueOf(c);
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
