package art.arcane.auramchronos;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;

import static org.junit.Assert.*;

public class TickOrderTest {
    private final TickOrder<String> list = new TickOrder<>();
    private final TickOrder.Counts counts = new TickOrder.Counts();
    private final TickOrder.Wake wake = new TickOrder.Wake();

    private Iterator<String> pass() { return list.pass(counts, () -> true); }

    private List<String> drain(Iterator<String> iterator) {
        var result = new ArrayList<String>();
        iterator.forEachRemaining(result::add);
        return result;
    }

    private void prepare() {
        list.addAll(List.of("before", "fire", "after"));
        var cursor = pass();
        assertEquals("before", cursor.next());
        assertFalse(list.park("fire", counts, wake));
        assertEquals("fire", cursor.next());
        assertTrue(list.park("fire", counts, wake));
        assertEquals(List.of("after"), drain(cursor));
        assertFalse(list.park("after", counts, wake));
    }

    @Test public void earlierWriteWakesNowAndLaterWriteDoesNotRewind() {
        prepare();
        assertEquals(list, drain(list.iterator()));
        var cursor = pass();
        assertEquals("before", cursor.next());
        wake.wake(true);
        assertEquals("fire", cursor.next());
        assertTrue(list.park("fire", counts, wake));
        assertEquals(List.of("after"), drain(cursor));
        cursor = pass();
        assertEquals("before", cursor.next());
        assertEquals("after", cursor.next());
        wake.wake(true);
        wake.wake(true);
        assertFalse(cursor.hasNext());
        assertEquals(list, drain(pass()));
        assertEquals(1L, (long) counts.snapshot().get("skipped"));
        assertEquals(2L, (long) counts.snapshot().get("writes"));
    }

    @Test public void independentlyWokenNeighborsDoNotShareTickets() {
        var lid = new TickOrder.Wake();
        list.addAll(List.of("fire", "box", "live"));
        var cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        assertTrue(list.park(cursor.next(), counts, lid));
        assertEquals(List.of("live"), drain(cursor));
        lid.inputChanged();
        lid.inputChanged();
        cursor = pass();
        assertEquals("box", cursor.next());
        assertTrue(list.park("box", counts, lid));
        wake.inputChanged();
        assertEquals(List.of("live"), drain(cursor));
        assertEquals(List.of("fire", "live"), drain(pass()));
        lid.wake(false);
        assertEquals(list, drain(pass()));
        assertEquals(2L, (long) counts.snapshot().get("writes"));
    }

    @Test public void runsSkipWithoutCallingBackForEverySleepingEntry() {
        for (int index = 0; index < 1024; index++) list.add("quiet");
        var cursor = pass();
        while (cursor.hasNext()) assertTrue(list.park(cursor.next(), counts, new TickOrder.Wake()));
        list.add("active");
        int[] checks = {0};
        assertEquals(List.of("active"), drain(list.pass(counts, () -> ++checks[0] == 1)));
        assertEquals(1, checks[0]);
        assertEquals(1024L, (long) counts.snapshot().get("skipped"));
    }

    @Test public void nativeRemovalKeepsTheSuccessorAndRejectsStaleTickets() {
        prepare();
        var cursor = pass();
        assertEquals("before", cursor.next());
        cursor.remove();
        assertThrows(IllegalStateException.class, cursor::remove);
        assertEquals("fire", cursor.next());
        assertEquals("after", cursor.next());
        var other = new TickOrder.Wake();
        assertTrue(list.park("after", counts, other));
        wake.wake(true);
        assertEquals(List.of("fire"), drain(pass()));
        other.wake(false);
        assertEquals(list, drain(pass()));
    }

    @Test public void replacementReorderAndViewsCannotInheritSleep() {
        prepare();
        list.set(1, "replacement");
        assertEquals(list, drain(pass()));
        var cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        Collections.swap(list, 0, 1);
        assertEquals(list, drain(pass()));
        cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        list.subList(0, 1).set(0, "other");
        assertEquals(list, drain(pass()));
        cursor = pass();
        assertFalse(list.park(cursor.next(), counts, wake));
        list.add("unrelated");
        assertThrows(ConcurrentModificationException.class, cursor::next);
    }

    @Test public void disableOrObserverDuringPassRestoresRemainingCalls() {
        prepare();
        boolean[] enabled = {true};
        var cursor = list.pass(counts, () -> enabled[0]);
        assertEquals("before", cursor.next());
        enabled[0] = false;
        assertEquals(List.of("fire", "after"), drain(cursor));
        assertEquals(list, drain(pass()));
        cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        assertEquals(list, drain(list.pass(new TickOrder.Counts(), () -> true)));
        assertEquals(list, drain(list.pass(null, () -> false)));
    }
}
