package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class EventOrderTest {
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
