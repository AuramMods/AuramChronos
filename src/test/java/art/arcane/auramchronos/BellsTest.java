package art.arcane.auramchronos;

import org.junit.Test;

import static art.arcane.auramchronos.Bells.*;
import static org.junit.Assert.*;

public class BellsTest {
    @Test public void shakeSearchGlowAndStopAreSeparateBoundaries() {
        assertEquals(0, boundary(new Ring(0, false, 0, false)));
        assertEquals(4, boundary(new Ring(1, true, 0, false)));
        assertEquals(new Strike(5, true, true), step(new Ring(4, true, 0, false)));
        assertEquals(45, boundary(new Ring(5, true, 0, false)));
        assertEquals(40, boundary(new Ring(5, true, 1, true)));
        assertEquals(1, boundary(new Ring(44, true, 40, true)));
        assertEquals(new Strike(0, false, false), step(new Ring(49, true, 0, false)));
        assertEquals(29, boundary(new Ring(0, false, 12, true)));
        assertEquals(40, boundary(new Ring(1, true, 1, true)));
    }
}
