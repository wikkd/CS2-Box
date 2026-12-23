package com.csbox.livebridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * HTTP handler for the LiveBridge API:
 *   GET  /state        full client-side state snapshot
 *   GET  /health       cheap liveness probe (does not touch the client thread)
 *   POST /action       executes one action on the client thread
 *
 * Requests are served on daemon HTTP worker threads; everything that touches
 * Minecraft is submitted to the client thread via Minecraft#submit(Supplier)
 * and awaited with a timeout (default 30s, override with ?timeoutMs= or the
 * action body's "timeoutMs").
 */
final class BridgeHttp implements HttpHandler {

    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private static final long DEFAULT_TIMEOUT_MS = 30_000L;

    @Override
    public void handle(HttpExchange ex) throws IOException {
        try {
            String method = ex.getRequestMethod() == null ? "" : ex.getRequestMethod().toUpperCase(Locale.ROOT);
            URI uri = ex.getRequestURI();
            String path = uri.getPath() == null ? "" : uri.getPath();
            if ("OPTIONS".equals(method)) {
                respondEmpty(ex, 204);
                return;
            }
            if ("GET".equals(method) && ("/state".equals(path) || "/".equals(path))) {
                handleState(ex, uri);
                return;
            }
            if ("GET".equals(method) && "/health".equals(path)) {
                handleHealth(ex);
                return;
            }
            if ("POST".equals(method) && "/action".equals(path)) {
                handleAction(ex, uri);
                return;
            }
            JsonObject err = new JsonObject();
            err.addProperty("ok", false);
            err.addProperty("error", "not found: " + method + " " + path + " (use GET /state, GET /health, POST /action)");
            respondJson(ex, 404, err);
        } catch (Throwable t) {
            try {
                JsonObject err = new JsonObject();
                err.addProperty("ok", false);
                err.addProperty("error", "internal: " + Reflect.brief(t));
                respondJson(ex, 500, err);
            } catch (Throwable ignored) {
            }
        } finally {
            try {
                ex.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------------
    // GET /state, GET /health
    // ------------------------------------------------------------------

    private void handleState(HttpExchange ex, URI uri) throws IOException {
        Minecraft mc;
        try {
            mc = Minecraft.getInstance();
        } catch (Throwable t) {
            mc = null;
        }
        if (mc == null) {
            respondJson(ex, 503, error("Minecraft instance not available yet"));
            return;
        }
        long timeout = parseTimeoutQuery(uri.getQuery(), DEFAULT_TIMEOUT_MS);
        try {
            final Minecraft fmc = mc;
            JsonObject state = onClient(mc, () -> StateCollector.collect(fmc), timeout);
            respondJson(ex, 200, state);
        } catch (TimeoutException te) {
            String msg = "state collection timed out after " + timeout + "ms";
            LiveBridge.setLastError(msg);
            respondJson(ex, 504, error(msg));
        } catch (Throwable t) {
            String msg = "state collection failed: " + Reflect.brief(t);
            LiveBridge.setLastError(msg);
            respondJson(ex, 500, error(msg));
        }
    }

    private void handleHealth(HttpExchange ex) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("mod", LiveBridge.MODID);
        o.addProperty("version", LiveBridge.VERSION);
        o.addProperty("port", LiveBridge.port());
        String startErr = LiveBridge.startError();
        if (startErr != null) {
            o.addProperty("start_error", startErr);
        }
        Minecraft mc = null;
        try {
            mc = Minecraft.getInstance();
        } catch (Throwable ignored) {
        }
        boolean running = false;
        boolean hasScreen = false;
        String screenClass = null;
        try {
            if (mc != null) {
                running = mc.isRunning();
                if (mc.screen != null) {
                    hasScreen = true;
                    screenClass = mc.screen.getClass().getName();
                }
            }
        } catch (Throwable ignored) {
        }
        o.addProperty("mc_available", mc != null);
        o.addProperty("mc_running", running);
        o.addProperty("screen_open", hasScreen);
        o.addProperty("screen_class", screenClass);
        o.addProperty("lastError", LiveBridge.lastError());
        respondJson(ex, 200, o);
    }

    // ------------------------------------------------------------------
    // POST /action
    // ------------------------------------------------------------------

    private void handleAction(HttpExchange ex, URI uri) throws IOException {
        String body;
        try {
            body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            respondJson(ex, 400, error("failed to read request body: " + Reflect.brief(t)));
            return;
        }
        JsonObject req;
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (parsed == null || !parsed.isJsonObject()) {
                respondJson(ex, 400, error("request body must be a JSON object"));
                return;
            }
            req = parsed.getAsJsonObject();
        } catch (Throwable t) {
            respondJson(ex, 400, error("invalid JSON body: " + Reflect.brief(t)));
            return;
        }
        Minecraft mc;
        try {
            mc = Minecraft.getInstance();
        } catch (Throwable t) {
            mc = null;
        }
        if (mc == null) {
            respondJson(ex, 503, error("Minecraft instance not available yet"));
            return;
        }
        long timeout = DEFAULT_TIMEOUT_MS;
        try {
            if (req.has("timeoutMs") && req.get("timeoutMs").isJsonPrimitive()) {
                timeout = clamp(req.get("timeoutMs").getAsLong(), 1_000L, 120_000L);
            } else {
                timeout = parseTimeoutQuery(uri.getQuery(), DEFAULT_TIMEOUT_MS);
            }
        } catch (Throwable ignored) {
        }
        String actionName = "";
        try {
            if (req.has("action") && req.get("action").isJsonPrimitive()) {
                actionName = req.get("action").getAsString();
            }
        } catch (Throwable ignored) {
        }
        try {
            final Minecraft fmc = mc;
            JsonObject result = onClient(mc, () -> ActionExecutor.execute(fmc, req), timeout);
            LiveBridge.recordAction(result);
            respondJson(ex, 200, result);
            boolean ok = result.has("ok") && result.get("ok").isJsonPrimitive() && result.get("ok").getAsBoolean();
            if ("stop".equals(actionName) && ok) {
                scheduleHttpShutdown();
            }
        } catch (TimeoutException te) {
            String msg = "action '" + actionName + "' timed out after " + timeout + "ms on the client thread";
            LiveBridge.setLastError(msg);
            JsonObject err = error(msg);
            err.addProperty("action", actionName);
            respondJson(ex, 504, err);
        } catch (Throwable t) {
            String msg = "action '" + actionName + "' failed to execute: " + Reflect.brief(t);
            LiveBridge.setLastError(msg);
            JsonObject err = error(msg);
            err.addProperty("action", actionName);
            respondJson(ex, 500, err);
        }
    }

    /** Gives the HTTP response a moment to flush, then stops the local server. */
    private static void scheduleHttpShutdown() {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(300L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            LiveBridge.stopServer();
        }, "csbox-livebridge-shutdown");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------
    // client-thread dispatch + responses
    // ------------------------------------------------------------------

    private static <T> T onClient(Minecraft mc, Supplier<T> task, long timeoutMs) throws Exception {
        CompletableFuture<T> future = mc.submit(task);
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (ExecutionException ee) {
            Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
            if (cause instanceof Exception e) {
                throw e;
            }
            throw new RuntimeException(cause);
        } catch (TimeoutException te) {
            future.cancel(false);
            throw te;
        }
    }

    private static long parseTimeoutQuery(String query, long def) {
        try {
            if (query == null || query.isEmpty()) {
                return def;
            }
            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0 && "timeoutMs".equals(part.substring(0, eq))) {
                    long v = Long.parseLong(part.substring(eq + 1).trim());
                    return clamp(v, 1_000L, 120_000L);
                }
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static long clamp(long v, long lo, long hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message);
        return o;
    }

    private static void setCommonHeaders(Headers h) {
        h.set("Content-Type", "application/json; charset=utf-8");
        h.set("Cache-Control", "no-store");
        h.set("Access-Control-Allow-Origin", "*");
        h.set("Access-Control-Allow-Headers", "Content-Type");
        h.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
    }

    private static void respondJson(HttpExchange ex, int code, JsonElement body) throws IOException {
        byte[] bytes = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        Headers h = ex.getResponseHeaders();
        setCommonHeaders(h);
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
            os.flush();
        }
    }

    private static void respondEmpty(HttpExchange ex, int code) throws IOException {
        Headers h = ex.getResponseHeaders();
        setCommonHeaders(h);
        ex.sendResponseHeaders(code, -1);
    }
}
