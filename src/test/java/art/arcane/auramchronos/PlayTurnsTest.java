package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.*;

public class PlayTurnsTest {
    private static final long MILLI = 1_000_000;

    private static int count(int turns, long milliseconds) {
        var watch = new PlayTurns.Watch();
        long now = 1;
        int extra = watch.extra(now);
        for (int turn = 0; turn < turns; turn++) extra += watch.extra(now += milliseconds * MILLI);
        return extra;
    }

    @Test public void aServerOnTimeAddsNothing() { assertEquals(0, count(400, 50)); }

    @Test public void slowTicksCountTheTimeTheyTook() {
        assertEquals(100, count(100, 100));
        assertEquals(50, count(100, 75));
    }

    @Test public void ticksRunBackToBackAfterALateOneAreNotCountedTwice() {
        var watch = new PlayTurns.Watch();
        long now = 1;
        watch.extra(now);
        assertEquals(3, watch.extra(now += 200 * MILLI));
        for (int turn = 0; turn < 3; turn++) assertEquals(0, watch.extra(now += 5 * MILLI));
        assertEquals(0, watch.extra(now += 50 * MILLI));
    }

    @Test public void aFreezeDoesNotFinishEveryBlockAtOnce() { assertEquals(20, count(1, 60_000)); }

    @Test public void aBlockIsTimedByWhenItsPacketsArrived() {
        var watch = new PlayTurns.Watch();
        assertEquals(0, watch.spent(500 * MILLI));
        watch.begin(1_000 * MILLI);
        assertEquals(8, watch.spent(1_400 * MILLI));
        // A little jitter must not cost the player a turn.
        assertEquals(8, watch.spent(1_390 * MILLI));
        assertEquals(7, watch.spent(1_380 * MILLI));
        watch.begin(5_000 * MILLI);
        assertEquals(0, watch.spent(4_000 * MILLI));
    }
}
