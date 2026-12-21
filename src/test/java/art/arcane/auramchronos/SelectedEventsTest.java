package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.*;

public class SelectedEventsTest {
    @Test public void commandEdgesDoNotRunUntilSelectedAndUseTheLatchedCondition() {
        for (boolean was : new boolean[]{false, true}) for (boolean powered : new boolean[]{false, true})
            for (boolean automatic : new boolean[]{false, true}) {
                var action = CommandPulses.decide(new CommandPulses.Power(was, powered, automatic));
                assertEquals(powered && !was && !automatic, action == CommandPulses.Action.ARM);
                assertEquals(!powered, action == CommandPulses.Action.LOW);
            }
        assertEquals(CommandPulses.Action.CLEAR, CommandPulses.decide(new CommandPulses.Selected(false, true)));
        assertEquals(CommandPulses.Action.HOLD, CommandPulses.decide(new CommandPulses.Selected(false, false)));
        assertEquals(CommandPulses.Action.RUN, CommandPulses.decide(new CommandPulses.Selected(true, true)));
        assertTrue(CommandPulses.follow(new CommandPulses.Link(false, 0)));
        assertTrue(CommandPulses.follow(new CommandPulses.Link(true, 1)));
        assertFalse(CommandPulses.follow(new CommandPulses.Link(true, 0)));
    }

    @Test public void brushingHonorsBothClocksAndDustThresholds() {
        long start = 1L << 36;
        assertEquals(Archaeology.Action.TOUCH, Archaeology.decide(new Archaeology.State(true, 1, start, start + 1, start)));
        assertEquals(Archaeology.Action.BRUSH, Archaeology.decide(new Archaeology.State(true, 1, start, start, start)));
        assertEquals(Archaeology.Action.WAIT, Archaeology.decide(new Archaeology.State(false, 3, start, 0, start + 1)));
        assertEquals(Archaeology.Action.DECAY, Archaeology.decide(new Archaeology.State(false, 3, start, 0, start)));
        assertEquals(Archaeology.Action.CLEAR, Archaeology.decide(new Archaeology.State(false, 0, start, 0, start)));
        assertArrayEquals(new int[]{0, 1, 1, 2, 2, 2, 3, 3, 3, 3}, java.util.stream.IntStream.range(0, 10).map(Archaeology::dust).toArray());
    }
}
