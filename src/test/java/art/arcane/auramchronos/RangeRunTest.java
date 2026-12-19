package art.arcane.auramchronos;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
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

    private TickOrder.Cursor<Machine> begin(TickOrder.RangeCounts session) {
        inspections = 0;
        var range = new TickOrder.Range<Machine>(machine -> {
            inspections++;
            return machine.chunk;
        }, () -> true, true, session, machine -> machine);
        return (TickOrder.Cursor<Machine>) list.pass(null, () -> false, () -> false, range);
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
