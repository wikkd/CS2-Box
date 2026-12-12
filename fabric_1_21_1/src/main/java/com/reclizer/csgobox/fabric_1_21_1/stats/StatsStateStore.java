package com.reclizer.csgobox.fabric_1_21_1.stats;

import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.logic.BoxStatsTracker;
import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * World-save persistence for {@link BoxStatsTracker} (RP-09): the per-player
 * lifetime stats behind {@code /csbox stats} and {@code /csbox top}. File:
 * {@code <world>/csgobox/stats.bin} — magic + version + a plain
 * {@link FriendlyByteBuf} payload. Unlike the terminal store no registry-bound
 * data is involved (no items), so a {@code RegistryFriendlyByteBuf} is not
 * needed.
 *
 * <p>Bound on server start — an absent/corrupt file starts from empty, and
 * the load ALWAYS resets first so a second server in the same JVM (single
 * player re-entering a world) never sees the previous world's stats. Flushes
 * on the 1 Hz tick while {@link BoxStatsTracker#version()} differs from the
 * last-saved version; {@link #unbind()} saves on server stop. The bound
 * server reference also covers platforms whose stop hook passes no server
 * (Fabric's {@code SERVER_STOPPING} lambda). Same {@code .tmp} atomic-move
 * write discipline as {@code TerminalStateStore}; a single corrupt entry is
 * skipped instead of dropping the whole file.</p>
 */
public final class StatsStateStore {

    private static final byte[] MAGIC = {'C', 'S', 'G', 'B', 'S', 'T', 'A', 'T', 'S'};
    private static final int VERSION = 1;

    /** World server bound at start; null while no world runs. */
    private static MinecraftServer bound;
    /** Dirty-flag baseline; the first load establishes it. */
    private static long lastSavedVersion = -1L;

    private StatsStateStore() {
    }

    /** Binds the world server (its save directory locates the stats file) and
     *  loads the persisted stats from disk; never fails the server start. */
    public static void bind(MinecraftServer server) {
        bound = server;
        load(server);
    }

    /** Final save + drop of the bound server — call on server stop. */
    public static void unbind() {
        if (bound != null) {
            save(bound);
            bound = null;
            lastSavedVersion = -1L;
        }
    }

    /** Replaces the in-memory stats from disk; never fails the server start. */
    private static void load(MinecraftServer server) {
        BoxStatsTracker.restoreAll(Map.of());
        lastSavedVersion = BoxStatsTracker.version();
        Path file = path(server);
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            byte[] magic = in.readNBytes(MAGIC.length);
            if (!Arrays.equals(magic, MAGIC) || in.readInt() != VERSION) {
                return;
            }
            byte[] payload = in.readAllBytes();
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(payload));
            Map<String, BoxStatsTracker.PlayerSnapshot> data = new HashMap<>();
            int count = buf.readVarInt();
            if (count < 0 || count > 1_048_576) {
                throw new IOException("implausible entry count " + count);
            }
            for (int i = 0; i < count; i++) {
                try {
                    data.put(buf.readUtf(), readSnapshot(buf));
                } catch (IOException | RuntimeException e) {
                    CsgoBox.LOGGER.warn("[csgo-stats] failed to load stats entry {} (skipped): {}", i, e.getMessage());
                }
            }
            BoxStatsTracker.restoreAll(data);
            lastSavedVersion = BoxStatsTracker.version();
        } catch (IOException | RuntimeException e) {
            CsgoBox.LOGGER.warn("[csgo-stats] failed to load stats: {}", e.getMessage());
        }
    }

    /** Writes the stats to disk; false when the write failed. */
    private static boolean save(MinecraftServer server) {
        try {
            Path file = path(server);
            Files.createDirectories(file.getParent());
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            Map<String, BoxStatsTracker.PlayerSnapshot> all = BoxStatsTracker.snapshotAll();
            buf.writeVarInt(all.size());
            for (Map.Entry<String, BoxStatsTracker.PlayerSnapshot> e : all.entrySet()) {
                BoxStatsTracker.PlayerSnapshot s = e.getValue();
                buf.writeUtf(e.getKey());
                buf.writeUtf(s.playerName() == null ? "" : s.playerName());
                buf.writeLong(s.totalOpens());
                int[] grades = s.gradeCounts();
                for (int level = 1; level <= BoxGrades.MAX_GRADES; level++) {
                    buf.writeVarInt(grades != null && level < grades.length ? grades[level] : 0);
                }
                buf.writeDouble(s.wearTotal());
                Map<Long, Integer> days = s.dayCounts();
                buf.writeVarInt(days == null ? 0 : days.size());
                if (days != null) {
                    for (Map.Entry<Long, Integer> d : days.entrySet()) {
                        buf.writeLong(d.getKey());
                        buf.writeVarInt(d.getValue());
                    }
                }
            }
            byte[] payload = new byte[buf.writerIndex()];
            buf.getBytes(0, payload);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(tmp))) {
                out.write(MAGIC);
                out.writeInt(VERSION);
                out.write(payload);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            lastSavedVersion = BoxStatsTracker.version();
            return true;
        } catch (IOException | RuntimeException e) {
            CsgoBox.LOGGER.warn("[csgo-stats] failed to save stats: {}", e.getMessage());
            return false;
        }
    }

    /** Flushes while the tracker moved since the last successful save. */
    public static void saveIfDirty() {
        if (bound != null && BoxStatsTracker.version() != lastSavedVersion) {
            save(bound);
        }
    }

    private static BoxStatsTracker.PlayerSnapshot readSnapshot(FriendlyByteBuf buf) throws IOException {
        String name = buf.readUtf();
        long total = buf.readLong();
        if (total < 0) {
            throw new IOException("negative open count " + total);
        }
        int[] grades = new int[BoxGrades.MAX_GRADES + 1];
        for (int level = 1; level <= BoxGrades.MAX_GRADES; level++) {
            grades[level] = buf.readVarInt();
        }
        double wear = buf.readDouble();
        if (!Double.isFinite(wear) || wear < 0) {
            throw new IOException("implausible wear total " + wear);
        }
        int days = buf.readVarInt();
        if (days < 0 || days > 1_048_576) {
            throw new IOException("implausible day count " + days);
        }
        Map<Long, Integer> dayCounts = new HashMap<>();
        for (int i = 0; i < days; i++) {
            dayCounts.put(buf.readLong(), buf.readVarInt());
        }
        return new BoxStatsTracker.PlayerSnapshot(name, total, grades, wear, dayCounts);
    }

    private static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("csgobox").resolve("stats.bin");
    }
}