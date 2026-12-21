package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class EventOrderTest {
    @Test public void publicCounterUsesEligibleSlotsBetweenCalendarEvents() {
        var order = new EventOrder<String>();
        order.addAll(List.of("counter", "reader"));
        var calls = new ArrayList<String>();
        var first = order.dispatch(chunk -> true, 36);
        first.next();
        var ticket = order.schedule(4, new Interval.AtTime(40, () -> calls.add("write")));
        first.forEachRemaining(ignored -> {});
        for (int time = 37; time <= 40; time++) {
            boolean active = time != 38;
            ticket.observe();
            order.dispatch(chunk -> active, time).forEachRemaining(calls::add);
        }
        assertEquals(List.of("write", "reader", "reader", "write", "reader", "counter", "reader"), calls);
        assertFalse(ticket.pending());
        assertEquals(0L, order.counts().get("advancingChunks").longValue());
    }

    @Test public void orderedEffectsDoNotRunOnReadFreezeOrAfterInterruption() {
        var order = new EventOrder<String>();
        order.addAll(List.of("before", "stroke", "after"));
        var calls = new ArrayList<String>();
        var first = order.dispatch(chunk -> true, 1);
        first.next();
        first.next();
        var handle = order.schedule(2, new Interval.Ordered(3, () -> calls.add("push")));
        first.forEachRemaining(ignored -> {});
        order.dispatch(chunk -> false, 2).forEachRemaining(calls::add);
        handle.observe();
        order.dispatch(chunk -> true, 3).forEachRemaining(calls::add);
        handle.observe();
        assertEquals(List.of("before", "after", "before", "push", "after"), calls);
        calls.clear();
        order.dispatch(chunk -> true, 4).forEachRemaining(calls::add);
        order.dispatch(chunk -> true, 5).forEachRemaining(calls::add);
        assertEquals(List.of("before", "push", "after", "before", "stroke", "after"), calls);
        assertFalse(handle.pending());
        var next = order.dispatch(chunk -> true, 6);
        next.next();
        next.next();
        order.schedule(2, new Interval.Ordered(8, () -> fail("released effect"))).invalidate();
        next.forEachRemaining(ignored -> {});
        order.dispatch(chunk -> true, 7).forEachRemaining(ignored -> {});
        assertEquals(0L, order.counts().get("elapsed").longValue());
    }

    @Test public void countersWithoutDeadlinesEarnOnlyEligibleTurnsAndSettleOnce() {
        var order = new EventOrder<String>();
        order.addAll(List.of("early", "silent", "late"));
        var earned = new ArrayList<Long>();
        var first = order.dispatch(chunk -> true, 10);
        first.next();
        first.next();
        var handle = order.schedule(7, Interval.untilChange(earned::add));
        first.forEachRemaining(ignored -> {});
        for (int turn = 1; turn <= 100; turn++) {
            boolean eligible = turn % 2 == 0;
            order.dispatch(chunk -> eligible, 10 + turn).forEachRemaining(name -> assertNotEquals("silent", name));
        }
        assertTrue(earned.isEmpty());
        var next = order.dispatch(chunk -> true, 1000);
        assertEquals("early", next.next());
        handle.observe();
        handle.observe();
        assertEquals(List.of(50L), earned);
        assertEquals("late", next.next());
        handle.invalidate();
        assertEquals(List.of(50L, 1L), earned);
        assertEquals(0L, order.counts().get("advancingChunks").longValue());
    }

    @Test public void earlierOfCalendarAndEligibleTimeReleasesBothIndexesExactlyOnce() {
        for (int deadline : List.of(2, 3, 30)) {
            var order = new EventOrder<String>();
            order.add("brew");
            order.dispatch(chunk -> true, 100).next();
            var earned = new AtomicInteger();
            var releases = new AtomicInteger();
            var handle = order.schedule(7, new Interval.Earlier(new Interval.Running(deadline, earned::addAndGet), 104));
            handle.onRelease(releases::incrementAndGet);
            assertFalse(order.dispatch(chunk -> false, 101).hasNext());
            assertFalse(order.dispatch(chunk -> true, 102).hasNext());
            assertEquals(deadline == 2, order.dispatch(chunk -> true, 103).hasNext());
            assertEquals("brew", order.dispatch(chunk -> true, 104).next());
            assertEquals(Math.min(2, deadline - 1), earned.get());
            assertEquals(1, releases.get());
            assertEquals(1L, order.counts().get("transitions").longValue());
            assertEquals(0L, order.counts().get("advancingChunks").longValue());
            order.schedule(7, Interval.Rest.UNTIL_INPUT);
            assertFalse(order.dispatch(chunk -> true, 500).hasNext());
        }
    }

    @Test public void releaseCanWakePeersAtSameDeadlineAndInOtherChunks() {
        var order = new EventOrder<String>();
        order.addAll(List.of("source", "peer", "remote", "calendar", "second calendar"));
        var released = new ArrayList<String>();
        var elapsed = new AtomicInteger();
        var handles = new ArrayList<Interval.Handle>();
        order.dispatch(chunk -> true, 10).forEachRemaining(name -> {
            var interval = name.contains("calendar") ? new Interval.AtTime(12)
                    : Interval.after(name.equals("remote") ? 30 : 2, elapsed::addAndGet);
            var handle = order.schedule(name.equals("remote") ? 2 : 1, interval);
            handles.add(handle);
            handle.onRelease(() -> released.add(name));
        });
        handles.get(0).onRelease(handles.get(1)::invalidate);
        handles.get(0).onRelease(handles.get(2)::invalidate);
        handles.get(3).onRelease(handles.get(4)::invalidate);
        assertFalse(order.dispatch(chunk -> true, 11).hasNext());
        var results = new ArrayList<String>();
        order.dispatch(chunk -> true, 12).forEachRemaining(results::add);
        assertEquals(order, results);
        assertEquals(5, released.size());
        assertEquals(3, elapsed.get());
        assertEquals(0L, order.counts().get("scheduled").longValue());
    }

    @Test public void iteratorRemovalAndNewPendingEntriesPreserveDormantOrder() {
        var order = new EventOrder<String>();
        order.addAll(List.of("remove", "waiting", "host"));
        var initial = order.dispatch(chunk -> true);
        assertEquals("remove", initial.next());
        initial.remove();
        assertEquals("waiting", initial.next());
        var ticket = order.schedule(0, Interval.Rest.UNTIL_INPUT);
        assertEquals("host", initial.next());
        assertFalse(initial.hasNext());
        order.add("pending");
        var visits = new ArrayList<String>();
        order.dispatch(chunk -> true).forEachRemaining(visits::add);
        assertEquals(List.of("host", "pending"), visits);
        ticket.invalidate();
        visits.clear();
        order.dispatch(chunk -> true).forEachRemaining(visits::add);
        assertEquals(List.of("waiting", "host", "pending"), visits);
    }

    @Test public void sharedInputsWakeAllWaitersOnceAndReleaseTheClock() {
        var changes = new art.arcane.auramchronos.api.Inputs.Changes();
        var order = new EventOrder<String>();
        order.addAll(List.of("left", "right"));
        var first = order.dispatch(chunk -> true, 50);
        var stamps = new ArrayList<Long>();
        while (first.hasNext()) {
            first.next();
            var handle = order.schedule(7, new Interval.Waiting(stamps::add));
            changes.watch(handle);
            changes.watch(handle);
        }
        assertFalse(order.dispatch(chunk -> true, 51).hasNext());
        assertFalse(order.dispatch(chunk -> false, 52).hasNext());
        changes.publish();
        changes.publish();
        assertEquals(List.of(51L, 51L), stamps);
        assertEquals(0L, order.counts().get("advancingChunks").longValue());
        var next = new ArrayList<String>();
        order.dispatch(chunk -> true, 53).forEachRemaining(next::add);
        assertEquals(List.of("left", "right"), next);
    }

    @Test public void timedReadsUsePreviousEligibleInstantBeforeTheirSlot() {
        var order = new EventOrder<String>();
        order.addAll(List.of("early", "hopper", "late"));
        var first = order.dispatch(chunk -> true, 10);
        first.next();
        first.next();
        var stamps = new ArrayList<Long>();
        var handle = order.schedule(5, new Interval.Running(4, ignored -> {}, stamps::add));
        first.next();
        order.dispatch(chunk -> true, 11).forEachRemaining(ignored -> {});
        order.dispatch(chunk -> false, 12).forEachRemaining(ignored -> {});
        var resumed = order.dispatch(chunk -> true, 41);
        resumed.next();
        handle.observe();
        resumed.next();
        handle.observe();
        order.dispatch(chunk -> true, 41).forEachRemaining(ignored -> {});
        order.dispatch(chunk -> true, 99).forEachRemaining(ignored -> {});
        assertEquals(List.of(11L, 41L, 41L), stamps);
    }

    @Test public void requiredServiceKeepsOrderAndStopsOnItsBoundaryOrWake() {
        var order = new EventOrder<String>();
        order.addAll(List.of("before", "machine", "after"));
        var first = order.dispatch(chunk -> true);
        first.next();
        first.next();
        var trace = new ArrayList<String>();
        var ticket = order.schedule(4, Interval.after(3, turns -> trace.add("delta=" + turns)));
        ticket.eachTurn(() -> trace.add("vapor"));
        first.next();
        order.dispatch(chunk -> false).forEachRemaining(trace::add);
        for (int turn = 0; turn < 3; turn++) order.dispatch(chunk -> true).forEachRemaining(trace::add);
        assertEquals(List.of("before", "after", "before", "vapor", "after", "before", "vapor", "after",
                "delta=2", "before", "machine", "after"), trace);
        var next = order.dispatch(chunk -> true);
        next.next();
        next.next();
        var another = order.schedule(4, Interval.after(100, ignored -> {}));
        another.eachTurn(another::invalidate);
        next.next();
        trace.clear();
        order.dispatch(chunk -> true).forEachRemaining(trace::add);
        order.dispatch(chunk -> true).forEachRemaining(trace::add);
        assertEquals(List.of("before", "after", "before", "machine", "after"), trace);
        assertEquals(3L, (long) order.counts().get("services"));
    }

    @Test public void calendarFollowsWorldTimeRatherThanCountingEligibleTurns() {
        var order = new EventOrder<String>();
        order.add("sensor");
        var first = order.dispatch(chunk -> true, 38);
        first.next();
        order.schedule(3, new Interval.AtTime(40));
        assertFalse(order.dispatch(chunk -> false, 39).hasNext());
        assertEquals("sensor", order.dispatch(chunk -> false, 40).next());
        var event = order.schedule(3, new Interval.AtTime(60));
        assertEquals("sensor", order.dispatch(chunk -> true, 10).next());
        assertFalse(event.pending());
        order.schedule(3, new Interval.AtTime(20)).invalidate();
        assertEquals("sensor", order.dispatch(chunk -> true, 11).next());
        assertEquals(0L, (long) order.counts().get("clockChecks"));
    }

    @Test public void emptyBaseHasNoClockAndNoIteratorVisits() {
        var order = new EventOrder<Integer>();
        for (int index = 0; index < 4096; index++) order.add(index);
        var tickets = new ArrayList<Interval.Handle>();
        order.dispatch(chunk -> true).forEachRemaining(index -> tickets.add(order.schedule(index, Interval.Rest.UNTIL_INPUT)));
        for (int turn = 0; turn < 100; turn++) assertFalse(order.dispatch(chunk -> { throw new AssertionError(); }).hasNext());
        assertEquals(4096L, (long) order.counts().get("visits"));
        assertEquals(4096, order.size());
        tickets.get(4000).invalidate();
        tickets.get(9).invalidate();
        var next = order.dispatch(chunk -> true);
        assertEquals(9, (int) next.next());
        next.remove();
        assertEquals(4000, (int) next.next());
        assertFalse(next.hasNext());
        assertEquals(4095, order.size());
    }

    @Test public void intervalsStopBeforeBoundaryAndOnlyCountAuthorizedPasses() {
        var order = new EventOrder<String>();
        order.add("stand");
        var deltas = new ArrayList<Integer>();
        var first = order.dispatch(chunk -> true);
        first.next();
        var token = order.schedule(7, Interval.after(400, deltas::add));
        assertFalse(first.hasNext());
        for (int turn = 0; turn < 100; turn++) assertFalse(order.dispatch(chunk -> chunk == 7).hasNext());
        for (int turn = 0; turn < 13; turn++) assertFalse(order.dispatch(chunk -> false).hasNext());
        token.observe();
        token.observe();
        assertEquals(List.of(100), deltas);
        for (int turn = 101; turn < 400; turn++) assertFalse(order.dispatch(chunk -> true).hasNext());
        var due = order.dispatch(chunk -> true);
        assertEquals(List.of(100, 299), deltas);
        assertEquals("stand", due.next());
        assertFalse(due.hasNext());
        assertFalse(token.pending());
        assertEquals(0L, (long) order.counts().get("advancingChunks"));
    }

    @Test public void wakeAndObserveRespectSamePassOrderAndDoNotRewind() {
        var order = new EventOrder<String>();
        order.addAll(List.of("before", "machine", "after"));
        var progress = new AtomicInteger(170);
        var first = order.dispatch(chunk -> true);
        first.next();
        first.next();
        var token = order.schedule(3, Interval.after(30, progress::addAndGet));
        first.next();
        for (int step = 1; step < 12; step++) order.dispatch(chunk -> true).forEachRemaining(ignored -> {});
        var turn = order.dispatch(chunk -> true);
        assertEquals("before", turn.next());
        token.observe();
        assertEquals(181, progress.get());
        assertEquals("after", turn.next());
        token.invalidate();
        assertEquals(182, progress.get());
        assertFalse(turn.hasNext());
        var next = order.dispatch(chunk -> true);
        next.next();
        assertEquals("machine", next.next());
        var again = order.schedule(3, Interval.after(18, progress::addAndGet));
        next.next();
        var early = order.dispatch(chunk -> true);
        early.next();
        again.invalidate();
        assertEquals(182, progress.get());
        assertEquals("machine", early.next());
        assertEquals("after", early.next());
    }

    @Test public void replacementAndResetRetireEachSubscriptionOnce() {
        var order = new EventOrder<String>();
        order.addAll(List.of("old", "other"));
        var count = new AtomicInteger();
        order.dispatch(chunk -> true).forEachRemaining(value -> order.schedule(1, Interval.after(3, ignored -> {}))
                .onRelease(count::incrementAndGet));
        order.set(0, "new");
        assertEquals(1, count.get());
        order.reset();
        order.reset();
        assertEquals(2, count.get());
        assertEquals("new", order.dispatch(chunk -> true).next());
    }
}
