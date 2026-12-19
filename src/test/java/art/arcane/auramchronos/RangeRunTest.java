package art.arcane.auramchronos;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.*;

public class RangeRunTest {
    private static final class Machine implements TickOrder.Member {
        private TickOrder.Run run;
        private Object chunk;

        Machine(Object chunk) { this.chunk = chunk; }

        @Override public TickOrder.Run auramchronos$run() { return run; }

        @Override public void auramchronos$join(TickOrder.Run next) {
            if (run != null) run.invalidate();
            run = next;
        }

        void rebind(Object next) {
            auramchronos$join(null);
            chunk = next;
        }
    }

    private final TickOrder<Machine> list = new TickOrder<>();
    private final TickOrder.RangeCounts totals = new TickOrder.RangeCounts();
    private int inspections;

    private void install(int count, Object chunk) {
        for (int index = 0; index < count; index++) list.add(new Machine(chunk));
    }

    private Iterator<Machine> pass(TickOrder.RangeCounts session, TickOrder.Counts sleep) {
        inspections = 0;
        var range = new TickOrder.Range<Machine>(machine -> {
            inspections++;
            return machine.chunk;
        }, () -> true, true, session, machine -> machine);
        return list.pass(sleep, () -> true, () -> false, range);
    }

    private TickOrder.Cursor<Machine> begin(TickOrder.RangeCounts session) {
        return (TickOrder.Cursor<Machine>) pass(session, null);
    }

    private List<Machine> deniedPass() {
        var visited = new ArrayList<Machine>();
        var cursor = begin(totals);
        while (cursor.hasNext()) {
            Machine head = cursor.next();
            visited.add(head);
            cursor.denied(head);
        }
        return visited;
    }

    @Test public void onlyMembershipSurvivesTheTickNeverTheDenial() {
        install(384, "west");
        assertEquals(List.of(list.get(0)), deniedPass());
        assertEquals(384, inspections);
        assertEquals(List.of(list.get(0)), deniedPass());
        assertEquals(1, inspections);
        var active = begin(totals);
        for (var machine : list) assertSame(machine, active.next());
        assertFalse(active.hasNext());
        assertEquals(383L, totals.snapshot().get("reused").longValue());
        var restarted = begin(new TickOrder.RangeCounts());
        restarted.denied(restarted.next());
        assertEquals(384, inspections);
    }

    @Test public void nativeDenialRequestsTheNextPassWithoutSkippingTheCurrentOne() {
        install(16, "west");
        install(16, "east");
        assertEquals(List.of(list.get(0), list.get(16)), deniedPass());
        begin(totals).forEachRemaining(machine -> {});
        var nativePass = pass(totals, null);
        assertFalse(nativePass instanceof TickOrder.Cursor);
        assertSame(list.get(0), nativePass.next());
        nativePass.remove();
        var visited = new ArrayList<Machine>();
        while (nativePass.hasNext()) {
            var entry = nativePass.next();
            visited.add(entry);
            list.deniedOnNativePass(totals, entry, (session, machine) -> machine.chunk);
        }
        assertEquals(list, visited);
        assertEquals(0, inspections);
        assertEquals(List.of(list.get(0), list.get(15)), deniedPass());
        assertEquals(0L, totals.snapshot().get("reused").longValue());
        assertEquals(List.of(list.get(0), list.get(15)), deniedPass());
        assertEquals(29L, totals.snapshot().get("reused").longValue());
        assertEquals(1L, totals.snapshot().get("nativePasses").longValue());
    }

    @Test public void unrelatedDenialsDoNotKeepAWholeLevelOnTheGroupingCursor() {
        install(1, null);
        install(16, "west");
        var range = new TickOrder.Range<Machine>(machine -> machine.chunk, () -> true, true, totals, machine -> machine);
        var cursor = (TickOrder.Cursor<Machine>) list.pass(null, () -> false, () -> false, range);
        cursor.denied(cursor.next());
        cursor.forEachRemaining(machine -> assertEquals("west", machine.chunk));
        for (int step = 0; step < 3; step++) {
            var nativePass = list.pass(null, () -> false, () -> false, range);
            assertFalse(nativePass instanceof TickOrder.Cursor);
            list.deniedOnNativePass(range, nativePass.next(), (rules, entry) -> rules.chunk().apply(entry));
            if (step == 2) list.deniedOnNativePass(range, nativePass.next(), (rules, entry) -> rules.chunk().apply(entry));
            nativePass.forEachRemaining(machine -> assertEquals("west", machine.chunk));
        }
        assertEquals(List.of(list.get(0), list.get(1)), deniedPass());
    }

    @Test public void nativeBypassIsLocalToOneLevelAndNeverSuppressesSleepOrShadow() {
        install(16, "west");
        begin(totals).forEachRemaining(machine -> {});
        assertFalse(pass(totals, null) instanceof TickOrder.Cursor);
        assertFalse(pass(totals, null) instanceof TickOrder.Cursor);
        var other = new TickOrder<Machine>();
        var range = new TickOrder.Range<Machine>(machine -> machine.chunk, () -> true, true, totals, machine -> machine);
        assertTrue(other.pass(null, () -> true, () -> false, range) instanceof TickOrder.Cursor);
        var sleep = new TickOrder.Counts();
        var cursor = pass(totals, sleep);
        assertTrue(cursor instanceof TickOrder.Cursor);
        assertTrue(list.park(cursor.next(), sleep, new TickOrder.Wake()));
        assertSame(list.get(1), pass(totals, sleep).next());
        assertSame(list.get(0), pass(totals, null).next());
        var shadow = new TickOrder.Range<Machine>(machine -> machine.chunk, () -> true, false, totals, machine -> machine);
        assertTrue(list.pass(null, () -> true, () -> false, shadow) instanceof TickOrder.Cursor);
        assertTrue(pass(totals, null) instanceof TickOrder.Cursor);
        assertFalse(list.pass(null, () -> true, () -> false) instanceof TickOrder.Cursor);
        assertTrue(pass(totals, null) instanceof TickOrder.Cursor);
    }

    @Test public void onlyChangedRunsLoseMembershipEvenWhenTwoWritesCancel() {
        install(16, "west");
        install(16, "east");
        deniedPass();
        var cursor = begin(totals);
        cursor.denied(cursor.next());
        list.get(24).rebind(null);
        list.get(24).rebind("east");
        cursor.denied(cursor.next());
        assertFalse(cursor.hasNext());
        assertEquals(15L, totals.snapshot().get("reused").longValue());
        assertEquals(3L, totals.snapshot().get("built").longValue());
        list.get(10).rebind(null);
        assertEquals(List.of(list.get(0), list.get(10), list.get(11), list.get(16)), deniedPass());
        list.get(10).rebind("west");
        assertEquals(List.of(list.get(0), list.get(16)), deniedPass());
    }

    @Test public void structuralChangesAndAppendsCannotHideANewBoundary() {
        install(16, "west");
        install(16, "east");
        deniedPass();
        install(8, "east");
        assertEquals(List.of(list.get(0), list.get(16)), deniedPass());
        list.set(12, new Machine("north"));
        assertEquals(List.of(list.get(0), list.get(12), list.get(13), list.get(16)), deniedPass());
        var cursor = begin(totals);
        cursor.next();
        cursor.remove();
        cursor.denied(cursor.next());
        assertSame(list.get(11), cursor.next());
        Collections.swap(list, 1, 11);
        assertEquals(List.of(list.get(0), list.get(1), list.get(2), list.get(15)), deniedPass());
        list.remove(2);
        assertEquals(List.of(list.get(0), list.get(1), list.get(2), list.get(14)), deniedPass());
        list.subList(4, 9).set(1, new Machine("north"));
        assertFalse(list.pass(null, () -> false, () -> false,
                new TickOrder.Range<>(machine -> machine.chunk, () -> true, true, totals, machine -> machine)) instanceof TickOrder.Cursor);
    }

    @Test public void cachedRunsMatchAnIndependentWalkUnderChurn() {
        var random = new Random(104729);
        for (int chunk = 0; chunk < 8; chunk++) install(64, chunk);
        for (int step = 0; step < 400; step++) {
            int index = random.nextInt(list.size());
            switch (random.nextInt(7)) {
                case 0 -> list.get(index).rebind(null);
                case 1 -> list.get(index).rebind(random.nextInt(8));
                case 2 -> list.set(index, new Machine(random.nextInt(8)));
                case 3 -> list.remove(index);
                case 4 -> list.add(index, new Machine(random.nextInt(8)));
                case 5 -> list.add(list.get(index));
                default -> list.add(new Machine(7));
            }
            var expected = new ArrayList<Machine>();
            Object previous = null;
            for (Machine machine : list) {
                if (machine.chunk == null || machine.chunk != previous) expected.add(machine);
                previous = machine.chunk;
            }
            assertEquals(expected, deniedPass());
            assertEquals(expected, deniedPass());
        }
        assertTrue(totals.snapshot().get("reused") > 0);
    }
}
