package art.arcane.auramchronos;

import org.junit.Test;
import art.arcane.auramchronos.api.Interval;

import static art.arcane.auramchronos.Cooking.*;
import static org.junit.Assert.assertEquals;

public class CookingTest {
    @Test public void brewingHeatDoesNotBorrowFrozenTimeOrRepeatAtCapacity() {
        var fire = new VanillaMachines.Fire(40, 4);
        assertEquals(true, fire.due(80, 3));
        assertEquals(false, fire.due(80, 4));
        assertEquals(new Interval.AtTime(120), fire.schedule(80, 0, 0, ignored -> {}));
        assertEquals(Interval.Rest.UNTIL_INPUT, fire.schedule(80, 4, 0, ignored -> {}));
        var split = (Interval.Earlier) fire.schedule(81, 3, 119, ignored -> {});
        assertEquals(120, split.gameTime());
        assertEquals(119, split.eligible().deadline());
        assertEquals(VanillaMachines.Brewing.CALLBACK, VanillaMachines.brew(new VanillaMachines.Brew(1, 0, true, true, true)));
    }

    @Test public void scheduleOnlyTheFirstObservableBoundary() {
        assertEquals(new Run(Phase.HEATING, 179), oven(new Oven(180, 0, 200, false, true, true)));
        assertEquals(new Run(Phase.HEATING, 29), oven(new Oven(500, 170, 200, false, true, true)));
        assertEquals(new Run(Phase.BLOCKED, 499), oven(new Oven(500, 170, 200, false, false, true)));
        assertEquals(new Run(Phase.CALLBACK, 1), oven(new Oven(1, 199, 200, true, true, true)));
        assertEquals(new Run(Phase.CALLBACK, 1), oven(new Oven(100, 199, 200, false, true, true)));
        assertEquals(new Run(Phase.COOLING, 2), oven(new Oven(0, 5, 200, false, true, true)));
        assertEquals(new Run(Phase.IDLE, 0), oven(new Oven(0, 0, 200, false, true, true)));
        assertEquals(new Run(Phase.HEATING, 1), oven(new Oven(100, 20, 200, false, true, false)));
    }

    @Test public void hearthHandlesConcurrentFoodAndCoolingEmptySlots() {
        int[] progress = {19, 2, 49, 9};
        int[] duration = {20, 40, 50, 15};
        var active = new Hearth(true, 10, progress, duration);
        progress[3] = 14;
        assertEquals(new Run(Phase.HEATING, 5), hearth(active));
        assertEquals(new Run(Phase.CALLBACK, 1), hearth(new Hearth(true, 10, progress, duration)));
        assertEquals(new Run(Phase.IDLE, 0), hearth(new Hearth(true, 0, progress, duration)));
        assertEquals(new Run(Phase.COOLING, 1), hearth(new Hearth(false, 0, progress, duration)));
    }
}
