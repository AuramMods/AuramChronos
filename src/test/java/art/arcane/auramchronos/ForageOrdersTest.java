package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DistanceOrder;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static art.arcane.auramchronos.api.DistanceOrder.*;
import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class ForageOrdersTest {
    @Test public void sharedMovementNeverChangesAnAlreadyDetachedOrder() {
        var first = new Point(10, 0, 0, 0);
        var second = new Point(11, 1, 0, 0);
        var original = new Input(first, List.of(new Point(1, 0, 0, 0), new Point(2, 2, 0, 0)));
        var cloud = new ForageOrders.Cloud(original);
        var pending = cloud.forObserver(second);
        assertSame(original.candidates(), pending.candidates());
        var moved = new Input(first, List.of(new Point(1, 3, 0, 0), new Point(2, 2, 0, 0)));
        assertTrue(cloud.refresh(moved));
        assertEquals(0, new DistanceOrder().compute(pending).index(0));
        assertEquals(1, new DistanceOrder().compute(cloud.forObserver(second)).index(0));
        assertFalse(cloud.refresh(new Input(first, List.of(new Point(4, 3, 0, 0), new Point(2, 2, 0, 0)))));
        assertFalse(cloud.refresh(new Input(first, List.of(new Point(2, 2, 0, 0), new Point(1, 3, 0, 0)))));
        assertFalse(cloud.refresh(new Input(first, List.of())));
        assertSame(moved.candidates(), cloud.forObserver(second).candidates());
    }

    @Test public void refreshedOriginUsesDetachedPointsAndKeepsTiesStable() {
        var random = new Random(104729);
        var source = new ArrayList<Point>();
        for (int index = 0; index < 2048; index++) source.add(new Point(index, random.nextInt(13), 0, random.nextInt(13)));
        var first = new Input(new Point(3000, 0, 0, 0), source);
        source.clear();
        for (int step = 0; step < 20; step++) {
            var origin = new Point(3000, step * .5, 0, step);
            var input = new Input(origin, first.candidates());
            Order order = new DistanceOrder().compute(input);
            List<Integer> nativeOrder = IntStream.range(0, 2048).boxed().sorted(Comparator.comparingDouble(index -> {
                Point point = input.candidates().get(index);
                double horizontal = point.x() - origin.x(), vertical = point.z() - origin.z();
                return horizontal * horizontal + vertical * vertical;
            })).toList();
            for (int rank = 0; rank < 2048; rank++) assertEquals((int) nativeOrder.get(rank), order.index(rank));
        }
    }

    @Test public void answersBelongToOneExactFutureScan() {
        var area = new Area("here", 0, 0);
        var observer = new Point(40, 1, 2, 3);
        var input = new Input(observer, List.of(new Point(2, 0, 0, 0)));
        try (var lane = new PredictionLane(Limits.defaults(0))) {
            var job = lane.offer(40L, 20, new Priority(area, 21, 0, 0), 2048, new DistanceOrder(), () -> input);
            var answer = job.ready();
            assertNull(ForageOrders.miss(job, answer, 21, area, observer, true));
            assertEquals("unexpected-slot", ForageOrders.miss(job, answer, 20, area, observer, true));
            assertEquals("moved", ForageOrders.miss(job, answer, 21, new Area("there", 0, 0), observer, true));
            assertEquals("moved", ForageOrders.miss(job, answer, 21, area, new Point(41, 1, 2, 3), true));
            assertEquals("moved", ForageOrders.miss(job, answer, 21, area, new Point(40, 1.001, 2, 3), true));
            assertEquals("stale", ForageOrders.miss(job, answer, 21, area, observer, false));
            assertEquals("late", ForageOrders.miss(job, null, 21, area, observer, true));
            assertEquals("failed", ForageOrders.miss(job, new Answer<>(null, answer.timing(), "failed"), 21, area, observer, true));
            assertTrue(lane.retire(40L, job));
            assertNull(job.ready());
            assertEquals(0, lane.status().bytes());
        }
    }
}
