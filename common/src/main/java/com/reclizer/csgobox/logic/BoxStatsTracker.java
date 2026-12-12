package com.reclizer.csgobox.logic;

import com.reclizer.csgobox.box.BoxGrades;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * RP-09 per-player box-opening statistics backing {@code /csbox stats} and
 * {@code /csbox top}: lifetime open count, per-grade roll counts, accumulated
 * wear and day-indexed open buckets for the {@code [days]} window.
 *
 * <p>Unlike {@link PityTracker} / {@link BoxConstraintTracker} this state is
 * <b>persisted</b>: the platform {@code StatsStateStore} copies snapshots in
 * and out of {@code <world>/csgobox/stats.bin} (load on server start, flush
 * on the 1 Hz tick, save on stop), so the leaderboard covers offline players
 * and survives restarts. The in-memory maps still follow the house contract —
 * single per-key atomic {@code compute} writes, amortized sweeps, hard cap —
 * but stale-entry reaping is intentionally omitted: a persisted record is
 * authoritative data, not a cache. Only the per-player day buckets are
 * pruned to {@link #RETENTION_DAYS}.</p>
 *
 * <p>Keys are the uuid strings the open record sites already use
 * ({@code getStringUUID()} on both the legacy and 26.x lines), so stats and
 * constraint entries line up per player. Thread-safe like its siblings: the
 * bulk compute pool may touch it off-thread; every write is one {@code
 * compute} per key.</p>
 */
public final class BoxStatsTracker {

    /** Per-player day buckets older than this are pruned; also the legal
     *  maximum window for {@code /csbox top [days]}. */
    public static final int RETENTION_DAYS = 90;

    private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

    /** Hard cap; when exceeded the oldest-touch entries are evicted. */
    private static final int MAX_ENTRIES = 100_000;

    /** Run a full sweep roughly every N mutations (amortized O(1) writes). */
    private static final int CLEANUP_INTERVAL = 2048;

    private static final Map<String, Entry> STATE = new ConcurrentHashMap<>();
    private static final AtomicInteger MUTATIONS = new AtomicInteger();

    /** Bumped on every recorded open; platform stores flush while it differs
     *  from their last-saved value (a dirty flag without touching the maps). */
    private static final AtomicLong VERSION = new AtomicLong();

    /**
     * One player's persisted stats — plain Java only (no MC types), the
     * platform {@code StatsStateStore} serializes it. {@code gradeCounts} is
     * indexed 1..{@link BoxGrades#MAX_GRADES} (slot 0 unused); {@code
     * dayCounts} maps UTC epoch-day indices to open counts.
     */
    public record PlayerSnapshot(String playerName, long totalOpens, int[] gradeCounts,
                                 double wearTotal, Map<Long, Integer> dayCounts) {
    }

    /** One leaderboard row for {@link #top}. */
    public record TopEntry(String playerUuid, String playerName, long openCount) {
    }

    private record Entry(String name, long total, int[] grades, double wear,
                         Map<Long, Integer> days, long lastTouchMillis) {
    }

    private BoxStatsTracker() {
    }

    /**
     * Records one successful open (call AFTER the item was granted — the
     * record sites sit next to {@code BoxConstraintTracker.recordOpen} /
     * {@code awardStat}). {@code grade} is the 1-based resolved grade level;
     * out-of-range values still count toward the total but skip the
     * per-grade bucket. {@code playerName} is the latest seen display name
     * (null/empty keeps the previous one, first write falls back to the key).
     * A single atomic {@code compute} per key, so concurrent opens of the
     * same player cannot interleave the read-modify-write.
     */
    public static void recordOpen(String playerUuid, String playerName, int grade, float wear) {
        long day = System.currentTimeMillis() / DAY_MILLIS;
        STATE.compute(playerUuid, (key, cur) -> {
            String name = playerName != null && !playerName.isEmpty() ? playerName
                    : (cur != null ? cur.name() : key);
            int[] grades = cur == null ? new int[BoxGrades.MAX_GRADES + 1] : cur.grades().clone();
            if (grade >= 1 && grade <= BoxGrades.MAX_GRADES) {
                grades[grade]++;
            }
            Map<Long, Integer> days = cur == null ? new HashMap<>() : new HashMap<>(cur.days());
            days.merge(day, 1, Integer::sum);
            return new Entry(name,
                    (cur == null ? 0 : cur.total()) + 1,
                    grades,
                    (cur == null ? 0 : cur.wear()) + Math.max(0F, wear),
                    days,
                    System.currentTimeMillis());
        });
        VERSION.incrementAndGet();
        maybeCleanup();
    }

    /** One player's persisted snapshot, or {@code null} when never recorded. */
    public static PlayerSnapshot snapshot(String playerUuid) {
        Entry e = STATE.get(playerUuid);
        return e == null ? null : copyOf(e);
    }

    private static PlayerSnapshot copyOf(Entry e) {
        return new PlayerSnapshot(e.name(), e.total(), e.grades().clone(),
                e.wear(), Map.copyOf(e.days()));
    }

    /**
     * Leaderboard rows: open counts within the last {@code days} UTC days
     * ({@code days = 1} → today only), descending, ties broken by name,
     * capped at {@code limit} rows. Players with nothing inside the window
     * are omitted.
     */
    public static List<TopEntry> top(int days, int limit) {
        if (days < 1 || limit < 1) {
            return List.of();
        }
        long today = System.currentTimeMillis() / DAY_MILLIS;
        long cutoff = today - (days - 1L);
        List<TopEntry> rows = new ArrayList<>();
        STATE.forEach((uuid, e) -> {
            long count = 0;
            for (Map.Entry<Long, Integer> d : e.days().entrySet()) {
                if (d.getKey() >= cutoff) {
                    count += d.getValue();
                }
            }
            if (count > 0) {
                rows.add(new TopEntry(uuid, e.name(), count));
            }
        });
        rows.sort(Comparator.comparingLong(TopEntry::openCount).reversed()
                .thenComparing(TopEntry::playerName, Comparator.nullsLast(String::compareTo)));
        return rows.size() <= limit ? rows : List.copyOf(rows.subList(0, limit));
    }

    /** Full state for persistence (platform {@code StatsStateStore.saveNow}). */
    public static Map<String, PlayerSnapshot> snapshotAll() {
        Map<String, PlayerSnapshot> out = new HashMap<>();
        STATE.forEach((uuid, e) -> out.put(uuid, copyOf(e)));
        return out;
    }

    /**
     * Replaces the in-memory state from a load (platform store, server
     * start). Resets the dirty version so the store does not immediately
     * rewrite what it just read.
     */
    public static void restoreAll(Map<String, PlayerSnapshot> data) {
        STATE.clear();
        long now = System.currentTimeMillis();
        if (data != null) {
            data.forEach((uuid, s) -> STATE.put(uuid, new Entry(
                    s.playerName() != null && !s.playerName().isEmpty() ? s.playerName() : uuid,
                    s.totalOpens(),
                    s.gradeCounts() != null ? s.gradeCounts().clone()
                            : new int[BoxGrades.MAX_GRADES + 1],
                    s.wearTotal(),
                    s.dayCounts() != null ? new HashMap<>(s.dayCounts()) : new HashMap<>(),
                    now)));
        }
        VERSION.set(0);
    }

    /** Current dirty version — platform stores flush while it differs from
     *  their last-saved value. */
    public static long version() {
        return VERSION.get();
    }

    /** Drops all stats. Tests only — server stop must NOT call this before
     *  saving; the store persists first and a reload restores from disk. */
    public static void reset() {
        STATE.clear();
        VERSION.set(0);
    }

    /** Test/package hook: prune day buckets older than the retention window
     *  and, defensively, evict oldest-touch entries over the hard cap.
     *  Unlike the in-memory trackers there is NO stale-entry reaping. */
    static void sweep(long nowMillis) {
        long cutoffDay = nowMillis / DAY_MILLIS - RETENTION_DAYS;
        STATE.replaceAll((uuid, e) -> {
            Map<Long, Integer> pruned = null;
            for (Map.Entry<Long, Integer> d : e.days().entrySet()) {
                if (d.getKey() < cutoffDay) {
                    if (pruned == null) {
                        pruned = new HashMap<>(e.days());
                        pruned.keySet().removeIf(day -> day < cutoffDay);
                    }
                    break;
                }
            }
            return pruned == null ? e
                    : new Entry(e.name(), e.total(), e.grades(), e.wear(), pruned, e.lastTouchMillis());
        });
        if (STATE.size() <= MAX_ENTRIES) {
            return;
        }
        long oldest = Long.MAX_VALUE;
        for (Entry v : STATE.values()) {
            oldest = Math.min(oldest, v.lastTouchMillis());
        }
        final long cutoff = oldest;
        STATE.entrySet().removeIf(e -> e.getValue().lastTouchMillis() <= cutoff);
        if (STATE.size() > MAX_ENTRIES) {
            // Defensive last resort, mirroring PityTracker.
            STATE.clear();
        }
    }

    /** Amortized sweep: run roughly every {@link #CLEANUP_INTERVAL} mutations. */
    private static void maybeCleanup() {
        if (MUTATIONS.incrementAndGet() % CLEANUP_INTERVAL != 0) {
            return;
        }
        sweep(System.currentTimeMillis());
    }
}