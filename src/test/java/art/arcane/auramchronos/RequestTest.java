package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class RequestTest {
    private static final Source FACTORY = new Source("FACTORY", Purpose.LIVE), MOB = new Source("MOB", Purpose.PLAY);
    private static final long AMPLE = 1_000_000_000;

    private static PredictionLane lane(int workers) { return new PredictionLane(Limits.defaults(workers)); }

    private static Priority at(Source source, double distance) {
        return new Priority(new Area("test", 0, 0), 0, 0, distance, source);
    }

    private static int until(PredictionLane lane, int tick, BooleanSupplier done) {
        while (!done.getAsBoolean()) {
            lane.land(++tick, AMPLE);
            lane.dispatch();
            Thread.yield();
        }
        return tick;
    }

    private static void block(CountDownLatch gate) {
        try {
            if (!gate.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("gate");
        } catch (InterruptedException problem) {
            throw new IllegalStateException(problem);
        }
    }

    @Test(timeout = 10000) public void playAnswersWhileEveryFactorySeatIsHeld() {
        var gate = new CountDownLatch(1);
        try (var lane = lane(4)) {
            var made = new AtomicInteger();
            for (int machine = 0; machine < 400; machine++) lane.request(at(FACTORY, 0), 1, input -> {
                block(gate);
                return input;
            }, () -> 1, answer -> made.incrementAndGet());
            lane.dispatch();
            var routes = new ArrayList<Integer>();
            lane.request(at(MOB, 4), 1, input -> input * 2, () -> 21, answer -> routes.add(answer.value()));
            int tick = until(lane, 1, () -> !routes.isEmpty());
            assertEquals(List.of(42), routes);
            assertEquals(0, made.get());
            gate.countDown();
            until(lane, tick, () -> made.get() == 400);
            assertEquals(0, lane.backlog().waiting() + lane.backlog().out());
        }
    }

    @Test(timeout = 10000) public void anOldAnswerStillLandsAndTheQueueStaysShort() {
        var gate = new CountDownLatch(1);
        var captured = new AtomicInteger();
        try (var lane = lane(2)) {
            var landed = new ArrayList<Integer>();
            for (int index = 0; index < 5000; index++) {
                int id = index;
                lane.request(at(FACTORY, 0), 1, input -> {
                    block(gate);
                    return input;
                }, () -> {
                    captured.incrementAndGet();
                    return id;
                }, answer -> landed.add(answer.value()));
            }
            for (int tick = 2; tick < 200; tick++) {
                lane.land(tick, AMPLE);
                lane.dispatch();
                lane.expire(tick);
            }
            // Only enough work for a couple of turns is copied. The rest waits as a note and reads its inputs later.
            assertTrue("copied " + captured, captured.get() <= 64 * 16);
            assertEquals(5000, lane.backlog().waiting() + lane.backlog().out());
            assertEquals(198, lane.backlog().oldest());
            gate.countDown();
            until(lane, 200, () -> landed.size() == 5000);
            for (int index = 0; index < 5000; index++) assertEquals(index, (int) landed.get(index));
        }
    }

    @Test(timeout = 10000) public void distantWorkWaitsABoundedTime() {
        var order = new ConcurrentLinkedQueue<Integer>();
        try (var lane = new PredictionLane(new Limits(1, 256, 1 << 20, 64, 64, Long.MAX_VALUE))) {
            lane.request(at(FACTORY, Double.POSITIVE_INFINITY), 1, input -> order.add(input) ? input : null, () -> -1, answer -> {});
            for (int tick = 2; tick < 40; tick++) {
                int id = tick;
                lane.request(at(FACTORY, 0), tick, input -> order.add(input) ? input : null, () -> id, answer -> {});
            }
            until(lane, 40, () -> order.size() == 39);
            assertEquals(20, List.copyOf(order).indexOf(-1), 1);
        }
    }

    @Test(timeout = 10000) public void cancelledQuestionsNeverLand() {
        var gate = new CountDownLatch(1);
        try (var lane = lane(2)) {
            var landed = new ArrayList<Integer>();
            var first = lane.request(at(FACTORY, 0), 1, input -> {
                block(gate);
                return input;
            }, () -> 1, answer -> landed.add(answer.value()));
            lane.dispatch();
            var second = lane.<Integer, Integer>request(at(FACTORY, 0), 1, input -> input, () -> { throw new AssertionError("read after cancel"); },
                    answer -> landed.add(answer.value()));
            first.cancel();
            second.cancel();
            assertFalse(first.pending());
            var replacement = lane.request(at(FACTORY, 0), 2, input -> input, () -> 3, answer -> landed.add(answer.value()));
            gate.countDown();
            until(lane, 2, () -> !replacement.pending());
            assertEquals(List.of(3), landed);
            assertEquals(2, lane.backlog().costs().get("FACTORY").cancelled());
        }
    }

    @Test(timeout = 10000) public void backlogDrainsInOrderWithoutABurst() throws Exception {
        try (var lane = lane(8)) {
            var landed = new ArrayList<Integer>();
            var finished = new CountDownLatch(600);
            for (int index = 0; index < 600; index++) {
                int id = index;
                lane.request(at(FACTORY, 0), 1, input -> {
                    finished.countDown();
                    return input;
                }, () -> id, answer -> {
                    landed.add(answer.value());
                    lane.applied(FACTORY, 20_000);
                });
            }
            int tick = 1;
            while (finished.getCount() > 0) {
                lane.land(++tick, 1);
                lane.dispatch();
                Thread.sleep(1);
            }
            for (int turn = 0; turn < 200; turn++) lane.land(++tick, 200_000);
            int before = landed.size();
            lane.land(++tick, 200_000);
            assertTrue("landed " + (landed.size() - before), landed.size() - before <= 20);
            until(lane, tick, () -> landed.size() == 600);
        }
    }

    @Test(timeout = 10000) public void failuresAndClosingReachTheAsker() {
        var reasons = new ArrayList<String>();
        var gate = new CountDownLatch(1);
        var lane = lane(3);
        lane.request(at(FACTORY, 0), 1, input -> { throw new IllegalArgumentException("broken"); }, () -> 1, answer -> reasons.add(answer.failure()));
        lane.request(at(FACTORY, 0), 1, input -> null, () -> 1, answer -> reasons.add(answer.failure()));
        lane.<Integer, Integer>request(at(MOB, 0), 1, input -> 1, () -> { throw new IllegalStateException("gone"); }, answer -> reasons.add(answer.failure()));
        until(lane, 1, () -> reasons.size() == 3);
        assertEquals(java.util.Set.of("kernel-failed", "empty-result", "capture-failed"), java.util.Set.copyOf(reasons));
        lane.request(at(MOB, 0), 9, input -> {
            block(gate);
            return input;
        }, () -> 1, answer -> reasons.add(answer.failure()));
        lane.request(at(FACTORY, 0), 9, input -> input, () -> 1, answer -> reasons.add(answer.failure()));
        lane.close();
        gate.countDown();
        assertEquals(List.of("closed", "closed"), reasons.subList(3, 5));
    }

    @Test(timeout = 20000) public void moreWorkersFinishMoreHeldWork() {
        assertTrue(finished(8) >= 4 * finished(2));
    }

    private static int finished(int workers) {
        try (var lane = lane(workers)) {
            var made = new AtomicInteger();
            for (int index = 0; index < 20000; index++) lane.request(at(FACTORY, 0), 1, input -> {
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
                return input;
            }, () -> 1, answer -> made.incrementAndGet());
            long end = System.nanoTime() + 1_500_000_000L;
            for (int tick = 2; System.nanoTime() < end; tick++) {
                lane.land(tick, AMPLE);
                lane.dispatch();
                java.util.concurrent.locks.LockSupport.parkNanos(2_000_000);
            }
            return made.get();
        }
    }
}
