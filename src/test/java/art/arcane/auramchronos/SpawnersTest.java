package art.arcane.auramchronos;

import org.junit.Test;

import static art.arcane.auramchronos.Spawners.Action.*;
import static org.junit.Assert.assertEquals;

public class SpawnersTest {
    @Test public void proximityAndPowerMustBothHoldEvenOnLaunchTurn() {
        for (int delay : new int[]{-1, 0, 1, 36}) {
            assertEquals(SLEEP, Spawners.decide(new Spawners.State(delay, false, true, false)));
            assertEquals(SLEEP, Spawners.decide(new Spawners.State(delay, true, false, false)));
            assertEquals(delay > 0 ? COUNT : ATTEMPT, Spawners.decide(new Spawners.State(delay, true, true, false)));
        }
    }

    @Test public void paidActivationRunsBeforeRedstoneAndNeverTwiceOnLaunch() {
        assertEquals(IMBUE, Spawners.decide(new Spawners.State(4, false, false, true)));
        assertEquals(ATTEMPT, Spawners.decide(new Spawners.State(0, false, true, true)));
    }
}
