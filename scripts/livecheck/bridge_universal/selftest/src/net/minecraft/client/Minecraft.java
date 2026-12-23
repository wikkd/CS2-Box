package net.minecraft.client;

import selftest.FakeWindow;

import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Fake Minecraft singleton used by the reflection selftest (no real game). */
public class Minecraft {
    public static Minecraft instance;

    public Object screen;
    public Object player;
    public Object level;
    public Object gameMode;
    public final File gameDirectory;
    private boolean running = true;

    public Minecraft(File gameDirectory) {
        this.gameDirectory = gameDirectory;
    }

    public static Minecraft getInstance() {
        return instance;
    }

    public Object getWindow() {
        return FakeWindow.INSTANCE;
    }

    public boolean isRunning() {
        return running;
    }

    public int getFps() {
        return 60;
    }

    public void stop() {
        running = false;
    }

    public void setScreen(Object screen) {
        this.screen = screen;
    }

    /** Mirrors BlockableEventLoop#submit(Supplier): runs the task inline and returns a completed future. */
    public <V> CompletableFuture<V> submit(Supplier<V> supplier) {
        try {
            return CompletableFuture.completedFuture(supplier.get());
        } catch (Throwable t) {
            CompletableFuture<V> cf = new CompletableFuture<>();
            cf.completeExceptionally(t);
            return cf;
        }
    }
}
