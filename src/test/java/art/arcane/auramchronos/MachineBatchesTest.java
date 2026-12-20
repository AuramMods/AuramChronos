package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Buffered;
import art.arcane.auramchronos.api.Evolution;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class MachineBatchesTest {
    private static final PredictionLane.Area NEAR = new PredictionLane.Area("test", 2, 0);
    private static final PredictionLane.Area FAR = new PredictionLane.Area("test", 42, 0);

    @Test public void consumedInReverseWithStaleFailureAndSaturation() {
        try (var lane = new PredictionLane(PredictionLane.Limits.defaults(0).withJobs(1))) {
            var batches = new MachineBatches(lane);
            var trace = new ArrayList<String>();
            var model = new Evolution<>(10, (amount, from, through) -> amount * (through - from), Integer.class, 80, ignored -> fail());
            var broken = new Evolution<>(10, (amount, from, through) -> { throw new IllegalStateException(); }, Integer.class, 80, ignored -> fail());
            var dropped = batches.stage(FAR, 1, 0, 420, model, 0, 2, () -> true, (reason, timing) -> trace.add(reason));
            var first = batches.stage(NEAR, 1, 0, 2, model, 0, 2, () -> true, (reason, timing) -> trace.add(reason));
            var stale = batches.stage(NEAR, 1, 0, 2, model, 2, 4, () -> false, (reason, timing) -> trace.add(reason));
            var failure = batches.stage(NEAR, 1, 0, 2, broken, 0, 2, () -> true, (reason, timing) -> trace.add(reason));
            var last = batches.stage(NEAR, 1, 0, 2, model, 2, 7, () -> true, (reason, timing) -> trace.add(reason));
            batches.prepare(0);
            lane.dispatch();
            assertEquals(50, last.take());
            assertNull(last.take());
            assertNull(stale.take());
            assertNull(failure.take());
            assertNull(dropped.take());
            assertEquals(20, first.take());
            assertEquals(List.of("accepted", "stale", "failed", "inline", "accepted"), trace);
            assertEquals(0, lane.status().held());
            assertEquals(0, lane.status().bytes());
        }
    }

    @Test public void partialReadCancelsAProjectedSpanAndTheOwnerAppliesOnlyTheRemainder() {
        var spent = new AtomicInteger();
        try (var lane = new PredictionLane(PredictionLane.Limits.defaults(0))) {
            var batches = new MachineBatches(lane);
            var order = new EventOrder<String>() {
                @Override Attempt prepare(String entry, Interval.Handle handle, Evolution<?, ?> evolution, int from, int through) {
                    return batches.stage(NEAR, 1, 0, 0, evolution, from, through, handle::pending, (reason, timing) -> {});
                }
            };
            order.addAll(List.of("early", "cell"));
            var first = order.dispatch(chunk -> true);
            first.forEachRemaining(ignored -> {});
            var enroll = order.dispatch(chunk -> true);
            enroll.next();
            enroll.next();
            var handle = order.schedule(0, new Buffered(100, 10, 100).untilBoundary(spent::addAndGet));
            for (int turn = 1; turn <= 9; turn++) {
                var next = order.dispatch(chunk -> true);
                next.next();
                if (turn == 9) handle.observe();
                assertFalse(next.hasNext());
            }
            assertEquals(80, spent.get());
            batches.prepare(0);
            lane.dispatch();
            order.dispatch(chunk -> false).forEachRemaining(ignored -> {});
            order.dispatch(chunk -> true).forEachRemaining(ignored -> {});
            assertEquals(90, spent.get());
            assertEquals(0L, lane.status().submitted());
            assertEquals(1L, (long) batches.counts().get("interrupted"));
        }
    }
}
