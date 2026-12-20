package art.arcane.auramchronos;

import org.junit.Test;

import static art.arcane.auramchronos.Cooking.*;
import static org.junit.Assert.assertEquals;

public class KitchenTest {
    @Test public void simultaneousMealsStopAtFirstOccupiedBoundary() {
        int[] elapsed = {99, 5, 17, 3};
        int[] limits = {100, 20, 20, 38};
        var tray = new Kitchen.Plate(false, true, 14, elapsed, limits);
        elapsed[2]++;
        assertEquals(new Run(Phase.HEATING, 2), Kitchen.action(tray));
        assertEquals(new Run(Phase.BLOCKED, 0), Kitchen.action(new Kitchen.Plate(true, tray.food())));
        assertEquals(new Run(Phase.CALLBACK, 1), Kitchen.action(new Kitchen.Plate(true, 199, 200)));
    }

    @Test public void coldStopsAtZeroAndCanResume() {
        assertEquals(11, Kitchen.cool(21, 200, 5));
        assertEquals(0, Kitchen.cool(21, 200, 11));
        assertEquals(new Run(Phase.IDLE, 0), Kitchen.action(new Kitchen.Plate(false, 0, 200)));
        assertEquals(new Run(Phase.HEATING, 188), Kitchen.action(new Kitchen.Plate(true, 11, 200)));
    }
}
