package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DeadlineQueue;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class DeadlineQueueTest {
    @Test public void wakesOnceJustBeforeUseThenExpiresOnlyUnusedNotices() {
        var queue = new DeadlineQueue<Integer, String>(3);
        var prepared = new ArrayList<String>();
        var unused = new ArrayList<String>();
        assertTrue(queue.schedule(1, 41, "later"));
        assertTrue(queue.schedule(2, 22, "used"));
        assertFalse(queue.schedule(2, 19, "duplicate"));
        assertTrue(queue.schedule(3, 22, "missed"));
        assertFalse(queue.schedule(4, 22, "full"));
        for (int tick = 0; tick < 21; tick++) prepared.addAll(queue.endTick(tick, unused::add));
        assertTrue(prepared.isEmpty());
        prepared.addAll(queue.endTick(21, unused::add));
        prepared.addAll(queue.endTick(21, unused::add));
        assertEquals(List.of("used", "missed"), prepared);
        assertEquals("used", queue.remove(2));
        assertNull(queue.remove(2));
        assertFalse(queue.schedule(2, 22, "late"));
        assertTrue(queue.schedule(2, 42, "rescheduled"));
        prepared.addAll(queue.endTick(41, unused::add));
        assertEquals(List.of("used", "missed", "rescheduled"), prepared);
        assertEquals(List.of("missed", "later"), unused);
        queue.clear(unused::add);
        assertEquals(0, queue.size());
        assertEquals(List.of("missed", "later", "rescheduled"), unused);
        assertTrue(queue.schedule(1, 2, "restarted"));
        assertEquals("restarted", queue.remove(1));
        prepared.addAll(queue.endTick(1, unused::add));
        assertEquals(3, prepared.size());
    }

    @Test public void nearestEligibleNoticeGetsTheLastSlotBeforeAnyCopy() {
        var queue = new DeadlineQueue<Integer, Priority>(3);
        var far = new Priority(new Area("overworld", 9, 0), 17, 0, 144);
        var near = new Priority(new Area("overworld", 1, 0), 17, 0, 16);
        assertTrue(queue.schedule(1, 17, far));
        assertTrue(queue.schedule(2, 17, near));
        var copies = new ArrayList<Double>();
        try (var lane = new PredictionLane(new Limits(1, 1, 100, 2, 2, Long.MAX_VALUE), 2)) {
            lane.collectDue(queue.endTick(16, ignored -> fail()), Function.identity(), (notice, priority) ->
                    lane.offerForecast(notice.area(), 16, priority, 100, value -> value, () -> {
                        copies.add(priority.distance());
                        return priority.distance();
                    }));
            lane.dispatch();
            assertEquals(List.of(16.0), copies);
            assertEquals(Long.valueOf(1), lane.status().declined().get("jobs"));
            var group = lane.admissions().groups().get(0);
            assertEquals(1, group.get(0).arrival());
            assertNotNull(group.get(0).queued());
            assertNull(group.get(1).queued());
            assertSame(far, queue.remove(1));
            assertSame(near, queue.remove(2));
            assertTrue(queue.endTick(17, ignored -> fail()).isEmpty());
        }
    }
}
