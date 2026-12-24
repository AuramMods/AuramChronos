package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Buffered;
import art.arcane.auramchronos.api.Interval;
import org.junit.Test;

import static org.junit.Assert.*;

public class BufferedTest {
    @Test public void aRateChangeOnlyAffectsWorkAfterTheObservation() {
        var debits = new java.util.ArrayList<Integer>();
        var first = (Interval.Running) new Buffered(1600, 20, 321).untilBoundary(debits::add);
        assertEquals(16, first.deadline());
        first.advance().apply(0, 3);
        first.advance().apply(3, 8);
        var faster = (Interval.Running) new Buffered(1440, 80, 161).untilBoundary(debits::add);
        assertEquals(2, faster.deadline());
        faster.advance().apply(0, 1);
        assertEquals(java.util.List.of(60, 100, 80), debits);
        assertThrows(IllegalArgumentException.class, () -> faster.advance().apply(1, 2));
        assertEquals(Interval.Rest.NEXT_TURN, new Buffered(1360, 80, 81).untilBoundary(debits::add));
        assertEquals(ThermalStep.EXHAUST, ThermalStep.next(new ThermalStep.State(true, true, true, true, new Buffered(1360, 80, 81))));
    }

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
        assertEquals(ThermalStep.FINISH, ThermalStep.next(new ThermalStep.State(true, false, false, false, run)));
        assertEquals(ThermalStep.EXHAUST, ThermalStep.next(new ThermalStep.State(true, false, false, false, new Buffered(11, 10, 19))));
        assertEquals(ThermalStep.WAIT, ThermalStep.next(new ThermalStep.State(false, false, true, true, run)));
        assertEquals(ThermalStep.IMPORT_AND_CHECK, ThermalStep.next(new ThermalStep.State(false, true, true, true, run)));
    }
}
