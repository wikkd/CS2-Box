package com.csbox.livebridge.universal.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.csbox.livebridge.universal.core.Reflect.MISSING;
import static com.csbox.livebridge.universal.core.Reflect.boolVal;
import static com.csbox.livebridge.universal.core.Reflect.brief;
import static com.csbox.livebridge.universal.core.Reflect.call;
import static com.csbox.livebridge.universal.core.Reflect.constructorExact;
import static com.csbox.livebridge.universal.core.Reflect.field;
import static com.csbox.livebridge.universal.core.Reflect.invokeStrict;
import static com.csbox.livebridge.universal.core.Reflect.loadClass;
import static com.csbox.livebridge.universal.core.Reflect.newInstance;
import static com.csbox.livebridge.universal.core.Reflect.publicMethod;
import static com.csbox.livebridge.universal.core.Reflect.staticCall;
import static com.csbox.livebridge.universal.core.Reflect.staticCallT;
import static com.csbox.livebridge.universal.core.Reflect.staticField;
import static com.csbox.livebridge.universal.core.Reflect.str;

/**
 * Executes POST /action commands on the Minecraft client thread.
 *
 * <p>All Minecraft/csgobox calls are reflective, covering the 1.18.2/1.20.1
 * (old style int/double event methods, 3-arg mouseScrolled, 4-arg gameMode
 * methods), 1.21.1 (4-arg mouseScrolled, 2-arg useItem) and 26.x
 * (MouseButtonEvent / KeyEvent records, setScreenAndShow, no mc.screen field)
 * API generations from the same code.</p>
 */
final class ActionExecutor {

    private ActionExecutor() {
    }

    private static final class ActionFailure extends RuntimeException {
        ActionFailure(String message) {
            super(message);
        }
    }

    private static ActionFailure fail(String message) {
        return new ActionFailure(message);
    }

    private static final class DirInfo {
        Object value;
        String name;
        double dx;
        double dy;
        double dz;
    }

    /** Runs on the client thread; never throws (all failures become ok:false). */
    static JsonObject execute(Object mc, JsonObject req) {
        JsonObject out = new JsonObject();
        String action = "";
        try {
            JsonElement ae = req.get("action");
            if (ae != null && ae.isJsonPrimitive()) {
                action = ae.getAsString();
            }
        } catch (Throwable ignored) {
        }
        out.addProperty("action", action);
        try {
            if (action == null || action.isEmpty()) {
                throw fail("missing 'action'");
            }
            JsonElement res = dispatch(mc, action, req);
            out.addProperty("ok", true);
            out.add("result", res != null ? res : JsonNull.INSTANCE);
        } catch (Throwable t) {
            String msg = t instanceof ActionFailure
                    ? t.getMessage()
                    : (t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : ""));
            out.addProperty("ok", false);
            out.addProperty("error", msg);
        }
        out.addProperty("at_ms", System.currentTimeMillis());
        return out;
    }

    private static JsonElement dispatch(Object mc, String action, JsonObject req) {
        switch (action) {
            case "command":
                return doCommand(mc, req);
            case "chat":
                return doChat(mc, req);
            case "click":
                return doClick(mc, req);
            case "mouse_down":
                return doMouseDown(mc, req);
            case "mouse_up":
                return doMouseUp(mc, req);
            case "mouse_move":
                return doMouseMove(mc, req);
            case "scroll":
                return doScroll(mc, req);
            case "key":
                return doKey(mc, req);
            case "close":
                return doClose(mc);
            case "screenshot":
                return doScreenshot(mc, req);
            case "use_item":
                return doUseItem(mc);
            case "use_block":
                return doUseBlock(mc, req);
            case "select_slot":
                return doSelectSlot(mc, req);
            case "open_bulk":
                return doOpenScreen(mc, optString(req, "className", defaultBulkScreen()));
            case "open_screen":
                return doOpenScreen(mc, reqString(req, "className"));
            case "stop":
                return doStop(mc);
            default:
                throw fail("unknown action: " + action + " (supported: command, chat, click, mouse_down, mouse_up, mouse_move, scroll, key, close, screenshot, use_item, use_block, select_slot, open_bulk, open_screen, stop)");
        }
    }

    private static String defaultBulkScreen() {
        String module = BridgeCore.module();
        return "com.reclizer.csgobox." + (module != null ? module : "v1_21_1") + ".gui.CsboxBulkOverviewScreen";
    }

    // ------------------------------------------------------------------
    // request helpers
    // ------------------------------------------------------------------

    private static String reqString(JsonObject req, String key) {
        JsonElement e = req.get(key);
        if (e == null || !e.isJsonPrimitive()) {
            throw fail("missing string field '" + key + "'");
        }
        return e.getAsString();
    }

    private static String optString(JsonObject req, String key, String def) {
        JsonElement e = req.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return def;
        }
        return e.getAsString();
    }

    private static double reqDouble(JsonObject req, String key) {
        JsonElement e = req.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            throw fail("missing numeric field '" + key + "'");
        }
        return e.getAsDouble();
    }

    private static int reqInt(JsonObject req, String key) {
        JsonElement e = req.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            throw fail("missing numeric field '" + key + "'");
        }
        return e.getAsInt();
    }

    private static int optInt(JsonObject req, String key, int def) {
        JsonElement e = req.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return def;
        }
        return e.getAsInt();
    }

    // ------------------------------------------------------------------
    // state helpers
    // ------------------------------------------------------------------

    private static Object requireScreen(Object mc) {
        Object s = BridgeCore.currentScreen(mc);
        if (s == null) {
            throw fail("no screen is open (screen is null)");
        }
        return s;
    }

    private static Object requirePlayer(Object mc) {
        Object p = field(mc, "player");
        Object level = field(mc, "level");
        if (p == null || p == MISSING || level == null || level == MISSING) {
            throw fail("not in a world (client player is null)");
        }
        return p;
    }

    private static Object requireConnection(Object player) {
        Object conn = field(player, "connection");
        if (conn == null || conn == MISSING) {
            throw fail("no server connection");
        }
        return conn;
    }

    private static Object requireGameMode(Object mc) {
        Object gm = field(mc, "gameMode");
        if (gm == null || gm == MISSING) {
            throw fail("gameMode not available");
        }
        return gm;
    }

    private static Object mainHandEnum() {
        Class<?> handCls = loadClass("net.minecraft.world.InteractionHand");
        if (handCls == null) {
            throw new IllegalStateException("InteractionHand class not found");
        }
        Object hand = staticField(handCls, "MAIN_HAND");
        if (hand == null || hand == MISSING) {
            throw new IllegalStateException("InteractionHand.MAIN_HAND not found");
        }
        return hand;
    }

    private static void addScreenAfter(JsonObject r, Object mc) {
        r.addProperty("screen_after", BridgeCore.screenAfter(mc));
        r.addProperty("screen_after_simple", BridgeCore.screenAfterSimple(mc));
    }

    private static JsonObject interactionResult(Object res) {
        JsonObject r = new JsonObject();
        if (res == null || res == MISSING) {
            r.addProperty("interaction", (String) null);
            return r;
        }
        String name;
        if (res instanceof Enum<?> e) {
            name = e.name();
        } else {
            name = String.valueOf(res);
        }
        r.addProperty("interaction", name);
        Object ca = call(res, "consumesAction");
        if (ca instanceof Boolean b) {
            r.addProperty("consumesAction", b);
        }
        Object sw = call(res, "shouldSwing");
        if (sw instanceof Boolean b) {
            r.addProperty("shouldSwing", b);
        }
        return r;
    }

    private static boolean truthy(Object v) {
        return v instanceof Boolean b && b;
    }

    // ------------------------------------------------------------------
    // chat / commands
    // ------------------------------------------------------------------

    private static Object chatPacket(String text) {
        Class<?> chat = loadClass("net.minecraft.network.protocol.game.ServerboundChatPacket");
        if (chat != null) {
            Constructor<?> c = constructorExact(chat, String.class);
            if (c != null) {
                try {
                    return c.newInstance(text);
                } catch (Throwable t) {
                    throw new IllegalStateException("ServerboundChatPacket(String) failed: " + brief(t));
                }
            }
        }
        throw new IllegalStateException("no ServerboundChatPacket(String) constructor on this platform");
    }

    private static void sendPacket(Object conn, Object packet) {
        Class<?> pktClass = loadClass("net.minecraft.network.protocol.Packet");
        Method send = pktClass != null ? publicMethod(conn.getClass(), "send", pktClass) : null;
        if (send == null) {
            for (Method m : conn.getClass().getMethods()) {
                if (m.getName().equals("send") && m.getParameterCount() == 1) {
                    send = m;
                    break;
                }
            }
        }
        if (send == null) {
            throw new IllegalStateException("no send(Packet) method on " + conn.getClass().getName());
        }
        invokeStrict(conn, send, packet);
    }

    private static JsonElement doCommand(Object mc, JsonObject req) {
        String cmd = reqString(req, "command").trim();
        while (cmd.startsWith("/")) {
            cmd = cmd.substring(1);
        }
        if (cmd.isEmpty()) {
            throw fail("empty command");
        }
        Object p = requirePlayer(mc);
        Object conn = requireConnection(p);
        JsonObject r = new JsonObject();
        r.addProperty("command", cmd);
        Method sendCommand = publicMethod(conn.getClass(), "sendCommand", String.class);
        if (sendCommand != null) {
            invokeStrict(conn, sendCommand, cmd);
            r.addProperty("via", "sendCommand");
        } else {
            // 1.18.2: no ClientPacketListener#sendCommand; the equivalent wire
            // message is a chat packet whose text starts with '/'.
            Object packet = chatPacket("/" + cmd);
            sendPacket(conn, packet);
            r.addProperty("via", packet.getClass().getSimpleName());
        }
        r.addProperty("sent", true);
        return r;
    }

    private static JsonElement doChat(Object mc, JsonObject req) {
        String text = optString(req, "text", optString(req, "message", null));
        if (text == null) {
            throw fail("missing string field 'text'");
        }
        Object p = requirePlayer(mc);
        Object conn = requireConnection(p);
        JsonObject r = new JsonObject();
        r.addProperty("text", text);
        Method sendChat = publicMethod(conn.getClass(), "sendChat", String.class);
        if (sendChat != null) {
            invokeStrict(conn, sendChat, text);
            r.addProperty("via", "sendChat");
        } else {
            Object packet = chatPacket(text);
            sendPacket(conn, packet);
            r.addProperty("via", packet.getClass().getSimpleName());
        }
        r.addProperty("sent", true);
        return r;
    }

    // ------------------------------------------------------------------
    // screen input (old int/double API and 26.x event-record API)
    // ------------------------------------------------------------------

    private static Object newMouseEvent(double x, double y, int button, int modifiers) {
        Class<?> mbi = loadClass("net.minecraft.client.input.MouseButtonInfo");
        Class<?> mbe = loadClass("net.minecraft.client.input.MouseButtonEvent");
        if (mbi == null || mbe == null) {
            throw new IllegalStateException("MouseButtonEvent classes not found");
        }
        Object info = newInstance(mbi, button, modifiers);
        return newInstance(mbe, x, y, info);
    }

    private static boolean mouseClicked(Object s, double x, double y, int button, int modifiers) {
        Class<?> mbe = loadClass("net.minecraft.client.input.MouseButtonEvent");
        Method m = mbe != null ? publicMethod(s.getClass(), "mouseClicked", mbe, boolean.class) : null;
        if (m != null) {
            Object ev = newMouseEvent(x, y, button, modifiers);
            return truthy(invokeStrict(s, m, ev, Boolean.FALSE));
        }
        m = publicMethod(s.getClass(), "mouseClicked", double.class, double.class, int.class);
        if (m == null) {
            throw new IllegalStateException("no usable mouseClicked method on " + s.getClass().getName());
        }
        return truthy(invokeStrict(s, m, x, y, button));
    }

    private static boolean mouseReleased(Object s, double x, double y, int button, int modifiers) {
        Class<?> mbe = loadClass("net.minecraft.client.input.MouseButtonEvent");
        Method m = mbe != null ? publicMethod(s.getClass(), "mouseReleased", mbe) : null;
        if (m != null) {
            Object ev = newMouseEvent(x, y, button, modifiers);
            return truthy(invokeStrict(s, m, ev));
        }
        m = publicMethod(s.getClass(), "mouseReleased", double.class, double.class, int.class);
        if (m == null) {
            throw new IllegalStateException("no usable mouseReleased method on " + s.getClass().getName());
        }
        return truthy(invokeStrict(s, m, x, y, button));
    }

    private static void mouseMoved(Object s, double x, double y) {
        Method m = publicMethod(s.getClass(), "mouseMoved", double.class, double.class);
        if (m == null) {
            throw new IllegalStateException("no mouseMoved(double,double) on " + s.getClass().getName());
        }
        invokeStrict(s, m, x, y);
    }

    private static boolean mouseScrolled(Object s, double x, double y, double dx, double dy) {
        Method m4 = publicMethod(s.getClass(), "mouseScrolled", double.class, double.class, double.class, double.class);
        if (m4 != null) {
            return truthy(invokeStrict(s, m4, x, y, dx, dy));
        }
        Method m3 = publicMethod(s.getClass(), "mouseScrolled", double.class, double.class, double.class);
        if (m3 != null) {
            // 1.18.2 / 1.20.1 only carry the vertical delta
            return truthy(invokeStrict(s, m3, x, y, dy));
        }
        throw new IllegalStateException("no usable mouseScrolled method on " + s.getClass().getName());
    }

    private static boolean keyPressed(Object s, int keyCode, int scanCode, int modifiers) {
        Class<?> ke = loadClass("net.minecraft.client.input.KeyEvent");
        Method m = ke != null ? publicMethod(s.getClass(), "keyPressed", ke) : null;
        if (m != null) {
            Object ev = newInstance(ke, keyCode, scanCode, modifiers);
            return truthy(invokeStrict(s, m, ev));
        }
        m = publicMethod(s.getClass(), "keyPressed", int.class, int.class, int.class);
        if (m == null) {
            throw new IllegalStateException("no usable keyPressed method on " + s.getClass().getName());
        }
        return truthy(invokeStrict(s, m, keyCode, scanCode, modifiers));
    }

    private static boolean keyReleased(Object s, int keyCode, int scanCode, int modifiers) {
        Class<?> ke = loadClass("net.minecraft.client.input.KeyEvent");
        Method m = ke != null ? publicMethod(s.getClass(), "keyReleased", ke) : null;
        if (m != null) {
            Object ev = newInstance(ke, keyCode, scanCode, modifiers);
            return truthy(invokeStrict(s, m, ev));
        }
        m = publicMethod(s.getClass(), "keyReleased", int.class, int.class, int.class);
        if (m == null) {
            throw new IllegalStateException("no usable keyReleased method on " + s.getClass().getName());
        }
        return truthy(invokeStrict(s, m, keyCode, scanCode, modifiers));
    }

    private static JsonElement doClick(Object mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        int button = optInt(req, "button", 0);
        int modifiers = optInt(req, "modifiers", 0);
        Object s = requireScreen(mc);
        mouseMoved(s, x, y);
        boolean clicked = mouseClicked(s, x, y, button, modifiers);
        boolean released = mouseReleased(s, x, y, button, modifiers);
        JsonObject r = new JsonObject();
        r.addProperty("clicked", clicked);
        r.addProperty("released", released);
        r.addProperty("button", button);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("mouseMoved", true);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doMouseDown(Object mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        int button = optInt(req, "button", 0);
        int modifiers = optInt(req, "modifiers", 0);
        Object s = requireScreen(mc);
        boolean clicked = mouseClicked(s, x, y, button, modifiers);
        JsonObject r = new JsonObject();
        r.addProperty("clicked", clicked);
        r.addProperty("button", button);
        r.addProperty("x", x);
        r.addProperty("y", y);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doMouseUp(Object mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        int button = optInt(req, "button", 0);
        int modifiers = optInt(req, "modifiers", 0);
        Object s = requireScreen(mc);
        boolean released = mouseReleased(s, x, y, button, modifiers);
        JsonObject r = new JsonObject();
        r.addProperty("released", released);
        r.addProperty("button", button);
        r.addProperty("x", x);
        r.addProperty("y", y);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doMouseMove(Object mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        Object s = requireScreen(mc);
        mouseMoved(s, x, y);
        JsonObject r = new JsonObject();
        r.addProperty("moved", true);
        r.addProperty("x", x);
        r.addProperty("y", y);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doScroll(Object mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        boolean any = req.has("deltaX") || req.has("deltaY") || req.has("scrollX") || req.has("scrollY");
        if (!any) {
            throw fail("scroll requires deltaX/deltaY (or scrollX/scrollY)");
        }
        double dx = 0.0;
        double dy = 0.0;
        if (req.has("deltaX")) {
            dx = reqDouble(req, "deltaX");
        } else if (req.has("scrollX")) {
            dx = reqDouble(req, "scrollX");
        }
        if (req.has("deltaY")) {
            dy = reqDouble(req, "deltaY");
        } else if (req.has("scrollY")) {
            dy = reqDouble(req, "scrollY");
        }
        Object s = requireScreen(mc);
        boolean handled = mouseScrolled(s, x, y, dx, dy);
        JsonObject r = new JsonObject();
        r.addProperty("handled", handled);
        r.addProperty("deltaX", dx);
        r.addProperty("deltaY", dy);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doKey(Object mc, JsonObject req) {
        int keyCode = reqInt(req, "keyCode");
        int scanCode = optInt(req, "scanCode", 0);
        int modifiers = optInt(req, "modifiers", 0);
        Object s = requireScreen(mc);
        boolean pressed = keyPressed(s, keyCode, scanCode, modifiers);
        boolean released = keyReleased(s, keyCode, scanCode, modifiers);
        JsonObject r = new JsonObject();
        r.addProperty("pressed", pressed);
        r.addProperty("released", released);
        r.addProperty("keyCode", keyCode);
        r.addProperty("scanCode", scanCode);
        r.addProperty("modifiers", modifiers);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doClose(Object mc) {
        Object s = requireScreen(mc);
        Method m = publicMethod(s.getClass(), "onClose") != null ? publicMethod(s.getClass(), "onClose")
                : findNamed(s.getClass(), "onClose", 0);
        if (m == null) {
            throw new IllegalStateException("no onClose() method on " + s.getClass().getName());
        }
        invokeStrict(s, m);
        JsonObject r = new JsonObject();
        r.addProperty("closed", true);
        addScreenAfter(r, mc);
        return r;
    }

    /**
     * Grabs the real framebuffer through vanilla's own Screenshot.grab path,
     * which is faithful on every platform (GDI window capture returns a blank
     * GL surface). The PNG is written on the IO pool, so the caller polls the
     * returned directory. Covers 1.18.2/1.20.1/1.21.1 (4-arg grab) and 26.x
     * (5-arg grab with downscale factor), with a 3-arg fallback.
     */
    private static JsonElement doScreenshot(Object mc, JsonObject req) {
        String name = optString(req, "name", "csbox-livecheck");
        Class<?> shotCls = loadClass("net.minecraft.client.Screenshot");
        if (shotCls == null) {
            throw fail("net.minecraft.client.Screenshot not found");
        }
        Object gameDir = field(mc, "gameDirectory");
        if (!(gameDir instanceof File dir)) {
            throw fail("Minecraft.gameDirectory not available");
        }
        Object target = call(mc, "getMainRenderTarget");
        if (target == null || target == MISSING) {
            throw fail("Minecraft.getMainRenderTarget not available");
        }
        Consumer<Object> noop = ignored -> {
        };
        List<String> errors = new ArrayList<>();
        Object shotDir = staticField(shotCls, "SCREENSHOT_DIR");
        String subDir = shotDir instanceof String s ? s : "screenshots";
        String effectiveName = name;
        boolean ok = staticCallT(shotCls, "grab", errors, dir, name, target, noop) != MISSING;
        if (!ok) {
            ok = staticCallT(shotCls, "grab", errors, dir, name, target, 1, noop) != MISSING;
        }
        if (!ok) {
            effectiveName = null;
            ok = staticCallT(shotCls, "grab", errors, dir, target, noop) != MISSING;
        }
        if (!ok) {
            throw fail("no compatible Screenshot.grab signature: " + errors);
        }
        JsonObject r = new JsonObject();
        r.addProperty("dir", new File(dir, subDir).getAbsolutePath());
        r.addProperty("name", effectiveName);
        return r;
    }

    // ------------------------------------------------------------------
    // in-world interactions
    // ------------------------------------------------------------------

    private static Method findNamed(Class<?> cls, String name, int argc) {
        try {
            for (Method m : cls.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == argc) {
                    return m;
                }
            }
        } catch (Throwable ignored) {
        }
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == argc) {
                        return m;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static JsonElement doUseItem(Object mc) {
        Object p = requirePlayer(mc);
        Object gm = requireGameMode(mc);
        Object hand = mainHandEnum();
        Method m2 = findNamed(gm.getClass(), "useItem", 2);
        Object res;
        if (m2 != null) {
            res = invokeStrict(gm, m2, p, hand);
        } else {
            Method m3 = findNamed(gm.getClass(), "useItem", 3);
            if (m3 == null) {
                throw new IllegalStateException("no useItem method on " + gm.getClass().getName());
            }
            res = invokeStrict(gm, m3, p, field(mc, "level"), hand);
        }
        JsonObject r = interactionResult(res);
        addScreenAfter(r, mc);
        return r;
    }

    private static DirInfo parseDirection(JsonObject req) {
        JsonElement e = req.get("face");
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            throw fail("missing 'face' (direction name or 3D data value 0..5)");
        }
        Class<?> dirCls = loadClass("net.minecraft.core.Direction");
        if (dirCls == null) {
            throw new IllegalStateException("Direction class not found");
        }
        Object dir = null;
        if (e.getAsJsonPrimitive().isNumber()) {
            int id = e.getAsInt();
            if (id < 0 || id > 5) {
                throw fail("face numeric value must be 0..5, got " + id);
            }
            dir = directionFromId(dirCls, id);
        } else {
            String raw = e.getAsString().trim();
            if (raw.isEmpty()) {
                throw fail("empty 'face'");
            }
            if (raw.matches("-?\\d+")) {
                int id = Integer.parseInt(raw);
                if (id < 0 || id > 5) {
                    throw fail("face numeric value must be 0..5, got " + id);
                }
                dir = directionFromId(dirCls, id);
            } else {
                String up = raw.toUpperCase(Locale.ROOT);
                Object[] consts = dirCls.getEnumConstants();
                if (consts != null) {
                    for (Object c : consts) {
                        if (c instanceof Enum<?> en && en.name().equals(up)) {
                            dir = c;
                            break;
                        }
                    }
                }
                if (dir == null) {
                    throw fail("unknown face '" + raw + "' (use down/up/north/south/west/east or 0..5)");
                }
            }
        }
        DirInfo d = new DirInfo();
        d.value = dir;
        d.name = dir instanceof Enum<?> en ? en.name() : String.valueOf(dir);
        switch (d.name) {
            case "DOWN":
                d.dy = -1;
                break;
            case "UP":
                d.dy = 1;
                break;
            case "NORTH":
                d.dz = -1;
                break;
            case "SOUTH":
                d.dz = 1;
                break;
            case "WEST":
                d.dx = -1;
                break;
            case "EAST":
                d.dx = 1;
                break;
            default:
                throw fail("unknown direction name '" + d.name + "'");
        }
        return d;
    }

    private static Object directionFromId(Class<?> dirCls, int id) {
        Method f = publicMethod(dirCls, "from3DDataValue", int.class);
        if (f != null) {
            return invokeStrict(null, f, id);
        }
        Object[] consts = dirCls.getEnumConstants();
        if (consts != null && id >= 0 && id < consts.length) {
            return consts[id];
        }
        throw new IllegalStateException("cannot resolve Direction for 3D data value " + id);
    }

    private static JsonElement doUseBlock(Object mc, JsonObject req) {
        Object p = requirePlayer(mc);
        Object gm = requireGameMode(mc);
        int x = reqInt(req, "x");
        int y = reqInt(req, "y");
        int z = reqInt(req, "z");
        DirInfo dir = parseDirection(req);
        Class<?> blockPosCls = loadClass("net.minecraft.core.BlockPos");
        Class<?> vec3Cls = loadClass("net.minecraft.world.phys.Vec3");
        Class<?> bhrCls = loadClass("net.minecraft.world.phys.BlockHitResult");
        if (blockPosCls == null || vec3Cls == null || bhrCls == null) {
            throw new IllegalStateException("BlockPos/Vec3/BlockHitResult classes not found");
        }
        Object pos = newInstance(blockPosCls, x, y, z);
        double hx = x + 0.5 + dir.dx * 0.5;
        double hy = y + 0.5 + dir.dy * 0.5;
        double hz = z + 0.5 + dir.dz * 0.5;
        Object vec = newInstance(vec3Cls, hx, hy, hz);
        Object hit = newInstance(bhrCls, vec, dir.value, pos, Boolean.FALSE);
        Object hand = mainHandEnum();
        Object res;
        Method m3 = findNamed(gm.getClass(), "useItemOn", 3);
        if (m3 != null) {
            res = invokeStrict(gm, m3, p, hand, hit);
        } else {
            Method m4 = findNamed(gm.getClass(), "useItemOn", 4);
            if (m4 == null) {
                throw new IllegalStateException("no useItemOn method on " + gm.getClass().getName());
            }
            // 1.18.2: useItemOn(LocalPlayer, ClientLevel, InteractionHand, BlockHitResult)
            res = invokeStrict(gm, m4, p, field(mc, "level"), hand, hit);
        }
        JsonObject r = interactionResult(res);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("z", z);
        r.addProperty("face", dir.name);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doSelectSlot(Object mc, JsonObject req) {
        int slot = reqInt(req, "slot");
        if (slot < 0 || slot > 8) {
            throw fail("slot must be 0..8, got " + slot);
        }
        Object p = requirePlayer(mc);
        Object conn = requireConnection(p);
        Object inv = call(p, "getInventory");
        if (inv == null || inv == MISSING) {
            throw fail("player inventory unavailable");
        }
        boolean set = Reflect.setField(inv, "selected", slot);
        boolean reflectOk = false;
        if (set) {
            Integer check = Reflect.intVal(field(inv, "selected"));
            reflectOk = check != null && check == slot;
        }
        if (!reflectOk) {
            Method ms = publicMethod(inv.getClass(), "setSelectedSlot", int.class);
            if (ms == null) {
                throw new IllegalStateException("cannot set selected slot on " + inv.getClass().getName());
            }
            invokeStrict(inv, ms, slot);
        }
        Class<?> pktCls = loadClass("net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket");
        if (pktCls == null) {
            throw new IllegalStateException("ServerboundSetCarriedItemPacket class not found");
        }
        Object pkt = newInstance(pktCls, slot);
        sendPacket(conn, pkt);
        Integer after = Reflect.intVal(field(inv, "selected"));
        if (after == null) {
            after = Reflect.intVal(call(inv, "getSelectedSlot"));
        }
        JsonObject r = new JsonObject();
        r.addProperty("selectedSlot", slot);
        r.addProperty("selectedSlotAfter", after);
        return r;
    }

    // ------------------------------------------------------------------
    // open_screen / open_bulk / stop
    // ------------------------------------------------------------------

    private static JsonElement doOpenScreen(Object mc, String className) {
        String cname = className == null ? "" : className.trim();
        if (cname.isEmpty()) {
            throw fail("empty className");
        }
        if (!cname.contains(".")) {
            String module = BridgeCore.module();
            cname = "com.reclizer.csgobox." + (module != null ? module : "v1_21_1") + ".gui." + cname;
        }
        Class<?> cls = loadClass(cname);
        if (cls == null) {
            throw fail("class not found: " + cname + " (is the csgobox build that provides it installed?)");
        }
        Class<?> screenCls = loadClass("net.minecraft.client.gui.screens.Screen");
        if (screenCls != null && !screenCls.isAssignableFrom(cls)) {
            throw fail("class is not a Screen: " + cname);
        }
        Constructor<?> ctor;
        try {
            ctor = cls.getDeclaredConstructor();
        } catch (NoSuchMethodException nsme) {
            throw fail("no no-arg constructor in " + cname);
        }
        try {
            ctor.setAccessible(true);
        } catch (Throwable ignored) {
        }
        String previous = BridgeCore.screenAfter(mc);
        Object instance;
        try {
            instance = ctor.newInstance();
        } catch (java.lang.reflect.InvocationTargetException ite) {
            Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
            throw fail("constructor of " + cname + " threw " + brief(cause));
        } catch (Throwable t) {
            throw fail("could not instantiate " + cname + ": " + brief(t));
        }
        if (screenCls != null && !screenCls.isInstance(instance)) {
            throw fail("constructed object is not a Screen: " + cname);
        }
        BridgeCore.setScreen(mc, instance);
        JsonObject r = new JsonObject();
        r.addProperty("opened", true);
        r.addProperty("requested_class", cname);
        r.addProperty("previous_screen", previous);
        Object now = BridgeCore.currentScreen(mc);
        r.addProperty("screen_class", now != null ? now.getClass().getName() : null);
        String title = null;
        try {
            if (now != null) {
                title = Reflect.textOf(call(now, "getTitle"));
            }
        } catch (Throwable ignored) {
        }
        r.addProperty("screen_title", title);
        addScreenAfter(r, mc);
        return r;
    }

    private static JsonElement doStop(Object mc) {
        boolean wasRunning = false;
        try {
            wasRunning = Boolean.TRUE.equals(boolVal(call(mc, "isRunning")));
        } catch (Throwable ignored) {
        }
        call(mc, "stop");
        JsonObject r = new JsonObject();
        r.addProperty("stopping", true);
        r.addProperty("wasRunning", wasRunning);
        try {
            Object after = call(mc, "isRunning");
            if (after instanceof Boolean b) {
                r.addProperty("runningAfter", b);
            }
        } catch (Throwable ignored) {
        }
        return r;
    }
}
