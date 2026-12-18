package art.arcane.auramchronos;

import org.junit.Test;

import static art.arcane.auramchronos.IdleTickers.State.*;
import static org.junit.Assert.*;

public class IdleTickersTest {
    @Test public void coolingNeverSleepsWithOutstandingProgress() {
        assertEquals(UNSUPPORTED, IdleTickers.cooling(new int[3]));
        assertEquals(UNSUPPORTED, IdleTickers.cooling(new int[5]));
        int[] progress = new int[4];
        for (int slot = 0; slot < progress.length; slot++) {
            for (int value : new int[] {-1, 1, 2, 40, Integer.MAX_VALUE}) {
                progress[slot] = value;
                assertEquals(COOLING, IdleTickers.cooling(progress));
            }
            progress[slot] = 0;
            assertEquals(QUIET, IdleTickers.cooling(progress));
        }
    }

    @Test public void activeStandKeepsHooksBeforeBottleReads() {
        MachineReads.Bottles unreadable = () -> { throw new AssertionError("Early read"); };
        for (int remaining : new int[] {-1, 1, 400})
            assertEquals(BREWING, IdleTickers.brewing(remaining, 20, true, unreadable));
        for (int fuel : new int[] {-1, 0, 1, 19, 21})
            assertEquals(FUEL, IdleTickers.brewing(0, fuel, true, unreadable));
        assertEquals(INPUT, IdleTickers.brewing(0, 20, false, unreadable));
    }

    @Test public void everyStandCallUsesLiveFlags() {
        for (int before = -1; before < 8; before++) {
            for (int after = 0; after < 8; after++) {
                var flags = new MachineReads.Flags(after, before);
                assertEquals(before == after ? QUIET : BOTTLES, IdleTickers.brewing(0, 20, true, () -> flags));
            }
        }
    }

    @Test public void globalApplyDoesNotEnableTheGuards() {
        assertTrue(Chronos.Site.CAMPFIRE.explicit());
        assertTrue(Chronos.Site.STANDBY.explicit());
        assertTrue(Chronos.Site.DISPATCH.explicit());
        assertTrue(Chronos.Site.SLEEP.explicit());
    }
}
