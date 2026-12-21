package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.*;

public class ConduitsTest {
    @Test public void soundIsStrictAndCannotMaskFramePulse() {
        for (long time = -80; time < 160; time++) {
            var pulse = Conduits.pulse(time);
            assertEquals(time % 40 == 0, pulse.inspect());
            assertEquals(time % 80 == 0, pulse.ambient());
            assertEquals(0, pulse.next() % 40);
            assertTrue(pulse.next() > time && pulse.next() <= time + 40);
            assertEquals(pulse.next(), pulse.deadline(false, time));
            for (int delay = 0; delay <= 100; delay++)
                assertEquals(Math.min(pulse.next(), time + delay + 1), pulse.deadline(true, time + delay));
        }
    }
}
