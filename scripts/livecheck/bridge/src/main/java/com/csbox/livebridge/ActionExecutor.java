package com.csbox.livebridge;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;

/**
 * Executes POST /action commands on the Minecraft client thread.
 * Every method returns the JSON placed under "result" of a successful action;
 * ActionFailure becomes {"ok":false,"error":...}.
 */
final class ActionExecutor {

    private ActionExecutor() {
    }

    /** Default screen opened by "open_bulk" (the batch-opening overview). */
    static final String DEFAULT_BULK_SCREEN = "com.reclizer.csgobox.v1_21_1.gui.CsboxBulkOverviewScreen";

    private static final class ActionFailure extends RuntimeException {
        ActionFailure(String message) {
            super(message);
        }
    }

    private static ActionFailure fail(String message) {
        return new ActionFailure(message);
    }

    /** Runs on the client thread; never throws (all failures become ok:false). */
    static JsonObject execute(Minecraft mc, JsonObject req) {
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

    private static JsonElement dispatch(Minecraft mc, String action, JsonObject req) {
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
                return doOpenScreen(mc, optString(req, "className", DEFAULT_BULK_SCREEN));
            case "open_screen":
                return doOpenScreen(mc, reqString(req, "className"));
            case "stop":
                return doStop(mc);
            default:
                throw fail("unknown action: " + action + " (supported: command, chat, click, mouse_down, mouse_up, mouse_move, scroll, key, close, use_item, use_block, select_slot, open_bulk, open_screen, stop)");
        }
    }

    // ------------------------------------------------------------------
    // input helpers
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

    private static Screen requireScreen(Minecraft mc) {
        Screen s = mc.screen;
        if (s == null) {
            throw fail("no screen is open (screen is null)");
        }
        return s;
    }

    private static LocalPlayer requirePlayer(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            throw fail("not in a world (client player is null)");
        }
        return p;
    }

    private static String screenAfter(Minecraft mc) {
        Screen s = mc.screen;
        return s == null ? null : s.getClass().getName();
    }

    private static JsonObject interactionResult(InteractionResult res) {
        JsonObject r = new JsonObject();
        if (res == null) {
            r.addProperty("interaction", (String) null);
            return r;
        }
        r.addProperty("interaction", res.name());
        try {
            r.addProperty("consumesAction", res.consumesAction());
            r.addProperty("shouldSwing", res.shouldSwing());
        } catch (Throwable ignored) {
        }
        return r;
    }

    // ------------------------------------------------------------------
    // actions
    // ------------------------------------------------------------------

    private static JsonElement doCommand(Minecraft mc, JsonObject req) {
        String cmd = reqString(req, "command").trim();
        while (cmd.startsWith("/")) {
            cmd = cmd.substring(1);
        }
        if (cmd.isEmpty()) {
            throw fail("empty command");
        }
        LocalPlayer p = requirePlayer(mc);
        if (p.connection == null) {
            throw fail("no server connection");
        }
        p.connection.sendCommand(cmd);
        JsonObject r = new JsonObject();
        r.addProperty("command", cmd);
        r.addProperty("sent", true);
        return r;
    }

    private static JsonElement doChat(Minecraft mc, JsonObject req) {
        String text = optString(req, "text", optString(req, "message", null));
        if (text == null) {
            throw fail("missing string field 'text'");
        }
        LocalPlayer p = requirePlayer(mc);
        if (p.connection == null) {
            throw fail("no server connection");
        }
        p.connection.sendChat(text);
        JsonObject r = new JsonObject();
        r.addProperty("text", text);
        r.addProperty("sent", true);
        return r;
    }

    private static JsonElement doClick(Minecraft mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        int button = optInt(req, "button", 0);
        Screen s = requireScreen(mc);
        s.mouseMoved(x, y);
        boolean clicked = s.mouseClicked(x, y, button);
        boolean released = s.mouseReleased(x, y, button);
        JsonObject r = new JsonObject();
        r.addProperty("clicked", clicked);
        r.addProperty("released", released);
        r.addProperty("button", button);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("mouseMoved", true);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doMouseDown(Minecraft mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        int button = optInt(req, "button", 0);
        Screen s = requireScreen(mc);
        boolean clicked = s.mouseClicked(x, y, button);
        JsonObject r = new JsonObject();
        r.addProperty("clicked", clicked);
        r.addProperty("button", button);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doMouseUp(Minecraft mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        int button = optInt(req, "button", 0);
        Screen s = requireScreen(mc);
        boolean released = s.mouseReleased(x, y, button);
        JsonObject r = new JsonObject();
        r.addProperty("released", released);
        r.addProperty("button", button);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doMouseMove(Minecraft mc, JsonObject req) {
        double x = reqDouble(req, "x");
        double y = reqDouble(req, "y");
        Screen s = requireScreen(mc);
        s.mouseMoved(x, y);
        JsonObject r = new JsonObject();
        r.addProperty("moved", true);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doScroll(Minecraft mc, JsonObject req) {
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
        Screen s = requireScreen(mc);
        boolean handled = s.mouseScrolled(x, y, dx, dy);
        JsonObject r = new JsonObject();
        r.addProperty("handled", handled);
        r.addProperty("deltaX", dx);
        r.addProperty("deltaY", dy);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doKey(Minecraft mc, JsonObject req) {
        int keyCode = reqInt(req, "keyCode");
        int scanCode = optInt(req, "scanCode", 0);
        int modifiers = optInt(req, "modifiers", 0);
        Screen s = requireScreen(mc);
        boolean pressed = s.keyPressed(keyCode, scanCode, modifiers);
        boolean released = s.keyReleased(keyCode, scanCode, modifiers);
        JsonObject r = new JsonObject();
        r.addProperty("pressed", pressed);
        r.addProperty("released", released);
        r.addProperty("keyCode", keyCode);
        r.addProperty("scanCode", scanCode);
        r.addProperty("modifiers", modifiers);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doClose(Minecraft mc) {
        Screen s = requireScreen(mc);
        s.onClose();
        JsonObject r = new JsonObject();
        r.addProperty("closed", true);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    /**
     * Grabs the real framebuffer through vanilla's own screenshot path.
     * GDI PrintWindow returns the GL surface as a blank white window, so the
     * only faithful pixel capture is inside the client. The write happens on
     * the IO pool; the caller polls the returned directory for the file.
     */
    private static JsonElement doScreenshot(Minecraft mc, JsonObject req) {
        String name = optString(req, "name", "csbox-livecheck");
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), c -> {
        });
        JsonObject r = new JsonObject();
        r.addProperty("dir", new java.io.File(mc.gameDirectory, Screenshot.SCREENSHOT_DIR).getAbsolutePath());
        r.addProperty("name", name);
        return r;
    }

    private static JsonElement doUseItem(Minecraft mc) {
        LocalPlayer p = requirePlayer(mc);
        if (mc.gameMode == null) {
            throw fail("gameMode not available");
        }
        InteractionResult res = mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        return interactionResult(res);
    }

    private static Direction parseDirection(JsonObject req) {
        JsonElement e = req.get("face");
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            throw fail("missing 'face' (direction name or 3D data value 0..5)");
        }
        if (e.getAsJsonPrimitive().isNumber()) {
            int id = e.getAsInt();
            if (id < 0 || id > 5) {
                throw fail("face numeric value must be 0..5, got " + id);
            }
            return Direction.from3DDataValue(id);
        }
        String raw = e.getAsString().trim();
        if (raw.isEmpty()) {
            throw fail("empty 'face'");
        }
        if (raw.matches("-?\\d+")) {
            int id = Integer.parseInt(raw);
            if (id < 0 || id > 5) {
                throw fail("face numeric value must be 0..5, got " + id);
            }
            return Direction.from3DDataValue(id);
        }
        try {
            return Direction.valueOf(raw.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw fail("unknown face '" + raw + "' (use down/up/north/south/west/east or 0..5)");
        }
    }

    private static JsonElement doUseBlock(Minecraft mc, JsonObject req) {
        LocalPlayer p = requirePlayer(mc);
        if (mc.gameMode == null) {
            throw fail("gameMode not available");
        }
        int x = reqInt(req, "x");
        int y = reqInt(req, "y");
        int z = reqInt(req, "z");
        Direction dir = parseDirection(req);
        BlockPos pos = new BlockPos(x, y, z);
        Vec3 hitVec = new Vec3(
                x + 0.5 + dir.getStepX() * 0.5,
                y + 0.5 + dir.getStepY() * 0.5,
                z + 0.5 + dir.getStepZ() * 0.5);
        BlockHitResult hit = new BlockHitResult(hitVec, dir, pos, false);
        InteractionResult res = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
        JsonObject r = interactionResult(res);
        r.addProperty("x", x);
        r.addProperty("y", y);
        r.addProperty("z", z);
        r.addProperty("face", dir.name());
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doSelectSlot(Minecraft mc, JsonObject req) {
        int slot = reqInt(req, "slot");
        if (slot < 0 || slot > 8) {
            throw fail("slot must be 0..8, got " + slot);
        }
        LocalPlayer p = requirePlayer(mc);
        if (p.connection == null) {
            throw fail("no server connection");
        }
        p.getInventory().selected = slot;
        p.connection.send(new ServerboundSetCarriedItemPacket(slot));
        JsonObject r = new JsonObject();
        r.addProperty("selectedSlot", slot);
        r.addProperty("selectedSlotAfter", p.getInventory().selected);
        return r;
    }

    /**
     * Instantiates a no-arg csgobox Screen reflectively and shows it via
     * Minecraft#setScreen (which calls Screen#removed/added/init on the client
     * thread). Used to reach screens that normally need a held item or a key
     * combination, e.g. the bulk-opening overview.
     */
    private static JsonElement doOpenScreen(Minecraft mc, String className) {
        String cname = className == null ? "" : className.trim();
        if (cname.isEmpty()) {
            throw fail("empty className");
        }
        if (!cname.contains(".")) {
            cname = "com.reclizer.csgobox.v1_21_1.gui." + cname;
        }
        Class<?> cls = Reflect.loadClass(cname);
        if (cls == null) {
            throw fail("class not found: " + cname + " (is the csgobox build that provides it installed?)");
        }
        if (!Screen.class.isAssignableFrom(cls)) {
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
        String previous = screenAfter(mc);
        Object instance;
        try {
            instance = ctor.newInstance();
        } catch (InvocationTargetException ite) {
            Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
            throw fail("constructor of " + cname + " threw " + Reflect.brief(cause));
        } catch (Throwable t) {
            throw fail("could not instantiate " + cname + ": " + Reflect.brief(t));
        }
        if (!(instance instanceof Screen)) {
            throw fail("constructed object is not a Screen: " + cname);
        }
        Screen screen = (Screen) instance;
        mc.setScreen(screen);
        JsonObject r = new JsonObject();
        r.addProperty("opened", true);
        r.addProperty("requested_class", cname);
        r.addProperty("previous_screen", previous);
        Screen now = mc.screen;
        r.addProperty("screen_class", now != null ? now.getClass().getName() : null);
        String title = null;
        try {
            if (now != null && now.getTitle() != null) {
                title = now.getTitle().getString();
            }
        } catch (Throwable ignored) {
        }
        r.addProperty("screen_title", title);
        r.addProperty("screen_after", screenAfter(mc));
        return r;
    }

    private static JsonElement doStop(Minecraft mc) {
        boolean wasRunning = false;
        try {
            wasRunning = mc.isRunning();
        } catch (Throwable ignored) {
        }
        mc.stop();
        JsonObject r = new JsonObject();
        r.addProperty("stopping", true);
        r.addProperty("wasRunning", wasRunning);
        try {
            r.addProperty("runningAfter", mc.isRunning());
        } catch (Throwable ignored) {
        }
        return r;
    }
}
