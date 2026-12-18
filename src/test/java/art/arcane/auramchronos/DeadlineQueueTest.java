package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DeadlineQueue;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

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
        for (int tick = 0; tick < 21; tick++) queue.endTick(tick, prepared::add, unused::add);
        assertTrue(prepared.isEmpty());
        queue.endTick(21, prepared::add, unused::add);
        queue.endTick(21, prepared::add, unused::add);
        assertEquals(List.of("used", "missed"), prepared);
        assertEquals("used", queue.remove(2));
        assertNull(queue.remove(2));
        assertFalse(queue.schedule(2, 22, "late"));
        assertTrue(queue.schedule(2, 42, "rescheduled"));
        queue.endTick(41, prepared::add, unused::add);
        assertEquals(List.of("used", "missed", "rescheduled"), prepared);
        assertEquals(List.of("missed", "later"), unused);
        queue.clear(unused::add);
        assertEquals(0, queue.size());
        assertEquals(List.of("missed", "later", "rescheduled"), unused);
        assertTrue(queue.schedule(1, 2, "restarted"));
        assertEquals("restarted", queue.remove(1));
        queue.endTick(1, prepared::add, unused::add);
        assertEquals(3, prepared.size());
    }
}
