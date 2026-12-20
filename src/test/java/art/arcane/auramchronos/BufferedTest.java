package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Buffered;
import org.junit.Test;

import static org.junit.Assert.*;

public class BufferedTest {
    @Test public void reservationsEndBeforeStarvationOrFinalEffect() {
        var run = new Buffered(101, 10, 100);
        assertEquals(10, run.boundary());
        assertEquals(30, run.spend(3));
        assertEquals(40, run.spend(4));
        assertThrows(IllegalArgumentException.class, () -> run.spend(10));
        assertEquals(3, new Buffered(21, 10, 50).boundary());
        assertEquals(1, new Buffered(100, 10, 9).boundary());
        assertEquals(1, new Buffered(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE).boundary());
    }

    @Test public void completedWorkPrecedesEmptyBuffer() {
        var run = new Buffered(10, 10, 10);
        assertEquals(Thermal.Event.FINISH, Thermal.event(new Thermal.State(true, false, false, false, run)));
        assertEquals(Thermal.Event.EXHAUST, Thermal.event(new Thermal.State(true, false, false, false, new Buffered(11, 10, 19))));
        assertEquals(Thermal.Event.WAIT, Thermal.event(new Thermal.State(false, false, true, true, run)));
        assertEquals(Thermal.Event.IMPORT_AND_CHECK, Thermal.event(new Thermal.State(false, true, true, true, run)));
    }
}
