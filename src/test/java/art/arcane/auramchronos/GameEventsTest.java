package art.arcane.auramchronos;

import org.junit.Test;

import static art.arcane.auramchronos.GameEvents.*;
import static org.junit.Assert.assertEquals;

public class GameEventsTest {
    @Test public void contactEdgesEmitSignalsOnlyOnChanges() {
        assertEquals(Pulse.REST, pulse(new Contact(false, false)));
        assertEquals(Pulse.PRESS, pulse(new Contact(false, true)));
        assertEquals(Pulse.HOLD, pulse(new Contact(true, true)));
        assertEquals(Pulse.RELEASE, pulse(new Contact(true, false)));
    }

    @Test public void mergeRetainsUnacceptedRemainder() {
        assertEquals(new Merge(64, 4), combine(new Stacks(60, 128, 12)));
        assertEquals(new Merge(16, 1), combine(new Stacks(15, 16, 4)));
        assertEquals(new Merge(9, 3), combine(new Stacks(6, 64, 3)));
    }
}
