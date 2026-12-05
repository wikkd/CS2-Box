package com.reclizer.csgobox.box;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link BoxFileWatcher#runSuppressed}: JSON writes the mod itself makes
 * (configs pulled from a server) must not trigger the reload callback, while
 * the owner's own edits keep doing so.
 *
 * <p>Timing: assertions are relative to the reload count observed before
 * each step, so a platform reporting one save as several events stays
 * harmless. Every "must not reload" wait outlasts the suppression tail.</p>
 */
final class BoxFileWatcherSuppressTest {

    @TempDir
    Path dir;

    /** Reload callback invocations so far. */
    private final List<Integer> reloads = new CopyOnWriteArrayList<>();

    private BoxFileWatcher start() {
        BoxFileWatcher watcher = BoxFileWatcher.start(dir, () -> reloads.add(reloads.size() + 1),
                line -> {
                }, (line, error) -> {
                });
        assumeTrue(watcher != null, "no WatchService on this platform");
        return watcher;
    }

    private void write(String name) throws IOException {
        Files.writeString(dir.resolve(name), "{}", StandardCharsets.UTF_8);
    }

    private static void await(BooleanSupplier condition, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L);
        }
        assertTrue(condition.getAsBoolean(), "condition not met within " + timeoutMillis + " ms");
    }

    /** Sleeps past the debounce plus the suppression tail (1.5 s). */
    private static void awaitTail() throws InterruptedException {
        Thread.sleep(2200L);
    }

    @Test
    @DisplayName("writes inside runSuppressed never reload; the next real edit still does")
    void suppressedWritesDoNotReload() throws Exception {
        BoxFileWatcher watcher = start();
        try {
            // The owner's edit: at least one reload.
            write("edited.json");
            await(() -> !reloads.isEmpty(), 10_000);
            awaitTail();
            int before = reloads.size();

            // The mod's own write behind the watcher's back: a temp file
            // moved into place (as the config pull does it) plus a plain one.
            watcher.runSuppressed(() -> {
                try {
                    write("pulled.json.tmp");
                    Files.move(dir.resolve("pulled.json.tmp"), dir.resolve("pulled.json"));
                    write("pulled2.json");
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            awaitTail();
            assertEquals(before, reloads.size(), "a suppressed write must not reload");

            // Suppression is not stuck: the next edit reloads again.
            write("edited_again.json");
            await(() -> reloads.size() > before, 10_000);
        } finally {
            watcher.stop();
        }
    }

    @Test
    @DisplayName("a task that throws still hands the watcher back undamaged")
    void failingTaskDoesNotStickSuppression() throws Exception {
        BoxFileWatcher watcher = start();
        try {
            assertThrows(IllegalStateException.class, () -> watcher.runSuppressed(() -> {
                throw new IllegalStateException("boom");
            }));
            awaitTail();
            write("edited.json");
            await(() -> !reloads.isEmpty(), 10_000);
        } finally {
            watcher.stop();
        }
    }

    @Test
    @DisplayName("a nested runSuppressed keeps the window closed until the outermost task returns")
    void nestedSuppressionStaysClosed() throws Exception {
        BoxFileWatcher watcher = start();
        try {
            watcher.runSuppressed(() -> {
                watcher.runSuppressed(() -> {
                    Thread.yield();
                });
                // The inner call ended, the outer one is still running: a
                // write here is just as much the mod's own.
                try {
                    write("pulled.json");
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            awaitTail();
            assertEquals(0, reloads.size(), "a write in the outer task must not reload");
        } finally {
            watcher.stop();
        }
    }
}
