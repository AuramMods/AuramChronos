package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class PredictionLaneTest {
    @Test(timeout = 10000) public void groupedJobsRetireIndependentlyAndReleaseCapacity() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var called = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        Operations.Kernel<Integer, Integer> kernel = input -> {
            called.add(input);
            if (input == 0) return hold(started, gate);
            if (input == 2) throw new IllegalArgumentException();
            return input;
        };
        try (var lane = new PredictionLane(new Limits(1, 8, 800, 8, 8, Long.MAX_VALUE))) {
            var tickets = new ArrayList<Ticket<Integer, Integer>>();
            for (int index = 0; index < 8; index++) {
                int value = index;
                tickets.add(lane.offer(index, 1, area(index < 6 ? 1 : 2), 100, kernel, () -> value));
            }
            assertEquals(3, lane.dispatchGrouped(kernel));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertTrue(lane.retire(1, tickets.get(1)));
            assertTrue(lane.retire(4, tickets.get(4)));
            assertEquals(800, lane.status().bytes());
            assertNull(tickets.get(3).ready());
            gate.countDown();
            while (tickets.get(5).ready() == null || tickets.get(7).ready() == null) Thread.yield();
            assertFalse(called.contains(1));
            assertFalse(called.contains(4));
            assertEquals("kernel-failed", tickets.get(2).ready().failure());
            assertEquals(Integer.valueOf(3), tickets.get(3).ready().value());
            assertTrue(lane.consume(5, tickets.get(5)));
            lane.expire(22);
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
        } finally { gate.countDown(); }
    }

    @Test public void cacheYieldsOnPressure() {
        try (var lane = new PredictionLane(new Limits(0, 2, 200, 10, 1, Long.MAX_VALUE))) {
            var first = lane.offer(1, 1, area(1), 100, value -> value, () -> 1);
            assertTrue(lane.consume(1, first));
            assertTrue(lane.consume(1, first));
            assertNull(lane.offer(2, 1, area(1), 100, value -> value, () -> 2));
            assertFalse(lane.retain(1, first, 41));
            lane.retire(1, first);
            var other = lane.offer(2, 1, area(1), 100, value -> value, () -> 2);
            assertTrue(lane.retain(2, other, 41));
            assertNotNull(lane.offer(3, 1, area(2), 100, value -> value, () -> 3));
            assertNull(lane.offer(4, 1, area(3), 100, value -> value, () -> 4));
            assertFalse(lane.retain(2, other, 61));
            lane.retire(2, other);
            assertNotNull(lane.offer(4, 1, area(3), 100, value -> value, () -> 4));
        }
    }

    @Test(timeout = 5000) public void workersDoNotInheritOwnerContext() {
        var context = new InheritableThreadLocal<String>();
        context.set("owner");
        try (var lane = new PredictionLane(Limits.defaults(1))) {
            var job = lane.offer(1, 1, area(1), 100, input -> context.get() == null, () -> 1);
            lane.dispatch();
            while (job.ready() == null) Thread.yield();
            assertTrue(job.ready().value());
        } finally { context.remove(); }
    }

    @Test public void cacheKeepsTheReservationButNotAnOldSlot() {
        try (var lane = new PredictionLane(Limits.defaults(0))) {
            var job = lane.offer(1, 1, area(1), 100, input -> input, () -> 123);
            assertFalse(lane.retain(2, job, 41));
            assertTrue(lane.retain(1, job, 41));
            assertFalse(lane.retain(1, job, 41));
            assertTrue(job.cached());
            lane.expire(41);
            assertEquals(100, lane.status().bytes());
            lane.expire(42);
            assertEquals(0, lane.status().bytes());
            assertFalse(lane.retain(1, job, 61));
        }
    }
    private static Priority area(int chunk) { return new Priority(new Area("test", chunk, 0), 21, 0, chunk); }
    private static int hold(CountDownLatch entered, CountDownLatch gate) {
        entered.countDown();
        try {
            if (!gate.await(5, TimeUnit.SECONDS)) throw new IllegalStateException();
        } catch (InterruptedException exception) { throw new AssertionError(exception); }
        return 1;
    }

    @Test(timeout = 10000) public void reverseCompletionCancelAndStop() throws Exception {
        var both = new CountDownLatch(2);
        var first = new CountDownLatch(1);
        var second = new CountDownLatch(1);
        var lane = new PredictionLane(new Limits(2, 2, 200, 3, 1, Long.MAX_VALUE));
        var slow = lane.offer(1, 1, area(1), 100, input -> hold(both, first), () -> 1);
        var fast = lane.offer(2, 1, area(2), 100, input -> hold(both, second), () -> 2);
        lane.dispatch();
        assertTrue(both.await(3, TimeUnit.SECONDS));
        assertNull(lane.offer(3, 1, area(3), 50, input -> input, () -> { throw new AssertionError(); }));
        second.countDown();
        while (fast.ready() == null) Thread.yield();
        assertNull(slow.ready());
        assertTrue(lane.retire(2, fast));
        assertFalse(lane.retire(2, fast));
        lane.close();
        assertTrue(lane.status().bytes() >= 100);
        first.countDown();
        while (lane.status().held() != 0) Thread.yield();
        assertNull(slow.ready());
        assertEquals(0, lane.status().bytes());
    }

    @Test public void limitsAndFailures() {
        try (var lane = new PredictionLane(new Limits(0, 3, 100, 3, 1, Long.MAX_VALUE))) {
            assertNull(lane.offer(1, 1, area(1), 1, input -> input, () -> { throw new IllegalArgumentException(); }));
            var job = lane.offer(1, 1, area(1), 80, input -> { throw new IllegalArgumentException(); }, () -> 5);
            assertEquals("kernel-failed", job.ready().failure());
            assertNull(lane.offer(1, 1, area(1), 5, input -> input, () -> 5));
            assertNull(lane.offer(2, 1, area(1), 5, input -> input, () -> 5));
            assertNull(lane.offer(2, 1, area(2), 21, input -> input, () -> 5));
            assertNotNull(lane.offer(2, 1, area(2), 10, input -> input, () -> 5));
            assertNull(lane.offer(3, 1, area(3), 5, input -> input, () -> 5));
            assertEquals(5, lane.status().declined().size());
            lane.expire(22);
            assertEquals(0, lane.status().bytes());
            assertNull(job.ready());
        }
    }

    @Test(timeout = 10000) public void fairDispatchAndDependencyPriority() throws Exception {
        var order = new ArrayList<Integer>();
        var done = new CountDownLatch(4);
        try (var lane = new PredictionLane(new Limits(1, 4, 100, 4, 4, Long.MAX_VALUE))) {
            for (int index : List.of(1, 2, 3, 4)) {
                var priority = index == 4 ? new Priority(area(4).area(), 21, 2, 999) : area(index == 2 ? 1 : index);
                lane.offer(index, 1, priority, 10, value -> {
                    order.add(value);
                    done.countDown();
                    return value;
                }, () -> index);
            }
            lane.dispatch();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(List.of(4, 1, 3, 2), order);
        }
    }
}
