package com.csbox.livebridge.universal.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * HTTP handler for the LiveBridge API (identical contract on every platform):
 *   GET  /state        full client-side state snapshot
 *   GET  /health       cheap liveness probe (does not touch the client thread)
 *   POST /action       executes one action on the client thread
 *
 * Requests are served on daemon HTTP worker threads; everything that touches
 * Minecraft is dispatched to the client thread via Minecraft#submit(Supplier)
 * (falling back to execute(Runnable) + CompletableFuture) and awaited with a
 * timeout (default 30s, override with ?timeoutMs= or the action body's
 * "timeoutMs").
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
        Object mc = BridgeCore.mcInstance();
        if (mc == null) {
            respondJson(ex, 503, error("Minecraft instance not available yet"));
            return;
        }
        long timeout = parseTimeoutQuery(uri.getQuery(), DEFAULT_TIMEOUT_MS);
        try {
            JsonObject state = onClient(mc, () -> StateCollector.collect(mc), timeout);
            respondJson(ex, 200, state);
        } catch (TimeoutException te) {
            String msg = "state collection timed out after " + timeout + "ms";
            BridgeCore.setLastError(msg);
            respondJson(ex, 504, error(msg));
        } catch (Throwable t) {
            String msg = "state collection failed: " + Reflect.brief(t);
            BridgeCore.setLastError(msg);
            respondJson(ex, 500, error(msg));
        }
    }

    private void handleHealth(HttpExchange ex) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("mod", BridgeCore.MODID);
        o.addProperty("version", BridgeCore.VERSION);
        o.addProperty("port", BridgeCore.port());
        o.addProperty("module", BridgeCore.module());
        o.addProperty("loader", BridgeCore.loader());
        String startErr = BridgeCore.startError();
        if (startErr != null) {
            o.addProperty("start_error", startErr);
        }
        Object mc = null;
        try {
            mc = BridgeCore.mcInstance();
        } catch (Throwable ignored) {
        }
        boolean running = false;
        boolean hasScreen = false;
        String screenClass = null;
        try {
            if (mc != null) {
                Object r = Reflect.call(mc, "isRunning");
                running = r instanceof Boolean b && b;
                Object screen = BridgeCore.currentScreen(mc);
                if (screen != null) {
                    hasScreen = true;
                    screenClass = screen.getClass().getName();
                }
            }
        } catch (Throwable ignored) {
        }
        o.addProperty("mc_available", mc != null);
        o.addProperty("mc_running", running);
        o.addProperty("screen_open", hasScreen);
        o.addProperty("screen_class", screenClass);
        o.addProperty("lastError", BridgeCore.lastError());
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
        Object mc = BridgeCore.mcInstance();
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
            JsonObject result = onClient(mc, () -> ActionExecutor.execute(mc, req), timeout);
            BridgeCore.recordAction(result);
            // Also hoist the post-action screen onto the envelope for convenience;
            // the same values remain under result.screen_after / result.screen_after_simple.
            if (result.has("result") && result.get("result").isJsonObject()) {
                JsonObject r = result.getAsJsonObject("result");
                if (r.has("screen_after") && !result.has("screen_after")) {
                    result.add("screen_after", r.get("screen_after"));
                }
                if (r.has("screen_after_simple") && !result.has("screen_after_simple")) {
                    result.add("screen_after_simple", r.get("screen_after_simple"));
                }
            }
            respondJson(ex, 200, result);
            boolean ok = result.has("ok") && result.get("ok").isJsonPrimitive() && result.get("ok").getAsBoolean();
            if ("stop".equals(actionName) && ok) {
                scheduleHttpShutdown();
            }
        } catch (TimeoutException te) {
            String msg = "action '" + actionName + "' timed out after " + timeout + "ms on the client thread";
            BridgeCore.setLastError(msg);
            JsonObject err = error(msg);
            err.addProperty("action", actionName);
            respondJson(ex, 504, err);
        } catch (Throwable t) {
            String msg = "action '" + actionName + "' failed to execute: " + Reflect.brief(t);
            BridgeCore.setLastError(msg);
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
            BridgeCore.stopServer();
        }, "csbox-livebridge-shutdown");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------
    // client-thread dispatch + responses
    // ------------------------------------------------------------------

    /**
     * Runs the task on the Minecraft client thread and waits for its result.
     * Preferred path: Minecraft#submit(Supplier&lt;V&gt;) (inherited from
     * BlockableEventLoop on every supported version). Fallback: execute(Runnable)
     * plus a CompletableFuture, for any odd runtime where submit is absent.
     */
    private static <T> T onClient(Object mc, Callable<T> task, long timeoutMs) throws Exception {
        Class<?> mcClass = mc.getClass();

        Method submitSupplier = Reflect.publicMethod(mcClass, "submit", java.util.function.Supplier.class);
        if (submitSupplier != null) {
            java.util.function.Supplier<T> supplier = () -> {
                try {
                    return task.call();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            };
            Object fut = Reflect.invokeStrict(mc, submitSupplier, supplier);
            if (fut instanceof CompletableFuture<?> cf) {
                return await(cf, timeoutMs);
            }
        }

        Method submitCallable = Reflect.publicMethod(mcClass, "submit", Callable.class);
        if (submitCallable != null) {
            Object fut = Reflect.invokeStrict(mc, submitCallable, task);
            if (fut instanceof CompletableFuture<?> cf) {
                return await(cf, timeoutMs);
            }
        }

        Method execute = Reflect.publicMethod(mcClass, "execute", Runnable.class);
        if (execute != null) {
            CompletableFuture<T> cf = new CompletableFuture<>();
            Runnable runner = () -> {
                try {
                    cf.complete(task.call());
                } catch (Throwable t) {
                    cf.completeExceptionally(t);
                }
            };
            Reflect.invokeStrict(mc, execute, runner);
            return await(cf, timeoutMs);
        }
        throw new IllegalStateException("Minecraft client-thread dispatch unavailable (no submit(Supplier) / execute(Runnable))");
    }

    @SuppressWarnings("unchecked")
    private static <T> T await(CompletableFuture<?> cf, long timeoutMs) throws Exception {
        try {
            return (T) cf.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (ExecutionException ee) {
            Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
            if (cause instanceof Exception e) {
                throw e;
            }
            throw new RuntimeException(cause);
        } catch (TimeoutException te) {
            cf.cancel(false);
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
