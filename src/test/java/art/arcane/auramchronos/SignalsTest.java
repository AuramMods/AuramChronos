package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SignalsTest {
    @Test public void everyComparatorPairAndMode() {
        for (int front = 0; front < 16; front++) for (int side = 0; side < 16; side++) {
            int difference = Math.max(0, front - side);
            assertEquals(new Signals.Output(difference, difference > 0), Signals.compare(new Signals.Sample(front, side, true)));
            int strength = front >= side ? front : 0;
            assertEquals(new Signals.Output(strength, strength > 0), Signals.compare(new Signals.Sample(front, side, false)));
        }
    }

    @Test public void onlyRisingPowerSchedulesAndEveryBookSlotResynchronizes() {
        assertEquals(Signals.Edge.RISE, Signals.edge(new Signals.Power(false, true)));
        assertEquals(Signals.Edge.FALL, Signals.edge(new Signals.Power(true, false)));
        for (boolean state : new boolean[] {false, true}) assertEquals(Signals.Edge.NONE, Signals.edge(new Signals.Power(state, state)));
        for (int before = 0; before < 64; before++) for (int after = 0; after < 64; after++)
            assertEquals(after, before ^ Signals.changed(new Signals.Books(before, after)));
    }
}
