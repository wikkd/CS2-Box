package com.csbox.livebridge.universal.core;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import selftest.FakeConnection;
import selftest.FakeConnectionOld;
import selftest.FakeGameMode;
import selftest.FakeGameModeOld;
import selftest.FakeInventory26;
import selftest.FakeInventoryOld;
import selftest.FakeLegacyItemStack;
import selftest.FakeLevel;
import selftest.FakePlayer;
import selftest.NewScreen;
import selftest.OldScreen;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;

/**
 * Fake-Minecraft reflection selftest for the universal LiveBridge core.
 *
 * <p>No real game is started: fake classes named like the Minecraft ones
 * (net.minecraft.client.Minecraft, fake MouseButtonEvent/KeyEvent record
 * shapes, fake Direction/BlockPos/BlockHitResult, fake csgobox registries and
 * screens) exercise the exact reflection paths the bridge uses on 26.x and on
 * the old (1.18.2-1.21.1) event API, and the real BridgeCore HTTP server is
 * started on an ephemeral port to verify /health, /state and /action
 * end-to-end including client-thread dispatch through Minecraft#submit.</p>
 */
public final class BridgeSelfTest {

    private static final List<JsonObject> TESTS = new ArrayList<>();
    private static final List<String> FAILURES = new ArrayList<>();
    private static int passed;

    private BridgeSelfTest() {
    }

    static void ok(String name, boolean cond) {
        ok(name, cond, null);
    }

    static void ok(String name, boolean cond, String detail) {
        JsonObject t = new JsonObject();
        t.addProperty("name", name);
        t.addProperty("ok", cond);
        if (detail != null) {
            t.addProperty("detail", detail);
        }
        TESTS.add(t);
        if (cond) {
            passed++;
        } else {
            FAILURES.add(name + (detail != null ? " :: " + detail : ""));
        }
    }

    static void eq(String name, Object expected, Object actual) {
        boolean c = Objects.equals(expected, actual);
        ok(name, c, c ? String.valueOf(actual) : "expected=" + expected + " actual=" + actual);
    }

    static void eqNum(String name, double expected, double actual) {
        ok(name, Math.abs(expected - actual) < 1e-9, "expected=" + expected + " actual=" + actual);
    }

    static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    static JsonObject req(String action) {
        JsonObject o = new JsonObject();
        o.addProperty("action", action);
        return o;
    }

    static JsonObject getJson(HttpClient hc, String url) throws Exception {
        HttpResponse<String> r = hc.send(HttpRequest.newBuilder(URI.create(url)).GET()
                .timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString(r.body()).getAsJsonObject();
    }

    static JsonObject post(HttpClient hc, String base, JsonObject body) throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/action"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .timeout(Duration.ofSeconds(30)).build();
        HttpResponse<String> resp = hc.send(r, HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    static JsonObject resultOf(JsonObject envelope) {
        return envelope.getAsJsonObject("result");
    }

    public static void main(String[] args) throws Exception {
        Path work = Paths.get(args.length > 0 ? args[0] : "build/livecheck/bridge_universal/_selftest").toAbsolutePath();
        Path gameDir = work.resolve("gamedir");
        Files.createDirectories(gameDir.resolve("config/csbox/boxes"));
        Files.writeString(gameDir.resolve("config/csbox/boxes/a.json"), "{}");
        Files.writeString(gameDir.resolve("config/csbox/_prices.json"), "{}");

        Minecraft mc = new Minecraft(gameDir.toFile());
        Minecraft.instance = mc;
        FakePlayer player = new FakePlayer();
        FakeConnection conn = new FakeConnection();
        player.connection = conn;
        FakeInventory26 inv26 = (FakeInventory26) player.inventory;
        FakeGameMode gameMode = new FakeGameMode();
        mc.player = player;
        mc.level = new FakeLevel();
        mc.gameMode = gameMode;
        mc.screen = new com.reclizer.csgobox.v1_21_1.gui.CsboxScreen();

        // ============================================================
        // 1. StateCollector: CsboxScreen snapshot + inventory + csgobox
        // ============================================================
        JsonObject s = StateCollector.collect(mc);
        eq("state.ok", true, s.get("ok").getAsBoolean());
        eq("state.screen_open", true, s.get("screen_open").getAsBoolean());
        eq("state.screen_type", "CsboxScreen", str(s, "screen_type"));
        eq("state.screen_simple_class", "CsboxScreen", str(s, "screen_simple_class"));
        eq("state.screen_class", "com.reclizer.csgobox.v1_21_1.gui.CsboxScreen", str(s, "screen_class"));
        eq("state.screen_title", "Csbox Screen", str(s, "screen_title"));
        eq("state.guiWidth", 427, s.get("guiWidth").getAsInt());
        eq("state.guiHeight", 240, s.get("guiHeight").getAsInt());
        eqNum("state.guiScale", 2.0, s.get("guiScale").getAsDouble());
        eq("state.fbWidth", 1708, s.get("fbWidth").getAsInt());
        eq("state.fbHeight", 960, s.get("fbHeight").getAsInt());
        eq("state.window_width", 854, s.get("window_width").getAsInt());
        eq("state.window_height", 480, s.get("window_height").getAsInt());
        eq("state.window_x", 100, s.get("window_x").getAsInt());
        eq("state.window_y", 50, s.get("window_y").getAsInt());
        eq("state.inWorld", true, s.get("inWorld").getAsBoolean());
        eq("state.dimension", "minecraft:overworld", str(s, "dimension"));
        eq("state.gameTime", 1234L, s.get("gameTime").getAsLong());
        eq("state.dayTime", 5678L, s.get("dayTime").getAsLong());
        eq("state.fps", 60, s.get("fps").getAsInt());

        JsonObject pl = s.getAsJsonObject("player");
        eq("player.name", "LiveTest", str(pl, "name"));
        eq("player.uuid", "00000000-0000-0000-0000-000000000123", str(pl, "uuid"));
        eqNum("player.x", 12.5, pl.get("x").getAsDouble());
        eqNum("player.y", 64.0, pl.get("y").getAsDouble());
        eqNum("player.z", -3.25, pl.get("z").getAsDouble());
        eqNum("player.yaw", 90.0, pl.get("yaw").getAsDouble());
        eqNum("player.pitch", 0.0, pl.get("pitch").getAsDouble());
        eq("player.gamemode", "creative", str(pl, "gamemode"));
        eq("player.selectedSlot", 0, pl.get("selectedSlot").getAsInt());
        eq("player.experienceLevel", 7, pl.get("experienceLevel").getAsInt());
        eq("player.foodLevel", 18, pl.get("foodLevel").getAsInt());
        eq("player.mainHand.id", "csgobox:csgo_box", str(pl.getAsJsonObject("mainHand"), "id"));
        eq("player.mainHand.boxId", "csgobox:lc_plain", str(pl.getAsJsonObject("mainHand"), "boxId"));

        JsonArray hotbar = s.getAsJsonArray("hotbar");
        JsonArray inventory = s.getAsJsonArray("inventory");
        eq("inv.hotbar.size", 9, hotbar.size());
        eq("inv.inventory.size", 36, inventory.size());
        eq("inv.hotbar[0].hotbarSlot", 0, hotbar.get(0).getAsJsonObject().get("hotbarSlot").getAsInt());
        eq("inv.hotbar[0].slot", 0, hotbar.get(0).getAsJsonObject().get("slot").getAsInt());
        eq("inv.hotbar[0].id", "csgobox:csgo_box", str(hotbar.get(0).getAsJsonObject(), "id"));
        eq("inv.hotbar[0].count", 2, hotbar.get(0).getAsJsonObject().get("count").getAsInt());
        eq("inv.hotbar[0].boxId", "csgobox:lc_plain", str(hotbar.get(0).getAsJsonObject(), "boxId"));
        eq("inv.hotbar[0].components.box_id", "csgobox:lc_plain",
                str(hotbar.get(0).getAsJsonObject().getAsJsonObject("components"), "csgobox:box_id"));
        eq("inv.inventory[1].id", "minecraft:apple", str(inventory.get(1).getAsJsonObject(), "id"));
        eq("inv.inventory[2].empty", true, inventory.get(2).getAsJsonObject().get("empty").getAsBoolean());
        eq("inv.inventory[2].id", "minecraft:air", str(inventory.get(2).getAsJsonObject(), "id"));
        JsonObject sum = s.getAsJsonObject("inventorySummary");
        eq("inv.summary.totalItems", 5L, sum.get("totalItems").getAsLong());
        eq("inv.summary.occupiedSlots", 2, sum.get("occupiedSlots").getAsInt());
        eq("inv.summary.counts.csgo_box", 2, sum.getAsJsonObject("counts").get("csgobox:csgo_box").getAsInt());
        eq("inv.summary.counts.apple", 3, sum.getAsJsonObject("counts").get("minecraft:apple").getAsInt());
        eq("inv.armor.size (26-style inventory has no armor field)", 0, s.getAsJsonArray("armor").size());

        JsonObject snap = s.getAsJsonObject("screen_snapshot");
        eq("snap.type", "CsboxScreen", str(snap, "type"));
        eq("snap.syncRequestId", 4242L, snap.get("syncRequestId").getAsLong());
        eq("snap.expectedBoxId", "csgobox:lc_plain", str(snap, "expectedBoxId"));
        eq("snap.hasExpectedBoxId", true, snap.get("hasExpectedBoxId").getAsBoolean());
        eq("snap.openClicked", true, snap.get("openClicked").getAsBoolean());
        eq("snap.boxEmpty", false, snap.get("boxEmpty").getAsBoolean());
        ok("snap.hint null", snap.get("hint").isJsonNull(), String.valueOf(snap.get("hint")));
        eq("snap.hintTicks", 0, snap.get("hintTicks").getAsInt());
        eq("snap.page", 1, snap.get("page").getAsInt());
        eq("snap.boxKeyCount", 1, snap.get("boxKeyCount").getAsInt());
        eq("snap.pityRemaining", -1, snap.get("pityRemaining").getAsInt());
        eq("snap.renderableCount", 2, snap.get("renderableCount").getAsInt());
        eq("snap.pageCount", 1, snap.get("pageCount").getAsInt());
        eq("snap.itemCount", 2, snap.get("itemCount").getAsInt());
        eq("snap.gradeList[0]", 4, snap.getAsJsonArray("gradeList").get(0).getAsInt());
        eq("snap.gradeList[1]", 1, snap.getAsJsonArray("gradeList").get(1).getAsInt());
        JsonObject firstItem = snap.getAsJsonArray("itemsList").get(0).getAsJsonObject();
        eq("snap.itemsList[0].id", "csgobox:csgo_box", str(firstItem, "id"));
        eq("snap.itemsList[0].boxId", "csgobox:lc_plain", str(firstItem, "boxId"));
        eq("snap.itemsList[0].grade", 4, firstItem.get("grade").getAsInt());
        eq("snap.itemsList[0].slot", 0, firstItem.get("slot").getAsInt());
        eq("snap.itemsList[1].grade", 1, snap.getAsJsonArray("itemsList").get(1).getAsJsonObject().get("grade").getAsInt());
        eq("snap.itemsList[1].components empty", 0, snap.getAsJsonArray("itemsList").get(1).getAsJsonObject()
                .getAsJsonObject("components").size());

        JsonObject cg = s.getAsJsonObject("csgobox");
        eq("cg.boxCount", 3, cg.get("boxCount").getAsInt());
        JsonObject box0 = cg.getAsJsonArray("boxes").get(0).getAsJsonObject();
        eq("cg.boxes[0].id", "csgobox:lc_plain", str(box0, "id"));
        eq("cg.boxes[0].name", "Plain Box", str(box0, "name"));
        eq("cg.boxes[0].type", "normal", str(box0, "type"));
        eq("cg.boxes[0].gradeCount", 5, box0.get("gradeCount").getAsInt());
        eq("cg.boxes[1].keyItem", "csgobox:csgo_key0", str(cg.getAsJsonArray("boxes").get(1).getAsJsonObject(), "keyItem"));
        eq("cg.boxes[2].terminal", true, cg.getAsJsonArray("boxes").get(2).getAsJsonObject().get("terminal").getAsBoolean());
        eq("cg.priceCount", 2, cg.get("priceCount").getAsInt());
        eq("cg.priceHash", "hash-abc", str(cg, "priceHash"));
        eq("cg.quoteCaps[0]", -1, cg.getAsJsonArray("quoteCaps").get(0).getAsInt());
        eq("cg.quoteCaps[1]", 5, cg.getAsJsonArray("quoteCaps").get(1).getAsInt());
        eq("cg.priceEntries.diamond.min", 10, cg.getAsJsonObject("priceEntries")
                .getAsJsonObject("minecraft:diamond").get("min").getAsInt());
        eq("cg.priceEntryCount", 2, cg.get("priceEntryCount").getAsInt());
        eq("cg.textBlockCount", 1, cg.get("textBlockCount").getAsInt());
        JsonObject tb0 = cg.getAsJsonArray("textBlocks").get(0).getAsJsonObject();
        eq("cg.textBlocks[0].lines[0].text", "SERVER-TEXT-MARKER-V2", str(tb0.getAsJsonArray("lines").get(0).getAsJsonObject(), "text"));
        eq("cg.textBlocks[0].lines[0].style.argb", 0xFFDB8845,
                tb0.getAsJsonArray("lines").get(0).getAsJsonObject().getAsJsonObject("style").get("argb").getAsInt());
        eq("cg.textBlocks[0].when.boxes[0]", "csgobox:lc_plain",
                tb0.getAsJsonObject("when").getAsJsonArray("boxes").get(0).getAsString());
        eq("cg.configFileCount", 2, cg.get("configFileCount").getAsInt());
        ok("cg.configFiles contains boxes/a.json", cg.getAsJsonArray("configFiles").toString().contains("boxes/a.json"),
                cg.getAsJsonArray("configFiles").toString());
        eq("cg.csboxConfigDirExists", true, cg.get("csboxConfigDirExists").getAsBoolean());
        ok("cg.error null", cg.get("error").isJsonNull(), String.valueOf(cg.get("error")));
        eq("cg.errors empty", 0, cg.getAsJsonArray("errors").size());
        eq("mods empty (no loader on selftest classpath)", 0, s.getAsJsonArray("mods").size());
        ok("mods_error present", s.has("mods_error"), str(s, "mods_error"));

        // ============================================================
        // 2. TerminalScreen snapshot
        // ============================================================
        mc.screen = new com.reclizer.csgobox.v1_21_1.gui.TerminalScreen();
        JsonObject ts = StateCollector.collect(mc);
        eq("terminal.screen_type", "TerminalScreen", str(ts, "screen_type"));
        JsonObject tsnap = ts.getAsJsonObject("screen_snapshot");
        eq("terminal.stateReceived", true, tsnap.get("stateReceived").getAsBoolean());
        eq("terminal.terminalUid", "uid-abcdef", str(tsnap, "terminalUid"));
        eq("terminal.requestId", 777L, tsnap.get("requestId").getAsLong());
        eq("terminal.nowMs", 1000L, tsnap.get("nowMs").getAsLong());
        eq("terminal.offerEntryCount", 2, tsnap.get("offerEntryCount").getAsInt());
        eqNum("terminal.pendingBuyWear", 0.25, tsnap.get("pendingBuyWear").getAsDouble());
        eq("terminal.status", "PENDING", str(tsnap, "status"));
        eq("terminal.round", 2, tsnap.get("round").getAsInt());
        eq("terminal.cap", -1, tsnap.get("cap").getAsInt());
        JsonObject tp = tsnap.getAsJsonObject("pending");
        eq("terminal.pending.round", 2, tp.get("round").getAsInt());
        eq("terminal.pending.skinIdx", 1, tp.get("skinIdx").getAsInt());
        eqNum("terminal.pending.wearVal", 0.25, tp.get("wearVal").getAsDouble());
        eq("terminal.pending.finalRound", false, tp.get("finalRound").getAsBoolean());
        JsonObject tmodel = tsnap.getAsJsonObject("model");
        eq("terminal.model.status", "PENDING", str(tmodel, "status"));
        eq("terminal.model.round", 2, tmodel.get("round").getAsInt());
        eq("terminal.model.countdownDeadlineMs", 123456L, tmodel.get("countdownDeadlineMs").getAsLong());
        eq("terminal.model.generation", 1L, tmodel.get("generation").getAsLong());
        eq("terminal.model.historySize", 0, tmodel.get("historySize").getAsInt());
        JsonObject tab = tsnap.getAsJsonObject("actionBar");
        eq("terminal.actionBar.acceptX", 10, tab.get("acceptX").getAsInt());
        eq("terminal.actionBar.acceptY", 20, tab.get("acceptY").getAsInt());
        eq("terminal.actionBar.acceptW", 30, tab.get("acceptW").getAsInt());
        eq("terminal.actionBar.acceptH", 40, tab.get("acceptH").getAsInt());
        eq("terminal.actionBar.rejectX", 50, tab.get("rejectX").getAsInt());
        eq("terminal.actionBar.capX", 90, tab.get("capX").getAsInt());
        eq("terminal.actionBar.pressPill", "NONE", str(tab, "pressPill"));
        eq("terminal.actionBar.capOpen", false, tab.get("capOpen").getAsBoolean());
        eq("terminal.actionBar.pressStartMs", 111L, tab.get("pressStartMs").getAsLong());
        JsonObject tcd = tsnap.getAsJsonObject("confirmDialog");
        eq("terminal.confirmDialog.open", true, tcd.get("open").getAsBoolean());
        eq("terminal.confirmDialog.waiting", false, tcd.get("waiting").getAsBoolean());
        eq("terminal.confirmDialog.state", "OPEN", str(tcd, "state"));
        eq("terminal.confirmDialog.confirmX", 1, tcd.get("confirmX").getAsInt());
        eq("terminal.confirmDialog.confirmH", 4, tcd.get("confirmH").getAsInt());
        eq("terminal.confirmDialog.cancelX", 5, tcd.get("cancelX").getAsInt());
        eq("terminal.confirmDialog.price", 220, tcd.get("price").getAsInt());
        eq("terminal.confirmDialog.basePrice", 200, tcd.get("basePrice").getAsInt());
        eqNum("terminal.confirmDialog.wearVal", 0.25, tcd.get("wearVal").getAsDouble());
        eq("terminal.terminalStack.boxId", "csgobox:lc_terminal", str(tsnap.getAsJsonObject("terminalStack"), "boxId"));

        // ============================================================
        // 3. old-style inventory (public items/selected/armor/offhand fields)
        // ============================================================
        FakePlayer oldPlayer = new FakePlayer();
        oldPlayer.connection = conn;
        oldPlayer.inventory = new FakeInventoryOld();
        mc.player = oldPlayer;
        mc.screen = null;
        JsonObject os = StateCollector.collect(mc);
        eq("old.screen_open", false, os.get("screen_open").getAsBoolean());
        ok("old.screen_snapshot null", os.get("screen_snapshot").isJsonNull());
        eq("old.armor.size", 4, os.getAsJsonArray("armor").size());
        eq("old.armor[3].id", "minecraft:diamond_helmet", str(os.getAsJsonArray("armor").get(3).getAsJsonObject(), "id"));
        eq("old.armor[3].armorSlot", 3, os.getAsJsonArray("armor").get(3).getAsJsonObject().get("armorSlot").getAsInt());
        eq("old.offhandItems.size", 1, os.getAsJsonArray("offhandItems").size());
        eq("old.offhandItems[0].id", "minecraft:shield", str(os.getAsJsonArray("offhandItems").get(0).getAsJsonObject(), "id"));
        eq("old.selectedSlot", 2, os.getAsJsonObject("player").get("selectedSlot").getAsInt());
        eq("old.hotbar[2].count", 5, os.getAsJsonArray("hotbar").get(2).getAsJsonObject().get("count").getAsInt());
        eq("old.inventory[9].id", "minecraft:diamond", str(os.getAsJsonArray("inventory").get(9).getAsJsonObject(), "id"));
        eq("old.inventorySummary.totalItems", 14L, os.getAsJsonObject("inventorySummary").get("totalItems").getAsLong());
        eq("old.inventorySummary.occupiedSlots", 4, os.getAsJsonObject("inventorySummary").get("occupiedSlots").getAsInt());
        eq("old.inventorySummary.counts.csgo_box", 5, os.getAsJsonObject("inventorySummary").getAsJsonObject("counts").get("csgobox:csgo_box").getAsInt());
        ok("old.inventorySummary.items has armor area",
                os.getAsJsonObject("inventorySummary").getAsJsonArray("items").toString().contains("\"area\":\"armor\""),
                os.getAsJsonObject("inventorySummary").getAsJsonArray("items").toString());

        // legacy NBT-backed stack summary (no getComponents -> getTag -> csgobox:box_id)
        JsonObject legacy = ItemSummary.of(new FakeLegacyItemStack("csgobox:lc_upgrade_src"));
        eq("legacy.boxId", "csgobox:lc_upgrade_src", str(legacy, "boxId"));
        eq("legacy.components.box_id", "csgobox:lc_upgrade_src",
                str(legacy.getAsJsonObject("components"), "csgobox:box_id"));
        ok("legacy.customData present", legacy.has("customData"), str(legacy, "customData"));

        // restore modern player
        mc.player = player;

        // ============================================================
        // 4. real HTTP server on an ephemeral port + fake mc singleton
        // ============================================================
        System.setProperty("csbox.livebridge.port", "0");
        BridgeCore.start("v1_21_1", "selftest");
        int port = BridgeCore.port();
        ok("bridge.bound ephemeral port", port > 0, "port=" + port);
        String base = "http://127.0.0.1:" + port;
        HttpClient hc = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();

        JsonObject health = getJson(hc, base + "/health");
        eq("http.health.ok", true, health.get("ok").getAsBoolean());
        eq("http.health.mod", "csbox_livebridge", str(health, "mod"));
        eq("http.health.version", "0.1.0", str(health, "version"));
        eq("http.health.module", "v1_21_1", str(health, "module"));
        eq("http.health.port", port, health.get("port").getAsInt());
        eq("http.health.mc_available", true, health.get("mc_available").getAsBoolean());
        eq("http.health.mc_running", true, health.get("mc_running").getAsBoolean());
        eq("http.health.screen_open", false, health.get("screen_open").getAsBoolean());

        JsonObject hs = getJson(hc, base + "/state");
        eq("http.state.ok", true, hs.get("ok").getAsBoolean());
        eq("http.state.inWorld", true, hs.get("inWorld").getAsBoolean());
        eq("http.state.dimension", "minecraft:overworld", str(hs, "dimension"));
        eq("http.state.player.name", "LiveTest", str(hs.getAsJsonObject("player"), "name"));
        eq("http.state.cs gobox.boxCount", 3, hs.getAsJsonObject("csgobox").get("boxCount").getAsInt());

        // ---- open_bulk: fake CsboxBulkOverviewScreen no-arg constructor ----
        JsonObject ob = post(hc, base, req("open_bulk"));
        ok("open_bulk.ok", ob.get("ok").getAsBoolean(), ob.toString());
        JsonObject obr = resultOf(ob);
        eq("open_bulk.opened", true, obr.get("opened").getAsBoolean());
        ok("open_bulk.screen_after full", str(obr, "screen_after").endsWith("CsboxBulkOverviewScreen"), str(obr, "screen_after"));
        eq("open_bulk.screen_after_simple", "CsboxBulkOverviewScreen", str(obr, "screen_after_simple"));
        eq("open_bulk.envelope screen_after", str(obr, "screen_after"), str(ob, "screen_after"));
        JsonObject bs = getJson(hc, base + "/state");
        eq("bulk.screen_type", "CsboxBulkOverviewScreen", str(bs, "screen_type"));
        JsonObject bsnap = bs.getAsJsonObject("screen_snapshot");
        eq("bulk.boxCount", 3, bsnap.get("boxCount").getAsInt());
        eq("bulk.keyCount", 3, bsnap.get("keyCount").getAsInt());
        eq("bulk.openableCount", 3, bsnap.get("openableCount").getAsInt());
        eq("bulk.templateBox.boxId", "csgobox:lc_bulk", str(bsnap.getAsJsonObject("templateBox"), "boxId"));

        // ---- open_screen by simple class name ----
        JsonObject osq = req("open_screen");
        osq.addProperty("className", "CsboxScreen");
        JsonObject osr = post(hc, base, osq);
        ok("open_screen.ok", osr.get("ok").getAsBoolean(), osr.toString());
        eq("open_screen.requested_class", "com.reclizer.csgobox.v1_21_1.gui.CsboxScreen", str(resultOf(osr), "requested_class"));
        eq("open_screen.screen_after_simple", "CsboxScreen", str(resultOf(osr), "screen_after_simple"));
        JsonObject oss = getJson(hc, base + "/state");
        eq("open_screen.state.screen_type", "CsboxScreen", str(oss, "screen_type"));
        eq("open_screen.state.snapshot.itemCount", 2, oss.getAsJsonObject("screen_snapshot").get("itemCount").getAsInt());

        // ---- 26.x-style event screen: click / key / scroll / mouse down-up-move / close ----
        NewScreen ns = new NewScreen();
        mc.screen = ns;
        JsonObject cq = req("click");
        cq.addProperty("x", 100.5);
        cq.addProperty("y", 200.25);
        cq.addProperty("button", 0);
        JsonObject cr = post(hc, base, cq);
        ok("new.click.ok", cr.get("ok").getAsBoolean(), cr.toString());
        JsonObject crr = resultOf(cr);
        eq("new.click.clicked", true, crr.get("clicked").getAsBoolean());
        eq("new.click.released", true, crr.get("released").getAsBoolean());
        eqNum("new.click.x", 100.5, ns.clickedX);
        eqNum("new.click.y", 200.25, ns.clickedY);
        eq("new.click.button", 0, ns.clickedButton);
        eq("new.click.modifiers", 0, ns.clickedModifiers);
        eq("new.click.doubleClick", false, ns.doubleClick);
        eqNum("new.click.movedX", 100.5, ns.movedX);
        eqNum("new.click.releasedX", 100.5, ns.releasedX);
        eq("new.click.screen_after_simple", "NewScreen", str(crr, "screen_after_simple"));

        JsonObject kq = req("key");
        kq.addProperty("keyCode", 256);
        kq.addProperty("scanCode", 1);
        kq.addProperty("modifiers", 2);
        JsonObject kr = post(hc, base, kq);
        ok("new.key.ok", kr.get("ok").getAsBoolean(), kr.toString());
        eq("new.key.pressed", true, resultOf(kr).get("pressed").getAsBoolean());
        eq("new.key.released", true, resultOf(kr).get("released").getAsBoolean());
        ok("new.key.keyPressedCalled", ns.keyPressedCalled, null);
        ok("new.key.keyReleasedCalled", ns.keyReleasedCalled, null);
        eq("new.key.keyCode", 256, ns.keyCode);
        eq("new.key.scanCode", 1, ns.scanCode);
        eq("new.key.modifiers", 2, ns.modifiers);

        JsonObject scq = req("scroll");
        scq.addProperty("x", 10.5);
        scq.addProperty("y", 20.5);
        scq.addProperty("deltaX", 0.0);
        scq.addProperty("deltaY", -1.5);
        JsonObject scr = post(hc, base, scq);
        ok("new.scroll.ok", scr.get("ok").getAsBoolean(), scr.toString());
        eq("new.scroll.handled", true, resultOf(scr).get("handled").getAsBoolean());
        eq("new.scroll.calls", 1, ns.scrollCalls);
        eqNum("new.scroll.dx", 0.0, ns.scrollDX);
        eqNum("new.scroll.dy", -1.5, ns.scrollDY);

        JsonObject mdq = req("mouse_down");
        mdq.addProperty("x", 300.0);
        mdq.addProperty("y", 310.0);
        mdq.addProperty("button", 1);
        JsonObject mdr = post(hc, base, mdq);
        ok("new.mouse_down.ok", mdr.get("ok").getAsBoolean(), mdr.toString());
        eq("new.mouse_down.clicked", true, resultOf(mdr).get("clicked").getAsBoolean());
        eq("new.mouse_down.button", 1, ns.clickedButton);
        eqNum("new.mouse_down.x", 300.0, ns.clickedX);

        JsonObject muq = req("mouse_up");
        muq.addProperty("x", 300.0);
        muq.addProperty("y", 310.0);
        muq.addProperty("button", 1);
        JsonObject mur = post(hc, base, muq);
        ok("new.mouse_up.ok", mur.get("ok").getAsBoolean(), mur.toString());
        eq("new.mouse_up.released", true, resultOf(mur).get("released").getAsBoolean());
        eq("new.mouse_up.button", 1, ns.releasedButton);

        JsonObject mmq = req("mouse_move");
        mmq.addProperty("x", 400.0);
        mmq.addProperty("y", 410.0);
        JsonObject mmr = post(hc, base, mmq);
        ok("new.mouse_move.ok", mmr.get("ok").getAsBoolean(), mmr.toString());
        eqNum("new.mouse_move.x", 400.0, ns.movedX);
        eqNum("new.mouse_move.y", 410.0, ns.movedY);

        JsonObject clr = post(hc, base, req("close"));
        ok("new.close.ok", clr.get("ok").getAsBoolean(), clr.toString());
        eq("new.close.closed", true, resultOf(clr).get("closed").getAsBoolean());
        ok("new.close.screen null", resultOf(clr).get("screen_after").isJsonNull(), String.valueOf(resultOf(clr).get("screen_after")));

        // ---- old-style int/double screen: click / key / 3-arg scroll / close ----
        OldScreen ods = new OldScreen();
        mc.screen = ods;
        JsonObject ocq = req("click");
        ocq.addProperty("x", 11.0);
        ocq.addProperty("y", 22.0);
        ocq.addProperty("button", 2);
        JsonObject ocr = post(hc, base, ocq);
        ok("old.click.ok", ocr.get("ok").getAsBoolean(), ocr.toString());
        eq("old.click.clicked", true, resultOf(ocr).get("clicked").getAsBoolean());
        eqNum("old.click.x", 11.0, ods.clickedX);
        eq("old.click.button", 2, ods.clickedButton);
        JsonObject oscq = req("scroll");
        oscq.addProperty("x", 1.0);
        oscq.addProperty("y", 2.0);
        oscq.addProperty("deltaY", -2.0);
        JsonObject oscr = post(hc, base, oscq);
        ok("old.scroll.ok", oscr.get("ok").getAsBoolean(), oscr.toString());
        eq("old.scroll.handled", true, resultOf(oscr).get("handled").getAsBoolean());
        eq("old.scroll.calls", 1, ods.scrollCalls);
        eqNum("old.scroll.dy", -2.0, ods.scrollDY);
        JsonObject okq = req("key");
        okq.addProperty("keyCode", 65);
        okq.addProperty("scanCode", 30);
        okq.addProperty("modifiers", 1);
        JsonObject okr = post(hc, base, okq);
        ok("old.key.ok", okr.get("ok").getAsBoolean(), okr.toString());
        eq("old.key.keyCode", 65, ods.keyCode);
        eq("old.key.scanCode", 30, ods.scanCode);
        eq("old.key.modifiers", 1, ods.modifiers);
        JsonObject oclr = post(hc, base, req("close"));
        ok("old.close.ok", oclr.get("ok").getAsBoolean(), oclr.toString());
        eq("old.close.screen null", true, resultOf(oclr).get("screen_after").isJsonNull());

        // ---- command / chat modern (sendCommand / sendChat) ----
        JsonObject cmdq = req("command");
        cmdq.addProperty("command", "/csbox info");
        JsonObject cmdr = post(hc, base, cmdq);
        ok("cmd.ok", cmdr.get("ok").getAsBoolean(), cmdr.toString());
        eq("cmd.sent", true, resultOf(cmdr).get("sent").getAsBoolean());
        eq("cmd.via", "sendCommand", str(resultOf(cmdr), "via"));
        ok("cmd.recorded", conn.commands.contains("csbox info"), conn.commands.toString());

        JsonObject chatq = req("chat");
        chatq.addProperty("text", "hello world");
        JsonObject chatr = post(hc, base, chatq);
        ok("chat.ok", chatr.get("ok").getAsBoolean(), chatr.toString());
        eq("chat.sent", true, resultOf(chatr).get("sent").getAsBoolean());
        eq("chat.via", "sendChat", str(resultOf(chatr), "via"));
        ok("chat.recorded", conn.chats.contains("hello world"), conn.chats.toString());

        // ---- legacy 1.18.2 connection: sendCommand/sendChat absent -> ServerboundChatPacket(String) ----
        FakeConnectionOld oldConn = new FakeConnectionOld();
        player.connection = oldConn;
        JsonObject lcq = req("command");
        lcq.addProperty("command", "csbox upgrade");
        JsonObject lcr = post(hc, base, lcq);
        ok("legacy.cmd.ok", lcr.get("ok").getAsBoolean(), lcr.toString());
        eq("legacy.cmd.sent", true, resultOf(lcr).get("sent").getAsBoolean());
        eq("legacy.cmd.via", "ServerboundChatPacket", str(resultOf(lcr), "via"));
        ok("legacy.cmd.packet", !oldConn.sent.isEmpty() && oldConn.sent.get(0) instanceof ServerboundChatPacket
                && "/csbox upgrade".equals(((ServerboundChatPacket) oldConn.sent.get(0)).message), oldConn.sent.toString());
        JsonObject lchq = req("chat");
        lchq.addProperty("text", "legacy hi");
        JsonObject lchr = post(hc, base, lchq);
        ok("legacy.chat.ok", lchr.get("ok").getAsBoolean(), lchr.toString());
        ok("legacy.chat.packet", oldConn.sent.size() >= 2 && oldConn.sent.get(1) instanceof ServerboundChatPacket
                && "legacy hi".equals(((ServerboundChatPacket) oldConn.sent.get(1)).message), oldConn.sent.toString());
        player.connection = conn;

        // ---- select_slot (26.x: getSelectedSlot/setSelectedSlot fallback) ----
        JsonObject ssq = req("select_slot");
        ssq.addProperty("slot", 4);
        JsonObject ssr = post(hc, base, ssq);
        ok("select_slot.ok", ssr.get("ok").getAsBoolean(), ssr.toString());
        eq("select_slot.selectedSlot", 4, resultOf(ssr).get("selectedSlot").getAsInt());
        eq("select_slot.selectedSlotAfter", 4, resultOf(ssr).get("selectedSlotAfter").getAsInt());
        eq("select_slot.inventory selected", 4, inv26.getSelectedSlot());
        Object lastSent = conn.sent.isEmpty() ? null : conn.sent.get(conn.sent.size() - 1);
        ok("select_slot.packet sent", lastSent instanceof ServerboundSetCarriedItemPacket
                && ((ServerboundSetCarriedItemPacket) lastSent).slot == 4, String.valueOf(lastSent));
        JsonObject ssState = getJson(hc, base + "/state");
        eq("select_slot.state.selectedSlot", 4, ssState.getAsJsonObject("player").get("selectedSlot").getAsInt());

        // ---- use_item (modern 2-arg gameMode.useItem) ----
        JsonObject uir = post(hc, base, req("use_item"));
        ok("use_item.ok", uir.get("ok").getAsBoolean(), uir.toString());
        eq("use_item.interaction", "SUCCESS", str(resultOf(uir), "interaction"));
        eq("use_item.consumesAction", true, resultOf(uir).get("consumesAction").getAsBoolean());
        eq("use_item.shouldSwing", true, resultOf(uir).get("shouldSwing").getAsBoolean());
        eq("use_item.calls", 1, gameMode.useItemCalls);
        ok("use_item.hand MAIN_HAND", gameMode.lastUseItemHand == InteractionHand.MAIN_HAND, String.valueOf(gameMode.lastUseItemHand));

        // ---- use_block (modern 3-arg gameMode.useItemOn; BlockPos/Vec3/Direction/BlockHitResult reflection) ----
        JsonObject ubq = req("use_block");
        ubq.addProperty("x", 10);
        ubq.addProperty("y", 64);
        ubq.addProperty("z", -3);
        ubq.addProperty("face", "up");
        JsonObject ubr = post(hc, base, ubq);
        ok("use_block.ok", ubr.get("ok").getAsBoolean(), ubr.toString());
        JsonObject ubrr = resultOf(ubr);
        eq("use_block.interaction", "SUCCESS", str(ubrr, "interaction"));
        eq("use_block.face", "UP", str(ubrr, "face"));
        eq("use_block.x", 10, ubrr.get("x").getAsInt());
        ok("use_block.hit is BlockHitResult", gameMode.lastHit instanceof BlockHitResult, String.valueOf(gameMode.lastHit));
        BlockHitResult hit = (BlockHitResult) gameMode.lastHit;
        ok("use_block.direction UP", hit.direction == Direction.UP, String.valueOf(hit.direction));
        ok("use_block.blockPos", hit.blockPos.x == 10 && hit.blockPos.y == 64 && hit.blockPos.z == -3, null);
        eqNum("use_block.hit.x", 10.5, hit.location.x);
        eqNum("use_block.hit.y", 65.0, hit.location.y);
        eqNum("use_block.hit.z", -2.5, hit.location.z);
        eq("use_block.inside false", false, hit.inside);
        ok("use_block.hand MAIN_HAND", gameMode.lastUseItemOnHand == InteractionHand.MAIN_HAND, null);

        // ---- numeric face + ERROR handling ----
        JsonObject nfq = req("use_block");
        nfq.addProperty("x", 1);
        nfq.addProperty("y", 2);
        nfq.addProperty("z", 3);
        nfq.addProperty("face", 4);
        JsonObject nfr = post(hc, base, nfq);
        ok("use_block numeric face ok", nfr.get("ok").getAsBoolean(), nfr.toString());
        eq("use_block numeric face name", "WEST", str(resultOf(nfr), "face"));
        JsonObject badq = req("use_block");
        badq.addProperty("x", 1);
        badq.addProperty("y", 2);
        badq.addProperty("z", 3);
        badq.addProperty("face", "sideways");
        JsonObject badr = post(hc, base, badq);
        eq("bad face -> ok:false", false, badr.get("ok").getAsBoolean());
        ok("bad face error mentions unknown face", str(badr, "error").contains("unknown face"), str(badr, "error"));
        JsonObject unk = post(hc, base, req("no_such_action"));
        eq("unknown action -> ok:false", false, unk.get("ok").getAsBoolean());
        ok("unknown action error present", str(unk, "error").contains("unknown action"), str(unk, "error"));
        ok("lastError recorded for failed action", str(getJson(hc, base + "/health"), "lastError").contains("unknown action"), null);

        // ---- old (1.18.2) game mode arities: 3-arg useItem, 4-arg useItemOn (direct, no HTTP) ----
        Minecraft mcOld = new Minecraft(gameDir.toFile());
        FakePlayer op = new FakePlayer();
        op.connection = new FakeConnection();
        op.inventory = new FakeInventoryOld();
        FakeGameModeOld ogm = new FakeGameModeOld();
        mcOld.player = op;
        mcOld.level = new FakeLevel();
        mcOld.gameMode = ogm;
        JsonObject oi = ActionExecutor.execute(mcOld, req("use_item"));
        ok("old.use_item.ok", oi.get("ok").getAsBoolean(), oi.toString());
        eq("old.use_item.calls", 1, ogm.useItemCalls);
        eq("old.use_item.interaction", "SUCCESS", str(resultOf(oi), "interaction"));
        JsonObject ou = ActionExecutor.execute(mcOld, ubq);
        ok("old.use_block.ok", ou.get("ok").getAsBoolean(), ou.toString());
        ok("old.use_block.hit", ogm.lastHit instanceof BlockHitResult, String.valueOf(ogm.lastHit));
        eq("old.use_block.direction", Direction.UP, ((BlockHitResult) ogm.lastHit).direction);

        // ---- 26.2 screen access paths: mc.gui.screen() + mc.setScreenAndShow(Screen) ----
        selftest.FakeMc26 fake26 = new selftest.FakeMc26();
        NewScreen s26 = new NewScreen();
        fake26.gui.setScreen(s26);
        ok("26.2 currentScreen via mc.gui.screen()", BridgeCore.currentScreen(fake26) == s26,
                String.valueOf(BridgeCore.currentScreen(fake26)));
        eq("26.2 screenAfterSimple via gui.screen()", "NewScreen", BridgeCore.screenAfterSimple(fake26));
        OldScreen s26b = new OldScreen();
        BridgeCore.setScreen(fake26, s26b);
        ok("26.2 setScreen uses setScreenAndShow", fake26.shownViaSetScreenAndShow == s26b, null);
        ok("26.2 currentScreen after setScreenAndShow", BridgeCore.currentScreen(fake26) == s26b, null);
        // and the 26.1.2/1.21.1 path: real field + setScreen
        OldScreen sField = new OldScreen();
        mc.screen = null;
        BridgeCore.setScreen(mc, sField);
        ok("field+setScreen path", mc.screen == sField, String.valueOf(mc.screen));
        mc.screen = null;

        // ============================================================
        // 5. stop (last: shuts the HTTP server down 300ms later)
        // ============================================================
        JsonObject stopr = post(hc, base, req("stop"));
        ok("stop.ok", stopr.get("ok").getAsBoolean(), stopr.toString());
        eq("stop.stopping", true, resultOf(stopr).get("stopping").getAsBoolean());
        eq("stop.wasRunning", true, resultOf(stopr).get("wasRunning").getAsBoolean());

        // ---- write report ----
        JsonObject out = new JsonObject();
        out.addProperty("ok", FAILURES.isEmpty());
        out.addProperty("passed", passed);
        out.addProperty("failed", FAILURES.size());
        out.addProperty("scenario", "fake net.minecraft.* + fake csgobox screens/registries + real BridgeCore HTTP server");
        JsonArray ta = new JsonArray();
        for (JsonObject t : TESTS) {
            ta.add(t);
        }
        out.add("tests", ta);
        JsonArray fa = new JsonArray();
        for (String f : FAILURES) {
            fa.add(f);
        }
        out.add("failures", fa);
        Files.createDirectories(work);
        Files.writeString(work.resolve("selftest.json"),
                new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(out) + "\n");
        System.out.println("[selftest] passed=" + passed + " failed=" + FAILURES.size());
        for (String f : FAILURES) {
            System.out.println("  FAIL: " + f);
        }
        System.exit(FAILURES.isEmpty() ? 0 : 1);
    }
}