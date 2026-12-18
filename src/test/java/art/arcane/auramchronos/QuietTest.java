package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Quiet;
import org.junit.Test;

import java.util.Random;

import static art.arcane.auramchronos.api.Quiet.*;
import static org.junit.Assert.*;

public class QuietTest {
    @Test public void countdownStopsBeforeTransfer() {
        assertEquals(new Countdown(100, 0, 500), countdown(new Cooldown(8, true, 100, 500)));
        assertEquals(new Countdown(7, 1, 500), countdown(new Cooldown(8, false, 100, 500)));
        assertEquals(0, countdown(new Cooldown(1, false, 1, 500)).steps());
        assertEquals(0, countdown(new Cooldown(-1, true, 1, 500)).remaining());
    }
    @Test public void everyInterruption() {
        var random = new Random(104729);
        for (int trial = 0; trial < 10000; trial++) {
            int duration = 1 + random.nextInt(400), progress = random.nextInt(duration);
            int burn = 1 + random.nextInt(400), cap = random.nextInt(300);
            int elapsed = random.nextInt(500), steps = 0;
            while (steps < cap && steps < elapsed && burn - steps > 1 && progress + steps + 1 < duration) steps++;
            var result = Quiet.advance(new Recipe(burn, progress, duration, elapsed, cap, true));
            assertEquals(steps, result.steps());
            assertEquals(burn - steps, result.burn());
            assertEquals(progress + steps, result.progress());
        }
        assertEquals(new Delta(100, 1499, 101, Boundary.ELAPSED), advance(new Recipe(1599, 1, 200, 100, 128, true)));
        assertEquals(Boundary.COMPLETE, advance(new Recipe(10, 99, 100, 1, 1, true)).stop());
        assertEquals(Boundary.FUEL, advance(new Recipe(1, 0, 100, 1, 1, true)).stop());
        assertEquals(Boundary.BOTH, advance(new Recipe(100, 0, 100, 100, 100, true)).stop());
        assertEquals(Boundary.UNSUPPORTED, advance(new Recipe(500, 0, 100, 100, 100, false)).stop());
    }

    @Test public void cadenceUsesActualCallTime() {
        for (long time : new long[]{19, 19, 20, 20, 21, 60, 61, 0, -20, Long.MAX_VALUE}) {
            assertEquals(time % 20 != 0, DAYLIGHT.behavior().compute(time).booleanValue());
        }
    }
}
