package com.csbox.livebridge;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;

import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CS2 Box LiveBridge — client-side-only test observation/control mod.
 *
 * <p>Starts a localhost HTTP API (default 127.0.0.1:41521, override with
 * {@code -Dcsbox.livebridge.port=NNNN} or env {@code CSBOX_LIVEBRIDGE_PORT})
 * used by the livecheck harness to observe/control the real client. It has no
 * gameplay effect, does not touch csgobox code, and never starts its server on
 * a dedicated server.</p>
 */
@Mod(LiveBridge.MODID)
public class LiveBridge {

    public static final String MODID = "csbox_livebridge";
    public static final String VERSION = "0.1.0";
    public static final int DEFAULT_PORT = 41521;

    private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

    private static volatile HttpServer server;
    private static volatile ExecutorService executor;
    private static volatile int boundPort = -1;
    private static volatile String startError;
    private static volatile String lastError;
    private static volatile JsonObject lastAction;
    private static volatile boolean started;

    /** NeoForge mod constructor. Only starts the bridge on a physical client. */
    public LiveBridge(IEventBus modEventBus) {
        try {
            if (FMLEnvironment.dist != Dist.CLIENT) {
                return;
            }
        } catch (Throwable t) {
            // If dist cannot be determined, stay conservative and do nothing.
            System.err.println("[csbox_livebridge] could not determine dist, not starting: " + Reflect.brief(t));
            return;
        }
        startServer();
    }

    private static int resolvePort() {
        String raw = System.getProperty("csbox.livebridge.port");
        if (raw == null || raw.isBlank()) {
            raw = System.getenv("CSBOX_LIVEBRIDGE_PORT");
        }
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PORT;
        }
        try {
            int p = Integer.parseInt(raw.trim());
            if (p >= 0 && p <= 65535) {
                return p;
            }
        } catch (NumberFormatException ignored) {
        }
        System.err.println("[csbox_livebridge] invalid port '" + raw + "', falling back to " + DEFAULT_PORT);
        return DEFAULT_PORT;
    }

    /**
     * Starts the HTTP server. The HttpServer is created on a short-lived daemon
     * thread so its dispatcher thread (which inherits the daemon flag of its
     * creator) never keeps the JVM alive after Minecraft exits — even if the
     * harness never sends /action stop.
     */
    private static synchronized void startServer() {
        if (started || server != null) {
            return;
        }
        started = true;
        final int requested = resolvePort();
        final CountDownLatch latch = new CountDownLatch(1);
        Thread starter = new Thread(() -> {
            try {
                HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", requested), 0);
                ExecutorService ex = Executors.newFixedThreadPool(4, r -> {
                    Thread t = new Thread(r, "csbox-livebridge-http-" + THREAD_SEQ.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                });
                s.createContext("/", new BridgeHttp());
                s.setExecutor(ex);
                s.start();
                server = s;
                executor = ex;
                boundPort = s.getAddress().getPort();
                startError = null;
                System.out.println("[csbox_livebridge] LiveBridge HTTP API listening on http://127.0.0.1:" + boundPort
                        + "  (GET /state, GET /health, POST /action)");
            } catch (Throwable t) {
                startError = Reflect.brief(t);
                System.err.println("[csbox_livebridge] failed to start HTTP server on 127.0.0.1:" + requested + ": " + startError);
            } finally {
                latch.countDown();
            }
        }, "csbox-livebridge-init");
        starter.setDaemon(true);
        starter.start();
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Stops the HTTP server and its worker pool (idempotent). */
    static synchronized void stopServer() {
        HttpServer s = server;
        ExecutorService ex = executor;
        server = null;
        executor = null;
        if (s != null) {
            try {
                s.stop(0);
            } catch (Throwable ignored) {
            }
        }
        if (ex != null) {
            try {
                ex.shutdownNow();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Actual bound port, or the configured port when the server is not up. */
    public static int port() {
        int p = boundPort;
        return p > 0 ? p : resolvePort();
    }

    static String startError() {
        return startError;
    }

    static String lastError() {
        return lastError;
    }

    static void setLastError(String message) {
        lastError = message;
    }

    static JsonObject lastAction() {
        return lastAction;
    }

    /** Records the latest action result and maintains lastError. */
    static void recordAction(JsonObject result) {
        if (result == null) {
            return;
        }
        lastAction = result.deepCopy();
        boolean ok = result.has("ok") && result.get("ok").isJsonPrimitive() && result.get("ok").getAsBoolean();
        if (ok) {
            lastError = null;
        } else if (result.has("error") && result.get("error").isJsonPrimitive()) {
            lastError = result.get("error").getAsString();
        }
    }
}
