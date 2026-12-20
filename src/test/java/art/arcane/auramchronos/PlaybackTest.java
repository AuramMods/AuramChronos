package art.arcane.auramchronos;

import org.junit.Test;

import static art.arcane.auramchronos.Playback.*;
import static org.junit.Assert.assertEquals;

public class PlaybackTest {
    @Test public void deadlineIsTheFirstPulseOrEndWithStopWinningTies() {
        assertEquals(new Action(EffectDue.NONE, 19), step(new State(0, 100, 0, true)));
        assertEquals(new Action(EffectDue.NONE, 2), step(new State(98, 100, 2, true)));
        assertEquals(new Action(EffectDue.STOP, 1), step(new State(100, 100, 19, true)));
        assertEquals(new Action(EffectDue.PULSE, 1), step(new State(19, 100, 19, true)));
        assertEquals(new Action(EffectDue.NONE, 0), step(new State(110, 100, 29, false)));
        assertEquals(new Action(EffectDue.PULSE, 1), step(new State(110, 200, 29, true)));
    }
}
