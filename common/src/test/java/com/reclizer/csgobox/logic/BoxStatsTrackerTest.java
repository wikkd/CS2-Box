package com.reclizer.csgobox.logic;

import com.reclizer.csgobox.box.BoxGrades;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BoxStatsTrackerTest {

    private static BoxStatsTracker.PlayerSnapshot snapshot(String name, long total, double wear,
                                                           Map<Long, Integer> days) {
        return new BoxStatsTracker.PlayerSnapshot(name, total, new int[BoxGrades.MAX_GRADES + 1],
                wear, days);
    }

    @Test
    @DisplayName("recordOpen accumulates total, per-grade bucket and wear")
    void accumulatesTotalsGradesAndWear() {
        BoxStatsTracker.reset();
        BoxStatsTracker.recordOpen("p1", "Dev", 3, 0.25F);
        BoxStatsTracker.recordOpen("p1", "Dev", 3, 0.5F);
        BoxStatsTracker.recordOpen("p1", "Dev", 1, 0F);
        BoxStatsTracker.PlayerSnapshot s = BoxStatsTracker.snapshot("p1");
        assertNotNull(s);
        assertEquals("Dev", s.playerName());
        assertEquals(3, s.totalOpens());
        assertEquals(2, s.gradeCounts()[3]);
        assertEquals(1, s.gradeCounts()[1]);
        assertEquals(0, s.gradeCounts()[0]);
        assertEquals(0.75, s.wearTotal(), 1e-9);
    }

    @Test
    @DisplayName("out-of-range grades still count toward the total but skip the bucket")
    void outOfRangeGradeCountsTotalOnly() {
        BoxStatsTracker.reset();
        BoxStatsTracker.recordOpen("p1", "Dev", 0, 0F);
        BoxStatsTracker.recordOpen("p1", "Dev", BoxGrades.MAX_GRADES + 1, 0F);
        BoxStatsTracker.PlayerSnapshot s = BoxStatsTracker.snapshot("p1");
        assertEquals(2, s.totalOpens());
        assertEquals(0, s.gradeCounts()[BoxGrades.MAX_GRADES]);
    }

    @Test
    @DisplayName("player name keeps the latest non-empty value, first write falls back to the key")
    void playerNameRefresh() {
        BoxStatsTracker.reset();
        BoxStatsTracker.recordOpen("p1", null, 1, 0F);
        assertEquals("p1", BoxStatsTracker.snapshot("p1").playerName());
        BoxStatsTracker.recordOpen("p1", "", 1, 0F);
        assertEquals("p1", BoxStatsTracker.snapshot("p1").playerName());
        BoxStatsTracker.recordOpen("p1", "old", 1, 0F);
        assertEquals("old", BoxStatsTracker.snapshot("p1").playerName());
        BoxStatsTracker.recordOpen("p1", "new", 1, 0F);
        assertEquals("new", BoxStatsTracker.snapshot("p1").playerName());
    }

    @Test
    @DisplayName("top sums only the requested day window, descending, capped at limit")
    void topWindow() {
        BoxStatsTracker.reset();
        long day = System.currentTimeMillis() / 86_400_000L;
        Map<String, BoxStatsTracker.PlayerSnapshot> data = new HashMap<>();
        data.put("p1", snapshot("Dev", 10, 0.0, Map.of(day, 5, day - 1, 3, day - 91, 50)));
        data.put("p2", snapshot("Builder", 4, 0.0, Map.of(day, 4)));
        BoxStatsTracker.restoreAll(data);

        List<BoxStatsTracker.TopEntry> top7 = BoxStatsTracker.top(7, 10);
        assertEquals(2, top7.size());
        assertEquals("p1", top7.get(0).playerUuid());
        assertEquals(8, top7.get(0).openCount());
        assertEquals("p2", top7.get(1).playerUuid());
        assertEquals(4, top7.get(1).openCount());

        List<BoxStatsTracker.TopEntry> todayOnly = BoxStatsTracker.top(1, 10);
        assertEquals(5, todayOnly.get(0).openCount());

        assertEquals(1, BoxStatsTracker.top(7, 1).size());
    }

    @Test
    @DisplayName("top breaks ties by name ascending and omits empty windows")
    void topTieBreak() {
        BoxStatsTracker.reset();
        long day = System.currentTimeMillis() / 86_400_000L;
        Map<String, BoxStatsTracker.PlayerSnapshot> data = new HashMap<>();
        data.put("p1", snapshot("Dev", 1, 0.0, Map.of(day, 4)));
        data.put("p2", snapshot("Builder", 1, 0.0, Map.of(day, 4)));
        data.put("p3", snapshot("Idle", 9, 0.0, Map.of()));
        BoxStatsTracker.restoreAll(data);

        List<BoxStatsTracker.TopEntry> top = BoxStatsTracker.top(7, 10);
        assertEquals(2, top.size());
        assertEquals("Builder", top.get(0).playerName());
        assertEquals("Dev", top.get(1).playerName());
    }

    @Test
    @DisplayName("sweep prunes day buckets beyond the retention window but keeps the totals")
    void sweepPrunesBuckets() {
        BoxStatsTracker.reset();
        long day = System.currentTimeMillis() / 86_400_000L;
        Map<String, BoxStatsTracker.PlayerSnapshot> data = new HashMap<>();
        data.put("p1", snapshot("Dev", 100, 0.0, Map.of(day, 2, day - 200, 98)));
        BoxStatsTracker.restoreAll(data);

        BoxStatsTracker.sweep(System.currentTimeMillis());
        BoxStatsTracker.PlayerSnapshot s = BoxStatsTracker.snapshot("p1");
        assertEquals(100, s.totalOpens());
        assertEquals(Map.of(day, 2), s.dayCounts());
    }

    @Test
    @DisplayName("snapshotAll / restoreAll round-trips through persistence and clears the dirty flag")
    void persistenceRoundTrip() {
        BoxStatsTracker.reset();
        BoxStatsTracker.recordOpen("p1", "Dev", 5, 0.125F);
        BoxStatsTracker.recordOpen("p2", "Builder", 2, 0F);
        assertTrue(BoxStatsTracker.version() > 0);

        Map<String, BoxStatsTracker.PlayerSnapshot> saved = BoxStatsTracker.snapshotAll();
        assertEquals(2, saved.size());
        BoxStatsTracker.reset();
        assertNull(BoxStatsTracker.snapshot("p1"));

        BoxStatsTracker.restoreAll(saved);
        assertEquals(0, BoxStatsTracker.version());
        BoxStatsTracker.PlayerSnapshot s1 = BoxStatsTracker.snapshot("p1");
        assertEquals(1, s1.totalOpens());
        assertEquals(1, s1.gradeCounts()[5]);
        assertEquals(0.125, s1.wearTotal(), 1e-9);
        assertEquals(1, BoxStatsTracker.snapshot("p2").totalOpens());
    }

    @Test
    @DisplayName("restoreAll with null or empty data starts clean")
    void restoreEmptyStartsClean() {
        BoxStatsTracker.restoreAll(null);
        assertNull(BoxStatsTracker.snapshot("p1"));
        assertTrue(BoxStatsTracker.top(7, 10).isEmpty());

        BoxStatsTracker.restoreAll(Map.of());
        assertNull(BoxStatsTracker.snapshot("p1"));
        assertEquals(0, BoxStatsTracker.version());
    }
}