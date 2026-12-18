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
    @Test public void rankBeforeChargingCopyBudgetKeepsAreaTurnsAndStableTies() {
        var limits = new Limits(0, 10, 1000, 4, 8, Long.MAX_VALUE);
        var nearby = new Area("overworld", 1, 1);
        var other = new Area("overworld", 9, 1);
        var copies = new ArrayList<Integer>();
        try (var lane = new PredictionLane(limits, 4)) {
            lane.admitDue(List.of(1, 2, 3, 4, 5, 6), index -> switch (index) {
                case 1 -> new Priority(nearby, 12, 0, 19);
                case 2, 3 -> new Priority(nearby, 12, 0, 16);
                case 4 -> new Priority(other, 12, 1, 140);
                case 5 -> new Priority(nearby, 11, 0, 22);
                default -> null;
            }, (index, priority) -> lane.offer(index, 10, priority, 10, value -> value, () -> {
                copies.add(index);
                return index;
            }));
            assertEquals(List.of(5, 4, 2, 3), copies);
            assertEquals(Long.valueOf(1), lane.status().declined().get("copy-budget"));
            assertEquals(5, lane.admissions().dropped());
            assertTrue(lane.admissions().groups().isEmpty());
        }
    }

    @Test public void heldJobsCountTowardsTurnsAndFailedCopiesDoNotBlockFallback() {
        var limits = Limits.defaults(4).withJobs(2).withWorkers(0);
        assertEquals(2, limits.jobs());
        try (var lane = new PredictionLane(limits)) {
            var busy = new Area("nether", 0, 0);
            var quiet = new Area("overworld", 0, 0);
            assertNotNull(lane.offer(0, 10, new Priority(busy, 11, 0, 0), 1, value -> value, () -> 0));
            var calls = new ArrayList<Integer>();
            lane.admitDue(List.of(1, 2, 3), index -> new Priority(index == 1 ? busy : quiet, 11, index == 3 ? 1 : 0, index),
                    (index, priority) -> lane.offer(index, 10, priority, 1, value -> value, () -> {
                        calls.add(index);
                        if (index == 3) throw new IllegalStateException();
                        return index;
                    }));
            assertEquals(List.of(3, 1), calls);
            assertEquals(Long.valueOf(1), lane.status().declined().get("capture"));
            assertEquals(2, lane.status().held());
            assertTrue(lane.admissions().groups().isEmpty());
            assertEquals(0, lane.admissions().dropped());
        }
    }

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
                var priority = index < 4 ? new Priority(area(1).area(), 2, 0, 1) : area(2);
                tickets.add(lane.offer(index, 1, priority, 100, kernel, () -> value));
            }
            assertEquals(2, lane.dispatchGrouped(kernel));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertTrue(lane.retire(1, tickets.get(1)));
            assertTrue(lane.retire(4, tickets.get(4)));
            assertEquals(600, lane.status().bytes());
            assertEquals(6, lane.status().held());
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

    @Test(timeout = 10000) public void expiredBatchesFreeSlotsBeforeTheWorkerCanDrainThem() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var calls = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        Operations.Kernel<Integer, Integer> kernel = value -> {
            calls.add(value);
            return value == 0 ? hold(started, gate) : value;
        };
        try (var lane = new PredictionLane(new Limits(1, 8, 800, 8, 8, Long.MAX_VALUE))) {
            for (int index = 0; index < 8; index++) {
                int value = index;
                lane.offer(index, 1, area(1), 100, kernel, () -> value);
            }
            assertEquals(2, lane.dispatchGrouped(kernel));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            lane.expire(22);
            var state = lane.status();
            assertEquals(8, state.expired());
            assertEquals(1, state.held());
            assertEquals(100, state.bytes());
            assertEquals(0, state.queue());
            var urgent = lane.offer(0, 22, new Priority(area(2).area(), 22, 0, 0), 700, kernel, () -> 42);
            assertNotNull(urgent);
            lane.dispatch();
            gate.countDown();
            while (urgent.ready() == null) Thread.yield();
            assertEquals(List.of(0, 42), List.copyOf(calls));
            assertTrue(lane.consume(0, urgent));
            lane.retire(0, urgent);
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
        } finally { gate.countDown(); }
    }

    @Test(timeout = 10000) public void groupingPreservesCrossChunkPriorityRounds() throws Exception {
        var order = new ArrayList<Integer>();
        var done = new CountDownLatch(6);
        Operations.Kernel<Integer, Integer> kernel = value -> {
            order.add(value);
            done.countDown();
            return value;
        };
        try (var lane = new PredictionLane(new Limits(1, 6, 600, 6, 6, Long.MAX_VALUE))) {
            for (int index : List.of(1, 2, 3, 4, 5, 6)) {
                lane.offer(index, 1, area(index < 5 ? 1 : 2), 100, kernel, () -> index);
            }
            lane.dispatchGrouped(kernel);
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(List.of(1, 5, 2, 6, 3, 4), order);
        }
    }

    @Test(timeout = 10000) public void cancellingBatchHeadYieldsToAnotherChunksFirstTurn() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var done = new CountDownLatch(2);
        var order = new ArrayList<Integer>();
        Operations.Kernel<Integer, Integer> kernel = value -> {
            order.add(value);
            done.countDown();
            return value;
        };
        try (var lane = new PredictionLane(new Limits(1, 4, 400, 4, 4, Long.MAX_VALUE))) {
            lane.offer(0, 1, area(3), 100, value -> hold(started, gate), () -> 0);
            lane.dispatch();
            assertTrue(started.await(3, TimeUnit.SECONDS));
            var head = lane.offer(1, 1, area(1), 100, kernel, () -> 1);
            lane.offer(2, 1, area(1), 100, kernel, () -> 2);
            assertEquals(1, lane.dispatchGrouped(kernel));
            lane.offer(3, 1, area(2), 100, kernel, () -> 3);
            lane.dispatch();
            assertTrue(lane.retire(1, head));
            gate.countDown();
            assertTrue(done.await(3, TimeUnit.SECONDS));
            assertEquals(List.of(3, 2), order);
        } finally { gate.countDown(); }
    }

    @Test(timeout = 10000) public void closeReleasesUnclaimedMembersOfRunningAndQueuedBatches() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var calls = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        Operations.Kernel<Integer, Integer> kernel = value -> {
            calls.add(value);
            return value == 0 ? hold(started, gate) : value;
        };
        var lane = new PredictionLane(new Limits(1, 8, 800, 8, 8, Long.MAX_VALUE));
        try {
            var first = lane.offer(0, 1, area(1), 100, kernel, () -> 0);
            for (int index = 1; index < 8; index++) {
                int value = index;
                lane.offer(index, 1, area(1), 100, kernel, () -> value);
            }
            assertEquals(2, lane.dispatchGrouped(kernel));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            lane.close();
            assertEquals(1, lane.status().held());
            assertEquals(100, lane.status().bytes());
            assertEquals(0, lane.status().queue());
            gate.countDown();
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
            assertNull(first.ready());
            assertEquals(List.of(0), List.copyOf(calls));
        } finally {
            gate.countDown();
            lane.close();
        }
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
