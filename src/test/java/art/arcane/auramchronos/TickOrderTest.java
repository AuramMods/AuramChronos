package art.arcane.auramchronos;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.*;

public class TickOrderTest {
    private final TickOrder<String> list = new TickOrder<>();
    private final TickOrder.Counts counts = new TickOrder.Counts();
    private final TickOrder.Wake wake = new TickOrder.Wake();

    private Iterator<String> pass() { return list.pass(counts, () -> true, () -> true); }

    private TickOrder.Cursor<String> groups(boolean apply, TickOrder.RangeCounts totals, boolean[] enabled) {
        TickOrder.Range<String> range = new TickOrder.Range<>(entry -> switch (entry) {
            case "hopper", "smoker" -> "first";
            case "furnace" -> "second";
            default -> null;
        }, () -> enabled[0], apply, totals, null);
        return (TickOrder.Cursor<String>) list.pass(counts, () -> true, () -> true, range);
    }

    @Test public void onlyLiveDenialsSkipImmediatePeers() {
        list.addAll(List.of("hopper", "smoker", "furnace", "furnace", "hopper", "other", "hopper", "smoker"));
        var totals = new TickOrder.RangeCounts();
        boolean[] enabled = {true};
        var cursor = groups(true, totals, enabled);
        cursor.denied(cursor.next());
        assertEquals("furnace", cursor.next());
        assertEquals("furnace", cursor.next());
        cursor.denied("furnace");
        assertEquals("hopper", cursor.next());
        cursor.denied("hopper");
        assertEquals("other", cursor.next());
        cursor.denied("other");
        enabled[0] = false;
        cursor.denied(cursor.next());
        assertEquals(List.of("smoker"), drain(cursor));
        assertEquals(1L, totals.snapshot().get("skipped").longValue());
        assertEquals(list, drain(pass()));
        assertTrue(Chronos.Site.RANGE.explicit());
    }

    @Test public void shadowCountsAdjacencyWithoutChangingOrder() {
        list.addAll(List.of("hopper", "hopper", "smoker", "furnace", "hopper", "smoker"));
        var totals = new TickOrder.RangeCounts();
        var cursor = groups(false, totals, new boolean[]{true});
        for (String entry : list) {
            assertEquals(entry, cursor.next());
            cursor.denied(entry);
        }
        assertFalse(cursor.hasNext());
        assertEquals(3L, totals.snapshot().get("adjacent").longValue());
        assertEquals(0L, totals.snapshot().get("skipped").longValue());
    }

    @Test public void anInterveningCallbackCanActivateAndDeactivateTheSameChunk() {
        list.addAll(List.of("hopper", "smoker", "enable", "hopper", "smoker", "disable", "hopper", "smoker"));
        var totals = new TickOrder.RangeCounts();
        var range = new TickOrder.Range<String>(entry -> switch (entry) {
            case "hopper", "smoker" -> "chunk";
            default -> null;
        }, () -> true, true, totals, null);
        var cursor = (TickOrder.Cursor<String>) list.pass(null, () -> false, () -> false, range);
        var visits = new ArrayList<String>();
        boolean active = false;
        while (cursor.hasNext()) {
            String entry = cursor.next();
            visits.add(entry);
            switch (entry) {
                case "enable" -> active = true;
                case "disable" -> active = false;
                default -> { if (!active) cursor.denied(entry); }
            }
        }
        assertEquals(List.of("hopper", "enable", "hopper", "smoker", "disable", "hopper"), visits);
        assertEquals(2L, totals.snapshot().get("skipped").longValue());
        assertEquals(list, drain(list.pass(null, () -> false, () -> false)));
    }

    @Test public void removalAndReplacementAreBarriersEvenWithSleepingNeighbors() {
        list.addAll(List.of("hopper", "smoker", "removed", "hopper", "smoker", "fire", "after"));
        var cursor = pass();
        for (int index = 0; index < 5; index++) cursor.next();
        assertEquals("fire", cursor.next());
        assertTrue(list.park("fire", counts, wake));
        var groups = groups(true, new TickOrder.RangeCounts(), new boolean[]{true});
        groups.denied(groups.next());
        assertEquals("removed", groups.next());
        groups.remove();
        assertEquals("hopper", groups.next());
        groups.denied("hopper");
        assertEquals(List.of("after"), drain(groups));
        wake.inputChanged();
        groups = groups(true, new TickOrder.RangeCounts(), new boolean[]{true});
        String original = groups.next();
        list.set(0, "furnace");
        groups.denied(original);
        assertEquals(List.of("smoker", "hopper", "smoker", "fire", "after"), drain(groups));
    }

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

    @Test public void activityCountsOnlyCrossedSlotsAndSeparatesSuccessiveParks() {
        prepare();
        var first = wake.trace(11);
        var cursor = pass();
        assertEquals("before", cursor.next());
        wake.inputChanged();
        assertTrue(list.park(cursor.next(), counts, wake));
        var second = wake.trace(14);
        assertEquals(List.of("after"), drain(cursor));
        cursor = pass();
        assertEquals("before", cursor.next());
        cursor.remove();
        assertTrue(cursor.hasNext());
        assertTrue(cursor.hasNext());
        assertEquals("after", cursor.next());
        var exported = second.snapshot();
        assertEquals(List.of("after"), drain(pass()));
        wake.wake(false);
        wake.inputChanged();
        assertEquals(new TickOrder.Activity(11, 0, 0, TickOrder.End.INPUT), first.snapshot());
        assertEquals(new TickOrder.Activity(14, 1, 0, TickOrder.End.PARKED), exported);
        assertEquals(new TickOrder.Activity(14, 2, 0, TickOrder.End.LIFECYCLE), second.snapshot());
    }

    @Test public void clockVisitsRequireNextAndResetEndsBothKindsOfPark() {
        var clock = TickOrder.Wake.onClock();
        list.addAll(List.of("fire", "sensor"));
        var cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        var fire = wake.trace(4);
        assertTrue(list.park(cursor.next(), counts, clock));
        var sensor = clock.trace(5);
        assertFalse(pass().hasNext());
        cursor = list.pass(counts, () -> true, () -> false);
        assertTrue(cursor.hasNext());
        assertTrue(cursor.hasNext());
        assertEquals(0, sensor.snapshot().clockVisits());
        assertEquals("sensor", cursor.next());
        list.set(1, "replacement");
        clock.inputChanged();
        assertEquals(list, drain(pass()));
        assertEquals(new TickOrder.Activity(4, 2, 0, TickOrder.End.RESET), fire.snapshot());
        assertEquals(new TickOrder.Activity(5, 1, 1, TickOrder.End.RESET), sensor.snapshot());
        assertEquals(1L, counts.snapshot().get("resets").longValue());
    }

    @Test public void skipDetailStopsAtBudgetWithoutCappingTotalsOrWakeEvents() {
        for (int index = 0; index < 1025; index++) list.add("fire");
        var cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        var first = wake.trace(0);
        while (cursor.hasNext()) assertTrue(list.park(cursor.next(), counts, new TickOrder.Wake()));
        for (int turn = 0; turn < 1100; turn++) assertFalse(pass().hasNext());
        wake.inputChanged();
        int covered = (TickOrder.Counts.DETAIL_LIMIT + 1024) / 1025;
        assertEquals(new TickOrder.Activity(0, covered, 0, TickOrder.End.INPUT), first.snapshot());
        assertEquals(1100L * 1025, counts.snapshot().get("skipped").longValue());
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
        assertEquals(List.of("active"), drain(list.pass(counts, () -> ++checks[0] == 1,
                () -> { throw new AssertionError("No clocked entries"); })));
        assertEquals(1, checks[0]);
        assertEquals(1024L, (long) counts.snapshot().get("skipped"));
    }

    @Test public void repeatedBoundariesVisitOnlyClockedSlotsInNativeOrder() {
        list.addAll(List.of("lid", "clock1", "fire", "clock2", "tail"));
        var cursor = pass();
        while (cursor.hasNext()) {
            var entry = cursor.next();
            if (!entry.equals("tail")) assertTrue(list.park(entry, counts,
                    entry.startsWith("clock") ? TickOrder.Wake.onClock() : new TickOrder.Wake()));
        }
        for (long time : new long[]{19, 20, 20, 21, 105, -20, 0, Long.MAX_VALUE}) {
            var expected = time % 20 == 0 ? List.of("clock1", "clock2", "tail") : List.of("tail");
            assertEquals(expected, drain(list.pass(counts, () -> true, () -> time % 20 != 0)));
        }
        assertEquals(2L, (long) counts.snapshot().get("clockParks"));
        assertEquals(24L, (long) counts.snapshot().get("skipped"));
    }

    @Test public void earlierTickerCanChangeTheClockAndWakeALaterGroup() {
        list.addAll(List.of("early", "writer", "late", "end"));
        var cursor = pass();
        assertTrue(list.park(cursor.next(), counts, TickOrder.Wake.onClock()));
        assertEquals("writer", cursor.next());
        assertTrue(list.park(cursor.next(), counts, TickOrder.Wake.onClock()));
        assertTrue(list.park(cursor.next(), counts, wake));
        boolean[] quiet = {true};
        cursor = list.pass(counts, () -> true, () -> quiet[0]);
        assertEquals("writer", cursor.next());
        quiet[0] = false;
        assertEquals(List.of("late"), drain(cursor));
        cursor = list.pass(counts, () -> true, () -> quiet[0]);
        assertEquals("early", cursor.next());
        cursor.remove();
        assertEquals("writer", cursor.next());
        quiet[0] = true;
        assertFalse(cursor.hasNext());
        assertEquals(List.of("writer", "late"), drain(list.pass(counts, () -> true, () -> false)));
        wake.inputChanged();
        assertEquals(List.of("writer", "end"), drain(pass()));
    }

    @Test public void contiguousClockTicketsUseOneDecisionUntilInterrupted() {
        for (int index = 0; index < 2048; index++) list.add("sensor");
        var cursor = pass();
        while (cursor.hasNext()) assertTrue(list.park(cursor.next(), counts, TickOrder.Wake.onClock()));
        int[] calls = {0};
        assertFalse(list.pass(counts, () -> true, () -> ++calls[0] == 1).hasNext());
        assertEquals(1, calls[0]);
        assertEquals(list, drain(list.pass(counts, () -> false, () -> true)));
        assertEquals(list, drain(pass()));
    }

    @Test public void nativeRemovalKeepsTheSuccessorAsleepUntilItsOwnWake() {
        prepare();
        var cursor = pass();
        assertEquals("before", cursor.next());
        cursor.remove();
        assertThrows(IllegalStateException.class, cursor::remove);
        assertEquals("after", cursor.next());
        var other = new TickOrder.Wake();
        assertTrue(list.park("after", counts, other));
        assertFalse(cursor.hasNext());
        assertFalse(pass().hasNext());
        wake.wake(true);
        assertEquals(List.of("fire"), drain(pass()));
        other.wake(false);
        assertEquals(list, drain(pass()));
        assertEquals(0L, (long) counts.snapshot().get("resets"));
    }

    @Test public void removalBatchKeepsBothSidesAndCanWakeAShiftedSlotInTheSamePass() {
        var left = new TickOrder.Wake();
        var right = new TickOrder.Wake();
        list.addAll(List.of("left", "gone", "fire", "gone", "writer", "right", "gone"));
        var cursor = pass();
        while (cursor.hasNext()) {
            String name = cursor.next();
            if (name.equals("left")) assertTrue(list.park(name, counts, left));
            if (name.equals("fire")) assertTrue(list.park(name, counts, wake));
            if (name.equals("right")) assertTrue(list.park(name, counts, right));
        }
        cursor = pass();
        for (int index = 0; index < 2; index++) {
            assertEquals("gone", cursor.next());
            cursor.remove();
        }
        assertEquals("writer", cursor.next());
        right.inputChanged();
        assertEquals("right", cursor.next());
        assertTrue(list.park("right", counts, right));
        assertEquals("gone", cursor.next());
        cursor.remove();
        assertFalse(cursor.hasNext());
        list.add("new");
        assertEquals(List.of("left", "fire", "writer", "right", "new"), list);
        assertEquals(List.of("writer", "new"), drain(pass()));
        wake.inputChanged();
        assertEquals(List.of("fire", "writer", "new"), drain(pass()));
        left.inputChanged();
        right.inputChanged();
        assertEquals(list, drain(pass()));
    }

    @Test public void interruptedPassCannotTransferARemovedMachinesTicket() {
        prepare();
        var removed = new TickOrder.Wake();
        var cursor = pass();
        assertTrue(list.park(cursor.next(), counts, removed));
        cursor.remove();
        assertEquals(List.of("after"), drain(pass()));
        removed.inputChanged();
        assertEquals(List.of("after"), drain(pass()));
        wake.inputChanged();
        assertEquals(list, drain(pass()));
    }

    @Test public void unloadMovesEachRemainingTicketOnceEvenAcrossManyRemovals() {
        for (int index = 0; index < 256; index++) list.add("gone");
        for (int index = 0; index < 1024; index++) list.add("quiet");
        var cursor = pass();
        while (cursor.hasNext()) {
            String entry = cursor.next();
            if (entry.equals("quiet")) assertTrue(list.park(entry, counts, new TickOrder.Wake()));
        }
        cursor = pass();
        while (cursor.hasNext()) {
            assertEquals("gone", cursor.next());
            cursor.remove();
        }
        assertFalse(pass().hasNext());
        assertFalse(pass().hasNext());
        assertEquals(1024, list.size());
        assertEquals(1024L, (long) counts.snapshot().get("shifted"));
        assertEquals(3072L, (long) counts.snapshot().get("skipped"));
    }

    @Test public void resetDuringAShiftCannotWakeOrSkipAReplacement() {
        prepare();
        var cursor = pass();
        cursor.next();
        cursor.remove();
        list.set(0, "replacement");
        assertEquals("replacement", cursor.next());
        var replacement = new TickOrder.Wake();
        assertTrue(list.park("replacement", counts, replacement));
        assertEquals(List.of("after"), drain(cursor));
        assertEquals(List.of("after"), drain(pass()));
        cursor = pass();
        assertTrue(list.park(cursor.next(), counts, new TickOrder.Wake()));
        wake.inputChanged();
        assertFalse(pass().hasNext());
        replacement.inputChanged();
        assertEquals(List.of("replacement"), drain(pass()));
        list.remove(0);
        assertEquals(List.of("after"), drain(pass()));
    }

    @Test public void randomizedChurnMatchesAnIndependentAwakeList() {
        var order = new TickOrder<Integer>();
        var tickets = new ArrayList<TickOrder.Wake>();
        var awake = new ArrayList<Boolean>();
        var random = new Random(104729);
        for (int round = 0; round < 200; round++) {
            for (int index = 0; index < (round == 0 ? 1024 : 12); index++) {
                order.add(tickets.size());
                tickets.add(tickets.size() % 3 == 0 ? TickOrder.Wake.onClock() : new TickOrder.Wake());
                awake.add(true);
            }
            var expected = new ArrayList<>(order);
            boolean quiet = round % 4 != 0;
            var cursor = order.pass(counts, () -> true, () -> quiet);
            var reference = expected.iterator();
            while (reference.hasNext()) {
                Integer entry = reference.next();
                if (!awake.get(entry) && (quiet || entry % 3 != 0)) continue;
                assertSame(entry, cursor.next());
                int target = random.nextInt(tickets.size());
                tickets.get(target).inputChanged();
                awake.set(target, true);
                if (random.nextBoolean()) {
                    assertTrue(order.park(entry, counts, tickets.get(entry)));
                    awake.set(entry, false);
                }
                if (random.nextInt(6) == 0) {
                    cursor.remove();
                    reference.remove();
                }
            }
            assertFalse(cursor.hasNext());
            assertEquals(expected, order);
        }
        assertEquals(0L, (long) counts.snapshot().get("resets"));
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
        var cursor = list.pass(counts, () -> enabled[0], () -> true);
        assertEquals("before", cursor.next());
        enabled[0] = false;
        assertEquals(List.of("fire", "after"), drain(cursor));
        assertEquals(list, drain(pass()));
        cursor = pass();
        assertTrue(list.park(cursor.next(), counts, wake));
        assertEquals(list, drain(list.pass(new TickOrder.Counts(), () -> true, () -> true)));
        assertEquals(list, drain(list.pass(null, () -> false, () -> true)));
    }
}
