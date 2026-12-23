package com.csbox.livebridge.universal.core;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CS2 Box LiveBridge (universal) — client-side-only test observation/control mod.
 *
 * <p>Starts a localhost HTTP API (default 127.0.0.1:41521, override with
 * {@code -Dcsbox.livebridge.port=NNNN} or env {@code CSBOX_LIVEBRIDGE_PORT})
 * used by the livecheck harness to observe and control the real client. It has
 * no gameplay effect and never starts its HTTP server on a dedicated server:
 * the loader bootstraps check {@link #isClientSide()} and the core itself only
 * touches Minecraft through reflection, so it loads cleanly on both sides.</p>
 */
public final class BridgeCore {

    public static final String MODID = "csbox_livebridge";
    public static final String VERSION = "0.1.0";
    public static final int DEFAULT_PORT = 41521;

    /** csgobox's per-platform package segment (com.reclizer.csgobox.&lt;module&gt;.*). */
    static final String[] MODULE_IDS = {
            "v1_21_1",
            "v26_1_2",
            "v26_2",
            "forge_26_1_2",
            "forge_26_2",
            "forge_1_20_1",
            "forge_1_18_2",
            "fabric_1_21_1",
            "fabric_26_1_2"
    };

    private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

    private static volatile HttpServer server;
    private static volatile ExecutorService executor;
    private static volatile int boundPort = -1;
    private static volatile String startError;
    private static volatile String lastError;
    private static volatile JsonObject lastAction;
    private static volatile boolean started;
    private static volatile String moduleId;
    private static volatile String loaderId;

    private BridgeCore() {
    }

    // ------------------------------------------------------------------
    // lifecycle
    // ------------------------------------------------------------------

    /**
     * Entry point called by every loader bootstrap once it has decided the
     * current process is a physical client. Idempotent; never throws.
     *
     * @param module csgobox package segment of this platform (e.g. "v1_21_1")
     * @param loader human-readable loader id ("neoforge" / "forge" / "fabric")
     */
    public static void start(String module, String loader) {
        synchronized (BridgeCore.class) {
            if (started) {
                return;
            }
            started = true;
            moduleId = module;
            loaderId = loader;
        }
        try {
            startServer();
        } catch (Throwable t) {
            startError = Reflect.brief(t);
            System.err.println("[csbox_livebridge] failed to start: " + startError);
        }
    }

    /**
     * Reflection-only dist probe so the bootstraps need no compile-time loader
     * imports (NeoForge 26.x replaced FMLEnvironment.dist with getDist()).
     */
    public static boolean isClientSide() {
        try {
            Class<?> env = Reflect.loadClass("net.neoforged.fml.loading.FMLEnvironment");
            if (env == null) {
                env = Reflect.loadClass("net.minecraftforge.fml.loading.FMLEnvironment");
            }
            if (env != null) {
                Object dist = Reflect.staticCall(env, "getDist");
                if (dist == null || dist == Reflect.MISSING) {
                    dist = Reflect.staticField(env, "dist");
                }
                if (dist != null && dist != Reflect.MISSING) {
                    return "CLIENT".equals(String.valueOf(dist));
                }
            }
            Class<?> fl = Reflect.loadClass("net.fabricmc.loader.api.FabricLoader");
            if (fl != null) {
                Object inst = Reflect.staticCall(fl, "getInstance");
                if (inst != null && inst != Reflect.MISSING) {
                    Object envType = Reflect.call(inst, "getEnvironmentType");
                    if (envType != null && envType != Reflect.MISSING) {
                        return "CLIENT".equals(String.valueOf(envType));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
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
        if (server != null) {
            return;
        }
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
                System.out.println("[csbox_livebridge] universal LiveBridge (" + moduleId + "/" + loaderId
                        + ") HTTP API listening on http://127.0.0.1:" + boundPort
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

    public static String module() {
        String m = moduleId;
        if (m != null) {
            return m;
        }
        for (String cand : MODULE_IDS) {
            if (Reflect.loadClass("com.reclizer.csgobox." + cand + ".item.ItemCsgoBox") != null) {
                moduleId = cand;
                return cand;
            }
        }
        return null;
    }

    static String loader() {
        return loaderId;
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

    // ------------------------------------------------------------------
    // Minecraft handle helpers (all reflective)
    // ------------------------------------------------------------------

    /** The singleton Minecraft client instance, or null when not available. */
    static Object mcInstance() {
        Class<?> c = Reflect.loadClass("net.minecraft.client.Minecraft");
        if (c == null) {
            return null;
        }
        Object inst = Reflect.staticCall(c, "getInstance");
        return (inst == null || inst == Reflect.MISSING) ? null : inst;
    }

    /**
     * Current screen. Up to 26.1.2 this is the public {@code mc.screen} field;
     * 26.2 removed it and exposes {@code mc.gui.screen()}.
     */
    static Object currentScreen(Object mc) {
        if (mc == null) {
            return null;
        }
        Object s = Reflect.field(mc, "screen");
        if (s != Reflect.MISSING) {
            return s; // null == no screen open
        }
        Object gui = Reflect.field(mc, "gui");
        if (gui != null && gui != Reflect.MISSING) {
            Object s2 = Reflect.call(gui, "screen");
            if (s2 != Reflect.MISSING) {
                return s2;
            }
        }
        return null;
    }

    /** Calls mc.setScreen(screen) (up to 26.1.2) or mc.setScreenAndShow(screen) (26.2). */
    static void setScreen(Object mc, Object screen) {
        Method m = Reflect.findMethod(mc.getClass(), "setScreen", 1);
        if (m != null) {
            Reflect.invokeStrict(mc, m, screen);
            return;
        }
        m = Reflect.findMethod(mc.getClass(), "setScreenAndShow", 1);
        if (m != null) {
            Reflect.invokeStrict(mc, m, screen);
            return;
        }
        throw new IllegalStateException("Minecraft has neither setScreen(Screen) nor setScreenAndShow(Screen)");
    }

    static String screenAfter(Object mc) {
        Object s = currentScreen(mc);
        return s == null ? null : s.getClass().getName();
    }

    static String screenAfterSimple(Object mc) {
        Object s = currentScreen(mc);
        return s == null ? null : s.getClass().getSimpleName();
    }

    /**
     * Resolves {@code com.reclizer.csgobox.&lt;module&gt;.&lt;suffix&gt;} using this jar's
     * declared module first, then scanning the known module segments (so a jar
     * placed next to a csgobox build of another module still works).
     */
    static Class<?> csboxClass(String suffix) {
        String m = moduleId;
        if (m != null) {
            Class<?> c = Reflect.loadClass("com.reclizer.csgobox." + m + "." + suffix);
            if (c != null) {
                return c;
            }
        }
        String detected = module();
        if (detected != null) {
            Class<?> c = Reflect.loadClass("com.reclizer.csgobox." + detected + "." + suffix);
            if (c != null) {
                return c;
            }
        }
        for (String cand : MODULE_IDS) {
            Class<?> c = Reflect.loadClass("com.reclizer.csgobox." + cand + "." + suffix);
            if (c != null) {
                return c;
            }
        }
        return null;
    }
}
