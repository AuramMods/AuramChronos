package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class HivesTest {
    private record Clock(int age, int minimum) implements Hives.Bee {
        public int auramchronos$age() { return age; }
        public int auramchronos$minimum() { return minimum; }
        public void auramchronos$advance(int turns) { fail(); }
    }

    @Test public void firstMatureOccupantWaitsForStrictBoundaryAndClearExit() {
        assertEquals(-1, Hives.remaining(List.of()));
        assertEquals(1, Hives.remaining(List.of(new Clock(2000, 2400), new Clock(600, 600))));
        assertEquals(0, Hives.remaining(List.of(new Clock(2401, 2400), new Clock(599, 600))));
        assertEquals(Integer.MAX_VALUE - 1, Hives.remaining(List.of(new Clock(Integer.MIN_VALUE, Integer.MAX_VALUE))));
        assertEquals(Hives.Step.AGE, new Hives.State(0, Hives.Barrier.SKY).step());
        assertEquals(Hives.Step.AGE, new Hives.State(0, Hives.Barrier.EXIT).step());
        assertEquals(Hives.Step.RELEASE, new Hives.State(0, Hives.Barrier.NONE).step());
    }

    @Test public void blockedClocksProjectOnReadWithoutReplayingSound() {
        var order = new EventOrder<String>();
        order.add("hive");
        order.dispatch(chunk -> true).next();
        var age = new AtomicInteger();
        var draws = new AtomicInteger();
        var handle = order.schedule(4, Interval.untilChange(turns -> age.addAndGet((int) turns)));
        handle.eachTurn(draws::incrementAndGet);
        for (int turn = 0; turn < 105; turn++) {
            boolean active = turn >= 5;
            assertFalse(order.dispatch(chunk -> active).hasNext());
        }
        assertEquals(0, age.get());
        handle.observe();
        handle.invalidate();
        assertEquals(100, age.get());
        assertEquals(100, draws.get());
        assertEquals("hive", order.dispatch(chunk -> true).next());
    }
}
